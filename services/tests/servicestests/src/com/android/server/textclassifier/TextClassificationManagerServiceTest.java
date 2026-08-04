/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.textclassifier;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.privatecompute.flags.Flags;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.IPackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.IBinder;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.textclassifier.ITextClassifierCallback;
import android.service.textclassifier.ITextClassifierService;
import android.testing.TestableContext;
import android.view.textclassifier.SystemTextClassifierMetadata;
import android.view.textclassifier.TextClassificationContext;
import android.view.textclassifier.TextClassificationSessionId;
import android.view.textclassifier.TextSelection;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.util.test.LocalServiceKeeperRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.atomic.AtomicLong;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class TextClassificationManagerServiceTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule public final LocalServiceKeeperRule mLocalServiceKeeperRule =
            new LocalServiceKeeperRule();

    @Rule
    public final TestableContext mContext =
            spy(new TestableContext(getInstrumentation().getContext()));

    private static final int USER_ID = 0;
    private static final String DEFAULT_TC_PACKAGE = "com.mock.default.tc";
    private static final String SYSTEM_TC_PACKAGE = "com.mock.system.tc";
    private static final ComponentName SYSTEM_TC_COMPONENT =
            new ComponentName(SYSTEM_TC_PACKAGE, "com.mock.system.tc.Service");

    @Mock private PackageManager mPackageManager;
    @Mock private PackageManagerInternal mPmInternal;
    @Mock private ITextClassifierService mMockTextClassifierService;

    private TextClassificationManagerService mService;
    private AtomicLong mFakeClock;
    private ServiceConnection mCapturedConnection;
    private boolean mBindResult = true;
    private IBinder mMockBinder;
    private AutoCloseable mMockitoSession;
    @Mock private IPackageManager mMockPackageManager;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        mFakeClock = new AtomicLong(1000); // Start at 1000ms
        mMockBinder = mock(IBinder.class);
        when(mMockBinder.queryLocalInterface(any())).thenReturn(mMockTextClassifierService);
        when(mMockTextClassifierService.asBinder()).thenReturn(mMockBinder);

        // Mock Context & PackageManager
        mContext.setMockPackageManager(mPackageManager);

        when(mPackageManager.getDefaultTextClassifierPackageName()).thenReturn(DEFAULT_TC_PACKAGE);
        when(mPackageManager.getSystemTextClassifierPackageName()).thenReturn(SYSTEM_TC_PACKAGE);

        // Mock Local Services
        mLocalServiceKeeperRule.overrideLocalService(PackageManagerInternal.class, mPmInternal);
        when(mPmInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);

        // Capture the ServiceConnection when the framework tries to bind
        // Use doAnswer for spy Context to avoid calling the real method during stubbing
        doAnswer(invocation -> {
            mCapturedConnection = invocation.getArgument(1);
            return mBindResult;
        }).when(mContext).bindServiceAsUser(
                any(Intent.class), any(ServiceConnection.class), anyInt(), any(UserHandle.class));
    }

    @After
    public void tearDown() throws Exception {
        mCapturedConnection = null;
        mBindResult = true;

        if (mMockitoSession != null) {
            mMockitoSession.close();
        }
    }

    private void createService(boolean runInPccSandbox) throws Exception {
        // Mock the ResolveInfo for the system service to simulate PCC flag
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = SYSTEM_TC_PACKAGE;
        resolveInfo.serviceInfo.name = SYSTEM_TC_COMPONENT.getClassName();
        resolveInfo.serviceInfo.permission = Manifest.permission.BIND_TEXTCLASSIFIER_SERVICE;
        if (runInPccSandbox) {
            resolveInfo.serviceInfo.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;
        }

        // Stub resolveService (called by TextClassifierService.getServiceComponentName)
        when(mPackageManager.resolveService(any(Intent.class), anyInt()))
                .thenReturn(resolveInfo);
        // Stub resolveServiceAsUser (called by isServiceEnabledForUser)
        when(mPackageManager.resolveServiceAsUser(any(Intent.class), anyInt(), eq(USER_ID)))
                .thenReturn(resolveInfo);

        // Stub getPackageInfoAsUser (called by isPackageInstalledForUser)
        PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = SYSTEM_TC_PACKAGE;
        when(mPackageManager.getPackageInfoAsUser(eq(SYSTEM_TC_PACKAGE), anyInt(), eq(USER_ID)))
                .thenReturn(packageInfo);
        when(mPackageManager.getPackageInfo(eq(SYSTEM_TC_PACKAGE), anyInt()))
                .thenReturn(packageInfo);

        // Stub IPackageManager.getServiceInfo (called by isPccServiceLocked)
        when(mMockPackageManager.getServiceInfo(eq(SYSTEM_TC_COMPONENT), anyLong(), eq(USER_ID)))
                .thenReturn(resolveInfo.serviceInfo);

        mService = new TextClassificationManagerService(
                mContext, mFakeClock::get, () -> mMockPackageManager);
    }

    private TextSelection.Request createRequest() {
        TextSelection.Request request = new TextSelection.Request.Builder(
                "Hello World", 0, 5).build();
        SystemTextClassifierMetadata metadata = new SystemTextClassifierMetadata(
                SYSTEM_TC_PACKAGE, USER_ID, /* useDefaultTextClassifier= */ false);
        request.setSystemTextClassifierMetadata(metadata);
        return request;
    }

    private TextClassificationSessionId createSessionId() {
        return new TextClassificationSessionId("session_id", new Binder());
    }

    @Test
    @DisableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testNormalFlow_success() throws Exception {
        createService(true);
        TextSelection.Request request = createRequest();
        TextClassificationSessionId sessionId = createSessionId();
        ITextClassifierCallback callback = mock(ITextClassifierCallback.class);

        // Send request
        mService.onSuggestSelection(sessionId, request, callback);

        // Verify bind was called
        verify(mContext, times(1)).bindServiceAsUser(
                any(), any(), anyInt(), any());
        assertThat(mCapturedConnection).isNotNull();

        // Simulate connection
        mCapturedConnection.onServiceConnected(SYSTEM_TC_COMPONENT, mMockBinder);

        // Verify request was delegated to the mock service
        verify(mMockTextClassifierService,
                times(1)).onSuggestSelection(
                        eq(sessionId), eq(request), any());
        verify(callback, never()).onFailure();
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testPccServiceCrash_cooldownBlocksBind_failsFast() throws Exception {
        createService(true); // PCC = true
        TextSelection.Request request = createRequest();
        TextClassificationSessionId sessionId = createSessionId();
        ITextClassifierCallback callback1 = mock(ITextClassifierCallback.class);
        ITextClassifierCallback callback2 = mock(ITextClassifierCallback.class);

        // 1. Send first request and connect successfully
        mService.onSuggestSelection(sessionId, request, callback1);
        mCapturedConnection.onServiceConnected(SYSTEM_TC_COMPONENT, mMockBinder);
        verify(mMockTextClassifierService, times(1))
                .onSuggestSelection(eq(sessionId), eq(request), any());

        // 2. Simulate a service crash (disconnect)
        mCapturedConnection.onServiceDisconnected(SYSTEM_TC_COMPONENT);
        // This sets mLastDisconnectTime = 1000ms (current fake clock)

        // 3. Advance clock by 10 seconds (cooldown is 60s, so we are inside the window)
        mFakeClock.addAndGet(10000); // Now 11000ms

        // 4. Send second request
        mService.onSuggestSelection(sessionId, request, callback2);

        // Verify that we did NOT try to bind again (still 1 total bind call)
        verify(mContext, times(1)).bindServiceAsUser(
                any(), any(), anyInt(), any());

        // Verify that the second request failed fast immediately
        verify(callback2, times(1)).onFailure();
        // Verify the mock service did NOT receive the second request
        verify(mMockTextClassifierService, times(1))
                .onSuggestSelection(any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testPccServiceCrash_cooldownExpired_reconnectsSuccessfully() throws Exception {
        createService(true); // PCC = true
        TextSelection.Request request = createRequest();
        TextClassificationSessionId sessionId = createSessionId();
        ITextClassifierCallback callback1 = mock(ITextClassifierCallback.class);
        ITextClassifierCallback callback2 = mock(ITextClassifierCallback.class);

        // 1. Send first request and connect
        mService.onSuggestSelection(sessionId, request, callback1);
        mCapturedConnection.onServiceConnected(SYSTEM_TC_COMPONENT, mMockBinder);

        // 2. Simulate crash (mLastDisconnectTime = 1000ms)
        mCapturedConnection.onServiceDisconnected(SYSTEM_TC_COMPONENT);

        // 3. Advance clock by 61 seconds (cooldown expired!)
        mFakeClock.addAndGet(61000); // Now 62000ms

        // 4. Send second request
        mService.onSuggestSelection(sessionId, request, callback2);

        // Verify that we triggered a NEW bind attempt (2 total bind calls)
        verify(mContext, times(2)).bindServiceAsUser(any(), any(), anyInt(), any());

        // Verify that the second request did NOT fail fast immediately
        verify(callback2, never()).onFailure();

        // 5. Simulate successful reconnection
        mCapturedConnection.onServiceConnected(SYSTEM_TC_COMPONENT, mMockBinder);

        // Verify the mock service received the second request after reconnection
        verify(mMockTextClassifierService, times(2))
                .onSuggestSelection(eq(sessionId), eq(request), any());
        verify(callback2, never()).onFailure();
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testNonPccServiceCrash_noCooldown_rebindsImmediately() throws Exception {
        createService(false); // PCC = false (Exempt)
        TextSelection.Request request = createRequest();
        TextClassificationSessionId sessionId = createSessionId();
        ITextClassifierCallback callback1 = mock(ITextClassifierCallback.class);
        ITextClassifierCallback callback2 = mock(ITextClassifierCallback.class);

        // 1. Send first request and connect
        mService.onSuggestSelection(sessionId, request, callback1);
        mCapturedConnection.onServiceConnected(SYSTEM_TC_COMPONENT, mMockBinder);

        // 2. Simulate crash
        mCapturedConnection.onServiceDisconnected(SYSTEM_TC_COMPONENT);

        // 3. Advance clock by only 5 seconds
        mFakeClock.addAndGet(5000);

        // 4. Send second request
        mService.onSuggestSelection(sessionId, request, callback2);

        // Verify that we rebound IMMEDIATELY without waiting (2 total bind calls)
        verify(mContext, times(2))
                .bindServiceAsUser(any(), any(), anyInt(), any());
        verify(callback2, never()).onFailure(); // No fast-fail
    }

    @Test
    @DisableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testPccServiceCrash_flagDisabled_noCooldown_rebindsImmediately() throws Exception {
        createService(true); // PCC = true, but FLAG = disabled
        TextSelection.Request request = createRequest();
        TextClassificationSessionId sessionId = createSessionId();
        ITextClassifierCallback callback1 = mock(ITextClassifierCallback.class);
        ITextClassifierCallback callback2 = mock(ITextClassifierCallback.class);

        // 1. Send first request and connect
        mService.onSuggestSelection(sessionId, request, callback1);
        mCapturedConnection.onServiceConnected(SYSTEM_TC_COMPONENT, mMockBinder);

        // 2. Simulate crash
        mCapturedConnection.onServiceDisconnected(SYSTEM_TC_COMPONENT);

        // 3. Advance clock by only 5 seconds
        mFakeClock.addAndGet(5000);

        // 4. Send second request
        mService.onSuggestSelection(sessionId, request, callback2);

        // Verify that we rebound IMMEDIATELY because flag is off (2 total bind calls)
        verify(mContext, times(2))
                .bindServiceAsUser(any(), any(), anyInt(), any());
        verify(callback2, never()).onFailure(); // No fast-fail
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testNonBindingRequest_doesNotTriggerCooldown() throws Exception {
        createService(true); // PCC = true
        TextClassificationSessionId sessionId = createSessionId();
        TextClassificationContext context = new TextClassificationContext.Builder(
                SYSTEM_TC_PACKAGE, "widget").build();
        SystemTextClassifierMetadata metadata = new SystemTextClassifierMetadata(
                SYSTEM_TC_PACKAGE, USER_ID, /* useDefaultTextClassifier= */ false);
        java.lang.reflect.Method setter = TextClassificationContext.class.getDeclaredMethod(
                "setSystemTextClassifierMetadata", SystemTextClassifierMetadata.class);
        setter.setAccessible(true);
        setter.invoke(context, metadata);

        // 1. Send a non-binding request (onCreateTextClassificationSession)
        // This should NOT trigger bind, and should NOT set mLastCrashTime.
        mService.onCreateTextClassificationSession(context, sessionId);

        // Verify no bind was attempted yet
        verify(mContext, never()).bindServiceAsUser(any(), any(), anyInt(), any());

        // 2. Immediately send a binding request (onSuggestSelection)
        TextSelection.Request request = createRequest();
        ITextClassifierCallback callback = mock(ITextClassifierCallback.class);
        mService.onSuggestSelection(sessionId, request, callback);

        // Verify that we DO try to bind immediately (no cooldown rejection)
        verify(mContext, times(1)).bindServiceAsUser(any(), any(), anyInt(), any());
        verify(callback, never()).onFailure();
    }
}
