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

package com.android.server.voiceinteraction;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spy;
import static com.android.server.voiceinteraction.VoiceInteractionManagerService.VoiceInteractionManagerServiceStub.BASE_REBIND_BACKOFF_MS;
import static com.android.server.voiceinteraction.VoiceInteractionManagerService.VoiceInteractionManagerServiceStub.MAX_REBIND_BACKOFF_MS;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.ActivityManagerInternal;
import android.app.admin.DevicePolicyManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManagerInternal;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.test.TestLooper;
import android.platform.test.annotations.Presubmit;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.FgThread;
import com.android.server.LocalServices;
import com.android.server.SystemServerInitThreadPool;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.LegacyPermissionManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class VoiceInteractionManagerServiceTest {

    private static final int USER_ID_0 = 0;
    private static final int USER_ID_10 = 10;
    private static final ComponentName SERVICE_COMPONENT_A =
            new ComponentName("com.example.vis.a", "com.example.vis.a.Service");
    private static final ComponentName SERVICE_COMPONENT_B =
            new ComponentName("com.example.vis.b", "com.example.vis.b.Service");

    @Mock private UserManagerInternal mMockUserManagerInternal;
    @Mock private ActivityManagerInternal mMockActivityManagerInternal;
    @Mock private ActivityTaskManagerInternal mMockActivityTaskManagerInternal;
    @Mock private WindowManagerInternal mMockWindowManagerInternal;
    @Mock private DevicePolicyManagerInternal mMockDpmInternal;
    @Mock private LegacyPermissionManagerInternal mMockLegacyPermissionManagerInternal;
    @Mock private PackageManagerInternal mMockPackageManagerInternal;
    @Mock private IBinder mMockPlatformCompatBinder;

    private MockitoSession mMockingSession;
    private Context mContext;
    private VoiceInteractionManagerService mService;
    private VoiceInteractionManagerService.VoiceInteractionManagerServiceStub mServiceStub;
    private TestLooper mTestLooper;
    private Handler mTestHandler;

    @Before
    public void setUp() {
        mTestLooper = new TestLooper();
        mTestHandler = new Handler(mTestLooper.getLooper());

        mMockingSession = mockitoSession()
                .initMocks(this)
                .mockStatic(ServiceManager.class)
                .mockStatic(SystemServerInitThreadPool.class)
                .mockStatic(FgThread.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        doReturn(mMockPlatformCompatBinder).when(
                () -> ServiceManager.getService(Context.PLATFORM_COMPAT_SERVICE));
        doReturn(CompletableFuture.completedFuture(null)).when(
                () -> SystemServerInitThreadPool.submit(any(Callable.class), anyString()));
        doReturn(mTestHandler).when(() -> FgThread.getHandler());

        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.removeServiceForTest(WindowManagerInternal.class);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.removeServiceForTest(LegacyPermissionManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);

        LocalServices.addService(UserManagerInternal.class, mMockUserManagerInternal);
        LocalServices.addService(ActivityManagerInternal.class, mMockActivityManagerInternal);
        LocalServices.addService(
                ActivityTaskManagerInternal.class, mMockActivityTaskManagerInternal);
        LocalServices.addService(WindowManagerInternal.class, mMockWindowManagerInternal);
        LocalServices.addService(DevicePolicyManagerInternal.class, mMockDpmInternal);
        LocalServices.addService(
                LegacyPermissionManagerInternal.class, mMockLegacyPermissionManagerInternal);
        LocalServices.addService(PackageManagerInternal.class, mMockPackageManagerInternal);

        mContext = ApplicationProvider.getApplicationContext();

        mService = new VoiceInteractionManagerService(mContext);
        mServiceStub = spy(mService.mServiceStub);
        doReturn(SERVICE_COMPONENT_A).when(mServiceStub).getCurInteractor(anyInt());
        doAnswer(invocation -> {
            VoiceInteractionManagerServiceImpl oldImpl = mServiceStub.getImpl();
            if (oldImpl != null) {
                oldImpl.shutdownLocked();
            }
            ComponentName current = mServiceStub.getCurInteractor(USER_ID_0);
            VoiceInteractionManagerServiceImpl newImpl =
                    createMockImpl(current, USER_ID_0);
            mServiceStub.setImpl(newImpl);
            return null;
        }).when(mServiceStub).switchImplementationIfNeededLocked(anyBoolean());
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.removeServiceForTest(WindowManagerInternal.class);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.removeServiceForTest(LegacyPermissionManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);

        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    private VoiceInteractionManagerServiceImpl createMockImpl(
            ComponentName component, int user) {
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        return spy(new VoiceInteractionManagerServiceImpl(
                mContext, new Handler(Looper.getMainLooper()), mServiceStub, user, component));
    }

    @Test
    public void testBindingDeath_exponentialBackoffProgression() {
        VoiceInteractionManagerServiceImpl impl1 =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_0);
        mServiceStub.setImpl(impl1);

        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);

        // Initial death triggers immediate rebind and transitions mImpl to generation 2
        mServiceStub.handleBindingDied(impl1);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(BASE_REBIND_BACKOFF_MS);
        verify(mServiceStub).switchImplementationIfNeededLocked(true);
        verify(impl1).shutdownLocked();

        VoiceInteractionManagerServiceImpl impl2 = mServiceStub.getImpl();
        assertThat(impl2).isNotNull();
        assertThat(impl2).isNotSameInstanceAs(impl1);

        // Stale death callback from dead impl1 is dropped by (mImpl != impl)
        mServiceStub.handleBindingDied(impl1);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(BASE_REBIND_BACKOFF_MS);
        assertThat(mServiceStub.getImpl()).isSameInstanceAs(impl2);

        // Generation 2 death schedules rebind in 1s on FgThread and doubles delay to 2s
        mServiceStub.handleBindingDied(impl2);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(2 * BASE_REBIND_BACKOFF_MS);

        // Before time advances, rebind has not executed
        assertThat(mServiceStub.getImpl()).isSameInstanceAs(impl2);

        // Advance TestLooper time by 1s -> FgThread fires rebind to Generation 3
        mTestLooper.moveTimeForward(BASE_REBIND_BACKOFF_MS);
        mTestLooper.dispatchAll();

        VoiceInteractionManagerServiceImpl impl3 = mServiceStub.getImpl();
        assertThat(impl3).isNotNull();
        assertThat(impl3).isNotSameInstanceAs(impl2);

        // Generation 3 death schedules rebind in 2s on FgThread and doubles delay to 4s
        mServiceStub.handleBindingDied(impl3);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(4 * BASE_REBIND_BACKOFF_MS);

        // Advance TestLooper time by 2s -> FgThread fires rebind to Generation 4
        mTestLooper.moveTimeForward(2 * BASE_REBIND_BACKOFF_MS);
        mTestLooper.dispatchAll();

        VoiceInteractionManagerServiceImpl impl4 = mServiceStub.getImpl();
        assertThat(impl4).isNotNull();
        assertThat(impl4).isNotSameInstanceAs(impl3);
    }

    @Test
    public void testBindingDeath_userStop_noBackoff() {
        VoiceInteractionManagerServiceImpl impl =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_0);
        mServiceStub.setImpl(impl);

        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);

        // Repeated user stops (e.g. during rapid app open/close test cycles) must never back off
        for (int i = 0; i < 5; i++) {
            VoiceInteractionManagerServiceImpl curImpl = mServiceStub.getImpl();
            mServiceStub.handleBindingDied(curImpl, /* isUserStop= */ true);
            assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);
            verify(curImpl).shutdownLocked();
            VoiceInteractionManagerServiceImpl newImpl = mServiceStub.getImpl();
            assertThat(newImpl).isNotNull();
            assertThat(newImpl).isNotSameInstanceAs(curImpl);
        }
        verify(mServiceStub, times(5)).switchImplementationIfNeededLocked(true);
    }

    @Test
    public void testStabilityWindow_resetsBackoff() {
        VoiceInteractionManagerServiceImpl impl =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_0);
        mServiceStub.setImpl(impl);
        mServiceStub.setRebindDelayMs(8 * BASE_REBIND_BACKOFF_MS);
        mServiceStub.setLastRebindTime(
                SystemClock.uptimeMillis() - MAX_REBIND_BACKOFF_MS - 1000L);

        mServiceStub.handleBindingDied(impl);

        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(BASE_REBIND_BACKOFF_MS);
    }

    @Test
    public void testTransitionReset_onComponentOrUserChange() {
        VoiceInteractionManagerServiceImpl implA =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_0);
        VoiceInteractionManagerServiceImpl implB =
                createMockImpl(SERVICE_COMPONENT_B, USER_ID_0);
        VoiceInteractionManagerServiceImpl implUser10 =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_10);

        // Reset on component change
        mServiceStub.setImpl(implA);
        mServiceStub.setRebindDelayMs(4 * BASE_REBIND_BACKOFF_MS);
        mServiceStub.setImpl(implB);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);

        // Reset on user change
        mServiceStub.setRebindDelayMs(4 * BASE_REBIND_BACKOFF_MS);
        mServiceStub.setImpl(implUser10);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);
    }

    @Test
    public void testMaxBackoffCap_terminatesRebindAndShutsDown() {
        VoiceInteractionManagerServiceImpl impl =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_0);
        mServiceStub.setImpl(impl);
        mServiceStub.setRebindDelayMs(MAX_REBIND_BACKOFF_MS + 1000L);
        mServiceStub.setLastRebindTime(SystemClock.uptimeMillis());

        mServiceStub.handleBindingDied(impl);

        verify(impl).shutdownLocked();
        assertThat(mServiceStub.getImpl()).isNull();
    }

    @Test
    public void testMismatchedImpl_ignoresBindingDeath() {
        VoiceInteractionManagerServiceImpl activeImpl =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_0);
        VoiceInteractionManagerServiceImpl staleImpl =
                createMockImpl(SERVICE_COMPONENT_B, USER_ID_0);

        mServiceStub.setImpl(activeImpl);

        mServiceStub.handleBindingDied(staleImpl);

        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);
        verify(staleImpl, never()).shutdownLocked();
        assertThat(mServiceStub.getImpl()).isEqualTo(activeImpl);
    }

    @Test
    public void testScheduledRebind_droppedWhenServiceSwitchesBeforeDelay() {
        VoiceInteractionManagerServiceImpl impl1 =
                createMockImpl(SERVICE_COMPONENT_A, USER_ID_0);
        VoiceInteractionManagerServiceImpl implB =
                createMockImpl(SERVICE_COMPONENT_B, USER_ID_0);
        mServiceStub.setImpl(impl1);

        // Generation 1 death -> rebinds immediately to Generation 2
        mServiceStub.handleBindingDied(impl1);
        VoiceInteractionManagerServiceImpl impl2 = mServiceStub.getImpl();
        assertThat(impl2).isNotNull();

        // Generation 2 death -> schedules rebind in 1s on FgThread
        mServiceStub.handleBindingDied(impl2);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(2 * BASE_REBIND_BACKOFF_MS);

        // Before time advances, user switches to Service B
        mServiceStub.setImpl(implB);
        assertThat(mServiceStub.getImpl()).isSameInstanceAs(implB);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);

        // Advance time for the scheduled rebind on impl2
        mTestLooper.moveTimeForward(BASE_REBIND_BACKOFF_MS);
        mTestLooper.dispatchAll();

        // Stale scheduled rebind for impl2 is dropped; active impl remains implB
        assertThat(mServiceStub.getImpl()).isSameInstanceAs(implB);
        assertThat(mServiceStub.getRebindDelayMs()).isEqualTo(0L);
    }
}
