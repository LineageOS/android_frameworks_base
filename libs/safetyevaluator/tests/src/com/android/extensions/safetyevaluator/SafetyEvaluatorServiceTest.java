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

package com.android.extensions.safetyevaluator;

import static com.google.common.truth.Truth.assertThat;

import android.content.Intent;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.OutcomeReceiver;
import android.os.RemoteException;

import androidx.annotation.NonNull;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.extensions.safetyevaluator.events.TestSafetyEvent;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Unit tests for {@link SafetyEvaluatorService} and host session lifecycle. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluatorServiceTest {

    private TestSafetyEvaluatorService mService;
    private ISafetyEvaluatorService mBinder;

    private static class TestScope extends SafetyEvaluatorScope {
        final AtomicBoolean mOpened = new AtomicBoolean(false);
        final AtomicBoolean mClosed = new AtomicBoolean(false);
        final AtomicInteger mEvaluatedEventCount = new AtomicInteger(0);
        CancellationSignal mLastReceivedSignal;
        boolean mDeliverError = false;
        boolean mHoldCallback = false;
        boolean mThrowInEvaluate = false;
        boolean mDeliverNullResult = false;

        @Override
        public void onOpen() {
            mOpened.set(true);
        }

        @Override
        public void onEvaluateEvent(
                @NonNull SafetyEvent event,
                @NonNull CancellationSignal cancellationSignal,
                @NonNull
                        OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException>
                                callback) {
            mEvaluatedEventCount.incrementAndGet();
            mLastReceivedSignal = cancellationSignal;
            if (mThrowInEvaluate) {
                throw new RuntimeException("Simulated exception in onEvaluateEvent");
            }
            if (mHoldCallback) {
                return;
            }
            if (mDeliverNullResult) {
                callback.onResult(null);
                return;
            }
            if (mDeliverError) {
                callback.onError(
                        new SafetyEvaluatorException(
                                SafetyEvaluatorException.ERROR_INTERNAL, "Policy denial"));
            } else {
                callback.onResult(
                        new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ALLOW)
                                .build());
            }
        }

        @Override
        public void onClose() {
            mClosed.set(true);
        }
    }

    private static class TestSafetyEvaluatorService extends SafetyEvaluatorService {
        TestScope mLastCreatedScope;
        boolean mThrowInOpenScope = false;

        @NonNull
        @Override
        public SafetyEvaluatorScope onOpenScope() {
            if (mThrowInOpenScope) {
                throw new RuntimeException("Simulated onOpenScope exception");
            }
            mLastCreatedScope = new TestScope();
            return mLastCreatedScope;
        }
    }

    private TestSafetyEvent createTestEvent(String id) {
        return new TestSafetyEvent(id, SafetyEvent.FLAG_NONE);
    }

    @Before
    public void setUp() {
        mService = new TestSafetyEvaluatorService();
        Intent bindIntent = new Intent(SafetyEvaluatorService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(bindIntent);
        assertThat(binder).isNotNull();
        mBinder = ISafetyEvaluatorService.Stub.asInterface(binder);
    }

    @Test
    @UiThreadTest
    public void testOnBind_validAndInvalidAction() {
        Intent validIntent = new Intent(SafetyEvaluatorService.SERVICE_INTERFACE);
        assertThat(mService.onBind(validIntent)).isNotNull();

        Intent invalidIntent = new Intent("com.example.invalid.ACTION");
        assertThat(mService.onBind(invalidIntent)).isNull();
        assertThat(mService.onBind(null)).isNull();
    }

    @Test
    @UiThreadTest
    public void testNotifyScopeOpened_instantiatesScopeAndCallsOnOpen() throws RemoteException {
        long scopeId = 12345L;
        mBinder.notifyScopeOpened(scopeId);

        assertThat(mService.mLastCreatedScope).isNotNull();
        assertThat(mService.mLastCreatedScope.mOpened.get()).isTrue();
        assertThat(mService.mLastCreatedScope.mClosed.get()).isFalse();
    }

    @Test
    @UiThreadTest
    public void testNotifyScopeOpened_exceptionInOnOpenScopeHandledGracefully()
            throws RemoteException {
        mService.mThrowInOpenScope = true;
        // Should catch and log the exception rather than crashing
        mBinder.notifyScopeOpened(999L);
    }

    @Test
    @UiThreadTest
    public void testEvaluateEvent_deliversResultToCallback() throws RemoteException {
        long scopeId = 12345L;
        mBinder.notifyScopeOpened(scopeId);

        TestSafetyEvent event = createTestEvent("event_1");
        try {
            AtomicReference<SafetyEvaluationResult> resultRef = new AtomicReference<>();
            mBinder.evaluateEvent(
                    scopeId,
                    event,
                    new ISafetyEvaluatorCallback.Stub() {
                        @Override
                        public void onEvaluationResult(SafetyEvaluationResult result) {
                            resultRef.set(result);
                        }

                        @Override
                        public void onEvaluationError(int errorCode) {}
                    });

            assertThat(resultRef.get()).isNotNull();
            assertThat(resultRef.get().getDecisionCode())
                    .isEqualTo(SafetyEvaluationResult.DECISION_ALLOW);
            assertThat(mService.mLastCreatedScope.mEvaluatedEventCount.get()).isEqualTo(1);
            assertThat(mService.mLastCreatedScope.mLastReceivedSignal).isNotNull();
        } finally {
            event.close();
        }
    }

    @Test
    @UiThreadTest
    public void testEvaluateEvent_deliversErrorToCallback() throws RemoteException {
        long scopeId = 12345L;
        mBinder.notifyScopeOpened(scopeId);
        mService.mLastCreatedScope.mDeliverError = true;

        TestSafetyEvent event = createTestEvent("event_err");
        try {
            AtomicInteger errorCodeRef = new AtomicInteger(-1);
            mBinder.evaluateEvent(
                    scopeId,
                    event,
                    new ISafetyEvaluatorCallback.Stub() {
                        @Override
                        public void onEvaluationResult(SafetyEvaluationResult result) {}

                        @Override
                        public void onEvaluationError(int errorCode) {
                            errorCodeRef.set(errorCode);
                        }
                    });

            assertThat(errorCodeRef.get()).isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
        } finally {
            event.close();
        }
    }

    @Test
    @UiThreadTest
    public void testEvaluateEvent_synchronousExceptionInScope_deliversInternalError()
            throws RemoteException {
        long scopeId = 12345L;
        mBinder.notifyScopeOpened(scopeId);
        mService.mLastCreatedScope.mThrowInEvaluate = true;

        TestSafetyEvent event = createTestEvent("event_throw");
        try {
            AtomicInteger errorCodeRef = new AtomicInteger(-1);
            mBinder.evaluateEvent(
                    scopeId,
                    event,
                    new ISafetyEvaluatorCallback.Stub() {
                        @Override
                        public void onEvaluationResult(SafetyEvaluationResult result) {}

                        @Override
                        public void onEvaluationError(int errorCode) {
                            errorCodeRef.set(errorCode);
                        }
                    });

            assertThat(errorCodeRef.get()).isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
        } finally {
            event.close();
        }
    }

    @Test
    @UiThreadTest
    public void testEvaluateEvent_nullResultInCallback_deliversInternalError()
            throws RemoteException {
        long scopeId = 12345L;
        mBinder.notifyScopeOpened(scopeId);
        mService.mLastCreatedScope.mDeliverNullResult = true;

        TestSafetyEvent event = createTestEvent("event_null_res");
        try {
            AtomicInteger errorCodeRef = new AtomicInteger(-1);
            mBinder.evaluateEvent(
                    scopeId,
                    event,
                    new ISafetyEvaluatorCallback.Stub() {
                        @Override
                        public void onEvaluationResult(SafetyEvaluationResult result) {}

                        @Override
                        public void onEvaluationError(int errorCode) {
                            errorCodeRef.set(errorCode);
                        }
                    });

            assertThat(errorCodeRef.get()).isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
        } finally {
            event.close();
        }
    }

    @Test
    @UiThreadTest
    public void testCancelEvent_cancelsHostCancellationSignal() throws RemoteException {
        long scopeId = 12345L;
        mBinder.notifyScopeOpened(scopeId);
        mService.mLastCreatedScope.mHoldCallback = true;

        TestSafetyEvent event = createTestEvent("event_cancel");
        try {
            mBinder.evaluateEvent(
                    scopeId,
                    event,
                    new ISafetyEvaluatorCallback.Stub() {
                        @Override
                        public void onEvaluationResult(SafetyEvaluationResult result) {}

                        @Override
                        public void onEvaluationError(int errorCode) {}
                    });

            CancellationSignal signal = mService.mLastCreatedScope.mLastReceivedSignal;
            assertThat(signal).isNotNull();
            assertThat(signal.isCanceled()).isFalse();

            mBinder.cancelEvent(scopeId, "event_cancel");
            assertThat(signal.isCanceled()).isTrue();
        } finally {
            event.close();
        }
    }

    @Test
    @UiThreadTest
    public void testNotifyScopeClosed_invokesOnClose() throws RemoteException {
        long scopeId = 12345L;
        mBinder.notifyScopeOpened(scopeId);
        TestScope scope = mService.mLastCreatedScope;

        mBinder.notifyScopeClosed(scopeId);
        assertThat(scope.mClosed.get()).isTrue();
    }

    @Test
    @UiThreadTest
    public void testNotifyScopeClosed_unknownScopeId_isSafeNoOp() throws RemoteException {
        mBinder.notifyScopeClosed(9999999L);
    }

    @Test
    @UiThreadTest
    public void testOnUnbind_tearsDownAllOpenScopes() throws RemoteException {
        mBinder.notifyScopeOpened(100L);
        TestScope scope1 = mService.mLastCreatedScope;

        mBinder.notifyScopeOpened(200L);
        TestScope scope2 = mService.mLastCreatedScope;

        mService.onUnbind(new Intent(SafetyEvaluatorService.SERVICE_INTERFACE));

        assertThat(scope1.mClosed.get()).isTrue();
        assertThat(scope2.mClosed.get()).isTrue();
    }

    @Test
    @UiThreadTest
    public void testOnDestroy_tearsDownAllOpenScopes() throws RemoteException {
        mBinder.notifyScopeOpened(300L);
        TestScope scope = mService.mLastCreatedScope;

        mService.onDestroy();
        assertThat(scope.mClosed.get()).isTrue();
    }

    @Test
    @UiThreadTest
    public void testEvaluateEvent_scopeClosedBeforeDispatch_abortsAndSendsError()
            throws RemoteException {
        long scopeId = 400L;
        mBinder.notifyScopeOpened(scopeId);
        TestScope scope = mService.mLastCreatedScope;

        scope.close();

        TestSafetyEvent event = createTestEvent("event_post_close");
        try {
            AtomicInteger errorCodeRef = new AtomicInteger(-1);
            mBinder.evaluateEvent(
                    scopeId,
                    event,
                    new ISafetyEvaluatorCallback.Stub() {
                        @Override
                        public void onEvaluationResult(SafetyEvaluationResult result) {}

                        @Override
                        public void onEvaluationError(int errorCode) {
                            errorCodeRef.set(errorCode);
                        }
                    });

            assertThat(scope.mEvaluatedEventCount.get()).isEqualTo(0);
            assertThat(errorCodeRef.get()).isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
        } finally {
            event.close();
        }
    }
}
