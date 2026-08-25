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

package com.android.server.display;

import static android.Manifest.permission.ACCESS_PRIVATE_DISPLAYS;
import static android.Manifest.permission.ADD_ALWAYS_UNLOCKED_DISPLAY;
import static android.Manifest.permission.ADD_TRUSTED_DISPLAY;
import static android.Manifest.permission.CAPTURE_SECURE_VIDEO_OUTPUT;
import static android.Manifest.permission.CAPTURE_VIDEO_OUTPUT;
import static android.Manifest.permission.CONFIGURE_WIFI_DISPLAY;
import static android.Manifest.permission.CONTROL_DISPLAY_BRIGHTNESS;
import static android.Manifest.permission.MANAGE_DISPLAYS;
import static android.Manifest.permission.MODIFY_USER_PREFERRED_DISPLAY_MODE;
import static android.Manifest.permission.READ_FRAME_BUFFER;
import static android.Manifest.permission.WRITE_SETTINGS;
import static android.app.ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND;
import static android.hardware.display.DisplayManager.BRIGHTNESS_UNIT_NITS;
import static android.hardware.display.DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE;
import static android.hardware.display.DisplayManager.BRIGHTNESS_UNIT_RAW;
import static android.hardware.display.DisplayManager.EXTERNAL_DISPLAY_CONNECTION_PREFERENCE_DESKTOP;
import static android.hardware.display.DisplayManager.SWITCHING_TYPE_NONE;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;
import static android.hardware.display.DisplayManagerGlobal.INTERNAL_EVENT_FLAG_TOPOLOGY_UPDATED;
import static android.hardware.display.HdrConversionMode.HDR_CONVERSION_SYSTEM;
import static android.provider.Settings.Global.DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS;
import static android.provider.Settings.Secure.INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY;
import static android.provider.Settings.Secure.MIRROR_BUILT_IN_DISPLAY;
import static android.view.ContentRecordingSession.RECORD_CONTENT_BELOW_OVERLAY;
import static android.view.ContentRecordingSession.RECORD_CONTENT_DISPLAY;
import static android.view.ContentRecordingSession.RECORD_CONTENT_TASK;
import static android.view.Display.HdrCapabilities.HDR_TYPE_INVALID;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.graphics.surfaceflinger.flags.Flags.FLAG_FORCE_SDR_INVALID_HDR_TYPE;
import static com.android.server.display.ExternalDisplayPolicy.ENABLE_ON_CONNECT;
import static com.android.server.display.TestUtilsKt.TEST_SENSOR_TYPE;
import static com.android.server.display.TestUtilsKt.createDisplayMode;
import static com.android.server.display.TestUtilsKt.createSensor;
import static com.android.server.display.TestUtilsKt.createTestDisplayAddress;
import static com.android.server.display.VirtualDisplayAdapter.UNIQUE_ID_PREFIX;
import static com.android.server.display.config.DisplayDeviceConfigTestUtilsKt.createSensorData;
import static com.android.server.display.persistence.PersistentDataStoreTestUtilsKt.createInMemoryPersistentDataStore;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.ActivityOptions.LaunchCookie;
import android.app.PropertyInvalidatedCache;
import android.app.TaskStackListener;
import android.app.job.JobScheduler;
import android.companion.virtual.IVirtualDevice;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Insets;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.devicestate.DeviceState;
import android.hardware.display.BrightnessConfiguration;
import android.hardware.display.BrightnessInfo;
import android.hardware.display.BrightnessRangeOverrideRequest;
import android.hardware.display.Curve;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.DisplayManagerInternal.DisplayOffloader;
import android.hardware.display.DisplayTopology;
import android.hardware.display.DisplayTopologyGraph;
import android.hardware.display.DisplayViewport;
import android.hardware.display.DisplayedContentSample;
import android.hardware.display.DisplayedContentSamplingAttributes;
import android.hardware.display.HdrConversionMode;
import android.hardware.display.IDisplayManagerCallback;
import android.hardware.display.IVirtualDisplayCallback;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.display.VirtualDisplayConfig.MirroringDisplayConfig;
import android.hardware.display.WifiDisplay;
import android.media.projection.IMediaProjection;
import android.media.projection.IMediaProjectionManager;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PermissionEnforcer;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.os.TestLooperManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.test.FakePermissionEnforcer;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.provider.Settings.SettingNotFoundException;
import android.test.mock.MockContentResolver;
import android.text.TextUtils;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseDoubleArray;
import android.util.SparseIntArray;
import android.util.Spline;
import android.view.ContentRecordingSession;
import android.view.Display;
import android.view.DisplayAdjustments;
import android.view.DisplayCutout;
import android.view.DisplayEventReceiver;
import android.view.DisplayInfo;
import android.view.IWindowId;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.WindowId;
import android.window.DisplayWindowPolicyController;
import android.window.InputTransferToken;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.FlakyTest;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.R;
import com.android.internal.app.IBatteryStats;
import com.android.internal.display.BrightnessUtils;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.test.FakeSettingsProvider;
import com.android.internal.util.test.FakeSettingsProviderRule;
import com.android.internal.util.test.LocalServiceKeeperRule;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.DisplayThread;
import com.android.server.SystemService;
import com.android.server.UiThread;
import com.android.server.am.BatteryStatsService;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.display.DisplayManagerService.CallbackRecord.PendingDisplayEvent;
import com.android.server.display.DisplayManagerService.DeviceStateListener;
import com.android.server.display.DisplayManagerService.SyncRoot;
import com.android.server.display.config.AutoBrightnessConfigData;
import com.android.server.display.config.BrightnessAnimationConfigData;
import com.android.server.display.config.DisplayConfigSourceReason;
import com.android.server.display.config.HdrBrightnessData;
import com.android.server.display.config.SensorData;
import com.android.server.display.feature.flags.Flags;
import com.android.server.display.layout.Layout;
import com.android.server.display.notifications.DisplayNotificationManager;
import com.android.server.display.persistence.PersistentDataStoreDelegate;
import com.android.server.display.plugin.PluginManager;
import com.android.server.input.InputManagerInternal;
import com.android.server.lights.LightsManager;
import com.android.server.policy.WindowManagerPolicy;
import com.android.server.sensors.SensorManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import com.google.common.truth.Expect;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.After;
import org.junit.Assume;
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
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.LongStream;

@SmallTest
@RunWith(ParameterizedAndroidJunit4.class)
public class DisplayManagerServiceTest {
    private static final int MSG_REGISTER_DEFAULT_DISPLAY_ADAPTERS = 1;
    private static final int MSG_REGISTER_ADDITIONAL_DISPLAY_ADAPTERS = 2;
    private static final long SHORT_DEFAULT_DISPLAY_TIMEOUT_MILLIS = 10;

    private static final float FLOAT_TOLERANCE = 0.01f;

    private static final String VIRTUAL_DISPLAY_NAME = "Test Virtual Display";
    private static final String PACKAGE_NAME = "com.android.frameworks.displayservicetests";
    private static final long STANDARD_DISPLAY_EVENTS =
            DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_ADDED
            | DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_BASIC_CHANGED
            | DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_REFRESH_RATE
            | DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_REMOVED;
    private static final long BASIC_DISPLAY_EVENTS =
            DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_BASIC_CHANGED
            | DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_REFRESH_RATE;
    private static final long STANDARD_AND_CONNECTION_DISPLAY_EVENTS =
            STANDARD_DISPLAY_EVENTS
                    | DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_CONNECTION_CHANGED;

    private static final String EVENT_DISPLAY_ADDED = "EVENT_DISPLAY_ADDED";
    private static final String EVENT_DISPLAY_REMOVED = "EVENT_DISPLAY_REMOVED";
    private static final String EVENT_DISPLAY_BASIC_CHANGED = "EVENT_DISPLAY_BASIC_CHANGED";
    private static final String EVENT_DISPLAY_BRIGHTNESS_CHANGED =
            "EVENT_DISPLAY_BRIGHTNESS_CHANGED";
    private static final String EVENT_DISPLAY_HDR_SDR_RATIO_CHANGED =
            "EVENT_DISPLAY_HDR_SDR_RATIO_CHANGED";
    private static final String EVENT_DISPLAY_CONNECTED = "EVENT_DISPLAY_CONNECTED";
    private static final String EVENT_DISPLAY_DISCONNECTED = "EVENT_DISPLAY_DISCONNECTED";
    private static final String EVENT_DISPLAY_REFRESH_RATE_CHANGED =
            "EVENT_DISPLAY_REFRESH_RATE_CHANGED";
    private static final String EVENT_DISPLAY_STATE_CHANGED = "EVENT_DISPLAY_STATE_CHANGED";
    private static final String DISPLAY_GROUP_EVENT_ADDED = "DISPLAY_GROUP_EVENT_ADDED";
    private static final String DISPLAY_GROUP_EVENT_REMOVED = "DISPLAY_GROUP_EVENT_REMOVED";
    private static final String DISPLAY_GROUP_EVENT_CHANGED = "DISPLAY_GROUP_EVENT_CHANGED";
    private static final String TOPOLOGY_CHANGED_EVENT = "TOPOLOGY_CHANGED_EVENT";
    private static final String EVENT_DISPLAY_SNAPSHOT = "EVENT_DISPLAY_SNAPSHOT";

    // For CallbackRecord tests
    private DisplayManagerService.CallbackRecord mCallbackRecord;
    private static final int CALLBACK_RECORD_PID = 1234;
    private static final int CALLBACK_RECORD_UID = 5678;
    private static final int DISPLAY_ID_1 = 1;
    private static final int DISPLAY_ID_2 = 2;

    @Rule(order = 0)
    public final TestRule compatChangeRule = new PlatformCompatChangeRule();
    @Rule(order = 1)
    public final Expect expect = Expect.create();
    @Rule(order = 2)
    public final SetFlagsRule mSetFlagsRule;
    @Rule(order = 3)
    public final FakeSettingsProviderRule mSettingsProviderRule = FakeSettingsProvider.rule();
    @Rule(order = 4)
    public final LocalServiceKeeperRule mLocalServiceKeeperRule = new LocalServiceKeeperRule();
    @Rule(order = 5)
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .setStrictness(Strictness.LENIENT)
                    .spyStatic(SystemProperties.class)
                    .spyStatic(BatteryStatsService.class)
                    .spyStatic(SmallAreaDetectionController.class)
                    .build();

    private Context mContext;
    private int mCallingUid = Process.INVALID_UID;

    @Nullable
    private DisplayManagerService mDisplayManager;

    private Resources mResources;

    private int mHdrConversionMode;

    private int mPreferredHdrOutputType;
    private final List<TestLooperManager> mLooperManagers = new ArrayList<>();
    private UserManager mUserManager;

    private int[] mAllowedHdrOutputTypes;

    private final FakePermissionEnforcer mPermissionEnforcer = new FakePermissionEnforcer();

    private final DisplayManagerService.Injector mShortMockedInjector =
            new DisplayManagerService.Injector() {
                @Override
                VirtualDisplayAdapter getVirtualDisplayAdapter(SyncRoot syncRoot,
                        Context context, Handler handler, DisplayAdapter.Listener listener) {
                    return mMockVirtualDisplayAdapter;
                }

                @Override
                int getCallingUid() {
                    return mCallingUid != Process.INVALID_UID ? mCallingUid : super.getCallingUid();
                }

                @Override
                LocalDisplayAdapter getLocalDisplayAdapter(SyncRoot syncRoot, Context context,
                        Handler handler, DisplayAdapter.Listener displayAdapterListener,
                        DisplayNotificationManager displayNotificationManager,
                        ModeRequestManager modeRequestManager) {
                    return new LocalDisplayAdapter(syncRoot, context, handler,
                            displayAdapterListener,
                            mMockedDisplayNotificationManager,
                            new LocalDisplayAdapter.Injector() {
                                @Override
                                public LocalDisplayAdapter.SurfaceControlProxy
                                        getSurfaceControlProxy() {
                                    return mSurfaceControlProxy;
                                }
                                @Override
                                public DisplayDeviceConfig createDisplayDeviceConfig(
                                        Context context,
                                        long physicalDisplayId, int port, boolean isFirstDisplay) {
                                    return mMockDisplayDeviceConfig;
                                }
                            }, modeRequestManager);
                }

                @Override
                long getDefaultDisplayDelayTimeout() {
                    return SHORT_DEFAULT_DISPLAY_TIMEOUT_MILLIS;
                }

                @Override
                PersistentDataStoreDelegate getPersistentDataStore() {
                    return createInMemoryPersistentDataStore();
                }

                @Override
                IMediaProjectionManager getProjectionService() {
                    return mMockProjectionService;
                }
            };

    class BasicInjector extends DisplayManagerService.Injector {
        @Override
        IMediaProjectionManager getProjectionService() {
            return mMockProjectionService;
        }

        @Override
        ModeRequestManager getModeRequestManager(Looper looper,
                ModeRequestManager.ModeSetter modeSetter, Runnable runnable,
                                                 Runnable performTraversalScheduler) {
            mCapturedModeSetter = modeSetter;
            return mMockModeRequestManager;
        }

        @Override
        int getCallingUid() {
            return mCallingUid != Process.INVALID_UID ? mCallingUid : super.getCallingUid();
        }

        @Override
        VirtualDisplayAdapter getVirtualDisplayAdapter(SyncRoot syncRoot, Context context,
                Handler handler, DisplayAdapter.Listener displayAdapterListener) {
            return new VirtualDisplayAdapter(syncRoot, context, handler, displayAdapterListener,
                    new VirtualDisplayAdapter.SurfaceControlDisplayFactory() {
                        @Override
                        public IBinder createDisplay(String name, boolean secure,
                                boolean optimizeForPower, String uniqueId, int ownerUid,
                                boolean includeContentFromAllUids, float requestedRefreshRate) {
                            return mMockDisplayToken;
                        }

                        @Override
                        public void destroyDisplay(IBinder displayToken) {
                        }

                        @Override
                        public void setDisplayPowerMode(IBinder displayToken, int mode) {
                        }
                    });
        }

        @Override
        LocalDisplayAdapter getLocalDisplayAdapter(SyncRoot syncRoot, Context context,
                Handler handler, DisplayAdapter.Listener displayAdapterListener,
                DisplayNotificationManager displayNotificationManager,
                ModeRequestManager modeRequestManager) {
            return new LocalDisplayAdapter(
                    syncRoot,
                    context,
                    handler,
                    displayAdapterListener,
                    mMockedDisplayNotificationManager,
                    new LocalDisplayAdapter.Injector() {
                        @Override
                        public LocalDisplayAdapter.SurfaceControlProxy getSurfaceControlProxy() {
                            return mSurfaceControlProxy;
                        }
                        @Override
                        public DisplayDeviceConfig createDisplayDeviceConfig(Context context,
                                long physicalDisplayId, int port, boolean isFirstDisplay) {
                            return mMockDisplayDeviceConfig;
                        }
                    }, modeRequestManager);
        }

        @Override
        int setHdrConversionMode(int conversionMode, int preferredHdrOutputType,
                int[] allowedHdrOutputTypes) {
            mHdrConversionMode = conversionMode;
            mPreferredHdrOutputType = preferredHdrOutputType;
            return Display.HdrCapabilities.HDR_TYPE_INVALID;
        }

        @Override
        int[] getSupportedHdrOutputTypes() {
            return new int[]{};
        }

        @Override
        int[] getHdrOutputTypesWithLatency() {
            return new int[]{Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION};
        }

        boolean getHdrOutputConversionSupport() {
            return true;
        }

        @Override
        boolean isDesktopModeSupportedOnInternalDisplay(Context context) {
            return false;
        }

        @Override
        boolean canEnterDesktopMode(Context context) {
            return true;
        }

        @Override
        PersistentDataStoreDelegate getPersistentDataStore() {
            return createInMemoryPersistentDataStore();
        }
    }

    private final DisplayManagerService.Injector mBasicInjector = new BasicInjector();
    private final FakeSettingsProvider mFakeSettingsProvider = new FakeSettingsProvider();
    private final WindowManagerPolicy mWindowManagerPolicy = new FakeWindowManagerPolicy();

    @Mock DisplayNotificationManager mMockedDisplayNotificationManager;
    @Mock ModeRequestManager mMockModeRequestManager;
    private ModeRequestManager.ModeSetter mCapturedModeSetter;
    @Mock IMediaProjectionManager mMockProjectionService;
    @Mock InputManagerInternal mMockInputManagerInternal;
    @Mock VirtualDeviceManagerInternal mMockVirtualDeviceManagerInternal;
    @Mock IVirtualDisplayCallback.Stub mMockAppToken;
    @Mock IVirtualDisplayCallback.Stub mMockAppToken2;

    @Mock IVirtualDisplayCallback.Stub mMockAppToken3;
    @Mock WindowManagerInternal mMockWindowManagerInternal;
    @Mock LightsManager mMockLightsManager;
    @Mock VirtualDisplayAdapter mMockVirtualDisplayAdapter;
    @Mock LocalDisplayAdapter.SurfaceControlProxy mSurfaceControlProxy;
    @Mock IBinder mMockDisplayToken;
    @Mock SensorManagerInternal mMockSensorManagerInternal;
    @Mock SensorManager mSensorManager;
    @Mock DisplayDeviceConfig mMockDisplayDeviceConfig;
    @Mock PackageManagerInternal mMockPackageManagerInternal;
    @Mock DisplayManagerInternal mMockDisplayManagerInternal;
    @Mock ActivityManagerInternal mMockActivityManagerInternal;
    @Mock
    ActivityTaskManagerInternal mMockActivityTaskManagerInternal;
    @Mock DisplayAdapter mMockDisplayAdapter;
    @Mock DisplayTopologyCoordinator mMockDisplayTopologyCoordinator;

    @Captor ArgumentCaptor<ContentRecordingSession> mContentRecordingSessionCaptor;

    @Mock IBatteryStats mMockedBatteryStats;
    @Mock WifiP2pManager mMockedWifiP2pManager;

    private int mUniqueIdCount = 0;

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        // This generates n+1 test runs where n is the number of flags
        return FlagsParameterization.progressionOf(
                // Progressive order, add new flags to the end of this list so older flags are
                // enabled first and newer flags are only tested against enabled older flags.
                Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE,
                com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY);
    }

    public DisplayManagerServiceTest(FlagsParameterization flags) {
        mSetFlagsRule = new SetFlagsRule(SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT, flags);
    }

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mLocalServiceKeeperRule.overrideLocalService(
                InputManagerInternal.class, mMockInputManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                WindowManagerInternal.class, mMockWindowManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                LightsManager.class, mMockLightsManager);
        mLocalServiceKeeperRule.overrideLocalService(
                SensorManagerInternal.class, mMockSensorManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                VirtualDeviceManagerInternal.class, mMockVirtualDeviceManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                PackageManagerInternal.class, mMockPackageManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                DisplayManagerInternal.class, mMockDisplayManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                ActivityManagerInternal.class, mMockActivityManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                ActivityTaskManagerInternal.class, mMockActivityTaskManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                WindowManagerPolicy.class, mWindowManagerPolicy);
        when(BatteryStatsService.getService()).thenReturn(null);
        Display display = mock(Display.class);
        when(display.getDisplayAdjustments()).thenReturn(new DisplayAdjustments());
        when(display.getBrightnessInfo()).thenReturn(mock(BrightnessInfo.class));
        mContext = spy(new ContextWrapper(
                ApplicationProvider.getApplicationContext().createDisplayContext(display)));
        final MockContentResolver resolver = mSettingsProviderRule.mockContentResolver(mContext);
        when(mContext.getContentResolver()).thenReturn(resolver);
        resolver.addProvider(Settings.AUTHORITY, mFakeSettingsProvider);
        mResources = Mockito.spy(mContext.getResources());
        try {
            mLooperManagers.add(InstrumentationRegistry.getInstrumentation()
                    .acquireLooperManager(Looper.getMainLooper()));
            mLooperManagers.add(InstrumentationRegistry.getInstrumentation()
                    .acquireLooperManager(DisplayThread.get().getLooper()));
            mLooperManagers.add(InstrumentationRegistry.getInstrumentation()
                    .acquireLooperManager(BackgroundThread.getHandler().getLooper()));
            mLooperManagers.add(InstrumentationRegistry.getInstrumentation()
                    .acquireLooperManager(UiThread.getHandler().getLooper()));
            manageDisplaysPermission(/* granted= */ false);
            doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                    .checkCallingPermission(eq(ADD_TRUSTED_DISPLAY));
            when(mContext.getResources()).thenReturn(mResources);
            doReturn(60).when(mResources).getInteger(
                    com.android.internal.R.integer.config_defaultPeakRefreshRate);
            doReturn(60).when(mResources).getInteger(
                    com.android.internal.R.integer.config_defaultRefreshRate);
            mUserManager = Mockito.spy(mContext.getSystemService(UserManager.class));
            when(mMockDisplayDeviceConfig.getTempSensor()).thenReturn(
                    SensorData.loadTempSensorUnspecifiedConfig());
            when(mMockDisplayDeviceConfig.getRefreshRateData()).thenReturn(
                    com.android.server.display.config.RefreshRateData.load(null, null));
            when(mMockDisplayDeviceConfig.getLowDisplayBrightnessThresholds())
                    .thenReturn(new float[0]);
            when(mMockDisplayDeviceConfig.getLowAmbientBrightnessThresholds())
                    .thenReturn(new float[0]);
            when(mMockDisplayDeviceConfig.getHighDisplayBrightnessThresholds()).thenReturn(
                    new float[0]);
            when(mMockDisplayDeviceConfig.getHighAmbientBrightnessThresholds()).thenReturn(
                    new float[0]);
            when(mMockDisplayDeviceConfig.getBrightnessAnimationConfigData()).thenReturn(
                    BrightnessAnimationConfigData.loadDefaultValues(0));
            when(mMockDisplayDeviceConfig.getAutoBrightnessConfigData())
                    .thenReturn(AutoBrightnessConfigData.loadDefaultValues(
                            DisplayConfigSourceReason.REASON_DISPLAY_MISSING));
            when(mMockDisplayDeviceConfig.getThermalBrightnessThrottlingDataMapByThrottlingId())
                    .thenReturn(java.util.Collections.emptyMap());
            when(mMockDisplayDeviceConfig.getPowerThrottlingDataMapByThrottlingId())
                    .thenReturn(java.util.Collections.emptyMap());

            when(mMockActivityTaskManagerInternal.getLockTaskModeState()).thenReturn(
                    ActivityManager.LOCK_TASK_MODE_NONE);

            doReturn(Context.PERMISSION_ENFORCER_SERVICE).when(mContext).getSystemServiceName(
                    eq(PermissionEnforcer.class));
            doReturn(mPermissionEnforcer).when(mContext).getSystemService(
                    eq(Context.PERMISSION_ENFORCER_SERVICE));
            doReturn(mock(JobScheduler.class)).when(mContext).getSystemService(JobScheduler.class);
            doAnswer(invocationOnMock -> mock(SmallAreaDetectionController.class)).when(
                    () -> SmallAreaDetectionController.create(any(Context.class)));

            when(mContext.getSystemService(UserManager.class)).thenReturn(mUserManager);
            // Disable binder caches in this process.
            PropertyInvalidatedCache.disableForTestMode();
            setUpDisplay();

            when(mMockModeRequestManager.onUserPreferredModesRequestedLocked(any(), any(), any()))
                    .thenReturn(true);

            // Setup for CallbackRecord tests
            IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
            IBinder mockBinder = mock(IBinder.class);
            when(mockCallback.asBinder()).thenReturn(mockBinder);
            mCallbackRecord =
                    new DisplayManagerService(mContext, mBasicInjector).new CallbackRecord(
                            CALLBACK_RECORD_PID, CALLBACK_RECORD_UID,
                            mockCallback, -1L,
                            ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);
        } catch (Throwable t) {
            releaseLooperManagers();
            throw t;
        }
    }

    @After
    public void tearDown() {
        try {
            if (mDisplayManager != null) {
                mDisplayManager.stop();
            }
            flushHandlers();
        } finally {
            releaseLooperManagers();
        }
    }

    private void releaseLooperManagers() {
        for (TestLooperManager tlm : mLooperManagers) {
            tlm.release();
        }
        mLooperManagers.clear();
    }

    private void setUpDisplay() {
        long[] ids = new long[] {100};
        when(mSurfaceControlProxy.getPhysicalDisplayIds()).thenReturn(ids);
        when(mSurfaceControlProxy.getPhysicalDisplayToken(anyLong()))
                .thenReturn(mMockDisplayToken);
        SurfaceControl.StaticDisplayInfo staticDisplayInfo = new SurfaceControl.StaticDisplayInfo();
        staticDisplayInfo.isInternal = true;
        staticDisplayInfo.port = 100;
        when(mSurfaceControlProxy.getStaticDisplayInfo(anyLong()))
                .thenReturn(staticDisplayInfo);
        SurfaceControl.DynamicDisplayInfo dynamicDisplayMode =
                new SurfaceControl.DynamicDisplayInfo();
        SurfaceControl.DisplayMode displayMode = new SurfaceControl.DisplayMode();
        displayMode.width = 100;
        displayMode.height = 200;
        displayMode.supportedHdrTypes = new int[]{1, 2};
        dynamicDisplayMode.supportedDisplayModes = new SurfaceControl.DisplayMode[] {displayMode};
        when(mSurfaceControlProxy.getDynamicDisplayInfo(anyLong()))
                .thenReturn(dynamicDisplayMode);
        when(mSurfaceControlProxy.getDesiredDisplayModeSpecs(mMockDisplayToken))
                .thenReturn(new SurfaceControl.DesiredDisplayModeSpecs());
    }

    @Test
    public void testCreateVirtualDisplay_sentToInputManager() throws RemoteException {
        // This is to update the display device config such that DisplayManagerService can ignore
        // the usage of SensorManager, which is available only after the PowerManagerService
        // is ready.
        resetConfigToIgnoreSensorManager();
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(false /* safeMode */);
        mDisplayManager.windowManagerAndInputReady();

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Test";
        String uniqueIdPrefix = UNIQUE_ID_PREFIX + mContext.getPackageName() + ":";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH;

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setUniqueId(uniqueId);
        builder.setFlags(flags);
        int displayId = bs.createVirtualDisplay(builder.build(), mMockAppToken /* callback */,
                null /* projection */, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        ArgumentCaptor<List<DisplayViewport>> viewportCaptor = ArgumentCaptor.forClass(List.class);
        verify(mMockInputManagerInternal).setDisplayViewports(viewportCaptor.capture());
        List<DisplayViewport> viewports = viewportCaptor.getValue();

        // Expect to receive at least 2 viewports: at least 1 internal, and 1 virtual
        assertTrue(viewports.size() >= 2);

        DisplayViewport virtualViewport = null;
        DisplayViewport internalViewport = null;
        for (int i = 0; i < viewports.size(); i++) {
            DisplayViewport v = viewports.get(i);
            switch (v.type) {
                case DisplayViewport.VIEWPORT_INTERNAL: {
                    // If more than one internal viewport, this will get overwritten several times,
                    // which for the purposes of this test is fine.
                    internalViewport = v;
                    assertTrue(internalViewport.valid);
                    break;
                }
                case DisplayViewport.VIEWPORT_EXTERNAL: {
                    // External view port is present for auto devices in the form of instrument
                    // cluster.
                    break;
                }
                case DisplayViewport.VIEWPORT_VIRTUAL: {
                    virtualViewport = v;
                    break;
                }
            }
        }
        // INTERNAL viewport gets created upon access.
        assertNotNull(internalViewport);
        assertNotNull(virtualViewport);

        // VIRTUAL
        assertEquals(height, virtualViewport.deviceHeight);
        assertEquals(width, virtualViewport.deviceWidth);
        assertEquals(uniqueIdPrefix + uniqueId, virtualViewport.uniqueId);
        assertEquals(displayId, virtualViewport.displayId);
    }

    @Test
    public void testCanAccessPrivateDisplays_permissionGranted() {
        int testUid = 12345;
        when(mContext.checkPermission(ACCESS_PRIVATE_DISPLAYS, /* pid= */ -1, testUid)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        assertTrue(bs.canAccessPrivateDisplays(testUid));
    }

    @Test
    public void testCanAccessPrivateDisplays_permissionDenied() {
        int testUid = 12345;
        when(mContext.checkPermission(ACCESS_PRIVATE_DISPLAYS, /* pid= */ -1, testUid)).thenReturn(
                PackageManager.PERMISSION_DENIED);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        assertFalse(bs.canAccessPrivateDisplays(testUid));
    }

    @Test
    public void testPhysicalViewports() {
        // This is to update the display device config such that DisplayManagerService can ignore
        // the usage of SensorManager, which is available only after the PowerManagerService
        // is ready.
        resetConfigToIgnoreSensorManager();
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(false /* safeMode */);
        mDisplayManager.windowManagerAndInputReady();

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        final int[] displayIds = bs.getDisplayIds(/* includeDisabled= */ true);
        final int size = displayIds.length;
        assertTrue(size > 0);

        Map<Integer, Integer> expectedDisplayTypeToViewPortTypeMapping = Map.of(
                Display.TYPE_INTERNAL, DisplayViewport.VIEWPORT_INTERNAL,
                Display.TYPE_EXTERNAL, DisplayViewport.VIEWPORT_EXTERNAL
        );
        for (int i = 0; i < size; i++) {
            DisplayInfo info = bs.getDisplayInfo(displayIds[i]);
            assertTrue(expectedDisplayTypeToViewPortTypeMapping.keySet().contains(info.type));
        }

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        ArgumentCaptor<List<DisplayViewport>> viewportCaptor = ArgumentCaptor.forClass(List.class);
        verify(mMockInputManagerInternal).setDisplayViewports(viewportCaptor.capture());
        List<DisplayViewport> viewports = viewportCaptor.getValue();

        // Due to the nature of foldables, we may have a different number of viewports than
        // displays, just verify there's at least one.
        final int viewportSize = viewports.size();
        assertTrue(viewportSize > 0);

        // Now verify that each viewport's displayId is valid.
        Arrays.sort(displayIds);
        for (int i = 0; i < viewportSize; i++) {
            DisplayViewport viewport = viewports.get(i);
            assertNotNull(viewport);
            DisplayInfo displayInfo = bs.getDisplayInfo(viewport.displayId);
            assertTrue(expectedDisplayTypeToViewPortTypeMapping.get(displayInfo.type)
                    == viewport.type);
            assertTrue(viewport.valid);
            assertTrue(Arrays.binarySearch(displayIds, viewport.displayId) >= 0);
        }
    }

    /**
      * Tests that the DisplayViewport for an external display is populated with a valid
      * logical density, even if the underlying DisplayDeviceInfo reports a raw densityDpi of 0.
      * This reproduces a bug where external displays were assigned 0 densityDpi in their viewport,
      * causing CursorInputMapper to disable cursor scaling.
      * In this test, mock an external display with 0 densityDpi and check that the resulting
      * viewport has a calculated density greater than 0.
      */
    @Test
    public void testExternalDisplayViewportDensity() {
        // This is to update the display device config such that DisplayManagerService can ignore
        // the usage of SensorManager, which is available only after the PowerManagerService
        // is ready.
        resetConfigToIgnoreSensorManager();
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(false /* safeMode */);
        mDisplayManager.windowManagerAndInputReady();

        // Create an external display
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager);
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.copyFrom(displayDevice.getDisplayDeviceInfoLocked());
        displayDeviceInfo.width = 3840;
        displayDeviceInfo.height = 2160;
        // Density is 0 for external displays
        displayDeviceInfo.densityDpi = 0;
        displayDeviceInfo.xDpi = 160f;
        displayDeviceInfo.yDpi = 160f;
        displayDeviceInfo.touch = DisplayDeviceInfo.TOUCH_EXTERNAL;
        updateDisplayDeviceInfo(mDisplayManager, displayDevice, displayDeviceInfo);

        // Trigger traversal to populate viewports
        performTraversalInternal(mDisplayManager);
        flushHandlers();

        ArgumentCaptor<List<DisplayViewport>> viewportCaptor = ArgumentCaptor.forClass(List.class);
        verify(mMockInputManagerInternal, atLeastOnce()).setDisplayViewports(
                viewportCaptor.capture());
        List<DisplayViewport> viewports = viewportCaptor.getValue();

        DisplayViewport externalViewport = null;
        for (DisplayViewport v : viewports) {
            if (v.type == DisplayViewport.VIEWPORT_EXTERNAL
                        && displayDeviceInfo.uniqueId.equals(v.uniqueId)) {
                externalViewport = v;
                break;
            }
        }

        assertNotNull("External viewport should be present", externalViewport);
        assertTrue("External viewport density should be greater than 0, but was "
                        + externalViewport.densityDpi,
                externalViewport.densityDpi > 0);
        // The expected density is calculated from DisplayDensityConfiguration.calculateBaseDensity
        // using xDpi=160, yDpi=160.
        assertEquals("External viewport density should be exactly calculated base density",
                218, externalViewport.densityDpi);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testExternalDisplayCountInTopology() throws Exception {

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(false /* safeMode */);
        mDisplayManager.windowManagerAndInputReady();

        assertEquals(0, getExternalDisplayCount(mDisplayManager));

        // Add an external display
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager);
        performTraversalInternal(mDisplayManager);
        flushHandlers();

        LogicalDisplay display = mDisplayManager.getLogicalDisplayMapper()
                .getDisplayLocked(displayDevice);
        int displayId = display.getDisplayIdLocked();

        // Notify that it belongs to topology
        localService.onDisplayBelongToTopologyChanged(displayId, true);
        flushHandlers();

        assertEquals(1, getExternalDisplayCount(mDisplayManager));

        // Remove the external display
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        performTraversalInternal(mDisplayManager);
        flushHandlers();

        assertEquals(0, getExternalDisplayCount(mDisplayManager));
    }


    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testVirtualDisplayCountInTopology() throws Exception {

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(false /* safeMode */);
        mDisplayManager.windowManagerAndInputReady();

        assertEquals(0, getExternalDisplayCount(mDisplayManager));

        // Add a virtual display
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(
                mDisplayManager, new float[]{60f}, Display.TYPE_VIRTUAL);
        performTraversalInternal(mDisplayManager);
        flushHandlers();

        LogicalDisplay display = mDisplayManager.getLogicalDisplayMapper()
                .getDisplayLocked(displayDevice);
        int displayId = display.getDisplayIdLocked();

        // Notify that it belongs to topology
        localService.onDisplayBelongToTopologyChanged(displayId, true);
        flushHandlers();

        assertEquals(1, getExternalDisplayCount(mDisplayManager));

        // Remove the virtual display
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        performTraversalInternal(mDisplayManager);
        flushHandlers();

        assertEquals(0, getExternalDisplayCount(mDisplayManager));
    }


    private int getExternalDisplayCount(DisplayManagerService service) throws Exception {
        Field field = DisplayManagerService.class
                .getDeclaredField("mExternalDisplayCountInTopology");
        field.setAccessible(true);
        AtomicInteger count = (AtomicInteger) field.get(service);
        return count.get();
    }

    @Test
    public void testCreateVirtualDisplayRotatesWithContent() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Rotates With Content Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT;

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), mMockAppToken /* callback */,
                null /* projection */, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertTrue((ddi.flags & DisplayDeviceInfo.FLAG_ROTATES_WITH_CONTENT) != 0);
    }

    @Test
    public void testCreateVirtualRotatesWithContent() throws RemoteException {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Rotates with Content Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT;

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertTrue((ddi.flags & DisplayDeviceInfo.FLAG_ROTATES_WITH_CONTENT) != 0);
    }

    @Test
    public void testCreateVirtualDisplayOwnFocus() throws RemoteException {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Own Focus Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertTrue((ddi.flags & DisplayDeviceInfo.FLAG_OWN_FOCUS) != 0);
    }

    @Test
    public void testCreateVirtualDisplayOwnFocus_nonTrustedDisplay() throws RemoteException {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Own Focus Test -- nonTrustedDisplay";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS;

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertTrue((ddi.flags & DisplayDeviceInfo.FLAG_OWN_FOCUS) == 0);
    }

    @Test
    public void testCreateVirtualDisplayStealTopFocusDisabled() throws RemoteException {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Steal Top Focus Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertTrue((ddi.flags & DisplayDeviceInfo.FLAG_STEAL_TOP_FOCUS_DISABLED) != 0);
    }

    @Test
    public void testCreateVirtualDisplayOwnFocus_nonOwnFocusDisplay() throws RemoteException {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Steal Top Focus Test -- nonOwnFocusDisplay";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertTrue((ddi.flags & DisplayDeviceInfo.FLAG_STEAL_TOP_FOCUS_DISABLED) == 0);
    }

    @Test
    public void testCreateVirtualDisplayOwnFocus_checkDisplayDeviceInfo() throws RemoteException {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        final String uniqueId = "uniqueId --- Own Focus Test -- checkDisplayDeviceInfo";
        float refreshRate = 60.0f;
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        builder.setRequestedRefreshRate(refreshRate);

        // Create a virtual display in its own display group.
        final VirtualDisplayConfig ownerDisplayConfig = builder.build();
        int displayId = bs.createVirtualDisplay(ownerDisplayConfig, /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        DisplayInfo displayInfo = bs.getDisplayInfo(displayId);
        assertNotNull(displayInfo);
        assertTrue((displayInfo.flags & DisplayDeviceInfo.FLAG_OWN_FOCUS) == 0);
        final String displayUniqueId = VirtualDisplayAdapter.generateDisplayUniqueId(
                PACKAGE_NAME, Process.myUid(), ownerDisplayConfig);
        assertEquals(displayInfo.uniqueId, displayUniqueId);
        assertEquals(displayInfo.name, VIRTUAL_DISPLAY_NAME);
        assertEquals(displayInfo.ownerPackageName, PACKAGE_NAME);
        assertEquals(displayInfo.getRefreshRate(), refreshRate, 0.1f);

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertTrue((ddi.flags & DisplayDeviceInfo.FLAG_OWN_FOCUS) == 0);
        assertEquals(ddi.width, width);
        assertEquals(ddi.height, height);
        assertEquals(ddi.name, displayInfo.name);
        assertEquals(ddi.ownerPackageName, displayInfo.ownerPackageName);
        assertEquals(ddi.uniqueId, displayInfo.uniqueId);
        assertEquals(ddi.renderFrameRate, displayInfo.getRefreshRate(), 0.1f);
    }

    @Test
    @EnableCompatChanges({ActivityInfo.MASK_PRESENTATION_FLAGS_ON_INTERNAL_DISPLAYS})
    public void getDisplayInfo_maskPresentationFlagOnInternalDisplay() {
        assertPresentationFlagMasking(Display.TYPE_INTERNAL, /* shouldBeMasked= */ true);
    }

    @Test
    @DisableCompatChanges({ActivityInfo.MASK_PRESENTATION_FLAGS_ON_INTERNAL_DISPLAYS})
    public void getDisplayInfo_noMaskPresentationFlagOnInternalDisplay_overrideDisabled() {
        assertPresentationFlagMasking(Display.TYPE_INTERNAL, /* shouldBeMasked= */ false);
    }

    @Test
    @EnableCompatChanges({ActivityInfo.MASK_PRESENTATION_FLAGS_ON_INTERNAL_DISPLAYS})
    public void getDisplayInfo_noMaskPresentationFlagOnExternalDisplay() {
        assertPresentationFlagMasking(Display.TYPE_EXTERNAL, /* shouldBeMasked= */ false);
    }

    private void assertPresentationFlagMasking(int displayType, boolean shouldBeMasked) {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        int displayId = Display.DEFAULT_DISPLAY;

        // Force set FLAG_PRESENTATION for testing
        synchronized (mDisplayManager.getSyncRoot()) {
            LogicalDisplay display = mDisplayManager.getLogicalDisplayMapper().getDisplayLocked(
                    displayId);
            DisplayInfo internalInfo = display.getDisplayInfoLocked();
            internalInfo.type = displayType;
            internalInfo.flags |= Display.FLAG_PRESENTATION;
        }

        DisplayInfo info = bs.getDisplayInfo(displayId);
        if (shouldBeMasked) {
            assertEquals(0, info.flags & Display.FLAG_PRESENTATION);
        } else {
            assertNotEquals(0, info.flags & Display.FLAG_PRESENTATION);
        }
    }

    /**
     * Tests that the virtual display is created along-side the default display.
     */
    @Test
    public void testStartVirtualDisplayWithDefaultDisplay_Succeeds() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);
    }

    /**
     * Tests that we send the device state to window manager
     */
    @Test
    public void testOnStateChanged_sendsStateChangedEventToWm() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DeviceStateListener listener = mDisplayManager.new DeviceStateListener();
        IDisplayManagerCallback displayChangesCallback = registerDisplayChangeCallback(
                mDisplayManager);

        listener.onDeviceStateChanged(new DeviceState(
                new DeviceState.Configuration.Builder(123 /* identifier */,
                        "TEST" /* name */).build()));
        flushHandlers();

        InOrder inOrder = inOrder(mMockWindowManagerInternal, displayChangesCallback);
        // Verify there are no display events before WM call
        inOrder.verify(displayChangesCallback, never()).onDisplayEvent(anyInt(), anyInt());
        inOrder.verify(mMockWindowManagerInternal).onDisplayManagerReceivedDeviceState(123);
    }

    @Test
    public void testDockedDeviceState_displayStateUpdated() {
        mDisplayManager = new DisplayManagerService(mContext,
                mShortMockedInjector);
        DisplayManagerService.LocalService localService = mDisplayManager.new LocalService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DeviceStateListener listener = mDisplayManager.new DeviceStateListener();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();

        DisplayDevice internalDisplayDevice;
        synchronized (mDisplayManager.getSyncRoot()) {
            internalDisplayDevice = logicalDisplayMapper.getDisplayLocked(
                    Display.DEFAULT_DISPLAY).getPrimaryDisplayDeviceLocked();
        }
        // Create external display
        FakeDisplayDevice externalDisplayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        int externalDisplayId = getDisplayIdForDisplayDevice(mDisplayManager,
                displayManagerBinderService, externalDisplayDevice);
        initDisplayPowerController(localService);
        mDisplayManager.enableConnectedDisplay(externalDisplayId, /* enabled= */ true);
        int internalGroupId, externalGroupId;
        synchronized (mDisplayManager.getSyncRoot()) {
            internalGroupId = logicalDisplayMapper.getDisplayGroupIdFromDisplayIdLocked(
                    Display.DEFAULT_DISPLAY);
            externalGroupId = logicalDisplayMapper.getDisplayGroupIdFromDisplayIdLocked(
                    externalDisplayId);
        }
        DisplayManagerInternal.DisplayPowerRequest dpr =
                new DisplayManagerInternal.DisplayPowerRequest();
        // Initialize DPCs
        localService.requestPowerState(internalGroupId, dpr, /* waitForNegativeProximity= */ false);
        localService.requestPowerState(externalGroupId, dpr, /* waitForNegativeProximity= */ false);
        flushHandlers();

        listener.onDeviceStateChanged(
                new DeviceState(new DeviceState.Configuration.Builder(/* identifier= */ 123,
                        /* name= */ "Docked").setPhysicalProperties(
                        Set.of(DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED))
                        .build()));
        flushHandlers();
        // Initialize any new DPCs
        localService.requestPowerState(internalGroupId, dpr, /* waitForNegativeProximity= */ false);
        localService.requestPowerState(externalGroupId, dpr, /* waitForNegativeProximity= */ false);
        flushHandlers();

        synchronized (mDisplayManager.getSyncRoot()) {
            assertEquals(Display.STATE_OFF,
                    mDisplayManager.getLogicalDisplayMapper().getDisplayLocked(
                            internalDisplayDevice).getPrimaryDisplayDeviceLocked()
                            .getDisplayDeviceInfoLocked().committedState);
            assertEquals(Display.STATE_ON,
                    mDisplayManager.getLogicalDisplayMapper().getDisplayLocked(
                            externalDisplayDevice).getPrimaryDisplayDeviceLocked()
                            .getDisplayDeviceInfoLocked().committedState);
        }

        listener.onDeviceStateChanged(
                new DeviceState(new DeviceState.Configuration.Builder(/* identifier= */ 456,
                        /* name= */ "Lid open").setPhysicalProperties(
                                Set.of(DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_OPEN))
                        .setSystemProperties(
                                Set.of(DeviceState.PROPERTY_POWER_CONFIGURATION_TRIGGER_WAKE))
                        .build()));
        flushHandlers();
        // Initialize any new DPCs
        localService.requestPowerState(internalGroupId, dpr, /* waitForNegativeProximity= */ false);
        localService.requestPowerState(externalGroupId, dpr, /* waitForNegativeProximity= */ false);
        flushHandlers();

        synchronized (mDisplayManager.getSyncRoot()) {
            assertEquals(Display.STATE_ON,
                    mDisplayManager.getLogicalDisplayMapper().getDisplayLocked(
                            internalDisplayDevice).getPrimaryDisplayDeviceLocked()
                            .getDisplayDeviceInfoLocked().committedState);
            assertEquals(Display.STATE_ON,
                    mDisplayManager.getLogicalDisplayMapper().getDisplayLocked(
                            externalDisplayDevice).getPrimaryDisplayDeviceLocked()
                            .getDisplayDeviceInfoLocked().committedState);
        }
    }

    /**
     * Tests that there should be a display change notification to WindowManager to update its own
     * internal state for things like display cutout when nonOverrideDisplayInfo is changed.
     */
    @Test
    public void testShouldNotifyChangeWhenNonOverrideDisplayInfoChanged() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        // Add the FakeDisplayDevice
        FakeDisplayDevice displayDevice = new FakeDisplayDevice();
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.width = 100;
        displayDeviceInfo.height = 200;
        displayDeviceInfo.supportedModes = new Display.Mode[1];
        displayDeviceInfo.supportedModes[0] = new Display.Mode(1, 100, 200, 60f);
        displayDeviceInfo.modeId = 1;
        final Rect zeroRect = new Rect();
        displayDeviceInfo.displayCutout = new DisplayCutout(
                Insets.of(0, 10, 0, 0),
                zeroRect, new Rect(0, 0, 10, 10), zeroRect, zeroRect);
        displayDeviceInfo.flags = DisplayDeviceInfo.FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY;
        displayDeviceInfo.address = createTestDisplayAddress();
        displayDevice.setDisplayDeviceInfo(displayDeviceInfo);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);
        flushHandlers();

        // Find the display id of the added FakeDisplayDevice
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, bs, displayDevice);
        // Setup override DisplayInfo
        DisplayInfo overrideInfo = bs.getDisplayInfo(displayId);
        mDisplayManager.setDisplayInfoOverrideFromWindowManagerInternal(displayId, overrideInfo);

        FakeDisplayManagerCallback callback = registerDisplayListenerCallback(
                mDisplayManager, bs, displayDevice);
        // Simulate DisplayDevice change
        DisplayDeviceInfo displayDeviceInfo2 = new DisplayDeviceInfo();
        displayDeviceInfo2.copyFrom(displayDeviceInfo);
        displayDeviceInfo2.displayCutout = null;
        displayDevice.setDisplayDeviceInfo(displayDeviceInfo2);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_CHANGED);

        flushHandlers();
        assertThat(callback.receivedEvents())
                .containsExactly(EVENT_DISPLAY_SNAPSHOT, EVENT_DISPLAY_BASIC_CHANGED);
    }

    /**
     * Tests that we get a Runtime exception when we cannot initialize the default display.
     */
    @Test
    public void testStartVirtualDisplayWithDefDisplay_NoDefaultDisplay() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        flushHandlers();

        try {
            mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);
        } catch (RuntimeException e) {
            return;
        }
        fail("Expected DisplayManager to throw RuntimeException when it cannot initialize the"
                + " default display");
    }

    /**
     * Tests that we get a Runtime exception when we cannot initialize the virtual display.
     */
    @Test
    public void testStartVirtualDisplayWithDefDisplay_NoVirtualDisplayAdapter() {
        mDisplayManager = new DisplayManagerService(mContext,
                new DisplayManagerService.Injector() {
                    @Override
                    VirtualDisplayAdapter getVirtualDisplayAdapter(SyncRoot syncRoot,
                            Context context, Handler handler, DisplayAdapter.Listener listener) {
                        return null;  // return null for the adapter.  This should cause a failure.
                    }

                    @Override
                    long getDefaultDisplayDelayTimeout() {
                        return SHORT_DEFAULT_DISPLAY_TIMEOUT_MILLIS;
                    }
                });
        try {
            mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);
        } catch (RuntimeException e) {
            return;
        }
        fail("Expected DisplayManager to throw RuntimeException when it cannot initialize the"
                + " virtual display adapter");
    }

    /**
     * Tests that an exception is raised for too dark a brightness configuration.
     */
    @Test
    public void testTooDarkBrightnessConfigurationThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        Curve minimumBrightnessCurve = mDisplayManager.getMinimumBrightnessCurveInternal();
        float[] lux = minimumBrightnessCurve.getX();
        float[] minimumNits = minimumBrightnessCurve.getY();
        float[] nits = new float[minimumNits.length];
        // For every control point, assert that making it slightly lower than the minimum throws an
        // exception.
        for (int i = 0; i < nits.length; i++) {
            for (int j = 0; j < nits.length; j++) {
                nits[j] = minimumNits[j];
                if (j == i) {
                    nits[j] -= 0.1f;
                }
                if (nits[j] < 0) {
                    nits[j] = 0;
                }
            }
            BrightnessConfiguration config =
                    new BrightnessConfiguration.Builder(lux, nits).build();
            Exception thrown = null;
            try {
                mDisplayManager.validateBrightnessConfiguration(config);
            } catch (IllegalArgumentException e) {
                thrown = e;
            }
            assertNotNull("Building too dark a brightness configuration must throw an exception");
        }
    }

    /**
     * Tests that no exception is raised for not too dark a brightness configuration.
     */
    @Test
    public void testBrightEnoughBrightnessConfigurationDoesNotThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        Curve minimumBrightnessCurve = mDisplayManager.getMinimumBrightnessCurveInternal();
        float[] lux = minimumBrightnessCurve.getX();
        float[] nits = minimumBrightnessCurve.getY();
        BrightnessConfiguration config = new BrightnessConfiguration.Builder(lux, nits).build();
        mDisplayManager.validateBrightnessConfiguration(config);
    }

    /**
     * Tests that null brightness configurations are alright.
     */
    @Test
    public void testNullBrightnessConfiguration() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        mDisplayManager.validateBrightnessConfiguration(null);
    }

    /**
     * Tests that collection of display color sampling results are sensible.
     */
    @Test
    public void testDisplayedContentSampling() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(0);
        assertNotNull(ddi);

        DisplayedContentSamplingAttributes attr =
                mDisplayManager.getDisplayedContentSamplingAttributesInternal(0);
        if (attr == null) return; //sampling not supported on device, skip remainder of test.

        boolean enabled = mDisplayManager.setDisplayedContentSamplingEnabledInternal(0, true, 0, 0);
        assertTrue(enabled);

        mDisplayManager.setDisplayedContentSamplingEnabledInternal(0, false, 0, 0);
        DisplayedContentSample sample = mDisplayManager.getDisplayedContentSampleInternal(0, 0, 0);
        assertNotNull(sample);

        long numPixels = ddi.width * ddi.height * sample.getNumFrames();
        long[] samples = sample.getSampleComponent(DisplayedContentSample.ColorComponent.CHANNEL0);
        assertTrue(samples.length == 0 || LongStream.of(samples).sum() == numPixels);

        samples = sample.getSampleComponent(DisplayedContentSample.ColorComponent.CHANNEL1);
        assertTrue(samples.length == 0 || LongStream.of(samples).sum() == numPixels);

        samples = sample.getSampleComponent(DisplayedContentSample.ColorComponent.CHANNEL2);
        assertTrue(samples.length == 0 || LongStream.of(samples).sum() == numPixels);

        samples = sample.getSampleComponent(DisplayedContentSample.ColorComponent.CHANNEL3);
        assertTrue(samples.length == 0 || LongStream.of(samples).sum() == numPixels);
    }

    /**
     * Tests that the virtual display is created with
     * {@link VirtualDisplayConfig.Builder#setDisplayIdToMirror(int)}
     */
    @Test
    @FlakyTest(bugId = 127687569)
    public void testCreateVirtualDisplay_displayIdToMirror() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        DisplayManagerService.LocalService localDisplayManager = mDisplayManager.new LocalService();

        final String uniqueId = "uniqueId --- displayIdToMirrorTest";
        final int width = 600;
        final int height = 800;
        final int dpi = 320;

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setUniqueId(uniqueId);
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        final int firstDisplayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        // The second virtual display requests to mirror the first virtual display.
        final String uniqueId2 = "uniqueId --- displayIdToMirrorTest #2";
        when(mMockAppToken2.asBinder()).thenReturn(mMockAppToken2);
        final VirtualDisplayConfig.Builder builder2 = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi).setUniqueId(uniqueId2);
        builder2.setUniqueId(uniqueId2);
        builder2.setMirroringDisplayConfig(
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setDisplayIdToMirror(firstDisplayId)
                        .build());
        builder2.setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR);
        final int secondDisplayId = binderService.createVirtualDisplay(builder2.build(),
                mMockAppToken2 /* callback */, null /* projection */,
                PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        performTraversalInternal(mDisplayManager);

        flushHandlers();

        // The displayId to mirror should be a default display if there is none initially.
        assertEquals(localDisplayManager.getDisplayIdToMirror(firstDisplayId),
                Display.DEFAULT_DISPLAY);
        assertEquals(localDisplayManager.getDisplayIdToMirror(secondDisplayId),
                firstDisplayId);
    }

    /** Tests that a trusted virtual display is created in a device display group. */
    @Test
    public void createVirtualDisplay_addsTrustedDisplaysToDeviceDisplayGroups() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        when(mMockAppToken2.asBinder()).thenReturn(mMockAppToken2);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Create a first virtual display. A display group should be created for this display on the
        // virtual device.
        final VirtualDisplayConfig.Builder builder1 =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- device display group")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_TRUSTED);
        int displayId1 =
                localService.createVirtualDisplay(
                        builder1.build(),
                        mMockAppToken2 /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId1 = localService.getDisplayInfo(displayId1).displayGroupId;
        assertNotEquals(displayGroupId1, Display.DEFAULT_DISPLAY_GROUP);

        // Create a second virtual display. This should be added to the previously created display
        // group.
        final VirtualDisplayConfig.Builder builder2 =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- device display group")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_TRUSTED);

        int displayId2 =
                localService.createVirtualDisplay(
                        builder2.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId2 = localService.getDisplayInfo(displayId2).displayGroupId;

        assertEquals(
                "Both displays should be added to the same displayGroup.",
                displayGroupId1,
                displayGroupId2);
    }

    /** Tests that an untrusted virtual display is created in the default display group. */
    @Test
    public void createVirtualDisplay_addsUntrustedDisplayToDefaultDisplayGroups() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);
        // Create the virtual display. It is untrusted, so it should go into the default group.
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- device display group");

        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId = localService.getDisplayInfo(displayId).displayGroupId;
        assertEquals(displayGroupId, Display.DEFAULT_DISPLAY_GROUP);
    }

    /**
     * Tests that the virtual display is not added to the device display group when
     * VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP is set.
     */
    @Test
    public void createVirtualDisplay_addsDisplaysToOwnDisplayGroups() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        when(mMockAppToken2.asBinder()).thenReturn(mMockAppToken2);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Create a first virtual display. A display group should be created for this display on the
        // virtual device.
        final VirtualDisplayConfig.Builder builder1 =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- device display group")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_TRUSTED);

        int displayId1 =
                localService.createVirtualDisplay(
                        builder1.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId1 = localService.getDisplayInfo(displayId1).displayGroupId;
        assertNotEquals(displayGroupId1, Display.DEFAULT_DISPLAY_GROUP);

        // Create a second virtual display. With the flag VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP,
        // the display should not be added to the previously created display group.
        final VirtualDisplayConfig.Builder builder2 =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP
                                | VIRTUAL_DISPLAY_FLAG_TRUSTED)
                        .setUniqueId("uniqueId --- own display group");

        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        int displayId2 =
                localService.createVirtualDisplay(
                        builder2.build(),
                        mMockAppToken2 /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId2 = localService.getDisplayInfo(displayId2).displayGroupId;
        assertNotEquals(displayGroupId2, Display.DEFAULT_DISPLAY_GROUP);

        assertNotEquals(
                "Display 1 should be in the device display group and display 2 in its own display"
                        + " group.",
                displayGroupId1,
                displayGroupId2);
    }

    @Test
    @EnableFlags({Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE,
            Flags.FLAG_VIRTUAL_DISPLAYS_CONNECTED_DISPLAYS_IN_DMS,
            Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS,
            com.android.window.flags.Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE})
    public void createVirtualDisplay_withAllowsContentModeSwitch_doesNotGetDeviceDisplayGroup()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        doReturn(true).when(mResources).getBoolean(
                com.android.internal.R.bool.config_isDesktopModeSupported);
        doReturn(true).when(mResources).getBoolean(
                com.android.internal.R.bool.config_canInternalDisplayHostDesktops);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- no device display group")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_TRUSTED
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH);

        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId = localService.getDisplayInfo(displayId).displayGroupId;
        assertEquals(Display.DEFAULT_DISPLAY_GROUP, displayGroupId);
    }

    @Test
    @EnableFlags({Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE,
            Flags.FLAG_VIRTUAL_DISPLAYS_CONNECTED_DISPLAYS_IN_DMS})
    public void createVirtualDisplay_withoutAllowsContentModeSwitch_getsDeviceDisplayGroup()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        doReturn(true).when(mResources).getBoolean(
                com.android.internal.R.bool.config_isDesktopModeSupported);
        doReturn(true).when(mResources).getBoolean(
                com.android.internal.R.bool.config_canInternalDisplayHostDesktops);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- gets device display group")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_TRUSTED);

        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId = localService.getDisplayInfo(displayId).displayGroupId;
        assertNotEquals(Display.DEFAULT_DISPLAY_GROUP, displayGroupId);
    }



    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE)
    @DisableFlags(Flags.FLAG_VIRTUAL_DISPLAYS_CONNECTED_DISPLAYS_IN_DMS)
    public void createVirtualDisplay_connectedDisplaysInDmsDisabled_getsDeviceDisplayGroup()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        doReturn(true).when(mResources).getBoolean(
                com.android.internal.R.bool.config_isDesktopModeSupported);
        doReturn(true).when(mResources).getBoolean(
                com.android.internal.R.bool.config_canInternalDisplayHostDesktops);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- gets device display group")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_TRUSTED
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH);

        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        int displayGroupId = localService.getDisplayInfo(displayId).displayGroupId;
        assertNotEquals(Display.DEFAULT_DISPLAY_GROUP, displayGroupId);
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDisplay_withCaptureLayersBelow() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        final WindowId windowIdMock = mock(WindowId.class);
        final IWindowId iWindowIdMock = mock(IWindowId.class);
        when(windowIdMock.getTarget()).thenReturn(iWindowIdMock);

        MirroringDisplayConfig mirroringConfig = new MirroringDisplayConfig.Builder()
                .setCaptureLayersBelow(windowIdMock)
                .build();
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- stop layer")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                        .setMirroringDisplayConfig(mirroringConfig);

        int displayId = localService.createVirtualDisplay(
                builder.build(),
                mMockAppToken /* callback */,
                virtualDevice /* virtualDeviceToken */,
                mock(DisplayWindowPolicyController.class),
                PACKAGE_NAME,
                Process.myUid());

        String uniqueId = localService.getDisplayInfo(displayId).uniqueId;
        verify(mMockWindowManagerInternal).setCaptureLayersBelow(
                eq(uniqueId),
                eq(Display.TYPE_VIRTUAL),
                eq(iWindowIdMock));
    }

    @Test
    public void createVirtualDisplay_uniqueIdProvidedWithoutTrustedPermission_throwsException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId");

        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkCallingPermission(eq(ADD_TRUSTED_DISPLAY));

        assertThrows(SecurityException.class, () -> {
            binderService.createVirtualDisplay(builder.build(), mMockAppToken /* callback */,
                    null /* projection */, PACKAGE_NAME);
        });
    }

    @Test
    public void createVirtualDisplay_uniqueIdProvidedWithTrustedPermission_success() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId");

        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingPermission(eq(ADD_TRUSTED_DISPLAY));

        int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);

        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
    }

    @Test
    public void displaysInDeviceOrOwnDisplayGroupShouldPreserveAlwaysUnlockedFlag()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        when(mMockAppToken2.asBinder()).thenReturn(mMockAppToken2);
        when(mMockAppToken3.asBinder()).thenReturn(mMockAppToken3);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        // Allow an ALWAYS_UNLOCKED display to be created.
        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        when(mContext.checkCallingPermission(ADD_ALWAYS_UNLOCKED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Create a virtual display in a device display group.
        final VirtualDisplayConfig deviceDisplayGroupDisplayConfig =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- device display group 1")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED
                                | VIRTUAL_DISPLAY_FLAG_TRUSTED)
                        .build();

        int deviceDisplayGroupDisplayId =
                localService.createVirtualDisplay(
                        deviceDisplayGroupDisplayConfig,
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        // Check that FLAG_ALWAYS_UNLOCKED is set.
        assertNotEquals(
                "FLAG_ALWAYS_UNLOCKED should be set for displays created in a device display"
                        + " group.",
                (mDisplayManager.getDisplayDeviceInfoInternal(deviceDisplayGroupDisplayId).flags
                        & DisplayDeviceInfo.FLAG_ALWAYS_UNLOCKED),
                0);

        // Create a virtual display in its own display group.
        final VirtualDisplayConfig ownDisplayGroupConfig =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- own display group 1")
                        .setFlags(
                                VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED
                                        | VIRTUAL_DISPLAY_FLAG_TRUSTED
                                        | VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP)
                        .build();

        int ownDisplayGroupDisplayId =
                localService.createVirtualDisplay(
                        ownDisplayGroupConfig,
                        mMockAppToken2 /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        // Check that FLAG_ALWAYS_UNLOCKED is set.
        assertNotEquals(
                "FLAG_ALWAYS_UNLOCKED should be set for displays created in their own display"
                        + " group.",
                (mDisplayManager.getDisplayDeviceInfoInternal(ownDisplayGroupDisplayId).flags
                        & DisplayDeviceInfo.FLAG_ALWAYS_UNLOCKED),
                0);

        // Create a virtual display in a device display group.
        final VirtualDisplayConfig defaultDisplayGroupConfig =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- default display group 1")
                        .setFlags(VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED)
                        .build();

        int defaultDisplayGroupDisplayId =
                localService.createVirtualDisplay(
                        defaultDisplayGroupConfig,
                        mMockAppToken3 /* callback */,
                        null /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        // Check that FLAG_ALWAYS_UNLOCKED is not set.
        assertEquals(
                "FLAG_ALWAYS_UNLOCKED should not be set for displays created in the default"
                        + " display group.",
                (mDisplayManager.getDisplayDeviceInfoInternal(defaultDisplayGroupDisplayId).flags
                        & DisplayDeviceInfo.FLAG_ALWAYS_UNLOCKED),
                0);
    }

    /**
     * Tests that it's not allowed to create an auto-mirror virtual display without
     * CAPTURE_VIDEO_OUTPUT permission or a virtual device.
     */
    @Test
    public void createAutoMirrorDisplay_withoutPermission_withoutVirtualDevice_throwsException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT)).thenReturn(
                PackageManager.PERMISSION_DENIED);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                        .setUniqueId("uniqueId --- mirror display");
        assertThrows(SecurityException.class, () -> {
            localService.createVirtualDisplay(
                    builder.build(),
                    mMockAppToken /* callback */,
                    null /* virtualDeviceToken */,
                    mock(DisplayWindowPolicyController.class),
                    PACKAGE_NAME,
                    Process.myUid());
        });
    }

    /**
     * Tests that it is not allowed to create an auto-mirror virtual display for a virtual device
     * without mirror display creation capability.
     */
    @Test
    public void createAutoMirrorDisplay_withoutPermission_throwsException() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(false);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT)).thenReturn(
                PackageManager.PERMISSION_DENIED);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                        .setUniqueId("uniqueId --- mirror display");
        assertThrows(SecurityException.class, () -> {
            localService.createVirtualDisplay(
                    builder.build(),
                    mMockAppToken /* callback */,
                    virtualDevice /* virtualDeviceToken */,
                    mock(DisplayWindowPolicyController.class),
                    PACKAGE_NAME,
                    Process.myUid());
        });
    }

    /**
     * Tests that the virtual display is added to the default display group when created with
     * VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR using a virtual device.
     */
    @Test
    public void createAutoMirrorVirtualDisplay_addsDisplayToDefaultDisplayGroup() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        // Create an auto-mirror virtual display using a virtual device.
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                        .setUniqueId("uniqueId --- default display group");
        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());

        // The virtual display should be in the default display group.
        assertEquals(Display.DEFAULT_DISPLAY_GROUP,
                localService.getDisplayInfo(displayId).displayGroupId);
    }

    /**
     * Tests that the virtual display mirrors the default display when created with
     * VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR using a virtual device.
     */
    @Test
    public void createAutoMirrorVirtualDisplay_mirrorsDefaultDisplay() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        // Create an auto-mirror virtual display using a virtual device.
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                        .setUniqueId("uniqueId --- mirror display");
        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());

        // The virtual display should mirror the default display.
        assertEquals(Display.DEFAULT_DISPLAY, localService.getDisplayIdToMirror(displayId));
    }

    /**
     * Tests that the virtual display does not mirror any other display when created with
     * VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY using a virtual device.
     */
    @Test
    public void createOwnContentOnlyVirtualDisplay_doesNotMirrorAnyDisplay() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        // Create an auto-mirror virtual display using a virtual device.
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
                        .setUniqueId("uniqueId --- own content only display");
        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());

        // The virtual display should not mirror any display.
        assertEquals(Display.INVALID_DISPLAY, localService.getDisplayIdToMirror(displayId));
        // The virtual display should have FLAG_OWN_CONTENT_ONLY set.
        assertEquals(DisplayDeviceInfo.FLAG_OWN_CONTENT_ONLY,
                (mDisplayManager.getDisplayDeviceInfoInternal(displayId).flags
                        & DisplayDeviceInfo.FLAG_OWN_CONTENT_ONLY));
    }

    /**
     * Tests that the virtual display should not be always unlocked when created with
     * VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR using a virtual device.
     */
    @Test
    public void createAutoMirrorVirtualDisplay_flagAlwaysUnlockedNotSet() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);
        when(mContext.checkCallingPermission(ADD_ALWAYS_UNLOCKED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Create an auto-mirror virtual display using a virtual device.
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                                | VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED)
                        .setUniqueId("uniqueId --- mirror display");
        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());

        // The virtual display should not have FLAG_ALWAYS_UNLOCKED set.
        assertEquals(0, (mDisplayManager.getDisplayDeviceInfoInternal(displayId).flags
                & DisplayDeviceInfo.FLAG_ALWAYS_UNLOCKED));
    }

    /**
     * Tests that the virtual display should not allow presentation when created with
     * VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR using a virtual device.
     */
    @Test
    public void createAutoMirrorVirtualDisplay_flagPresentationNotSet() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        // Create an auto-mirror virtual display using a virtual device.
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                                | VIRTUAL_DISPLAY_FLAG_PRESENTATION)
                        .setUniqueId("uniqueId --- mirror display");
        int displayId =
                localService.createVirtualDisplay(
                        builder.build(),
                        mMockAppToken /* callback */,
                        virtualDevice /* virtualDeviceToken */,
                        mock(DisplayWindowPolicyController.class),
                        PACKAGE_NAME,
                        Process.myUid());

        // The virtual display should not have FLAG_PRESENTATION set.
        assertEquals(0, (mDisplayManager.getDisplayDeviceInfoInternal(displayId).flags
                & DisplayDeviceInfo.FLAG_PRESENTATION));
    }

    @Test
    public void testGetDisplayIdToMirror() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        DisplayManagerService.LocalService localDisplayManager = mDisplayManager.new LocalService();

        final String uniqueId = "uniqueId --- displayIdToMirrorTest";
        final int width = 600;
        final int height = 800;
        final int dpi = 320;

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi)
                .setUniqueId(uniqueId)
                .setFlags(VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        final int firstDisplayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        // The second virtual display requests to mirror the first virtual display.
        final String uniqueId2 = "uniqueId --- displayIdToMirrorTest #2";
        when(mMockAppToken2.asBinder()).thenReturn(mMockAppToken2);
        final VirtualDisplayConfig.Builder builder2 = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi)
                .setUniqueId(uniqueId2)
                .setMirroringDisplayConfig(
                        new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                                .setWindowManagerMirroringEnabled(true)
                                .build());
        final int secondDisplayId = binderService.createVirtualDisplay(builder2.build(),
                mMockAppToken2 /* callback */, null /* projection */,
                PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        performTraversalInternal(mDisplayManager);

        flushHandlers();

        // The displayId to mirror should be a invalid since the display had flag OWN_CONTENT_ONLY
        assertEquals(localDisplayManager.getDisplayIdToMirror(firstDisplayId),
                Display.INVALID_DISPLAY);
        // The second display has mirroring managed by WindowManager so the mirror displayId should
        // be invalid.
        assertEquals(localDisplayManager.getDisplayIdToMirror(secondDisplayId),
                Display.INVALID_DISPLAY);
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testCreateVirtualDisplay_setTaskToMirror_enablesWindowManagerMirroring()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mContext).checkCallingPermission(eq(CAPTURE_VIDEO_OUTPUT));
        doReturn(true).when(mMockWindowManagerInternal)
                .setContentRecordingSession(any(ContentRecordingSession.class));

        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.BinderService binderService =
                mDisplayManager.new BinderService();
        DisplayManagerService.LocalService localDisplayManager =
                mDisplayManager.new LocalService();

        final String uniqueId = "uniqueId --- setTaskToMirrorTest";
        final int width = 600;
        final int height = 800;
        final int dpi = 320;

        LaunchCookie launchCookie = new LaunchCookie();

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi)
                .setUniqueId(uniqueId)
                .setFlags(VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                .setMirroringDisplayConfig(new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setTaskToMirror(launchCookie)
                        .build());

        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        performTraversalInternal(mDisplayManager);

        flushHandlers();

        // Verify that the Display Manager instructs WMS to NOT start display mirroring,
        // which ensures that WindowManager mirroring will be used instead.
        assertThat(localDisplayManager.getDisplayIdToMirror(displayId))
                .isEqualTo(Display.INVALID_DISPLAY);

        ArgumentCaptor<ContentRecordingSession> sessionCaptor =
                ArgumentCaptor.forClass(ContentRecordingSession.class);
        verify(mMockWindowManagerInternal).setContentRecordingSession(sessionCaptor.capture());
        assertThat(sessionCaptor.getValue().getRecordingOwnerUid())
                .isEqualTo(Binder.getCallingUid());
    }

    @Test
    public void testGetDisplayIdsForGroup() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        // Create display 1
        FakeDisplayDevice displayDevice1 =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        LogicalDisplay display1 = logicalDisplayMapper.getDisplayLocked(displayDevice1);
        final int groupId1 = display1.getDisplayInfoLocked().displayGroupId;
        // Create display 2
        FakeDisplayDevice displayDevice2 =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        LogicalDisplay display2 = logicalDisplayMapper.getDisplayLocked(displayDevice2);
        final int groupId2 = display2.getDisplayInfoLocked().displayGroupId;
        // Both displays should be in the same display group
        assertEquals(groupId1, groupId2);
        final int[] expectedDisplayIds = new int[]{
                display1.getDisplayIdLocked(), display2.getDisplayIdLocked()};

        final int[] displayIds = localService.getDisplayIdsForGroup(groupId1);

        assertArrayEquals(expectedDisplayIds, displayIds);
    }

    @Test
    public void testGetDisplayIdsForUnknownGroup() throws Exception {
        final int unknownDisplayGroupId = 999;
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        // Verify that display manager does not have display group
        assertNull(logicalDisplayMapper.getDisplayGroupLocked(unknownDisplayGroupId));

        final int[] displayIds = localService.getDisplayIdsForGroup(unknownDisplayGroupId);

        assertEquals(0, displayIds.length);
    }

    @Test
    public void testGetDisplayIdsByGroupsIds() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        // Create display 1
        FakeDisplayDevice displayDevice1 =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        LogicalDisplay display1 = logicalDisplayMapper.getDisplayLocked(displayDevice1);
        final int groupId1 = display1.getDisplayInfoLocked().displayGroupId;
        // Create display 2
        FakeDisplayDevice displayDevice2 =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        LogicalDisplay display2 = logicalDisplayMapper.getDisplayLocked(displayDevice2);
        final int groupId2 = display2.getDisplayInfoLocked().displayGroupId;
        // Both displays should be in the same display group
        assertEquals(groupId1, groupId2);
        final int[] displayIds = new int[]{
                display1.getDisplayIdLocked(), display2.getDisplayIdLocked()};
        final SparseArray<int[]> expectedDisplayGroups = new SparseArray<>();
        expectedDisplayGroups.put(groupId1, displayIds);

        final SparseArray<int[]> displayGroups = localService.getDisplayIdsByGroupsIds();

        for (int i = 0; i < expectedDisplayGroups.size(); i++) {
            final int groupId = expectedDisplayGroups.keyAt(i);
            assertTrue(displayGroups.contains(groupId));
            assertArrayEquals(expectedDisplayGroups.get(groupId), displayGroups.get(groupId));
        }
    }

    @Test
    public void testGetDisplayIdsByGroupsIds_multipleDisplayGroups() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        // Create display 1
        FakeDisplayDevice displayDevice1 =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        LogicalDisplay display1 = logicalDisplayMapper.getDisplayLocked(displayDevice1);
        final int groupId1 = display1.getDisplayInfoLocked().displayGroupId;
        // Create display 2
        FakeDisplayDevice displayDevice2 =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        LogicalDisplay display2 = logicalDisplayMapper.getDisplayLocked(displayDevice2);
        final int groupId2 = display2.getDisplayInfoLocked().displayGroupId;
        // Both displays should be in different display groups
        assertNotEquals(groupId1, groupId2);
        final SparseArray<int[]> expectedDisplayGroups = new SparseArray<>();
        expectedDisplayGroups.put(groupId1, new int[]{display1.getDisplayIdLocked()});
        expectedDisplayGroups.put(groupId2, new int[]{display2.getDisplayIdLocked()});

        final SparseArray<int[]> displayGroups = localService.getDisplayIdsByGroupsIds();

        assertEquals(expectedDisplayGroups.size(), displayGroups.size());
        for (int i = 0; i < expectedDisplayGroups.size(); i++) {
            final int groupId = expectedDisplayGroups.keyAt(i);
            assertTrue(displayGroups.contains(groupId));
            assertArrayEquals(expectedDisplayGroups.get(groupId), displayGroups.get(groupId));
        }
    }

    @Test
    public void testCreateVirtualDisplay_isValidProjection_notValid()
            throws RemoteException {
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IMediaProjection projection = mock(IMediaProjection.class);
        doReturn(false).when(projection).isValid();
        when(mMockProjectionService
                .setContentRecordingSession(any(ContentRecordingSession.class), eq(projection)))
                .thenReturn(true);
        doReturn(true).when(mMockProjectionService).isCurrentProjection(eq(projection));

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- isValid false");

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        // Pass in a non-null projection.
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, projection, PACKAGE_NAME);

        // VirtualDisplay is created for mirroring.
        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
        verify(mMockProjectionService, atLeastOnce()).setContentRecordingSession(
                any(ContentRecordingSession.class), nullable(IMediaProjection.class));
        // But mirroring doesn't begin.
        verify(mMockProjectionService, atLeastOnce()).setContentRecordingSession(
                mContentRecordingSessionCaptor.capture(), nullable(IMediaProjection.class));
        ContentRecordingSession session = mContentRecordingSessionCaptor.getValue();
        assertThat(session.isWaitingForConsent()).isTrue();
    }

    @Test
    public void testCreateVirtualDisplay_setContentRecordingSessionSuccess()
            throws RemoteException {
        final int displayToRecord = 50;
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IMediaProjection projection = mock(IMediaProjection.class);
        doReturn(true).when(projection).isValid();
        when(mMockProjectionService
                .setContentRecordingSession(any(ContentRecordingSession.class), eq(projection)))
                .thenReturn(true);
        doReturn(true).when(mMockProjectionService).isCurrentProjection(eq(projection));

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- setContentRecordingSession true");
        builder.setMirroringDisplayConfig(
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setDisplayIdToMirror(displayToRecord)
                        .build());

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, projection, PACKAGE_NAME);

        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
        verify(mMockProjectionService, atLeastOnce()).setContentRecordingSession(
                mContentRecordingSessionCaptor.capture(), nullable(IMediaProjection.class));
        ContentRecordingSession session = mContentRecordingSessionCaptor.getValue();
        assertThat(session.getContentToRecord()).isEqualTo(RECORD_CONTENT_DISPLAY);
        assertThat(session.getVirtualDisplayId()).isEqualTo(displayId);
        assertThat(session.getDisplayToRecord()).isEqualTo(displayToRecord);
        assertThat(session.isWaitingForConsent()).isFalse();
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testCreateVirtualDisplay_setContentRecordingSession_projection_captureLayersBelow()
            throws RemoteException {
        final int displayToRecord = 50;
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IMediaProjection projection = mock(IMediaProjection.class);
        doReturn(true).when(projection).isValid();
        when(mMockProjectionService
                .setContentRecordingSession(any(ContentRecordingSession.class), eq(projection)))
                .thenReturn(true);
        doReturn(true).when(mMockProjectionService).isCurrentProjection(eq(projection));
        doReturn(true).when(projection).isRecordingOverlay();
        when(projection.applyVirtualDisplayFlags(anyInt())).thenAnswer(i -> i.getArguments()[0]);
        doReturn(true).when(projection).canProjectVideo();

        final WindowId windowIdMock = mock(WindowId.class);
        final IWindowId iWindowIdMock = mock(IWindowId.class);
        when(windowIdMock.getTarget()).thenReturn(iWindowIdMock);

        MirroringDisplayConfig mirroringConfig = new MirroringDisplayConfig.Builder()
                .setDisplayIdToMirror(displayToRecord)
                .setCaptureLayersBelow(windowIdMock)
                .build();

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- projection stop layer");
        builder.setMirroringDisplayConfig(mirroringConfig);
        builder.setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, projection, PACKAGE_NAME);

        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
        verify(mMockProjectionService, atLeastOnce()).setContentRecordingSession(
                mContentRecordingSessionCaptor.capture(), nullable(IMediaProjection.class));
        ContentRecordingSession session = mContentRecordingSessionCaptor.getValue();
        assertThat(session.getContentToRecord()).isEqualTo(RECORD_CONTENT_BELOW_OVERLAY);
        assertThat(session.getVirtualDisplayId()).isEqualTo(displayId);
        assertThat(session.getDisplayToRecord()).isEqualTo(displayToRecord);
        assertThat(session.getLowestExcludedLayer()).isEqualTo(iWindowIdMock);
        assertThat(session.isWaitingForConsent()).isFalse();
    }

    @Test
    public void testCreateVirtualDisplay_setContentRecordingSessionFail() throws RemoteException {
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IMediaProjection projection = mock(IMediaProjection.class);
        doReturn(true).when(projection).isValid();
        when(mMockProjectionService
                .setContentRecordingSession(any(ContentRecordingSession.class), eq(projection)))
                .thenReturn(false);
        doReturn(true).when(mMockProjectionService).isCurrentProjection(eq(projection));

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- setContentRecordingSession false");

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, projection, PACKAGE_NAME);

        assertThat(displayId).isEqualTo(Display.INVALID_DISPLAY);
    }

    @Test
    public void testCreateVirtualDisplay_setContentRecordingSession_taskSession()
            throws RemoteException {
        final int displayToRecord = 50;
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IMediaProjection projection = mock(IMediaProjection.class);
        doReturn(true).when(projection).isValid();
        when(mMockProjectionService
                .setContentRecordingSession(any(ContentRecordingSession.class), eq(projection)))
                .thenReturn(true);
        doReturn(new LaunchCookie()).when(projection).getLaunchCookie();
        doReturn(true).when(mMockProjectionService).isCurrentProjection(eq(projection));

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- setContentRecordingSession false");
        builder.setMirroringDisplayConfig(
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setDisplayIdToMirror(displayToRecord)
                        .build());

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, projection, PACKAGE_NAME);

        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
        verify(mMockProjectionService, atLeastOnce()).setContentRecordingSession(
                mContentRecordingSessionCaptor.capture(), nullable(IMediaProjection.class));
        ContentRecordingSession session = mContentRecordingSessionCaptor.getValue();
        assertThat(session.getContentToRecord()).isEqualTo(RECORD_CONTENT_TASK);
        assertThat(session.getVirtualDisplayId()).isEqualTo(displayId);
        assertThat(session.getTokenToRecord()).isNotNull();
    }

    @Test
    public void testCreateVirtualDisplay_setContentRecordingSession_noProjection_noFlags()
            throws RemoteException {
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        // Set no flags for the VirtualDisplay.
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- setContentRecordingSession false");

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        // Pass in a null projection.
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);

        // VirtualDisplay is created but not for mirroring.
        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
        verify(mMockProjectionService, never()).setContentRecordingSession(
                any(ContentRecordingSession.class), nullable(IMediaProjection.class));
    }

    @Test
    public void testCreateVirtualDisplay_setContentRecordingSession_noProjection_noMirroringFlag()
            throws RemoteException {
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        // Set a non-mirroring flag for the VirtualDisplay.
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- setContentRecordingSession false");
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        // Pass in a null projection.
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);

        // VirtualDisplay is created but not for mirroring.
        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
        verify(mMockProjectionService, never()).setContentRecordingSession(
                any(ContentRecordingSession.class), nullable(IMediaProjection.class));
    }

    @Test
    public void testCreateVirtualDisplay_setContentRecordingSession_projection_noMirroringFlag()
            throws RemoteException {
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        IMediaProjection projection = mock(IMediaProjection.class);
        doReturn(true).when(projection).isValid();
        when(mMockProjectionService
                .setContentRecordingSession(any(ContentRecordingSession.class), eq(projection)))
                .thenReturn(true);
        doReturn(true).when(mMockProjectionService).isCurrentProjection(eq(projection));

        // Set no flags for the VirtualDisplay.
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId --- setContentRecordingSession false");

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();

        // Pass in a non-null projection.
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, projection, PACKAGE_NAME);

        // VirtualDisplay is created for mirroring.
        assertThat(displayId).isNotEqualTo(Display.INVALID_DISPLAY);
        verify(mMockProjectionService, atLeastOnce()).setContentRecordingSession(
                any(ContentRecordingSession.class), nullable(IMediaProjection.class));
    }

    /**
     * Tests that the virtual display is created with
     * {@link VirtualDisplayConfig.Builder#setSurface(Surface)}
     */
    @Test
    public void testCreateVirtualDisplay_setSurface() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        // This is effectively the DisplayManager service published to ServiceManager.
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();

        final String uniqueId = "uniqueId --- setSurface";
        final int width = 600;
        final int height = 800;
        final int dpi = 320;
        final Surface surface = new Surface();

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setSurface(surface);
        builder.setUniqueId(uniqueId);
        final int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        assertEquals(mDisplayManager.getVirtualDisplaySurfaceInternal(mMockAppToken), surface);
    }

    /**
     * Tests that specifying VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP is allowed when the permission
     * ADD_TRUSTED_DISPLAY is granted and that display is not in the default display group.
     */
    @Test
    public void testOwnDisplayGroup_allowCreationWithAddTrustedDisplayPermission()
            throws RemoteException {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP);
        builder.setUniqueId("uniqueId --- OWN_DISPLAY_GROUP");

        int displayId = bs.createVirtualDisplay(builder.build(), mMockAppToken /* callback */,
                null /* projection */, PACKAGE_NAME);
        verify(mMockProjectionService, never()).setContentRecordingSession(any(),
                nullable(IMediaProjection.class));
        performTraversalInternal(mDisplayManager);
        flushHandlers();
        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertNotEquals(0, ddi.flags & DisplayDeviceInfo.FLAG_OWN_DISPLAY_GROUP);

        int displayGroupId = bs.getDisplayInfo(displayId).displayGroupId;
        assertNotEquals(displayGroupId, Display.DEFAULT_DISPLAY_GROUP);
    }

    /**
     * Tests that specifying VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP is blocked when the permission
     * ADD_TRUSTED_DISPLAY is denied.
     */
    @Test
    public void testOwnDisplayGroup_withoutAddTrustedDisplayPermission_throwsSecurityException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_DENIED);

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP);
        builder.setUniqueId("uniqueId --- OWN_DISPLAY_GROUP");

        try {
            bs.createVirtualDisplay(builder.build(), mMockAppToken /* callback */,
                    null /* projection */, PACKAGE_NAME);
            fail("Creating virtual display with VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP without "
                    + "ADD_TRUSTED_DISPLAY permission should throw SecurityException.");
        } catch (SecurityException e) {
            // SecurityException is expected
        }
    }

    /**
     * Tests that specifying VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP is not allowed when called with
     * a virtual device, if ADD_TRUSTED_DISPLAY is not granted.
     */
    @Test
    public void testOwnDisplayGroup_disallowCreationWithVirtualDevice() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);

        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_DENIED);

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP);
        builder.setUniqueId("uniqueId --- OWN_DISPLAY_GROUP");

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        try {
            localService.createVirtualDisplay(builder.build(),
                    mMockAppToken /* callback */, virtualDevice /* virtualDeviceToken */,
                    mock(DisplayWindowPolicyController.class), PACKAGE_NAME, Process.myUid());
            fail("Creating virtual display with VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP without "
                    + "ADD_TRUSTED_DISPLAY permission should throw SecurityException even if "
                    + "called with a virtual device.");
        } catch (SecurityException e) {
            // SecurityException is expected
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    public void testCreateVirtualDisplay_allowsContentModeSwitch() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Content Mode Switch Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertNotEquals(0, ddi.flags & DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH);
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    public void testCreateVirtualDisplay_allowsContentModeSwitch_ignoredWhenUntrusted()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Content Mode Switch Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        // Missing VIRTUAL_DISPLAY_FLAG_TRUSTED
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC;

        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertEquals(0, ddi.flags & DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH);
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    public void testCreateVirtualDisplay_allowsContentModeSwitch_ignoredWhenPrivate()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Content Mode Switch Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        // Missing VIRTUAL_DISPLAY_FLAG_PUBLIC
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertEquals(0, ddi.flags & DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH);
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    public void testCreateVirtualDisplay_allowsContentModeSwitch_ignoredWhenAutoMirror()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Content Mode Switch Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertEquals(0, ddi.flags & DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH);
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    public void testCreateVirtualDisplay_allowsContentModeSwitch_ignoredWhenOwnContentOnly()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Content Mode Switch Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertEquals(0, ddi.flags & DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH);
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    public void testCreateVirtualDisplay_allowsContentModeSwitch_ignoredWhenShouldShowSystemDecors()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        String uniqueId = "uniqueId --- Content Mode Switch Test";
        int width = 600;
        int height = 800;
        int dpi = 320;
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS;

        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);
        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, width, height, dpi);
        builder.setFlags(flags);
        builder.setUniqueId(uniqueId);
        int displayId = bs.createVirtualDisplay(builder.build(), /* callback= */ mMockAppToken,
                /* projection= */ null, PACKAGE_NAME);

        performTraversalInternal(mDisplayManager);

        flushHandlers();

        DisplayDeviceInfo ddi = mDisplayManager.getDisplayDeviceInfoInternal(displayId);
        assertNotNull(ddi);
        assertEquals(0, ddi.flags & DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH);
    }

    @Test
    @DisableFlags(Flags.FLAG_FRAMERATE_OVERRIDE_TRIGGERS_RR_CALLBACKS)
    public void test_displayChangedNotified_displayInfoFramerateOverridden() {

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();

        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        FakeDisplayManagerCallback callback = registerDisplayListenerCallback(mDisplayManager,
                displayManagerBinderService, displayDevice);

        int myUid = Process.myUid();
        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(myUid, 30f),
                });
        flushHandlers();
        assertThat(callback.receivedEvents()).contains(EVENT_DISPLAY_BASIC_CHANGED);
        callback.clear();
    }

    /**
     * Tests that there is a display change notification if the frame rate override
     * list is updated.
     */
    @Test
    @EnableFlags(Flags.FLAG_FRAMERATE_OVERRIDE_TRIGGERS_RR_CALLBACKS)
    public void test_refreshRateChangedNotified_displayInfoFramerateOverridden() {

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        // Initialize Activity Manager
        mDisplayManager.windowManagerAndInputReady();
        // Simulate a foreground process. Refresh rate events might be deferred
        // for background processes
        when(mMockActivityManagerInternal.getUidProcessState(Process.myUid()))
                .thenReturn(ActivityManager.PROCESS_STATE_TOP);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        FakeDisplayManagerCallback callback = registerDisplayListenerCallback(mDisplayManager,
                displayManagerBinderService, displayDevice);

        int myUid = Process.myUid();
        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(myUid, 30f),
                });
        flushHandlers();
        assertThat(callback.receivedEvents()).contains(EVENT_DISPLAY_REFRESH_RATE_CHANGED);
        callback.clear();

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(myUid, 30f),
                        new DisplayEventReceiver.FrameRateOverride(1234, 30f),
                });
        flushHandlers();
        assertThat(callback.receivedEvents()).doesNotContain(EVENT_DISPLAY_REFRESH_RATE_CHANGED);

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(myUid, 20f),
                        new DisplayEventReceiver.FrameRateOverride(1234, 30f),
                        new DisplayEventReceiver.FrameRateOverride(5678, 30f),
                });
        flushHandlers();
        assertThat(callback.receivedEvents()).contains(EVENT_DISPLAY_REFRESH_RATE_CHANGED);
        callback.clear();

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(1234, 30f),
                        new DisplayEventReceiver.FrameRateOverride(5678, 30f),
                });
        flushHandlers();
        assertThat(callback.receivedEvents()).contains(EVENT_DISPLAY_REFRESH_RATE_CHANGED);
        callback.clear();

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(5678, 30f),
                });
        flushHandlers();
        assertThat(callback.receivedEvents()).doesNotContain(EVENT_DISPLAY_REFRESH_RATE_CHANGED);
    }

    /**
     * Tests that the DisplayInfo is updated correctly with a frame rate override
     */
    @Test
    public void testDisplayInfoFrameRateOverride() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f, 30f, 20f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        DisplayInfo displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(60f, displayInfo.getRefreshRate(), 0.01f);

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(
                                Process.myUid(), 20f),
                        new DisplayEventReceiver.FrameRateOverride(
                                Process.myUid() + 1, 30f)
                });
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(20f, displayInfo.getRefreshRate(), 0.01f);

        // Changing the mode to 30Hz should not override the refresh rate to 20Hz anymore
        // as 20 is not a divider of 30.
        updateModeId(mDisplayManager, displayDevice, 2);
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(30f, displayInfo.getRefreshRate(), 0.01f);
    }

    /**
     * Tests that the frame rate override is returning the correct value from
     * DisplayInfo#getRefreshRate
     */
    @Test
    public void testDisplayInfoNonNativeFrameRateOverride() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        DisplayInfo displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(60f, displayInfo.getRefreshRate(), 0.01f);

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(
                                Process.myUid(), 20f)
                });
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(20f, displayInfo.getRefreshRate(), 0.01f);
    }

    /**
     * Tests that the mode reflects the frame rate override is in compat mode
     */
    @Test
    @DisableCompatChanges({DisplayManagerService.DISPLAY_MODE_RETURNS_PHYSICAL_REFRESH_RATE})
    public  void testDisplayInfoFrameRateOverrideModeCompat() {
        testDisplayInfoFrameRateOverrideModeCompat(/*compatChangeEnabled*/ false);
    }

    /**
     * Tests that the mode reflects the physical display refresh rate when not in compat mode.
     */
    @Test
    @EnableCompatChanges({DisplayManagerService.DISPLAY_MODE_RETURNS_PHYSICAL_REFRESH_RATE})
    public  void testDisplayInfoFrameRateOverrideMode() {
        testDisplayInfoFrameRateOverrideModeCompat(/*compatChangeEnabled*/ true);
    }

    /**
     * Tests that the mode reflects the frame rate override is in compat mode and accordingly to the
     * allowNonNativeRefreshRateOverride policy.
     */
    @Test
    @DisableCompatChanges({DisplayManagerService.DISPLAY_MODE_RETURNS_PHYSICAL_REFRESH_RATE})
    public void testDisplayInfoNonNativeFrameRateOverrideModeCompat() {
        testDisplayInfoNonNativeFrameRateOverrideMode(/*compatChangeEnabled*/ false);
    }

    /**
     * Tests that the mode reflects the physical display refresh rate when not in compat mode.
     */
    @Test
    @EnableCompatChanges({DisplayManagerService.DISPLAY_MODE_RETURNS_PHYSICAL_REFRESH_RATE})
    public void testDisplayInfoNonNativeFrameRateOverrideMode() {
        testDisplayInfoNonNativeFrameRateOverrideMode(/*compatChangeEnabled*/ true);
    }

    /**
     * Tests that there is a display change notification if the render frame rate is updated
     */
    @Test
    public void testShouldNotifyChangeWhenDisplayInfoRenderFrameRateChanged() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        // Initialize Activity Manager
        mDisplayManager.windowManagerAndInputReady();
        // Simulate a foreground process. Refresh rate events might be deferred for background
        // processes.
        when(mMockActivityManagerInternal.getUidProcessState(Process.myUid()))
                .thenReturn(ActivityManager.PROCESS_STATE_TOP);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        FakeDisplayManagerCallback callback = registerDisplayListenerCallback(mDisplayManager,
                displayManagerBinderService, displayDevice);

        updateRenderFrameRate(mDisplayManager, displayDevice, 30f);
        flushHandlers();
        assertThat(callback.receivedEvents()).contains(EVENT_DISPLAY_REFRESH_RATE_CHANGED);
        callback.clear();

        updateRenderFrameRate(mDisplayManager, displayDevice, 30f);
        flushHandlers();
        assertThat(callback.receivedEvents()).doesNotContain(EVENT_DISPLAY_REFRESH_RATE_CHANGED);

        updateRenderFrameRate(mDisplayManager, displayDevice, 20f);
        flushHandlers();
        assertThat(callback.receivedEvents()).contains(EVENT_DISPLAY_REFRESH_RATE_CHANGED);
        callback.clear();
    }

    @Test
    public void test_doesNotNotifyRefreshRateChanged_whenAppInBackground() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        mDisplayManager.windowManagerAndInputReady();
        when(mMockActivityManagerInternal.getUidProcessState(Process.myUid()))
                .thenReturn(PROCESS_STATE_TRANSIENT_BACKGROUND);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        FakeDisplayManagerCallback callback = registerDisplayListenerCallback(mDisplayManager,
                displayManagerBinderService, displayDevice, BASIC_DISPLAY_EVENTS);

        updateRenderFrameRate(mDisplayManager, displayDevice, 30f);
        flushHandlers();
        assertEquals(0, callback.receivedEvents().size());
        callback.clear();
    }

    /**
     * Tests that the DisplayInfo is updated correctly with a render frame rate
     */
    @Test
    public void testDisplayInfoRenderFrameRate() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f, 30f, 20f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        DisplayInfo displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(60f, displayInfo.getRefreshRate(), 0.01f);

        updateRenderFrameRate(mDisplayManager, displayDevice, 20f);
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(20f, displayInfo.getRefreshRate(), 0.01f);
    }

    /**
     * Tests that the DisplayInfo is updated correctly with a render frame rate even if it not
     * a divisor of the peak refresh rate.
     */
    @Test
    public void testDisplayInfoRenderFrameRateNonPeakDivisor() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{120f}, new float[]{240f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        DisplayInfo displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(120f, displayInfo.getRefreshRate(), 0.01f);

        updateRenderFrameRate(mDisplayManager, displayDevice, 80f);
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(80f, displayInfo.getRefreshRate(), 0.01f);
    }

    /**
     * Tests that the mode reflects the render frame rate is in compat mode
     */
    @Test
    @DisableCompatChanges({DisplayManagerService.DISPLAY_MODE_RETURNS_PHYSICAL_REFRESH_RATE})
    public  void testDisplayInfoRenderFrameRateModeCompat() {
        testDisplayInfoRenderFrameRateModeCompat(/*compatChangeEnabled*/ false);
    }

    /**
     * Tests that the mode reflects the physical display refresh rate when not in compat mode.
     */
    @Test
    @EnableCompatChanges({DisplayManagerService.DISPLAY_MODE_RETURNS_PHYSICAL_REFRESH_RATE})
    public  void testDisplayInfoRenderFrameRateMode() {
        testDisplayInfoRenderFrameRateModeCompat(/*compatChangeEnabled*/ true);
    }

    /**
     * Tests that EVENT_DISPLAY_ADDED is sent when a display is added.
     */
    @Test
    public void testShouldNotifyDisplayAdded_WhenNewDisplayDeviceIsAdded() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();

        flushHandlers();

        // register display listener callback
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        displayManagerBinderService.registerCallbackWithEventMask(
                callback, STANDARD_DISPLAY_EVENTS);

        flushHandlers();

        createFakeDisplayDevice(mDisplayManager, new float[]{60f});

        flushHandlers();

        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_SNAPSHOT,
                EVENT_DISPLAY_ADDED);
    }

    /**
     * Tests that EVENT_DISPLAY_ADDED is not sent when a display is added and the
     * client has a callback which is not subscribed to this event type.
     */
    @Test
    public void testShouldNotNotifyDisplayAdded_WhenClientIsNotSubscribed() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();

        flushHandlers();

        // register display listener callback
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        long allEventsExceptDisplayAdded = STANDARD_DISPLAY_EVENTS
                & ~DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_ADDED;
        displayManagerBinderService.registerCallbackWithEventMask(callback,
                allEventsExceptDisplayAdded);

        flushHandlers();

        createFakeDisplayDevice(mDisplayManager, new float[]{60f});

        flushHandlers();

        assertThat(callback.receivedEvents()).isEmpty();
    }

    /**
     * Tests that EVENT_DISPLAY_REMOVED is sent when a display is removed.
     */
    @Test
    public void testShouldNotifyDisplayRemoved_WhenDisplayDeviceIsRemoved() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();

        flushHandlers();

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);

        flushHandlers();

        FakeDisplayManagerCallback callback = registerDisplayListenerCallback(
                mDisplayManager, displayManagerBinderService, displayDevice);

        flushHandlers();

        display.setPrimaryDisplayDeviceLocked(null);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        flushHandlers();

        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_SNAPSHOT,
                EVENT_DISPLAY_REMOVED);
    }

    /**
     * Tests that EVENT_DISPLAY_REMOVED is not sent when a display is added and the
     * client has a callback which is not subscribed to this event type.
     */
    @Test
    public void testShouldNotNotifyDisplayRemoved_WhenClientIsNotSubscribed() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();

        flushHandlers();

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);

        flushHandlers();

        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        long allEventsExceptDisplayRemoved = STANDARD_DISPLAY_EVENTS
                & ~DisplayManagerGlobal.INTERNAL_EVENT_FLAG_DISPLAY_REMOVED;
        displayManagerBinderService.registerCallbackWithEventMask(callback,
                allEventsExceptDisplayRemoved);

        flushHandlers();

        display.setPrimaryDisplayDeviceLocked(null);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        flushHandlers();

        assertThat(callback.receivedEvents()).isEmpty();
    }



    @Test
    public void testSettingTwoBrightnessConfigurationsOnMultiDisplay() {
        DisplayManager displayManager = mContext.getSystemService(DisplayManager.class);

        // get the first two internal displays
        Display[] displays = displayManager.getDisplays();
        Display internalDisplayOne = null;
        Display internalDisplayTwo = null;
        for (Display display : displays) {
            if (display.getType() == Display.TYPE_INTERNAL) {
                if (internalDisplayOne == null) {
                    internalDisplayOne = display;
                } else {
                    internalDisplayTwo = display;
                    break;
                }
            }
        }

        // return if there are fewer than 2 displays on this device
        if (internalDisplayOne == null || internalDisplayTwo == null) {
            return;
        }

        final String uniqueDisplayIdOne = internalDisplayOne.getUniqueId();
        final String uniqueDisplayIdTwo = internalDisplayTwo.getUniqueId();

        BrightnessConfiguration configOne =
                new BrightnessConfiguration.Builder(
                        new float[]{0.0f, 12345.0f}, new float[]{15.0f, 400.0f})
                        .setDescription("model:1").build();
        BrightnessConfiguration configTwo =
                new BrightnessConfiguration.Builder(
                        new float[]{0.0f, 6789.0f}, new float[]{12.0f, 300.0f})
                        .setDescription("model:2").build();

        displayManager.setBrightnessConfigurationForDisplay(configOne,
                uniqueDisplayIdOne);
        displayManager.setBrightnessConfigurationForDisplay(configTwo,
                uniqueDisplayIdTwo);

        BrightnessConfiguration configFromOne =
                displayManager.getBrightnessConfigurationForDisplay(uniqueDisplayIdOne);
        BrightnessConfiguration configFromTwo =
                displayManager.getBrightnessConfigurationForDisplay(uniqueDisplayIdTwo);

        assertNotNull(configFromOne);
        assertEquals(configOne, configFromOne);
        assertEquals(configTwo, configFromTwo);

    }

    @Test
    public void testHdrConversionModeEquals() {
        assertEquals(
                new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_FORCE, 2),
                new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_FORCE, 2));
        assertNotEquals(
                new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_FORCE, 2),
                new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_FORCE, 3));
        assertEquals(
                new HdrConversionMode(HDR_CONVERSION_SYSTEM),
                new HdrConversionMode(HDR_CONVERSION_SYSTEM));
        assertNotEquals(
                new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_FORCE, 2),
                new HdrConversionMode(HDR_CONVERSION_SYSTEM));
    }

    @Test
    public void testCreateHdrConversionMode_withInvalidArguments_throwsException() {
        assertThrows(
                "preferredHdrOutputType must not be set if the conversion mode is "
                        + "HDR_CONVERSION_PASSTHROUGH",
                IllegalArgumentException.class,
                () -> new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_PASSTHROUGH,
                        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION));
    }

    @Test
    public void testSetHdrConversionModeInternal_withInvalidArguments_throwsException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        assertThrows("Expected DisplayManager to throw IllegalArgumentException when "
                        + "preferredHdrOutputType is set and the conversion mode is "
                        + "HDR_CONVERSION_SYSTEM",
                IllegalArgumentException.class,
                () -> mDisplayManager.setHdrConversionModeInternal(new HdrConversionMode(
                        HDR_CONVERSION_SYSTEM,
                        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION)));
    }

    @Test
    public void testSetAndGetHdrConversionModeInternal() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        final HdrConversionMode mode = new HdrConversionMode(
                HdrConversionMode.HDR_CONVERSION_FORCE,
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION);
        mDisplayManager.setHdrConversionModeInternal(mode);

        assertEquals(mode, mDisplayManager.getHdrConversionModeSettingInternal());
        assertEquals(mode.getConversionMode(), mHdrConversionMode);
        assertEquals(mode.getPreferredHdrOutputType(), mPreferredHdrOutputType);
    }

    @DisableFlags({FLAG_FORCE_SDR_INVALID_HDR_TYPE})
    @Test
    public void testHdrConversionMode_withForceSdr_sendsPassthrough() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        final HdrConversionMode mode = new HdrConversionMode(
                HdrConversionMode.HDR_CONVERSION_FORCE,
                Display.HdrCapabilities.HDR_TYPE_INVALID);
        mDisplayManager.setHdrConversionModeInternal(mode);

        assertEquals(mHdrConversionMode, HdrConversionMode.HDR_CONVERSION_PASSTHROUGH);
    }

    @EnableFlags({FLAG_FORCE_SDR_INVALID_HDR_TYPE})
    @Test
    public void testHdrConversionMode_withForceSdr_sendsHdrTypeInvalid() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        final HdrConversionMode mode = new HdrConversionMode(
                HdrConversionMode.HDR_CONVERSION_FORCE,
                Display.HdrCapabilities.HDR_TYPE_INVALID);
        mDisplayManager.setHdrConversionModeInternal(mode);

        assertEquals(mHdrConversionMode, HdrConversionMode.HDR_CONVERSION_FORCE);
        assertEquals(mPreferredHdrOutputType, Display.HdrCapabilities.HDR_TYPE_INVALID);
    }

    @Test
    public void testHdrConversionMode_withMinimalPostProcessing() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f, 30f, 20f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);

        final HdrConversionMode mode = new HdrConversionMode(
                HdrConversionMode.HDR_CONVERSION_FORCE,
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION);
        mDisplayManager.setHdrConversionModeInternal(mode);
        assertEquals(mode, mDisplayManager.getHdrConversionModeSettingInternal());

        mDisplayManager.setMinimalPostProcessingAllowed(true);
        mDisplayManager.setDisplayPropertiesInternal(displayId, false /* hasContent */,
                30.0f /* requestedRefreshRate */,
                displayDevice.getDisplayDeviceInfoLocked().modeId /* requestedModeId */,
                30.0f /* requestedMinRefreshRate */, 120.0f /* requestedMaxRefreshRate */,
                true /* preferMinimalPostProcessing */, false /* disableHdrConversion */,
                true /* inTraversal */);

        assertEquals(new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_PASSTHROUGH),
                mDisplayManager.getHdrConversionModeInternal());

        mDisplayManager.setDisplayPropertiesInternal(displayId, false /* hasContent */,
                30.0f /* requestedRefreshRate */,
                displayDevice.getDisplayDeviceInfoLocked().modeId /* requestedModeId */,
                30.0f /* requestedMinRefreshRate */, 120.0f /* requestedMaxRefreshRate */,
                false /* preferMinimalPostProcessing */, false /* disableHdrConversion */,
                true /* inTraversal */);
        assertEquals(mode, mDisplayManager.getHdrConversionModeInternal());
    }

    @Test
    public void testSetAreUserDisabledHdrTypesAllowed_withFalse_whenHdrDisabled_stripsHdrType() {
        mDisplayManager = new DisplayManagerService(
                mContext, new BasicInjector() {
                    @Override
                    int setHdrConversionMode(int conversionMode, int preferredHdrOutputType,
                            int[] allowedTypes) {
                        mAllowedHdrOutputTypes = allowedTypes;
                        return Display.HdrCapabilities.HDR_TYPE_INVALID;
                    }

                    // Overriding this method to capture the allowed HDR type
                    @Override
                    int[] getSupportedHdrOutputTypes() {
                        return new int[]{Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION};
                    }
                });

        // Setup: no HDR types disabled, userDisabledTypes allowed, system conversion
        mDisplayManager.setUserDisabledHdrTypesInternal(new int [0]);
        mDisplayManager.setAreUserDisabledHdrTypesAllowedInternal(true);
        mDisplayManager.setHdrConversionModeInternal(
                new HdrConversionMode(HDR_CONVERSION_SYSTEM));

        assertEquals(1, mAllowedHdrOutputTypes.length);
        assertTrue(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION == mAllowedHdrOutputTypes[0]);

        // Action: disable Dolby Vision, set userDisabledTypes not allowed
        mDisplayManager.setUserDisabledHdrTypesInternal(
                new int [] {Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION});
        mDisplayManager.setAreUserDisabledHdrTypesAllowedInternal(false);

        assertEquals(0, mAllowedHdrOutputTypes.length);
    }

    @Test
    public void testGetEnabledHdrTypesLocked_whenTypesDisabled_stripsDisabledTypes() {
        mDisplayManager = new DisplayManagerService(
                mContext, new BasicInjector() {
                    @Override
                    int[] getSupportedHdrOutputTypes() {
                        return new int[]{Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION};
                    }
                });

        mDisplayManager.setUserDisabledHdrTypesInternal(new int [0]);
        mDisplayManager.setAreUserDisabledHdrTypesAllowedInternal(true);
        int [] enabledHdrOutputTypes = mDisplayManager.getEnabledHdrOutputTypes();
        assertEquals(1, enabledHdrOutputTypes.length);
        assertTrue(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION == enabledHdrOutputTypes[0]);

        mDisplayManager.setAreUserDisabledHdrTypesAllowedInternal(false);
        enabledHdrOutputTypes = mDisplayManager.getEnabledHdrOutputTypes();
        assertEquals(1, enabledHdrOutputTypes.length);
        assertTrue(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION == enabledHdrOutputTypes[0]);

        mDisplayManager.setUserDisabledHdrTypesInternal(
                new int [] {Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION});
        enabledHdrOutputTypes = mDisplayManager.getEnabledHdrOutputTypes();
        assertEquals(0, enabledHdrOutputTypes.length);
    }

    @Test
    public void testSetHdrConversionModeInternal_isForceSdrIsUpdated() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        LogicalDisplay logicalDisplay =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);

        mDisplayManager.setHdrConversionModeInternal(
                new HdrConversionMode(HdrConversionMode.HDR_CONVERSION_FORCE, HDR_TYPE_INVALID));
        assertTrue(logicalDisplay.getDisplayInfoLocked().isForceSdr);

        mDisplayManager.setHdrConversionModeInternal(
                new HdrConversionMode(HDR_CONVERSION_SYSTEM));
        assertFalse(logicalDisplay.getDisplayInfoLocked().isForceSdr);
    }

    @Test
    public void testReturnsRefreshRateForDisplayAndSensor_proximitySensorSet() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        mDisplayManager.overrideSensorManager(mSensorManager);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        displayDevice.mDisplayDeviceConfig = mMockDisplayDeviceConfig;
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);

        String testSensorName = "testName";
        String testSensorType = "testType";
        Sensor testSensor = createSensor(TEST_SENSOR_TYPE, testSensorType, testSensorName);

        SensorData sensorData = createSensorData(testSensorType, testSensorName,
                /* minRefreshRate= */ 10f, /* maxRefreshRate= */ 100f);

        when(mMockDisplayDeviceConfig.getProximitySensor()).thenReturn(sensorData);
        when(mSensorManager.getSensorList(Sensor.TYPE_ALL)).thenReturn(Collections.singletonList(
                testSensor));

        SurfaceControl.RefreshRateRange result = localService.getRefreshRateForDisplayAndSensor(
                displayId, testSensorName, testSensorType);

        assertNotNull(result);
        assertEquals(result.min, sensorData.minRefreshRate(), FLOAT_TOLERANCE);
        assertEquals(result.max, sensorData.maxRefreshRate(), FLOAT_TOLERANCE);
    }

    @Test
    public void testReturnsRefreshRateForDisplayAndSensor_proximitySensorNotSet() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        mDisplayManager.overrideSensorManager(mSensorManager);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        displayDevice.mDisplayDeviceConfig = mMockDisplayDeviceConfig;
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);

        String testSensorName = "testName";
        String testSensorType = "testType";
        Sensor testSensor = createSensor(TEST_SENSOR_TYPE, testSensorType, testSensorName);

        when(mMockDisplayDeviceConfig.getProximitySensor()).thenReturn(null);
        when(mSensorManager.getSensorList(Sensor.TYPE_ALL)).thenReturn(Collections.singletonList(
                testSensor));

        SurfaceControl.RefreshRateRange result = localService.getRefreshRateForDisplayAndSensor(
                displayId, testSensorName, testSensorType);

        assertNull(result);
    }

    @Test
    public void testConnectExternalDisplay_shouldDisableDisplay() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);
        localService.registerDisplayGroupListener(callback);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        // Create default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        callback.clear();

        callback.expectsEvent(EVENT_DISPLAY_CONNECTED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        callback.waitForExpectedEvent();

        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        assertThat(display.isEnabledLocked()).isFalse();
        assertThat(callback.receivedEvents()).containsExactly(DISPLAY_GROUP_EVENT_ADDED,
                EVENT_DISPLAY_CONNECTED).inOrder();
    }

    @Test
    public void testConnectExternalDisplay_withSysprop_shouldEnableDisplay() {
        Assume.assumeTrue(Build.IS_ENG || Build.IS_USERDEBUG);
        doAnswer((Answer<Boolean>) invocationOnMock -> true)
                .when(() -> SystemProperties.getBoolean(ENABLE_ON_CONNECT, false));
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);
        localService.registerDisplayGroupListener(callback);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);

        // Create default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        callback.clear();

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        callback.waitForExpectedEvent();

        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ false);
        assertThat(display.isEnabledLocked()).isTrue();
        assertThat(callback.receivedEvents()).containsExactly(DISPLAY_GROUP_EVENT_ADDED,
                EVENT_DISPLAY_CONNECTED, EVENT_DISPLAY_ADDED).inOrder();
    }

    @Test
    public void testConnectExternalDisplay_allowsEnableAndDisableDisplay() {
        manageDisplaysPermission(/* granted= */ true);
        BatteryStatsService.overrideService(mMockedBatteryStats);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);
        localService.registerDisplayGroupListener(callback);

        // Create default display device
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice defaultDisplayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        LogicalDisplay defaultDisplay =
                logicalDisplayMapper.getDisplayLocked(defaultDisplayDevice, false);
        callback.clear();

        // Create external display device
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, new float[]{60f},
                        Display.TYPE_EXTERNAL, callback);
        callback.waitForExpectedEvent();
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        assertThat(display.isEnabledLocked()).isTrue();
        assertThat(callback.receivedEvents()).containsExactly(DISPLAY_GROUP_EVENT_ADDED,
                EVENT_DISPLAY_CONNECTED, EVENT_DISPLAY_ADDED).inOrder();
        callback.clear();

        callback.expectsEvent(FakeDisplayDevice.COMMITTED_DISPLAY_STATE_CHANGED);
        initDisplayPowerController(localService);
        // Initial power request, should have happened from PowerManagerService.
        localService.requestPowerState(defaultDisplay.getDisplayInfoLocked().displayGroupId,
                new DisplayManagerInternal.DisplayPowerRequest(),
                /*waitForNegativeProximity=*/ false);
        localService.requestPowerState(display.getDisplayInfoLocked().displayGroupId,
                new DisplayManagerInternal.DisplayPowerRequest(),
                /*waitForNegativeProximity=*/ false);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(displayDevice.getDisplayDeviceInfoLocked().committedState)
                .isEqualTo(Display.STATE_OFF);
        assertThat(display.isEnabledLocked()).isFalse();
        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_REMOVED).inOrder();

        int displayId = display.getDisplayIdLocked();
        boolean enabled = display.isEnabledLocked();
        assertThat(enabled).isFalse();

        for (int i = 0; i < 9; i++) {
            callback.expectsEvent(FakeDisplayDevice.COMMITTED_DISPLAY_STATE_CHANGED);
            enabled = !enabled;
            Slog.d("DisplayManagerServiceTest", "enabled=" + enabled);
            mDisplayManager.enableConnectedDisplay(displayId, enabled);
            flushHandlers();
            callback.waitForExpectedEvent();
            assertThat(displayDevice.getDisplayDeviceInfoLocked().committedState)
                    .isEqualTo(enabled ? Display.STATE_ON : Display.STATE_OFF);
            assertThat(defaultDisplayDevice.getDisplayDeviceInfoLocked().committedState)
                    .isEqualTo(Display.STATE_ON);
        }
        callback.expectsEvent(FakeDisplayDevice.COMMITTED_DISPLAY_STATE_CHANGED);
        callback.waitForNonExpectedEvent();
    }

    @Test
    public void testConnectInternalDisplay_shouldConnectAndAddDisplay() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();

        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_SNAPSHOT,
                EVENT_DISPLAY_CONNECTED, EVENT_DISPLAY_ADDED).inOrder();
    }

    @Test
    public void testPowerOnAndOffInternalDisplay() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();

        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        mDisplayManager.setDisplayState(display.getDisplayIdLocked(), Display.STATE_ON);

        assertThat(displayDevice.getDisplayDeviceInfoLocked().committedState)
                .isEqualTo(Display.STATE_UNKNOWN);

        assertThat(mDisplayManager.requestDisplayPower(display.getDisplayIdLocked(),
                Display.STATE_OFF)).isTrue();

        assertThat(displayDevice.getDisplayDeviceInfoLocked().committedState)
                .isEqualTo(Display.STATE_OFF);

        assertThat(mDisplayManager.requestDisplayPower(display.getDisplayIdLocked(),
                Display.STATE_UNKNOWN)).isTrue();

        assertThat(displayDevice.getDisplayDeviceInfoLocked().committedState)
                .isEqualTo(Display.STATE_ON);
    }

    @Test
    public void testPowerOnAndOffInternalDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_DISPLAY_EVENTS);

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();

        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        var displayId = display.getDisplayIdLocked();

        assertThat(displayDevice.getDisplayDeviceInfoLocked().committedState)
                .isEqualTo(Display.STATE_UNKNOWN);

        assertThrows(SecurityException.class,
                () -> bs.requestDisplayPower(displayId, Display.STATE_UNKNOWN));
        assertThrows(SecurityException.class,
                () -> bs.requestDisplayPower(displayId, Display.STATE_OFF));
    }

    @Test
    public void testEnableExternalDisplay_shouldSignalDisplayAdded() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        // Create default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        callback.expectsEvent(EVENT_DISPLAY_CONNECTED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        callback.waitForExpectedEvent();
        callback.clear();

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        mDisplayManager.enableConnectedDisplay(display.getDisplayIdLocked(), /* enabled= */ true);
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(display.isEnabledLocked()).isTrue();
        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_ADDED).inOrder();
    }

    @Test
    public void testEnableExternalDisplay_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_DISPLAY_EVENTS);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        // Create default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        bs.registerCallbackWithEventMask(callback, STANDARD_DISPLAY_EVENTS);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        // Withouts permission, we cannot get the CONNECTED event.
        flushHandlers();
        callback.clear();
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        int displayId = display.getDisplayIdLocked();

        assertThrows(SecurityException.class, () -> bs.enableConnectedDisplay(displayId));
    }

    @Test
    public void testEnableInternalDisplay_shouldSignalAdded() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_DISPLAY_EVENTS);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        callback.expectsEvent(EVENT_DISPLAY_REMOVED);
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ false);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForExpectedEvent();
        callback.clear();

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ true);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_ADDED);
    }

    @Test
    public void testDisableInternalDisplay_shouldSignalRemove() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_DISPLAY_EVENTS);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        callback.clear();
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);

        callback.expectsEvent(EVENT_DISPLAY_REMOVED);
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ false);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_REMOVED);
    }

    @Test
    public void testDisableExternalDisplay_shouldSignalDisplayRemoved() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_DISPLAY_EVENTS);
        localService.registerDisplayGroupListener(callback);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        // Create default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        callback.waitForExpectedEvent();

        callback.expectsEvent(EVENT_DISPLAY_REMOVED);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        flushHandlers();
        callback.waitForExpectedEvent();

        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ true);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForExpectedEvent();
        callback.clear();

        callback.expectsEvent(EVENT_DISPLAY_REMOVED);
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ false);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(display.isEnabledLocked()).isFalse();
        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_REMOVED);
    }

    @Test
    public void testDisableExternalDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_DISPLAY_EVENTS);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        // Create default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        int displayId = display.getDisplayIdLocked();
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ true);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThrows(SecurityException.class, () -> bs.disableConnectedDisplay(displayId));
    }

    @Test
    public void testRemoveExternalDisplay_whenDisabled_shouldSignalDisconnected() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);
        localService.registerDisplayGroupListener(callback);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        // Create default display device'
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();
        callback.expectsEvent(EVENT_DISPLAY_CONNECTED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        callback.waitForExpectedEvent();
        callback.clear();
        LogicalDisplay display = logicalDisplayMapper.getDisplayLocked(displayDevice);
        int groupId = display.getDisplayInfoLocked().displayGroupId;
        DisplayGroup group = logicalDisplayMapper.getDisplayGroupLocked(groupId);
        assertThat(group.getSizeLocked()).isEqualTo(1);

        callback.expectsEvent(DISPLAY_GROUP_EVENT_REMOVED);
        display.setPrimaryDisplayDeviceLocked(null);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(group.getSizeLocked()).isEqualTo(0);
        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_DISCONNECTED,
                DISPLAY_GROUP_EVENT_REMOVED);
    }

    @Test
    public void testRemoveExternalDisplay_whenEnabled_shouldSignalRemovedAndDisconnected() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);
        // Create default display, which will be added in default layout by
        // LogicalDisplayMapper#initializeDefaultDisplayDeviceLocked
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        callback.waitForExpectedEvent();

        // Add external display, which won't be in the layout created above
        callback.expectsEvent(EVENT_DISPLAY_CONNECTED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        callback.waitForExpectedEvent();
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        int displayId = display.getDisplayIdLocked();
        mDisplayManager.enableConnectedDisplay(displayId, /* enabled= */ true);
        flushHandlers();
        callback.waitForExpectedEvent();
        callback.clear();

        callback.expectsEvent(EVENT_DISPLAY_DISCONNECTED);
        display.setPrimaryDisplayDeviceLocked(null);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(logicalDisplayMapper.getDisplayLocked(displayId, true)).isNull();
        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_REMOVED,
                EVENT_DISPLAY_DISCONNECTED).inOrder();
    }

    @Test
    public void testRemoveInternalDisplay_whenEnabled_shouldSignalRemovedAndDisconnected() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        callback.waitForExpectedEvent();
        callback.clear();

        callback.expectsEvent(EVENT_DISPLAY_DISCONNECTED);
        display.setPrimaryDisplayDeviceLocked(null);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        flushHandlers();
        callback.waitForExpectedEvent();

        assertThat(logicalDisplayMapper.getDisplayLocked(displayDevice,
                /* includeDisabled= */ true)).isNull();
        assertThat(callback.receivedEvents()).containsExactly(EVENT_DISPLAY_REMOVED,
                EVENT_DISPLAY_DISCONNECTED);
    }

    @Test
    public void testRegisterDisplayOffloader_whenEnabled_DisplayHasDisplayOffloadSession() {
        // set up DisplayManager
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        // set up display
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.DEFAULT_DISPLAY);
        initDisplayPowerController(localService);
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        int displayId = display.getDisplayIdLocked();

        // Register DisplayOffloader.
        DisplayOffloader mockDisplayOffloader = mock(DisplayOffloader.class);
        localService.registerDisplayOffloader(displayId, mockDisplayOffloader);

        assertThat(display.getDisplayOffloadSessionLocked()).isNotNull();
    }

    @Test
    public void testOnUserSwitching_UpdatesBrightness() {
        mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        mDisplayManager.windowManagerAndInputReady();
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        float brightness1 = 0.3f;
        float brightness2 = 0.45f;
        flushHandlers();

        int userId1 = 123;
        int userId2 = 456;
        UserInfo userInfo1 = new UserInfo();
        userInfo1.id = userId1;
        UserInfo userInfo2 = new UserInfo();
        userInfo2.id = userId2;
        when(mUserManager.getUserSerialNumber(userId1)).thenReturn(12345);
        when(mUserManager.getUserSerialNumber(userId2)).thenReturn(45678);
        final SystemService.TargetUser user1 = new SystemService.TargetUser(userInfo1);
        final SystemService.TargetUser user2 = new SystemService.TargetUser(userInfo2);

        // The same brightness will be restored for a user only if auto-brightness is off,
        // otherwise the current lux will be used to determine the brightness.
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);

        mDisplayManager.onUserSwitching(/* from= */ user2, /* to= */ user1);
        flushHandlers();
        displayManagerBinderService.setBrightness(Display.DEFAULT_DISPLAY, brightness1);
        mDisplayManager.onUserSwitching(/* from= */ user1, /* to= */ user2);
        flushHandlers();
        displayManagerBinderService.setBrightness(Display.DEFAULT_DISPLAY, brightness2);

        mDisplayManager.onUserSwitching(/* from= */ user2, /* to= */ user1);
        flushHandlers();
        assertEquals(brightness1,
                displayManagerBinderService.getBrightness(Display.DEFAULT_DISPLAY),
                FLOAT_TOLERANCE);

        mDisplayManager.onUserSwitching(/* from= */ user1, /* to= */ user2);
        flushHandlers();
        assertEquals(brightness2,
                displayManagerBinderService.getBrightness(Display.DEFAULT_DISPLAY),
                FLOAT_TOLERANCE);
    }

    @Test
    public void testOnUserSwitching_brightnessForNewUserIsDefault() {
        mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        mDisplayManager.windowManagerAndInputReady();
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        int userId1 = 123;
        int userId2 = 456;
        UserInfo userInfo1 = new UserInfo();
        userInfo1.id = userId1;
        UserInfo userInfo2 = new UserInfo();
        userInfo2.id = userId2;
        when(mUserManager.getUserSerialNumber(userId1)).thenReturn(12345);
        when(mUserManager.getUserSerialNumber(userId2)).thenReturn(45678);
        final SystemService.TargetUser from = new SystemService.TargetUser(userInfo1);
        final SystemService.TargetUser to = new SystemService.TargetUser(userInfo2);

        mDisplayManager.onUserSwitching(from, to);
        flushHandlers();
        assertEquals(displayManagerBinderService.getDisplayInfo(Display.DEFAULT_DISPLAY)
                        .brightnessDefault,
                displayManagerBinderService.getBrightness(Display.DEFAULT_DISPLAY),
                FLOAT_TOLERANCE);
    }

    @Test
    public void testOnUserSwitching_UpdatesUserPreferredDisplayMode() throws Exception {
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/ 101, /*width=*/ 100, /*height=*/ 200, /*rr=*/ 60);
        modes[1] = new Display.Mode(/*id=*/ 102, /*width=*/ 200, /*height=*/ 400, /*rr=*/ 60);
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(
                mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice");
        flushHandlers();

        int userId1 = 123;
        int userId2 = 456;
        UserInfo userInfo1 = new UserInfo();
        userInfo1.id = userId1;
        UserInfo userInfo2 = new UserInfo();
        userInfo2.id = userId2;
        when(mUserManager.getUserSerialNumber(userId1)).thenReturn(12345);
        when(mUserManager.getUserSerialNumber(userId2)).thenReturn(45678);
        final SystemService.TargetUser user1 = new SystemService.TargetUser(userInfo1);
        final SystemService.TargetUser user2 = new SystemService.TargetUser(userInfo2);

        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, bs, displayDevice);

        // 1. Set preferred mode for User 1
        mDisplayManager.onUserSwitching(/* from= */ user2, /* to= */ user1);
        flushHandlers();
        bs.setUserPreferredDisplayMode(displayId, modes[0], true);
        assertEquals(modes[0], displayDevice.mPreferredMode);

        // 2. Switch to User 2 and set different mode
        mDisplayManager.onUserSwitching(/* from= */ user1, /* to= */ user2);
        flushHandlers();
        bs.setUserPreferredDisplayMode(displayId, modes[1], true);
        assertEquals(modes[1], displayDevice.mPreferredMode);

        // 3. Switch back to User 1 and verify mode is restored
        mDisplayManager.onUserSwitching(/* from= */ user2, /* to= */ user1);
        flushHandlers();
        assertEquals(modes[0], displayDevice.mPreferredMode);
    }

    @Test
    public void testResolutionChangeGetsBackedUp() throws Exception {
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/ 101, /*width=*/ 100, /*height=*/ 200, /*rr=*/ 60);
        modes[1] = new Display.Mode(/*id=*/ 101, /*width=*/ 200, /*height=*/ 400, /*rr=*/ 60);
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager, modes);
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        bs.setUserPreferredDisplayMode(
                Display.DEFAULT_DISPLAY, new Display.Mode(100, 200, 0), true);
        assertEquals(Settings.Secure.RESOLUTION_MODE_HIGH,
                Settings.Secure.getInt(mContext.getContentResolver(),
                        Settings.Secure.SCREEN_RESOLUTION_MODE));

        bs.setUserPreferredDisplayMode(
                Display.DEFAULT_DISPLAY, new Display.Mode(200, 400, 0), true);
        assertEquals(Settings.Secure.RESOLUTION_MODE_FULL,
                Settings.Secure.getInt(mContext.getContentResolver(),
                        Settings.Secure.SCREEN_RESOLUTION_MODE));
    }

    @Test
    public void testResolutionChangeDoesNotGetBackedUp() throws Exception {
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/ 101, /*width=*/ 100, /*height=*/ 200, /*rr=*/ 60);
        modes[1] = new Display.Mode(/*id=*/ 101, /*width=*/ 200, /*height=*/ 400, /*rr=*/ 60);
        createFakeDisplayDevice(
                mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice");
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        // storeMode = true
        bs.setUserPreferredDisplayMode(
                Display.DEFAULT_DISPLAY, new Display.Mode(100, 200, 60), true);
        assertEquals(Settings.Secure.RESOLUTION_MODE_HIGH,
                Settings.Secure.getInt(mContext.getContentResolver(),
                        Settings.Secure.SCREEN_RESOLUTION_MODE));
        // storeMode = false, SCREEN_RESOLUTION_MODE should not change
        bs.setUserPreferredDisplayMode(
                Display.DEFAULT_DISPLAY, new Display.Mode(200, 400, 60), false);
        assertEquals(Settings.Secure.RESOLUTION_MODE_HIGH,
                Settings.Secure.getInt(mContext.getContentResolver(),
                        Settings.Secure.SCREEN_RESOLUTION_MODE));
    }

    @Test
    public void testResolutionRestFromSettings() throws Exception {
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/ 101, /*width=*/ 100, /*height=*/ 200, /*rr=*/ 60);
        modes[1] = new Display.Mode(/*id=*/ 101, /*width=*/ 200, /*height=*/ 400, /*rr=*/ 60);
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(
                mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice");
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        // storeMode = true, preferredMode changed and persisted
        bs.setUserPreferredDisplayMode(
                Display.DEFAULT_DISPLAY, new Display.Mode(100, 200, 60), true);
        assertEquals(modes[0], displayDevice.mPreferredMode);
        // storeMode = false, preferredMode changed and not persisted
        bs.setUserPreferredDisplayMode(
                Display.DEFAULT_DISPLAY, new Display.Mode(200, 400, 60), false);
        assertEquals(modes[1], displayDevice.mPreferredMode);

        // reset, preferredMode restored from persistence
        bs.resetUserPreferredDisplayMode(Display.DEFAULT_DISPLAY);
        assertEquals(modes[0], displayDevice.mPreferredMode);
    }

    @Test
    public void testSetUserPreferredDisplayModesInternal_createsSpecs() throws Exception {
        Assume.assumeTrue(com.android.graphics.surfaceflinger.flags.Flags.modesetMultiDisplay());
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/101, /*width=*/100, /*height=*/200, /*rr=*/60);
        modes[1] = new Display.Mode(/*id=*/102, /*width=*/200, /*height=*/400, /*rr=*/30);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(
                mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice");
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, bs, displayDevice);

        bs.setUserPreferredDisplayMode(displayId, modes[1], true);
        flushHandlers();

        verify(mMockModeRequestManager).waitingForDeviceInfo(displayId);
        verify(mMockModeRequestManager).storeMode(eq(displayId), any());
    }

    @Test
    public void testSetUserPreferredDisplayModesInternal_childMode() throws Exception {
        Assume.assumeTrue(com.android.graphics.surfaceflinger.flags.Flags.modesetMultiDisplay());
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        Display.Mode[] modes = new Display.Mode[2];

        modes[0] = createDisplayMode(/*id=*/ 101, /*parentId=*/ -1);
        modes[1] = createDisplayMode(/*id=*/ 102, /*parentId=*/ 101);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(
                mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice");
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, bs, displayDevice);

        bs.setUserPreferredDisplayMode(displayId, modes[1], true);
        flushHandlers();

        InOrder inOrder = inOrder(mMockModeRequestManager);
        inOrder.verify(mMockModeRequestManager).waitingForDeviceInfo(displayId);
        inOrder.verify(mMockModeRequestManager).storeMode(eq(displayId), any());
        inOrder.verify(mMockModeRequestManager).clearRequests();
    }

    @Test
    public void testPerformTraversal_sendsSpecsToSurfaceFlinger() throws Exception {
        Assume.assumeTrue(com.android.graphics.surfaceflinger.flags.Flags.modesetMultiDisplay());
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/101, /*width=*/100, /*height=*/200, /*rr=*/60);
        modes[1] = new Display.Mode(/*id=*/102, /*width=*/200, /*height=*/400, /*rr=*/30);

        createFakeDisplayDevice(mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice");
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        when(mMockModeRequestManager.allDisplaysReachedStatus(
                ModeRequestManager.RequestStatus.MODE_SPECS_SET)).thenReturn(true);
        IBinder token = mock(IBinder.class);
        when(mMockModeRequestManager.getActiveApplyToken()).thenReturn(token);
        when(mMockModeRequestManager.getSpecs()).thenReturn(java.util.Collections.emptyMap());

        setFieldValue(mDisplayManager, "mPendingTraversal", true);

        mDisplayManager.performTraversalInternal(mock(SurfaceControl.Transaction.class),
                new SparseArray<>());
        flushHandlers();

        verify(mMockModeRequestManager).onSpecsSentToSf();
    }

    @Test
    public void testSetGlobalUserPreferredDisplayMode() throws Exception {
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/1, /*width=*/100, /*height=*/200, /*rr=*/60);
        modes[1] = new Display.Mode(/*id=*/2, /*width=*/200, /*height=*/400, /*rr=*/30);

        // Set up two fake displays
        FakeDisplayDevice displayDevice1 = createFakeDisplayDevice(
                mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice1");
        FakeDisplayDevice displayDevice2 = createFakeDisplayDevice(
                mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice2");
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        // Set the global user preferred display mode by using INVALID_DISPLAY
        bs.setUserPreferredDisplayMode(Display.INVALID_DISPLAY, modes[1], true);

        // Verify that the user preferred mode was set on both displays
        assertEquals("Failed to set testDevice1 user preferred display mode", modes[1],
                displayDevice1.getUserPreferredDisplayModeLocked());
        assertEquals("Failed to set testDevice2 user preferred display mode", modes[1],
                displayDevice2.getUserPreferredDisplayModeLocked());

        // Verify that getting the global user preferred mode returns the mode we just set
        Display.Mode globalMode = bs.getUserPreferredDisplayMode(Display.INVALID_DISPLAY);
        assertEquals(modes[1], globalMode);
    }

    @Test
    public void testSetGlobalUserPreferredDisplayModeRollback() throws Exception {
        Assume.assumeTrue(com.android.graphics.surfaceflinger.flags.Flags.modesetMultiDisplay());
        mPermissionEnforcer.grant(MODIFY_USER_PREFERRED_DISPLAY_MODE);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        when(mMockModeRequestManager.infoUpdated(anyInt(),
                any(java.util.function.IntFunction.class)))
                .thenReturn(true);
        doAnswer(invocation -> {
            when(mMockModeRequestManager.isRollingBack()).thenReturn(true);
            when(mMockModeRequestManager.isGlobalRequestInProgress()).thenReturn(true);
            when(mMockModeRequestManager.getGlobalPriorUserPreferredMode()).thenReturn(null);
            when(mMockModeRequestManager.shouldRestoreGlobalSettingsOnRollback()).thenReturn(true);
            mCapturedModeSetter.setModes(new ModeRequestManager.UserPreferredModeRequest[0]);
            when(mMockModeRequestManager.isRollingBack()).thenReturn(false);
            when(mMockModeRequestManager.isGlobalRequestInProgress()).thenReturn(false);
            return null;
        }).when(mMockModeRequestManager).cancelAndRollback();

        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/1, /*width=*/100, /*height=*/200, /*rr=*/60);
        modes[1] = new Display.Mode(/*id=*/2, /*width=*/200, /*height=*/400, /*rr=*/30);

        // Set up two fake displays
        createFakeDisplayDevice(mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice1");
        createFakeDisplayDevice(mDisplayManager, modes, Display.TYPE_EXTERNAL, "testDevice2");
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        assertNull(bs.getUserPreferredDisplayMode(Display.INVALID_DISPLAY));

        bs.setUserPreferredDisplayMode(Display.INVALID_DISPLAY, modes[1], true);

        assertEquals(modes[1], bs.getUserPreferredDisplayMode(Display.INVALID_DISPLAY));

        // Trigger rollback on ModeRequestManager
        mDisplayManager.mModeRequestManager.cancelAndRollback();

        // Verify that the global user preferred mode is rolled back to null
        assertNull(bs.getUserPreferredDisplayMode(Display.INVALID_DISPLAY));
    }

    @Test
    public void testResolutionGetsRestored() throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);

        mDisplayManager.systemReady(false /* safeMode */);
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentMatcher<IntentFilter> matchesFilter =
                (filter) -> Intent.ACTION_SETTING_RESTORED.equals(filter.getAction(0));
        verify(mContext).registerReceiver(receiverCaptor.capture(), argThat(matchesFilter));
        BroadcastReceiver receiver = receiverCaptor.getValue();

        Display.Mode emptyMode = new Display.Mode.Builder().build();
        Display.Mode[] modes = new Display.Mode[2];
        modes[0] = new Display.Mode(/*id=*/ 101, /*width=*/ 100, /*height=*/ 200, /*rr=*/ 60);
        modes[1] = new Display.Mode(/*id=*/ 102, /*width=*/ 200, /*height=*/ 400, /*rr=*/ 60);
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager, modes);
        flushHandlers();

        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        // Get the current display mode, ensure it is null
        Display.Mode prevMode = bs.getUserPreferredDisplayMode(Display.DEFAULT_DISPLAY);
        assertEquals(emptyMode, prevMode);

        // Set a new mode (FULL) via restore
        Settings.Secure.putInt(mContext.getContentResolver(),
                Settings.Secure.SCREEN_RESOLUTION_MODE, Settings.Secure.RESOLUTION_MODE_FULL);
        Intent restoreIntent = new Intent(Intent.ACTION_SETTING_RESTORED);
        restoreIntent.putExtra(Intent.EXTRA_SETTING_NAME, Settings.Secure.SCREEN_RESOLUTION_MODE);
        receiver.onReceive(mContext, restoreIntent);

        Display.Mode newMode = bs.getUserPreferredDisplayMode(Display.DEFAULT_DISPLAY);
        assertEquals(modes[1], newMode);
    }

    @Test
    public void testSetUserPreferredHdrMode_defaultModeHdrAllowed() {
        mPermissionEnforcer.grant(android.Manifest.permission.MANAGE_DISPLAYS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        Display.Mode[] modes = new Display.Mode[1];
        modes[0] =
                new Display.Mode(/* id= */ 1, /* width= */ 1920, /* height= */ 1080, /* rr= */ 60);
        String uniqueId = "external:123";
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, modes, Display.TYPE_EXTERNAL, uniqueId);
        mDisplayManager
                .getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);
        flushHandlers();

        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, bs, displayDevice);
        assertEquals(
                DisplayManager.HDR_PREFERENCE_HDR_ALLOWED, bs.getUserPreferredHdrMode(displayId));
    }

    @Test
    public void testSetUserPreferredHdrMode_setToSdrOnlyAndSwitchBackToHdrAllowed() {
        mPermissionEnforcer.grant(android.Manifest.permission.MANAGE_DISPLAYS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        Display.Mode[] modes = new Display.Mode[1];
        modes[0] =
                new Display.Mode(/* id= */ 1, /* width= */ 1920, /* height= */ 1080, /* rr= */ 60);
        String uniqueId = "external:123";
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, modes, Display.TYPE_EXTERNAL, uniqueId);
        mDisplayManager
                .getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);
        flushHandlers();

        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, bs, displayDevice);
        bs.setUserPreferredHdrMode(displayId, DisplayManager.HDR_PREFERENCE_SDR_ONLY);
        flushHandlers();

        assertEquals(DisplayManager.HDR_PREFERENCE_SDR_ONLY, bs.getUserPreferredHdrMode(displayId));

        bs.setUserPreferredHdrMode(displayId, DisplayManager.HDR_PREFERENCE_HDR_ALLOWED);
        flushHandlers();

        assertEquals(
                DisplayManager.HDR_PREFERENCE_HDR_ALLOWED, bs.getUserPreferredHdrMode(displayId));
    }

    @Test
    public void testHighestHdrSdrRatio() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        displayDevice.mDisplayDeviceConfig = mMockDisplayDeviceConfig;
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        float highestRatio = 9.5f;
        HdrBrightnessData hdrData = new HdrBrightnessData(Collections.emptyMap(),
                /* brightnessIncreaseDebounceMillis= */ 0, /* screenBrightnessRampIncrease= */ 0,
                /* brightnessDecreaseDebounceMillis= */ 0, /* screenBrightnessRampDecrease= */ 0,
                /* hbmTransitionPoint= */ 0, /* minimumHdrPercentOfScreenForNbm= */ 0,
                /* minimumHdrPercentOfScreenForHbm= */ 0, /* allowInLowPowerMode= */ false,
                /* allowInMaxThermalStatus= */ PowerManager.THERMAL_STATUS_SHUTDOWN,
                mock(Spline.class), highestRatio);
        when(mMockDisplayDeviceConfig.getHdrBrightnessData()).thenReturn(hdrData);

        assertEquals(highestRatio, displayManagerBinderService.getHighestHdrSdrRatio(displayId),
                /* delta= */ 0);
    }

    @Test
    public void testHighestHdrSdrRatio_HdrDataNull() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        displayDevice.mDisplayDeviceConfig = mMockDisplayDeviceConfig;
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        when(mMockDisplayDeviceConfig.getHdrBrightnessData()).thenReturn(null);

        assertEquals(1, displayManagerBinderService.getHighestHdrSdrRatio(displayId),
                /* delta= */ 0);
    }

    @Test
    public void testOnDisplayChanged_HbmMetadataNull() {
        DisplayPowerController dpc = mock(DisplayPowerController.class);
        DisplayManagerService.Injector injector = new BasicInjector() {
            @Override
            DisplayPowerController getDisplayPowerController(Context context,
                    DisplayPowerController.Injector injector,
                    DisplayManagerInternal.DisplayPowerCallbacks callbacks, Handler handler,
                    SensorManager sensorManager, DisplayBlanker blanker,
                    LogicalDisplay logicalDisplay, BrightnessTracker brightnessTracker,
                    BrightnessSetting brightnessSetting, Runnable onBrightnessChangeRunnable,
                    HighBrightnessModeMetadata hbmMetadata, boolean bootCompleted,
                    PluginManager pluginManager) {
                return dpc;
            }
        };
        mDisplayManager = new DisplayManagerService(mContext, injector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        // Add the FakeDisplayDevice
        FakeDisplayDevice displayDevice = new FakeDisplayDevice();
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.state = Display.STATE_ON;
        displayDevice.setDisplayDeviceInfo(displayDeviceInfo);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);
        flushHandlers();
        initDisplayPowerController(localService);

        // Simulate DisplayDevice change
        DisplayDeviceInfo displayDeviceInfo2 = new DisplayDeviceInfo();
        displayDeviceInfo2.copyFrom(displayDeviceInfo);
        displayDeviceInfo2.state = Display.STATE_DOZE;
        updateDisplayDeviceInfo(mDisplayManager, displayDevice, displayDeviceInfo2);

        verify(dpc).onDisplayChanged(/* hbmMetadata= */ null, Layout.NO_LEAD_DISPLAY);
    }

    @Test
    public void testCreateAndReleaseVirtualDisplay_CalledWithTheSameUid() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        VirtualDisplayConfig config = mock(VirtualDisplayConfig.class);
        Surface surface = mock(Surface.class);
        when(config.getSurface()).thenReturn(surface);
        int callingUid = Binder.getCallingUid();
        IBinder binder = mock(IBinder.class);
        when(mMockAppToken.asBinder()).thenReturn(binder);
        String uniqueId = "123";
        when(config.getUniqueId()).thenReturn(uniqueId);

        bs.createVirtualDisplay(config, mMockAppToken, /* projection= */ null, PACKAGE_NAME);
        if (com.android.graphics.surfaceflinger.flags.Flags.virtualDisplayContentFiltering()) {
            verify(mMockVirtualDisplayAdapter).createVirtualDisplayLocked(eq(mMockAppToken),
                    /* projection= */ isNull(), eq(callingUid), eq(PACKAGE_NAME),
                    eq("virtual:" + PACKAGE_NAME + ":" + uniqueId), eq(surface),
                    /* flags= */ anyInt(), eq(config),
                    /* includeContentFromAllUids= */ eq(false));
        } else {
            verify(mMockVirtualDisplayAdapter).createVirtualDisplayLocked(eq(mMockAppToken),
                    /* projection= */ isNull(), eq(callingUid), eq(PACKAGE_NAME),
                    eq("virtual:" + PACKAGE_NAME + ":" + uniqueId), eq(surface),
                    /* flags= */ anyInt(), eq(config),
                    /* includeContentFromAllUids= */ eq(true));
        }

        bs.releaseVirtualDisplay(mMockAppToken);
        verify(mMockVirtualDisplayAdapter).releaseVirtualDisplayLocked(binder);
    }

    @Test
    public void testGetDisplayTopology() {
        Settings.Global.putInt(mContext.getContentResolver(),
                DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS, 1);
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        DisplayTopology topology = displayManagerBinderService.getDisplayTopology();
        assertNotNull(topology);
        DisplayTopology.TreeNode display = topology.getRoot();
        assertNotNull(display);
        assertEquals(Display.DEFAULT_DISPLAY, display.getDisplayId());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testSetDisplayTopology() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);
        mDisplayManager.windowManagerAndInputReady();

        var topology = spy(initDisplayTopology(mDisplayManager, displayManagerBinderService,
                localService, new FakeDisplayManagerCallback(),
                /*shouldEmitTopologyChangeEvent=*/ false));
        when(topology.copy()).thenReturn(topology);
        DisplayTopologyGraph graph = mock(DisplayTopologyGraph.class);
        when(topology.getGraph()).thenReturn(graph);
        displayManagerBinderService.setDisplayTopology(topology);
        flushHandlers();

        verify(mMockInputManagerInternal).setDisplayTopology(graph);
    }

    @Test
    public void testSetDisplayTopology_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        assertThrows(SecurityException.class,
                () -> displayManagerBinderService.setDisplayTopology(new DisplayTopology()));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testShouldNotifyTopologyChanged() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        Handler handler = mDisplayManager.getDisplayHandler();
        flushHandlers();

        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        displayManagerBinderService.registerCallbackWithEventMask(callback,
                INTERNAL_EVENT_FLAG_TOPOLOGY_UPDATED);
        flushHandlers();

        var topology = initDisplayTopology(mDisplayManager, displayManagerBinderService,
                localService, callback, /*shouldEmitTopologyChangeEvent=*/ true);
        callback.clear();
        callback.expectsEvent(TOPOLOGY_CHANGED_EVENT);
        displayManagerBinderService.setDisplayTopology(topology);
        flushHandlers();
        callback.waitForExpectedEvent();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testShouldNotNotifyTopologyChanged_WhenClientIsNotSubscribed() {
        manageDisplaysPermission(/* granted= */ true);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        Handler handler = mDisplayManager.getDisplayHandler();
        flushHandlers();

        // Only subscribe to display events, not topology events
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        displayManagerBinderService.registerCallbackWithEventMask(callback,
                STANDARD_DISPLAY_EVENTS);
        flushHandlers();

        var topology = initDisplayTopology(mDisplayManager, displayManagerBinderService,
                localService, callback, /*shouldEmitTopologyChangeEvent=*/ false);
        callback.clear();
        callback.expectsEvent(TOPOLOGY_CHANGED_EVENT); // should not happen
        displayManagerBinderService.setDisplayTopology(topology);
        flushHandlers();
        callback.waitForNonExpectedEvent(); // checks that event did not happen
        flushHandlers();
        assertThat(callback.receivedEvents()).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testMirrorBuiltInDisplay_flagEnabled() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.systemReady(/* safeMode= */ false);
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isFalse();

        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isTrue();
    }

    @Test
    @EnableFlags({Flags.FLAG_VIRTUAL_DISPLAYS_CONNECTED_DISPLAYS_IN_DMS,
                         Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE,
                         Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT})
    public void testMirrorBuiltInDisplayTriggersLogicalDisplayUpdate() {
        // set mirroring off
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(/* safeMode= */ false);

        // Get LogicalDisplayMapper, create a spy on it,
        // and inject it back into DisplayManagerService
        LogicalDisplayMapper ldm = mDisplayManager.getLogicalDisplayMapper();
        LogicalDisplayMapper spyLdm = spy(ldm);
        setFieldValue(mDisplayManager, "mLogicalDisplayMapper", spyLdm);

        // Add an external display that allows content mode switch
        FakeDisplayDevice externalDisplay = createFakeDisplayDevice(
                mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);

        clearInvocations(spyLdm);

        // set mirroring on
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));

        verify(spyLdm).updateLogicalDisplaysLocked();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testMirrorBuiltInDisplay_inLockTaskMode() {
        when(mMockActivityTaskManagerInternal.getLockTaskModeState())
                .thenReturn(ActivityManager.LOCK_TASK_MODE_LOCKED);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.systemReady(/* safeMode= */ false);

        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testMirrorBuiltInDisplay_isNotInLockTaskMode() {
        when(mMockActivityTaskManagerInternal.getLockTaskModeState())
                .thenReturn(ActivityManager.LOCK_TASK_MODE_NONE);

        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.systemReady(/* safeMode= */ false);
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isTrue();

        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testMirrorBuiltInDisplay_onLockTaskModeChanged() {
        when(mMockActivityTaskManagerInternal.getLockTaskModeState())
                .thenReturn(ActivityManager.LOCK_TASK_MODE_NONE);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.systemReady(/* safeMode= */ false);
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isFalse();

        when(mMockActivityTaskManagerInternal.getLockTaskModeState())
                .thenReturn(ActivityManager.LOCK_TASK_MODE_LOCKED);
        final TaskStackListener taskStackListener = mDisplayManager.getTaskStackListener();
        taskStackListener.onLockTaskModeChanged(ActivityManager.LOCK_TASK_MODE_LOCKED);
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isTrue();

        when(mMockActivityTaskManagerInternal.getLockTaskModeState())
                .thenReturn(ActivityManager.LOCK_TASK_MODE_NONE);
        taskStackListener.onLockTaskModeChanged(ActivityManager.LOCK_TASK_MODE_NONE);
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isFalse();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testMirrorBuiltInDisplay_flagDisabled() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.systemReady(/* safeMode= */ false);
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isFalse();

        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));
        assertThat(mDisplayManager.shouldMirrorBuiltInDisplay()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testShouldNotNotifyDefaultDisplayChanges_whenMirrorBuiltInDisplayChanges() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.systemReady(/* safeMode= */ false);

        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        flushHandlers();

        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        displayManagerBinderService.registerCallbackWithEventMask(
                callback, STANDARD_DISPLAY_EVENTS);
        flushHandlers();

        // Create a default display device
        createFakeDisplayDevice(mDisplayManager, new float[] {60f}, Display.TYPE_INTERNAL);

        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));
        flushHandlers();

        assertThat(callback.receivedEvents()).doesNotContain(EVENT_DISPLAY_BASIC_CHANGED);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testShouldNotifyNonDefaultDisplayChanges_whenMirrorBuiltInDisplayChanges() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.systemReady(/* safeMode= */ false);

        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        flushHandlers();

        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        displayManagerBinderService.registerCallbackWithEventMask(
                callback, STANDARD_DISPLAY_EVENTS);
        flushHandlers();

        // Create a default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        // Create a non-default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);

        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));
        flushHandlers();

        assertThat(callback.receivedEvents()).contains(EVENT_DISPLAY_BASIC_CHANGED);
    }

    @Test
    @EnableFlags({com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY,
            Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT})
    public void testMirrorBuiltInDisplayChanges_notifiesMultiDisplayListener_flagEnabled() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.systemReady(/* safeMode= */ false);

        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerInternal.MultiDisplayListener mockListener = mock(
                DisplayManagerInternal.MultiDisplayListener.class);
        localService.registerMultiDisplayListener(mockListener,
                new Handler(Looper.getMainLooper()));
        flushHandlers();

        // Create a default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        // Create a non-default display device
        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);

        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));
        flushHandlers();

        verify(mockListener, atLeastOnce()).onDisplaysChanged(any(), isNull());
    }

    @Test
    @DisableFlags(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY)
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testMirrorBuiltInDisplayChanges_doesNotNotifyMultiDisplayListener_flagDisabled() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.systemReady(/* safeMode= */ false);

        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerInternal.MultiDisplayListener mockListener = mock(
                DisplayManagerInternal.MultiDisplayListener.class);

        assertThrows(IllegalStateException.class, () ->
                localService.registerMultiDisplayListener(mockListener,
                        new Handler(Looper.getMainLooper())));
    }

    @Test
    public void startWifiDisplayScan_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, displayManagerBinderService::startWifiDisplayScan);
    }

    @Test
    public void stopWifiDisplayScan_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, displayManagerBinderService::stopWifiDisplayScan);
    }

    @Test
    public void connectWifiDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class,
                () -> displayManagerBinderService.connectWifiDisplay("someAddress"));
    }

    @Test
    public void renameWifiDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class,
                () -> displayManagerBinderService.renameWifiDisplay("someAddress", "someAlias"));
    }

    @Test
    public void forgetWifiDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class,
                () -> displayManagerBinderService.forgetWifiDisplay("someAddress"));
    }

    @Test
    public void pauseWifiDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, displayManagerBinderService::pauseWifiDisplay);
    }

    @Test
    public void resumeWifiDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, displayManagerBinderService::resumeWifiDisplay);
    }

    @Test
    public void getWifiDisplayStatus_withoutConfigureWifiDispPermission_shouldReturnFakeAddress() {
        doNothing().when(mContext).sendBroadcastAsUser(any(), any(), isNull(), any());
        doReturn(mMockedWifiP2pManager).when(mContext).getSystemService(Context.WIFI_P2P_SERVICE);
        doReturn(true).when(mResources).getBoolean(R.bool.config_enableWifiDisplay);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(/* safeMode= */ false);
        registerAdditionalDisplays(mDisplayManager);

        var wifiDisplayListener = mDisplayManager.getWifiDisplayListener();

        WifiDisplay[] availableDisplays = new WifiDisplay[1];
        availableDisplays[0] = new WifiDisplay(
                /* deviceAddress = */ "11:22:33:44:55:66",
                /* deviceName= */ "deviceName",
                /* deviceAlias= */ "deviceAlias",
                /* available= */ true,
                /* canConnect= */ true,
                /* remembered= */ false);
        wifiDisplayListener.onScanResults(availableDisplays);

        assertThat(displayManagerBinderService.getWifiDisplayStatus().getDisplays()[0]
                       .getDeviceAddress()).isEqualTo("00:00:00:00:00:00");
    }

    @Test
    public void getWifiDisplayStatus_withConfigureWifiDisplayPermission_shouldReturnRealAddress() {
        doNothing().when(mContext).sendBroadcastAsUser(any(), any(), isNull(), any());
        doReturn(mMockedWifiP2pManager).when(mContext).getSystemService(Context.WIFI_P2P_SERVICE);
        doReturn(true).when(mResources).getBoolean(R.bool.config_enableWifiDisplay);
        when(mContext.checkCallingPermission(CONFIGURE_WIFI_DISPLAY)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.systemReady(/* safeMode= */ false);
        registerAdditionalDisplays(mDisplayManager);

        var wifiDisplayListener = mDisplayManager.getWifiDisplayListener();

        WifiDisplay[] availableDisplays = new WifiDisplay[1];
        availableDisplays[0] = new WifiDisplay(
                /* deviceAddress = */ "11:22:33:44:55:66",
                /* deviceName= */ "deviceName",
                /* deviceAlias= */ "deviceAlias",
                /* available= */ true,
                /* canConnect= */ true,
                /* remembered= */ false);
        wifiDisplayListener.onScanResults(availableDisplays);

        assertThat(displayManagerBinderService.getWifiDisplayStatus().getDisplays()[0]
                       .getDeviceAddress()).isEqualTo("11:22:33:44:55:66");
    }

    @Test
    public void setUserDisabledHdrTypes_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.setUserDisabledHdrTypes(new int[0]));
    }

    @Test
    public void setAreUserDisabledHdrTypesAllowed_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.setAreUserDisabledHdrTypesAllowed(true));
    }

    @Test
    public void requestColorMode_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService.requestColorMode(
                Display.DEFAULT_DISPLAY, Display.COLOR_MODE_DEFAULT));
    }

    @Test
    public void getBrightnessEvents_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.getBrightnessEvents("somePackage"));
    }

    @Test
    public void getAmbientBrightnessStats_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class,
                displayManagerBinderService::getAmbientBrightnessStats);
    }

    @Test
    public void setBrightnessConfigurationForUser_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.setBrightnessConfigurationForUser(
                        new BrightnessConfiguration.Builder(/* lux= */ new float[]{0, 100},
                                /* nits= */ new float[]{100, 200}).build(), UserHandle.USER_SYSTEM,
                        "somePackage"));
    }

    @Test
    public void setBrightnessConfigurationForDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.setBrightnessConfigurationForDisplay(
                        new BrightnessConfiguration.Builder(/* lux= */ new float[]{0, 100},
                                /* nits= */ new float[]{100, 200}).build(), "uniqueId",
                        UserHandle.USER_SYSTEM, "somePackage"));
    }

    @Test
    public void getBrightnessConfigurationForDisplay_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.getBrightnessConfigurationForDisplay("uniqueId",
                        UserHandle.USER_SYSTEM));
    }

    @Test
    public void getDefaultBrightnessConfiguration_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class,
                displayManagerBinderService::getDefaultBrightnessConfiguration);
    }

    @Test
    public void getBrightnessInfo_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.getBrightnessInfo(Display.DEFAULT_DISPLAY));
    }

    @Test
    public void setTemporaryBrightness_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.setTemporaryBrightness(Display.DEFAULT_DISPLAY, 0.3f));
    }

    @Test
    public void setBrightness_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.setBrightness(Display.DEFAULT_DISPLAY, 0.3f));
    }

    @Test
    public void getBrightness_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.getBrightness(Display.DEFAULT_DISPLAY));
    }

    @Test
    public void setTemporaryAutoBrightnessAdjustment_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () ->
                displayManagerBinderService.setTemporaryAutoBrightnessAdjustment(0.1f));
    }

    @Test
    public void setUserPreferredDisplayMode_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService
                .setUserPreferredDisplayMode(Display.DEFAULT_DISPLAY, new Display.Mode(
                        /* width= */ 800, /* height= */ 600, /* refreshRate= */ 60), true));
    }

    @Test
    public void getUserPreferredHdrMode_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(
                SecurityException.class,
                () -> displayManagerBinderService.getUserPreferredHdrMode(Display.DEFAULT_DISPLAY));
    }

    @Test
    public void setUserPreferredHdrMode_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(
                SecurityException.class,
                () ->
                        displayManagerBinderService.setUserPreferredHdrMode(
                                Display.DEFAULT_DISPLAY,
                                DisplayManager.HDR_PREFERENCE_HDR_ALLOWED));
    }

    @Test
    public void setHdrConversionMode_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService
                .setHdrConversionMode(new HdrConversionMode(HDR_CONVERSION_SYSTEM)));
    }

    @Test
    public void setShouldAlwaysRespectAppRequestedMode_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService
                .setShouldAlwaysRespectAppRequestedMode(true));
    }

    @Test
    public void shouldAlwaysRespectAppRequestedMode_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class,
                displayManagerBinderService::shouldAlwaysRespectAppRequestedMode);
    }

    @Test
    public void setRefreshRateSwitchingType_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService
                .setRefreshRateSwitchingType(SWITCHING_TYPE_NONE));
    }

    @Test
    public void requestDisplayModes_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService
                .requestDisplayModes(new Binder(), Display.DEFAULT_DISPLAY, new int[0]));
    }

    @Test
    public void getDozeBrightnessSensorValueToBrightness_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService
                .getDozeBrightnessSensorValueToBrightness(Display.DEFAULT_DISPLAY));
    }

    @Test
    public void getDefaultDozeBrightness_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class, () -> displayManagerBinderService
                .getDefaultDozeBrightness(Display.DEFAULT_DISPLAY));
    }

    @Test
    public void testIncludeDefaultDisplayInTopologySwitch_internalDisplayCanHostDesktops() {
        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                0);

        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            boolean isDesktopModeSupportedOnInternalDisplay(Context context) {
                return true;
            }
        });

        mDisplayManager.systemReady(/* safeMode= */ false);
        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isTrue();
        verify(mMockDisplayTopologyCoordinator, never()).onDisplayRemoved(anyInt());

        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY));
        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isTrue();
        verify(mMockDisplayTopologyCoordinator, never()).onDisplayAdded(any());
    }

    @Test
    public void testIncludeDefaultDisplayInTopologySwitch_addDefaultDisplayWhenEnableSwitch() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);
        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                0);
        DisplayTopology mockTopology = mock(DisplayTopology.class);
        doReturn(true).when(mockTopology).hasMultipleDisplays();
        doReturn(mockTopology).when(mMockDisplayTopologyCoordinator).getTopology();
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        setFieldValue(mDisplayManager, "mDisplayTopologyCoordinator",
                mMockDisplayTopologyCoordinator);
        mDisplayManager.systemReady(/* safeMode= */ false);
        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isFalse();

        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        DisplayInfo defaultDisplayInfo = mDisplayManager.getLogicalDisplayMapper().getDisplayLocked(
                Display.DEFAULT_DISPLAY).getDisplayInfoLocked();
        clearInvocations(mMockDisplayTopologyCoordinator);

        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY));
        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isTrue();
        verify(mMockDisplayTopologyCoordinator).onDisplayAdded(defaultDisplayInfo);
    }

    @Test
    public void testIncludeDefaultDisplayInTopologySwitch_removeDefaultDisplayWhenDisableSwitch() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);
        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                1);

        DisplayTopology mockTopology = mock(DisplayTopology.class);
        doReturn(true).when(mockTopology).hasMultipleDisplays();
        doReturn(mockTopology).when(mMockDisplayTopologyCoordinator).getTopology();

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        setFieldValue(mDisplayManager, "mDisplayTopologyCoordinator",
                mMockDisplayTopologyCoordinator);
        mDisplayManager.systemReady(/* safeMode= */ false);
        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isTrue();

        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                0);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY));
        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isFalse();
        verify(mMockDisplayTopologyCoordinator).onDisplayRemoved(Display.DEFAULT_DISPLAY);
    }

    @Test
    public void testIncludeDefaultDisplayInTopologySwitch_systemReadyUpdatesTopology() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);
        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                0);
        DisplayTopology mockTopology = mock(DisplayTopology.class);
        doReturn(true).when(mockTopology).hasMultipleDisplays();
        doReturn(mockTopology).when(mMockDisplayTopologyCoordinator).getTopology();
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        setFieldValue(mDisplayManager, "mDisplayTopologyCoordinator",
                mMockDisplayTopologyCoordinator);

        // True by default, will be updated when systemReady() is called
        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isTrue();

        mDisplayManager.systemReady(/* safeMode= */ false);

        assertThat(mDisplayManager.shouldIncludeDefaultDisplayInTopology()).isFalse();
        verify(mMockDisplayTopologyCoordinator).onDisplayRemoved(Display.DEFAULT_DISPLAY);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testIncludeDefaultDisplayInTopologySwitch_mirrorBuiltInDisplay() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 1);
        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                0);

        DisplayTopology mockTopology = mock(DisplayTopology.class);
        doReturn(mockTopology).when(mMockDisplayTopologyCoordinator).getTopology();

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        setFieldValue(mDisplayManager, "mDisplayTopologyCoordinator",
                mMockDisplayTopologyCoordinator);
        mDisplayManager.systemReady(/* safeMode= */ false);

        Settings.Secure.putInt(mContext.getContentResolver(), INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY,
                1);
        final ContentObserver observer = mDisplayManager.getSettingsObserver();
        observer.onChange(false, Settings.Secure.getUriFor(INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY));
        verify(mMockDisplayTopologyCoordinator, never()).onDisplayAdded(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_displayAdded_userLocked() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        when(mUserManager.isUserUnlocked(UserHandle.USER_SYSTEM)).thenReturn(false);

        registerDefaultDisplays(mDisplayManager);
        verify(coordinator, never()).loadTopologies();
        verify(coordinator, never()).reloadUserTopologies(anyInt(), anyBoolean());

        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        verify(coordinator).loadTopologies();
        verify(coordinator, never()).reloadUserTopologies(anyInt(), anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_displayAdded_userUnlocked() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        when(mUserManager.isUserUnlocked(UserHandle.USER_SYSTEM)).thenReturn(true);

        registerDefaultDisplays(mDisplayManager);
        verify(coordinator, never()).loadTopologies();
        verify(coordinator, never()).reloadUserTopologies(anyInt(), anyBoolean());

        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        verify(coordinator).loadTopologies();
        verify(coordinator).reloadUserTopologies(UserHandle.USER_SYSTEM,
                /* isUserSwitching= */ false);
    }

    @Test
    @DisableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_displayAdded_flagDisabled() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        when(mUserManager.isUserUnlocked(UserHandle.USER_SYSTEM)).thenReturn(true);

        registerDefaultDisplays(mDisplayManager);
        verify(coordinator, never()).loadTopologies();
        verify(coordinator, never()).reloadUserTopologies(anyInt(), anyBoolean());

        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        verify(coordinator, never()).loadTopologies();
        verify(coordinator, never()).reloadUserTopologies(anyInt(), anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_onUserUnlocked_singleDisplay() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        DisplayTopology topology = mock(DisplayTopology.class);
        when(coordinator.getTopology()).thenReturn(topology);
        when(topology.hasMultipleDisplays()).thenReturn(false);
        SystemService.TargetUser user = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));

        mDisplayManager.onUserUnlocked(user);
        verify(coordinator, never()).reloadUserTopologies(/* userId= */ anyInt(),
                /* isUserSwitching= */ anyBoolean());

        flushHandlers();
        verify(coordinator).reloadUserTopologies(123, /* isUserSwitching= */ true);
    }

    @Test
    @EnableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_onUserUnlocked_multipleDisplays() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        DisplayTopology topology = mock(DisplayTopology.class);
        when(coordinator.getTopology()).thenReturn(topology);
        when(topology.hasMultipleDisplays()).thenReturn(true);
        SystemService.TargetUser user = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));

        mDisplayManager.onUserUnlocked(user);

        verify(coordinator).reloadUserTopologies(123, /* isUserSwitching= */ true);
    }

    @Test
    @DisableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_onUserUnlocked_multipleDisplays_flagDisabled() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        DisplayTopology topology = mock(DisplayTopology.class);
        when(coordinator.getTopology()).thenReturn(topology);
        when(topology.hasMultipleDisplays()).thenReturn(true);
        SystemService.TargetUser user = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));

        mDisplayManager.onUserUnlocked(user);
        verify(coordinator, never()).reloadUserTopologies(/* userId= */ anyInt(),
                /* isUserSwitching= */ anyBoolean());

        flushHandlers();
        verify(coordinator).reloadUserTopologies(123, /* isUserSwitching= */ true);
    }

    @Test
    public void testIncludeDefaultDisplayInTopology_onUserSwitching() {
        Settings.Secure.putInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, 0);
        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY, 0, 123);
        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY, 1, 456);

        DisplayTopology mockTopology = mock(DisplayTopology.class);
        doReturn(true).when(mockTopology).hasMultipleDisplays();
        doReturn(mockTopology).when(mMockDisplayTopologyCoordinator).getTopology();

        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        setFieldValue(mDisplayManager, "mDisplayTopologyCoordinator",
                mMockDisplayTopologyCoordinator);
        mDisplayManager.systemReady(/* safeMode= */ false);

        createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        DisplayInfo defaultDisplayInfo = mDisplayManager.getLogicalDisplayMapper().getDisplayLocked(
                Display.DEFAULT_DISPLAY).getDisplayInfoLocked();
        clearInvocations(mMockDisplayTopologyCoordinator);

        SystemService.TargetUser user1 = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));
        SystemService.TargetUser user2 = new SystemService.TargetUser(
                new UserInfo(456, "user456", /* flags= */ 0));

        mDisplayManager.onUserSwitching(user1, user2);

        verify(mMockDisplayTopologyCoordinator).onDisplayAdded(defaultDisplayInfo);
    }

    @Test
    @EnableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_onUserSwitching_singleDisplay() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        DisplayTopology topology = mock(DisplayTopology.class);
        when(coordinator.getTopology()).thenReturn(topology);
        when(topology.hasMultipleDisplays()).thenReturn(false);
        SystemService.TargetUser user1 = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));
        SystemService.TargetUser user2 = new SystemService.TargetUser(
                new UserInfo(456, "user456", /* flags= */ 0));
        when(mUserManager.isUserUnlockingOrUnlocked(456)).thenReturn(true);

        mDisplayManager.onUserSwitching(user1, user2);
        verify(coordinator, never()).reloadUserTopologies(/* userId= */ anyInt(),
                /* isUserSwitching= */ anyBoolean());

        flushHandlers();
        verify(coordinator).reloadUserTopologies(456, /* isUserSwitching= */ true);
    }

    @Test
    @EnableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_onUserSwitching_multipleDisplays() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        DisplayTopology topology = mock(DisplayTopology.class);
        when(coordinator.getTopology()).thenReturn(topology);
        when(topology.hasMultipleDisplays()).thenReturn(true);
        SystemService.TargetUser user1 = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));
        SystemService.TargetUser user2 = new SystemService.TargetUser(
                new UserInfo(456, "user456", /* flags= */ 0));
        when(mUserManager.isUserUnlockingOrUnlocked(456)).thenReturn(true);

        mDisplayManager.onUserSwitching(user1, user2);

        verify(coordinator).reloadUserTopologies(456, /* isUserSwitching= */ true);
    }

    @Test
    @DisableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_onUserSwitching_multipleDisplays_flagDisabled() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        DisplayTopology topology = mock(DisplayTopology.class);
        when(coordinator.getTopology()).thenReturn(topology);
        when(topology.hasMultipleDisplays()).thenReturn(true);
        SystemService.TargetUser user1 = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));
        SystemService.TargetUser user2 = new SystemService.TargetUser(
                new UserInfo(456, "user456", /* flags= */ 0));
        when(mUserManager.isUserUnlockingOrUnlocked(456)).thenReturn(true);

        mDisplayManager.onUserSwitching(user1, user2);
        verify(coordinator, never()).reloadUserTopologies(/* userId= */ anyInt(),
                /* isUserSwitching= */ anyBoolean());

        flushHandlers();
        verify(coordinator).reloadUserTopologies(456, /* isUserSwitching= */ true);
    }

    @Test
    @EnableFlags(Flags.FLAG_RELOAD_TOPOLOGIES_CURRENT_THREAD)
    public void testReloadTopologies_onUserSwitching_multipleDisplays_userNotUnlocked() {
        DisplayTopologyCoordinator coordinator = mock(DisplayTopologyCoordinator.class);
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            DisplayTopologyCoordinator getDisplayTopologyCoordinator(
                    BooleanSupplier isExtendedDisplayAllowed, IntSupplier defaultPositionProvider,
                    BooleanSupplier shouldIncludeDefaultDisplayInTopology,
                    Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
                    Executor topologyChangeExecutor, SyncRoot syncRoot,
                    Runnable topologySavedCallback,
                    DisplayManagerService.DisplayInfoProvider displayInfoProvider,
                    DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
                return coordinator;
            }
        });
        DisplayTopology topology = mock(DisplayTopology.class);
        when(coordinator.getTopology()).thenReturn(topology);
        when(topology.hasMultipleDisplays()).thenReturn(true);
        SystemService.TargetUser user1 = new SystemService.TargetUser(
                new UserInfo(123, "user123", /* flags= */ 0));
        SystemService.TargetUser user2 = new SystemService.TargetUser(
                new UserInfo(456, "user456", /* flags= */ 0));
        when(mUserManager.isUserUnlockingOrUnlocked(456)).thenReturn(false);

        mDisplayManager.onUserSwitching(user1, user2);

        verify(coordinator, never()).reloadUserTopologies(/* userId= */ anyInt(),
                /* isUserSwitching= */ anyBoolean());
    }

    private void testBrightnessUpdates(Supplier<Float> getBrightnessFunction,
            Consumer<Float> setBrightnessFunction, boolean invalidBrightnessThrowsException) {
        final float invalidBrightness = -0.3f;
        final float invalidBrightness2 = 1.1f;
        final float brightnessOff = -1.0f;
        final float minimumBrightness = 0.0f;
        final float validBrightness = 0.5f;

        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);

        // set and check valid brightness
        flushHandlers();
        setBrightnessFunction.accept(validBrightness);
        flushHandlers();
        assertEquals(validBrightness, getBrightnessFunction.get(), FLOAT_TOLERANCE);

        // set and check invalid brightness
        if (invalidBrightnessThrowsException) {
            assertThrows(IllegalArgumentException.class,
                    () -> setBrightnessFunction.accept(invalidBrightness));
            assertThrows(IllegalArgumentException.class,
                    () -> setBrightnessFunction.accept(invalidBrightness2));
        } else {
            setBrightnessFunction.accept(invalidBrightness);
            flushHandlers();
            assertEquals(PowerManager.BRIGHTNESS_MIN, getBrightnessFunction.get(), FLOAT_TOLERANCE);

            setBrightnessFunction.accept(invalidBrightness2);
            flushHandlers();
            assertEquals(PowerManager.BRIGHTNESS_MAX, getBrightnessFunction.get(), FLOAT_TOLERANCE);
        }

        // reset and check valid brightness
        flushHandlers();
        setBrightnessFunction.accept(validBrightness);
        flushHandlers();
        assertEquals(validBrightness, getBrightnessFunction.get(), FLOAT_TOLERANCE);

        // set and check brightness off - this is a special value used internally and not
        // supported by the setBrightness method
        if (invalidBrightnessThrowsException) {
            assertThrows(IllegalArgumentException.class,
                    () -> setBrightnessFunction.accept(brightnessOff));
        } else {
            setBrightnessFunction.accept(brightnessOff);
            flushHandlers();
            assertEquals(PowerManager.BRIGHTNESS_MIN, getBrightnessFunction.get(), FLOAT_TOLERANCE);
        }

        // reset and check valid brightness
        flushHandlers();
        setBrightnessFunction.accept(validBrightness);
        flushHandlers();
        assertEquals(validBrightness, getBrightnessFunction.get(), FLOAT_TOLERANCE);

        // set and check minimum brightness
        flushHandlers();
        setBrightnessFunction.accept(minimumBrightness);
        flushHandlers();
        assertEquals(PowerManager.BRIGHTNESS_MIN, getBrightnessFunction.get(), FLOAT_TOLERANCE);
    }

    @Test
    public void testGetAndSetBrightness_internalMethods() {
        mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);
        testBrightnessUpdates(
                () -> displayManagerBinderService.getBrightness(Display.DEFAULT_DISPLAY),
                value -> displayManagerBinderService.setBrightness(Display.DEFAULT_DISPLAY,
                        value), /* invalidBrightnessThrowsException= */ false);
    }

    @Test
    @EnableFlags(Flags.FLAG_LAYOUT_PARAMS_BRIGHTNESS_UNIT)
    public void testGetAndSetBrightness_unitRaw() {
        mPermissionEnforcer.grant(WRITE_SETTINGS);
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);
        testBrightnessUpdates(
                () -> displayManagerBinderService.getBrightnessByUnit(Display.DEFAULT_DISPLAY,
                        BRIGHTNESS_UNIT_RAW),
                value -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY,
                        value, BRIGHTNESS_UNIT_RAW), /* invalidBrightnessThrowsException= */ true);
    }

    @Test
    public void testGetAndSetBrightness_unitPercentage() {
        mPermissionEnforcer.grant(WRITE_SETTINGS);
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        // Run DisplayPowerController.updatePowerState, initialize BrightnessInfo
        localService.requestPowerState(Display.DEFAULT_DISPLAY_GROUP,
                new DisplayManagerInternal.DisplayPowerRequest(),
                /* waitForNegativeProximity= */ false);
        flushHandlers();

        float[] percentagesForTesting = {0f, 13f, 39.1f, 54.56f, 80f, 97.31f, 100f};
        for (float percentage : percentagesForTesting) {
            displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, percentage,
                    BRIGHTNESS_UNIT_PERCENTAGE);

            float actualPercentage = displayManagerBinderService.getBrightnessByUnit(
                    Display.DEFAULT_DISPLAY, BRIGHTNESS_UNIT_PERCENTAGE);
            expect.that(actualPercentage).isWithin(FLOAT_TOLERANCE).of(percentage);
        }
    }

    @Test
    public void testGetAndSetBrightness_unitNits() {
        mPermissionEnforcer.grant(WRITE_SETTINGS);
        when(mContext.checkCallingPermission(CONTROL_DISPLAY_BRIGHTNESS)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f}, Display.TYPE_INTERNAL);
        displayDevice.mDisplayDeviceConfig = mMockDisplayDeviceConfig;
        when(mMockDisplayDeviceConfig.isAutoBrightnessAvailable()).thenReturn(true);
        when(mMockDisplayDeviceConfig.getNits()).thenReturn(new float[]{0, 1300});
        when(mMockDisplayDeviceConfig.getBrightness()).thenReturn(new float[]{0, 1});
        when(mMockDisplayDeviceConfig.getAutoBrightnessBrighteningLevelsLux(anyInt(),
                anyInt())).thenReturn(new float[]{0, 1000});
        when(mMockDisplayDeviceConfig.getAutoBrightnessBrighteningLevelsNits()).thenReturn(
                new float[]{100, 500});
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        // Run DisplayPowerController.updatePowerState, initialize BrightnessInfo
        localService.requestPowerState(Display.DEFAULT_DISPLAY_GROUP,
                new DisplayManagerInternal.DisplayPowerRequest(),
                /* waitForNegativeProximity= */ false);
        flushHandlers();

        float[] nitsForTesting = {0f, 200f, 600f, 900f, 1100f, 1300f};
        for (float nits : nitsForTesting) {
            displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, nits,
                    BRIGHTNESS_UNIT_NITS);

            float actualNits = displayManagerBinderService.getBrightnessByUnit(
                    Display.DEFAULT_DISPLAY, BRIGHTNESS_UNIT_NITS);
            expect.that(actualNits).isWithin(FLOAT_TOLERANCE).of(nits);
        }
    }

    @Test
    public void testGetAndSetBrightness_unitNits_deviceDoesNotSupportNits() {
        mPermissionEnforcer.grant(WRITE_SETTINGS);
        when(mContext.checkCallingPermission(CONTROL_DISPLAY_BRIGHTNESS)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        displayDevice.mDisplayDeviceConfig = mMockDisplayDeviceConfig;
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        // Run DisplayPowerController.updatePowerState, initialize BrightnessInfo
        localService.requestPowerState(Display.DEFAULT_DISPLAY_GROUP,
                new DisplayManagerInternal.DisplayPowerRequest(),
                /* waitForNegativeProximity= */ false);
        flushHandlers();

        assertEquals(BrightnessMappingStrategy.INVALID_NITS,
                displayManagerBinderService.getBrightnessByUnit(Display.DEFAULT_DISPLAY,
                        BRIGHTNESS_UNIT_NITS), 0);
        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, 200,
                        BRIGHTNESS_UNIT_NITS));
    }

    @Test
    public void testSetBrightnessByUnit_unitPercentage_invalidValue_shouldThrowException() {
        mPermissionEnforcer.grant(WRITE_SETTINGS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);
        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, -1,
                        BRIGHTNESS_UNIT_PERCENTAGE));
        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, 101,
                        BRIGHTNESS_UNIT_PERCENTAGE));
    }

    @Test
    public void testSetBrightnessByUnit_unitNits_invalidValue_shouldThrowException() {
        mPermissionEnforcer.grant(WRITE_SETTINGS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);
        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, -1,
                        BRIGHTNESS_UNIT_NITS));
    }

    @Test
    @DisableFlags(Flags.FLAG_LAYOUT_PARAMS_BRIGHTNESS_UNIT)
    public void testGetBrightnessByUnit_invalidUnit_shouldThrowException() {
        when(mContext.checkPermission(CONTROL_DISPLAY_BRIGHTNESS, Binder.getCallingPid(),
                Binder.getCallingUid())).thenReturn(PackageManager.PERMISSION_DENIED);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.getBrightnessByUnit(Display.DEFAULT_DISPLAY,
                        /* unit= */ 100));

        // Flag for raw unit disabled
        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.getBrightnessByUnit(Display.DEFAULT_DISPLAY,
                        BRIGHTNESS_UNIT_RAW));

        // Nits require CONTROL_DISPLAY_BRIGHTNESS permission
        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.getBrightnessByUnit(Display.DEFAULT_DISPLAY,
                        BRIGHTNESS_UNIT_NITS));
    }

    @Test
    public void testSetBrightnessByUnit_invalidUnit_shouldThrowException() {
        when(mContext.checkPermission(CONTROL_DISPLAY_BRIGHTNESS, Binder.getCallingPid(),
                Binder.getCallingUid())).thenReturn(PackageManager.PERMISSION_DENIED);
        mPermissionEnforcer.grant(WRITE_SETTINGS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        initDisplayPowerController(localService);

        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY,
                        0.3f, /* unit= */ 100));

        // Nits require CONTROL_DISPLAY_BRIGHTNESS permission
        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, 0.3f,
                        BRIGHTNESS_UNIT_NITS));
    }

    @Test
    public void testSetBrightnessByUnit_withoutPermission_shouldThrowException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        assertThrows(SecurityException.class,
                () -> displayManagerBinderService.setBrightnessByUnit(Display.DEFAULT_DISPLAY, 0.3f,
                        BRIGHTNESS_UNIT_PERCENTAGE));
    }

    @Test
    public void testBrightnessOverrideFromWindowManager() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        Function<SparseIntArray,SparseDoubleArray> overrideFn = (displayIdMap) -> {
            int pid = Binder.getCallingPid();
            int uid = Binder.getCallingUid();
            SparseDoubleArray expectedBrightnessMap = new SparseDoubleArray();
            SparseArray<DisplayManagerInternal.DisplayBrightnessOverrideRequest> overrides =
                    new SparseArray<>();

            int nitsDisplay = displayIdMap.get(BRIGHTNESS_UNIT_NITS);
            overrides.put(nitsDisplay,
                    new DisplayManagerInternal.DisplayBrightnessOverrideRequest(
                            /* brightness= */ 200, "test", BRIGHTNESS_UNIT_NITS, pid, uid));
            expectedBrightnessMap.put(nitsDisplay, 200f);

            int percentageDisplay = displayIdMap.get(BRIGHTNESS_UNIT_PERCENTAGE);
            overrides.put(percentageDisplay,
                    new DisplayManagerInternal.DisplayBrightnessOverrideRequest(
                            /* brightness= */ 23, "test", BRIGHTNESS_UNIT_PERCENTAGE, pid, uid));
            expectedBrightnessMap.put(percentageDisplay, 23f);

            int rawDisplay = displayIdMap.get(BRIGHTNESS_UNIT_RAW);
            overrides.put(rawDisplay,
                    new DisplayManagerInternal.DisplayBrightnessOverrideRequest(
                            /* brightness= */ 0.115f, "test", BRIGHTNESS_UNIT_RAW, pid, uid));
            expectedBrightnessMap.put(rawDisplay, 0.115f);

            localService.setScreenBrightnessOverrideFromWindowManager(overrides);
            return expectedBrightnessMap;
        };
        Consumer<SparseIntArray> resetFn = (displayIdMap) -> {
            localService.setScreenBrightnessOverrideFromWindowManager(new SparseArray<>());
        };

        testDisplayOverrideThenResetBrightnessByUnits(overrideFn, resetFn);
    }

    @Test
    public void testBrightnessOverrideFromWindowManager_invalidValue() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        Function<SparseIntArray,SparseDoubleArray> overrideFn = (displayIdMap) -> {
            int pid = Binder.getCallingPid();
            int uid = Binder.getCallingUid();
            SparseArray<DisplayManagerInternal.DisplayBrightnessOverrideRequest> overrides =
                    new SparseArray<>();
            overrides.put(displayIdMap.get(BRIGHTNESS_UNIT_NITS),
                    new DisplayManagerInternal.DisplayBrightnessOverrideRequest(
                            /* brightness= */ -1, "test", BRIGHTNESS_UNIT_NITS, pid, uid));
            overrides.put(displayIdMap.get(BRIGHTNESS_UNIT_PERCENTAGE),
                    new DisplayManagerInternal.DisplayBrightnessOverrideRequest(
                            /* brightness= */ 101, "test", BRIGHTNESS_UNIT_PERCENTAGE, pid, uid));
            overrides.put(displayIdMap.get(BRIGHTNESS_UNIT_RAW),
                    new DisplayManagerInternal.DisplayBrightnessOverrideRequest(
                            /* brightness= */ 1.1f, "test", BRIGHTNESS_UNIT_RAW, pid, uid));
            localService.setScreenBrightnessOverrideFromWindowManager(overrides);
            return new SparseDoubleArray(); // No expected brightness changes
        };
        Consumer<SparseIntArray> resetFn = (displayIdMap) -> {
            localService.setScreenBrightnessOverrideFromWindowManager(new SparseArray<>());
        };

        testDisplayOverrideThenResetBrightnessByUnits(overrideFn, resetFn);
    }

    @Test
    public void testBrightnessOverrideFromWindowManager_invalidUnit() {
        when(mContext.checkPermission(CONTROL_DISPLAY_BRIGHTNESS, Binder.getCallingPid(),
                Binder.getCallingUid())).thenReturn(PackageManager.PERMISSION_DENIED);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        Function<SparseIntArray,SparseDoubleArray> overrideFn = (displayIdMap) -> {
            int pid = Binder.getCallingPid();
            int uid = Binder.getCallingUid();
            SparseArray<DisplayManagerInternal.DisplayBrightnessOverrideRequest> overrides =
                    new SparseArray<>();
            overrides.put(displayIdMap.get(BRIGHTNESS_UNIT_NITS),
                    new DisplayManagerInternal.DisplayBrightnessOverrideRequest(
                            /* brightness= */ 23, "test", /* brightnessUnit= */ 900, pid, uid));
            localService.setScreenBrightnessOverrideFromWindowManager(overrides);
            return new SparseDoubleArray(); // No expected brightness changes
        };
        Consumer<SparseIntArray> resetFn = (displayIdMap) -> {
            localService.setScreenBrightnessOverrideFromWindowManager(new SparseArray<>());
        };

        testDisplayOverrideThenResetBrightnessByUnits(overrideFn, resetFn);
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testBrightnessRangeOverride() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        IBinder mockBinder = mock(IBinder.class);

        Function<SparseIntArray, SparseDoubleArray> overrideFn = (displayIdMap) -> {
            mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
            SparseDoubleArray expectedBrightnessMap = new SparseDoubleArray();
            int nitsDisplay = displayIdMap.get(BRIGHTNESS_UNIT_NITS);
            displayManagerBinderService.setBrightnessRangeOverride(nitsDisplay,
                    new BrightnessRangeOverrideRequest.Builder(
                            BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                            .setMinBrightness(123f)
                            .setBrightnessUnit(BRIGHTNESS_UNIT_NITS)
                            .build(),
                    mockBinder);
            expectedBrightnessMap.put(nitsDisplay, 123f);

            int percentageDisplay = displayIdMap.get(BRIGHTNESS_UNIT_PERCENTAGE);
            displayManagerBinderService.setBrightnessRangeOverride(percentageDisplay,
                    new BrightnessRangeOverrideRequest.Builder(
                            BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                            .setMinBrightness(35f)
                            .setBrightnessUnit(BRIGHTNESS_UNIT_PERCENTAGE)
                            .build(),
                    mockBinder);
            expectedBrightnessMap.put(percentageDisplay, 35f);

            int rawDisplay = displayIdMap.get(BRIGHTNESS_UNIT_RAW);
            displayManagerBinderService.setBrightnessRangeOverride(rawDisplay,
                    new BrightnessRangeOverrideRequest.Builder(
                            BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                            .setMinBrightness(0.456f)
                            .setBrightnessUnit(BRIGHTNESS_UNIT_RAW)
                            .build(),
                    mockBinder);
            expectedBrightnessMap.put(rawDisplay, 0.456f);
            return expectedBrightnessMap;
        };

        Consumer<SparseIntArray> resetFn = (displayIdMap) -> {
            BrightnessRangeOverrideRequest clearRequest =
                    new BrightnessRangeOverrideRequest.Builder(
                            BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                            .build();
            displayManagerBinderService.setBrightnessRangeOverride(
                    displayIdMap.get(BRIGHTNESS_UNIT_NITS), clearRequest, mockBinder);
            displayManagerBinderService.setBrightnessRangeOverride(
                    displayIdMap.get(BRIGHTNESS_UNIT_PERCENTAGE), clearRequest, mockBinder);
            displayManagerBinderService.setBrightnessRangeOverride(
                    displayIdMap.get(BRIGHTNESS_UNIT_RAW), clearRequest, mockBinder);
        };

        testDisplayOverrideThenResetBrightnessByUnits(overrideFn, resetFn);
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testBrightnessRangeOverride_binderDied_clearsAllOverrides() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        IBinder mockBinder = mock(IBinder.class);

        Function<SparseIntArray, SparseDoubleArray> overrideFn = (displayIdMap) -> {
            mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
            SparseDoubleArray expectedBrightnessMap = new SparseDoubleArray();
            int nitsDisplay = displayIdMap.get(BRIGHTNESS_UNIT_NITS);
            displayManagerBinderService.setBrightnessRangeOverride(nitsDisplay,
                    new BrightnessRangeOverrideRequest.Builder(
                            BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                            .setMinBrightness(123f)
                            .setBrightnessUnit(BRIGHTNESS_UNIT_NITS)
                            .build(),
                    mockBinder);
            expectedBrightnessMap.put(nitsDisplay, 123f);

            int percentageDisplay = displayIdMap.get(BRIGHTNESS_UNIT_PERCENTAGE);
            displayManagerBinderService.setBrightnessRangeOverride(percentageDisplay,
                    new BrightnessRangeOverrideRequest.Builder(
                            BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                            .setMinBrightness(35f)
                            .setBrightnessUnit(BRIGHTNESS_UNIT_PERCENTAGE)
                            .build(),
                    mockBinder);
            expectedBrightnessMap.put(percentageDisplay, 35f);

            int rawDisplay = displayIdMap.get(BRIGHTNESS_UNIT_RAW);
            displayManagerBinderService.setBrightnessRangeOverride(rawDisplay,
                    new BrightnessRangeOverrideRequest.Builder(
                            BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                            .setMinBrightness(0.456f)
                            .setBrightnessUnit(BRIGHTNESS_UNIT_RAW)
                            .build(),
                    mockBinder);
            expectedBrightnessMap.put(rawDisplay, 0.456f);
            return expectedBrightnessMap;
        };

        Consumer<SparseIntArray> resetFn = (displayIdMap) -> {
            try {
                ArgumentCaptor<IBinder.DeathRecipient> deathRecipientCaptor =
                        ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
                verify(mockBinder, times(3)).linkToDeath(deathRecipientCaptor.capture(), anyInt());
                deathRecipientCaptor.getAllValues().forEach(IBinder.DeathRecipient::binderDied);
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
        };

        testDisplayOverrideThenResetBrightnessByUnits(overrideFn, resetFn);
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testBrightnessRangeOverride_invalidValue_throwsException() {
        mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        initDisplayPowerController(localService);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        BrightnessRangeOverrideRequest.Builder requestBuilder =
                new BrightnessRangeOverrideRequest.Builder(
                        BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION);
        IBinder mockBinder = mock(IBinder.class);

        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessRangeOverride(
                        Display.DEFAULT_DISPLAY,
                        requestBuilder.setMinBrightness(-2).build(),
                        mockBinder));

        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessRangeOverride(
                        Display.DEFAULT_DISPLAY,
                        requestBuilder
                                .setMinBrightness(0)
                                .setMaxBrightness(101)
                                .setBrightnessUnit(BRIGHTNESS_UNIT_PERCENTAGE)
                                .build(),
                        mockBinder));

        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessRangeOverride(
                        Display.DEFAULT_DISPLAY,
                        requestBuilder
                                .setMinBrightness(50)
                                .setMaxBrightness(40)
                                .setBrightnessUnit(BRIGHTNESS_UNIT_PERCENTAGE)
                                .build(),
                        mockBinder));
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testBrightnessRangeOverride_invalidUnit_throwsException() {
        mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        initDisplayPowerController(localService);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        IBinder mockBinder = mock(IBinder.class);

        assertThrows(IllegalArgumentException.class,
                () -> displayManagerBinderService.setBrightnessRangeOverride(
                        Display.DEFAULT_DISPLAY,
                        new BrightnessRangeOverrideRequest.Builder(
                                BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                                .setMinBrightness(0)
                                .setBrightnessUnit(100) // Invalid unit
                                .build(),
                        mockBinder));
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testBrightnessRangeOverride_withoutPermission_throwsException() {
        mPermissionEnforcer.revoke(CONTROL_DISPLAY_BRIGHTNESS);
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.windowManagerAndInputReady();
        mDisplayManager.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        initDisplayPowerController(localService);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        IBinder mockBinder = mock(IBinder.class);

        assertThrows(SecurityException.class,
                () -> displayManagerBinderService.setBrightnessRangeOverride(
                        Display.DEFAULT_DISPLAY,
                        new BrightnessRangeOverrideRequest.Builder(
                                BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION)
                                .build(),
                        mockBinder));
    }

    private void testDisplayOverrideThenResetBrightnessByUnits(
            Function<SparseIntArray, SparseDoubleArray> overrideBrightnessFn,
            Consumer<SparseIntArray> resetBrightnessFn) {
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        SparseIntArray displayIdMap = new SparseIntArray();

        // 1st display - unit nits
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f}, Display.TYPE_INTERNAL);
        displayDevice.mDisplayDeviceConfig = mMockDisplayDeviceConfig;
        when(mMockDisplayDeviceConfig.isAutoBrightnessAvailable()).thenReturn(true);
        when(mMockDisplayDeviceConfig.getNits()).thenReturn(new float[]{0, 1300});
        when(mMockDisplayDeviceConfig.getBrightness()).thenReturn(new float[]{0, 1});
        when(mMockDisplayDeviceConfig.getAutoBrightnessBrighteningLevelsLux(anyInt(),
                anyInt())).thenReturn(new float[]{0, 1000});
        when(mMockDisplayDeviceConfig.getAutoBrightnessBrighteningLevelsNits()).thenReturn(
                new float[]{100, 500});
        int nitsDisplayId = getDisplayIdForDisplayDevice(mDisplayManager,
                displayManagerBinderService, displayDevice);
        displayIdMap.put(BRIGHTNESS_UNIT_NITS, nitsDisplayId);

        // 2nd display - unit percentage
        FakeDisplayDevice displayDevice2 = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        int percentageDisplayId = getDisplayIdForDisplayDevice(mDisplayManager,
                displayManagerBinderService, displayDevice2);
        displayIdMap.put(BRIGHTNESS_UNIT_PERCENTAGE, percentageDisplayId);

        // 3rd display - unit raw
        FakeDisplayDevice displayDevice3 = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        int rawDisplayId = getDisplayIdForDisplayDevice(mDisplayManager,
                displayManagerBinderService, displayDevice3);
        displayIdMap.put(BRIGHTNESS_UNIT_RAW, rawDisplayId);

        // Initialize DPCs
        initDisplayPowerController(localService);
        DisplayManagerInternal.DisplayPowerRequest dpr =
                new DisplayManagerInternal.DisplayPowerRequest();
        localService.requestPowerState(nitsDisplayId, dpr,
                /* waitForNegativeProximity= */ false);
        localService.requestPowerState(percentageDisplayId, dpr,
                /* waitForNegativeProximity= */ false);
        localService.requestPowerState(rawDisplayId, dpr, /* waitForNegativeProximity= */ false);

        // Set initial brightness to 0.
        mPermissionEnforcer.grant(CONTROL_DISPLAY_BRIGHTNESS);
        float defaultBrightness = 0;
        displayManagerBinderService.setBrightness(nitsDisplayId, defaultBrightness);
        displayManagerBinderService.setBrightness(percentageDisplayId, defaultBrightness);
        displayManagerBinderService.setBrightness(rawDisplayId, defaultBrightness);
        mPermissionEnforcer.revoke(CONTROL_DISPLAY_BRIGHTNESS);
        flushHandlers();
        expect.that(mDisplayManager.getCurrentScreenBrightness(nitsDisplayId)).isWithin(
                FLOAT_TOLERANCE).of(defaultBrightness);
        expect.that(mDisplayManager.getCurrentScreenBrightness(percentageDisplayId)).isWithin(
                FLOAT_TOLERANCE).of(defaultBrightness);
        expect.that(mDisplayManager.getCurrentScreenBrightness(rawDisplayId)).isWithin(
                FLOAT_TOLERANCE).of(defaultBrightness);

        // Override
        SparseDoubleArray expectedBrightnessMap = overrideBrightnessFn.apply(displayIdMap);
        flushHandlers();

        expect.that(mDisplayManager.getCurrentScreenBrightness(nitsDisplayId)).isWithin(
                FLOAT_TOLERANCE).of((float) expectedBrightnessMap.get(nitsDisplayId) / 1300);
        expect.that(mDisplayManager.getCurrentScreenBrightness(percentageDisplayId)).isWithin(
                FLOAT_TOLERANCE).of(BrightnessUtils.convertGammaToLinear(
                (float) expectedBrightnessMap.get(percentageDisplayId) / 100));
        expect.that(mDisplayManager.getCurrentScreenBrightness(rawDisplayId)).isWithin(
                FLOAT_TOLERANCE).of((float) expectedBrightnessMap.get(rawDisplayId));

        // Clear overrides
        resetBrightnessFn.accept(displayIdMap);
        flushHandlers();

        expect.that(mDisplayManager.getCurrentScreenBrightness(nitsDisplayId)).isWithin(
                FLOAT_TOLERANCE).of(defaultBrightness);
        expect.that(mDisplayManager.getCurrentScreenBrightness(percentageDisplayId)).isWithin(
                FLOAT_TOLERANCE).of(defaultBrightness);
        expect.that(mDisplayManager.getCurrentScreenBrightness(rawDisplayId)).isWithin(
                FLOAT_TOLERANCE).of(defaultBrightness);
    }

    @Test
    public void testAddEvent_mergeSimpleEvents() {
        // Add two different, simple, mergeable events for the same display.
        int addedMask1 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED);
        int addedMask2 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED);

        assertEquals("First call should add the full event mask",
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED, addedMask1);
        assertEquals("Second call should only report the newly added event",
                DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED, addedMask2);

        ArrayList<DisplayManagerService.CallbackRecord.Event> pendingEvents =
                mCallbackRecord.mPendingDisplayEvents;
        assertNotNull(pendingEvents);
        assertEquals("Two simple events should be merged", 1, pendingEvents.size());

        int expectedMask = DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED
                | DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED;
        assertEquals(expectedMask, ((PendingDisplayEvent)  pendingEvents.get(0)).eventMask());
    }

    @Test
    public void testAddEvent_noMergeForDifferentDisplays() {
        // Add events for two different displays.
        int addedMask1 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED);
        int addedMask2 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_2,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED);

        assertEquals("First event should be fully added",
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED, addedMask1);
        assertEquals("Second event for a different display should be fully added",
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED, addedMask2);

        ArrayList<DisplayManagerService.CallbackRecord.Event> pendingEvents =
                mCallbackRecord.mPendingDisplayEvents;
        assertNotNull(pendingEvents);
        assertEquals("Events for different displays should not be merged", 2,
                pendingEvents.size());
    }

    @Test
    public void testAddEvent_mergeWithInterleavedEvents() {
        // Add events for Display 1, then Display 2, then Display 1 again.
        int addedMask1 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED);
        int addedMask2 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_2,
                DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED);
        int addedMask3 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED);

        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED, addedMask1);
        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED, addedMask2);
        assertEquals("Third event should merge and report only the new event type",
                DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED, addedMask3);

        ArrayList<DisplayManagerService.CallbackRecord.Event> pendingEvents =
                mCallbackRecord.mPendingDisplayEvents;
        assertNotNull(pendingEvents);
        assertEquals("Interleaved events for the same display should be merged", 2,
                pendingEvents.size());

        // The first event for DISPLAY_ID_1 should be updated in place.
        int expectedMask = DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED
                | DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;
        assertEquals(DISPLAY_ID_1, ((PendingDisplayEvent) pendingEvents.get(0)).displayId());
        assertEquals(expectedMask, ((PendingDisplayEvent) pendingEvents.get(0)).eventMask());
        assertEquals(DISPLAY_ID_2, ((PendingDisplayEvent) pendingEvents.get(1)).displayId());
    }

    @Test
    public void testAddEvent_noMergeForCriticalEvents() {
        // Add two different, non-mergeable events.
        int addedMask1 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_ADDED);
        int addedMask2 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_REMOVED);

        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_ADDED, addedMask1);
        assertEquals("A new critical event should not merge and return its full mask",
                DisplayManagerGlobal.EVENT_DISPLAY_REMOVED, addedMask2);

        ArrayList<DisplayManagerService.CallbackRecord.Event> pendingEvents =
                mCallbackRecord.mPendingDisplayEvents;
        assertNotNull(pendingEvents);
        assertEquals("Critical (non-mergeable) events should not be merged", 2,
                pendingEvents.size());
        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_ADDED,
                ((PendingDisplayEvent) pendingEvents.get(0)).eventMask());
        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_REMOVED,
                ((PendingDisplayEvent) pendingEvents.get(1)).eventMask());
    }

    @Test
    public void testAddEvent_mergeSimpleIntoCritical_criticalBeforeSimple() {
        // Add a simple event after a critical one.
        int addedMask1 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_ADDED);
        int addedMask2 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED);

        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_ADDED, addedMask1);
        assertEquals("Simple event should merge and report itself as newly added",
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED, addedMask2);

        ArrayList<DisplayManagerService.CallbackRecord.Event> pendingEvents =
                mCallbackRecord.mPendingDisplayEvents;
        assertNotNull(pendingEvents);
        assertEquals("A simple event should merge into a preceding critical event", 1,
                pendingEvents.size());

        int expectedMask = DisplayManagerGlobal.EVENT_DISPLAY_ADDED
                | DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED;
        assertEquals(expectedMask, ((PendingDisplayEvent) pendingEvents.get(0)).eventMask());
    }

    @Test
    public void testAddEvent_noMergeCriticalIntoSimple_simpleBeforeCritical() {
        // Add a critical event after a simple one.
        int addedMask1 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED);
        int addedMask2 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED
                | DisplayManagerGlobal.EVENT_DISPLAY_REMOVED);

        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED, addedMask1);
        assertEquals("EVENT_DISPLAY_BASIC_CHANGED should be merged",
                DisplayManagerGlobal.EVENT_DISPLAY_REMOVED, addedMask2);

        ArrayList<DisplayManagerService.CallbackRecord.Event> pendingEvents =
                mCallbackRecord.mPendingDisplayEvents;
        assertNotNull(pendingEvents);
        assertEquals("A critical event should merge into a preceding simple event", 1,
                pendingEvents.size());

        int expectedMask = DisplayManagerGlobal.EVENT_DISPLAY_REMOVED
                | DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED;
        assertEquals(expectedMask, ((PendingDisplayEvent) pendingEvents.get(0)).eventMask());
    }

    @Test
    public void testAddEvent_mergeMultipleCombinedMasks() {
        // Add two events, both with combined masks of simple events.
        int addedMask1 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED
                        | DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED);
        int addedMask2 = mCallbackRecord.addDisplayEvents(DISPLAY_ID_1,
                DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED
                        | DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED);

        assertEquals(DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED
                | DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED, addedMask1);
        assertEquals("Should only report the truly new event type",
                DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED, addedMask2);

        ArrayList<DisplayManagerService.CallbackRecord.Event> pendingEvents =
                mCallbackRecord.mPendingDisplayEvents;
        assertNotNull(pendingEvents);
        assertEquals("Two combined masks of simple events should merge", 1,
                pendingEvents.size());

        int expectedMask = DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED
                | DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED
                | DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;
        assertEquals(expectedMask, ((PendingDisplayEvent) pendingEvents.get(0)).eventMask());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void onSystemReady_mirrorSettingDisabled_desktopCanNotBeEntered_enablesSetting()
            throws Exception {
        setMirrorBuiltInDisplaySettingEnabled(false);
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ false);

        mDisplayManager.systemReady(/* safeMode= */ false);

        assertThat(isMirrorBuiltInDisplaySettingEnabled()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void onSystemReady_mirrorSettingDisabled_desktopCanBeEntered_keepsSetting()
            throws Exception {
        setMirrorBuiltInDisplaySettingEnabled(false);
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ true);

        mDisplayManager.systemReady(/* safeMode= */ false);

        assertThat(isMirrorBuiltInDisplaySettingEnabled()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void onSystemReady_mirrorSettingEnabled_desktopCanBeEntered_keepsSetting()
            throws Exception {
        setMirrorBuiltInDisplaySettingEnabled(true);
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ true);

        mDisplayManager.systemReady(/* safeMode= */ false);

        assertThat(isMirrorBuiltInDisplaySettingEnabled()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void onSystemReady_mirrorSettingEnabled_desktopCantBeEntered_keepsSetting()
            throws Exception {
        setMirrorBuiltInDisplaySettingEnabled(true);
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ false);

        mDisplayManager.systemReady(/* safeMode= */ false);

        assertThat(isMirrorBuiltInDisplaySettingEnabled()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void onSettingsChanged_mirrorSettingDisabled_desktopCanNotBeEntered_enablesSetting()
            throws Exception {
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ false);
        mDisplayManager.systemReady(/* safeMode= */ false);

        setMirrorBuiltInDisplaySettingEnabled(false);

        assertThat(isMirrorBuiltInDisplaySettingEnabled()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void onSettingsChanged_mirrorSettingDisabled_desktopCanBeEntered_keepsSetting()
            throws Exception {
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ true);
        mDisplayManager.systemReady(/* safeMode= */ false);

        setMirrorBuiltInDisplaySettingEnabled(false);

        assertThat(isMirrorBuiltInDisplaySettingEnabled()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void connectionPreference_desktopCanBeEntered_preferenceIsDesktop_keepsPreference() {
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ true);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        String displayUniqueId = createFakeDisplayDevice(mDisplayManager).getUniqueId();

        localService.setConnectionPreference(
                displayUniqueId, EXTERNAL_DISPLAY_CONNECTION_PREFERENCE_DESKTOP);

        assertThat(localService.getConnectionPreference(displayUniqueId))
                .isEqualTo(EXTERNAL_DISPLAY_CONNECTION_PREFERENCE_DESKTOP);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void connectionPreference_desktopCantBeEntered_preferenceIsDesktop_resetsPreference() {
        mDisplayManager = createDisplayManagerService(/* canEnterDesktopMode= */ false);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();
        String displayUniqueId = createFakeDisplayDevice(mDisplayManager).getUniqueId();

        localService.setConnectionPreference(
                displayUniqueId, EXTERNAL_DISPLAY_CONNECTION_PREFERENCE_DESKTOP);

        assertThat(localService.getConnectionPreference(displayUniqueId))
                .isEqualTo(DisplayManager.EXTERNAL_DISPLAY_CONNECTION_PREFERENCE_ASK);
    }

    @Test
    public void testDisplayEvent_noAccessToDisplay() {
        mDisplayManager = new DisplayManagerService(mContext, new BasicInjector() {
            @Override
            boolean doesCallingUidHaveAccessToDisplay(int uid, DisplayInfo info) {
                return false;
            }
        });
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();
        LogicalDisplayMapper logicalDisplayMapper = mDisplayManager.getLogicalDisplayMapper();
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback();
        bs.registerCallbackWithEventMask(callback, STANDARD_AND_CONNECTION_DISPLAY_EVENTS);

        // Connected should not be sent
        callback.expectsEvent(EVENT_DISPLAY_CONNECTED);
        FakeDisplayDevice displayDevice =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        flushHandlers();
        callback.waitForNonExpectedEvent();

        // Added should not be sent
        callback.expectsEvent(EVENT_DISPLAY_ADDED);
        LogicalDisplay display =
                logicalDisplayMapper.getDisplayLocked(displayDevice, /* includeDisabled= */ true);
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ true);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForNonExpectedEvent();

        // Added should not be sent
        callback.expectsEvent(EVENT_DISPLAY_BASIC_CHANGED);
        int myUid = Process.myUid();
        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(myUid, 30f),
                });
        flushHandlers();
        callback.waitForNonExpectedEvent();

        // Removed should be sent
        callback.expectsEvent(EVENT_DISPLAY_REMOVED);
        logicalDisplayMapper.setEnabledLocked(display, /* isEnabled= */ false);
        logicalDisplayMapper.updateLogicalDisplays();
        flushHandlers();
        callback.waitForExpectedEvent();
        callback.clear();

        // Disconnected should be sent
        callback.expectsEvent(EVENT_DISPLAY_DISCONNECTED);
        mDisplayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_REMOVED);
        flushHandlers();
        callback.waitForExpectedEvent();
    }

    private DisplayManagerService createDisplayManagerService(boolean canEnterDesktopMode) {
        return new DisplayManagerService(
                mContext,
                new BasicInjector() {
                    @Override
                    boolean canEnterDesktopMode(Context context) {
                        return canEnterDesktopMode;
                    }
                });
    }

    private void setMirrorBuiltInDisplaySettingEnabled(boolean enabled) {
        Settings.Secure.putInt(
                mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY, enabled ? 1 : 0);

        if (mDisplayManager != null) {
            mDisplayManager
                    .getSettingsObserver()
                    .onChange(
                            /* selfChange= */ false,
                            Settings.Secure.getUriFor(MIRROR_BUILT_IN_DISPLAY));
        }
    }

    private boolean isMirrorBuiltInDisplaySettingEnabled() throws SettingNotFoundException {
        return Settings.Secure.getInt(mContext.getContentResolver(), MIRROR_BUILT_IN_DISPLAY) != 0;
    }

    private void initDisplayPowerController(DisplayManagerInternal localService) {
        localService.initPowerManagement(new DisplayManagerInternal.DisplayPowerCallbacks() {
            @Override
            public void onStateChanged() {

            }

            @Override
            public void onProximityPositive() {

            }

            @Override
            public void onProximityNegative() {

            }

            @Override
            public void onDisplayStateChange(boolean allInactive, boolean allOff) {

            }

            @Override
            public void acquireSuspendBlocker(String id) {

            }

            @Override
            public void releaseSuspendBlocker(String id) {

            }
        }, new Handler(Looper.getMainLooper()), mSensorManager);
    }

    private void testDisplayInfoFrameRateOverrideModeCompat(boolean compatChangeEnabled) {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f, 30f, 20f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        DisplayInfo displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(60f, displayInfo.getRefreshRate(), 0.01f);

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(
                                Process.myUid(), 20f),
                        new DisplayEventReceiver.FrameRateOverride(
                                Process.myUid() + 1, 30f)
                });
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(20f, displayInfo.getRefreshRate(), 0.01f);
        Display.Mode expectedMode;
        if (compatChangeEnabled) {
            expectedMode = new Display.Mode(1, 100, 200, 60f);
        } else {
            expectedMode = new Display.Mode(255, 100, 200, 20f);
        }
        assertEquals(expectedMode, displayInfo.getMode());
    }

    private void testDisplayInfoRenderFrameRateModeCompat(boolean compatChangeEnabled)  {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f, 30f, 20f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        DisplayInfo displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(60f, displayInfo.getRefreshRate(), 0.01f);

        updateRenderFrameRate(mDisplayManager, displayDevice, 20f);
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(20f, displayInfo.getRefreshRate(), 0.01f);
        Display.Mode expectedMode;
        if (compatChangeEnabled) {
            expectedMode = new Display.Mode(1, 100, 200, 60f);
        } else {
            expectedMode = new Display.Mode(255, 100, 200, 20f);
        }
        assertEquals(expectedMode, displayInfo.getMode());
    }

    private void testDisplayInfoNonNativeFrameRateOverrideMode(boolean compatChangeEnabled) {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        mDisplayManager.onBootPhase(SystemService.PHASE_WAIT_FOR_DEFAULT_DISPLAY);

        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager,
                new float[]{60f});
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager, displayManagerBinderService,
                displayDevice);
        DisplayInfo displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        assertEquals(60f, displayInfo.getRefreshRate(), 0.01f);

        updateFrameRateOverride(mDisplayManager, displayDevice,
                new DisplayEventReceiver.FrameRateOverride[]{
                        new DisplayEventReceiver.FrameRateOverride(
                                Process.myUid(), 20f)
                });
        displayInfo = displayManagerBinderService.getDisplayInfo(displayId);
        Display.Mode expectedMode;
        if (compatChangeEnabled) {
            expectedMode = new Display.Mode(1, 100, 200, 60f);
        } else {
            expectedMode = new Display.Mode(255, 100, 200, 20f);
        }
        assertEquals(expectedMode, displayInfo.getMode());
    }

    private void performTraversalInternal(DisplayManagerService displayManager) {
        displayManager.performTraversalInternal(mock(SurfaceControl.Transaction.class),
                new SparseArray<>());
    }

    private int getDisplayIdForDisplayDevice(
            DisplayManagerService displayManager,
            DisplayManagerService.BinderService displayManagerBinderService,
            FakeDisplayDevice displayDevice) {

        final int[] displayIds = displayManagerBinderService.getDisplayIds(
                /* includeDisabled= */ true);
        assertTrue(displayIds.length > 0);
        int displayId = Display.INVALID_DISPLAY;
        for (int i = 0; i < displayIds.length; i++) {
            DisplayDeviceInfo ddi = displayManager.getDisplayDeviceInfoInternal(displayIds[i]);
            if (displayDevice.getDisplayDeviceInfoLocked().equals(ddi)) {
                displayId = displayIds[i];
                break;
            }
        }
        assertFalse(displayId == Display.INVALID_DISPLAY);
        return displayId;
    }

    private void updateDisplayDeviceInfo(DisplayManagerService displayManager,
            FakeDisplayDevice displayDevice,
            DisplayDeviceInfo displayDeviceInfo) {
        displayDevice.setDisplayDeviceInfo(displayDeviceInfo);
        displayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_CHANGED);
        flushHandlers();
    }

    private void updateFrameRateOverride(DisplayManagerService displayManager,
            FakeDisplayDevice displayDevice,
            DisplayEventReceiver.FrameRateOverride[] frameRateOverrides) {
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.copyFrom(displayDevice.getDisplayDeviceInfoLocked());
        displayDeviceInfo.frameRateOverrides = frameRateOverrides;
        updateDisplayDeviceInfo(displayManager, displayDevice, displayDeviceInfo);
    }

    private void updateRenderFrameRate(DisplayManagerService displayManager,
            FakeDisplayDevice displayDevice,
            float renderFrameRate) {
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.copyFrom(displayDevice.getDisplayDeviceInfoLocked());
        displayDeviceInfo.renderFrameRate = renderFrameRate;
        updateDisplayDeviceInfo(displayManager, displayDevice, displayDeviceInfo);
    }

    private void updateModeId(DisplayManagerService displayManager,
            FakeDisplayDevice displayDevice,
            int modeId) {
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.copyFrom(displayDevice.getDisplayDeviceInfoLocked());
        displayDeviceInfo.modeId = modeId;
        if (modeId > 0 && modeId <= displayDeviceInfo.supportedModes.length) {
            displayDeviceInfo.renderFrameRate =
                displayDeviceInfo.supportedModes[modeId - 1].getRefreshRate();
        }
        updateDisplayDeviceInfo(displayManager, displayDevice, displayDeviceInfo);
    }

    private IDisplayManagerCallback registerDisplayChangeCallback(
            DisplayManagerService displayManager) {
        IDisplayManagerCallback displayChangesCallback = mock(IDisplayManagerCallback.class);
        when(displayChangesCallback.asBinder()).thenReturn(new Binder());
        DisplayManagerService.BinderService binderService = displayManager.new BinderService();
        binderService.registerCallback(displayChangesCallback);
        return displayChangesCallback;
    }

    private FakeDisplayManagerCallback registerDisplayListenerCallback(
            DisplayManagerService displayManager,
            DisplayManagerService.BinderService displayManagerBinderService,
            FakeDisplayDevice displayDevice) {
        return registerDisplayListenerCallback(displayManager, displayManagerBinderService,
                displayDevice, STANDARD_DISPLAY_EVENTS);
    }

    private FakeDisplayManagerCallback registerDisplayListenerCallback(
            DisplayManagerService displayManager,
            DisplayManagerService.BinderService displayManagerBinderService,
            FakeDisplayDevice displayDevice,
            long displayEventsMask) {
        // Find the display id of the added FakeDisplayDevice
        int displayId = getDisplayIdForDisplayDevice(displayManager, displayManagerBinderService,
                displayDevice);

        flushHandlers();

        // register display listener callback
        FakeDisplayManagerCallback callback = new FakeDisplayManagerCallback(displayId);
        displayManagerBinderService.registerCallbackWithEventMask(
                callback, displayEventsMask);
        return callback;
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager,
            Display.Mode[] modes) {
        return createFakeDisplayDevice(displayManager, modes, Display.TYPE_INTERNAL, "");
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager,
            Display.Mode[] modes, int type, String uniqueId) {
        FakeDisplayDevice displayDevice = new FakeDisplayDevice(uniqueId);
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.supportedModes = modes;
        displayDeviceInfo.modeId = 101;
        displayDeviceInfo.type = type;
        displayDeviceInfo.renderFrameRate = displayDeviceInfo.supportedModes[0].getRefreshRate();
        displayDeviceInfo.width = displayDeviceInfo.supportedModes[0].getPhysicalWidth();
        displayDeviceInfo.height = displayDeviceInfo.supportedModes[0].getPhysicalHeight();
        final Rect zeroRect = new Rect();
        displayDeviceInfo.displayCutout = new DisplayCutout(
                Insets.of(0, 10, 0, 0),
                zeroRect, new Rect(0, 0, 10, 10), zeroRect, zeroRect);
        displayDeviceInfo.flags = DisplayDeviceInfo.FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY;
        displayDeviceInfo.address = createTestDisplayAddress();
        displayDevice.setDisplayDeviceInfo(displayDeviceInfo);
        displayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);
        flushHandlers();
        return displayDevice;
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager,
                                                      float[] refreshRates) {
        return createFakeDisplayDevice(displayManager, refreshRates, Display.TYPE_UNKNOWN);
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager,
                                                      float[] refreshRates,
                                                      float[] vsyncRates) {
        return createFakeDisplayDevice(displayManager, refreshRates, vsyncRates,
                Display.TYPE_UNKNOWN);
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager) {
        return createFakeDisplayDevice(
                displayManager, /* refreshRates= */ new float[] {60f}, Display.TYPE_EXTERNAL);
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager,
            float[] refreshRates,
            int displayType) {
        return createFakeDisplayDevice(displayManager, refreshRates, refreshRates, displayType);
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager,
                                                      float[] refreshRates,
                                                      float[] vsyncRates,
                                                      int displayType) {
        return createFakeDisplayDevice(displayManager, refreshRates, vsyncRates, displayType, null);
    }

    private FakeDisplayDevice createFakeDisplayDevice(DisplayManagerService displayManager,
                                                      float[] refreshRates,
                                                      float[] vsyncRates,
                                                      int displayType,
                                                      FakeDisplayManagerCallback callback) {
        String uniqueId = "uniqueId" + mUniqueIdCount++;
        FakeDisplayDevice displayDevice = new FakeDisplayDevice(uniqueId);
        displayDevice.setCallback(callback);
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        int width = 100;
        int height = 200;
        displayDeviceInfo.supportedModes = new Display.Mode[refreshRates.length];
        for (int i = 0; i < refreshRates.length; i++) {
            displayDeviceInfo.supportedModes[i] =
                    new Display.Mode(i + 1, width, height, refreshRates[i], vsyncRates[i],
                            new float[0], new int[0]);
        }
        displayDeviceInfo.name = "" + displayType;
        displayDeviceInfo.uniqueId = uniqueId;
        displayDeviceInfo.modeId = 1;
        displayDeviceInfo.type = displayType;
        displayDeviceInfo.renderFrameRate = displayDeviceInfo.supportedModes[0].getRefreshRate();
        displayDeviceInfo.width = width;
        displayDeviceInfo.height = height;
        final Rect zeroRect = new Rect();
        displayDeviceInfo.displayCutout = new DisplayCutout(
                Insets.of(0, 10, 0, 0),
                zeroRect, new Rect(0, 0, 10, 10), zeroRect, zeroRect);
        displayDeviceInfo.flags = DisplayDeviceInfo.FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY;
        if (displayType == Display.TYPE_EXTERNAL) {
            displayDeviceInfo.flags |= DisplayDeviceInfo.FLAG_OWN_DISPLAY_GROUP
                    | DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH;
        }
        displayDeviceInfo.address = createTestDisplayAddress();
        displayDevice.setDisplayDeviceInfo(displayDeviceInfo);

        displayManager.getDisplayDeviceRepository()
                .onDisplayDeviceEvent(displayDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);
        flushHandlers();
        return displayDevice;
    }

    private void registerDefaultDisplays(DisplayManagerService displayManager) {
        Handler handler = displayManager.getDisplayHandler();
        // Would prefer to call displayManager.onStart() directly here but it performs binderService
        // registration which triggers security exceptions when running from a test.
        handler.sendEmptyMessage(MSG_REGISTER_DEFAULT_DISPLAY_ADAPTERS);
        flushHandlers();
    }

    private void registerAdditionalDisplays(DisplayManagerService displayManager) {
        Handler handler = displayManager.getDisplayHandler();
        // Would prefer to call displayManager.onStart() directly here but it performs binderService
        // registration which triggers security exceptions when running from a test.
        handler.sendEmptyMessage(MSG_REGISTER_ADDITIONAL_DISPLAY_ADAPTERS);
        flushHandlers();
    }

    private void flushHandlers() {
        com.android.server.testutils.TestUtils.flushLoopers(
                mLooperManagers.toArray(new TestLooperManager[0]));
    }

    private void resetConfigToIgnoreSensorManager() {
        doReturn(new int[]{-1}).when(mResources).getIntArray(R.array
                .config_ambientThresholdsOfPeakRefreshRate);
        doReturn(new int[]{-1}).when(mResources).getIntArray(R.array
                .config_brightnessThresholdsOfPeakRefreshRate);
        doReturn(new int[]{-1}).when(mResources).getIntArray(R.array
                .config_highDisplayBrightnessThresholdsOfFixedRefreshRate);
        doReturn(new int[]{-1}).when(mResources).getIntArray(R.array
                .config_highAmbientBrightnessThresholdsOfFixedRefreshRate);
    }

    private void manageDisplaysPermission(boolean granted) {
        if (granted) {
            doNothing().when(mContext).enforceCallingOrSelfPermission(eq(MANAGE_DISPLAYS), any());
            mPermissionEnforcer.grant(MANAGE_DISPLAYS);
        } else {
            doThrow(new SecurityException("MANAGE_DISPLAYS permission denied")).when(mContext)
                    .enforceCallingOrSelfPermission(eq(MANAGE_DISPLAYS), any());
            mPermissionEnforcer.revoke(MANAGE_DISPLAYS);
        }
    }

    private DisplayTopology initDisplayTopology(DisplayManagerService displayManager,
            DisplayManagerService.BinderService displayManagerBinderService,
            DisplayManagerInternal localService, FakeDisplayManagerCallback callback,
            boolean shouldEmitTopologyChangeEvent) {
        Settings.Global.putInt(mContext.getContentResolver(),
                DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS, 1);
        callback.expectsEvent(TOPOLOGY_CHANGED_EVENT);
        FakeDisplayDevice displayDevice0 =
                createFakeDisplayDevice(displayManager, new float[]{60f}, Display.TYPE_EXTERNAL);
        flushHandlers();
        if (shouldEmitTopologyChangeEvent) {
            callback.waitForExpectedEvent();
        } else {
            callback.waitForNonExpectedEvent();
        }
        callback.clear();

        callback.expectsEvent(TOPOLOGY_CHANGED_EVENT);
        FakeDisplayDevice displayDevice1 = createFakeDisplayDevice(displayManager,
                new float[]{60f}, Display.TYPE_OVERLAY);
        int displayId1 = getDisplayIdForDisplayDevice(displayManager, displayManagerBinderService,
                displayDevice1);
        flushHandlers();
        // Non-default display should not be added until onDisplayBelongToTopologyChanged is called
        // with true
        callback.waitForNonExpectedEvent();
        localService.onDisplayBelongToTopologyChanged(displayId1, true);
        flushHandlers();
        if (shouldEmitTopologyChangeEvent) {
            callback.waitForExpectedEvent();
        } else {
            callback.waitForNonExpectedEvent();
        }

        DisplayTopology topology = displayManagerBinderService.getDisplayTopology();
        SparseArray<RectF> bounds = topology.getAbsoluteBounds();
        topology.rearrange(Map.of(
                bounds.keyAt(0), new PointF(bounds.valueAt(1).left, bounds.valueAt(1).top),
                bounds.keyAt(1), new PointF(bounds.valueAt(0).left, bounds.valueAt(0).top)
        ));
        return topology;
    }

    private void setFieldValue(Object o, String fieldName, Object value) {
        try {
            final Field field = o.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(o, value);
        } catch (IllegalArgumentException | IllegalAccessException | NoSuchFieldException e) {
            throw new RuntimeException(e);
        }
    }

    private static class FakeDisplayManagerCallback extends IDisplayManagerCallback.Stub
            implements DisplayManagerInternal.DisplayGroupListener {
        int mDisplayId;
        List<String> mReceivedEvents = new ArrayList<>();

        @Nullable
        private String mExpectedEvent;

        @NonNull
        private volatile CountDownLatch mLatch = new CountDownLatch(0);

        FakeDisplayManagerCallback(int displayId) {
            mDisplayId = displayId;
        }

        FakeDisplayManagerCallback() {
            mDisplayId = -1;
        }

        void expectsEvent(@NonNull String event) {
            mExpectedEvent = event;
            mLatch = new CountDownLatch(1);
        }

        void waitForExpectedEvent() {
            waitForExpectedEvent(Duration.ofSeconds(1));
        }

        void waitForExpectedEvent(Duration timeout) {
            try {
                assertWithMessage("Expected '" + mExpectedEvent + "'")
                        .that(mLatch.await(timeout.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            } catch (InterruptedException ex) {
                throw new AssertionError("Waiting for expected event interrupted", ex);
            }
        }

        void waitForNonExpectedEvent() {
            waitForNonExpectedEvent(Duration.ofSeconds(1));
        }

        void waitForNonExpectedEvent(Duration timeout) {
            try {
                assertWithMessage("Non Expected '" + mExpectedEvent + "'")
                        .that(mLatch.await(timeout.toMillis(), TimeUnit.MILLISECONDS)).isFalse();
            } catch (InterruptedException ex) {
                throw new AssertionError("Waiting for expected event interrupted", ex);
            }
        }

        private void eventSeen(String event) {
            if (event.equals(mExpectedEvent)) {
                mLatch.countDown();
            }
        }

        @Override
        public void onDisplayEvent(int displayId, int event) {
            if (mDisplayId != -1 && displayId != mDisplayId) {
                return;
            }

            // We convert the event to a string for two reasons:
            // 1 - The error produced is a lot easier to read
            // 2 - The values used for display and group events are the same, strings are used to
            // differentiate them easily.
            String eventName = eventTypeToString(event);
            mReceivedEvents.add(eventName);
            eventSeen(eventName);
        }

        @Override
        public void onDisplayGroupAdded(int groupId) {
            mReceivedEvents.add(DISPLAY_GROUP_EVENT_ADDED);
            eventSeen(DISPLAY_GROUP_EVENT_ADDED);
        }

        @Override
        public void onDisplayGroupRemoved(int groupId) {
            mReceivedEvents.add(DISPLAY_GROUP_EVENT_REMOVED);
            eventSeen(DISPLAY_GROUP_EVENT_REMOVED);
        }

        @Override
        public void onDisplayGroupChanged(int groupId) {
            mReceivedEvents.add(DISPLAY_GROUP_EVENT_CHANGED);
            eventSeen(DISPLAY_GROUP_EVENT_CHANGED);
        }

        @Override
        public void onTopologyChanged(DisplayTopology topology) {
            mReceivedEvents.add(TOPOLOGY_CHANGED_EVENT);
            eventSeen(TOPOLOGY_CHANGED_EVENT);
        }

        @Override
        public void onDisplaySnapshot(int[] connected, int[] added) {
            mReceivedEvents.add(EVENT_DISPLAY_SNAPSHOT);
            eventSeen(EVENT_DISPLAY_SNAPSHOT);
        }

        public void clear() {
            mReceivedEvents.clear();
        }

        private String eventTypeToString(int eventType) {
            switch (eventType) {
                case DisplayManagerGlobal.EVENT_DISPLAY_ADDED:
                    return EVENT_DISPLAY_ADDED;
                case DisplayManagerGlobal.EVENT_DISPLAY_REMOVED:
                    return EVENT_DISPLAY_REMOVED;
                case DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED:
                    return EVENT_DISPLAY_BASIC_CHANGED;
                case DisplayManagerGlobal.EVENT_DISPLAY_BRIGHTNESS_CHANGED:
                    return EVENT_DISPLAY_BRIGHTNESS_CHANGED;
                case DisplayManagerGlobal.EVENT_DISPLAY_HDR_SDR_RATIO_CHANGED:
                    return EVENT_DISPLAY_HDR_SDR_RATIO_CHANGED;
                case DisplayManagerGlobal.EVENT_DISPLAY_CONNECTED:
                    return EVENT_DISPLAY_CONNECTED;
                case DisplayManagerGlobal.EVENT_DISPLAY_DISCONNECTED:
                    return EVENT_DISPLAY_DISCONNECTED;
                case DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED:
                    return EVENT_DISPLAY_REFRESH_RATE_CHANGED;
                case DisplayManagerGlobal.EVENT_DISPLAY_STATE_CHANGED:
                    return EVENT_DISPLAY_STATE_CHANGED;
                default:
                    return "UNKNOWN: " + eventType;
            }
        }

        List<String> receivedEvents() {
            return mReceivedEvents;
        }
    }

    private class FakeDisplayDevice extends DisplayDevice {
        static final String COMMITTED_DISPLAY_STATE_CHANGED = "requestDisplayStateLocked";
        private DisplayDeviceInfo mDisplayDeviceInfo;
        private Display.Mode mPreferredMode = new Display.Mode.Builder().build();
        private FakeDisplayManagerCallback mCallback;

        FakeDisplayDevice() {
            this("");
        }

        FakeDisplayDevice(String uniqueId) {
            super(mMockDisplayAdapter, /* displayToken= */ null, uniqueId, mContext);
        }

        public void setDisplayDeviceInfo(DisplayDeviceInfo displayDeviceInfo) {
            mDisplayDeviceInfo = displayDeviceInfo;
            mDisplayDeviceInfo.committedState = Display.STATE_UNKNOWN;
        }

        @Override
        public boolean hasStableUniqueId() {
            return !TextUtils.isEmpty(getUniqueId());
        }

        @Override
        public DisplayDeviceInfo getDisplayDeviceInfoLocked() {
            return mDisplayDeviceInfo;
        }

        @Override
        public boolean setUserPreferredDisplayModeLocked(Display.Mode preferredMode) {
            if (preferredMode == null) {
                mPreferredMode = null;
                mDisplayDeviceInfo.userPreferredModeId = Display.Mode.INVALID_MODE_ID;
                return true;
            }
            for (Display.Mode mode : mDisplayDeviceInfo.supportedModes) {
                if (mode.matchesIfValid(
                        preferredMode.getPhysicalWidth(),
                        preferredMode.getPhysicalHeight(),
                        preferredMode.getRefreshRate())) {
                    mPreferredMode = mode;
                    mDisplayDeviceInfo.userPreferredModeId = mode.getModeId();
                    return true;
                }
            }
            return false;
        }

        @Override
        public Display.Mode getUserPreferredDisplayModeLocked() {
            return mPreferredMode;
        }

        @Override
        public Runnable requestDisplayStateLocked(
                final int state,
                final float brightnessState,
                final float sdrBrightnessState,
                @Nullable DisplayOffloadSessionImpl displayOffloadSession) {
            return () -> {
                Slog.d("FakeDisplayDevice", mDisplayDeviceInfo.name
                        + " new state=" + state);
                if (state != mDisplayDeviceInfo.committedState) {
                    Slog.d("FakeDisplayDevice", mDisplayDeviceInfo.name
                            + " mDisplayDeviceInfo.committedState="
                            + mDisplayDeviceInfo.committedState + " set to " + state);
                    mDisplayDeviceInfo.committedState = state;
                    if (mCallback != null) {
                        mCallback.eventSeen(COMMITTED_DISPLAY_STATE_CHANGED);
                    }
                }
            };
        }

        void setCallback(FakeDisplayManagerCallback callback) {
            this.mCallback = callback;
        }
    }

    @Test
    public void testRefreshRateEventFilteredForBackgroundApp_WithFlagEnabled() throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();
        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);
        DisplayManagerService.BinderService displayManagerBinderService =
                mDisplayManager.new BinderService();
        FakeDisplayDevice device =
                createFakeDisplayDevice(mDisplayManager, new float[]{60f}, Display.TYPE_INTERNAL);
        int displayId = getDisplayIdForDisplayDevice(mDisplayManager,
                displayManagerBinderService, device);

        // Simulate app being in the background
        when(mMockActivityManagerInternal.getUidProcessState(CALLBACK_RECORD_UID))
                .thenReturn(PROCESS_STATE_TRANSIENT_BACKGROUND); // Importance > VISIBLE

        // Event mask with both RR and another event
        int eventMask = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED
                | DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED;

        // Act: Notify the callback
        callbackRecord.notifyDisplayEventAsync(displayId, eventMask);

        // Verify: onDisplayEvent was called with only the non-RR event
        verify(mockCallback).onDisplayEvent(displayId,
                DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED);
    }

    @Test
    public void testOnlyRefreshRateEventFilteredForBackgroundApp_WithFlagEnabled()
            throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();
        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Simulate app being in the background
        when(mMockActivityManagerInternal.getUidProcessState(CALLBACK_RECORD_UID))
                .thenReturn(PROCESS_STATE_TRANSIENT_BACKGROUND); // Importance > VISIBLE

        // Event mask with only RR event
        int eventMask = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;

        // Act: Notify the callback
        callbackRecord.notifyDisplayEventAsync(DISPLAY_ID_1, eventMask);

        // Verify: onDisplayEvent was NOT called at all
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());
    }

    @Test
    public void testCreateVirtualDisplay_shouldIncludeContentFromAllUids() throws Exception {
        if (!com.android.graphics.surfaceflinger.flags.Flags.virtualDisplayContentFiltering()) {
            return;
        }
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        // Capturing permission granted. -> includeContentFromAllUids = true
        VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId1");
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_PRESENTATION);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        bs.createVirtualDisplay(builder.build(), mMockAppToken, null, PACKAGE_NAME);
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(), isNull(), anyInt(), any(), any(), any(), anyInt(), any(), eq(true));

        // Capturing permission denied. -> includeContentFromAllUids = false
        clearInvocations(mMockVirtualDisplayAdapter);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(CAPTURE_SECURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(READ_FRAME_BUFFER))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        builder.setUniqueId("uniqueId2");
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_PRESENTATION);
        bs.createVirtualDisplay(builder.build(), mMockAppToken, null, PACKAGE_NAME);
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(), isNull(), anyInt(), any(), any(), any(), anyInt(), any(), eq(false));
    }

    @Test
    public void testCreateVirtualDisplay_userPermissionGranted() throws Exception {
        if (!com.android.graphics.surfaceflinger.flags.Flags.virtualDisplayContentFiltering()) {
            return;
        }
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        IMediaProjection projection = mock(IMediaProjection.class);
        when(mMockProjectionService.isCurrentProjection(eq(projection))).thenReturn(true);
        when(projection.applyVirtualDisplayFlags(anyInt())).thenAnswer(i -> i.getArguments()[0]);
        VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId_userPermissionGranted");
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_PRESENTATION);

        // No capturing permissions granted.
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(CAPTURE_SECURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(READ_FRAME_BUFFER))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        // Fresh projection (isValid = true) -> includeContentFromAllUids = true
        when(projection.isValid()).thenReturn(true);
        bs.createVirtualDisplay(builder.build(), mMockAppToken, projection, PACKAGE_NAME);
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(),
                        eq(projection),
                        anyInt(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        any(),
                        eq(true));

        // Legacy token reuse (isValid = false) -> includeContentFromAllUids = true
        clearInvocations(mMockVirtualDisplayAdapter);
        when(projection.isValid()).thenReturn(false);
        builder.setUniqueId("uniqueId_legacyTokenReuse");
        bs.createVirtualDisplay(builder.build(), mMockAppToken, projection, PACKAGE_NAME);
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(),
                        eq(projection),
                        anyInt(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        any(),
                        eq(true));

        // No projection -> includeContentFromAllUids = false
        clearInvocations(mMockVirtualDisplayAdapter);
        builder.setUniqueId("uniqueId_noProjection");
        bs.createVirtualDisplay(builder.build(), mMockAppToken, null, PACKAGE_NAME);
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(),
                        isNull(),
                        anyInt(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        any(),
                        eq(false));
    }

    @Test
    public void testCreateVirtualDisplay_captureSecureVideoOutputPermissionGranted() throws Exception {
        if (!com.android.graphics.surfaceflinger.flags.Flags.virtualDisplayContentFiltering()) {
            return;
        }
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId_captureSecureVideoOutput");
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_PRESENTATION);

        when(mContext.checkCallingPermission(CAPTURE_SECURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(READ_FRAME_BUFFER))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        bs.createVirtualDisplay(builder.build(), mMockAppToken, null, PACKAGE_NAME);
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(), isNull(), anyInt(), any(), any(), any(), anyInt(), any(), eq(true));
    }

    @Test
    public void testCreateVirtualDisplay_readFrameBufferPermissionGranted() throws Exception {
        if (!com.android.graphics.surfaceflinger.flags.Flags.virtualDisplayContentFiltering()) {
            return;
        }
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId_readFrameBuffer");
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_PRESENTATION);

        when(mContext.checkCallingPermission(READ_FRAME_BUFFER))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(CAPTURE_SECURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        bs.createVirtualDisplay(builder.build(), mMockAppToken, null, PACKAGE_NAME);
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(), isNull(), anyInt(), any(), any(), any(), anyInt(), any(), eq(true));
    }

    @Test
    public void testCreateVirtualDisplay_systemUid() throws Exception {
        if (!com.android.graphics.surfaceflinger.flags.Flags.virtualDisplayContentFiltering()) {
            return;
        }
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        registerDefaultDisplays(mDisplayManager);
        DisplayManagerService.BinderService bs = mDisplayManager.new BinderService();

        VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setUniqueId("uniqueId_systemUid");
        builder.setFlags(VIRTUAL_DISPLAY_FLAG_PRESENTATION);

        // Deny all capturing permissions.
        when(mContext.checkCallingPermission(CAPTURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(CAPTURE_SECURE_VIDEO_OUTPUT))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkCallingPermission(READ_FRAME_BUFFER))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        // Stub callingUid to return Process.SYSTEM_UID
        mCallingUid = Process.SYSTEM_UID;

        try {
            bs.createVirtualDisplay(builder.build(), mMockAppToken, null, PACKAGE_NAME);
        } finally {
            mCallingUid = Process.INVALID_UID;
        }

        // Even with no permissions and no projection, when callingUid is SYSTEM_UID,
        // includeContentFromAllUids should be true.
        verify(mMockVirtualDisplayAdapter)
                .createVirtualDisplayLocked(
                        any(),
                        isNull(),
                        anyInt(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        any(),
                        eq(true));
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testRefreshRateEventDeferredForSleepingApp_WithFlagsEnabled() throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        // Create callback record
        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Set initial importance to FOREGROUND (100)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        // Simulate app going to sleep (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);

        // Event mask with only RR event
        int eventMask = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;

        // Act: Notify the callback
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, eventMask);

        // Verify: onDisplayEvent was NOT called (deferred)
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());

        // Verify: The event is in the pending list
        assertThat(callbackRecord.mPendingDisplayEvents).isNotNull();
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);
        DisplayManagerService.CallbackRecord.Event pendingEvent =
                callbackRecord.mPendingDisplayEvents.get(0);
        assertThat(pendingEvent).isInstanceOf(DisplayManagerService.CallbackRecord
                .PendingDisplayEvent.class);
        DisplayManagerService.CallbackRecord.PendingDisplayEvent displayEvent =
                (DisplayManagerService.CallbackRecord.PendingDisplayEvent) pendingEvent;
        assertThat(displayEvent.displayId()).isEqualTo(Display.DEFAULT_DISPLAY);
        assertThat(displayEvent.eventMask()).isEqualTo(eventMask);
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testRefreshRateEventDispatchedWhenAppBecomesVisible() throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Simulate app going to sleep (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);

        // Event mask with only RR event
        int eventMask = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;

        // Act: Notify the callback (defers it)
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, eventMask);

        // Verify: Not sent yet
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());

        // Act: Simulate app becoming visible (importance 200)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE);

        // Trigger dispatch
        callbackRecord.dispatchPending();

        // Verify: onDisplayEvent was called with the RR event
        verify(mockCallback).onDisplayEvent(Display.DEFAULT_DISPLAY, eventMask);

        // Verify: Pending list is empty
        assertThat(callbackRecord.mPendingDisplayEvents).isEmpty();
    }

    @Test
    @DisableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testRefreshRateEventDiscardedForSleepingApp_WithFlagsDisabled() throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Simulate app going to sleep (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);
        when(mMockActivityManagerInternal.getUidProcessState(CALLBACK_RECORD_UID))
                .thenReturn(ActivityManager.PROCESS_STATE_TOP_SLEEPING);

        // Event mask with only RR event
        int eventMask = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;

        // Act: Notify the callback
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, eventMask);

        // Verify: onDisplayEvent was NOT called (discarded)
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());

        // Verify: Pending list is null (not deferred)
        assertThat(callbackRecord.mPendingDisplayEvents).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testRefreshRateEventDeferredButOtherEventsDispatched_dispatchPending()
            throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Make it cached (not ready) so events are queued
        callbackRecord.setCached(true);

        // Simulate app going to sleep (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);

        // Event mask with BOTH RR event and BASIC changed event
        int rrEvent = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;
        int basicEvent = DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED;
        int eventMask = rrEvent | basicEvent;

        // Act: Notify the callback (adds to pending because cached)
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, eventMask);

        // Verify: Nothing transmitted yet
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);

        // Make it ready (uncached) but still sleeping
        callbackRecord.setCached(false);

        // Act: Trigger dispatch
        callbackRecord.dispatchPending();

        // Verify: Only BASIC changed event is transmitted
        verify(mockCallback).onDisplayEvent(Display.DEFAULT_DISPLAY, basicEvent);
        verify(mockCallback, never()).onDisplayEvent(Display.DEFAULT_DISPLAY, eventMask);
        verify(mockCallback, never()).onDisplayEvent(Display.DEFAULT_DISPLAY, rrEvent);

        // Verify: RR event is still pending
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);
        DisplayManagerService.CallbackRecord.Event pendingEvent =
                callbackRecord.mPendingDisplayEvents.get(0);
        assertThat(pendingEvent).isInstanceOf(
                DisplayManagerService.CallbackRecord.PendingDisplayEvent.class);
        DisplayManagerService.CallbackRecord.PendingDisplayEvent displayEvent =
                (DisplayManagerService.CallbackRecord.PendingDisplayEvent) pendingEvent;
        assertThat(displayEvent.displayId()).isEqualTo(Display.DEFAULT_DISPLAY);
        assertThat(displayEvent.eventMask()).isEqualTo(rrEvent);
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testPendingSnapshotEventDispatched_dispatchPending() throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Make it cached (not ready) so events are queued
        callbackRecord.setCached(true);

        // Simulate app going to sleep (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);

        // Create a snapshot event
        int[] connected = new int[]{Display.DEFAULT_DISPLAY};
        int[] added = new int[]{Display.DEFAULT_DISPLAY};
        DisplayManagerService.CallbackRecord.PendingSnapshotEvent snapshotEvent =
                new DisplayManagerService.CallbackRecord.PendingSnapshotEvent(connected, added);

        // Act: Notify snapshot (adds to pending because cached)
        callbackRecord.notifyDisplaySnapshotAsync(snapshotEvent);

        // Verify: Nothing transmitted yet
        verify(mockCallback, never()).onDisplaySnapshot(any(), any());
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);

        // Make it ready (uncached)
        callbackRecord.setCached(false);

        // Act: Trigger dispatch
        callbackRecord.dispatchPending();

        // Verify: Snapshot is transmitted
        verify(mockCallback).onDisplaySnapshot(connected, added);

        // Verify: Pending list is empty
        assertThat(callbackRecord.mPendingDisplayEvents).isEmpty();
    }

    @Test
    @DisableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testPendingRefreshRateEventDiscardedOnDispatch_WithFlagsDisabled()
            throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Make it cached (not ready) so events are queued
        callbackRecord.setCached(true);

        // Simulate app going to sleep (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);
        when(mMockActivityManagerInternal.getUidProcessState(CALLBACK_RECORD_UID))
                .thenReturn(ActivityManager.PROCESS_STATE_TOP_SLEEPING);

        // Event mask with only RR event
        int eventMask = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;

        // Act: Notify the callback (adds to pending because cached)
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, eventMask);

        // Verify: Nothing transmitted yet
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);

        // Make it ready (uncached) but still sleeping
        callbackRecord.setCached(false);

        // Act: Trigger dispatch
        callbackRecord.dispatchPending();

        // Verify: onDisplayEvent was NOT called (discarded during dispatch)
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());

        // Verify: Pending list is empty (cleared)
        assertThat(callbackRecord.mPendingDisplayEvents).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testNonRefreshRateEventNotBlockedByDeferredRREvent_WhenAppIsReady()
            throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        // App is ready (not cached, not frozen) but sleeping (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);

        // Act 1: Send RR event - should be deferred into pending list
        int rrEvent = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, rrEvent);

        // Verify: Not transmitted, queued in pending
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);

        // Act 2: Send non-RR event on default display
        int basicEvent = DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED;
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, basicEvent);

        // Verify: Non-RR event IS transmitted immediately and not blocked by deferred RR event
        verify(mockCallback).onDisplayEvent(Display.DEFAULT_DISPLAY, basicEvent);
        // Verify: RR event is still pending
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testSnapshotNotBlockedByDeferredRREvent_WhenAppIsReady()
            throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        // App is ready but sleeping (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);

        // Act 1: Send RR event - deferred
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY,
                DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED);
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);

        // Act 2: Send snapshot event
        int[] connected = new int[]{Display.DEFAULT_DISPLAY};
        int[] added = new int[]{Display.DEFAULT_DISPLAY};
        DisplayManagerService.CallbackRecord.PendingSnapshotEvent snapshotEvent =
                new DisplayManagerService.CallbackRecord.PendingSnapshotEvent(connected, added);
        callbackRecord.notifyDisplaySnapshotAsync(snapshotEvent);

        // Verify: Snapshot event is transmitted immediately
        verify(mockCallback).onDisplaySnapshot(connected, added);
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testPendingDisplayEventOrderPreserved_WhenAppWasCachedOrFrozen()
            throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        // Create an additional fake display device
        FakeDisplayDevice displayDevice = createFakeDisplayDevice(mDisplayManager);
        LogicalDisplay display = mDisplayManager.getLogicalDisplayMapper()
                .getDisplayLocked(displayDevice);
        int secondaryDisplayId = display.getDisplayIdLocked();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Make it cached (not ready)
        callbackRecord.setCached(true);

        // Act 1: Display Added while cached -> queued
        callbackRecord.notifyDisplayEventAsync(secondaryDisplayId,
                DisplayManagerGlobal.EVENT_DISPLAY_ADDED);
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);

        // Act 2: App becomes uncached (ready), but dispatchPending hasn't run yet
        callbackRecord.setCached(false);

        // Act 3: Display Removed arrives
        callbackRecord.notifyDisplayEventAsync(secondaryDisplayId,
                DisplayManagerGlobal.EVENT_DISPLAY_REMOVED);

        // Verify: Removed event is queued to preserve order with Added event
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(2);

        // Act 4: dispatchPending runs
        callbackRecord.dispatchPending();

        // Verify: Events are delivered in strict order: ADDED then REMOVED
        InOrder inOrder = inOrder(mockCallback);
        inOrder.verify(mockCallback).onDisplayEvent(secondaryDisplayId,
                DisplayManagerGlobal.EVENT_DISPLAY_ADDED);
        inOrder.verify(mockCallback).onDisplayEvent(secondaryDisplayId,
                DisplayManagerGlobal.EVENT_DISPLAY_REMOVED);
        assertThat(callbackRecord.mPendingDisplayEvents).isEmpty();
    }

    @Test
    @DisableFlags(Flags.FLAG_DEFER_REFRESH_RATE_EVENTS_FOR_SLEEPING_APPS2)
    @SuppressWarnings("GuardedBy")
    public void testPendingCombinedEvent_RRDiscarded_OthersDispatched_WithFlagsDisabled()
            throws Exception {
        // Setup DMS and a callback record
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);
        IDisplayManagerCallback mockCallback = mock(IDisplayManagerCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        mDisplayManager.windowManagerAndInputReady();

        DisplayManagerService.CallbackRecord callbackRecord =
                mDisplayManager.new CallbackRecord(
                        CALLBACK_RECORD_PID, CALLBACK_RECORD_UID, mockCallback, -1L,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        // Make it cached (not ready) so events are queued
        callbackRecord.setCached(true);

        // Simulate app going to sleep (importance 325)
        callbackRecord.setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING);
        when(mMockActivityManagerInternal.getUidProcessState(CALLBACK_RECORD_UID))
                .thenReturn(ActivityManager.PROCESS_STATE_TOP_SLEEPING);

        // Event mask with BOTH RR event and BASIC changed event
        int rrEvent = DisplayManagerGlobal.EVENT_DISPLAY_REFRESH_RATE_CHANGED;
        int basicEvent = DisplayManagerGlobal.EVENT_DISPLAY_BASIC_CHANGED;
        int eventMask = rrEvent | basicEvent;

        // Act: Notify the callback (adds to pending because cached)
        callbackRecord.notifyDisplayEventAsync(Display.DEFAULT_DISPLAY, eventMask);

        // Verify: Nothing transmitted yet
        verify(mockCallback, never()).onDisplayEvent(anyInt(), anyInt());
        assertThat(callbackRecord.mPendingDisplayEvents).hasSize(1);

        // Make it ready (uncached) but still sleeping
        callbackRecord.setCached(false);

        // Act: Trigger dispatch
        callbackRecord.dispatchPending();

        // Verify: Only BASIC changed event is transmitted
        verify(mockCallback).onDisplayEvent(Display.DEFAULT_DISPLAY, basicEvent);
        verify(mockCallback, never()).onDisplayEvent(Display.DEFAULT_DISPLAY, eventMask);
        verify(mockCallback, never()).onDisplayEvent(Display.DEFAULT_DISPLAY, rrEvent);

        // Verify: Pending list is empty (cleared)
        assertThat(callbackRecord.mPendingDisplayEvents).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_BRIGHTNESS_MODE_CHARGING)
    public void testWearChargingExperienceEnabled_hasExpectedDefaultValue() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        ContentResolver contentResolver = mContext.getContentResolver();
        // Simulate that WEAR_CHARGING_EXPERIENCE_ENABLED was not set
        Settings.Global.putString(contentResolver,
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, null);

        mDisplayManager.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        int expectedValue = mContext.getResources().getBoolean(
                R.bool.config_wearChargingExperienceEnabled) ? 1 : 0;
        // Verify that the WEAR_CHARGING_EXPERIENCE_ENABLED value is the default one
        assertThat(Settings.Global.getInt(contentResolver,
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, -1)).isEqualTo(
                expectedValue);
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_BRIGHTNESS_MODE_CHARGING)
    public void testWearChargingExperienceEnabled_preservesExistingUserValue() {
        mDisplayManager = new DisplayManagerService(mContext, mShortMockedInjector);
        ContentResolver contentResolver = mContext.getContentResolver();
        int existingUserValue = 0;
        Settings.Global.putInt(contentResolver,
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, existingUserValue);

        mDisplayManager.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        // Verify that the WEAR_CHARGING_EXPERIENCE_ENABLED value was NOT overwritten by the default
        assertThat(Settings.Global.getInt(contentResolver,
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, -1))
                .isEqualTo(existingUserValue);
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    @DisableFlags(Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE)
    public void createVirtualDisplay_vdm_contentModeSwitch_disabled_stripsFlag()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);
        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- content mode switch")
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH);

        int displayId = localService.createVirtualDisplay(
                builder.build(),
                mMockAppToken /* callback */,
                virtualDevice /* virtualDeviceToken */,
                mock(DisplayWindowPolicyController.class),
                PACKAGE_NAME,
                Process.myUid());

        DisplayInfo displayInfo = localService.getDisplayInfo(displayId);
        assertFalse("FLAG_ALLOWS_CONTENT_MODE_SWITCH should be stripped when flag is disabled",
                (displayInfo.flags & Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH) != 0);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS,
            Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE
    })
    public void createVirtualDisplay_vdm_contentModeSwitch_enabled_keepsFlag()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);
        when(mContext.checkCallingPermission(ADD_TRUSTED_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setUniqueId("uniqueId --- content mode switch")
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                                | DisplayManager.VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH);

        int displayId = localService.createVirtualDisplay(
                builder.build(),
                mMockAppToken /* callback */,
                virtualDevice /* virtualDeviceToken */,
                mock(DisplayWindowPolicyController.class),
                PACKAGE_NAME,
                Process.myUid());

        DisplayInfo displayInfo = localService.getDisplayInfo(displayId);
        assertTrue("FLAG_ALLOWS_CONTENT_MODE_SWITCH should be kept when flag is enabled",
                (displayInfo.flags & Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH) != 0);
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDisplay_taskToMirrorWithoutAutoMirror_throwsIllegalArgumentException()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setMirroringDisplayConfig(new MirroringDisplayConfig.Builder()
                                .setTaskToMirror(new LaunchCookie())
                                .build())
                        // Explicitly do NOT set VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED);

        assertThrows(IllegalArgumentException.class, () -> {
            localService.createVirtualDisplay(
                    builder.build(),
                    mMockAppToken /* callback */,
                    virtualDevice /* virtualDeviceToken */,
                    mock(DisplayWindowPolicyController.class),
                    PACKAGE_NAME,
                    Process.myUid());
        });
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDisplay_sensitiveContentProtectionWithoutAutoMirror_throws()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setMirroringDisplayConfig(new MirroringDisplayConfig.Builder()
                                .setSensitiveContentProtectionEnabled(true)
                                .build())
                        // Explicitly do NOT set VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED);

        assertThrows(IllegalArgumentException.class, () -> {
            localService.createVirtualDisplay(
                    builder.build(),
                    mMockAppToken /* callback */,
                    virtualDevice /* virtualDeviceToken */,
                    mock(DisplayWindowPolicyController.class),
                    PACKAGE_NAME,
                    Process.myUid());
        });
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDisplay_captureLayersBelowWithoutAutoMirror_throws()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        IVirtualDevice virtualDevice = mock(IVirtualDevice.class);
        when(virtualDevice.getDeviceId()).thenReturn(1);
        when(virtualDevice.canCreateMirrorDisplays()).thenReturn(true);
        when(mMockVirtualDeviceManagerInternal.isValidVirtualDeviceId(1)).thenReturn(true);

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setMirroringDisplayConfig(new MirroringDisplayConfig.Builder()
                                .setCaptureLayersBelow(mock(WindowId.class))
                                .build())
                        // Explicitly do NOT set VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED);

        assertThrows(IllegalArgumentException.class, () -> {
            localService.createVirtualDisplay(
                    builder.build(),
                    mMockAppToken /* callback */,
                    virtualDevice /* virtualDeviceToken */,
                    mock(DisplayWindowPolicyController.class),
                    PACKAGE_NAME,
                    Process.myUid());
        });
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDisplay_taskToMirrorUnprivileged_throwsSecurityException()
            throws Exception {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerInternal localService = mDisplayManager.new LocalService();

        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        // Caller is NOT system, and does NOT have a valid virtual device (virtualDevice is null)
        // and does NOT hold CAPTURE_VIDEO_OUTPUT or ADD_MIRROR_DISPLAY permissions.
        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext).checkCallingPermission(any(String.class));

        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setMirroringDisplayConfig(new MirroringDisplayConfig.Builder()
                                .setTaskToMirror(new LaunchCookie())
                                .build())
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR);

        assertThrows(SecurityException.class, () -> {
            localService.createVirtualDisplay(
                    builder.build(),
                    mMockAppToken /* callback */,
                    null /* virtualDeviceToken */,
                    mock(DisplayWindowPolicyController.class),
                    PACKAGE_NAME,
                    Process.myUid());
        });
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDisplay_taskToMirrorAndProjectionBothSet_throwsException() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        registerDefaultDisplays(mDisplayManager);

        IMediaProjection projection = mock(IMediaProjection.class);
        VirtualDisplayConfig config =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setMirroringDisplayConfig(new MirroringDisplayConfig.Builder()
                                .setTaskToMirror(new LaunchCookie())
                                .build())
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                        .build();

        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();

        assertThrows(IllegalArgumentException.class, () -> {
            binderService.createVirtualDisplay(
                    config,
                    mMockAppToken /* callback */,
                    projection,
                    PACKAGE_NAME);
        });
    }

    @Test
    @DisableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDisplay_vdmSingleAppMirroringDisabled_throwsException() {
        final VirtualDisplayConfig.Builder builder =
                new VirtualDisplayConfig.Builder(VIRTUAL_DISPLAY_NAME, 600, 800, 320)
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR);

        assertThrows(UnsupportedOperationException.class, () -> {
            builder.setMirroringDisplayConfig(new MirroringDisplayConfig.Builder()
                    .setTaskToMirror(new LaunchCookie())
                    .build());
        });
    }

    @Test
    public void getDisplayIdForHostToken_nullToken_returnsInvalidDisplay() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        assertEquals(Display.INVALID_DISPLAY, binderService.getDisplayIdForHostToken(null));
    }


    @Test
    public void getDisplayIdForHostToken_validToken_returnsDisplayIdAndAuthorizesUid() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        builder.setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);

        int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);

        InputTransferToken mockToken = mock(InputTransferToken.class);
        IBinder mockTokenBinder = mock(IBinder.class);
        when(mockToken.getToken()).thenReturn(mockTokenBinder);
        when(mMockWindowManagerInternal.getDisplayIdForInputToken(mockTokenBinder))
                .thenReturn(displayId);

        assertFalse(binderService.isUidPresentOnDisplay(Binder.getCallingUid(), displayId));

        int res = binderService.getDisplayIdForHostToken(mockToken);
        assertEquals(displayId, res);
        assertTrue(binderService.isUidPresentOnDisplay(Binder.getCallingUid(), displayId));

        binderService.releaseVirtualDisplay(mMockAppToken);
        assertFalse(binderService.isUidPresentOnDisplay(Binder.getCallingUid(), displayId));
    }

    @Test
    public void getDisplayIdForHostToken_publicDisplay_returnsDisplayId() {
        mDisplayManager = new DisplayManagerService(mContext, mBasicInjector);
        mDisplayManager.windowManagerAndInputReady();
        DisplayManagerService.BinderService binderService = mDisplayManager.new BinderService();
        registerDefaultDisplays(mDisplayManager);
        when(mMockAppToken.asBinder()).thenReturn(mMockAppToken);

        final VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                VIRTUAL_DISPLAY_NAME, 600, 800, 320);
        // Do NOT set VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY, creating a public display.

        int displayId = binderService.createVirtualDisplay(builder.build(),
                mMockAppToken /* callback */, null /* projection */, PACKAGE_NAME);

        InputTransferToken mockToken = mock(InputTransferToken.class);
        IBinder mockTokenBinder = mock(IBinder.class);
        when(mockToken.getToken()).thenReturn(mockTokenBinder);
        when(mMockWindowManagerInternal.getDisplayIdForInputToken(mockTokenBinder))
                .thenReturn(displayId);

        int res = binderService.getDisplayIdForHostToken(mockToken);
        assertEquals(displayId, res);

        binderService.releaseVirtualDisplay(mMockAppToken);
    }
}

