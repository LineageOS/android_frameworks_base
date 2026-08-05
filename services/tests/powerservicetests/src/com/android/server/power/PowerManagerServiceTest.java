/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.server.power;

import static android.Manifest.permission.ACQUIRE_SLEEP_LOCK;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_HOME;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.DreamManager.DREAM_START_REASON_POWER_BUTTON;
import static android.app.DreamManager.DREAM_START_REASON_POWER_MANAGER_REQUESTED;
import static android.app.DreamManager.DREAM_START_REASON_UNKNOWN;
import static android.app.DreamManager.DREAM_STOP_REASON_ATTACH_TO_SERVICE_FAILED;
import static android.app.DreamManager.DREAM_STOP_REASON_DREAM_FINISHED;
import static android.app.DreamManager.DREAM_STOP_REASON_UNKNOWN;
import static android.os.Flags.FLAG_LOW_LIGHT_DREAM_BEHAVIOR;
import static android.os.PowerManager.FLAG_AMBIENT_SUPPRESSION_ALL;
import static android.os.PowerManager.FLAG_AMBIENT_SUPPRESSION_AOD;
import static android.os.PowerManager.FLAG_AMBIENT_SUPPRESSION_DREAM;
import static android.os.PowerManager.FLAG_AMBIENT_SUPPRESSION_NONE;
import static android.os.PowerManager.SCREEN_TIMEOUT_ACTIVE;
import static android.os.PowerManager.SCREEN_TIMEOUT_KEEP_DISPLAY_ON;
import static android.os.PowerManager.USER_ACTIVITY_EVENT_BUTTON;
import static android.os.PowerManager.WAKE_REASON_APPLICATION;
import static android.os.PowerManagerInternal.UserActivityListener;
import static android.os.PowerManagerInternal.WAKEFULNESS_ASLEEP;
import static android.os.PowerManagerInternal.WAKEFULNESS_AWAKE;
import static android.os.PowerManagerInternal.WAKEFULNESS_DOZING;
import static android.os.PowerManagerInternal.WAKEFULNESS_DREAMING;
import static android.os.PowerManagerInternal.WakeUpDelegate;
import static android.service.dreams.Flags.FLAG_DREAMS_V2;
import static android.service.dreams.Flags.FLAG_DREAM_POLICY_ENABLED;

import static com.android.server.deviceidle.Flags.FLAG_DISABLE_WAKELOCKS_IN_LIGHT_IDLE;
import static com.android.server.power.PowerManagerService.DisplayGroupPowerChangeListener.DISPLAY_GROUP_ADDED;
import static com.android.server.power.feature.flags.Flags.FLAG_DREAM_FAILURE_FALLBACK_ENABLED;
import static com.android.server.power.feature.flags.Flags.FLAG_DREAM_MANAGER_STATE_LISTENER_ENABLED;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.app.ActivityManagerInternal;
import android.attention.AttentionManagerInternal;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.AttributionSource;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.PermissionChecker;
import android.content.res.Resources;
import android.hardware.SensorManager;
import android.hardware.devicestate.DeviceState;
import android.hardware.devicestate.DeviceStateManager;
import android.hardware.devicestate.DeviceStateManager.DeviceStateCallback;
import android.hardware.display.AmbientDisplayConfiguration;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.power.Boost;
import android.hardware.power.Mode;
import android.os.BatteryManager;
import android.os.BatteryManagerInternal;
import android.os.BatterySaverPolicyConfig;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.IScreenTimeoutPolicyListener;
import android.os.IWakeLockCallback;
import android.os.Looper;
import android.os.Message;
import android.os.PermissionEnforcer;
import android.os.PowerManager;
import android.os.PowerManagerInternal;
import android.os.PowerSaveState;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.WorkSource;
import android.os.test.FakePermissionEnforcer;
import android.os.test.TestLooper;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.provider.Settings;
import android.service.dreams.DreamManagerInternal;
import android.service.dreams.DreamManagerInternal.DreamManagerPolicyListener;
import android.service.dreams.DreamManagerInternal.DreamManagerStateListener;
import android.service.dreams.DreamPolicy;
import android.sysprop.PowerProperties;
import android.test.mock.MockContentResolver;
import android.util.IntArray;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.DisplayInfo;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.app.IBatteryStats;
import com.android.internal.util.test.FakeSettingsProvider;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.display.DisplayGroup;
import com.android.server.display.feature.DeviceConfigParameterProvider;
import com.android.server.lights.LightsManager;
import com.android.server.policy.WindowManagerPolicy;
import com.android.server.power.PowerManagerService.BatteryReceiver;
import com.android.server.power.PowerManagerService.BinderService;
import com.android.server.power.PowerManagerService.NativeWrapper;
import com.android.server.power.PowerManagerService.UserSwitchedReceiver;
import com.android.server.power.PowerManagerService.WakeLock;
import com.android.server.power.batterysaver.BatterySaverController;
import com.android.server.power.batterysaver.BatterySaverPolicy;
import com.android.server.power.batterysaver.BatterySaverStateMachine;
import com.android.server.power.feature.flags.Flags;
import com.android.server.privatecompute.PccSandboxManagerInternal;
import com.android.server.testutils.OffsettableClock;
import com.android.server.wm.WindowManagerInternal;

import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.stubbing.Answer;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Tests for {@link com.android.server.power.PowerManagerService}.
 *
 * Build/Install/Run:
 *  atest PowerServiceTests:PowerManagerServiceTest
 */
@SuppressWarnings("GuardedBy")
@RunWith(TestParameterInjector.class)
public class PowerManagerServiceTest {
    private static final String SYSTEM_PROPERTY_QUIESCENT = "ro.boot.quiescent";
    private static final String SYSTEM_PROPERTY_REBOOT_REASON = "sys.boot.reason";

    private static final float BRIGHTNESS_FACTOR = 0.7f;
    private static final boolean BATTERY_SAVER_ENABLED = true;
    private static final DeviceState DEVICE_STATE_1 = new DeviceState(
            new DeviceState.Configuration.Builder(1 /* identifier */, "" /* name */).build());

    private final FakePermissionEnforcer mPermissionEnforcer = new FakePermissionEnforcer();
    @Mock private BatterySaverController mBatterySaverControllerMock;
    @Mock private BatterySaverPolicy mBatterySaverPolicyMock;
    @Mock private BatterySaverStateMachine mBatterySaverStateMachineMock;
    @Mock private LightsManager mLightsManagerMock;
    @Mock private DisplayManagerInternal mDisplayManagerInternalMock;
    @Mock private DisplayManager mDisplayManagerMock;
    @Mock private SensorManager mSensorManagerMock;
    @Mock private BatteryManagerInternal mBatteryManagerInternalMock;
    @Mock private ActivityManagerInternal mActivityManagerInternalMock;
    @Mock private AttentionManagerInternal mAttentionManagerInternalMock;
    @Mock private VirtualDeviceManagerInternal mVirtualDeviceManagerInternalMock;
    @Mock private DreamManagerInternal mDreamManagerInternalMock;
    @Mock private PowerManagerService.NativeWrapper mNativeWrapperMock;
    @Mock private Notifier mNotifierMock;
    @Mock private WirelessChargerDetector mWirelessChargerDetectorMock;
    @Mock private AmbientDisplayConfiguration mAmbientDisplayConfigurationMock;
    @Mock private SystemPropertiesWrapper mSystemPropertiesMock;
    @Mock private LowPowerStandbyController mLowPowerStandbyControllerMock;
    @Mock private Callable<Void> mInvalidateInteractiveCachesMock;
    @Mock private InattentiveSleepWarningController mInattentiveSleepWarningControllerMock;
    @Mock private PowerManagerService.PermissionCheckerWrapper mPermissionCheckerWrapperMock;
    @Mock private PowerManagerService.PowerPropertiesWrapper mPowerPropertiesWrapper;
    @Mock private DeviceStateManager mDeviceStateManagerMock;
    @Mock private DeviceConfigParameterProvider mDeviceParameterProvider;
    @Mock private WakelockMapper mWakelockMapper;
    @Mock private WindowManagerInternal mWindowManagerInternalMock;
    @Mock private DisplayInfo mDefaultDisplayInfo;
    @Mock private FaceDownDetector mFaceDownDetector;
    @Mock private PccSandboxManagerInternal mPccSandboxManagerInternalMock;

    @Captor private ArgumentCaptor<DisplayManager.DisplayListener> mDisplayListenerArgumentCaptor;

    @Rule public TestRule compatChangeRule = new PlatformCompatChangeRule();

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private PowerManagerService mService;
    private TestHandler mHandler;
    private ContextWrapper mContextSpy;
    private BatteryReceiver mBatteryReceiver;
    private UserSwitchedReceiver mUserSwitchedReceiver;
    private DreamManagerStateListener mDreamStateListener;
    private DreamManagerPolicyListener mDreamPolicyListener;
    private Resources mResourcesSpy;
    private OffsettableClock mClock;
    private long mLastElapsedRealtime;
    private TestLooper mTestLooper;
    private boolean mIsBatterySaverSupported = true;

    private static class IntentFilterMatcher implements ArgumentMatcher<IntentFilter> {
        private final IntentFilter mFilter;

        IntentFilterMatcher(IntentFilter filter) {
            mFilter = filter;
        }

        @Override
        public boolean matches(IntentFilter other) {
            if (other.countActions() != mFilter.countActions()) {
                return false;
            }
            for (int i = 0; i < mFilter.countActions(); i++) {
                if (!mFilter.getAction(i).equals(other.getAction(i))) {
                    return false;
                }
            }
            return true;
        }
    }

    @Before
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    public void setUp() throws Exception {
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .adoptShellPermissionIdentity();
        MockitoAnnotations.initMocks(this);
        FakeSettingsProvider.clearSettingsProvider();

        PowerSaveState powerSaveState = new PowerSaveState.Builder()
                .setBatterySaverEnabled(BATTERY_SAVER_ENABLED)
                .setBrightnessFactor(BRIGHTNESS_FACTOR)
                .build();
        when(mBatterySaverStateMachineMock.getBatterySaverController()).thenReturn(
                mBatterySaverControllerMock);
        when(mBatterySaverStateMachineMock.getBatterySaverPolicy()).thenReturn(
                mBatterySaverPolicyMock);
        when(mBatterySaverPolicyMock.getBatterySaverPolicy(
                eq(PowerManager.ServiceType.SCREEN_BRIGHTNESS)))
                .thenReturn(powerSaveState);
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(false);
        when(mInattentiveSleepWarningControllerMock.isShown()).thenReturn(false);
        when(mDisplayManagerInternalMock.requestPowerState(anyInt(), any(), anyBoolean()))
                .thenReturn(true);
        when(mSystemPropertiesMock.get(eq(SYSTEM_PROPERTY_QUIESCENT), anyString())).thenReturn("");
        when(mAmbientDisplayConfigurationMock.ambientDisplayAvailable()).thenReturn(true);

        addLocalServiceMock(LightsManager.class, mLightsManagerMock);
        addLocalServiceMock(DisplayManagerInternal.class, mDisplayManagerInternalMock);
        addLocalServiceMock(BatteryManagerInternal.class, mBatteryManagerInternalMock);
        addLocalServiceMock(ActivityManagerInternal.class, mActivityManagerInternalMock);
        addLocalServiceMock(AttentionManagerInternal.class, mAttentionManagerInternalMock);
        addLocalServiceMock(DreamManagerInternal.class, mDreamManagerInternalMock);
        addLocalServiceMock(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternalMock);
        addLocalServiceMock(PccSandboxManagerInternal.class, mPccSandboxManagerInternalMock);
        addLocalServiceMock(WindowManagerInternal.class, mWindowManagerInternalMock);

        mContextSpy = spy(new ContextWrapper(ApplicationProvider.getApplicationContext()));
        doReturn(null).when(mContextSpy).registerReceiver(any(), any());
        doReturn(null).when(mContextSpy).registerReceiver(any(), any(), any(), any());
        doReturn(null).when(mContextSpy).registerReceiver(any(), any(), any(), any(), anyInt());
        doNothing().when(mContextSpy)
                .enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.SCREEN_TIMEOUT_OVERRIDE), any());
        doNothing().when(mContextSpy)
                .enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.READ_DREAM_STATE), any());
        doNothing().when(mContextSpy)
                .enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.READ_DREAM_SUPPRESSION), any());
        mPermissionEnforcer.grant(android.Manifest.permission.READ_DREAM_STATE);
        mPermissionEnforcer.grant(android.Manifest.permission.READ_DREAM_SUPPRESSION);

        mResourcesSpy = spy(mContextSpy.getResources());
        when(mContextSpy.getResources()).thenReturn(mResourcesSpy);
        when(mContextSpy.getSystemService(DisplayManager.class)).thenReturn(mDisplayManagerMock);
        when(mContextSpy.getSystemService(SensorManager.class)).thenReturn(mSensorManagerMock);
        setBatterySaverSupported();

        MockContentResolver cr = new MockContentResolver(mContextSpy);
        cr.addProvider(Settings.AUTHORITY, new FakeSettingsProvider());
        when(mContextSpy.getContentResolver()).thenReturn(cr);
        doReturn(Context.PERMISSION_ENFORCER_SERVICE).when(mContextSpy).getSystemServiceName(
                eq(PermissionEnforcer.class));
        doReturn(mPermissionEnforcer).when(mContextSpy).getSystemService(
                eq(Context.PERMISSION_ENFORCER_SERVICE));

        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_dreamsSupported))
                .thenReturn(true);
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_dreamsEnabledByDefault))
                .thenReturn(true);
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction))
                .thenReturn(true);
        Settings.Global.putInt(mContextSpy.getContentResolver(),
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0);
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, 0);
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 0);
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 0);

        mClock = new OffsettableClock.Stopped();
        mTestLooper = new TestLooper(mClock::now);

        mDefaultDisplayInfo.displayId = Display.DEFAULT_DISPLAY;
        mDefaultDisplayInfo.displayGroupId = Display.DEFAULT_DISPLAY_GROUP;
        when(mDefaultDisplayInfo.hasAccess(anyInt())).thenReturn(true);
        setMockDisplays(mDefaultDisplayInfo);
        setMockDreamManager();
    }

    private PowerManagerService createService() {
        return createService(new PowerManagerService.Clock() {
            @Override
            public long uptimeMillis() {
                return mClock.now();
            }

            @Override
            public long elapsedRealtime() {
                mLastElapsedRealtime = mClock.now();
                return mLastElapsedRealtime;
            }
        });
    }

    private PowerManagerService createService(PowerManagerService.Clock clock) {
        mService = new PowerManagerService(mContextSpy, new PowerManagerService.Injector() {
            @Override
            Notifier createNotifier(Looper looper, Context context, IBatteryStats batteryStats,
                    SuspendBlocker suspendBlocker, WindowManagerPolicy policy,
                    FaceDownDetector faceDownDetector, ScreenUndimDetector screenUndimDetector,
                    Executor executor, WakelockMapper wakelockMapper) {
                return mNotifierMock;
            }

            @Override
            SuspendBlocker createSuspendBlocker(PowerManagerService service, String name) {
                return super.createSuspendBlocker(service, name);
            }

            @Override
            BatterySaverStateMachine createBatterySaverStateMachine(Object lock, Context context) {
                return mBatterySaverStateMachineMock;
            }

            @Override
            NativeWrapper createNativeWrapper() {
                return mNativeWrapperMock;
            }

            @Override
            WirelessChargerDetector createWirelessChargerDetector(
                    SensorManager sensorManager, SuspendBlocker suspendBlocker, Handler handler) {
                return mWirelessChargerDetectorMock;
            }

            @Override
            AmbientDisplayConfiguration createAmbientDisplayConfiguration(Context context) {
                return mAmbientDisplayConfigurationMock;
            }

            @Override
            InattentiveSleepWarningController createInattentiveSleepWarningController() {
                return mInattentiveSleepWarningControllerMock;
            }

            @Override
            public SystemPropertiesWrapper createSystemPropertiesWrapper() {
                return mSystemPropertiesMock;
            }

            @Override
            PowerManagerService.Clock createClock() {
                return clock;
            }

            @Override
            Handler createHandler(Looper looper, Handler.Callback callback) {
                mHandler = new TestHandler(mTestLooper.getLooper(), callback);
                return mHandler;
            }

            @Override
            void invalidateIsInteractiveCaches() {
                try {
                    mInvalidateInteractiveCachesMock.call();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            LowPowerStandbyController createLowPowerStandbyController(Context context,
                    Looper looper) {
                return mLowPowerStandbyControllerMock;
            }

            @Override
            PowerManagerService.PermissionCheckerWrapper createPermissionCheckerWrapper() {
                return mPermissionCheckerWrapperMock;
            }

            @Override
            PowerManagerService.PowerPropertiesWrapper createPowerPropertiesWrapper() {
                return mPowerPropertiesWrapper;
            }

            @Override
            DeviceConfigParameterProvider createDeviceConfigParameterProvider() {
                return mDeviceParameterProvider;
            }

            @Override
            WakelockMapper getWakelockMapper() {
                return mWakelockMapper;
            }

            @Override
            FaceDownDetector createFaceDownDetector(Consumer<Boolean> onFlip) {
                return mFaceDownDetector;
            }
        });
        return mService;
    }

    @After
    public void tearDown() throws Exception {
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .dropShellPermissionIdentity();
        LocalServices.removeServiceForTest(LightsManager.class);
        LocalServices.removeServiceForTest(DisplayManagerInternal.class);
        LocalServices.removeServiceForTest(BatteryManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        FakeSettingsProvider.clearSettingsProvider();
    }

    private void setMockDisplays(DisplayInfo... infos) {
        // DisplayManagerInternal.getDisplayInfo
        for (DisplayInfo info : infos) {
            when(mDisplayManagerInternalMock.getDisplayInfo(info.displayId))
                    .thenReturn(info);
        }
        // DisplayManagerInternal.getGroupIdsByDisplayIds
        when(mDisplayManagerInternalMock.getGroupIdsByDisplayIds())
                .thenAnswer(inv -> {
                    var res = new SparseIntArray(1);
                    for (DisplayInfo info : infos) {
                        res.put(info.displayId, info.displayGroupId);
                    }
                    return res;
                });
        // DisplayManagerInternal.getDisplayIdsForGroup
        when(mDisplayManagerInternalMock.getDisplayIdsForGroup(anyInt()))
                .thenAnswer(inv -> {
                    final int groupId = inv.getArgument(0);
                    return Arrays.stream(infos)
                        .filter(d -> d.displayGroupId == groupId)
                        .mapToInt(d -> d.displayId)
                        .toArray();
                });
    }

    private void setMockDreamManager() {
        doAnswer(inv -> {
            when(mDreamManagerInternalMock.isDreaming()).thenReturn(true);
            return null;
        }).when(mDreamManagerInternalMock).startDream(anyBoolean(), anyInt());
        doAnswer(inv -> {
            when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
            return null;
        }).when(mDreamManagerInternalMock).stopDream(anyBoolean(), anyInt());
    }

    private static DisplayInfo createDisplayInfo(int displayId, int displayGroupId) {
        final DisplayInfo info = new DisplayInfo();
        info.displayId = displayId;
        info.displayGroupId = displayGroupId;
        return info;
    }

    /**
     * Creates a mock and registers it to {@link LocalServices}.
     */
    private static <T> void addLocalServiceMock(Class<T> clazz, T mock) {
        LocalServices.removeServiceForTest(clazz);
        LocalServices.addService(clazz, mock);
    }

    private void startSystem() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        // Grab the BatteryReceiver
        var batCaptor = ArgumentCaptor.forClass(BatteryReceiver.class);
        IntentFilter batFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        batFilter.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        verify(mContextSpy).registerReceiver(batCaptor.capture(),
                argThat(new IntentFilterMatcher(batFilter)), isNull(), isA(Handler.class));
        mBatteryReceiver = batCaptor.getValue();

        // Grab the UserSwitchedReceiver
        var userSwitchedCaptor = ArgumentCaptor.forClass(UserSwitchedReceiver.class);
        IntentFilter usFilter = new IntentFilter(Intent.ACTION_USER_SWITCHED);
        verify(mContextSpy).registerReceiver(userSwitchedCaptor.capture(),
                argThat(new IntentFilterMatcher(usFilter)), isNull(), isA(Handler.class));
        mUserSwitchedReceiver = userSwitchedCaptor.getValue();

        // Grab the DreamManagerStateListener and DreamManagerPolicyListener
        var dmslCaptor = ArgumentCaptor.forClass(DreamManagerStateListener.class);
        var dmplCaptor = ArgumentCaptor.forClass(DreamManagerPolicyListener.class);
        verify(mDreamManagerInternalMock).registerDreamManagerStateListener(dmslCaptor.capture());
        verify(mDreamManagerInternalMock).registerDreamManagerPolicyListener(dmplCaptor.capture());
        mDreamStateListener = dmslCaptor.getValue();
        mDreamPolicyListener = dmplCaptor.getValue();

        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
    }

    private void forceSleep() {
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);
    }

    private void forceDream() {
        mService.getBinderServiceInstance().nap(mClock.now(), DREAM_START_REASON_UNKNOWN);
    }

    private void forceAwake() {
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_UNKNOWN, "testing IPowerManager.wakeUp()", "pkg.name");
    }

    private void forceDozing() {
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
    }

    private void setPluggedIn(boolean isPluggedIn) {
        // Set the callback to return the new state
        when(mBatteryManagerInternalMock.isPowered(anyInt()))
                .thenReturn(isPluggedIn);
        // Trigger PowerManager to reread the plug-in state
        mBatteryReceiver.onReceive(mContextSpy, new Intent(Intent.ACTION_BATTERY_CHANGED));
    }

    private void setBatteryLevel(int batteryLevel) {
        when(mBatteryManagerInternalMock.getBatteryLevel())
                .thenReturn(batteryLevel);
        mBatteryReceiver.onReceive(mContextSpy, new Intent(Intent.ACTION_BATTERY_CHANGED));
    }

    private void setBatteryHealth(int batteryHealth) {
        when(mBatteryManagerInternalMock.getBatteryHealth())
                .thenReturn(batteryHealth);
        mBatteryReceiver.onReceive(mContextSpy, new Intent(Intent.ACTION_BATTERY_CHANGED));
    }

    private void setDocked(boolean isDocked) {
        ArgumentCaptor<BroadcastReceiver> dockReceiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        IntentFilter filter = new IntentFilter(Intent.ACTION_DOCK_EVENT);
        verify(mContextSpy).registerReceiver(dockReceiverCaptor.capture(),
                argThat(new IntentFilterMatcher(filter)), isNull(), isA(Handler.class));
        Intent dockIntent = new Intent(Intent.ACTION_DOCK_EVENT);
        dockIntent.putExtra(Intent.EXTRA_DOCK_STATE,
                isDocked ? Intent.EXTRA_DOCK_STATE_DESK : Intent.EXTRA_DOCK_STATE_UNDOCKED);
        dockReceiverCaptor.getValue().onReceive(mContextSpy, dockIntent);
    }

    private void setAttentiveTimeout(int attentiveTimeoutMillis) {
        Settings.Secure.putInt(
                mContextSpy.getContentResolver(), Settings.Secure.ATTENTIVE_TIMEOUT,
                attentiveTimeoutMillis);
    }

    private void setAttentiveWarningDuration(int attentiveWarningDurationMillis) {
        when(mResourcesSpy.getInteger(
                com.android.internal.R.integer.config_attentiveWarningDuration))
                .thenReturn(attentiveWarningDurationMillis);
    }

    private void setMinimumScreenOffTimeoutConfig(int minimumScreenOffTimeoutConfigMillis) {
        when(mResourcesSpy.getInteger(
                com.android.internal.R.integer.config_minimumScreenOffTimeout))
                .thenReturn(minimumScreenOffTimeoutConfigMillis);
    }

    private void setDreamsActivateOnSleep(boolean enabled) {
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP, enabled ? 1 : 0);
    }

    private void setDreamsDisabledByAmbientModeSuppressionConfig(boolean disable) {
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig))
                .thenReturn(disable);
    }

    private void setDreamsBatteryLevelDrainConfig(int threshold) {
        when(mResourcesSpy.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelDrainCutoff)).thenReturn(
                threshold);
    }

    private void setDreamsBatteryLevelMinimumWhenPoweredConfig(int threshold) {
        when(mResourcesSpy.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenPowered))
                .thenReturn(threshold);
    }

    private void setDreamsBatteryLevelMinimumWhenNotPoweredConfig(int threshold) {
        when(mResourcesSpy.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered))
                .thenReturn(threshold);
    }

    private void advanceTime(long timeMs) {
        mClock.fastForward(timeMs);
        mTestLooper.dispatchAll();
    }

    private void setBatterySaverSupported() {
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_batterySaverSupported)).thenReturn(
                mIsBatterySaverSupported);
    }

    private void setScreenTimeoutOverrideConfig(int screenTimeoutOverrideConfig) {
        when(mResourcesSpy.getInteger(
                com.android.internal.R.integer.config_screenTimeoutOverride))
                .thenReturn(screenTimeoutOverrideConfig);
    }

    private void setDreamPolicyAllowedAlways() {
        mDreamPolicyListener.onDreamPolicyChanged(
                new DreamPolicy(/* shouldRequestOnScreenTimeout= */ true,
                        /* shouldKeepDreamingWhenUnplugged= */ true,
                        /* isDreamEnabled= */ true,
                        /* dreamRestrictions= */ 0));
    }

    private void setDreamPolicyAllowedNever() {
        mDreamPolicyListener.onDreamPolicyChanged(
                new DreamPolicy(/* shouldRequestOnScreenTimeout= */ false,
                        /* shouldKeepDreamingWhenUnplugged= */ false,
                        /* isDreamEnabled= */ false,
                        /* dreamRestrictions= */ 0));
    }

    private void setDreamPolicyAllowedWithRestrictions(int restrictions) {
        mDreamPolicyListener.onDreamPolicyChanged(
                new DreamPolicy(/* shouldRequestOnScreenTimeout= */ true,
                        /* shouldKeepDreamingWhenUnplugged= */ true,
                        /* isDreamEnabled= */ true,
                        restrictions));
    }

    private void setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(boolean enabled) {
        mDreamPolicyListener.onDreamPolicyChanged(
                new DreamPolicy(/* shouldRequestOnScreenTimeout= */ true,
                        /* shouldKeepDreamingWhenUnplugged= */ enabled,
                        /* isDreamEnabled= */ true,
                        /* dreamRestrictions= */ 0));
    }

    @Test
    public void testCreateService_initializesNativeServiceAndSetsPowerModes() {
        PowerManagerService service = createService();
        verify(mNativeWrapperMock).nativeInit(same(service));
        verify(mNativeWrapperMock).nativeSetPowerMode(eq(Mode.INTERACTIVE), eq(true));
        verify(mNativeWrapperMock).nativeSetPowerMode(eq(Mode.DOUBLE_TAP_TO_WAKE), eq(false));
    }

    @Test
    public void testGetLastShutdownReasonInternal() {
        when(mSystemPropertiesMock.get(eq(SYSTEM_PROPERTY_REBOOT_REASON), any())).thenReturn(
                "shutdown,thermal");
        createService();
        int reason = mService.getLastShutdownReasonInternal();
        assertThat(reason).isEqualTo(PowerManager.SHUTDOWN_REASON_THERMAL_SHUTDOWN);
    }

    @Test
    public void testWakefulnessAwake_InitialValue() {
        createService();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testWakefulnessSleep_NoDozeSleepFlag() {
        createService();
        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        // Take a nap and verify.
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testSleepDelegate_delegateHandlesSleep_skipsPowerGroupSleep() {
        createService();
        startSystem();
        forceDozing();
        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.sleep(anyLong(), anyInt(), anyInt())).thenReturn(true);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);

        verify(wakeUpDelegate).sleep(
                mClock.now(), PowerManager.GO_TO_SLEEP_REASON_APPLICATION, Binder.getCallingUid());
        // Had the regular sleep happened, the wakefulness would have been WAKEFULNESS_ASLEEP,
        // because the GO_TO_SLEEP_FLAG_NO_DOZE flag is set.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testSleepDelegate_delegateDoesNotHandleSleep_performsRegularlSleep() {
        createService();
        startSystem();
        forceDozing();
        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.sleep(anyLong(), anyInt(), anyInt())).thenReturn(false);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);

        verify(wakeUpDelegate).sleep(
                mClock.now(), PowerManager.GO_TO_SLEEP_REASON_APPLICATION, Binder.getCallingUid());
        // The WAKEFULNESS_ASLEEP state shows that the regular sleep happened (wakefulness
        // transitioned from WAKEFULNESS_DOZING to WAKEFULNESS_ASLEEP due to
        // the GO_TO_SLEEP_FLAG_NO_DOZE flag.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testSleepDelegate_nullDelegateSet_performsRegularlSleep() {
        createService();
        startSystem();
        forceDozing();
        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.sleep(anyLong(), anyInt(), anyInt())).thenReturn(true);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);
        mService.getLocalServiceInstance().setWakeUpDelegate(null);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);

        verifyNoInteractions(wakeUpDelegate);
        // The WAKEFULNESS_ASLEEP state shows that the regular sleep happened (wakefulness
        // transitioned from WAKEFULNESS_DOZING to WAKEFULNESS_ASLEEP due to
        // the GO_TO_SLEEP_FLAG_NO_DOZE flag.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @DisableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testSleepDelegate_interactiveDozeDisabled_performsRegularSleep() {
        createService();
        startSystem();
        forceDozing();
        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.sleep(anyLong(), anyInt(), anyInt())).thenReturn(true);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);

        verifyNoInteractions(wakeUpDelegate);
        // The WAKEFULNESS_ASLEEP state shows that the regular sleep happened (wakefulness
        // transitioned from WAKEFULNESS_DOZING to WAKEFULNESS_ASLEEP due to
        // the GO_TO_SLEEP_FLAG_NO_DOZE flag.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testSleepDelegate_delegateImpactsOnlyPrimaryPowerGroup() {
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        createService();
        startSystem();
        // Start with WAKEFULNESS_DOZING state.
        forceDozing();
        // Setup the non default power group
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
        DisplayInfo displayInfo = mock(DisplayInfo.class);
        displayInfo.displayId = displayInNonDefaultGroup;
        displayInfo.displayGroupId = nonDefaultPowerGroupId;
        setMockDisplays(displayInfo);
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);
        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.sleep(anyLong(), anyInt(), anyInt())).thenReturn(true);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);

        // The default group's wakefulness remains WAKEFULNESS_DOZING, since the delegate handled
        // the sleep event.
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        // The non default group's wakefulness changed to WAKEFULNESS_ASLEEP, since the group is not
        // impacted by the delegate's handling.
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testWakefulnessAwakeShowKeyguard_SoftSleepFlag_NoWakelocks() {
        createService();
        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Take a nap and verify we stay awake and the keyguard is requested
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_SOFT_SLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        verify(mNotifierMock).showDismissibleKeyguard();
    }

    @Test
    public void testWakefulnessSleep_SoftSleepFlag_WithPartialWakelock() {
        createService();
        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Take a nap and verify do not sleep
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_SOFT_SLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        verify(mNotifierMock).showDismissibleKeyguard();
    }

    @Test
    public void testWakefulnessSleep_SoftSleepFlag_WithFullWakelock() {
        createService();
        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.FULL_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Take a nap and verify we stay awake.
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_SOFT_SLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testWakefulnessSleep_SoftSleepFlag_WithScreenBrightWakelock() {
        createService();
        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Take a nap and verify we stay awake.
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_SOFT_SLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testPartialSleepWakelock_keepsDeviceAsleep() {
        createService();
        startSystem();
        final String packageName = "pkg.name";
        manageSleeplockPermission(true);

        // Go to sleep (force full sleep - not doze)
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);
        advanceTime(1000);

        assertWithMessage("Device is not setup as asleep")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // Grab a wakelock
        final String tag = "sleeplock1";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // try to wake up, should fail to wake
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_WAKE_KEY, "", "");
        advanceTime(1000);

        assertWithMessage("Device did not stay asleep")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        mService.getBinderServiceInstance().releaseWakeLock(token, /* flags= */ 0);
    }

    @Test
    public void testPartialSleepWakelock_isRememberedFromAwakeToAsleep() {
        createService();
        startSystem();
        manageSleeplockPermission(true);

        assertWithMessage("Device is not setup as awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag = "sleeplock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);
        advanceTime(1000);

        assertWithMessage("Device did not go to sleep")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // try to wake up, should fail to wake
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_WAKE_KEY, "", "");
        advanceTime(1000);

        assertWithMessage("Device did not stay asleep")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);
        mService.getBinderServiceInstance().releaseWakeLock(token, /* flags= */ 0);

    }

    @Test
    public void testPartialSleepWakelock_ignoresOtherWakingWakelocks() {
        createService();
        startSystem();
        manageSleeplockPermission(true);

        // Go to sleep (force full sleep - not doze)
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);
        advanceTime(1000);

        assertWithMessage("Device is not setup as asleep")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // Grab a wakelock
        final String tag = "sleeplock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);
        advanceTime(1000);

        // Grab a wakelock that should wake the device
        final String tag2 = "fullAndCausesWakeup";
        final IBinder token2 = new Binder();
        final int flags2 = PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
        mService.getBinderServiceInstance().acquireWakeLock(token2, flags2, tag2, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        assertWithMessage("Sleeplock did not supersede full wakelock with acquire")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testPartialSleepWakelock_requestNewWakefulnessKeepsDeviceAsleep() {
        createService();
        startSystem();
        manageSleeplockPermission(true);

        // Go to sleep (force full sleep - not doze)
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);
        advanceTime(1000);

        assertWithMessage("Device is not setup as asleep")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // Grab a wakelock
        final String tag = "sleeplock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);
        advanceTime(1000);

        // test switch to doze
        mService.dozePowerGroupLocked(Display.DEFAULT_DISPLAY_GROUP, mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_SLEEP_BUTTON, 1000, true);
        advanceTime(1000);

        assertWithMessage("Device did not stay - switch to doze")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // test switch to awake
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_WAKE_KEY, "", "");
        advanceTime(1000);

        assertWithMessage("Device did not stay asleep - switch to awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // test switch to dream
        mService.dreamPowerGroupLocked(
                Display.DEFAULT_DISPLAY_GROUP,
                mClock.now(),
                /* uid= */ 1000,
                /* allowWake= */ true,
                DREAM_START_REASON_UNKNOWN);
        advanceTime(1000);

        assertWithMessage("Device did not stay asleep - switch to dream")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_ASLEEP);

        mService.getBinderServiceInstance().releaseWakeLock(token, /* flags= */ 0);
    }

    @Test
    public void testPartialSleepWakelock_allowsTransitionToDozeWhenAwake() {
        createService();
        startSystem();
        manageSleeplockPermission(true);

        assertWithMessage("Device is not setup as awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);

        final String tag = "sleeplock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);
        advanceTime(1000);

        // Transition to doze while awake (e.g. on screen timeout)
        mService.dozePowerGroupLocked(Display.DEFAULT_DISPLAY_GROUP, mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_TIMEOUT, 1000,
                /* allowSleepToDozeTransition= */ false);
        advanceTime(1000);

        assertWithMessage("Device did not transition to dozing while awake with sleeplock")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_DOZING);

        mService.getBinderServiceInstance().releaseWakeLock(token, /* flags= */ 0);
    }

    @Test
    public void testPartialSleepWakelock_allowsTransitionToDreamWhenAwake() {
        createService();
        startSystem();
        manageSleeplockPermission(true);
        setDreamPolicyAllowedAlways();

        assertWithMessage("Device is not setup as awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);

        final String tag = "sleeplock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);
        advanceTime(1000);

        // Transition to dream while awake (e.g. on screen timeout with dream enabled)
        mService.dreamPowerGroupLocked(Display.DEFAULT_DISPLAY_GROUP,
                mClock.now(), /* uid= */ 1000, /* allowWake= */ false, DREAM_START_REASON_UNKNOWN);
        advanceTime(1000);

        assertWithMessage("Device did not transition to dreaming while awake with sleeplock")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_DREAMING);

        mService.getBinderServiceInstance().releaseWakeLock(token, /* flags= */ 0);
    }

    @Test
    public void testPartialSleepWakelock_multiplePowerGroups() {
        manageSleeplockPermission(true);
        // setup
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        // Verify all displays are awake.
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Transition default display to sleep, and verify the global wakefulness
        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_ASLEEP, eventTime1,
                0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        advanceTime(1000);

        // assert that default group is asleep
        assertWithMessage("Global wakefulness is not awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Default group is not asleep")
                .that(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertWithMessage("Secondary group is not awake")
                .that(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // grab sleeplock on default group
        // Grab a wakelock
        final String tag = "sleeplock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.DEFAULT_DISPLAY,
                null /* callback */);
        advanceTime(1000);

        // try to wake default group
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_WAKE_KEY, "", "");

        advanceTime(1000);


        // verify default group is still asleep + secondary display is awake
        assertWithMessage("Global wakefulness is not awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Default group is not asleep")
                .that(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertWithMessage("Secondary group is not awake")
                .that(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        mService.getBinderServiceInstance().releaseWakeLock(token, /* flags= */ 0);
    }

    @Test
    public void testWakeup_multiplePowerGroups_wakesupAdjacentGroups() {
        // setup
        final int nonDefaultAdjacentPowerGroup = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultNonAdjacentPowerGroup = Display.DEFAULT_DISPLAY_GROUP + 2;

        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultAdjacentPowerGroup))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultAdjacentPowerGroup);
        listener.get().onDisplayGroupAdded(nonDefaultNonAdjacentPowerGroup);


        // Verify all displays are awake.
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultAdjacentPowerGroup))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultNonAdjacentPowerGroup))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Transition all the groups to sleep, and verify the global wakefulness
        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_ASLEEP, eventTime1,
                0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        mService.setWakefulnessLocked(nonDefaultAdjacentPowerGroup, WAKEFULNESS_ASLEEP, eventTime1,
                0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        mService.setWakefulnessLocked(nonDefaultNonAdjacentPowerGroup, WAKEFULNESS_ASLEEP,
                eventTime1, 0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);

        advanceTime(1000);

        // assert that default group is asleep
        assertWithMessage("Global wakefulness is not awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_DOZING);

        // Wake default and default adjacent
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_WAKE_KEY, "", "");

        advanceTime(1000);

        // verify default group is still asleep + secondary display is awake
        assertWithMessage("Default group is not asleep")
                .that(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Secondary group is not awake")
                .that(mService.getWakefulnessLocked(nonDefaultAdjacentPowerGroup))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Secondary group is not awake")
                .that(mService.getWakefulnessLocked(nonDefaultNonAdjacentPowerGroup))
                .isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testPartialSleepWakelock_multiplePowerGroups_sleepNonDefault() {
        manageSleeplockPermission(true);
        // setup
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        final DisplayInfo infoSecondary =
                createDisplayInfo(nonDefaultPowerGroupId, nonDefaultPowerGroupId);
        setMockDisplays(mDefaultDisplayInfo, infoSecondary);
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        // Verify all displays are awake.
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Transition secondary display to sleep, and verify the global wakefulness
        mService.setWakefulnessLocked(nonDefaultPowerGroupId, WAKEFULNESS_ASLEEP, eventTime1,
                0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        advanceTime(1000);

        // assert that non default group is asleep
        assertWithMessage("Global wakefulness is not awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Default group is not awake")
                .that(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Secondary group is not asleep")
                .that(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // grab sleeplock on non default group
        // Grab a wakelock
        final String tag = "sleeplock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_SLEEP_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, displayInNonDefaultGroup,
                null /* callback */);
        advanceTime(1000);

        // try to wake non default group
        mService.getBinderServiceInstance().wakeUpWithDisplayId(mClock.now(),
                PowerManager.WAKE_REASON_WAKE_KEY, "", "",
                displayInNonDefaultGroup);

        advanceTime(1000);

        // verify non default group is still asleep + default display is awake
        assertWithMessage("Global wakefulness is not awake")
                .that(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Default group is not awake")
                .that(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertWithMessage("Secondary group is not asleep")
                .that(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        mService.getBinderServiceInstance().releaseWakeLock(token, /* flags= */ 0);
    }


    @Test
    public void testWakefulnessSleep_SoftSleepFlag_WithScreenDimWakelock() {
        createService();
        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_DIM_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Take a nap and verify we stay awake.
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                PowerManager.GO_TO_SLEEP_FLAG_SOFT_SLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableCompatChanges({PowerManagerService.REQUIRE_TURN_SCREEN_ON_PERMISSION})
    public void testWakefulnessAwake_AcquireCausesWakeup_turnScreenOnAllowed() {
        createService();
        startSystem();
        forceSleep();

        IBinder token = new Binder();
        String tag = "acq_causes_wakeup";
        String packageName = "pkg.name";
        AttributionSource attrSrc = new AttributionSource(Binder.getCallingUid(),
                packageName, /* attributionTag= */ null);

        doReturn(PermissionChecker.PERMISSION_GRANTED).when(
                mPermissionCheckerWrapperMock).checkPermissionForDataDelivery(any(),
                eq(android.Manifest.permission.TURN_SCREEN_ON), anyInt(), eq(attrSrc), anyString());

        // First, ensure that a normal full wake lock does not cause a wakeup
        int flags = PowerManager.FULL_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);

        // Ensure that the flag does *NOT* work with a partial wake lock.
        flags = PowerManager.PARTIAL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);

        // Verify that flag forces a wakeup when paired to a FULL_WAKE_LOCK
        flags = PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
    }

    @Test
    @DisableCompatChanges({PowerManagerService.REQUIRE_TURN_SCREEN_ON_PERMISSION})
    public void testWakefulnessAwake_AcquireCausesWakeupOldSdk_turnScreenOnAllowed() {
        createService();
        startSystem();
        forceSleep();

        IBinder token = new Binder();
        String tag = "acq_causes_wakeup";
        String packageName = "pkg.name";
        AttributionSource attrSrc = new AttributionSource(Binder.getCallingUid(),
                packageName, /* attributionTag= */ null);

        // verify that the wakeup is allowed for apps targeting older sdks, and therefore won't have
        // the TURN_SCREEN_ON permission granted
        doReturn(PermissionChecker.PERMISSION_HARD_DENIED).when(
                mPermissionCheckerWrapperMock).checkPermissionForDataDelivery(any(),
                eq(android.Manifest.permission.TURN_SCREEN_ON), anyInt(), eq(attrSrc), anyString());

        doReturn(false).when(mPowerPropertiesWrapper).waive_target_sdk_check_for_turn_screen_on();

        int flags = PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
    }

    @Test
    @EnableCompatChanges({PowerManagerService.REQUIRE_TURN_SCREEN_ON_PERMISSION})
    public void testWakefulnessAwake_AcquireCausesWakeup_turnScreenOnDenied() {
        createService();
        startSystem();
        forceSleep();

        IBinder token = new Binder();
        String tag = "acq_causes_wakeup";
        String packageName = "pkg.name";
        AttributionSource attrSrc = new AttributionSource(Binder.getCallingUid(),
                packageName, /* attributionTag= */ null);
        doReturn(PermissionChecker.PERMISSION_HARD_DENIED).when(
                mPermissionCheckerWrapperMock).checkPermissionForDataDelivery(any(),
                eq(android.Manifest.permission.TURN_SCREEN_ON), anyInt(), eq(attrSrc), anyString());

        doReturn(false).when(mPowerPropertiesWrapper).waive_target_sdk_check_for_turn_screen_on();
        doReturn(false).when(mPowerPropertiesWrapper).permissionless_turn_screen_on();

        // Verify that flag has no effect when TURN_SCREEN_ON is not allowed for apps targeting U+
        int flags = PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
    }

    @Test
    @EnableCompatChanges({PowerManagerService.REQUIRE_TURN_SCREEN_ON_PERMISSION})
    public void testWakefulnessAwake_AcquireCausesWakeupOldSdk_turnScreenOnDenied() {
        createService();
        startSystem();
        forceSleep();

        IBinder token = new Binder();
        String tag = "acq_causes_wakeup";
        String packageName = "pkg.name";
        AttributionSource attrSrc = new AttributionSource(Binder.getCallingUid(),
                packageName, /* attributionTag= */ null);
        doReturn(PermissionChecker.PERMISSION_HARD_DENIED).when(
                mPermissionCheckerWrapperMock).checkPermissionForDataDelivery(any(),
                eq(android.Manifest.permission.TURN_SCREEN_ON), anyInt(), eq(attrSrc), anyString());

        doReturn(true).when(mPowerPropertiesWrapper).waive_target_sdk_check_for_turn_screen_on();

        // Verify that flag has no effect when TURN_SCREEN_ON is not allowed for apps targeting U+
        int flags = PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        if (PowerProperties.permissionless_turn_screen_on().orElse(false)) {
            assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        } else {
            assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        }
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
    }

    @Test
    public void testWakefulnessAwake_IPowerManagerWakeUp() {
        createService();
        startSystem();
        forceSleep();
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_UNKNOWN, "testing IPowerManager.wakeUp()", "pkg.name");
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testAcquireWakeLock_restrictedPccUID_silentlyIgnored() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.restricted.pcc";

        // Mock restricted PCC UID
        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), eq(packageName)))
                .thenReturn(true);

        clearInvocations(mNativeWrapperMock);
        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        // Since it is silently ignored, the wakelock should not be added to the lists.
        // Verify NativeWrapper.nativeAcquireSuspendBlocker was not called
        verify(mNativeWrapperMock, never())
                .nativeAcquireSuspendBlocker(anyString());
    }

    @Test
    @DisableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testAcquireWakeLock_restrictedPccUID_flagDisabled_doesNotIgnore() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.restricted.pcc";

        // Let's use anyInt() here
        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), eq(packageName)))
                .thenReturn(true);

        clearInvocations(mNativeWrapperMock);
        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        // Since the flag is disabled, the wakelock request should NOT be ignored.
        // It will correctly fall through and acquire the wakelock.
        verify(mNativeWrapperMock).nativeAcquireSuspendBlocker(anyString());
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testAcquireWakeLock_notRestrictedPccUID_doesNotIgnore() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.not.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(false);

        clearInvocations(mNativeWrapperMock);
        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        verify(mNativeWrapperMock).nativeAcquireSuspendBlocker(anyString());
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testUpdateWakeLockCallback_restrictedPccUID_silentlyIgnored() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(true);

        // We acquire the wake lock first so that the lock is in the registry.
        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        IWakeLockCallback callback = mock(IWakeLockCallback.class);
        final IBinder callbackBinder = mock(Binder.class);
        when(callback.asBinder()).thenReturn(callbackBinder);

        clearInvocations(mNotifierMock);
        mService.getBinderServiceInstance().updateWakeLockCallback(lock, callback);

        verify(mNotifierMock, never()).onWakeLockChanging(anyInt(), anyString(), anyString(),
                anyInt(), anyInt(), any(), any(), any(),
                anyInt(), anyString(), anyString(), anyInt(), anyInt(), any(), any(),
                any(), anyBoolean(), anyBoolean(), anyInt());
    }

    @Test
    @DisableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testUpdateWakeLockCallback_restrictedPccUID_flagDisabled_doesNotIgnore() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(true);

        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        IWakeLockCallback callback = mock(IWakeLockCallback.class);
        final IBinder callbackBinder = mock(Binder.class);
        when(callback.asBinder()).thenReturn(callbackBinder);

        clearInvocations(mNotifierMock);
        mService.getBinderServiceInstance().updateWakeLockCallback(lock, callback);

        verify(mNotifierMock).onWakeLockChanging(anyInt(), eq("wakelock1"), eq(packageName),
                anyInt(), anyInt(), any(), any(), any(),
                anyInt(), eq("wakelock1"), eq(packageName), anyInt(), anyInt(), any(), any(),
                same(callback), anyBoolean(), anyBoolean(), anyInt());
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testUpdateWakeLockCallback_notRestrictedPccUID_doesNotIgnore() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.not.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(false);

        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        IWakeLockCallback callback = mock(IWakeLockCallback.class);
        final IBinder callbackBinder = mock(Binder.class);
        when(callback.asBinder()).thenReturn(callbackBinder);

        clearInvocations(mNotifierMock);
        mService.getBinderServiceInstance().updateWakeLockCallback(lock, callback);

        verify(mNotifierMock).onWakeLockChanging(anyInt(), eq("wakelock1"), eq(packageName),
                anyInt(), anyInt(), any(), any(), any(),
                anyInt(), eq("wakelock1"), eq(packageName), anyInt(), anyInt(), any(), any(),
                same(callback), anyBoolean(), anyBoolean(), anyInt());
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testReleaseWakeLock_restrictedPccUID_silentlyIgnored() {
        createService();
        startSystem();

        final IBinder lock = new Binder();

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), eq(null)))
                .thenReturn(true);

        clearInvocations(mNativeWrapperMock);
        mService.getBinderServiceInstance().releaseWakeLock(lock, 0 /* flags */);

        // Since it is silently ignored, verify nativeReleaseSuspendBlocker was not called
        verify(mNativeWrapperMock, never())
                .nativeReleaseSuspendBlocker(anyString());
    }

    @Test
    @DisableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testReleaseWakeLock_restrictedPccUID_flagDisabled_doesNotIgnore() {
        createService();
        startSystem();

        // We must successfully acquire a wake lock first so releaseWakeLockInternal finds it
        final IBinder lock = new Binder();
        final String packageName = "com.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(true);

        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        clearInvocations(mNativeWrapperMock);
        mService.getBinderServiceInstance().releaseWakeLock(lock, 0 /* flags */);

        // Since the flag is disabled, the restricted check bypass will be skipped.
        // It falls through, successfully finds it in the local registry, and releases it natively.
        verify(mNativeWrapperMock).nativeReleaseSuspendBlocker(anyString());
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testReleaseWakeLock_notRestrictedPccUID_doesNotIgnore() {
        createService();
        startSystem();

        // We must successfully acquire a wake lock first so releaseWakeLockInternal finds it
        final IBinder lock = new Binder();
        final String packageName = "com.not.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(false);

        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        clearInvocations(mNativeWrapperMock);
        mService.getBinderServiceInstance().releaseWakeLock(lock, 0 /* flags */);

        verify(mNativeWrapperMock).nativeReleaseSuspendBlocker(anyString());
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testUpdateWakeLockWorkSource_restrictedPccUID_silentlyIgnored() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(true);

        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        clearInvocations(mNotifierMock);
        mService.getBinderServiceInstance()
                .updateWakeLockWorkSource(lock, new WorkSource(), "hist");

        verify(mNotifierMock, never()).onWakeLockChanging(anyInt(), anyString(), anyString(),
                anyInt(), anyInt(), any(), any(), any(),
                anyInt(), anyString(), anyString(), anyInt(), anyInt(), any(), any(),
                any(), anyBoolean(), anyBoolean(), anyInt());
    }

    @Test
    @DisableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testUpdateWakeLockWorkSource_restrictedPccUID_flagDisabled_doesNotIgnore() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(true);

        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        clearInvocations(mNotifierMock);
        WorkSource newWorkSource = new WorkSource(4321);
        mService.getBinderServiceInstance()
                .updateWakeLockWorkSource(lock, newWorkSource, "hist");

        verify(mNotifierMock).onWakeLockChanging(anyInt(), eq("wakelock1"), eq(packageName),
                anyInt(), anyInt(), any(), any(), any(),
                anyInt(), eq("wakelock1"), eq(packageName), anyInt(), anyInt(), eq(newWorkSource),
                any(), any(), anyBoolean(), anyBoolean(), anyInt());
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testUpdateWakeLockWorkSource_notRestrictedPccUID_doesNotIgnore() {
        createService();
        startSystem();

        final IBinder lock = new Binder();
        final String packageName = "com.not.restricted.pcc";

        when(mPccSandboxManagerInternalMock.isRestrictedPccUid(anyInt(), any()))
                .thenReturn(false);

        mService.getBinderServiceInstance().acquireWakeLock(lock,
                PowerManager.PARTIAL_WAKE_LOCK, "wakelock1", packageName, null, "history1",
                Display.INVALID_DISPLAY, null);

        clearInvocations(mNotifierMock);
        WorkSource newWorkSource = new WorkSource(4321);
        mService.getBinderServiceInstance()
                .updateWakeLockWorkSource(lock, newWorkSource, "hist");

        verify(mNotifierMock).onWakeLockChanging(anyInt(), eq("wakelock1"), eq(packageName),
                anyInt(), anyInt(), any(), any(), any(),
                anyInt(), eq("wakelock1"), eq(packageName), anyInt(), anyInt(), eq(newWorkSource),
                any(), any(), anyBoolean(), anyBoolean(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testWakeUpDelegate_delegateHandlesWakeUp_skipsPowerGroupWakeUp() {
        createService();
        startSystem();
        forceSleep();

        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.wakeUp(anyLong(), anyInt(), anyString(), anyInt())).thenReturn(true);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);
        mService.getBinderServiceInstance().wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", "pkg");

        verify(wakeUpDelegate).wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", Binder.getCallingUid());
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testWakeUpDelegate_delegateDoesNotHandleWakeUp_performsRegularWakeUp() {
        createService();
        startSystem();
        forceSleep();

        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.wakeUp(anyLong(), anyInt(), anyString(), anyInt())).thenReturn(false);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);
        mService.getBinderServiceInstance().wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", "pkg");

        verify(wakeUpDelegate).wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", Binder.getCallingUid());
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testWakeUpDelegate_nullDelegateSet_performsRegularWakeUp() {
        createService();
        startSystem();
        forceSleep();

        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.wakeUp(anyLong(), anyInt(), anyString(), anyInt())).thenReturn(false);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);
        mService.getLocalServiceInstance().setWakeUpDelegate(null);
        mService.getBinderServiceInstance().wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", "pkg");

        verifyNoInteractions(wakeUpDelegate);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @DisableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testWakeUpDelegate_interactiveDozeDisabled_performsRegularWakeUp() {
        createService();
        startSystem();
        forceSleep();

        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.wakeUp(anyLong(), anyInt(), anyString(), anyInt())).thenReturn(false);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);
        mService.getBinderServiceInstance().wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", "pkg");

        verifyNoInteractions(wakeUpDelegate);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @DisableFlags(Flags.FLAG_TAP_TO_WAKE_CD)
    public void testWakeUpDelegate_delegateImpactsOnlyPrimaryPowerGroup_tapToWakeCdOff() {
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        createService();
        startSystem();
        // Setup the non default power group
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
        DisplayInfo displayInfo = mock(DisplayInfo.class);
        displayInfo.displayId = displayInNonDefaultGroup;
        displayInfo.displayGroupId = nonDefaultPowerGroupId;
        setMockDisplays(displayInfo);
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);
        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.wakeUp(anyLong(), anyInt(), anyString(), anyInt())).thenReturn(true);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
        mService.getBinderServiceInstance().wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", "pkg");

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableFlags({Flags.FLAG_TAP_TO_WAKE_CD})
    public void testWakeUpDelegate_delegateImpactsOnlyPrimaryPowerGroup_tapToWakeCdOn() {
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        createService();
        startSystem();
        // Setup the non default power group
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
        DisplayInfo displayInfo = mock(DisplayInfo.class);
        displayInfo.displayId = displayInNonDefaultGroup;
        displayInfo.displayGroupId = nonDefaultPowerGroupId;
        setMockDisplays(displayInfo);
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);
        WakeUpDelegate wakeUpDelegate = mock(WakeUpDelegate.class);
        when(wakeUpDelegate.wakeUp(anyLong(), anyInt(), anyString(), anyInt())).thenReturn(true);
        mService.getLocalServiceInstance().setWakeUpDelegate(wakeUpDelegate);

        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
        mService.getBinderServiceInstance().wakeUp(
                mClock.now(), WAKE_REASON_APPLICATION, "details", "pkg");

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @RequiresFlagsDisabled({Flags.FLAG_TAP_TO_WAKE_CD})
    public void testDisplaySleepsIfOtherActiveGroupPresent() {
        // Setup the default and the non default power groups
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);

        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        DisplayInfo displayInfo = mock(DisplayInfo.class);
        displayInfo.displayId = displayInNonDefaultGroup;
        displayInfo.displayGroupId = nonDefaultPowerGroupId;
        setMockDisplays(mDefaultDisplayInfo, displayInfo);
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        // When user interacts with non-default group, the default group transitions to
        // sleep(not doze) after its timeout
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        advanceTime(8000);
        mService.getBinderServiceInstance().userActivity(displayInNonDefaultGroup, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        advanceTime(8000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // Let both the display become non interactive. Default transitions to doze from sleep
        advanceTime(8000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        mService.getBinderServiceInstance().wakeUpWithDisplayId(mClock.now(),
                PowerManager.WAKE_REASON_CAMERA_LAUNCH, "testing IPowerManager.wakeUp()",
                "pkg.name", Display.DEFAULT_DISPLAY);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testWakefulnessPerGroup_IPowerManagerWakeUpWithDisplayId() {
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        long eventTime2 = eventTime1 + 1;
        long eventTime3 = eventTime2 + 1;
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        // Verify the global wakefulness is AWAKE
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Transition default display to doze, and verify the global wakefulness
        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_DOZING, eventTime1,
                0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Transition the display from non default power group to doze, and verify the change in
        // the global wakefulness
        mService.setWakefulnessLocked(nonDefaultPowerGroupId, WAKEFULNESS_DOZING, eventTime2,
                0, PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0, null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_DOZING);

        // Add the display in the non default power group
        setMockDisplays(mDefaultDisplayInfo,
                createDisplayInfo(displayInNonDefaultGroup, nonDefaultPowerGroupId));
        listener.get().onDisplayGroupChanged(nonDefaultPowerGroupId);

        // Wakeup the display from the non default power group
        mClock.fastForward(eventTime3);
        mService.getBinderServiceInstance().wakeUpWithDisplayId(eventTime3,
                PowerManager.WAKE_REASON_APPLICATION, "testing IPowerManager.wakeUp()",
                "pkg.name", displayInNonDefaultGroup);

        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY))
                .isEqualTo(WAKEFULNESS_DOZING);
    }

    /**
     * Tests a series of variants that control whether a device wakes-up when it is plugged in
     * or docked.
     */
    @Test
    public void testWakefulnessAwake_ShouldWakeUpWhenPluggedIn() {
        createService();
        startSystem();
        forceSleep();

        // Test 1:
        // Set config to prevent it wake up, test, verify, reset config value.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(false);
        mService.readConfigurationLocked();
        setPluggedIn(true);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);
        mService.readConfigurationLocked();

        // Test 2:
        // Turn the power off, sleep, then plug into a wireless charger.
        // Verify that we do not wake up if the phone is being plugged into a wireless charger.
        setPluggedIn(false);
        forceSleep();
        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_WIRELESS);
        when(mWirelessChargerDetectorMock.update(true /* isPowered */,
                BatteryManager.BATTERY_PLUGGED_WIRELESS)).thenReturn(false);
        setPluggedIn(true);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);

        // Test 3:
        // Do not wake up if the phone is being REMOVED from a wireless charger
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);

        // Test 4:
        // Do not wake if we are dreaming.
        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        setPluggedIn(true);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        forceSleep();

        // Test 5:
        // Don't wake if the device is configured not to wake up in theater mode (and theater
        // mode is enabled).
        Settings.Global.putInt(
                mContextSpy.getContentResolver(), Settings.Global.THEATER_MODE_ON, 1);
        mUserSwitchedReceiver.onReceive(mContextSpy, new Intent(Intent.ACTION_USER_SWITCHED));
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_allowTheaterModeWakeFromUnplug))
                .thenReturn(false);
        setPluggedIn(false);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        Settings.Global.putInt(
                mContextSpy.getContentResolver(), Settings.Global.THEATER_MODE_ON, 0);
        mUserSwitchedReceiver.onReceive(mContextSpy, new Intent(Intent.ACTION_USER_SWITCHED));

        // Test 6:
        // Don't wake up if we are Dozing away and always-on is enabled.
        when(mAmbientDisplayConfigurationMock.alwaysOnEnabled(UserHandle.USER_CURRENT))
                .thenReturn(true);
        mUserSwitchedReceiver.onReceive(mContextSpy, new Intent(Intent.ACTION_USER_SWITCHED));
        forceAwake();
        forceDozing();
        setPluggedIn(true);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);

        // Test 7:
        // Finally, take away all the factors above and ensure the device wakes up!
        forceAwake();
        forceSleep();
        setPluggedIn(false);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    /**
     * Tests that dreaming stops when undocking and not configured to keep dreaming.
     */
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldStopDreamingWhenUndocked_whenNotConfigured() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();
        mDreamPolicyListener.onKeepDreamingWhenUnpluggingChanged(false);

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_DOCK);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldStopWhenUnplugged_wakesUpWhenUndocked() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(true);

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_DOCK);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Unplug the device.
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(false);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    /**
     * Tests that dreaming continues when undocking and configured to do so.
     */
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldKeepDreamingWhenUndocked_whenConfigured() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();
        mDreamPolicyListener.onKeepDreamingWhenUnpluggingChanged(true);

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_DOCK);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldKeepDreamingWhenUnplugged_keepsDreamingWhenUndocked() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(false);

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_DOCK);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Unplug the device.
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(true);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    /**
     * Tests that dreaming stops when undocking while showing a dream that prevents it.
     */
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldStopDreamingWhenUnplugged_whenDreamPrevents() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();
        mDreamPolicyListener.onKeepDreamingWhenUnpluggingChanged(true);

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_AC);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        mDreamPolicyListener.onKeepDreamingWhenUnpluggingChanged(false);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldStopWhenUnplugged_wakesUpWhenUnplugged() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(true);

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_AC);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Unplug the device.
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(false);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldKeepDreamingWhenUnplugged_whenConfigured() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_AC);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        mDreamPolicyListener.onKeepDreamingWhenUnpluggingChanged(true);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_shouldKeepDreamingWhenUnplugged_keepsDreamingWhenUnplugged() {
        // Make sure "unplug turns on screen" is configured to true.
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_unplugTurnsOnScreen))
                .thenReturn(true);

        createService();
        startSystem();
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(false);

        when(mBatteryManagerInternalMock.getPlugType())
                .thenReturn(BatteryManager.BATTERY_PLUGGED_AC);
        setPluggedIn(true);

        forceAwake();  // Needs to be awake first before it can dream.
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Unplug the device.
        setDreamPolicyAllowedWithShouldKeepDreamingWhenUnplugged(true);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(0);
        setPluggedIn(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testWakefulnessDream_dreamPolicyAwakeRestrictionAndStayAwake_goesToDreaming() {
        Settings.Global.putInt(mContextSpy.getContentResolver(),
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN, BatteryManager.BATTERY_PLUGGED_AC);
        createService();
        startSystem();
        setPluggedIn(true); // activates stay awake while plugged in

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        setDreamPolicyAllowedWithRestrictions(DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE);
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(Flags.FLAG_DREAM_SKIP_TO_DOZE_FALLBACK_ENABLED)
    @Test
    public void testWakefulnessDream_dreamsNotAllowedAndFlagDisabled_wakesUpDevice() {
        createService();
        startSystem();
        setDreamPolicyAllowedNever();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @EnableFlags(Flags.FLAG_DREAM_SKIP_TO_DOZE_FALLBACK_ENABLED)
    @Test
    public void testWakefulnessDream_dreamsNotAllowed_goesToDozing() {
        createService();
        startSystem();
        setDreamPolicyAllowedNever();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @EnableFlags(Flags.FLAG_DREAM_SKIP_TO_DOZE_FALLBACK_ENABLED)
    @Test
    public void testWakefulnessDream_multiplePowerGroupsAndGlobalAwake_powerGroupGoesToDozing() {
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setPluggedIn(true);
        setDreamPolicyAllowedAlways();

        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Only default power group goes to dreaming.
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DREAMING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Only default power group goes to dozing.
        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Non-default power group goes to dreaming, starts dreaming and default remains dozing.
        mService.dreamPowerGroupLocked(nonDefaultPowerGroupId,
                mClock.now(), /* uid= */ 1000, /* allowWake= */ true, DREAM_START_REASON_UNKNOWN);
        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(WAKEFULNESS_DREAMING);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_DREAMING);
    }

    @Test
    public void testWakefulnessDoze_goToSleep_withAdjacentAndNonAdjacentGroups() {
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();

        // Setup the non default power groups
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
        DisplayInfo displayInfo = mock(DisplayInfo.class);
        displayInfo.displayId = displayInNonDefaultGroup;
        displayInfo.displayGroupId = nonDefaultPowerGroupId;
        setMockDisplays(mDefaultDisplayInfo, displayInfo);
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        // Setup the other non default power groups
        final int nonDefaultPowerGroupId2 = Display.DEFAULT_DISPLAY_GROUP + 2;
        int displayInNonDefaultGroup2 = 2;
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId2))
                .thenReturn(0L);
        DisplayInfo displayInfo2 = mock(DisplayInfo.class);
        displayInfo2.displayId = displayInNonDefaultGroup2;
        displayInfo2.displayGroupId = nonDefaultPowerGroupId2;
        setMockDisplays(mDefaultDisplayInfo, displayInfo, displayInfo2);
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId2);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId2))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Take a nap and verify.
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId2))
                .isEqualTo(WAKEFULNESS_AWAKE);

    }

    @Test
    public void testWakefulnessDoze_goToDozing() {
        createService();
        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Take a nap and verify.
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    public void testWakefulnessDoze_whenDreamFails_sleepsInsteadOfDoze_doesntTryToDozeAgain() {
        createService();
        startSystem();

        // Attempts to doze, but because the Dreammanager fails, falls back to sleep
        doAnswer(inv -> {
            when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
            return null;
        }).when(mDreamManagerInternalMock).startDream(anyBoolean(), anyInt());
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
        advanceTime(1000);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        clearInvocations(mDreamManagerInternalMock);

        mService.dozePowerGroupLocked(Display.DEFAULT_DISPLAY_GROUP, mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_SLEEP_BUTTON, 1000, true);

        // It wouldn't transition to Doze and attempt to call DreamManager since the dream already
        // failed the last time
        advanceTime(1000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        verify(mDreamManagerInternalMock, never()).isDreaming();
    }

    @Test
    public void testWasDeviceIdleFor_true() {
        int interval = 1000;
        createService();
        startSystem();
        mService.onUserActivity();
        advanceTime(interval + 1 /* just a little more */);
        assertThat(mService.wasDeviceIdleForInternal(interval)).isTrue();
    }

    @Test
    public void testWasDeviceIdleFor_false() {
        int interval = 1000;
        createService();
        startSystem();
        mService.onUserActivity();
        assertThat(mService.wasDeviceIdleForInternal(interval)).isFalse();
    }

    @Test
    public void testForceSuspend_putsDeviceToSleep() {
        createService();
        startSystem();

        // Verify that we start awake
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab the wakefulness value when PowerManager finally calls into the
        // native component to actually perform the suspend.
        when(mNativeWrapperMock.nativeForceSuspend()).then(inv -> {
            assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
            return true;
        });

        boolean retval = mService.getBinderServiceInstance().forceSuspend();
        assertThat(retval).isTrue();

        // Still asleep when the function returns.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testForceSuspend_wakeLocksDisabled() {
        final String tag = "TestWakelockTag_098213";
        final int flags = PowerManager.PARTIAL_WAKE_LOCK;
        final String pkg = mContextSpy.getOpPackageName();

        createService();

        // Set up the Notification mock to keep track of the wakelocks that are currently
        // active or disabled. We'll use this to verify that wakelocks are disabled when
        // they should be.
        final Map<String, Integer> wakelockMap = new HashMap<>(1);
        doAnswer(inv -> {
            wakelockMap.put((String) inv.getArguments()[1], (int) inv.getArguments()[0]);
            return null;
        }).when(mNotifierMock).onWakeLockAcquired(anyInt(), anyString(), anyString(), anyInt(),
                anyInt(), any(), any(), any());
        doAnswer(inv -> {
            wakelockMap.remove((String) inv.getArguments()[1]);
            return null;
        }).when(mNotifierMock).onWakeLockReleased(anyInt(), anyString(), anyString(), anyInt(),
                anyInt(), any(), any(), any(), anyInt());

        //
        // TEST STARTS HERE
        //
        startSystem();

        // Verify that we start awake
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Create a wakelock
        mService.getBinderServiceInstance().acquireWakeLock(new Binder(), flags, tag, pkg,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        assertThat(wakelockMap.get(tag)).isEqualTo(flags);  // Verify wakelock is active.

        // Confirm that the wakelocks have been disabled when the forceSuspend is in flight.
        when(mNativeWrapperMock.nativeForceSuspend()).then(inv -> {
            // Verify that the wakelock is disabled by the time we get to the native force
            // suspend call.
            assertThat(wakelockMap.containsKey(tag)).isFalse();
            return true;
        });

        assertThat(mService.getBinderServiceInstance().forceSuspend()).isTrue();
        assertThat(wakelockMap.get(tag)).isEqualTo(flags);

    }

    @Test
    @EnableFlags(Flags.FLAG_REMOVE_CACHED_UIDS_FROM_WAKELOCK)
    public void testSetWakeLockDisabledStateLocked_viaListener() {
        final String tag = "testWakelock";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_WAKE_LOCK;

        createService();
        startSystem();

        // Capture the listener registered with Notifier
        ArgumentCaptor<Notifier.WakeLockChangedListener> listenerCaptor =
                ArgumentCaptor.forClass(Notifier.WakeLockChangedListener.class);
        verify(mNotifierMock).registerWakeLockChangedListener(listenerCaptor.capture());
        Notifier.WakeLockChangedListener listener = listenerCaptor.getValue();
        assertNotNull(listener);

        // Acquire a wakelock
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Find the wakelock in PowerManagerService
        WakeLock wakeLock = mService.findWakeLockLocked(token);
        assertNotNull(wakeLock);
        assertFalse(wakeLock.mDisabled);

        // Simulate Notifier invoking the listener to disable the wakelock
        wakeLock.setAttributedUidCached(true);
        listener.onWakeLockStateChanged(wakeLock);
        mTestLooper.moveTimeForward(100);
        mTestLooper.dispatchAll();

        assertTrue(wakeLock.mDisabled);

        // Simulate Notifier invoking the listener to enable the wakelock
        wakeLock.setAttributedUidCached(false);
        listener.onWakeLockStateChanged(wakeLock);
        mTestLooper.moveTimeForward(100);
        mTestLooper.dispatchAll();

        assertFalse(wakeLock.mDisabled);
    }

    @Test
    public void testForceSuspend_forceSuspendFailurePropagated() {
        createService();
        startSystem();
        when(mNativeWrapperMock.nativeForceSuspend()).thenReturn(false);
        assertThat(mService.getBinderServiceInstance().forceSuspend()).isFalse();
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamAfterScreenTimeout_dreamPolicyAllows_goesToDreaming() {
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        setDreamPolicyAllowedAlways();
        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamAfterScreenTimeout_dreamPolicyForbids_goesToDozing() {
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        setDreamPolicyAllowedNever();
        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamAfterScreenTimeout_dreamPolicyAwakeRestriction_goesToDozing() {
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        setDreamPolicyAllowedWithRestrictions(DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE);
        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamAfterScreenTimeout_proximityPositive_staysAwake() {
        AtomicReference<DisplayManagerInternal.DisplayPowerCallbacks> callback =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            callback.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).initPowerManagement(any(), any(), any());
        createService();
        startSystem();
        setDreamPolicyAllowedAlways();
        callback.get().onProximityPositive();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamDisabled_powered_afterTimeout_goesToDozing() {
        Settings.Secure.putIntForUser(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ENABLED, 0, UserHandle.USER_CURRENT);
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();
        setPluggedIn(true);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateOnSleepDisabled_powered_afterTimeout_goesToDozing() {
        setDreamsActivateOnSleep(false);
        createService();
        startSystem();
        setPluggedIn(true);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateOnSleepEnabled_powered_afterTimeout_goesToDreaming() {
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();
        setPluggedIn(true);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateOnSleepEnabled_proximityPositive_afterTimeout_staysAwake() {
        AtomicReference<DisplayManagerInternal.DisplayPowerCallbacks> callback =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            callback.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).initPowerManagement(any(), any(), any());
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();
        setPluggedIn(true);
        callback.get().onProximityPositive();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateOnBatteryEnabled_afterTimeout_goesToDreaming() {
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_dreamsEnabledOnBattery))
                .thenReturn(true);
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();
        setPluggedIn(false);
        setBatteryLevel(80);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateOnBatteryDisabled_notPowered_afterTimeout_goesToDozing() {
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_dreamsEnabledOnBattery))
                .thenReturn(false);
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();
        setPluggedIn(false);
        setBatteryLevel(80);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @EnableFlags(FLAG_DREAMS_V2)
    @Test
    public void testDreamRestrictedToWirelessCharging_notWirelessCharging_goesToDozing() {
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(
                BatteryManager.BATTERY_PLUGGED_AC);
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction))
                .thenReturn(true);
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @EnableFlags(FLAG_DREAMS_V2)
    @Test
    public void testDreamRestrictedToWirelessCharging_wirelessCharging_goesToDreaming() {
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(
                BatteryManager.BATTERY_PLUGGED_WIRELESS);
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction))
                .thenReturn(true);
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @EnableFlags(FLAG_DREAMS_V2)
    @Test
    public void testDreamWirelessChargingRestrictionUnsupported_dreamsOnAc() {
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(
                BatteryManager.BATTERY_PLUGGED_AC);
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction))
                .thenReturn(false);
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateWhilePosturedEnabled_postured_afterTimeout_goesToDreaming() {
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        createService();
        startSystem();
        setPluggedIn(true);
        mService.getLocalServiceInstance().setDevicePostured(true);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateWhilePosturedEnabled_notPostured_afterTimeout_goesToDozing() {
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED, 1);
        createService();
        startSystem();
        setPluggedIn(true);
        mService.getLocalServiceInstance().setDevicePostured(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateOnDockEnabled_docked_afterTimeout_goesToDreaming() {
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 1);
        createService();
        startSystem();
        setPluggedIn(true);
        setDocked(true);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamActivateOnDockEnabled_notDocked_afterTimeout_goesToDozing() {
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK, 1);
        createService();
        startSystem();
        setPluggedIn(true);
        setDocked(false);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamMinBatteryLevel_powered_goodBatteryLevel_goesToDreaming() {
        setDreamsActivateOnSleep(true);
        setDreamsBatteryLevelMinimumWhenPoweredConfig(70);
        createService();
        startSystem();
        setPluggedIn(true);
        setBatteryLevel(80);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamMinBatteryLevel_powered_lowBatteryLevel_goesToDozing() {
        setDreamsActivateOnSleep(true);
        setDreamsBatteryLevelMinimumWhenPoweredConfig(70);
        createService();
        startSystem();
        setPluggedIn(true);
        setBatteryLevel(50);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamMinBatteryLevel_notPowered_goodBatteryLevel_goesToDreaming() {
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_dreamsEnabledOnBattery))
                .thenReturn(true);
        setDreamsActivateOnSleep(true);
        setDreamsBatteryLevelMinimumWhenPoweredConfig(70);
        createService();
        startSystem();
        setPluggedIn(false);
        setBatteryLevel(80);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    @Test
    public void testDreamMinBatteryLevel_notPowered_lowBatteryLevel_goesToDozing() {
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_dreamsEnabledOnBattery))
                .thenReturn(true);
        setDreamsActivateOnSleep(true);
        setDreamsBatteryLevelMinimumWhenNotPoweredConfig(70);
        createService();
        startSystem();
        setPluggedIn(false);
        setBatteryLevel(50);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @DisableFlags({FLAG_DREAM_MANAGER_STATE_LISTENER_ENABLED, FLAG_DREAM_POLICY_ENABLED})
    @Test
    public void testDreamStateChange_withIntentReceiver_handlesDreamStartAndStopEvents() {
        setDreamsActivateOnSleep(true);
        setAttentiveTimeout(20000);
        createService();
        startSystem();
        setPluggedIn(true);

        ArgumentCaptor<BroadcastReceiver> dreamReceiver =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_DREAMING_STARTED);
        filter.addAction(Intent.ACTION_DREAMING_STOPPED);
        verify(mContextSpy).registerReceiver(dreamReceiver.capture(),
                argThat(new IntentFilterMatcher(filter)), isNull(), isA(Handler.class));

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Notify dream started.
        dreamReceiver.getValue().onReceive(mContextSpy, new Intent(Intent.ACTION_DREAMING_STARTED));
        advanceTime(10);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Notify dream stopped after the attentive timeout.
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
        dreamReceiver.getValue().onReceive(mContextSpy, new Intent(Intent.ACTION_DREAMING_STOPPED));
        advanceTime(10000);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @EnableFlags({FLAG_DREAM_MANAGER_STATE_LISTENER_ENABLED, FLAG_DREAM_POLICY_ENABLED})
    @Test
    public void testDreamStateChange_handlesDreamStartedAndStopped() {
        setAttentiveTimeout(20000);
        createService();
        startSystem();
        setDreamPolicyAllowedAlways();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Notify dream started.
        mDreamStateListener.onDreamingStarted(DREAM_START_REASON_UNKNOWN);
        advanceTime(10);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Notify dream stopped after the attentive timeout.
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
        mDreamStateListener.onDreamingStopped(DREAM_STOP_REASON_DREAM_FINISHED);
        advanceTime(10000);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @EnableFlags({FLAG_DREAM_MANAGER_STATE_LISTENER_ENABLED, FLAG_DREAM_FAILURE_FALLBACK_ENABLED})
    @Test
    public void testDreamFailure_immediateFailure_goesToDozing() {
        createService();
        startSystem();
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setPluggedIn(true);
        setDreamPolicyAllowedAlways();

        doAnswer(invocation -> {
            // Success for dozing, fails for dreaming.
            when(mDreamManagerInternalMock.isDreaming()).thenReturn(invocation.getArgument(0));
            return null;
        }).when(mDreamManagerInternalMock).startDream(anyBoolean(), anyInt());

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        forceDream();
        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @EnableFlags({FLAG_DREAM_MANAGER_STATE_LISTENER_ENABLED, FLAG_DREAM_FAILURE_FALLBACK_ENABLED})
    @Test
    public void testDreamFailure_asyncFailure_goesToDozing() {
        createService();
        startSystem();
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setPluggedIn(true);
        setDreamPolicyAllowedAlways();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        forceDream();
        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Notify dream failed before the attentive timeout.
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
        mDreamStateListener.onDreamingStopped(DREAM_STOP_REASON_ATTACH_TO_SERVICE_FAILED);
        advanceTime(100); // Allow handleSandman() to be called asynchronously

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @EnableFlags({FLAG_DREAM_MANAGER_STATE_LISTENER_ENABLED, FLAG_DREAM_FAILURE_FALLBACK_ENABLED})
    @Test
    public void testDreamFailure_notStartDreamFailure_wakesUpDevice() {
        createService();
        startSystem();
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setPluggedIn(true);
        setDreamPolicyAllowedAlways();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        forceDream();
        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Notify dream failed before the attentive timeout.
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
        mDreamStateListener.onDreamingStopped(DREAM_STOP_REASON_UNKNOWN);
        advanceTime(100); // Allow handleSandman() to be called asynchronously

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @DisableFlags(Flags.FLAG_DREAM_FAILURE_FALLBACK_ENABLED)
    @Test
    public void testDreamFailure_flagDisabled_wakesUpDevice() {
        createService();
        startSystem();
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setPluggedIn(true);
        setDreamPolicyAllowedAlways();

        doAnswer(invocation -> {
            // Success for dozing, fails for dreaming.
            when(mDreamManagerInternalMock.isDreaming()).thenReturn(invocation.getArgument(0));
            return null;
        }).when(mDreamManagerInternalMock).startDream(anyBoolean(), anyInt());

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        forceDream();
        advanceTime(100); // Allow handleSandman() to be called asynchronously
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testNonDefaultDisplayGroupWithCustomTimeout_afterTimeout_goesToDozing() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplayId = Display.DEFAULT_DISPLAY + 2;
        final int virtualDeviceId = Context.DEVICE_ID_DEFAULT + 3;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplayId, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);
        when(mVirtualDeviceManagerInternalMock.getDeviceIdForDisplayId(nonDefaultDisplayId))
                .thenReturn(virtualDeviceId);
        when(mVirtualDeviceManagerInternalMock.isValidVirtualDeviceId(virtualDeviceId))
                .thenReturn(true);
        when(mVirtualDeviceManagerInternalMock
                .getScreenOffTimeoutMillisForDeviceId(virtualDeviceId))
                .thenReturn(20000L);

        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // The default timeout is 10s, the custom group timeout is 20s.

        advanceTime(15000);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(10000);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void getBrightnessConstraint_valuesMatchDisplayInfo() {
        final int displayId = 7;
        final DisplayInfo info = createDisplayInfo(displayId, 123);
        info.brightnessMinimum = 0.12f;
        info.brightnessDim = 0.34f;
        info.brightnessDefault = 0.56f;
        info.brightnessMaximum = 0.78f;
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        assertThat(mService.getBinderServiceInstance().getBrightnessConstraint(
                displayId, PowerManager.BRIGHTNESS_CONSTRAINT_TYPE_MINIMUM))
                .isEqualTo(info.brightnessMinimum);
        assertThat(mService.getBinderServiceInstance().getBrightnessConstraint(
                displayId, PowerManager.BRIGHTNESS_CONSTRAINT_TYPE_MAXIMUM))
                .isEqualTo(info.brightnessMaximum);
        assertThat(mService.getBinderServiceInstance().getBrightnessConstraint(
                displayId, PowerManager.BRIGHTNESS_CONSTRAINT_TYPE_DEFAULT))
                .isEqualTo(info.brightnessDefault);
        assertThat(mService.getBinderServiceInstance().getBrightnessConstraint(
                displayId, PowerManager.BRIGHTNESS_CONSTRAINT_TYPE_DIM))
                .isEqualTo(info.brightnessDim);
    }

    @Test
    @EnableFlags(FLAG_LOW_LIGHT_DREAM_BEHAVIOR)
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppressionWithSuppressionAllBehavior_afterDreamStarted_wakesDevice() {
        setDreamsActivateOnSleep(true);
        setDreamsDisabledByAmbientModeSuppressionConfig(true);
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        setPluggedIn(true);
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        forceDream();
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        mService.getBinderServiceInstance().suppressAmbientDisplayBehavior("test",
                FLAG_AMBIENT_SUPPRESSION_ALL);
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testAmbientSuppression_afterDreamStarted_wakesDevice() {
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        setDreamPolicyAllowedWithRestrictions(
                DreamPolicy.RESTRICTION_AMBIENT_DISPLAY_NOT_SUPPRESSED);
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        forceDream();
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        mService.getBinderServiceInstance().suppressAmbientDisplayBehavior("test",
                FLAG_AMBIENT_SUPPRESSION_ALL);
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableFlags(FLAG_LOW_LIGHT_DREAM_BEHAVIOR)
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppressionWithSuppressionAllBehavior_dozesOnSleep() {
        verifySuppressionBehaviorOnDreamingPolicyDisabled(FLAG_AMBIENT_SUPPRESSION_ALL,
                WAKEFULNESS_DOZING);
    }

    @Test
    @EnableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testAmbientSuppression_suppressionAll_dozesOnSleep() {
        verifySuppressionBehaviorOnDreaming(FLAG_AMBIENT_SUPPRESSION_ALL, WAKEFULNESS_DOZING);
    }

    @Test
    @EnableFlags(FLAG_LOW_LIGHT_DREAM_BEHAVIOR)
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppressionWithSuppressionDreamBehavior_dozesOnSleep() {
        verifySuppressionBehaviorOnDreamingPolicyDisabled(FLAG_AMBIENT_SUPPRESSION_DREAM,
                WAKEFULNESS_DOZING);
    }

    @Test
    @EnableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testAmbientSuppression_suppressionDream_dozesOnSleep() {
        verifySuppressionBehaviorOnDreaming(FLAG_AMBIENT_SUPPRESSION_DREAM, WAKEFULNESS_DOZING);
    }

    @Test
    @EnableFlags(FLAG_LOW_LIGHT_DREAM_BEHAVIOR)
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppressionWithSuppressionNoneBehavior_dreamsOnSleep() {
        verifySuppressionBehaviorOnDreamingPolicyDisabled(FLAG_AMBIENT_SUPPRESSION_NONE,
                WAKEFULNESS_DREAMING);
    }

    @Test
    @EnableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testAmbientSuppression_suppressionNone_dreamsOnSleep() {
        verifySuppressionBehaviorOnDreaming(FLAG_AMBIENT_SUPPRESSION_NONE, WAKEFULNESS_DREAMING);
    }

    @Test
    @EnableFlags(FLAG_LOW_LIGHT_DREAM_BEHAVIOR)
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppressionWithSuppressionAODBehavior_dreamsOnSleep() {
        verifySuppressionBehaviorOnDreamingPolicyDisabled(FLAG_AMBIENT_SUPPRESSION_AOD,
                WAKEFULNESS_DREAMING);
    }

    @Test
    @EnableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testAmbientSuppression_suppressionAOD_dreamsOnSleep() {
        verifySuppressionBehaviorOnDreaming(FLAG_AMBIENT_SUPPRESSION_AOD, WAKEFULNESS_DREAMING);
    }

    @Test
    @EnableFlags(FLAG_LOW_LIGHT_DREAM_BEHAVIOR)
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppressionWithSuppressionAODAndDreamBehavior_dreamsOnSleep() {
        verifySuppressionBehaviorOnDreamingPolicyDisabled(
                FLAG_AMBIENT_SUPPRESSION_DREAM | FLAG_AMBIENT_SUPPRESSION_AOD,
                WAKEFULNESS_DOZING);
    }

    @Test
    @EnableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testAmbientSuppression_suppressionAODAndDream_dozesOnSleep() {
        verifySuppressionBehaviorOnDreaming(
                FLAG_AMBIENT_SUPPRESSION_DREAM | FLAG_AMBIENT_SUPPRESSION_AOD,
                WAKEFULNESS_DOZING);
    }

    // TODO: b/3128617 - remove this method once flag FLAG_DREAM_POLICY_ENABLED removed
    private void verifySuppressionBehaviorOnDreamingPolicyDisabled(
            @PowerManager.FlagAmbientSuppression int suppressionFlags,
            int expectedWakefulnessDuringSuppression) {
        setDreamsDisabledByAmbientModeSuppressionConfig(true);
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        when(mBatteryManagerInternalMock.getPlugType()).thenReturn(
                BatteryManager.BATTERY_PLUGGED_WIRELESS);
        Settings.Secure.putInt(mContextSpy.getContentResolver(),
                Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING, 1);
        setDreamsActivateOnSleep(true);
        createService();
        startSystem();

        final String suppressionTag = "test";

        // Suppress everything
        mService.getBinderServiceInstance().suppressAmbientDisplayBehavior(suppressionTag,
                suppressionFlags);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Assert enter dozing instead of dream
        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(expectedWakefulnessDuringSuppression);

        // Unsuppress
        mService.getBinderServiceInstance().suppressAmbientDisplayBehavior(suppressionTag,
                FLAG_AMBIENT_SUPPRESSION_NONE);

        // Assert enter dream from dozing
        advanceTime(10);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    private void verifySuppressionBehaviorOnDreaming(
            @PowerManager.FlagAmbientSuppression int suppressionFlags,
            int expectedWakefulnessDuringSuppression) {
        createService();
        startSystem();
        setPluggedIn(true); // Required for the service check to enter dream when unsuppressed.
        setDreamPolicyAllowedWithRestrictions(
                DreamPolicy.RESTRICTION_AMBIENT_DISPLAY_NOT_SUPPRESSED);

        final String suppressionTag = "test";

        // Suppress everything
        mService.getBinderServiceInstance().suppressAmbientDisplayBehavior(suppressionTag,
                suppressionFlags);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Assert enter expected state
        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked())
                .isEqualTo(expectedWakefulnessDuringSuppression);

        // Unsuppress
        mService.getBinderServiceInstance().suppressAmbientDisplayBehavior(suppressionTag,
                FLAG_AMBIENT_SUPPRESSION_NONE);

        // Assert enter dream from previous state
        advanceTime(10);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @Test
    @DisableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testSuppressAmbientDisplay_dreamPolicyDisabled_wakesDevice() {
        setDreamsDisabledByAmbientModeSuppressionConfig(true);
        setDreamsActivateOnSleep(true);
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        setPluggedIn(true);
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        forceDream();
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @DisableFlags(FLAG_LOW_LIGHT_DREAM_BEHAVIOR)
    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppression_afterDreamStartedLowLightBehaviourDisabled_wakesDevice() {
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        setDreamPolicyAllowedWithRestrictions(
                DreamPolicy.RESTRICTION_AMBIENT_DISPLAY_NOT_SUPPRESSED);
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        forceDream();
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @DisableFlags({FLAG_LOW_LIGHT_DREAM_BEHAVIOR, FLAG_DREAM_POLICY_ENABLED})
    public void testAmbientSuppressionDisabled_dreamPolicyDisabled_shouldNotWakeDevice() {
        setDreamsDisabledByAmbientModeSuppressionConfig(false);
        setDreamsActivateOnSleep(true);
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        setPluggedIn(true);
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        forceDream();
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @Test
    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testAmbientSuppression_suppressionDisabled_shouldNotWakeDevice() {
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        setDreamPolicyAllowedAlways(); // Suppression does not affect dreams.
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        forceDream();
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @Test
    @DisableFlags({
            FLAG_LOW_LIGHT_DREAM_BEHAVIOR,
            FLAG_DREAM_POLICY_ENABLED,
            Flags.FLAG_DREAM_SKIP_TO_DOZE_FALLBACK_ENABLED
    })
    public void testAmbientSuppression_doesNotAffectDreamForcing_goesToDreamThenWake() {
        setDreamsDisabledByAmbientModeSuppressionConfig(true);
        setDreamsActivateOnSleep(true);
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);
        setPluggedIn(true);
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        // Verify that forcing dream still works even though ambient display is suppressed
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Dream are disabled on ambient suppression so device goes to doze
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableFlags(Flags.FLAG_DREAM_SKIP_TO_DOZE_FALLBACK_ENABLED)
    public void testAmbientSuppression_doesNotAffectDreamForcing_goesToDoze() {
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setDreamsDisabledByAmbientModeSuppressionConfig(true);
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setDreamsActivateOnSleep(true);
        setMinimumScreenOffTimeoutConfig(10000);
        createService();
        startSystem();
        setDreamPolicyAllowedWithRestrictions(
                DreamPolicy.RESTRICTION_AMBIENT_DISPLAY_NOT_SUPPRESSED);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);
        // TODO: b/3128617 - remove this once FLAG_DREAM_POLICY_ENABLED removed
        setPluggedIn(true);
        // Allow asynchronous sandman calls to execute.
        advanceTime(10000);

        // Verify that forcing dream still works even though ambient display is suppressed
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Dream are disabled on ambient suppression so device goes to doze
        advanceTime(50);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testBatteryDrainDuringDream_onlyStopsDreamAfterThreshold() {
        setDreamsActivateOnSleep(true);
        setMinimumScreenOffTimeoutConfig(5);
        setDreamsBatteryLevelDrainConfig(10);
        createService();
        startSystem();
        setBatteryLevel(100);
        setPluggedIn(true);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        setBatteryLevel(90);
        advanceTime(10); // Allow async calls to happen
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        setBatteryLevel(89);
        advanceTime(10); // Allow async calls to happen
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testBatteryDrainDuringDream_withOverheatProtection_ignoresBatteryDrain() {
        setDreamsActivateOnSleep(true);
        setDreamsBatteryLevelDrainConfig(10);
        createService();
        startSystem();
        setBatteryLevel(100);
        setPluggedIn(true);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // If battery overheat protection is enabled, we shouldn't count battery drain
        setBatteryHealth(BatteryManager.BATTERY_HEALTH_OVERHEAT);
        setBatteryLevel(70);
        advanceTime(10); // Allow async calls to happen
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @Test
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testBatteryDrainDuringDream_withPowerGroupKeptAwake_ignoresBatteryDrain() {
        Settings.Global.putInt(mContextSpy.getContentResolver(),
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN, BatteryManager.BATTERY_PLUGGED_AC);
        setDreamsActivateOnSleep(true);
        setDreamsBatteryLevelDrainConfig(10);
        createService();
        startSystem();

        when(mBatteryManagerInternalMock.isPowered(eq(BatteryManager.BATTERY_PLUGGED_ANY)))
                .thenReturn(true);
        when(mBatteryManagerInternalMock.isPowered(eq(BatteryManager.BATTERY_PLUGGED_AC)))
                .thenReturn(false);
        setBatteryLevel(100);

        advanceTime(15000); // Allow async calls to happen
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        // Switch to AC power, power group will be kept awake and dream can continue
        when(mBatteryManagerInternalMock.isPowered(eq(BatteryManager.BATTERY_PLUGGED_AC)))
                .thenReturn(true);
        setBatteryLevel(70);
        advanceTime(10); // Allow async calls to happen
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @Test
    public void testSetDozeOverrideFromDreamManager_triggersSuspendBlocker() {
        final String suspendBlockerName = "PowerManagerService.Display";
        final String tag = "acq_causes_wakeup";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();

        final boolean[] isAcquired = new boolean[1];
        doAnswer(inv -> {
            if (suspendBlockerName.equals(inv.getArguments()[0])) {
                isAcquired[0] = false;
            }
            return null;
        }).when(mNativeWrapperMock).nativeReleaseSuspendBlocker(any());

        doAnswer(inv -> {
            if (suspendBlockerName.equals(inv.getArguments()[0])) {
                isAcquired[0] = true;
            }
            return null;
        }).when(mNativeWrapperMock).nativeAcquireSuspendBlocker(any());

        // Need to create the service after we stub the mocks for this test because some of the
        // mocks are used during the constructor.
        createService();

        // Start with AWAKE state
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertTrue(isAcquired[0]);

        // Take a nap and verify we no longer hold the blocker
        int flags = PowerManager.DOZE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(true);
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
        assertFalse(isAcquired[0]);

        // Override the display state by DreamManager and verify is reacquires the blocker.
        mService.getLocalServiceInstance()
                .setDozeOverrideFromDreamManager(
                        Display.STATE_ON,
                        Display.STATE_REASON_DEFAULT_POLICY,
                        PowerManager.BRIGHTNESS_INVALID_FLOAT,
                        /* useDozeBrightness= */ false);
        assertTrue(isAcquired[0]);
    }

    @Test
    public void testSuspendBlockerHeldDuringBoot() {
        final String suspendBlockerName = "PowerManagerService.Booting";

        final boolean[] isAcquired = new boolean[1];
        doAnswer(inv -> {
            isAcquired[0] = false;
            return null;
        }).when(mNativeWrapperMock).nativeReleaseSuspendBlocker(eq(suspendBlockerName));

        doAnswer(inv -> {
            isAcquired[0] = true;
            return null;
        }).when(mNativeWrapperMock).nativeAcquireSuspendBlocker(eq(suspendBlockerName));

        // Need to create the service after we stub the mocks for this test because some of the
        // mocks are used during the constructor.
        createService();
        assertTrue(isAcquired[0]);

        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);
        assertTrue(isAcquired[0]);

        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        assertFalse(isAcquired[0]);
    }

    @Test
    public void testInattentiveSleep_hideWarningIfStayOnIsEnabledAndPluggedIn() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveWarningDuration(120);
        setAttentiveTimeout(100);

        Settings.Global.putInt(mContextSpy.getContentResolver(),
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN, BatteryManager.BATTERY_PLUGGED_AC);

        createService();
        startSystem();

        verify(mInattentiveSleepWarningControllerMock, times(1)).show();
        verify(mInattentiveSleepWarningControllerMock, never()).dismiss(anyBoolean());
        when(mInattentiveSleepWarningControllerMock.isShown()).thenReturn(true);

        setPluggedIn(true);
        verify(mInattentiveSleepWarningControllerMock, atLeastOnce()).dismiss(true);
    }

    @Test
    public void testInattentiveSleep_hideWarningIfInattentiveSleepIsDisabled() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveWarningDuration(120);
        setAttentiveTimeout(100);

        createService();
        startSystem();

        verify(mInattentiveSleepWarningControllerMock, times(1)).show();
        verify(mInattentiveSleepWarningControllerMock, never()).dismiss(anyBoolean());
        when(mInattentiveSleepWarningControllerMock.isShown()).thenReturn(true);

        setAttentiveTimeout(-1);
        mService.handleSettingsChangedLocked();

        verify(mInattentiveSleepWarningControllerMock, atLeastOnce()).dismiss(true);
    }

    @Test
    public void testInattentiveSleep_userActivityDismissesWarning() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveWarningDuration(1900);
        setAttentiveTimeout(2000);

        createService();
        startSystem();

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        verify(mInattentiveSleepWarningControllerMock, never()).show();

        advanceTime(150);
        verify(mInattentiveSleepWarningControllerMock, times(1)).show();
        verify(mInattentiveSleepWarningControllerMock, never()).dismiss(anyBoolean());
        when(mInattentiveSleepWarningControllerMock.isShown()).thenReturn(true);

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        verify(mInattentiveSleepWarningControllerMock, times(1)).dismiss(true);
    }

    @Test
    public void testInattentiveSleep_warningHiddenAfterWakingUp() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveWarningDuration(70);
        setAttentiveTimeout(100);

        createService();
        startSystem();
        advanceTime(50);
        verify(mInattentiveSleepWarningControllerMock, atLeastOnce()).show();
        when(mInattentiveSleepWarningControllerMock.isShown()).thenReturn(true);
        advanceTime(70);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        forceAwake();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        verify(mInattentiveSleepWarningControllerMock, atLeastOnce()).dismiss(false);
    }

    @Test
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testInattentiveSleep_dreamPolicyDisabled_warningStaysWhenDreaming() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveWarningDuration(70);
        setAttentiveTimeout(100);
        createService();
        startSystem();
        setPluggedIn(true);
        advanceTime(50);
        verify(mInattentiveSleepWarningControllerMock, atLeastOnce()).show();
        when(mInattentiveSleepWarningControllerMock.isShown()).thenReturn(true);

        forceDream();
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(true);

        advanceTime(10);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        verify(mInattentiveSleepWarningControllerMock, never()).dismiss(anyBoolean());
    }

    @Test
    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testInattentiveSleep_warningStaysWhenDreaming() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveWarningDuration(70);
        setAttentiveTimeout(100);
        createService();
        startSystem();
        setDreamPolicyAllowedAlways();
        advanceTime(50);
        verify(mInattentiveSleepWarningControllerMock, atLeastOnce()).show();
        when(mInattentiveSleepWarningControllerMock.isShown()).thenReturn(true);

        forceDream();
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(true);

        advanceTime(10);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        verify(mInattentiveSleepWarningControllerMock, never()).dismiss(anyBoolean());
    }

    @Test
    public void testInattentiveSleep_warningNotShownWhenSleeping() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveWarningDuration(70);
        setAttentiveTimeout(100);
        createService();
        startSystem();

        advanceTime(10);
        forceSleep();

        advanceTime(50);
        verify(mInattentiveSleepWarningControllerMock, never()).show();
    }

    @Test
    public void testInattentiveSleep_noWarningShownIfInattentiveSleepDisabled() {
        setAttentiveTimeout(-1);
        createService();
        startSystem();
        verify(mInattentiveSleepWarningControllerMock, never()).show();
    }

    @Test
    public void testInattentiveSleep_goesToSleepAfterTimeout() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveTimeout(5);
        createService();
        startSystem();
        advanceTime(20);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getBinderServiceInstance().getLastSleepReason()).isEqualTo(
                PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE);
    }

    @Test
    public void testInattentiveSleep_goesToSleepWithWakeLock() {
        final String pkg = mContextSpy.getOpPackageName();
        final Binder token = new Binder();
        final String tag = "testInattentiveSleep_goesToSleepWithWakeLock";

        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveTimeout(30);
        createService();
        startSystem();

        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, tag, pkg,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        advanceTime(60);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getBinderServiceInstance().getLastSleepReason()).isEqualTo(
                PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE);
    }

    @Test
    public void testInattentiveSleep_dreamEnds_goesToSleepAfterTimeout() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveTimeout(30000);
        createService();
        startSystem();

        advanceTime(10000);
        forceDream();
        advanceTime(10000);
        final String pkg = mContextSpy.getOpPackageName();
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_DREAM_FINISHED, "PowerManagerServiceTest:DREAM_FINISHED",
                pkg);
        advanceTime(10001);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getBinderServiceInstance().getLastSleepReason()).isEqualTo(
                PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE);
    }

    @Test
    public void testInattentiveSleep_wakeLockOnAfterRelease_inattentiveSleepTimeoutNotAffected() {
        final String pkg = mContextSpy.getOpPackageName();
        final Binder token = new Binder();
        final String tag = "testInattentiveSleep_wakeLockOnAfterRelease";

        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveTimeout(2000);
        createService();
        startSystem();

        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE, tag, pkg,
                null /* workSource */, null /* historyTag */, Display.DEFAULT_DISPLAY, null);

        advanceTime(1500);
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);

        advanceTime(520);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getBinderServiceInstance().getLastSleepReason()).isEqualTo(
                PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE);
    }

    @Test
    public void testInattentiveSleep_userActivityNoChangeLights_inattentiveSleepTimeoutNotAffected() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveTimeout(2000);
        createService();
        startSystem();

        advanceTime(1500);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_OTHER,
                PowerManager.USER_ACTIVITY_FLAG_NO_CHANGE_LIGHTS);

        advanceTime(520);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getBinderServiceInstance().getLastSleepReason()).isEqualTo(
                PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE);
    }

    @Test
    public void testInattentiveSleep_userActivity_inattentiveSleepTimeoutExtended() {
        setMinimumScreenOffTimeoutConfig(5);
        setAttentiveTimeout(2000);
        createService();
        startSystem();

        advanceTime(1500);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_OTHER, 0 /* flags */);

        advanceTime(520);
        assertThat(mService.getGlobalWakefulnessLocked()).isNotEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testInattentiveSleep_dreamPolicyDisabled_goesToSleepFromDream() {
        setAttentiveTimeout(20000);
        createService();
        startSystem();
        setPluggedIn(true);
        forceAwake();
        forceDream();
        when(mDreamManagerInternalMock.isDreaming()).thenReturn(true);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        advanceTime(20500);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testInattentiveSleep_goesToSleepFromDream() {
        setAttentiveTimeout(20000);
        createService();
        startSystem();
        setDreamPolicyAllowedAlways();
        forceAwake();
        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);

        advanceTime(20500);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testIsWakeLockLevelSupported_returnsCorrectValue() {
        createService();
        startSystem();
        PowerManagerService.BinderService service = mService.getBinderServiceInstance();
        assertThat(service.isWakeLockLevelSupported(PowerManager.PARTIAL_WAKE_LOCK)).isTrue();
        assertThat(service.isWakeLockLevelSupported(PowerManager.SCREEN_BRIGHT_WAKE_LOCK)).isTrue();
        assertThat(service.isWakeLockLevelSupported(PowerManager.FULL_WAKE_LOCK)).isTrue();
        assertThat(service.isWakeLockLevelSupported(PowerManager.DOZE_WAKE_LOCK)).isTrue();
        assertThat(service.isWakeLockLevelSupported(PowerManager.DRAW_WAKE_LOCK)).isTrue();

        when(mDisplayManagerInternalMock.isProximitySensorAvailable(eq(Display.DEFAULT_DISPLAY)))
                .thenReturn(true);
        assertThat(service.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
                .isTrue();

        when(mDisplayManagerInternalMock.isProximitySensorAvailable(eq(Display.DEFAULT_DISPLAY)))
                .thenReturn(false);
        assertThat(service.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
                .isFalse();
    }

    @Test
    public void testIsWakeLockLevelSupportedWithDisplayId_nonDefaultDisplay_returnsCorrectValue() {
        createService();
        startSystem();
        int displayId = Display.DEFAULT_DISPLAY + 1;
        PowerManagerService.BinderService service = mService.getBinderServiceInstance();
        assertThat(service.isWakeLockLevelSupportedWithDisplayId(
                PowerManager.PARTIAL_WAKE_LOCK, displayId))
                .isTrue();
        assertThat(service.isWakeLockLevelSupportedWithDisplayId(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, displayId))
                .isTrue();
        assertThat(service.isWakeLockLevelSupportedWithDisplayId(
                PowerManager.FULL_WAKE_LOCK, displayId))
                .isTrue();
        assertThat(service.isWakeLockLevelSupportedWithDisplayId(
                PowerManager.DOZE_WAKE_LOCK, displayId))
                .isTrue();
        assertThat(service.isWakeLockLevelSupportedWithDisplayId(
                PowerManager.DRAW_WAKE_LOCK, displayId))
                .isTrue();

        when(mDisplayManagerInternalMock.isProximitySensorAvailable(eq(displayId)))
                .thenReturn(true);
        assertThat(service.isWakeLockLevelSupportedWithDisplayId(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, displayId))
                .isTrue();

        when(mDisplayManagerInternalMock.isProximitySensorAvailable(eq(displayId)))
                .thenReturn(false);
        assertThat(service.isWakeLockLevelSupportedWithDisplayId(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, displayId))
                .isFalse();
    }


    @Test
    public void testWakeLock_affectsProperDisplayGroup() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        final String pkg = mContextSpy.getOpPackageName();
        final Binder token = new Binder();
        final String tag = "testWakeLock_affectsProperDisplayGroup";

        setMinimumScreenOffTimeoutConfig(5);
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, tag, pkg,
                null /* workSource */, null /* historyTag */, Display.DEFAULT_DISPLAY, null);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);

        advanceTime(15000);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testWakeLock_nonDefaultDisplay_affectsProperDisplayGroup() {
        final int nonDefaultDisplayId = Display.DEFAULT_DISPLAY + 1;
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        setMockDisplays(mDefaultDisplayInfo,
                createDisplayInfo(nonDefaultDisplayId, nonDefaultDisplayGroupId));

        final String pkg = mContextSpy.getOpPackageName();
        final Binder token = new Binder();
        final String tag = "testWakeLock_nonDefaultDisplay_affectsProperDisplayGroup";

        setMinimumScreenOffTimeoutConfig(5);
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, tag, pkg,
                null /* workSource */, null /* historyTag */, nonDefaultDisplayId, null);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
    }

    @Test
    public void testInvalidDisplayGroupWakeLock_affectsAllDisplayGroups() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        final String pkg = mContextSpy.getOpPackageName();
        final Binder token = new Binder();
        final String tag = "testInvalidDisplayGroupWakeLock_affectsAllDisplayGroups";

        setMinimumScreenOffTimeoutConfig(5);
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, tag, pkg,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);

        advanceTime(15000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
    }

    @Test
    public void testRemovedDisplayGroupWakeLock_affectsNoDisplayGroups() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        final String pkg = mContextSpy.getOpPackageName();
        final Binder token = new Binder();
        final String tag = "testRemovedDisplayGroupWakeLock_affectsNoDisplayGroups";

        setMinimumScreenOffTimeoutConfig(5);
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, tag, pkg,
                null /* workSource */, null /* historyTag */, nonDefaultDisplay, null);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        listener.get().onDisplayGroupRemoved(nonDefaultDisplayGroupId);

        advanceTime(15000);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_DOZING);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    public void testBoot_ShouldBeAwake() {
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        verify(mNotifierMock, never()).onGlobalWakefulnessChangeStarted(anyInt(), anyInt(),
                anyLong());
    }

    @Test
    public void testQuiescentBoot_ShouldBeAsleep() {
        when(mSystemPropertiesMock.get(eq(SYSTEM_PROPERTY_QUIESCENT), any())).thenReturn("1");
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        verify(mNotifierMock).onGlobalWakefulnessChangeStarted(eq(WAKEFULNESS_ASLEEP), anyInt(),
                anyLong());
    }

    @Test
    public void testIsAmbientDisplayAvailable_available() {
        createService();
        when(mAmbientDisplayConfigurationMock.ambientDisplayAvailable()).thenReturn(true);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplayAvailable()).isTrue();
    }

    @Test
    public void testIsAmbientDisplayAvailable_unavailable() {
        createService();
        when(mAmbientDisplayConfigurationMock.ambientDisplayAvailable()).thenReturn(false);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplayAvailable()).isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressed_default_notSuppressed() {
        createService();

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressed()).isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressed_suppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressed()).isTrue();
    }

    @Test
    public void testIsAmbientDisplaySuppressed_notSuppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", false);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressed()).isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressed_multipleTokens_suppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test1", false);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test2", true);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressed()).isTrue();
    }

    @Test
    public void testIsAmbientDisplaySuppressed_multipleTokens_notSuppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test1", false);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test2", false);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressed()).isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForToken_default_notSuppressed() {
        createService();

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressedForToken("test"))
            .isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForToken_suppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", true);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressedForToken("test"))
            .isTrue();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForToken_notSuppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test", false);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressedForToken("test"))
            .isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForToken_multipleTokens_suppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test1", true);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test2", true);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressedForToken("test1"))
            .isTrue();
        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressedForToken("test2"))
            .isTrue();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForToken_multipleTokens_notSuppressed() {
        createService();
        mService.getBinderServiceInstance().suppressAmbientDisplay("test1", true);
        mService.getBinderServiceInstance().suppressAmbientDisplay("test2", false);

        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressedForToken("test1"))
            .isTrue();
        assertThat(mService.getBinderServiceInstance().isAmbientDisplaySuppressedForToken("test2"))
            .isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForTokenByApp_ambientDisplayUnavailable() {
        createService();
        when(mAmbientDisplayConfigurationMock.ambientDisplayAvailable()).thenReturn(false);

        BinderService service = mService.getBinderServiceInstance();
        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test", Binder.getCallingUid()))
            .isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForTokenByApp_default() {
        createService();

        BinderService service = mService.getBinderServiceInstance();
        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test", Binder.getCallingUid()))
            .isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForTokenByApp_suppressedByCallingApp() {
        createService();
        BinderService service = mService.getBinderServiceInstance();
        service.suppressAmbientDisplay("test", true);

        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test", Binder.getCallingUid()))
            .isTrue();
        // Check that isAmbientDisplaySuppressedForTokenByApp doesn't return true for another app.
        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test", /* appUid= */ 123))
            .isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForTokenByApp_notSuppressedByCallingApp() {
        createService();
        BinderService service = mService.getBinderServiceInstance();
        service.suppressAmbientDisplay("test", false);

        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test", Binder.getCallingUid()))
            .isFalse();
        // Check that isAmbientDisplaySuppressedForTokenByApp doesn't return true for another app.
        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test", /* appUid= */ 123))
            .isFalse();
    }

    @Test
    public void testIsAmbientDisplaySuppressedForTokenByApp_multipleTokensSuppressedByCallingApp() {
        createService();
        BinderService service = mService.getBinderServiceInstance();
        service.suppressAmbientDisplay("test1", true);
        service.suppressAmbientDisplay("test2", true);

        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test1", Binder.getCallingUid()))
            .isTrue();
        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test2", Binder.getCallingUid()))
            .isTrue();
        // Check that isAmbientDisplaySuppressedForTokenByApp doesn't return true for another app.
        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test1", /* appUid= */ 123))
            .isFalse();
        assertThat(service.isAmbientDisplaySuppressedForTokenByApp("test2", /* appUid= */ 123))
            .isFalse();
    }

    @Test
    public void testGetAmbientDisplaySuppressionTokens_default() {
        createService();
        BinderService service = mService.getBinderServiceInstance();

        assertThat(service.getAmbientDisplaySuppressionTokens()).isEmpty();
    }

    @Test
    public void testGetAmbientDisplaySuppressionTokens_singleToken() {
        createService();
        BinderService service = mService.getBinderServiceInstance();
        service.suppressAmbientDisplay("test1", true);
        service.suppressAmbientDisplay("test2", false);

        assertThat(service.getAmbientDisplaySuppressionTokens()).containsExactly("test1");
    }

    @Test
    public void testGetAmbientDisplaySuppressionTokens_multipleTokens() {
        createService();
        BinderService service = mService.getBinderServiceInstance();
        service.suppressAmbientDisplay("test1", true);
        service.suppressAmbientDisplay("test2", true);

        assertThat(service.getAmbientDisplaySuppressionTokens())
                .containsExactly("test1", "test2");
    }

    @Test
    public void testSetPowerBoost_redirectsCallToNativeWrapper() {
        createService();
        startSystem();

        mService.getBinderServiceInstance().setPowerBoost(Boost.INTERACTION, 1234);

        verify(mNativeWrapperMock).nativeSetPowerBoost(eq(Boost.INTERACTION), eq(1234));
    }

    @Test
    public void testSetPowerMode_redirectsCallToNativeWrapper() {
        createService();
        startSystem();

        // Enabled launch boost in BatterySaverController to allow setting launch mode.
        when(mBatterySaverControllerMock.isLaunchBoostDisabled()).thenReturn(false);
        when(mNativeWrapperMock.nativeSetPowerMode(anyInt(), anyBoolean())).thenReturn(true);

        mService.getBinderServiceInstance().setPowerMode(Mode.LAUNCH, true);

        verify(mNativeWrapperMock).nativeSetPowerMode(eq(Mode.LAUNCH), eq(true));
    }

    @Test
    public void testSetPowerMode_withLaunchBoostDisabledAndModeLaunch_ignoresCallToEnable() {
        createService();
        startSystem();

        // Disables launch boost in BatterySaverController.
        when(mBatterySaverControllerMock.isLaunchBoostDisabled()).thenReturn(true);
        when(mNativeWrapperMock.nativeSetPowerMode(anyInt(), anyBoolean())).thenReturn(true);

        mService.getBinderServiceInstance().setPowerMode(Mode.LAUNCH, true);
        mService.getBinderServiceInstance().setPowerMode(Mode.LAUNCH, false);

        verify(mNativeWrapperMock, never()).nativeSetPowerMode(eq(Mode.LAUNCH), eq(true));
        verify(mNativeWrapperMock).nativeSetPowerMode(eq(Mode.LAUNCH), eq(false));
    }

    @Test
    public void testSetPowerModeChecked_returnsNativeCallResult() {
        createService();
        startSystem();

        // Disables launch boost in BatterySaverController.
        when(mBatterySaverControllerMock.isLaunchBoostDisabled()).thenReturn(true);
        when(mNativeWrapperMock.nativeSetPowerMode(anyInt(), anyBoolean())).thenReturn(true);
        when(mNativeWrapperMock.nativeSetPowerMode(eq(Mode.INTERACTIVE), anyBoolean()))
            .thenReturn(false);

        // Ignored because isLaunchBoostDisabled is true. Should return false.
        assertFalse(mService.getBinderServiceInstance().setPowerModeChecked(Mode.LAUNCH, true));
        // Native calls return true.
        assertTrue(mService.getBinderServiceInstance().setPowerModeChecked(Mode.LAUNCH, false));
        assertTrue(mService.getBinderServiceInstance().setPowerModeChecked(Mode.LOW_POWER, true));
        // Native call for interactive returns false.
        assertFalse(
                mService.getBinderServiceInstance().setPowerModeChecked(Mode.INTERACTIVE, false));
    }

    @Test
    public void testMultiDisplay_wakefulnessUpdates() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_ASLEEP, 0, 0, 0, 0,
                null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.setWakefulnessLocked(nonDefaultDisplayGroupId, WAKEFULNESS_ASLEEP, 0, 0, 0, 0,
                null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_AWAKE, 0, 0, 0, 0,
                null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testMultiDisplay_addDisplayGroup_wakesDeviceUp() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_ASLEEP, 0, 0, 0, 0,
                null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testMultiDisplay_removeDisplayGroup_updatesWakefulness() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_ASLEEP, 0, 0, 0, 0,
                null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        listener.get().onDisplayGroupRemoved(nonDefaultDisplayGroupId);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_AWAKE, 0, 0, 0, 0,
                null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testMultiDisplay_updatesLastGlobalWakeTime() {
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        long eventTime2 = eventTime1 + 1;
        long eventTime3 = eventTime2 + 1;
        long eventTime4 = eventTime3 + 1;
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_DOZING, eventTime1,
                0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.setWakefulnessLocked(nonDefaultPowerGroupId, WAKEFULNESS_DOZING, eventTime2,
                0, PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0, null, null);
        long eventElapsedRealtime1 = mLastElapsedRealtime;
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getBinderServiceInstance().getLastSleepReason()).isEqualTo(
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_AWAKE,
                eventTime3, /* uid= */ 0, PowerManager.WAKE_REASON_PLUGGED_IN, /* opUid= */
                0, /* opPackageName= */ null, /* details= */ null);
        long eventElapsedRealtime2 = mLastElapsedRealtime;
        PowerManager.WakeData wakeData = mService.getLocalServiceInstance().getLastWakeup();
        assertThat(wakeData.wakeTime).isEqualTo(eventTime3);
        assertThat(wakeData.wakeReason).isEqualTo(PowerManager.WAKE_REASON_PLUGGED_IN);
        assertThat(wakeData.sleepDurationRealtime)
                .isEqualTo(eventElapsedRealtime2 - eventElapsedRealtime1);

        // The global wake time and reason as well as sleep duration shouldn't change when another
        // PowerGroup wakes up.
        mService.setWakefulnessLocked(nonDefaultPowerGroupId, WAKEFULNESS_AWAKE,
                eventTime4, /* uid= */ 0, PowerManager.WAKE_REASON_CAMERA_LAUNCH, /* opUid= */
                0, /* opPackageName= */ null, /* details= */ null);
        PowerManager.WakeData wakeData2 = mService.getLocalServiceInstance().getLastWakeup();
        assertThat(wakeData2).isEqualTo(wakeData);
    }

    @Test
    public void testMultiDisplay_defaultDisplayCanDoze() {
        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);

        forceDozing();
        // Allow handleSandman() to be called asynchronously
        advanceTime(500);
        verify(mDreamManagerInternalMock).startDream(eq(true), eq(DREAM_START_REASON_UNKNOWN));
    }

    @Test
    public void testNap_propagatesReasonToDreamManager() {
        Settings.Secure.putInt(
                mContextSpy.getContentResolver(), Settings.Secure.SCREENSAVER_ENABLED, 1);
        createService();
        startSystem();
        setDreamPolicyAllowedAlways();
        setPluggedIn(true);
        setBatteryLevel(100);
        forceAwake();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Trigger nap via binder nap(long)
        mService.getBinderServiceInstance().nap(mClock.now(), DREAM_START_REASON_POWER_BUTTON);
        advanceTime(500); // Allow handleSandman() async execution
        verify(mDreamManagerInternalMock)
                .startDream(eq(false), eq(DREAM_START_REASON_POWER_BUTTON));
    }

    @Test
    public void testTimeout_propagatesReasonToDreamManager() {
        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Trigger sleep/doze via timeout reason
        mService.getBinderServiceInstance()
                .goToSleep(mClock.now(), PowerManager.GO_TO_SLEEP_REASON_TIMEOUT, 0);
        advanceTime(500);
        verify(mDreamManagerInternalMock)
                .startDream(eq(true), eq(DREAM_START_REASON_POWER_MANAGER_REQUESTED));
    }

    @Test
    public void testMultiDisplay_twoDisplays_defaultDisplayCanDoze() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        forceDozing();

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Allow handleSandman() to be called asynchronously
        advanceTime(500);
        verify(mDreamManagerInternalMock).startDream(eq(true), eq(DREAM_START_REASON_UNKNOWN));
    }

    @Test
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testMultiDisplay_twoDisplaysDreamPolicyDisabled_onlyDefaultDisplayCanDream() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        setDreamsActivateOnSleep(true);
        setMinimumScreenOffTimeoutConfig(5);
        createService();
        startSystem();

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);

        // Only the default display group is dreaming.
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_DREAMING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_ASLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }


    @Test
    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testMultiDisplay_twoDisplays_onlyDefaultDisplayCanDream() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);
        setMinimumScreenOffTimeoutConfig(5);
        createService();
        startSystem();
        setDreamPolicyAllowedAlways();

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(15000);

        // Only the default display group is dreaming.
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_DREAMING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_ASLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
    }

    @Test
    public void testMultiDisplay_addNewDisplay_becomeGloballyAwakeButDefaultRemainsDozing() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);

        forceDozing();
        advanceTime(500);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_DOZING);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
        verify(mDreamManagerInternalMock).stopDream(anyBoolean(), anyInt());
        verify(mDreamManagerInternalMock).startDream(eq(true), eq(DREAM_START_REASON_UNKNOWN));

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);
        advanceTime(500);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_DOZING);

        // Make sure there were no additional calls to stopDream or startDream
        verify(mDreamManagerInternalMock, atMost(1)).stopDream(anyBoolean(), anyInt());
        verify(mDreamManagerInternalMock, atMost(1))
                .startDream(eq(true), eq(DREAM_START_REASON_UNKNOWN));
    }

    @Test
    @DisableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testLastSleepTime_dreamPolicyDisabled_notUpdatedWhenDreaming() {
        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        PowerManager.WakeData initialWakeData = mService.getLocalServiceInstance().getLastWakeup();

        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        assertThat(mService.getLocalServiceInstance().getLastWakeup()).isEqualTo(initialWakeData);
    }

    @Test
    @EnableFlags(FLAG_DREAM_POLICY_ENABLED)
    public void testLastSleepTime_notUpdatedWhenDreaming() {
        createService();
        startSystem();
        setDreamPolicyAllowedAlways();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        PowerManager.WakeData initialWakeData = mService.getLocalServiceInstance().getLastWakeup();

        forceDream();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DREAMING);
        assertThat(mService.getLocalServiceInstance().getLastWakeup()).isEqualTo(initialWakeData);
    }

    @Test
    @EnableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testUserActivity_notifiesListeners() {
        createService();
        startSystem();
        advanceTime(1500);

        UserActivityListener listener1 = mock(UserActivityListener.class);
        UserActivityListener listener2 = mock(UserActivityListener.class);
        mService.getLocalServiceInstance().registerUserActivityListener(listener1);
        mService.getLocalServiceInstance().registerUserActivityListener(listener2);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_OTHER, PowerManager.USER_ACTIVITY_FLAG_INDIRECT);
        // Check that all listeners have been notified.
        verify(listener1).onUserActivity(mClock.now(), PowerManager.USER_ACTIVITY_EVENT_OTHER,
                PowerManager.USER_ACTIVITY_FLAG_INDIRECT);
        verify(listener2).onUserActivity(mClock.now(), PowerManager.USER_ACTIVITY_EVENT_OTHER,
                PowerManager.USER_ACTIVITY_FLAG_INDIRECT);

        reset(listener1, listener2);
        advanceTime(1000);
        mService.getLocalServiceInstance().unregisterUserActivityListener(listener2);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_BUTTON, /* flags= */ 0);
        // Check that only listener1 is notified, because listener2 is unregistered.
        verify(listener1).onUserActivity(
                mClock.now(), PowerManager.USER_ACTIVITY_EVENT_BUTTON, /* flags= */ 0);
        verifyNoInteractions(listener2);

        reset(listener1, listener2);
        advanceTime(1000);
        mService.getLocalServiceInstance().unregisterUserActivityListener(listener1);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_BUTTON, /* flags= */ 0);
        // Check that no listener has been notified since they all have been removed.
        verifyNoInteractions(listener1);
        verifyNoInteractions(listener2);
    }

    @Test
    @DisableFlags(Flags.FLAG_INTERACTIVE_DOZE_EXPERIENCE)
    public void testUserActivity_interactiveDozeFlagOff_doesNotNotifyListeners() {
        createService();
        startSystem();
        advanceTime(1500);

        UserActivityListener listener = mock(UserActivityListener.class);
        mService.getLocalServiceInstance().registerUserActivityListener(listener);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_OTHER, PowerManager.USER_ACTIVITY_FLAG_INDIRECT);

        verifyNoInteractions(listener);
    }

    @Test
    public void testMultiDisplay_onlyOneDisplaySleeps_onWakefulnessChangedEventsFire() {
        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        forceSleep();
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_ASLEEP);

        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        anyLong());
        verify(mNotifierMock).onGlobalWakefulnessChangeStarted(eq(WAKEFULNESS_ASLEEP),
                eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION), anyLong());
    }

    @Test
    public void testMultiDisplay_sleepDefaultSecond_onWakefulnessChangedEvents() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        // Event 1: A display group which is not default and also not default adjacent goes to
        // sleep.
        mService.setWakefulnessLocked(
                nonDefaultDisplayGroupId,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        // -> Only the non-default display group is asleep.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(nonDefaultDisplayGroupId),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(true),
                        anyLong());
        reset(mNotifierMock);

        // Event 2: The default group goes to sleep.
        mService.setWakefulnessLocked(
                Display.DEFAULT_DISPLAY_GROUP,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_ASLEEP);

        verify(mNotifierMock).onGlobalWakefulnessChangeStarted(eq(WAKEFULNESS_ASLEEP),
                eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION), anyLong());
    }

    @Test
    public void testMultiDisplay_sleepDefaultFirst_onWakefulnessChangedEvents() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        // Event 1: The default group goes to sleep.
        mService.setWakefulnessLocked(
                Display.DEFAULT_DISPLAY_GROUP,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        // Only the default group is asleep.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Note that the notification now has anyDefaultOrAdjacentGroupInteractive=false, because
        // the only display group which is awake is not default or default adjacent.
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        anyLong());
        reset(mNotifierMock);

        // Event 2: A display group which is not default and also not default adjacent goes to
        // sleep.
        mService.setWakefulnessLocked(
                nonDefaultDisplayGroupId,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(nonDefaultDisplayGroupId),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        anyLong());
    }

    @Test
    @DisableFlags(Flags.FLAG_TAP_TO_WAKE_CD)
    public void
            testMultiDisplayAdjacent_sleepDefaultFirst_onWakefulnessChangedEvents_tapToWakeCdOff() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        // Mock getDisplayGroupFlags for the non-default group to be adjacent
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultDisplayGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);

        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        // Event 1: The default group goes to sleep.
        mService.setWakefulnessLocked(
                Display.DEFAULT_DISPLAY_GROUP,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        // Only the default group is asleep.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Note that the notification now has anyDefaultOrAdjacentGroupInteractive=true, because
        // the only display group which is still awake has been setup with
        // FLAG_DEFAULT_GROUP_ADJACENT.
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(true),
                        anyLong());
        reset(mNotifierMock);

        // Event 2: A display group which is not default and also not default adjacent goes to
        // sleep.
        mService.setWakefulnessLocked(
                nonDefaultDisplayGroupId,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        // The non-default (adjacent) display group went asleep, and the default one switched to
        // dozing.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(nonDefaultDisplayGroupId),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        anyLong());
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        eq(WAKEFULNESS_DOZING),
                        eq(PowerManager.GO_TO_SLEEP_REASON_TIMEOUT),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        anyLong());
    }

    @Test
    @EnableFlags({Flags.FLAG_TAP_TO_WAKE_CD})
    public void
            testMultiDisplayAdjacent_sleepDefaultFirst_onWakefulnessChangedEvents_tapToWakeCdOn() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        // Mock getDisplayGroupFlags for the non-default group to be adjacent
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultDisplayGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);

        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        // Event 1: The default group goes to sleep.
        // With tap_to_wake_cd ON and an adjacent interactive group, DEFAULT_DISPLAY_GROUP
        // enters DOZING immediately.
        mService.setWakefulnessLocked(
                Display.DEFAULT_DISPLAY_GROUP,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        // The default group is dozing while the non-default group remains awake.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);

        // Notification has anyDefaultOrAdjacentGroupInteractive=true because
        // nonDefaultDisplayGroupId is awake.
        // First notification fires for WAKEFULNESS_ASLEEP (APPLICATION reason) from
        // setWakefulnessLocked,
        // followed immediately by WAKEFULNESS_DOZING (TIMEOUT reason) from dozePowerGroupLocked.
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(true),
                        anyLong());
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        eq(WAKEFULNESS_DOZING),
                        eq(PowerManager.GO_TO_SLEEP_REASON_TIMEOUT),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(true),
                        anyLong());
        reset(mNotifierMock);

        // Event 2: A display group which is not default and also not default adjacent goes to
        // sleep.
        mService.setWakefulnessLocked(
                nonDefaultDisplayGroupId,
                WAKEFULNESS_ASLEEP,
                0,
                0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION,
                0,
                null,
                null);

        // Both groups have finished transitioning (default in DOZING, non-default in ASLEEP).
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId))
                .isEqualTo(WAKEFULNESS_ASLEEP);

        // Only nonDefaultDisplayGroupId fires a callback in Event 2.
        // DEFAULT_DISPLAY_GROUP was ALREADY in WAKEFULNESS_DOZING after Event 1, so no
        // transition callback fires for it.
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(nonDefaultDisplayGroupId),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        anyLong());
        verify(mNotifierMock, never())
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        anyInt(),
                        anyInt(),
                        anyBoolean(),
                        anyLong());
    }

    @Test
    public void testMultiDisplay_separateWakeStates_onWakefulnessChangedEvents() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        final String pkg = mContextSpy.getOpPackageName();
        final Binder token = new Binder();
        final String tag =
                "testMultiDisplay_separateWakeStates_onWakefulnessChangedEvents";
        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, tag, pkg,
                null /* workSource */, null /* historyTag */, nonDefaultDisplay, null);

        forceSleep();

        // The wakelock should have kept the second display awake, and we should notify that the
        // default display went to sleep.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(nonDefaultDisplayGroupId),
                        eq(WAKEFULNESS_AWAKE),
                        eq(PowerManager.WAKE_REASON_DISPLAY_GROUP_ADDED),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(true),
                        anyLong());
        verify(mNotifierMock)
                .onGroupWakefulnessChangeStarted(
                        eq(Display.DEFAULT_DISPLAY_GROUP),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        anyLong());
        verify(mNotifierMock, never()).onGlobalWakefulnessChangeStarted(eq(WAKEFULNESS_ASLEEP),
                anyInt(), anyLong());
    }

    @Test
    public void testMultiDisplay_oneDisplayGroupChanges_globalDoesNotChange() {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        long eventTime = mClock.now();
        mService.setWakefulnessLocked(nonDefaultDisplayGroupId, WAKEFULNESS_ASLEEP, eventTime, 0,
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0, null, null);

        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP)).isEqualTo(
                WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(nonDefaultDisplayGroupId)).isEqualTo(
                WAKEFULNESS_ASLEEP);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        verify(mNotifierMock, never()).onGlobalWakefulnessChangeStarted(anyInt(), anyInt(),
                anyLong());
        verify(mNotifierMock, atMost(1))
                .onGroupWakefulnessChangeStarted(
                        eq(nonDefaultDisplayGroupId),
                        eq(WAKEFULNESS_ASLEEP),
                        eq(PowerManager.GO_TO_SLEEP_REASON_APPLICATION),
                        /* anyDefaultOrAdjacentGroupInteractive= */ eq(false),
                        eq(eventTime));
    }

    @Test
    public void testMultiDisplay_isInteractive_nonExistentGroup() {
        createService();
        startSystem();

        int nonExistentDisplayGroup = 999;
        BinderService binderService = mService.getBinderServiceInstance();
        assertThat(binderService.isDisplayInteractive(nonExistentDisplayGroup)).isFalse();
    }

    private void testMultiDisplay_isInteractive_returnsCorrectValue(
            boolean defaultDisplayAwake, boolean secondGroupDisplayAwake) {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        // We use a display id that does not match the group id, to make sure we aren't accidentally
        // confusing display id's and display group id's in the implementation.
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 17;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        setMockDisplays(mDefaultDisplayInfo,
                createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId));

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        if (!defaultDisplayAwake) {
            mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_ASLEEP,
                    mClock.now(), 0, PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0, null, null);
        }
        if (!secondGroupDisplayAwake) {
            mService.setWakefulnessLocked(nonDefaultDisplayGroupId, WAKEFULNESS_ASLEEP,
                    mClock.now(), 0,
                    PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0, null, null);
        }
        assertThat(PowerManagerInternal.isInteractive(
                mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))).isEqualTo(
                defaultDisplayAwake);
        assertThat(PowerManagerInternal.isInteractive(
                mService.getWakefulnessLocked(nonDefaultDisplayGroupId))).isEqualTo(
                secondGroupDisplayAwake);

        BinderService binderService = mService.getBinderServiceInstance();
        assertThat(binderService.isInteractive()).isEqualTo(
                defaultDisplayAwake || secondGroupDisplayAwake);
        assertThat(binderService.isDisplayInteractive(Display.DEFAULT_DISPLAY)).isEqualTo(
                defaultDisplayAwake);
        assertThat(binderService.isDisplayInteractive(nonDefaultDisplay)).isEqualTo(
                secondGroupDisplayAwake);
    }

    @Test
    public void testMultiDisplay_isInteractive_defaultGroupIsAwakeSecondGroupIsAwake() {
        testMultiDisplay_isInteractive_returnsCorrectValue(true, true);
    }

    @Test
    public void testMultiDisplay_isInteractive_defaultGroupIsAwakeSecondGroupIsAsleep() {
        testMultiDisplay_isInteractive_returnsCorrectValue(true, false);
    }

    @Test
    public void testMultiDisplay_isInteractive_defaultGroupIsAsleepSecondGroupIsAwake() {
        testMultiDisplay_isInteractive_returnsCorrectValue(false, true);
    }

    @Test
    public void testMultiDisplay_isInteractive_bothGroupsAreAsleep() {
        testMultiDisplay_isInteractive_returnsCorrectValue(false, false);
    }

    @Test
    public void testMultiDisplay_defaultGroupWakefulnessChange_causesIsInteractiveInvalidate()
            throws Exception {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();
        verify(mInvalidateInteractiveCachesMock).call();

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_ASLEEP,
                mClock.now(), 0, PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0, null, null);

        verify(mInvalidateInteractiveCachesMock, times(2)).call();
    }

    @Test
    public void testMultiDisplay_secondGroupWakefulness_causesIsInteractiveInvalidate()
            throws Exception {
        final int nonDefaultDisplayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultDisplay = Display.DEFAULT_DISPLAY + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());
        final DisplayInfo info = createDisplayInfo(nonDefaultDisplay, nonDefaultDisplayGroupId);
        setMockDisplays(mDefaultDisplayInfo, info);

        createService();
        startSystem();
        verify(mInvalidateInteractiveCachesMock).call();

        listener.get().onDisplayGroupAdded(nonDefaultDisplayGroupId);

        mService.setWakefulnessLocked(nonDefaultDisplayGroupId, WAKEFULNESS_ASLEEP, mClock.now(),
                0, PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0, null, null);

        verify(mInvalidateInteractiveCachesMock, times(2)).call();
    }

    @Test
    public void testGetFullPowerSavePolicy_returnsStateMachineResult() {
        createService();
        startSystem();
        BatterySaverPolicyConfig mockReturnConfig = new BatterySaverPolicyConfig.Builder().build();
        when(mBatterySaverStateMachineMock.getFullBatterySaverPolicy())
                .thenReturn(mockReturnConfig);

        mService.getBinderServiceInstance().setPowerSaveModeEnabled(true);
        BatterySaverPolicyConfig policyConfig =
                mService.getBinderServiceInstance().getFullPowerSavePolicy();
        assertThat(mockReturnConfig).isEqualTo(policyConfig);
        verify(mBatterySaverStateMachineMock).getFullBatterySaverPolicy();
    }

    @Test
    public void testGetFullPowerSavePolicy_whenNoBatterySaverSupported() {
        mIsBatterySaverSupported = false;
        setBatterySaverSupported();
        createService();
        BatterySaverPolicyConfig mockReturnConfig = new BatterySaverPolicyConfig.Builder().build();
        assertFalse(mService.getBinderServiceInstance().setPowerSaveModeEnabled(true));
        BatterySaverPolicyConfig policyConfig =
                mService.getBinderServiceInstance().getFullPowerSavePolicy();
        assertThat(mockReturnConfig.toString()).isEqualTo(policyConfig.toString());
        verify(mBatterySaverStateMachineMock, never()).getFullBatterySaverPolicy();
    }

    @Test
    public void testSetFullPowerSavePolicy_callsStateMachine() {
        createService();
        startSystem();
        BatterySaverPolicyConfig mockSetPolicyConfig =
                new BatterySaverPolicyConfig.Builder().build();
        when(mBatterySaverStateMachineMock.setFullBatterySaverPolicy(any())).thenReturn(true);

        mService.getBinderServiceInstance().setPowerSaveModeEnabled(true);
        assertThat(mService.getBinderServiceInstance()
                .setFullPowerSavePolicy(mockSetPolicyConfig)).isTrue();
        verify(mBatterySaverStateMachineMock).setFullBatterySaverPolicy(eq(mockSetPolicyConfig));
    }

    @Test
    public void testDisableWakelocksInLightDeviceIdle_FlagDisabled_BgApp() {
        mSetFlagsRule.disableFlags(FLAG_DISABLE_WAKELOCKS_IN_LIGHT_IDLE);
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("fgsWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_RECEIVER);
        mService.setDeviceIdleModeInternal(false);
        mService.setLightDeviceIdleModeInternal(true);

        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testDisableWakelocks_whenForced() {
        createService();
        startSystem();

        WakeLock wakeLock = acquireWakeLock("forceDisableTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, Display.INVALID_DISPLAY);
        assertThat(wakeLock.mDisabled).isFalse();
        advanceTime(1000);

        // empty array to signify all groups.
        IntArray emptyGroups = new IntArray();
        mService.setForceDisableWakelocksInternal(true, emptyGroups);
        advanceTime(1000);
        assertThat(wakeLock.mDisabled).isTrue();

        mService.setForceDisableWakelocksInternal(false, emptyGroups);
        advanceTime(1000);
        assertThat(wakeLock.mDisabled).isFalse();
    }


    @Test
    public void testDisableWakelocks_certainGroups_whenForced() {
       final int powerGroupId1 = 4;
        final int displayId1 = 13;
        final int powerGroupId2 = 8;
        final int displayId2 = 26;

        IBinder mockBinder = mock(IBinder.class);
        IBinder mockBinder2 = mock(IBinder.class);
        final var info1 = createDisplayInfo(displayId1, powerGroupId1);
        final var info2 = createDisplayInfo(displayId2, powerGroupId2);
        setMockDisplays(mDefaultDisplayInfo, info1, info2);
        createService();
        startSystem();

        WakeLock wakeLock1 = acquireWakeLock("forceDisableTestWakeLock1",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, displayId1);
        WakeLock wakeLock2 = acquireWakeLock("forceDisableTestWakeLock2",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder2, displayId2);

        assertThat(wakeLock1.mDisabled).isFalse();
        assertThat(wakeLock2.mDisabled).isFalse();
        advanceTime(1000);

        IntArray singlePowerGroup = new IntArray();
        singlePowerGroup.add(powerGroupId1);

        // ensure that wakelock 2 is not affected by this action.
        mService.setForceDisableWakelocksInternal(true, singlePowerGroup);
        advanceTime(1000);
        assertThat(wakeLock1.mDisabled).isTrue();
        assertThat(wakeLock2.mDisabled).isFalse();

        mService.setForceDisableWakelocksInternal(false, singlePowerGroup);
        advanceTime(1000);
        assertThat(wakeLock1.mDisabled).isFalse();
        assertThat(wakeLock2.mDisabled).isFalse();
    }

    @Test
    public void testDisableWakelocks_whenFrozen() throws RemoteException {
        createService();
        startSystem();

        IBinder mockBinder = mock(IBinder.class);
        doNothing().when(mockBinder).addFrozenStateChangeCallback(any());

        WakeLock wakeLock = acquireWakeLock("frozenTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, Display.INVALID_DISPLAY);
        verify(mockBinder).addFrozenStateChangeCallback(wakeLock);
        assertThat(wakeLock.mDisabled).isFalse();
        assertThat(wakeLock.isFrozenLocked()).isFalse();
        advanceTime(1000);

        // The process gets frozen, which disables the wakelock
        wakeLock.onFrozenStateChanged(mockBinder, 0);
        advanceTime(1000);
        assertThat(wakeLock.mDisabled).isTrue();
        assertThat(wakeLock.isFrozenLocked()).isTrue();

        // The process gets unfrozen, which enables the wakelock
        wakeLock.onFrozenStateChanged(mockBinder, 1);
        advanceTime(1000);
        assertThat(wakeLock.mDisabled).isFalse();
        assertThat(wakeLock.isFrozenLocked()).isFalse();

        when(mockBinder.removeFrozenStateChangeCallback(wakeLock)).thenReturn(true);
        mService.getBinderServiceInstance().releaseWakeLock(mockBinder, 0);
        verify(mockBinder).removeFrozenStateChangeCallback(wakeLock);
    }

    @Test
    public void testAddFrozenStateChangeCallback_notCalledIfAlreadyRegistered()
            throws RemoteException {
        createService();
        startSystem();

        IBinder mockBinder = mock(IBinder.class);
        doNothing().when(mockBinder).addFrozenStateChangeCallback(any());

        // First acquire
        WakeLock wakeLock = acquireWakeLock("frozenTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, Display.INVALID_DISPLAY);
        verify(mockBinder, times(1)).addFrozenStateChangeCallback(any());
        assertThat(wakeLock.mFrozenStateCallbackRegistered).isTrue();

        // Second acquire with same binder
        acquireWakeLock("frozenTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, Display.INVALID_DISPLAY);
        // Should not be called again
        verify(mockBinder, times(1)).addFrozenStateChangeCallback(any());
    }

    @Test
    public void testRemoveFrozenStateChangeCallback_notCalledIfAlreadyUnregistered()
            throws RemoteException {
        createService();
        startSystem();

        IBinder mockBinder = mock(IBinder.class);
        when(mockBinder.removeFrozenStateChangeCallback(any())).thenReturn(true);

        WakeLock wakeLock = acquireWakeLock("frozenTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, Display.INVALID_DISPLAY);
        assertThat(wakeLock.mFrozenStateCallbackRegistered).isTrue();

        mService.getBinderServiceInstance().releaseWakeLock(mockBinder, 0);
        verify(mockBinder, times(1)).removeFrozenStateChangeCallback(any());
        assertThat(wakeLock.mFrozenStateCallbackRegistered).isFalse();
    }

    @Test
    public void testDisableWakelocks_whenBinderDies() {
        createService();
        startSystem();

        IBinder mockBinder = mock(IBinder.class);
        when(mockBinder.removeFrozenStateChangeCallback(any())).thenReturn(true);

        WakeLock wakeLock = acquireWakeLock("frozenTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, Display.INVALID_DISPLAY);

        wakeLock.binderDied();
        verify(mockBinder).removeFrozenStateChangeCallback(wakeLock);
    }

    @Test
    public void testReleaseAllOverrideWakeLocks_unregistersFrozenCallbacks()
            throws RemoteException {
        setAttentiveTimeout(30000);
        setScreenTimeoutOverrideConfig(10000);
        createService();
        startSystem();

        IBinder mockBinder = mock(IBinder.class);
        doNothing().when(mockBinder).addFrozenStateChangeCallback(any());
        when(mockBinder.removeFrozenStateChangeCallback(any())).thenReturn(true);

        WakeLock wakeLock = acquireWakeLock("overrideWakeLock",
                PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK, mockBinder,
                Display.INVALID_DISPLAY);

        verify(mockBinder).addFrozenStateChangeCallback(wakeLock);
        assertThat(wakeLock.mFrozenStateCallbackRegistered).isTrue();

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);

        advanceTime(11000);

        verify(mockBinder).removeFrozenStateChangeCallback(wakeLock);
        assertThat(wakeLock.mFrozenStateCallbackRegistered).isFalse();
    }

    @Test
    public void testReleaseWakeLock_removesFrozenCallbackBeforeUnlinkToDeath()
            throws RemoteException {
        createService();
        startSystem();

        IBinder mockBinder = mock(IBinder.class);
        doNothing().when(mockBinder).addFrozenStateChangeCallback(any());
        when(mockBinder.removeFrozenStateChangeCallback(any())).thenReturn(true);

        WakeLock wakeLock = acquireWakeLock("orderingTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, Display.INVALID_DISPLAY);

        mService.getBinderServiceInstance().releaseWakeLock(mockBinder, 0);

        InOrder inOrder = inOrder(mockBinder);
        inOrder.verify(mockBinder).removeFrozenStateChangeCallback(wakeLock);
        inOrder.verify(mockBinder).unlinkToDeath(eq(wakeLock), anyInt());
    }

    @Test
    public void testBinderDied_removesFrozenCallbackBeforeUnlinkToDeath()
            throws RemoteException {
        createService();
        startSystem();

        IBinder mockBinder = mock(IBinder.class);
        doNothing().when(mockBinder).addFrozenStateChangeCallback(any());
        when(mockBinder.removeFrozenStateChangeCallback(any())).thenReturn(true);

        WakeLock wakeLock = acquireWakeLock("orderingTestWakeLock",
                PowerManager.PARTIAL_WAKE_LOCK, mockBinder, Display.INVALID_DISPLAY);

        wakeLock.binderDied();

        InOrder inOrder = inOrder(mockBinder);
        inOrder.verify(mockBinder).removeFrozenStateChangeCallback(wakeLock);
        inOrder.verify(mockBinder).unlinkToDeath(eq(wakeLock), anyInt());
    }

    @Test
    public void testDisableWakelocksInLightDeviceIdle_FlagDisabled_FgApp() {
        mSetFlagsRule.disableFlags(FLAG_DISABLE_WAKELOCKS_IN_LIGHT_IDLE);
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("fgsWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_FOREGROUND_SERVICE);
        mService.setDeviceIdleModeInternal(false);
        mService.setLightDeviceIdleModeInternal(true);

        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testDisableWakelocksInLightDeviceIdle_FlagEnabled_BgApp() {
        mSetFlagsRule.enableFlags(FLAG_DISABLE_WAKELOCKS_IN_LIGHT_IDLE);
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("fgsWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_RECEIVER);
        mService.setDeviceIdleModeInternal(false);
        mService.setLightDeviceIdleModeInternal(true);

        assertThat(wakeLock.mDisabled).isTrue();
    }

    @Test
    public void testDisableWakelocksInLightDeviceIdle_FlagEnabled_FgApp() {
        mSetFlagsRule.enableFlags(FLAG_DISABLE_WAKELOCKS_IN_LIGHT_IDLE);
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("fgsWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_FOREGROUND_SERVICE);
        mService.setDeviceIdleModeInternal(false);
        mService.setLightDeviceIdleModeInternal(true);

        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testLowPowerStandby_whenInactive_FgsWakeLockEnabled() {
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("fgsWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_FOREGROUND_SERVICE);
        mService.setDeviceIdleModeInternal(true);

        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testLowPowerStandby_whenActive_FgsWakeLockDisabled() {
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("fgsWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_FOREGROUND_SERVICE);
        mService.setDeviceIdleModeInternal(true);
        mService.setLowPowerStandbyActiveInternal(true);

        assertThat(wakeLock.mDisabled).isTrue();
    }

    @Test
    public void testLowPowerStandby_whenActive_FgsWakeLockEnabledIfAllowlisted() {
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("fgsWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_FOREGROUND_SERVICE);
        mService.setDeviceIdleModeInternal(true);
        mService.setLowPowerStandbyActiveInternal(true);
        mService.setLowPowerStandbyAllowlistInternal(new int[]{wakeLock.mOwnerUid});

        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testLowPowerStandby_whenActive_BoundTopWakeLockDisabled() {
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock("BoundTopWakeLock", PowerManager.PARTIAL_WAKE_LOCK);
        mService.updateUidProcStateInternal(wakeLock.mOwnerUid, PROCESS_STATE_BOUND_TOP);
        mService.setDeviceIdleModeInternal(true);
        mService.setLowPowerStandbyActiveInternal(true);

        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testSetLowPowerStandbyActiveDuringMaintenance_redirectsCallToNativeWrapper() {
        createService();
        startSystem();

        mService.getBinderServiceInstance().setLowPowerStandbyActiveDuringMaintenance(true);
        verify(mLowPowerStandbyControllerMock).setActiveDuringMaintenance(true);

        mService.getBinderServiceInstance().setLowPowerStandbyActiveDuringMaintenance(false);
        verify(mLowPowerStandbyControllerMock).setActiveDuringMaintenance(false);
    }

    @Test
    public void testPowerGroupInitialization_multipleDisplayGroups() {
        IntArray displayGroupIds = IntArray.wrap(new int[]{1, 2, 3});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();
        startSystem();

        // Power group for DEFAULT_DISPLAY_GROUP is added by default.
        assertThat(mService.getPowerGroupSize()).isEqualTo(4);
    }

    @Test
    public void testPowerGroupInitialization_multipleDisplayGroupsWithDefaultGroup() {
        IntArray displayGroupIds = IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP, 1, 2, 3});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();
        startSystem();

        // Power group for DEFAULT_DISPLAY_GROUP is added once even if getDisplayGroupIds() return
        // an array including DEFAULT_DESIPLAY_GROUP.
        assertThat(mService.getPowerGroupSize()).isEqualTo(4);
    }

    private WakeLock acquireWakeLock(String tag, int flags, int displayId) {
        IBinder token = new Binder();
        return acquireWakeLock(tag, flags, token, displayId);
    }

    private WakeLock acquireWakeLock(String tag, int flags, IBinder token, int displayId) {
        String packageName = "pkg.name";
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, displayId,
                null /* callback */);
        return mService.findWakeLockLocked(token);
    }

    private WakeLock acquireWakeLock(String tag, int flags) {
        return acquireWakeLock(tag, flags, Display.INVALID_DISPLAY);
    }

    /**
     * Test IPowerManager.acquireWakeLock() with a IWakeLockCallback.
     */
    @Test
    public void testNotifyWakeLockCallback() {
        createService();
        startSystem();
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_WAKE_LOCK;
        final IWakeLockCallback callback = mock(IWakeLockCallback.class);
        final IBinder callbackBinder = mock(Binder.class);
        when(callback.asBinder()).thenReturn(callbackBinder);
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, callback);
        verify(mNotifierMock).onWakeLockAcquired(anyInt(), eq(tag), eq(packageName), anyInt(),
                anyInt(), any(), any(), same(callback));

        mService.getBinderServiceInstance().releaseWakeLock(token, 0);
        verify(mNotifierMock).onWakeLockReleased(anyInt(), eq(tag), eq(packageName), anyInt(),
                anyInt(), any(), any(), same(callback), anyInt());
    }

    /**
     * Test IPowerManager.acquireWakeLock() with a IWakeLockCallback.
     */
    @Test
    @EnableFlags(Flags.FLAG_REMOVE_CACHED_UIDS_FROM_WAKELOCK)
    public void testWakelockMapperUpdatedOnAcquireChangeAndRelease() {
        createService();
        startSystem();
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.PARTIAL_WAKE_LOCK;
        final IWakeLockCallback callback = mock(IWakeLockCallback.class);
        final IBinder callbackBinder = mock(Binder.class);
        when(callback.asBinder()).thenReturn(callbackBinder);
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                /* worksource */ null, null /* historyTag */, Display.INVALID_DISPLAY, callback);
        verify(mNotifierMock).onWakeLockAcquired(anyInt(), eq(tag), eq(packageName), anyInt(),
                anyInt(), any(), any(), same(callback));
        verify(mWakelockMapper).addWakeLock(any());

        reset(mWakelockMapper);
        WorkSource worksource = new WorkSource(2001);
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                worksource, null /* historyTag */, Display.INVALID_DISPLAY, callback);
        verify(mWakelockMapper).removeWakeLock(any());
        verify(mWakelockMapper).addWakeLock(any(), eq(new WorkSource(2001)));
        verify(mWakelockMapper).addWakeLock(any());

        reset(mWakelockMapper);
        mService.getBinderServiceInstance().releaseWakeLock(token, 0);
        verify(mNotifierMock).onWakeLockReleased(anyInt(), eq(tag), eq(packageName), anyInt(),
                anyInt(), any(), any(), same(callback), anyInt());
        verify(mWakelockMapper).removeWakeLock(any());
    }

    /**
     * Test IPowerManager.updateWakeLockUids() updates the workchain with the new uids
     */
    @Test
    public void test_updateWakelockUids_updatesWorkchain() {
        createService();
        startSystem();
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        int flags = PowerManager.PARTIAL_WAKE_LOCK;
        final IWakeLockCallback callback1 = mock(IWakeLockCallback.class);
        final IBinder callbackBinder1 = mock(Binder.class);
        when(callback1.asBinder()).thenReturn(callbackBinder1);
        WorkSource oldWorksource = new WorkSource();
        oldWorksource.createWorkChain().addNode(1000, null);
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                oldWorksource, null /* historyTag */, Display.INVALID_DISPLAY, callback1);
        verify(mNotifierMock).onWakeLockAcquired(anyInt(), eq(tag), eq(packageName),
                anyInt(), anyInt(), eq(oldWorksource), any(), same(callback1));

        WorkSource newWorksource = new WorkSource();
        newWorksource.createWorkChain().addNode(1011, null)
                .addNode(Binder.getCallingUid(), null);
        newWorksource.createWorkChain().addNode(1012, null)
                .addNode(Binder.getCallingUid(), null);
        mService.getBinderServiceInstance().updateWakeLockUids(token, new int[]{1011, 1012});
        verify(mNotifierMock).onWakeLockChanging(anyInt(), eq(tag), eq(packageName),
                anyInt(), anyInt(), eq(oldWorksource), any(), any(),
                anyInt(), eq(tag), eq(packageName), anyInt(), anyInt(), eq(newWorksource), any(),
                any(), anyBoolean(), anyBoolean(), anyInt());
    }

    /**
     * Test IPowerManager.updateWakeLockCallback() with a new IWakeLockCallback.
     */
    @Test
    public void testNotifyWakeLockCallbackChange() {
        createService();
        startSystem();
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        int flags = PowerManager.PARTIAL_WAKE_LOCK;
        final IWakeLockCallback callback1 = mock(IWakeLockCallback.class);
        final IBinder callbackBinder1 = mock(Binder.class);
        when(callback1.asBinder()).thenReturn(callbackBinder1);
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, callback1);
        verify(mNotifierMock).onWakeLockAcquired(anyInt(), eq(tag), eq(packageName),
                anyInt(), anyInt(), any(), any(), same(callback1));

        final IWakeLockCallback callback2 = mock(IWakeLockCallback.class);
        final IBinder callbackBinder2 = mock(Binder.class);
        when(callback2.asBinder()).thenReturn(callbackBinder2);
        mService.getBinderServiceInstance().updateWakeLockCallback(token, callback2);
        verify(mNotifierMock).onWakeLockChanging(anyInt(), eq(tag), eq(packageName),
                anyInt(), anyInt(), any(), any(), same(callback1),
                anyInt(), eq(tag), eq(packageName), anyInt(), anyInt(), any(), any(),
                same(callback2), anyBoolean(), anyBoolean(), anyInt());

        mService.getBinderServiceInstance().releaseWakeLock(token, 0);
        verify(mNotifierMock).onWakeLockReleased(anyInt(), eq(tag), eq(packageName), anyInt(),
                anyInt(), any(), any(), same(callback2), anyInt());
    }

    @Test
    public void testUserActivity_futureEventsAreIgnored() {
        createService();
        startSystem();
        // Starting the system triggers a user activity event, so clear that before calling
        // userActivity() directly.
        clearInvocations(mNotifierMock);
        final long eventTime = mClock.now() + Duration.ofHours(10).toMillis();
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, eventTime,
                USER_ACTIVITY_EVENT_BUTTON, /* flags= */ 0);
        verify(mNotifierMock, never()).onUserActivity(anyInt(),  anyInt(), anyInt());
    }

    @Test
    public void testUserActivityOnDeviceStateChange() {
        when(mContextSpy.getSystemService(DeviceStateManager.class))
                .thenReturn(mDeviceStateManagerMock);

        createService();
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        final ArgumentCaptor<DeviceStateCallback> deviceStateCallbackCaptor =
                ArgumentCaptor.forClass(DeviceStateCallback.class);
        verify(mDeviceStateManagerMock).registerCallback(any(),
                deviceStateCallbackCaptor.capture());

        // Advance the time 10001 and verify that the device thinks it has been idle
        // for just less than that.
        mService.onUserActivity();
        advanceTime(10001);
        assertThat(mService.wasDeviceIdleForInternal(10000)).isTrue();

        // Send a display state change event and advance the clock 10.
        final DeviceStateCallback deviceStateCallback = deviceStateCallbackCaptor.getValue();
        deviceStateCallback.onDeviceStateChanged(DEVICE_STATE_1);
        final long timeToAdvance = 10;
        advanceTime(timeToAdvance);

        // Ensure that the device has been idle for only 10 (doesn't include the idle time
        // before the display state event).
        assertThat(mService.wasDeviceIdleForInternal(timeToAdvance - 1)).isTrue();
        assertThat(mService.wasDeviceIdleForInternal(timeToAdvance)).isFalse();

        // Send the same state and ensure that does not trigger an update.
        deviceStateCallback.onDeviceStateChanged(DEVICE_STATE_1);
        advanceTime(timeToAdvance);
        final long newTime = timeToAdvance * 2;

        assertThat(mService.wasDeviceIdleForInternal(newTime - 1)).isTrue();
        assertThat(mService.wasDeviceIdleForInternal(newTime)).isFalse();
    }

    @Test
    public void testUserActivityOnDeviceStateChange_twoPowerGroups_enabled() {
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;

        // Mock getDisplayGroupIds to return both default and nonDefaultPowerGroupId
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(
                IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP, nonDefaultPowerGroupId}));
        // Mock getDisplayGroupFlags for the non-default group to be adjacent
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);

        // Mock DisplayInfo for both groups
        final DisplayInfo displayInfo2 = createDisplayInfo(
                Display.DEFAULT_DISPLAY_GROUP + 1, Display.DEFAULT_DISPLAY_GROUP + 1);
        setMockDisplays(mDefaultDisplayInfo, displayInfo2);

        when(mContextSpy.getSystemService(DeviceStateManager.class))
                .thenReturn(mDeviceStateManagerMock);

        createService();
        startSystem();

        final ArgumentCaptor<DeviceStateCallback> deviceStateCallbackCaptor =
                ArgumentCaptor.forClass(DeviceStateCallback.class);
        verify(mDeviceStateManagerMock).registerCallback(any(),
                deviceStateCallbackCaptor.capture());

        // Advance the time 10001 and verify that the device thinks it has been idle
        // for just less than that.
        mService.onUserActivity();
        advanceTime(10001);
        assertThat(mService.wasDeviceIdleForInternal(10000)).isTrue();

        // Send a display state change event and advance the clock 10.
        final DeviceStateCallback deviceStateCallback = deviceStateCallbackCaptor.getValue();
        deviceStateCallback.onDeviceStateChanged(DEVICE_STATE_1);
        final long timeToAdvance = 10;
        advanceTime(timeToAdvance);

        // Ensure that the device has been idle for only 10 (doesn't include the idle time
        // before the display state event).
        assertThat(mService.wasPowerGroupIdleForInternal(mDefaultDisplayInfo.displayGroupId,
                timeToAdvance - 1)).isTrue();
        assertThat(mService.wasPowerGroupIdleForInternal(mDefaultDisplayInfo.displayGroupId,
                timeToAdvance)).isFalse();

        assertThat(mService.wasPowerGroupIdleForInternal(displayInfo2.displayGroupId,
                timeToAdvance - 1)).isTrue();
        assertThat(mService.wasPowerGroupIdleForInternal(displayInfo2.displayGroupId,
                timeToAdvance)).isFalse();

        // Send the same state and ensure that does not trigger an update.
        deviceStateCallback.onDeviceStateChanged(DEVICE_STATE_1);
        advanceTime(timeToAdvance);
        final long newTime = timeToAdvance * 2;

        assertThat(mService.wasPowerGroupIdleForInternal(mDefaultDisplayInfo.displayGroupId,
                newTime - 1)).isTrue();
        assertThat(mService.wasPowerGroupIdleForInternal(mDefaultDisplayInfo.displayGroupId,
                newTime)).isFalse();
        assertThat(mService.wasPowerGroupIdleForInternal(displayInfo2.displayGroupId,
                newTime - 1)).isTrue();
        assertThat(mService.wasPowerGroupIdleForInternal(displayInfo2.displayGroupId,
                newTime)).isFalse();
    }


    @Test
    public void testFeatureEnabledProcStateUncachedToCached_screenWakeLockDisabled(
            @TestParameter PowerManagerServiceTest.ScreenWakeLockTestParameter param) {
        doReturn(true).when(mDeviceParameterProvider)
                .isDisableScreenWakeLocksWhileCachedFeatureEnabled();
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock(param.mDescr, param.mFlags);
        setUncachedUidProcState(wakeLock.mOwnerUid);

        setCachedUidProcState(wakeLock.mOwnerUid);
        assertThat(wakeLock.mDisabled).isTrue();
    }

    @Test
    public void testFeatureDisabledProcStateUncachedToCached_screenWakeLockEnabled(
            @TestParameter PowerManagerServiceTest.ScreenWakeLockTestParameter param) {
        doReturn(false).when(mDeviceParameterProvider)
                .isDisableScreenWakeLocksWhileCachedFeatureEnabled();
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock(param.mDescr, param.mFlags);
        setUncachedUidProcState(wakeLock.mOwnerUid);

        setCachedUidProcState(wakeLock.mOwnerUid);
        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testFeatureEnabledProcStateCachedToUncached_screenWakeLockEnabled(
            @TestParameter PowerManagerServiceTest.ScreenWakeLockTestParameter param) {
        doReturn(true).when(mDeviceParameterProvider)
                .isDisableScreenWakeLocksWhileCachedFeatureEnabled();
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock(param.mDescr, param.mFlags);
        setCachedUidProcState(wakeLock.mOwnerUid);

        setUncachedUidProcState(wakeLock.mOwnerUid);
        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testFeatureDisabledProcStateCachedToUncached_screenWakeLockEnabled(
            @TestParameter PowerManagerServiceTest.ScreenWakeLockTestParameter param) {
        doReturn(false).when(mDeviceParameterProvider)
                .isDisableScreenWakeLocksWhileCachedFeatureEnabled();
        createService();
        startSystem();
        WakeLock wakeLock = acquireWakeLock(param.mDescr, param.mFlags);
        setCachedUidProcState(wakeLock.mOwnerUid);

        setUncachedUidProcState(wakeLock.mOwnerUid);
        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testFeatureDynamicallyDisabledProcStateUncachedToCached_screenWakeLockEnabled() {
        doReturn(true).when(mDeviceParameterProvider)
                .isDisableScreenWakeLocksWhileCachedFeatureEnabled();
        ArgumentCaptor<DeviceConfig.OnPropertiesChangedListener> listenerCaptor =
                ArgumentCaptor.forClass(DeviceConfig.OnPropertiesChangedListener.class);
        createService();
        startSystem();
        verify(mDeviceParameterProvider, times(1))
                .addOnPropertiesChangedListener(any(), listenerCaptor.capture());
        WakeLock wakeLock = acquireWakeLock("fullWakeLock", PowerManager.FULL_WAKE_LOCK);
        setUncachedUidProcState(wakeLock.mOwnerUid);
        // dynamically disable the feature
        doReturn(false).when(mDeviceParameterProvider)
                .isDisableScreenWakeLocksWhileCachedFeatureEnabled();
        listenerCaptor.getValue().onPropertiesChanged(
                new DeviceConfig.Properties("ignored_namespace", null));

        setUncachedUidProcState(wakeLock.mOwnerUid);
        assertThat(wakeLock.mDisabled).isFalse();
    }

    @Test
    public void testScreenTimeoutOverrideWakeLock() {
        setAttentiveTimeout(30000);
        setScreenTimeoutOverrideConfig(10000);

        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Early screen off while acquired the wake lock.
        advanceTime(10000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);

        // Should not affect anything after release the wake lock.
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    public void testScreenTimeoutOverrideWakeLockAcquiredAfterTimeout() {
        setAttentiveTimeout(30000);
        setScreenTimeoutOverrideConfig(10000);

        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        advanceTime(10000);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Early screen off while acquired the wake lock.
        advanceTime(0);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);

        // Should not affect anything after release the wake lock.
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    public void testScreenTimeoutOverrideWakeLockAcquiredAfterSleep() {
        setAttentiveTimeout(30000);
        setScreenTimeoutOverrideConfig(10000);

        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        advanceTime(30000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Keep screen off and the wake lock won't be acquired when screen off.
        advanceTime(0);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);

        // Verify if the wake lock is still valid.
        forceAwake();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        advanceTime(10000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Should not affect anything after release the wake lock.
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testScreenTimeoutOverrideWakeLockUserActivity() {
        setAttentiveTimeout(30000);
        setScreenTimeoutOverrideConfig(10000);

        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag = "wakelock1";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Still keep awake when not timeout.
        advanceTime(500);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);

        // screen timeout override wake lock should be released after user activity.
        advanceTime(10000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.findWakeLockLocked(token)).isEqualTo(null);

        // Should not affect anything after release the wake lock.
        mService.getBinderServiceInstance().releaseWakeLock(token, 0 /* flags */);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testScreenTimeoutOverrideWakeLockFullWakeLock() {
        setAttentiveTimeout(30000);
        setScreenTimeoutOverrideConfig(10000);

        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag1 = "wakelock1";
        final String packageName1 = "pkg.name";
        final IBinder token1 = new Binder();
        final int flags = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token1, flags, tag1, packageName1,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        advanceTime(500);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a full wake lock
        final String tag2 = "wakelock2";
        final String packageName2 = "pkg2.name";
        final IBinder token2 = new Binder();
        final int flags2 = PowerManager.FULL_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token2, flags2, tag2, packageName2,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // wake lock should be released when another full wake lock acquired.
        advanceTime(10000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.findWakeLockLocked(token1)).isEqualTo(null);

        // Should not affect anything after release the wake locks.
        mService.getBinderServiceInstance().releaseWakeLock(token1, 0 /* flags */);
        mService.getBinderServiceInstance().releaseWakeLock(token2, 0 /* flags */);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    public void testScreenTimeoutOverrideWakeLockMultiClients() {
        setAttentiveTimeout(30000);
        setScreenTimeoutOverrideConfig(10000);

        createService();
        startSystem();
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Grab a wakelock
        final String tag1 = "wakelock1";
        final String packageName1 = "pkg.name";
        final IBinder token1 = new Binder();
        final int flags = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token1, flags, tag1, packageName1,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        // Grab a full wake lock
        final String tag2 = "wakelock2";
        final String packageName2 = "pkg2.name";
        final IBinder token2 = new Binder();
        final int flags2 = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token2, flags2, tag2, packageName2,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                null /* callback */);

        advanceTime(500);
        // Release the first lock to ensure the second lock is still valid.
        mService.getBinderServiceInstance().releaseWakeLock(token1, 0 /* flags */);
        advanceTime(10000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);

        // Should not affect anything after release the wake locks.
        mService.getBinderServiceInstance().releaseWakeLock(token2, 0 /* flags */);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_DOZING);
    }

    @Test
    public void testGetScreenOffTimeoutOverrideApi() {
        final int screenTimeout = 30000;
        final int screenDimTimeout = 7000;
        final int screenTimeoutOverride = 10000;
        setScreenTimeoutOverrideConfig(screenTimeoutOverride);

        createService();
        startSystem();

        final String tag = "wakelock";
        final String packageName = "pkg.name";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_TIMEOUT_OVERRIDE_WAKE_LOCK;

        // define cases as {isFaceDown, isTimeoutOverride, expectedTimeout}
        final int[][] testCases = {{0, 0, screenTimeout}, {0, 1, screenTimeoutOverride},
                {1, 0, screenDimTimeout}, {1, 1, screenDimTimeout}};

        for (int[] expect : testCases) {
            mService.mIsFaceDown = expect[0] == 1;
            final boolean acquireWakeLock = expect[1] == 1;
            if (acquireWakeLock) {
                mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, packageName,
                        null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY,
                        null /* callback */);
            }
            assertThat(mService.getDefaultGroupScreenOffTimeoutOverrideLocked(screenTimeout,
                           screenDimTimeout))
                    .isEqualTo(expect[2]);
            if (acquireWakeLock) {
                mService.getBinderServiceInstance().releaseWakeLock(token, 0);
            }
        }
    }

    @Test
    public void testAddWakeLockKeepingScreenOn_addsToNotifierAndReportsTimeoutPolicyChange() {
        IntArray displayGroupIds = IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();
        startSystem();

        final IScreenTimeoutPolicyListener listener = mock(
                IScreenTimeoutPolicyListener.class);
        mService.getBinderServiceInstance().addScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
        verify(mNotifierMock).addScreenTimeoutPolicyListener(Display.DEFAULT_DISPLAY_GROUP,
                SCREEN_TIMEOUT_ACTIVE, listener);
        clearInvocations(mNotifierMock);

        acquireWakeLock("screenBright", PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
                    Display.DEFAULT_DISPLAY);
        verify(mNotifierMock).notifyScreenTimeoutPolicyChanges(Display.DEFAULT_DISPLAY_GROUP,
                SCREEN_TIMEOUT_KEEP_DISPLAY_ON);
    }

    @Test
    public void test_addAndRemoveScreenTimeoutListener_propagatesToNotifier()
            throws Exception {
        IntArray displayGroupIds = IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();
        startSystem();

        final IScreenTimeoutPolicyListener listener = mock(
                IScreenTimeoutPolicyListener.class);
        mService.getBinderServiceInstance().addScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY, listener);

        clearInvocations(mNotifierMock);
        mService.getBinderServiceInstance().removeScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY, listener);
        verify(mNotifierMock).removeScreenTimeoutPolicyListener(Display.DEFAULT_DISPLAY,
                listener);
    }

    @Test
    public void test_displayIsRemoved_clearsScreenTimeoutListeners()
            throws Exception {
        IntArray displayGroupIds = IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();
        startSystem();
        verify(mDisplayManagerMock).registerDisplayListener(
                mDisplayListenerArgumentCaptor.capture(), any());
        clearInvocations(mNotifierMock);

        mDisplayListenerArgumentCaptor.getValue().onDisplayRemoved(Display.DEFAULT_DISPLAY);

        verify(mNotifierMock).clearScreenTimeoutPolicyListeners(Display.DEFAULT_DISPLAY);
    }

    @Test
    public void testScreenTimeoutListener_screenHasWakelocks_addsWithHeldTimeoutPolicyToNotifier()
            throws Exception {
        IntArray displayGroupIds = IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();
        startSystem();

        acquireWakeLock("screenBright", PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
                Display.DEFAULT_DISPLAY);

        final IScreenTimeoutPolicyListener listener = mock(
                IScreenTimeoutPolicyListener.class);
        mService.getBinderServiceInstance().addScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
        verify(mNotifierMock).notifyScreenTimeoutPolicyChanges(Display.DEFAULT_DISPLAY_GROUP,
                SCREEN_TIMEOUT_KEEP_DISPLAY_ON);
    }

    @EnableFlags(Flags.FLAG_REGISTER_TIMEOUT_POLICY_LISTENERS_WHEN_SYSTEM_READY)
    @Test
    public void test_addAndRemoveScreenTimeoutListener_registersAfterSystemReady() {
        IntArray displayGroupIds = IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();

        final IScreenTimeoutPolicyListener listener = mock(
                IScreenTimeoutPolicyListener.class);
        mService.getBinderServiceInstance().addScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
        verify(mNotifierMock, never()).addScreenTimeoutPolicyListener(Display.DEFAULT_DISPLAY_GROUP,
                SCREEN_TIMEOUT_ACTIVE, listener);

        startSystem();

        verify(mNotifierMock).addScreenTimeoutPolicyListener(Display.DEFAULT_DISPLAY_GROUP,
                SCREEN_TIMEOUT_ACTIVE, listener);

        mService.getBinderServiceInstance().removeScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
        verify(mNotifierMock).removeScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
    }

    @EnableFlags(Flags.FLAG_REGISTER_TIMEOUT_POLICY_LISTENERS_WHEN_SYSTEM_READY)
    @Test
    public void test_addAndRemoveScreenTimeoutListener_beforeSystemReady() {
        IntArray displayGroupIds = IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY_GROUP});
        when(mDisplayManagerInternalMock.getDisplayGroupIds()).thenReturn(displayGroupIds);

        createService();

        final IScreenTimeoutPolicyListener listener = mock(
                IScreenTimeoutPolicyListener.class);
        mService.getBinderServiceInstance().addScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
        verify(mNotifierMock, never()).addScreenTimeoutPolicyListener(Display.DEFAULT_DISPLAY_GROUP,
                SCREEN_TIMEOUT_ACTIVE, listener);
        mService.getBinderServiceInstance().removeScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
        verify(mNotifierMock, never()).removeScreenTimeoutPolicyListener(
                Display.DEFAULT_DISPLAY_GROUP, listener);
    }

    @Test
    public void testHalAutoSuspendMode_enabledByConfiguration() {
        AtomicReference<DisplayManagerInternal.DisplayPowerCallbacks> callback =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            callback.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).initPowerManagement(any(), any(), any());
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_powerDecoupleAutoSuspendModeFromDisplay))
                .thenReturn(false);
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_useAutoSuspend))
                .thenReturn(true);

        createService();
        startSystem();
        callback.get().onDisplayStateChange(/* allInactive= */ true, /* allOff= */ true);

        verify(mNativeWrapperMock).nativeSetAutoSuspend(true);
    }

    @Test
    public void testHalAutoSuspendMode_disabledByConfiguration() {
        AtomicReference<DisplayManagerInternal.DisplayPowerCallbacks> callback =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            callback.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).initPowerManagement(any(), any(), any());
        when(mResourcesSpy.getBoolean(
                com.android.internal.R.bool.config_powerDecoupleAutoSuspendModeFromDisplay))
                .thenReturn(false);
        when(mResourcesSpy.getBoolean(com.android.internal.R.bool.config_useAutoSuspend))
                .thenReturn(false);

        createService();
        startSystem();
        callback.get().onDisplayStateChange(/* allInactive= */ true, /* allOff= */ true);

        verify(mNativeWrapperMock, never()).nativeSetAutoSuspend(true);
    }

    @Test
    public void testLocksWhenAdjacentSleepingAndUnplug_shouldLock_group() {
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
        PowerGroup pg2 = new PowerGroup(/* groupId= */ nonDefaultPowerGroupId,
                /* wakefulnessListener= */ null, mNotifierMock,
                mDisplayManagerInternalMock, WAKEFULNESS_ASLEEP, /* ready= */ true,
                /* supportsSandman= */ true,
                /* eventTime= */ mClock.now(),
                /* isDefaultGroupAdjacent= */ true);
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);
        mService.onPowerGroupEventLocked(DISPLAY_GROUP_ADDED, pg2);

        verify(mDisplayManagerMock).registerDisplayListener(
                mDisplayListenerArgumentCaptor.capture(), any());

        // Verify the global wakefulness is AWAKE
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Transition default display to doze, and verify the global wakefulness
        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_DOZING,
                eventTime1, 0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        listener.get().onDisplayGroupRemoved(nonDefaultPowerGroupId);

        advanceTime(500);
        verify(mWindowManagerInternalMock).lockNow();
    }

    @Test
    public void testLocksWhenAwakeAndUnplug_shouldntLock_group() {
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);
        verify(mDisplayManagerMock).registerDisplayListener(
                mDisplayListenerArgumentCaptor.capture(), any());

        // Verify the global wakefulness is AWAKE
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Transition default display to awake, and verify the global wakefulness
        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_AWAKE, eventTime1,
                0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        listener.get().onDisplayGroupRemoved(nonDefaultPowerGroupId);

        advanceTime(500);
        verify(mWindowManagerInternalMock, never()).lockNow();
    }

    // Default adjacent groups that are awake, should prevent the device from locking.
    @Test
    public void testLocksWhenSleepingAndUnplug_butTheresAnAwakeAdjacentGroup_shouldntLock_group() {
        final int defaultGroupAdjacentPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        final int nonDefaultPowerGroupId = defaultGroupAdjacentPowerGroupId + 1;
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(defaultGroupAdjacentPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
        int displayInAdjacentDefaultGroup = 1;
        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        long eventTime1 = 10;
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(defaultGroupAdjacentPowerGroupId);
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);
        verify(mDisplayManagerMock).registerDisplayListener(
                mDisplayListenerArgumentCaptor.capture(), any());

        // Verify the global wakefulness is AWAKE
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Transition default display to doze
        // Transition adjacent display to awake, and verify the global wakefulness
        mService.setWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP, WAKEFULNESS_DOZING,
                eventTime1, 0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);
        mService.setWakefulnessLocked(defaultGroupAdjacentPowerGroupId, WAKEFULNESS_AWAKE,
                eventTime1, 0, PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE, 0, null, null);

        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        listener.get().onDisplayGroupRemoved(nonDefaultPowerGroupId);
        mDisplayListenerArgumentCaptor.getValue()
                .onDisplayRemoved(displayInAdjacentDefaultGroup);
        mDisplayListenerArgumentCaptor.getValue()
                .onDisplayDisconnected(displayInAdjacentDefaultGroup);

        advanceTime(500);
        verify(mWindowManagerInternalMock, never()).lockNow();
    }

    @Test
    @DisableFlags(Flags.FLAG_TAP_TO_WAKE_CD)
    public void testDefaultPowerGroupSleepsWhenGroup2IsOn_tapToWakeCdFlagIsOff() {
        // Setup the default and the non default power groups
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);

        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        setMockDisplays(mDefaultDisplayInfo,
                createDisplayInfo(displayInNonDefaultGroup, nonDefaultPowerGroupId));
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        // When user interacts with non-default group, the default group transitions to
        // sleep (not doze) after its timeout
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        advanceTime(8000);
        mService.getBinderServiceInstance().userActivity(displayInNonDefaultGroup, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        advanceTime(8000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_ASLEEP);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);
    }

    @Test
    @EnableFlags({Flags.FLAG_TAP_TO_WAKE_CD})
    public void testDefaultPowerGroupDozesWhenGroup2IsOn_tapToWakeCdFlagIsOn() {
        // Setup the default and the non default power groups
        final int nonDefaultPowerGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        int displayInNonDefaultGroup = 1;
        when(mBatteryManagerInternalMock.isPowered(anyInt())).thenReturn(true);
        when(mDisplayManagerInternalMock.getDisplayGroupFlags(nonDefaultPowerGroupId))
                .thenReturn(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);

        final AtomicReference<DisplayManagerInternal.DisplayGroupListener> listener =
                new AtomicReference<>();
        doAnswer((Answer<Void>) invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(mDisplayManagerInternalMock).registerDisplayGroupListener(any());

        setMockDisplays(mDefaultDisplayInfo,
                createDisplayInfo(displayInNonDefaultGroup, nonDefaultPowerGroupId));
        createService();
        startSystem();
        listener.get().onDisplayGroupAdded(nonDefaultPowerGroupId);

        // When user interacts with non-default group, the default group transitions to
        // doze after its timeout
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        advanceTime(8000);
        mService.getBinderServiceInstance().userActivity(displayInNonDefaultGroup, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        advanceTime(8000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);
        assertThat(mService.getWakefulnessLocked(Display.DEFAULT_DISPLAY_GROUP))
                .isEqualTo(WAKEFULNESS_DOZING);
        assertThat(mService.getWakefulnessLocked(nonDefaultPowerGroupId))
                .isEqualTo(WAKEFULNESS_AWAKE);
    }

    private void setCachedUidProcState(int uid) {
        mService.updateUidProcStateInternal(uid, PROCESS_STATE_HOME);
    }

    private void setUncachedUidProcState(int uid) {
        mService.updateUidProcStateInternal(uid, PROCESS_STATE_RECEIVER);
    }

    private void manageSleeplockPermission(boolean granted) {
        if (granted) {
            doNothing().when(mContextSpy)
                    .enforceCallingOrSelfPermission(eq(ACQUIRE_SLEEP_LOCK), any());
            mPermissionEnforcer.grant(ACQUIRE_SLEEP_LOCK);
        } else {
            doThrow(new SecurityException("ACQUIRE_SLEEP_LOCK permission denied")).when(mContextSpy)
                    .enforceCallingOrSelfPermission(eq(ACQUIRE_SLEEP_LOCK), any());
            mPermissionEnforcer.revoke(ACQUIRE_SLEEP_LOCK);
        }
    }

    private enum ScreenWakeLockTestParameter {
        FULL_WAKE_LOCK("fullWakeLock", PowerManager.FULL_WAKE_LOCK),
        SCREEN_BRIGHT_WAKE_LOCK("screenBrightWakeLock", PowerManager.SCREEN_BRIGHT_WAKE_LOCK),
        SCREEN_DIM_WAKE_LOCK("screenDimWakeLock", PowerManager.SCREEN_DIM_WAKE_LOCK);

        final String mDescr;
        final int mFlags;

        ScreenWakeLockTestParameter(String descr, int flags) {
            this.mDescr = descr;
            this.mFlags = flags;
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_FACE_DOWN_DETECTOR_WAKELOCK_BUGFIX)
    public void testFaceDownDetectorWakeLockOptimization_FlagDisabled() throws Exception {
        createService();
        startSystem();

        final IBinder token = new Binder();
        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "testLock", "pkg",
                null, null, Display.DEFAULT_DISPLAY, null);

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        mTestLooper.dispatchAll();

        verify(mFaceDownDetector, atLeastOnce()).setWakeLockActive(false);
        verify(mFaceDownDetector, never()).setWakeLockActive(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_FACE_DOWN_DETECTOR_WAKELOCK_BUGFIX)
    public void testFaceDownDetectorWakeLockOptimization() throws Exception {
        createService();
        startSystem();

        final IBinder token = new Binder();
        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "testLock", "pkg",
                null, null, Display.DEFAULT_DISPLAY, null);

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        mTestLooper.dispatchAll();

        verify(mFaceDownDetector, atLeastOnce()).setWakeLockActive(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_FACE_DOWN_DETECTOR_WAKELOCK_BUGFIX)
    public void testFaceDownDetectorWakeLockOptimization_wakeLockReleased() throws Exception {
        createService();
        startSystem();

        final IBinder token = new Binder();
        mService.getBinderServiceInstance().acquireWakeLock(token,
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "testLock", "pkg",
                null, null, Display.DEFAULT_DISPLAY, null);

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        mTestLooper.dispatchAll();

        verify(mFaceDownDetector, atLeastOnce()).setWakeLockActive(true);
        clearInvocations(mFaceDownDetector);

        mService.getBinderServiceInstance().releaseWakeLock(token, 0);
        mTestLooper.dispatchAll();

        verify(mFaceDownDetector, atLeastOnce()).setWakeLockActive(false);
    }

    @Test
    @EnableFlags(Flags.FLAG_FACE_DOWN_DETECTOR_WAKELOCK_BUGFIX)
    public void testFaceDownDetectorWakeLockOptimization_stayOn() throws Exception {
        Settings.Global.putInt(mContextSpy.getContentResolver(),
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN, BatteryManager.BATTERY_PLUGGED_AC);

        createService();
        startSystem();

        setPluggedIn(true);
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_TOUCH, 0);
        mTestLooper.dispatchAll();

        verify(mFaceDownDetector, atLeastOnce()).setWakeLockActive(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_ADMIN_TIMEOUT_FOR_SECONDARY_USERS)
    public void testEnforceAdminTimeoutForSecondaryUsers_headlessMode() throws Exception {
        assumeTrue(UserManager.isHeadlessSystemUserMode());

        final int secondaryUserId = 10;
        // Set user preference for secondary user to 60s
        Settings.System.putIntForUser(mContextSpy.getContentResolver(),
                Settings.System.SCREEN_OFF_TIMEOUT, 60000, secondaryUserId);

        createService();

        // Disable dreaming to allow transition to ASLEEP on timeout
        doAnswer(inv -> {
            when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
            return null;
        }).when(mDreamManagerInternalMock).startDream(anyBoolean(), anyInt());

        // Set mUserId to secondaryUserId using test API
        mService.setUserIdForTest(secondaryUserId);

        // Set admin limit for secondary user to 30s
        mService.setMaximumScreenOffTimeoutFromDeviceAdminInternal(secondaryUserId, 30000);

        startSystem();

        // Verify that the screen off timeout is capped at 30s (admin limit)
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_OTHER, 0);
        mTestLooper.dispatchAll();

        // Advance time to 29s. Screen should still be awake.
        advanceTime(29000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Advance time to 31s. Screen should be asleep.
        advanceTime(2000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_ADMIN_TIMEOUT_FOR_SECONDARY_USERS)
    public void testEnforceAdminTimeoutForSecondaryUsers_headlessMode_flagOff() throws Exception {
        assumeTrue(UserManager.isHeadlessSystemUserMode());

        final int secondaryUserId = 10;
        // Set user preference for secondary user to 60s
        Settings.System.putIntForUser(mContextSpy.getContentResolver(),
                Settings.System.SCREEN_OFF_TIMEOUT, 60000, secondaryUserId);

        createService();

        // Disable dreaming to allow transition to ASLEEP on timeout
        doAnswer(inv -> {
            when(mDreamManagerInternalMock.isDreaming()).thenReturn(false);
            return null;
        }).when(mDreamManagerInternalMock).startDream(anyBoolean(), anyInt());

        // Set mUserId to secondaryUserId using test API
        mService.setUserIdForTest(secondaryUserId);

        // Set admin limit for secondary user to 30s
        mService.setMaximumScreenOffTimeoutFromDeviceAdminInternal(secondaryUserId, 30000);

        startSystem();

        // Verify that the screen off timeout is NOT capped at 30s (admin limit)
        // because the flag is off. It should use the user preference (60s) instead.
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_OTHER, 0);
        mTestLooper.dispatchAll();

        // Advance time to 31s. Screen should still be awake (since user preference
        // is 60s and admin limit is ignored).
        advanceTime(31000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_AWAKE);

        // Advance time to 61s. Screen should be asleep.
        advanceTime(30000);
        assertThat(mService.getGlobalWakefulnessLocked()).isEqualTo(WAKEFULNESS_ASLEEP);
    }

    @Test
    public void testHasWakeLock() {
        createService();
        startSystem();

        // 1. Acquire a screen wake lock
        final String pkg = "test.app";
        final String tag = "testTag";
        final IBinder token = new Binder();
        final int flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK;
        mService.getBinderServiceInstance().acquireWakeLock(token, flags, tag, pkg,
                null /* workSource */, null /* historyTag */, Display.DEFAULT_DISPLAY, null);

        // 2. Set wakefulness to DOZING (to ensure DOZE filtering does not affect our API)
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_TIMEOUT, 0);

        // 3. Verify hasWakeLock returns true
        assertThat(mService.getLocalServiceInstance().hasWakeLock(
                Display.DEFAULT_DISPLAY_GROUP, PowerManager.SCREEN_BRIGHT_WAKE_LOCK)).isTrue();
        assertThat(mService.getLocalServiceInstance().hasWakeLock(
                Display.DEFAULT_DISPLAY_GROUP, new int[0])).isFalse();
        assertThat(mService.getLocalServiceInstance().hasWakeLock(
                Display.INVALID_DISPLAY, PowerManager.SCREEN_BRIGHT_WAKE_LOCK)).isFalse();

        // 4. Release the wake lock and verify it returns false
        mService.getBinderServiceInstance().releaseWakeLock(token, 0);
        assertThat(mService.getLocalServiceInstance().hasWakeLock(
                Display.DEFAULT_DISPLAY_GROUP, PowerManager.SCREEN_BRIGHT_WAKE_LOCK)).isFalse();

        IBinder token2 = new Binder();
        mService.getBinderServiceInstance().acquireWakeLock(token2, flags, tag, pkg,
                null /* workSource */, null /* historyTag */, Display.INVALID_DISPLAY, null);
        assertThat(mService.getLocalServiceInstance().hasWakeLock(
                Display.INVALID_DISPLAY, PowerManager.SCREEN_BRIGHT_WAKE_LOCK)).isTrue();
        assertThat(mService.getLocalServiceInstance().hasWakeLock(
                Display.DEFAULT_DISPLAY_GROUP, PowerManager.SCREEN_BRIGHT_WAKE_LOCK)).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_WAIT_FOR_USER_BOOT_COMPLETE_ENABLED)
    public void testQuiescentBoot_RegistersLockedBootCompletedReceiver() {
        when(mSystemPropertiesMock.get(eq(SYSTEM_PROPERTY_QUIESCENT), anyString())).thenReturn("1");
        createService();
        startSystem();

        ArgumentCaptor<BroadcastReceiver> captor = ArgumentCaptor.forClass(BroadcastReceiver.class);
        IntentFilter expectedFilter = new IntentFilter(Intent.ACTION_LOCKED_BOOT_COMPLETED);
        expectedFilter.setPriority(IntentFilter.SYSTEM_LOW_PRIORITY);

        verify(mContextSpy)
                .registerReceiver(
                        captor.capture(),
                        argThat(new IntentFilterMatcher(expectedFilter)),
                        isNull(),
                        isA(Handler.class),
                        eq(Context.RECEIVER_NOT_EXPORTED));
        assertNotNull(captor.getValue());
    }

    @Test
    @EnableFlags(Flags.FLAG_WAIT_FOR_USER_BOOT_COMPLETE_ENABLED)
    public void testQuiescentBoot_HoldsBootingSuspendBlocker_WhenOnlyBootCompleted() {
        when(mSystemPropertiesMock.get(eq(SYSTEM_PROPERTY_QUIESCENT), anyString())).thenReturn("1");
        final String suspendBlockerName = "PowerManagerService.Booting";
        final boolean[] isBootingBlockerAcquired = new boolean[1];

        doAnswer(
                        inv -> {
                            if (suspendBlockerName.equals(inv.getArguments()[0])) {
                                isBootingBlockerAcquired[0] = true;
                            }
                            return null;
                        })
                .when(mNativeWrapperMock)
                .nativeAcquireSuspendBlocker(any());

        doAnswer(
                        inv -> {
                            if (suspendBlockerName.equals(inv.getArguments()[0])) {
                                isBootingBlockerAcquired[0] = false;
                            }
                            return null;
                        })
                .when(mNativeWrapperMock)
                .nativeReleaseSuspendBlocker(any());

        createService();

        // mBootCompleted will be true after calling startSystem
        startSystem();
        assertTrue("BootingSuspendBlocker should be held", isBootingBlockerAcquired[0]);
    }

    @Test
    @EnableFlags(Flags.FLAG_WAIT_FOR_USER_BOOT_COMPLETE_ENABLED)
    public void testQuiescentBoot_ReleasesBootingSuspendBlocker_WhenBothCompleted() {
        when(mSystemPropertiesMock.get(eq(SYSTEM_PROPERTY_QUIESCENT), anyString())).thenReturn("1");
        final String suspendBlockerName = "PowerManagerService.Booting";
        final boolean[] isBootingBlockerAcquired = new boolean[1];

        doAnswer(
                        inv -> {
                            if (suspendBlockerName.equals(inv.getArguments()[0])) {
                                isBootingBlockerAcquired[0] = true;
                            }
                            return null;
                        })
                .when(mNativeWrapperMock)
                .nativeAcquireSuspendBlocker(any());

        doAnswer(
                        inv -> {
                            if (suspendBlockerName.equals(inv.getArguments()[0])) {
                                isBootingBlockerAcquired[0] = false;
                            }
                            return null;
                        })
                .when(mNativeWrapperMock)
                .nativeReleaseSuspendBlocker(any());

        createService();

        // mBootCompleted will be true after calling startSystem
        startSystem();

        ArgumentCaptor<BroadcastReceiver> captor = ArgumentCaptor.forClass(BroadcastReceiver.class);
        IntentFilter expectedFilter = new IntentFilter(Intent.ACTION_LOCKED_BOOT_COMPLETED);
        expectedFilter.setPriority(IntentFilter.SYSTEM_LOW_PRIORITY);

        verify(mContextSpy)
                .registerReceiver(
                        captor.capture(),
                        argThat(new IntentFilterMatcher(expectedFilter)),
                        isNull(),
                        isA(Handler.class),
                        eq(Context.RECEIVER_NOT_EXPORTED));

        Intent intent = new Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_SYSTEM);
        captor.getValue().onReceive(mContextSpy, intent);
        assertFalse(
                "BootingSuspendBlocker should be released after both conditions are met",
                isBootingBlockerAcquired[0]);
    }


    @Test
    public void testUserActivityTimeout_avoidRedundantRescheduling() throws Exception {
        createService();
        startSystem();
        forceAwake();
        mTestLooper.dispatchAll();

        // Verify it was scheduled once.
        assertThat(mHandler.scheduledTimes).hasSize(1);
        mHandler.clearRecordings();

        // Acquire a wakelock to trigger updatePowerStateLocked.
        acquireWakeLock("test", PowerManager.PARTIAL_WAKE_LOCK);
        mTestLooper.dispatchAll();

        // Verify sendMessageAtTime was NOT called for MSG_USER_ACTIVITY_TIMEOUT.
        assertThat(mHandler.scheduledTimes).isEmpty();
    }

    @Test
    public void testUserActivityTimeout_resetOnFiring() throws Exception {
        // Set screen off timeout to 10 seconds.
        Settings.System.putInt(mContextSpy.getContentResolver(),
                Settings.System.SCREEN_OFF_TIMEOUT, 10_000);

        createService();
        startSystem();
        forceAwake();
        mTestLooper.dispatchAll();

        // Awake timeout should be scheduled.
        assertThat(mHandler.scheduledTimes).hasSize(1);
        long awakeTimeoutTime = mHandler.scheduledTimes.get(0);
        mHandler.clearRecordings();

        // Advance to Awake timeout.
        mClock.fastForward(awakeTimeoutTime - mClock.now());
        mTestLooper.dispatchAll(); // Fires Awake timeout -> goes to Dim -> schedules Dim timeout.

        // Capture Dim timeout.
        assertThat(mHandler.scheduledTimes).hasSize(1);
        long dimTimeoutTime = mHandler.scheduledTimes.get(0);
        mHandler.clearRecordings();

        // Advance to Dim timeout.
        mClock.fastForward(dimTimeoutTime - mClock.now());
        mTestLooper.dispatchAll(); // Fires Dim timeout -> goes to Sleep.

        // Now we are asleep. mMessageScheduledTime should be -1.
        mHandler.clearRecordings();

        // Wake up.
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_APPLICATION, "details", "pkg");
        mTestLooper.dispatchAll();

        // Verify a new timeout was scheduled.
        assertThat(mHandler.scheduledTimes).hasSize(1);
    }

    @Test
    public void testUserActivityTimeout_rescheduleOnNewActivity() throws Exception {
        createService();
        startSystem();
        forceAwake();
        mTestLooper.dispatchAll();

        // Capture initial scheduled time.
        assertThat(mHandler.scheduledTimes).hasSize(1);
        long originalTimeout = mHandler.scheduledTimes.get(0);
        mHandler.clearRecordings();

        // Advance clock a bit but not enough to fire.
        mClock.fastForward(1_000); // 1 second

        // Trigger new user activity.
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY, mClock.now(),
                PowerManager.USER_ACTIVITY_EVENT_OTHER, 0);
        mTestLooper.dispatchAll();

        // Verify NO new message was posted.
        assertThat(mHandler.scheduledTimes).isEmpty();

        // Advance clock to the original timeout.
        mClock.fastForward(originalTimeout - mClock.now());
        mTestLooper.dispatchAll(); // Fires original timeout -> sees it was extended -> reschedules.

        // Verify it was rescheduled to the new timeout (originalTimeout + 1000).
        assertThat(mHandler.scheduledTimes).containsExactly(originalTimeout + 1_000);
    }

    @Test
    public void testUserActivityTimeout_manualSleepWake() throws Exception {
        // Set screen off timeout to 10 seconds.
        Settings.System.putInt(mContextSpy.getContentResolver(),
                Settings.System.SCREEN_OFF_TIMEOUT, 10_000);

        createService();
        startSystem();
        forceAwake();
        mTestLooper.dispatchAll();

        // Awake timeout should be scheduled.
        assertThat(mHandler.scheduledTimes).hasSize(1);
        mHandler.clearRecordings();

        // Manually go to sleep before the timeout fires (e.g. at T = 2000).
        mClock.fastForward(2_000);
        mService.getBinderServiceInstance().goToSleep(mClock.now(),
                PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
        mTestLooper.dispatchAll();

        mHandler.clearRecordings();

        // Wake up at T = 3000.
        mClock.fastForward(1_000); // Now T = 3000
        mService.getBinderServiceInstance().wakeUp(mClock.now(),
                PowerManager.WAKE_REASON_APPLICATION, "details", "pkg");
        mTestLooper.dispatchAll();

        // Verify a new timeout was scheduled immediately for T = 3000 + 10000 - 2000 (dim) = 11000.
        assertThat(mHandler.scheduledTimes).containsExactly(11_000L);
    }

    @Test
    public void testUserActivityTimeout_raceConditionDoesNotDropTimeout() throws Exception {
        RaceClock raceClock = new RaceClock();
        createService(raceClock);
        Settings.System.putInt(mContextSpy.getContentResolver(),
                Settings.System.SCREEN_OFF_TIMEOUT, 10_000);
        startSystem();

        // Sync mClock and raceClock to 10_000
        mClock.fastForward(10_000);
        raceClock.mTime = 10_000;

        // Setup: Wake up at T=10_000.
        // This schedules bright timeout at 18_000.
        mService.getBinderServiceInstance().wakeUp(10_000,
                PowerManager.WAKE_REASON_UNKNOWN, "test", "pkg");
        mTestLooper.dispatchAll();
        assertThat(mHandler.scheduledTimes).containsExactly(18_000L);

        // Advance clock to 20_000.
        mClock.fastForward(10_000); // Sync mClock to 20_000
        raceClock.mTime = 20_000;

        // Enable race simulation: first read gets 20_000, subsequent gets 20_002.
        raceClock.mSimulateRace = true;

        // Trigger userActivity with eventTime = 12_001.
        // New bright timeout is 12_001 + 8_000 = 20_001.
        // In old code, this is <= now (20_002) during check, so it drops.
        // In new code, it is >= 0, so it keeps/schedules.
        mService.getBinderServiceInstance().userActivity(Display.DEFAULT_DISPLAY,
                12_001, PowerManager.USER_ACTIVITY_EVENT_OTHER, 0);

        // Dispatch.
        // In old code, nothing runs because queue was cleared.
        // In new code, the message at 20_001 fires (at now=20_002),
        // sees bright expired (20_002 >= 20_001), and transitions to DIM.
        mTestLooper.dispatchAll();
        assertThat(mService.getBinderServiceInstance().isInteractive()).isTrue();

        // Advance clock past the new sleep timeout (12_001 + 10_000 = 22_001) to go to sleep.
        mClock.fastForward(5_000); // Sync mClock to 25_000
        raceClock.mSimulateRace = false;
        raceClock.mTime = 25_000;
        mTestLooper.dispatchAll();

        // Verify we went to sleep (not interactive).
        assertThat(mService.getBinderServiceInstance().isInteractive()).isFalse();
    }

    private static class TestHandler extends Handler {
        final List<Long> scheduledTimes = new CopyOnWriteArrayList<>();

        TestHandler(Looper looper, Callback callback) {
            super(looper, callback);
        }

        @Override
        public boolean sendMessageAtTime(Message msg, long uptimeMillis) {
            if (msg.what == PowerManagerService.MSG_USER_ACTIVITY_TIMEOUT) {
                scheduledTimes.add(uptimeMillis);
            }
            return super.sendMessageAtTime(msg, uptimeMillis);
        }

        void clearRecordings() {
            scheduledTimes.clear();
        }
    }

    private static class RaceClock implements PowerManagerService.Clock {
        boolean mSimulateRace = false;
        long mTime = 10_000;
        int mReadCount = 0;

        @Override
        public long uptimeMillis() {
            if (mSimulateRace) {
                mReadCount++;
                if (mReadCount == 1) {
                    return mTime;
                } else {
                    return mTime + 2;
                }
            }
            return mTime;
        }

        @Override
        public long elapsedRealtime() {
            return mTime;
        }
    }
}
