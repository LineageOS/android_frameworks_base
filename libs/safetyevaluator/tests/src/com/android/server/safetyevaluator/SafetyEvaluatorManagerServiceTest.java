/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.safetyevaluator;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManagerInternal;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.extensions.safetyevaluator.ISafetyEvaluationScope;
import com.android.extensions.safetyevaluator.ISafetyEvaluatorCallback;
import com.android.extensions.safetyevaluator.ISafetyEvaluatorManager;
import com.android.extensions.safetyevaluator.SafetyEvaluationResult;
import com.android.extensions.safetyevaluator.SafetyEvaluatorException;
import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.extensions.safetyevaluator.events.TestSafetyEvent;
import com.android.server.LocalServices;
import com.android.server.SystemService.TargetUser;
import com.android.server.safetyevaluator.SafetyEvaluatorManagerInternal.SafetyEvaluationScopeInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/** Unit tests for {@link SafetyEvaluatorManagerService} and system server evaluation pipeline. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluatorManagerServiceTest {

    private Context mMockContext;
    private Resources mMockResources;
    private PackageManagerInternal mMockPmInternal;
    private SafetyEvaluatorManagerService mService;

    @Before
    public void setUp() throws Exception {
        mMockContext = mock(Context.class);
        mMockResources = mock(Resources.class);
        mMockPmInternal = mock(PackageManagerInternal.class);

        when(mMockContext.getResources()).thenReturn(mMockResources);
        when(mMockResources.getString(anyInt()))
                .thenReturn("com.test.evaluator/.MockEvaluatorService");
        when(mMockContext.getMainThreadHandler()).thenReturn(new Handler(Looper.getMainLooper()));
        when(mMockContext.getMainExecutor()).thenReturn(Runnable::run);
        when(mMockContext.createPackageContextAsUser(any(), anyInt(), any()))
                .thenReturn(mMockContext);
        when(mMockContext.createContextAsUser(any(), anyInt())).thenReturn(mMockContext);
        when(mMockContext.bindService(
                        any(Intent.class),
                        anyInt(),
                        any(Executor.class),
                        any(ServiceConnection.class)))
                .thenReturn(true);
        when(mMockContext.bindService(any(Intent.class), any(ServiceConnection.class), anyInt()))
                .thenReturn(true);
        when(mMockContext.bindServiceAsUser(
                        any(Intent.class),
                        any(ServiceConnection.class),
                        anyInt(),
                        any(Handler.class),
                        any(UserHandle.class)))
                .thenReturn(true);
        when(mMockContext.bindServiceAsUser(
                        any(Intent.class),
                        any(ServiceConnection.class),
                        anyInt(),
                        any(UserHandle.class)))
                .thenReturn(true);

        when(mMockPmInternal.isUidPrivileged(anyInt())).thenReturn(true);
        LocalServices.addService(PackageManagerInternal.class, mMockPmInternal);

        mService = new SafetyEvaluatorManagerService(mMockContext);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.removeServiceForTest(SafetyEvaluatorManagerInternal.class);
    }

    @Test
    public void testOpenEvaluationScope_returnsNonNullSystemServerScope() throws RemoteException {
        IBinder clientToken = new Binder();
        ISafetyEvaluatorManager binderStub =
                ISafetyEvaluatorManager.Stub.asInterface(mService.getBinderService());

        assertThat(binderStub).isNotNull();
        ISafetyEvaluationScope scope = binderStub.openEvaluationScope(clientToken);
        assertThat(scope).isNotNull();
    }

    @Test
    public void testOpenEvaluationScope_nullClientToken_returnsNull() throws RemoteException {
        ISafetyEvaluatorManager binderStub =
                ISafetyEvaluatorManager.Stub.asInterface(mService.getBinderService());

        assertThat(binderStub.openEvaluationScope(null)).isNull();
    }

    @Test
    public void testOpenEvaluationScope_nonPrivilegedCaller_throwsSecurityException() {
        when(mMockPmInternal.isUidPrivileged(anyInt())).thenReturn(false);
        ISafetyEvaluatorManager binderStub =
                ISafetyEvaluatorManager.Stub.asInterface(mService.getBinderService());

        // Call from non-core UID (e.g. 10000+ app UID)
        long token = Binder.clearCallingIdentity();
        try {
            // Under normal test runner, calling UID is core/app. If not privileged, throws
            // SecurityException.
            assertThrows(
                    SecurityException.class, () -> binderStub.openEvaluationScope(new Binder()));
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @Test
    public void testSystemServerScope_closeIsIdempotent() throws RemoteException {
        IBinder clientToken = new Binder();
        ISafetyEvaluatorManager binderStub =
                ISafetyEvaluatorManager.Stub.asInterface(mService.getBinderService());

        ISafetyEvaluationScope scope = binderStub.openEvaluationScope(clientToken);
        assertThat(scope).isNotNull();

        scope.close();
        scope.close();
    }

    @Test
    public void testSystemServerScope_cancelEvent_safeOnUnknownEvent() throws RemoteException {
        IBinder clientToken = new Binder();
        ISafetyEvaluatorManager binderStub =
                ISafetyEvaluatorManager.Stub.asInterface(mService.getBinderService());

        ISafetyEvaluationScope scope = binderStub.openEvaluationScope(clientToken);
        assertThat(scope).isNotNull();

        scope.cancelEvent("unknown_event_id");
    }

    @Test
    public void testLocalService_openEvaluationScope_returnsInternalScope() {
        SafetyEvaluatorManagerInternal localService = mService.getLocalService();
        assertThat(localService).isNotNull();
        assertThat(localService.isEvaluatorAvailable(0)).isTrue();

        AtomicReference<SafetyEvaluationScopeInternal> scopeRef = new AtomicReference<>();
        localService.openEvaluationScope(
                0,
                Process.myUid(),
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationScopeInternal result) {
                        scopeRef.set(result);
                    }

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                });

        assertThat(scopeRef.get()).isNotNull();
        scopeRef.get().close();
    }

    @Test
    public void testLocalService_openEvaluationScope_cancelledSignal_deliversError() {
        SafetyEvaluatorManagerInternal localService = mService.getLocalService();
        CancellationSignal signal = new CancellationSignal();
        signal.cancel();

        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();
        localService.openEvaluationScope(
                0,
                Process.myUid(),
                signal,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationScopeInternal result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorRef.set(error);
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_CANCELLED);
    }

    @Test
    public void testLocalService_evaluateEvent_withPreCanceledSignal_failsImmediately() {
        SafetyEvaluatorManagerInternal localService = mService.getLocalService();
        AtomicReference<SafetyEvaluationScopeInternal> scopeRef = new AtomicReference<>();

        localService.openEvaluationScope(
                0,
                Process.myUid(),
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationScopeInternal result) {
                        scopeRef.set(result);
                    }

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                });

        SafetyEvaluationScopeInternal internalScope = scopeRef.get();
        assertThat(internalScope).isNotNull();

        CancellationSignal signal = new CancellationSignal();
        signal.cancel();

        TestSafetyEvent event = new TestSafetyEvent("precanceled_local", SafetyEvent.FLAG_NONE);
        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();

        internalScope.evaluateEvent(
                event,
                signal,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorRef.set(error);
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_CANCELLED);
        internalScope.close();
    }

    @Test
    public void testEvaluateEvent_duplicateEventId_failsWithDuplicateError()
            throws RemoteException {
        IBinder clientToken = new Binder();
        ISafetyEvaluatorManager binderStub =
                ISafetyEvaluatorManager.Stub.asInterface(mService.getBinderService());

        ISafetyEvaluationScope scope = binderStub.openEvaluationScope(clientToken);
        assertThat(scope).isNotNull();

        TestSafetyEvent event1 = new TestSafetyEvent("duplicate_event_id", SafetyEvent.FLAG_NONE);
        TestSafetyEvent event2 = new TestSafetyEvent("duplicate_event_id", SafetyEvent.FLAG_NONE);

        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();

        // First event
        scope.evaluateEvent(
                event1,
                new ISafetyEvaluatorCallback.Stub() {
                    @Override
                    public void onEvaluationResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onEvaluationError(int errorCode) {}
                });

        // Second event with duplicate ID
        scope.evaluateEvent(
                event2,
                new ISafetyEvaluatorCallback.Stub() {
                    @Override
                    public void onEvaluationResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onEvaluationError(int errorCode) {
                        errorRef.set(new SafetyEvaluatorException(errorCode, "Duplicate event ID"));
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);

        scope.close();
    }

    @Test
    public void testClientDeath_closesScopeAutomatically() throws RemoteException {
        IBinder clientToken = new Binder();
        ISafetyEvaluatorManager binderStub =
                ISafetyEvaluatorManager.Stub.asInterface(mService.getBinderService());

        ISafetyEvaluationScope scope = binderStub.openEvaluationScope(clientToken);
        assertThat(scope).isNotNull();

        SafetyEvaluationScopeImpl scopeImpl = (SafetyEvaluationScopeImpl) scope;

        // Simulate client process crash
        scopeImpl.binderDied();

        // Further events on dead scope should be rejected immediately
        TestSafetyEvent event = new TestSafetyEvent("post_death_event", SafetyEvent.FLAG_NONE);
        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();

        scope.evaluateEvent(
                event,
                new ISafetyEvaluatorCallback.Stub() {
                    @Override
                    public void onEvaluationResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onEvaluationError(int errorCode) {
                        errorRef.set(
                                new SafetyEvaluatorException(
                                        errorCode, "Scope closed after death"));
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
    }

    @Test
    public void testTemporaryServiceOverrides() {
        int userId = 0;
        String testComponent = "com.test.evaluator/.MockEvaluatorService";

        mService.setTemporaryService(userId, testComponent, 60000);
        assertThat(mService.isTemporary(userId)).isTrue();
        assertThat(mService.getServiceName(userId)).isEqualTo(testComponent);

        mService.resetTemporaryService(userId);
        assertThat(mService.isTemporary(userId)).isFalse();
    }

    @Test
    public void testOnUserStopped_resetsUserState() {
        UserInfo userInfo = new UserInfo(10, "TestUser", 0);
        TargetUser targetUser = new TargetUser(userInfo);

        mService.onUserStopped(targetUser);
    }

    @Test
    public void testDump_outputsDiagnostics() {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mService.dump(null, pw, new String[0]);
        assertThat(sw.toString()).contains("SafetyEvaluatorManagerService State:");
    }
}
