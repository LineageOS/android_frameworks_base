/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.companion.virtual;

import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.app.admin.DevicePolicyManager.NEARBY_STREAMING_NOT_CONTROLLED_BY_POLICY;
import static android.app.admin.DevicePolicyManager.NEARBY_STREAMING_SAME_MANAGED_ACCOUNT_ONLY;
import static android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_CUSTOM;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_DEFAULT;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_INVALID;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_RECENTS;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_SENSORS;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_THERMAL;
import static android.content.Context.DEVICE_ID_DEFAULT;
import static android.content.Context.DEVICE_ID_INVALID;
import static android.content.Intent.ACTION_VIEW;
import static android.content.pm.ActivityInfo.FLAG_CAN_DISPLAY_ON_REMOTE_DEVICES;
import static android.content.pm.PackageManager.PERMISSION_DENIED;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertThrows;

import static java.util.Objects.requireNonNull;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.AppOpsManagerInternal;
import android.app.admin.DevicePolicyManager;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.virtual.IVirtualDeviceActivityListener;
import android.companion.virtual.IVirtualDeviceIntentInterceptor;
import android.companion.virtual.IVirtualDeviceSoundEffectListener;
import android.companion.virtual.ViewConfigurationParams;
import android.companion.virtual.VirtualDevice;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceParams;
import android.companion.virtual.audio.IAudioConfigChangedCallback;
import android.companion.virtual.audio.IAudioRoutingCallback;
import android.companion.virtual.sensor.VirtualSensor;
import android.companion.virtual.sensor.VirtualSensorCallback;
import android.companion.virtual.sensor.VirtualSensorConfig;
import android.companion.virtualdevice.flags.Flags;
import android.content.AttributionSource;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.IDisplayManager;
import android.hardware.display.IVirtualDisplayCallback;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.input.IVirtualKeyboard;
import android.hardware.input.IVirtualMouse;
import android.hardware.input.VirtualDpadConfig;
import android.hardware.input.VirtualKeyboardConfig;
import android.hardware.input.VirtualMouseConfig;
import android.hardware.input.VirtualNavigationTouchpadConfig;
import android.hardware.input.VirtualTouchscreenConfig;
import android.media.AudioManager;
import android.net.MacAddress;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.IPowerManager;
import android.os.IThermalService;
import android.os.LocaleList;
import android.os.Parcel;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.WorkSource;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.util.ArraySet;
import android.util.Pair;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.IWindowManager;
import android.view.WindowManager;
import android.virtualdevice.cts.common.VirtualDeviceRule;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.app.BlockedAppStreamingActivity;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.UiModeManagerInternal;
import com.android.server.companion.virtual.camera.VirtualCameraController;
import com.android.server.input.InputManagerInternal;
import com.android.server.power.thermal.ThermalManagerInternal;
import com.android.server.sensors.SensorManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import com.google.android.collect.Sets;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

@Presubmit
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class VirtualDeviceManagerServiceTest {

    private static final String NONBLOCKED_APP_PACKAGE_NAME = "com.nonblocked.app";
    private static final String BLOCKED_APP_PACKAGE_NAME = "com.blocked.app";
    private static final String VIRTUAL_DEVICE_OWNER_PACKAGE = "com.android.virtualdevice.test";
    private static final String DEVICE_NAME_1 = "device name 1";
    private static final String DEVICE_NAME_2 = "device name 2";
    private static final String DEVICE_NAME_3 = "device name 3";
    private static final int DISPLAY_ID_1 = 2;
    private static final int DISPLAY_ID_2 = 3;
    private static final int NON_EXISTENT_DISPLAY_ID = 42;
    private static final int DEVICE_OWNER_UID_1 = Process.myUid();
    private static final int DEVICE_OWNER_UID_2 = DEVICE_OWNER_UID_1 + 1;
    private static final int UID_1 = 0;
    private static final int UID_2 = 10;
    private static final String PACKAGE_1 = "com.foo";
    private static final String PACKAGE_2 = "com.bar";
    private static final int PRODUCT_ID = 10;
    private static final int VENDOR_ID = 5;
    private static final String UNIQUE_ID = "uniqueid";
    private static final int INPUT_DEVICE_ID = 53;
    private static final int HEIGHT = 1800;
    private static final int WIDTH = 900;
    private static final int SENSOR_HANDLE = 64;
    private static final Binder BINDER = new Binder("binder");
    private static final int FLAG_CANNOT_DISPLAY_ON_REMOTE_DEVICES = 0x00000;
    private static final int VIRTUAL_DEVICE_ID_1 = 42;
    private static final int VIRTUAL_DEVICE_ID_2 = 43;
    private static final int COMPUTER_CONTROL_DEVICE_ID = 44;

    private static final VirtualDpadConfig DPAD_CONFIG =
            new VirtualDpadConfig.Builder()
                    .setVendorId(VENDOR_ID)
                    .setProductId(PRODUCT_ID)
                    .setInputDeviceName(DEVICE_NAME_1)
                    .setAssociatedDisplayId(DISPLAY_ID_1)
                    .build();
    private static final VirtualKeyboardConfig KEYBOARD_CONFIG =
            new VirtualKeyboardConfig.Builder()
                    .setVendorId(VENDOR_ID)
                    .setProductId(PRODUCT_ID)
                    .setInputDeviceName(DEVICE_NAME_1)
                    .setAssociatedDisplayId(DISPLAY_ID_1)
                    .setLanguageTag(VirtualKeyboardConfig.DEFAULT_LANGUAGE_TAG)
                    .setLayoutType(VirtualKeyboardConfig.DEFAULT_LAYOUT_TYPE)
                    .build();
    private static final VirtualMouseConfig MOUSE_CONFIG =
            new VirtualMouseConfig.Builder()
                    .setVendorId(VENDOR_ID)
                    .setProductId(PRODUCT_ID)
                    .setInputDeviceName(DEVICE_NAME_1)
                    .setAssociatedDisplayId(DISPLAY_ID_1)
                    .build();
    private static final VirtualTouchscreenConfig TOUCHSCREEN_CONFIG =
            new VirtualTouchscreenConfig.Builder(WIDTH, HEIGHT)
                    .setVendorId(VENDOR_ID)
                    .setProductId(PRODUCT_ID)
                    .setInputDeviceName(DEVICE_NAME_1)
                    .setAssociatedDisplayId(DISPLAY_ID_1)
                    .build();
    private static final VirtualNavigationTouchpadConfig NAVIGATION_TOUCHPAD_CONFIG =
            new VirtualNavigationTouchpadConfig.Builder(WIDTH, HEIGHT)
                    .setVendorId(VENDOR_ID)
                    .setProductId(PRODUCT_ID)
                    .setInputDeviceName(DEVICE_NAME_1)
                    .setAssociatedDisplayId(DISPLAY_ID_1)
                    .build();

    private static final Set<ComponentName> BLOCKED_ACTIVITIES = Set.of(
            new ComponentName(BLOCKED_APP_PACKAGE_NAME, BLOCKED_APP_PACKAGE_NAME));

    private static final String TEST_SITE = "http://test";

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public VirtualDeviceRule mVirtualDeviceRule = VirtualDeviceRule.createDefault();

    private Context mContext;
    private VirtualDeviceImpl mDeviceImpl;
    private InputController mInputController;
    private SensorController mSensorController;
    private CameraAccessController mCameraAccessController;
    private AssociationInfo mAssociationInfo;
    private VirtualDeviceManagerService mVdms;
    private VirtualDeviceManagerInternal mLocalService;
    private VirtualDeviceManagerService.VirtualDeviceManagerImpl mVdm;
    private VirtualDeviceManagerService.VirtualDeviceManagerNativeImpl mVdmNative;
    private VirtualDeviceLog mVirtualDeviceLog;
    @Mock
    private DisplayManagerInternal mDisplayManagerInternalMock;
    @Mock
    private IDisplayManager mIDisplayManager;
    @Mock
    private IWindowManager mIWindowManager;
    @Mock
    private IVirtualMouse mVirtualMouse;
    @Mock
    private IVirtualKeyboard mVirtualKeyboard;
    @Mock
    private WindowManager mWindowManager;
    @Mock
    private VirtualDeviceImpl.PendingTrampolineCallback mPendingTrampolineCallback;
    @Mock
    private UserManager mUserManager;
    @Mock
    private DevicePolicyManager mDevicePolicyManagerMock;
    @Mock
    private InputManagerInternal mInputManagerInternalMock;
    @Mock
    private SensorManagerInternal mSensorManagerInternalMock;
    @Mock
    private UiModeManagerInternal mUiModeManagerInternalMock;
    @Mock
    private ThermalManagerInternal mThermalManagerInternalMock;
    @Mock
    private ActivityTaskManagerInternal mActivityTaskManagerInternalMock;
    @Mock
    private VirtualSensorCallback mSensorCallback;
    @Mock
    private IVirtualDeviceActivityListener mActivityListener;
    @Mock
    private IVirtualDeviceSoundEffectListener mSoundEffectListener;
    @Mock
    private IVirtualDisplayCallback mVirtualDisplayCallback;
    @Mock
    private VirtualDeviceManagerInternal.AppsOnVirtualDeviceListener mAppsOnVirtualDeviceListener;
    @Mock
    private Consumer<String> mPersistentDeviceIdRemovedListener;
    @Mock
    IPowerManager mIPowerManagerMock;
    @Mock
    IThermalService mIThermalServiceMock;
    @Mock
    private IAudioRoutingCallback mRoutingCallback;
    @Mock
    private IAudioConfigChangedCallback mConfigChangedCallback;
    @Mock
    private CameraAccessController.CameraAccessBlockedCallback mCameraAccessBlockedCallback;
    @Mock
    private ApplicationInfo mApplicationInfoMock;
    @Mock
    private ViewConfigurationController mViewConfigurationControllerMock;
    @Mock
    private WindowManagerInternal mWindowManagerInternalMock;
    @Mock
    private AppOpsManagerInternal mAppOpsManagerInternalMock;
    @Mock
    private PackageManager mPackageManagerMock;
    @Mock
    private AppOpsManager mAppOpsManagerMock;

    private Intent createRestrictedActivityBlockedIntent(Set<String> displayCategories,
            String targetDisplayCategory) {
        when(mDisplayManagerInternalMock.createVirtualDisplay(any(), any(), any(), any(),
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE), eq(DEVICE_OWNER_UID_1)))
                .thenAnswer(inv -> {
                    mLocalService.onVirtualDisplayCreated(
                            mDeviceImpl, DISPLAY_ID_1, inv.getArgument(1), inv.getArgument(3));
                    return DISPLAY_ID_1;
                });
        VirtualDisplayConfig config = new VirtualDisplayConfig.Builder("display", 640, 480,
                420).setDisplayCategories(displayCategories).build();
        mDeviceImpl.createVirtualDisplay(config, mVirtualDisplayCallback);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_1);
        doNothing().when(mContext).startActivityAsUser(any(), any(), any());

        ActivityInfo activityInfo = getActivityInfo(
                NONBLOCKED_APP_PACKAGE_NAME,
                NONBLOCKED_APP_PACKAGE_NAME,
                /* displayOnRemoteDevices= */ true,
                targetDisplayCategory);
        Intent blockedAppIntent = BlockedAppStreamingActivity.createIntent(
                activityInfo, mAssociationInfo.getDisplayName());
        gwpc.canActivityBeLaunched(activityInfo, blockedAppIntent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null);
        TestableLooper.get(this).processAllMessages();
        return blockedAppIntent;
    }

    private ActivityInfo getActivityInfo(
            String packageName, String name, boolean displayOnRemoteDevices,
            String requiredDisplayCategory) {
        ActivityInfo activityInfo = new ActivityInfo();
        activityInfo.packageName = packageName;
        activityInfo.name = name;
        activityInfo.flags = displayOnRemoteDevices
                ? FLAG_CAN_DISPLAY_ON_REMOTE_DEVICES : FLAG_CANNOT_DISPLAY_ON_REMOTE_DEVICES;
        activityInfo.applicationInfo = mApplicationInfoMock;
        activityInfo.requiredDisplayCategory = requiredDisplayCategory;
        return activityInfo;
    }

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        when(mInputManagerInternalMock.createVirtualKeyboard(eq(BINDER), any()))
                .thenReturn(mVirtualKeyboard);
        when(mInputManagerInternalMock.createVirtualMouse(eq(BINDER), any()))
                .thenReturn(mVirtualMouse);
        doNothing().when(mInputManagerInternalMock).setPointerIconVisible(anyBoolean(), anyInt());
        LocalServices.removeServiceForTest(InputManagerInternal.class);
        LocalServices.addService(InputManagerInternal.class, mInputManagerInternalMock);

        LocalServices.removeServiceForTest(SensorManagerInternal.class);
        LocalServices.addService(SensorManagerInternal.class, mSensorManagerInternalMock);

        LocalServices.removeServiceForTest(UiModeManagerInternal.class);
        LocalServices.addService(UiModeManagerInternal.class, mUiModeManagerInternalMock);

        LocalServices.removeServiceForTest(ThermalManagerInternal.class);
        LocalServices.addService(ThermalManagerInternal.class, mThermalManagerInternalMock);

        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(ActivityTaskManagerInternal.class,
                mActivityTaskManagerInternalMock);

        LocalServices.removeServiceForTest(AppOpsManagerInternal.class);
        LocalServices.addService(AppOpsManagerInternal.class, mAppOpsManagerInternalMock);

        final DisplayInfo displayInfo = new DisplayInfo();
        displayInfo.uniqueId = UNIQUE_ID;
        doReturn(displayInfo).when(mDisplayManagerInternalMock).getDisplayInfo(anyInt());
        doReturn(Display.INVALID_DISPLAY).when(mDisplayManagerInternalMock)
                .getDisplayIdToMirror(anyInt());
        LocalServices.removeServiceForTest(DisplayManagerInternal.class);
        LocalServices.addService(DisplayManagerInternal.class, mDisplayManagerInternalMock);

        LocalServices.removeServiceForTest(WindowManagerInternal.class);
        LocalServices.addService(WindowManagerInternal.class, mWindowManagerInternalMock);

        mContext = Mockito.spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));
        doReturn(mContext).when(mContext).createContextAsUser(any(), anyInt());
        doNothing().when(mContext).sendBroadcastAsUser(any(), any());
        when(mContext.getSystemService(Context.USER_SERVICE)).thenReturn(mUserManager);
        when(mContext.getSystemService(Context.DEVICE_POLICY_SERVICE)).thenReturn(
                mDevicePolicyManagerMock);
        when(mContext.getSystemService(Context.WINDOW_SERVICE)).thenReturn(mWindowManager);

        PowerManager powerManager = new PowerManager(mContext, mIPowerManagerMock,
                mIThermalServiceMock,
                new Handler(TestableLooper.get(this).getLooper()));
        when(mContext.getSystemService(Context.POWER_SERVICE)).thenReturn(powerManager);
        mInputController = new InputController(mContext, AttributionSource.myAttributionSource());
        mCameraAccessController =
                new CameraAccessController(mContext, mLocalService, mCameraAccessBlockedCallback);

        mAssociationInfo = createAssociationInfo(
                /* associationId= */ 1, AssociationRequest.DEVICE_PROFILE_APP_STREAMING);

        mVdms = new VirtualDeviceManagerService(mContext);
        mLocalService = mVdms.getLocalServiceInstance();
        mVdm = mVdms.new VirtualDeviceManagerImpl();
        mVdmNative = mVdms.new VirtualDeviceManagerNativeImpl();
        mVirtualDeviceLog = new VirtualDeviceLog(mContext);
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1);
        mSensorController = mDeviceImpl.getSensorControllerForTest();
    }

    @After
    public void tearDown() {
        mDeviceImpl.close();
    }

    @Test
    public void getDeviceIdForDisplayId_invalidDisplayId_returnsDefault() {
        assertThat(mVdm.getDeviceIdForDisplayId(Display.INVALID_DISPLAY))
                .isEqualTo(DEVICE_ID_DEFAULT);
        assertThat(mLocalService.getDeviceIdForDisplayId(Display.INVALID_DISPLAY))
                .isEqualTo(DEVICE_ID_DEFAULT);
    }

    @Test
    public void getDeviceIdForDisplayId_defaultDisplayId_returnsDefault() {
        assertThat(mVdm.getDeviceIdForDisplayId(Display.DEFAULT_DISPLAY))
                .isEqualTo(DEVICE_ID_DEFAULT);
        assertThat(mLocalService.getDeviceIdForDisplayId(Display.DEFAULT_DISPLAY))
                .isEqualTo(DEVICE_ID_DEFAULT);
    }

    @Test
    public void getDeviceIdForDisplayId_nonExistentDisplayId_returnsDefault() {
        assertThat(mVdm.getDeviceIdForDisplayId(NON_EXISTENT_DISPLAY_ID))
                .isEqualTo(DEVICE_ID_DEFAULT);
        assertThat(mLocalService.getDeviceIdForDisplayId(NON_EXISTENT_DISPLAY_ID))
                .isEqualTo(DEVICE_ID_DEFAULT);
    }

    @Test
    public void getDeviceIdForDisplayId_withValidVirtualDisplayId_returnsDeviceId() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        assertThat(mVdm.getDeviceIdForDisplayId(DISPLAY_ID_1))
                .isEqualTo(mDeviceImpl.getDeviceId());
        assertThat(mLocalService.getDeviceIdForDisplayId(DISPLAY_ID_1))
                .isEqualTo(mDeviceImpl.getDeviceId());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void getDeviceIdForDisplayId_computerControlDevice_withoutPermission_returnsDefault() {
        VirtualDeviceImpl device = createComputerControlVirtualDevice();
        addVirtualDisplay(device, DISPLAY_ID_1);

        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());

        assertThat(mVdm.getDeviceIdForDisplayId(DISPLAY_ID_1)).isEqualTo(Context.DEVICE_ID_DEFAULT);
        assertThat(mLocalService.getDeviceIdForDisplayId(DISPLAY_ID_1))
                .isEqualTo(device.getDeviceId());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void getDeviceIdForDisplayId_computerControlDevice_withPermission_returnsDeviceId() {
        VirtualDeviceImpl device = createComputerControlVirtualDevice();
        addVirtualDisplay(device, DISPLAY_ID_1);

        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());

        assertThat(mVdm.getDeviceIdForDisplayId(DISPLAY_ID_1)).isEqualTo(device.getDeviceId());
        assertThat(mLocalService.getDeviceIdForDisplayId(DISPLAY_ID_1))
                .isEqualTo(device.getDeviceId());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void getDeviceIdForDisplayId_computerControlDevice_recents_returnsDeviceId() {
        VirtualDeviceImpl device = createComputerControlVirtualDevice();
        addVirtualDisplay(device, DISPLAY_ID_1);

        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());
        doReturn(true).when(mActivityTaskManagerInternalMock).isCallerRecents(anyInt());

        assertThat(mVdm.getDeviceIdForDisplayId(DISPLAY_ID_1)).isEqualTo(device.getDeviceId());
        assertThat(mLocalService.getDeviceIdForDisplayId(DISPLAY_ID_1))
                .isEqualTo(device.getDeviceId());
    }

    @Test
    @DisableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void getDeviceIdForDisplayId_computerControlDevice_flagDisabled_returnsDeviceId() {
        VirtualDeviceImpl device = createComputerControlVirtualDevice();
        addVirtualDisplay(device, DISPLAY_ID_1);

        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());

        assertThat(mVdm.getDeviceIdForDisplayId(DISPLAY_ID_1)).isEqualTo(device.getDeviceId());
        assertThat(mLocalService.getDeviceIdForDisplayId(DISPLAY_ID_1))
                .isEqualTo(device.getDeviceId());
    }

    @Test
    public void isDeviceIdValid_invalidDeviceId_returnsFalse() {
        assertThat(mVdm.isValidVirtualDeviceId(DEVICE_ID_INVALID)).isFalse();
        assertThat(mLocalService.isValidVirtualDeviceId(DEVICE_ID_INVALID)).isFalse();
    }

    @Test
    public void isDeviceIdValid_defaultDeviceId_returnsFalse() {
        assertThat(mVdm.isValidVirtualDeviceId(DEVICE_ID_DEFAULT)).isFalse();
        assertThat(mLocalService.isValidVirtualDeviceId(DEVICE_ID_DEFAULT)).isFalse();
    }

    @Test
    public void isDeviceIdValid_validVirtualDeviceId_returnsTrue() {
        assertThat(mVdm.isValidVirtualDeviceId(mDeviceImpl.getDeviceId())).isTrue();
        assertThat(mLocalService.isValidVirtualDeviceId(mDeviceImpl.getDeviceId())).isTrue();
    }

    @Test
    public void isDeviceIdValid_nonExistentDeviceId_returnsFalse() {
        assertThat(mVdm.isValidVirtualDeviceId(mDeviceImpl.getDeviceId() + 1)).isFalse();
        assertThat(mLocalService.isValidVirtualDeviceId(mDeviceImpl.getDeviceId() + 1)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void isDeviceIdValid_computerControlDevice_withoutPermission_returnsFalse() {
        VirtualDeviceImpl device = createComputerControlVirtualDevice();

        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());

        // The public API should hide the device
        assertThat(mVdm.isValidVirtualDeviceId(device.getDeviceId())).isFalse();
        // The internal local service should still consider it valid
        assertThat(mLocalService.isValidVirtualDeviceId(device.getDeviceId())).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void isDeviceIdValid_computerControlDevice_withPermission_returnsTrue() {
        VirtualDeviceImpl device = createComputerControlVirtualDevice();
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());

        assertThat(mVdm.isValidVirtualDeviceId(device.getDeviceId())).isTrue();
        assertThat(mLocalService.isValidVirtualDeviceId(device.getDeviceId())).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void isDeviceIdValid_computerControlDevice_recents_returnsTrue() {
        VirtualDeviceImpl device = createComputerControlVirtualDevice();
        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());
        doReturn(true).when(mActivityTaskManagerInternalMock).isCallerRecents(anyInt());

        assertThat(mVdm.isValidVirtualDeviceId(device.getDeviceId())).isTrue();
        assertThat(mLocalService.isValidVirtualDeviceId(device.getDeviceId())).isTrue();
    }

    @Test
    @DisableFlags(Flags.FLAG_NORMALIZE_COMPUTER_CONTROL)
    public void isDeviceIdValid_computerControlDevice_flagDisabled_returnsTrue() {
        // Verifies that the device is visible when the normalization flag is disabled
        VirtualDeviceImpl ccDevice = createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_1,
                new VirtualDeviceParams.Builder().setBlockedActivities(BLOCKED_ACTIVITIES).build(),
                VirtualDevice.DEVICE_PROFILE_COMPUTER_CONTROL);

        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext).checkPermission(eq("android.permission.ACCESS_ALL_VIRTUAL_DEVICES"),
                        anyInt(), anyInt());

        assertThat(mVdm.isValidVirtualDeviceId(ccDevice.getDeviceId())).isTrue();
        assertThat(mLocalService.isValidVirtualDeviceId(ccDevice.getDeviceId())).isTrue();
    }

    @Test
    public void getDevicePolicy_invalidDeviceId_returnsInvalid() {
        assertThat(mVdm.getDevicePolicy(DEVICE_ID_INVALID, POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_INVALID);
        assertThat(mVdmNative.getDevicePolicy(DEVICE_ID_INVALID, POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_INVALID);
    }

    @Test
    public void getDevicePolicy_defaultDeviceId_returnsDefault() {
        assertThat(mVdm.getDevicePolicy(DEVICE_ID_DEFAULT, POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_DEFAULT);
        assertThat(mVdmNative.getDevicePolicy(DEVICE_ID_DEFAULT, POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_DEFAULT);
    }

    @Test
    public void getDevicePolicy_nonExistentDeviceId_returnsInvalid() {
        assertThat(mVdm.getDevicePolicy(mDeviceImpl.getDeviceId() + 1, POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_INVALID);
        assertThat(mVdmNative.getDevicePolicy(mDeviceImpl.getDeviceId() + 1, POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_INVALID);
    }

    @Test
    public void getDevicePolicy_unspecifiedPolicy_returnsDefault() {
        assertThat(mVdm.getDevicePolicy(mDeviceImpl.getDeviceId(), POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_DEFAULT);
        assertThat(mVdmNative.getDevicePolicy(mDeviceImpl.getDeviceId(), POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_DEFAULT);
    }

    @Test
    public void getDevicePolicy_returnsCustom() {
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setDevicePolicy(POLICY_TYPE_SENSORS, DEVICE_POLICY_CUSTOM)
                .build();
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);

        assertThat(mVdm.getDevicePolicy(mDeviceImpl.getDeviceId(), POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_CUSTOM);
        assertThat(mVdmNative.getDevicePolicy(mDeviceImpl.getDeviceId(), POLICY_TYPE_SENSORS))
                .isEqualTo(DEVICE_POLICY_CUSTOM);
    }

    @Test
    public void getDevicePolicy_defaultRecentsPolicy_gwpcCanShowRecentsOnHostDevice() {
        VirtualDeviceParams params = new VirtualDeviceParams.Builder().build();
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        GenericWindowPolicyController gwpc =
                mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1);
        assertThat(gwpc.canShowTasksInHostDeviceRecents()).isTrue();
    }

    @Test
    public void getDevicePolicy_customRecentsPolicy_gwpcCannotShowRecentsOnHostDevice() {
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setDevicePolicy(POLICY_TYPE_RECENTS, DEVICE_POLICY_CUSTOM)
                .build();
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);

        GenericWindowPolicyController gwpc =
                mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1);
        assertThat(gwpc.canShowTasksInHostDeviceRecents()).isFalse();
    }

    @Test
    public void getDevicePolicy_customRecentsPolicy_untrustedDisplaygwpcShowsRecentsOnHostDevice() {
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setDevicePolicy(POLICY_TYPE_RECENTS, DEVICE_POLICY_CUSTOM)
                .build();
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        GenericWindowPolicyController gwpc =
                mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1);
        assertThat(gwpc.canShowTasksInHostDeviceRecents()).isTrue();
    }

    @Test
    public void allowedUsers_nearbyStreamingNotControlled_onlyAllowedUsers() {
        when(mUserManager.getAllProfiles()).thenReturn(
                List.of(UserHandle.of(10), UserHandle.of(20), UserHandle.of(30)));
        when(mDevicePolicyManagerMock.getNearbyAppStreamingPolicy(anyInt()))
                .thenReturn(NEARBY_STREAMING_NOT_CONTROLLED_BY_POLICY);
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setAllowedUsers(Set.of(UserHandle.of(10), UserHandle.of(20))) // 30 not allowed
                .build();
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        assertThat(isUserAllowed(DISPLAY_ID_1, 10)).isTrue();
        assertThat(isUserAllowed(DISPLAY_ID_1, 20)).isTrue();
        assertThat(isUserAllowed(DISPLAY_ID_1, 30)).isFalse();
    }

    @Test
    public void allowedUsers_nearbyStreamingSameManagedAccountOnly_onlyAllowedMatchingAccount() {
        when(mUserManager.getAllProfiles()).thenReturn(
                List.of(UserHandle.of(10), UserHandle.of(20), UserHandle.of(30)));
        when(mDevicePolicyManagerMock.getNearbyAppStreamingPolicy(anyInt()))
                .thenReturn(NEARBY_STREAMING_SAME_MANAGED_ACCOUNT_ONLY);
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setAllowedUsers(Set.of(UserHandle.of(10), UserHandle.of(20))) // 30 not allowed
                .setUsersWithMatchingAccounts(
                        Set.of(UserHandle.of(10), UserHandle.of(30))) // 20 not allowed
                .build();
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        assertThat(isUserAllowed(DISPLAY_ID_1, 10)).isTrue();
        assertThat(isUserAllowed(DISPLAY_ID_1, 20)).isFalse();
        assertThat(isUserAllowed(DISPLAY_ID_1, 30)).isFalse();
    }

    @Test
    public void allowedUsers_allowedUsersEmpty_allUsersAllowed() {
        when(mUserManager.getAllProfiles()).thenReturn(
                List.of(UserHandle.of(10), UserHandle.of(20), UserHandle.of(30)));
        when(mDevicePolicyManagerMock.getNearbyAppStreamingPolicy(anyInt()))
                .thenReturn(NEARBY_STREAMING_NOT_CONTROLLED_BY_POLICY);
        VirtualDeviceParams params = new VirtualDeviceParams.Builder().build();
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        assertThat(isUserAllowed(DISPLAY_ID_1, 10)).isTrue();
        assertThat(isUserAllowed(DISPLAY_ID_1, 20)).isTrue();
        assertThat(isUserAllowed(DISPLAY_ID_1, 30)).isTrue();
    }

    @Test
    public void allowedUsers_systemOwnerWithClientAttributionSource_includesBothProfiles() {
        when(mUserManager.getAllProfiles()).thenReturn(List.of(UserHandle.of(0)));
        Context clientContext = spy(new ContextWrapper(mContext));
        UserManager clientUserManager = mock(UserManager.class);
        doReturn(clientContext).when(mContext)
                .createContextAsUser(eq(UserHandle.of(10)), anyInt());
        doReturn(clientUserManager).when(clientContext).getSystemService(Context.USER_SERVICE);
        doReturn(mDevicePolicyManagerMock).when(clientContext)
                .getSystemService(Context.DEVICE_POLICY_SERVICE);
        when(clientUserManager.getAllProfiles()).thenReturn(
                List.of(UserHandle.of(10), UserHandle.of(11)));
        when(mDevicePolicyManagerMock.getNearbyAppStreamingPolicy(anyInt()))
                .thenReturn(NEARBY_STREAMING_NOT_CONTROLLED_BY_POLICY);

        AttributionSource clientAttributionSource = new AttributionSource(
                UserHandle.getUid(10, 1000), VIRTUAL_DEVICE_OWNER_PACKAGE, null);
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setClientAttributionSource(clientAttributionSource)
                .build();
        VirtualDeviceImpl device =
                createVirtualDevice(VIRTUAL_DEVICE_ID_2, Process.SYSTEM_UID, params);

        assertThat(device.getAllowedUserHandles()).containsExactly(
                UserHandle.of(0), UserHandle.of(10), UserHandle.of(11));
    }

    @Test
    public void deviceOwner_cannotMessWithAnotherDeviceTheyDoNotOwn() {
        VirtualDeviceImpl unownedDevice =
                createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_2);

        // The arguments don't matter, the owner uid check is always the first statement.
        assertThrows(SecurityException.class, () -> unownedDevice.goToSleep());
        assertThrows(SecurityException.class, () -> unownedDevice.wakeUp());

        assertThrows(SecurityException.class,
                () -> unownedDevice.launchPendingIntent(0, null, null));
        assertThrows(SecurityException.class,
                () -> unownedDevice.registerIntentInterceptor(null, null));
        assertThrows(SecurityException.class,
                () -> unownedDevice.unregisterIntentInterceptor(null));

        assertThrows(SecurityException.class,
                () -> unownedDevice.addActivityPolicyExemption(null));
        assertThrows(SecurityException.class,
                () -> unownedDevice.removeActivityPolicyExemption(null));
        assertThrows(SecurityException.class, () -> unownedDevice.setDevicePolicy(0, 0));
        assertThrows(SecurityException.class,
                () -> unownedDevice.setDevicePolicyForDisplay(0, 0, 0));
        assertThrows(SecurityException.class, () -> unownedDevice.setDisplayImePolicy(0, 0));

        assertThrows(SecurityException.class, () -> unownedDevice.registerVirtualCamera(null));
        assertThrows(SecurityException.class, () -> unownedDevice.unregisterVirtualCamera(null));

        assertThrows(SecurityException.class,
                () -> unownedDevice.onAudioSessionStarting(0, null, null));
        assertThrows(SecurityException.class, () -> unownedDevice.onAudioSessionEnded());

        assertThrows(SecurityException.class, () -> unownedDevice.createVirtualDisplay(null, null));
        assertThrows(SecurityException.class, () -> unownedDevice.createVirtualDpad(null, null));
        assertThrows(SecurityException.class, () -> unownedDevice.createVirtualMouse(null, null));
        assertThrows(SecurityException.class,
                () -> unownedDevice.createVirtualTouchscreen(null, null));
        assertThrows(SecurityException.class,
                () -> unownedDevice.createVirtualNavigationTouchpad(null, null));
        assertThrows(SecurityException.class, () -> unownedDevice.createVirtualStylus(null, null));
        assertThrows(SecurityException.class,
                () -> unownedDevice.createVirtualRotaryEncoder(null, null));
        assertThrows(SecurityException.class, () -> unownedDevice.setShowPointerIcon(true));

        assertThrows(SecurityException.class, () -> unownedDevice.getVirtualSensorList());
        assertThrows(SecurityException.class, () -> unownedDevice.sendSensorEvent(null, null));
    }

    @Test
    public void getDeviceOwnerUid_oneDevice_returnsCorrectId() {
        int ownerUid = mLocalService.getDeviceOwnerUid(mDeviceImpl.getDeviceId());
        assertThat(ownerUid).isEqualTo(mDeviceImpl.getOwnerUid());
    }

    @Test
    public void getDeviceOwnerUid_twoDevices_returnsCorrectId() {
        createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_2);

        int secondDeviceOwner = mLocalService.getDeviceOwnerUid(VIRTUAL_DEVICE_ID_2);
        assertThat(secondDeviceOwner).isEqualTo(DEVICE_OWNER_UID_2);

        int firstDeviceOwner = mLocalService.getDeviceOwnerUid(VIRTUAL_DEVICE_ID_1);
        assertThat(firstDeviceOwner).isEqualTo(DEVICE_OWNER_UID_1);
    }

    @Test
    public void getDeviceOwnerUid_nonExistentDevice_returnsInvalidUid() {
        int nonExistentDeviceId = DEVICE_ID_DEFAULT;
        int ownerUid = mLocalService.getDeviceOwnerUid(nonExistentDeviceId);
        assertThat(ownerUid).isEqualTo(Process.INVALID_UID);
    }

    @Test
    public void getVirtualSensor_defaultDeviceId_returnsNull() {
        assertThat(mLocalService.getVirtualSensor(DEVICE_ID_DEFAULT, SENSOR_HANDLE)).isNull();
    }

    @Test
    public void getVirtualSensor_invalidDeviceId_returnsNull() {
        assertThat(mLocalService.getVirtualSensor(DEVICE_ID_INVALID, SENSOR_HANDLE)).isNull();
    }

    @Test
    public void getVirtualSensor_noSensors_returnsNull() {
        assertThat(mLocalService.getVirtualSensor(VIRTUAL_DEVICE_ID_1, SENSOR_HANDLE)).isNull();
    }

    @Test
    public void getVirtualSensor_returnsCorrectSensor() {
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setDevicePolicy(POLICY_TYPE_SENSORS, DEVICE_POLICY_CUSTOM)
                .addVirtualSensorConfig(
                        new VirtualSensorConfig.Builder(Sensor.TYPE_ACCELEROMETER, DEVICE_NAME_1)
                                .build())
                .setVirtualSensorCallback(BackgroundThread.getExecutor(), mSensorCallback)
                .build();

        doReturn(SENSOR_HANDLE).when(mSensorManagerInternalMock).createRuntimeSensor(
                anyInt(), anyInt(), anyString(), anyString(), anyFloat(), anyFloat(), anyFloat(),
                anyInt(), anyInt(), anyInt(), any());
        mDeviceImpl.close();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);

        VirtualSensor sensor = mLocalService.getVirtualSensor(VIRTUAL_DEVICE_ID_1, SENSOR_HANDLE);
        assertThat(sensor).isNotNull();
        assertThat(sensor.getDeviceId()).isEqualTo(VIRTUAL_DEVICE_ID_1);
        assertThat(sensor.getHandle()).isEqualTo(SENSOR_HANDLE);
        assertThat(sensor.getType()).isEqualTo(Sensor.TYPE_ACCELEROMETER);
    }

    @Test
    public void testIsInputDeviceOwnedByVirtualDevice() throws RemoteException {
        when(mVirtualMouse.getInputDeviceId()).thenReturn(INPUT_DEVICE_ID);

        assertThat(mLocalService.isInputDeviceOwnedByVirtualDevice(INPUT_DEVICE_ID)).isFalse();

        mInputController.createMouse(BINDER, MOUSE_CONFIG.getAidlConfig());
        assertThat(mLocalService.isInputDeviceOwnedByVirtualDevice(INPUT_DEVICE_ID)).isTrue();

        mInputController.removeDeviceForTesting(BINDER);
        assertThat(mLocalService.isInputDeviceOwnedByVirtualDevice(INPUT_DEVICE_ID)).isFalse();
    }

    @Test
    public void getDeviceIdsForUid_noRunningApps_returnsNull() {
        assertThat(mLocalService.getDeviceIdsForUid(UID_1)).isEmpty();
        assertThat(mVdmNative.getDeviceIdsForUid(UID_1)).isEmpty();
    }

    @Test
    public void getDeviceIdsForUid_differentUidOnDevice_returnsNull() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_2, PACKAGE_2)));

        assertThat(mLocalService.getDeviceIdsForUid(UID_1)).isEmpty();
        assertThat(mVdmNative.getDeviceIdsForUid(UID_1)).isEmpty();
    }

    @Test
    public void getDeviceIdsForUid_oneUidOnDevice_returnsCorrectId() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));

        int deviceId = mDeviceImpl.getDeviceId();
        assertThat(mLocalService.getDeviceIdsForUid(UID_1)).containsExactly(deviceId);
        assertThat(mVdmNative.getDeviceIdsForUid(UID_1)).asList().containsExactly(deviceId);
    }

    @Test
    public void getDeviceIdsForUid_twoUidsOnDevice_returnsCorrectId() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1), new Pair<>(UID_2, PACKAGE_2)));

        int deviceId = mDeviceImpl.getDeviceId();
        assertThat(mLocalService.getDeviceIdsForUid(UID_1)).containsExactly(deviceId);
        assertThat(mVdmNative.getDeviceIdsForUid(UID_1)).asList().containsExactly(deviceId);
    }

    @Test
    public void getDeviceIdsForUid_twoDevicesUidOnOne_returnsCorrectId() {
        VirtualDeviceImpl secondDevice = createVirtualDevice(VIRTUAL_DEVICE_ID_2,
                DEVICE_OWNER_UID_1);
        addVirtualDisplay(secondDevice, DISPLAY_ID_2);

        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));

        int deviceId = secondDevice.getDeviceId();
        assertThat(mLocalService.getDeviceIdsForUid(UID_1)).containsExactly(deviceId);
        assertThat(mVdmNative.getDeviceIdsForUid(UID_1)).asList().containsExactly(deviceId);
    }

    @Test
    public void getDeviceIdsForUid_twoDevicesUidOnBoth_returnsCorrectId() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        VirtualDeviceImpl secondDevice = createVirtualDevice(VIRTUAL_DEVICE_ID_2,
                DEVICE_OWNER_UID_1);
        addVirtualDisplay(secondDevice, DISPLAY_ID_2);

        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1), new Pair<>(UID_2, PACKAGE_2)));

        assertThat(mLocalService.getDeviceIdsForUid(UID_1)).containsExactly(
                mDeviceImpl.getDeviceId(), secondDevice.getDeviceId());
        assertThat(mVdmNative.getDeviceIdsForUid(UID_1)).asList().containsExactly(
                mDeviceImpl.getDeviceId(), secondDevice.getDeviceId());
    }

    @Test
    public void getPreferredLocaleListForApp_keyboardAttached_returnLocaleHints() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);
        mDeviceImpl.createVirtualKeyboard(KEYBOARD_CONFIG.getAidlConfig(), BINDER);

        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));

        LocaleList localeList = mLocalService.getPreferredLocaleListForUid(UID_1);
        assertThat(localeList).isEqualTo(
                LocaleList.forLanguageTags(KEYBOARD_CONFIG.getAidlConfig().languageTag));
    }

    @Test
    public void getPreferredLocaleListForApp_noKeyboardAttached_nullLocaleHints() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));

        // no preceding call to createVirtualKeyboard()
        assertThat(mLocalService.getPreferredLocaleListForUid(UID_1)).isNull();
    }

    @Test
    public void getPreferredLocaleListForApp_appOnMultipleVD_localeOnFirstVDReturned() {
        VirtualDeviceImpl secondDevice = createVirtualDevice(VIRTUAL_DEVICE_ID_2,
                DEVICE_OWNER_UID_1);
        Binder secondBinder = new Binder("secondBinder");
        VirtualKeyboardConfig firstKeyboardConfig =
                new VirtualKeyboardConfig.Builder()
                        .setVendorId(VENDOR_ID)
                        .setProductId(PRODUCT_ID)
                        .setInputDeviceName(DEVICE_NAME_1)
                        .setAssociatedDisplayId(DISPLAY_ID_1)
                        .setLanguageTag("zh-CN")
                        .build();
        VirtualKeyboardConfig secondKeyboardConfig =
                new VirtualKeyboardConfig.Builder()
                        .setVendorId(VENDOR_ID)
                        .setProductId(PRODUCT_ID)
                        .setInputDeviceName(DEVICE_NAME_2)
                        .setAssociatedDisplayId(DISPLAY_ID_2)
                        .setLanguageTag("fr-FR")
                        .build();

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);
        addVirtualDisplay(secondDevice, DISPLAY_ID_2, Display.FLAG_TRUSTED);

        when(mInputManagerInternalMock.createVirtualKeyboard(eq(secondBinder), any()))
                .thenReturn(mVirtualKeyboard);

        mDeviceImpl.createVirtualKeyboard(firstKeyboardConfig.getAidlConfig(), BINDER);
        secondDevice.createVirtualKeyboard(secondKeyboardConfig.getAidlConfig(), secondBinder);

        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));

        LocaleList localeList = mLocalService.getPreferredLocaleListForUid(UID_1);
        assertThat(localeList).isEqualTo(
                LocaleList.forLanguageTags(firstKeyboardConfig.getAidlConfig().languageTag));
    }

    @Test
    public void cameraAccessController_observerCountUpdated() {
        assertThat(mCameraAccessController.getObserverCount()).isEqualTo(1);

        VirtualDeviceImpl secondDevice =
                createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_1);
        assertThat(mCameraAccessController.getObserverCount()).isEqualTo(2);

        mDeviceImpl.close();
        assertThat(mCameraAccessController.getObserverCount()).isEqualTo(1);

        secondDevice.close();
        assertThat(mCameraAccessController.getObserverCount()).isEqualTo(0);
    }

    @Test
    public void onVirtualDisplayRemovedLocked_doesNotThrowException() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        // This call should not throw any exceptions.
        mDeviceImpl.onVirtualDisplayRemoved(DISPLAY_ID_1);
    }

    @Test
    public void onPersistentDeviceIdsRemoved_listenersNotified() {
        mLocalService.registerPersistentDeviceIdRemovedListener(mPersistentDeviceIdRemovedListener);
        mVdms.onPersistentDeviceIdsRemoved(Set.of(mDeviceImpl.getPersistentDeviceId()));
        TestableLooper.get(this).processAllMessages();

        verify(mPersistentDeviceIdRemovedListener).accept(mDeviceImpl.getPersistentDeviceId());
    }

    @Test
    public void onCdmAssociationsChanged_persistentDeviceIdRemovedListenersNotified() {
        mLocalService.registerPersistentDeviceIdRemovedListener(mPersistentDeviceIdRemovedListener);
        mVdms.onCdmAssociationsChanged(List.of(mAssociationInfo));
        TestableLooper.get(this).processAllMessages();

        mVdms.onCdmAssociationsChanged(List.of(
                createAssociationInfo(2, AssociationRequest.DEVICE_PROFILE_APP_STREAMING),
                createAssociationInfo(3, AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION),
                createAssociationInfo(4, AssociationRequest.DEVICE_PROFILE_WATCH)));
        TestableLooper.get(this).processAllMessages();

        verify(mPersistentDeviceIdRemovedListener).accept(mDeviceImpl.getPersistentDeviceId());

        mVdms.onCdmAssociationsChanged(Collections.emptyList());
        TestableLooper.get(this).processAllMessages();

        verify(mPersistentDeviceIdRemovedListener)
                .accept(VirtualDeviceImpl.createPersistentDeviceId(2));
        verify(mPersistentDeviceIdRemovedListener)
                .accept(VirtualDeviceImpl.createPersistentDeviceId(3));
        verifyNoMoreInteractions(mPersistentDeviceIdRemovedListener);
    }

    @Test
    public void getAllPersistentDeviceIds_respectsCurrentAssociations() {
        mVdms.onCdmAssociationsChanged(List.of(mAssociationInfo));
        TestableLooper.get(this).processAllMessages();

        assertThat(mLocalService.getAllPersistentDeviceIds())
                .containsExactly(mDeviceImpl.getPersistentDeviceId());

        mVdms.onCdmAssociationsChanged(List.of(
                createAssociationInfo(2, AssociationRequest.DEVICE_PROFILE_APP_STREAMING),
                createAssociationInfo(3, AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION),
                createAssociationInfo(4, AssociationRequest.DEVICE_PROFILE_WATCH)));
        TestableLooper.get(this).processAllMessages();

        assertThat(mLocalService.getAllPersistentDeviceIds()).containsExactly(
                VirtualDeviceImpl.createPersistentDeviceId(2),
                VirtualDeviceImpl.createPersistentDeviceId(3));

        mVdms.onCdmAssociationsChanged(Collections.emptyList());
        TestableLooper.get(this).processAllMessages();

        assertThat(mLocalService.getAllPersistentDeviceIds()).isEmpty();
    }

    @Test
    public void getAllPersistentDeviceIds_crossUser_notVisibleWithoutPermission() {
        AssociationInfo crossUserAssociation = new AssociationInfo.Builder(
                2, /* userId= */ 10, /* packageName= */ null)
                .setDeviceMacAddress(MacAddress.BROADCAST_ADDRESS)
                .setDisplayName("Cross User")
                .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_APP_STREAMING)
                .setSelfManaged(true)
                .build();
        mVdms.onCdmAssociationsChanged(List.of(crossUserAssociation));
        TestableLooper.get(this).processAllMessages();

        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS),
                        eq(-1), anyInt());
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                        eq(-1), anyInt());

        assertThat(mVdm.getAllPersistentDeviceIds()).isEmpty();
    }

    @Test
    public void getAllPersistentDeviceIds_crossUser_visibleWithPermission() {
        AssociationInfo crossUserAssociation = new AssociationInfo.Builder(
                2, /* userId= */ 10, /* packageName= */ null)
                .setDeviceMacAddress(MacAddress.BROADCAST_ADDRESS)
                .setDisplayName("Cross User")
                .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_APP_STREAMING)
                .setSelfManaged(true)
                .build();
        mVdms.onCdmAssociationsChanged(List.of(crossUserAssociation));
        TestableLooper.get(this).processAllMessages();

        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS),
                        eq(-1), anyInt());
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                        eq(-1), anyInt());

        assertThat(mVdm.getAllPersistentDeviceIds()).containsExactly(
                VirtualDeviceImpl.createPersistentDeviceId(2));
    }

    @Test
    public void getDisplayNameForPersistentDeviceId_nonExistentPeristentId_returnsNull() {
        assertThat(mVdm.getDisplayNameForPersistentDeviceId("nonExistentPersistentId")).isNull();
    }

    @Test
    public void getDisplayNameForPersistentDeviceId_defaultDevicePeristentId_returnsNull() {
        assertThat(mVdm.getDisplayNameForPersistentDeviceId(
                VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT))
                .isNull();
    }

    @Test
    public void getDisplayNameForPersistentDeviceId_validVirtualDevice_returnsCorrectId() {
        mVdms.onCdmAssociationsChanged(List.of(mAssociationInfo));
        CharSequence persistentIdDisplayName =
                mVdm.getDisplayNameForPersistentDeviceId(mDeviceImpl.getPersistentDeviceId());
        assertThat(persistentIdDisplayName.toString())
                .isEqualTo(mAssociationInfo.getDisplayName().toString());
    }

    @Test
    public void getDisplayNameForPersistentDeviceId_noVirtualDevice_returnsCorrectId() {
        CharSequence displayName = "New display name for the new association";
        mVdms.onCdmAssociationsChanged(List.of(
                createAssociationInfo(2, AssociationRequest.DEVICE_PROFILE_APP_STREAMING,
                        displayName)));

        CharSequence persistentIdDisplayName =
                mVdm.getDisplayNameForPersistentDeviceId(
                        VirtualDeviceImpl.createPersistentDeviceId(2));
        assertThat(persistentIdDisplayName.toString()).isEqualTo(displayName.toString());
    }

    @Test
    public void getDisplayNameForPersistentDeviceId_crossUser_notVisibleWithoutPermission() {
        AssociationInfo crossUserAssociation = new AssociationInfo.Builder(
                2, /* userId= */ 10, /* packageName= */ null)
                .setDeviceMacAddress(MacAddress.BROADCAST_ADDRESS)
                .setDisplayName("Cross User")
                .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_APP_STREAMING)
                .setSelfManaged(true)
                .build();
        mVdms.onCdmAssociationsChanged(List.of(crossUserAssociation));
        TestableLooper.get(this).processAllMessages();

        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS),
                        eq(-1), anyInt());
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                        eq(-1), anyInt());

        assertThat(mVdm.getDisplayNameForPersistentDeviceId(
                VirtualDeviceImpl.createPersistentDeviceId(2))).isNull();
    }

    @Test
    public void getDisplayNameForPersistentDeviceId_crossUser_visibleWithPermission() {
        AssociationInfo crossUserAssociation = new AssociationInfo.Builder(
                2, /* userId= */ 10, /* packageName= */ null)
                .setDeviceMacAddress(MacAddress.BROADCAST_ADDRESS)
                .setDisplayName("Cross User")
                .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_APP_STREAMING)
                .setSelfManaged(true)
                .build();
        mVdms.onCdmAssociationsChanged(List.of(crossUserAssociation));
        TestableLooper.get(this).processAllMessages();

        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS),
                        eq(-1), anyInt());
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(eq(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                        eq(-1), anyInt());

        assertThat(mVdm.getDisplayNameForPersistentDeviceId(
                VirtualDeviceImpl.createPersistentDeviceId(2)).toString()).isEqualTo("Cross User");
    }

    @Test
    public void onAppsOnVirtualDeviceChanged_singleVirtualDevice_listenersNotified() {
        ArraySet<Integer> uids = new ArraySet<>(Arrays.asList(UID_1, UID_2));
        ArraySet<Pair<Integer, String>> packageUids = new ArraySet<>(Arrays.asList(
                new Pair<>(UID_1, PACKAGE_1), new Pair<>(UID_2, PACKAGE_2)));
        mLocalService.registerAppsOnVirtualDeviceListener(mAppsOnVirtualDeviceListener);

        mVdms.onRunningAppsChanged(
                mDeviceImpl.getDeviceId(), VIRTUAL_DEVICE_OWNER_PACKAGE, uids, packageUids);
        TestableLooper.get(this).processAllMessages();

        verify(mAppsOnVirtualDeviceListener).onAppsRunningOnVirtualDeviceChanged(
                mDeviceImpl.getDeviceId(), uids);
    }

    @Test
    public void onVirtualDisplayCreatedLocked_notTrustedDisplay_noWakeLockIsAcquired()
            throws RemoteException {
        verify(mIPowerManagerMock, never()).acquireWakeLock(any(Binder.class), anyInt(),
                nullable(String.class), nullable(String.class), nullable(WorkSource.class),
                nullable(String.class), anyInt(), eq(null));
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        TestableLooper.get(this).processAllMessages();
        verify(mIPowerManagerMock, never()).acquireWakeLock(any(Binder.class), anyInt(),
                nullable(String.class), nullable(String.class), nullable(WorkSource.class),
                nullable(String.class), anyInt(), eq(null));
    }

    @Test
    public void onVirtualDisplayCreated_allowsContentModeSwitch_setsEmptySupportedWindowingModes() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_2, Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_2);
        assertThat(gwpc.isWindowingModeSupported(WINDOWING_MODE_PINNED))
                .isTrue();
        assertThat(gwpc.isWindowingModeSupported(WINDOWING_MODE_FULLSCREEN))
                .isTrue();
    }

    @Test
    public void createVirtualDpad_noDisplay_failsSecurityException() {
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualDpad(DPAD_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualDpad_untrustedDisplay_failsSecurityException() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualDpad(DPAD_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualKeyboard_noDisplay_failsSecurityException() {
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualKeyboard(KEYBOARD_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualKeyboard_untrustedDisplay_failsSecurityException() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualKeyboard(KEYBOARD_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualMouse_noDisplay_failsSecurityException() {
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualMouse(MOUSE_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualMouse_untrustedDisplay_failsSecurityException() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualMouse(MOUSE_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualTouchscreen_noDisplay_failsSecurityException() {
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualTouchscreen(
                        TOUCHSCREEN_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualTouchscreen_untrustedDisplay_failsSecurityException() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualTouchscreen(
                        TOUCHSCREEN_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualNavigationTouchpad_noDisplay_failsSecurityException() {
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualNavigationTouchpad(
                        NAVIGATION_TOUCHPAD_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void createVirtualNavigationTouchpad_untrustedDisplay_failsSecurityException() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.createVirtualNavigationTouchpad(
                        NAVIGATION_TOUCHPAD_CONFIG.getAidlConfig(), BINDER));
    }

    @Test
    public void onAudioSessionStarting_noDisplay_failsSecurityException() {
        assertThrows(SecurityException.class,
                () -> mDeviceImpl.onAudioSessionStarting(
                        DISPLAY_ID_1, mRoutingCallback, mConfigChangedCallback));
    }

    @Test
    public void createVirtualKeyboard_keyboardWithoutExplicitLayoutInfo_localeUpdatedWithDefault() {
        VirtualKeyboardConfig configWithoutExplicitLayoutInfo =
                new VirtualKeyboardConfig.Builder()
                        .setVendorId(VENDOR_ID)
                        .setProductId(PRODUCT_ID)
                        .setInputDeviceName(DEVICE_NAME_1)
                        .setAssociatedDisplayId(DISPLAY_ID_1)
                        .build();

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);
        mDeviceImpl.createVirtualKeyboard(configWithoutExplicitLayoutInfo.getAidlConfig(), BINDER);
        assertThat(mDeviceImpl.getDeviceLocaleList()).isEqualTo(
                LocaleList.forLanguageTags(VirtualKeyboardConfig.DEFAULT_LANGUAGE_TAG));
    }

    @Test
    public void virtualDeviceWithoutKeyboard_noLocaleUpdate() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        // no preceding call to createVirtualKeyboard()
        assertThat(mDeviceImpl.getDeviceLocaleList()).isNull();
    }

    @Test
    public void onAudioSessionStarting_hasVirtualAudioController() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        mDeviceImpl.onAudioSessionStarting(DISPLAY_ID_1, mRoutingCallback, mConfigChangedCallback);

        assertThat(mDeviceImpl.getVirtualAudioControllerForTesting()).isNotNull();
    }

    @Test
    public void onAudioSessionEnded_noVirtualAudioController() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.onAudioSessionStarting(DISPLAY_ID_1, mRoutingCallback, mConfigChangedCallback);

        mDeviceImpl.onAudioSessionEnded();

        assertThat(mDeviceImpl.getVirtualAudioControllerForTesting()).isNull();
    }

    @Test
    public void close_cleanVirtualAudioController() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.onAudioSessionStarting(DISPLAY_ID_1, mRoutingCallback, mConfigChangedCallback);

        mDeviceImpl.close();

        assertThat(mDeviceImpl.getVirtualAudioControllerForTesting()).isNull();
    }

    @Test
    public void close_cleanSensorController() {
        mSensorController.addSensorForTesting(
                BINDER, SENSOR_HANDLE, Sensor.TYPE_ACCELEROMETER, DEVICE_NAME_1);

        mDeviceImpl.close();

        assertThat(mSensorController.getSensorDescriptors()).isEmpty();
        verify(mSensorManagerInternalMock).removeRuntimeSensor(SENSOR_HANDLE);
    }

    @Test
    public void closedDevice_emptyRunningApps_sent() {
        mLocalService.registerAppsOnVirtualDeviceListener(mAppsOnVirtualDeviceListener);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        int deviceId = mDeviceImpl.getDeviceId();
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_2, PACKAGE_2)));
        TestableLooper.get(this).processAllMessages();
        verify(mAppsOnVirtualDeviceListener)
                .onAppsRunningOnVirtualDeviceChanged(deviceId, Sets.newArraySet(UID_2));

        mDeviceImpl.close();
        TestableLooper.get(this).processAllMessages();
        verify(mAppsOnVirtualDeviceListener)
                .onAppsRunningOnVirtualDeviceChanged(deviceId, new ArraySet<>());
    }

    @Test
    public void setShowPointerIcon_setsValueForAllDisplays() {
        when(mInputManagerInternalMock.createVirtualMouse(eq(BINDER), any()))
                .thenReturn(mVirtualMouse);

        addVirtualDisplay(mDeviceImpl, 1, Display.FLAG_TRUSTED);
        addVirtualDisplay(mDeviceImpl, 2, Display.FLAG_TRUSTED);
        addVirtualDisplay(mDeviceImpl, 3, Display.FLAG_TRUSTED);
        VirtualMouseConfig config1 = new VirtualMouseConfig.Builder()
                .setAssociatedDisplayId(1)
                .setInputDeviceName(DEVICE_NAME_1)
                .setVendorId(VENDOR_ID)
                .setProductId(PRODUCT_ID)
                .build();
        VirtualMouseConfig config2 = new VirtualMouseConfig.Builder()
                .setAssociatedDisplayId(2)
                .setInputDeviceName(DEVICE_NAME_2)
                .setVendorId(VENDOR_ID)
                .setProductId(PRODUCT_ID)
                .build();
        VirtualMouseConfig config3 = new VirtualMouseConfig.Builder()
                .setAssociatedDisplayId(3)
                .setInputDeviceName(DEVICE_NAME_3)
                .setVendorId(VENDOR_ID)
                .setProductId(PRODUCT_ID)
                .build();

        mDeviceImpl.createVirtualMouse(config1.getAidlConfig(), BINDER);
        mDeviceImpl.createVirtualMouse(config2.getAidlConfig(), BINDER);
        mDeviceImpl.createVirtualMouse(config3.getAidlConfig(), BINDER);
        clearInvocations(mInputManagerInternalMock);
        mDeviceImpl.setShowPointerIcon(false);

        verify(mInputManagerInternalMock, times(3)).setPointerIconVisible(eq(false), anyInt());
        verify(mInputManagerInternalMock, never()).setPointerIconVisible(eq(true), anyInt());
        mDeviceImpl.setShowPointerIcon(true);
        verify(mInputManagerInternalMock, times(3)).setPointerIconVisible(eq(true), anyInt());
    }

    @Test
    public void setShowPointerIcon_untrustedDisplay_pointerIconIsAlwaysShown() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        clearInvocations(mInputManagerInternalMock);
        mDeviceImpl.setShowPointerIcon(false);
        verify(mInputManagerInternalMock, times(0)).setPointerIconVisible(eq(false), anyInt());
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_UI_MODE)
    @Test
    public void setDisplayUiMode_untrustedDisplay_throws() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class, () -> mDeviceImpl.setDisplayUiMode(
                DISPLAY_ID_1, Configuration.UI_MODE_NIGHT_YES));
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_UI_MODE)
    @Test
    public void setDisplayUiMode_unownedDisplay_throws() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class, () -> mDeviceImpl.setDisplayUiMode(
                Display.DEFAULT_DISPLAY, Configuration.UI_MODE_NIGHT_YES));
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_UI_MODE)
    @Test
    public void setDisplayUiMode_displayReleased_resetUiMode() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);
        mDeviceImpl.setDisplayUiMode(DISPLAY_ID_1, Configuration.UI_MODE_NIGHT_YES);
        verify(mUiModeManagerInternalMock).setDisplayUiMode(
                DISPLAY_ID_1, Configuration.UI_MODE_NIGHT_YES);

        mDeviceImpl.onVirtualDisplayRemoved(DISPLAY_ID_1);
        verify(mUiModeManagerInternalMock).setDisplayUiMode(
                DISPLAY_ID_1, Configuration.UI_MODE_TYPE_UNDEFINED);
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_UI_MODE)
    @Test
    public void setDisplayUiMode_deviceClosed_resetUiMode() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);
        mDeviceImpl.setDisplayUiMode(DISPLAY_ID_1, Configuration.UI_MODE_NIGHT_YES);
        verify(mUiModeManagerInternalMock).setDisplayUiMode(
                DISPLAY_ID_1, Configuration.UI_MODE_NIGHT_YES);

        mDeviceImpl.close();
        verify(mUiModeManagerInternalMock).setDisplayUiMode(
                DISPLAY_ID_1, Configuration.UI_MODE_TYPE_UNDEFINED);
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_THERMAL_STATUS)
    @Test
    public void setThermalStatus_deviceClosed_resetThermalStatus() {
        mDeviceImpl.close();
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setDevicePolicy(POLICY_TYPE_THERMAL, DEVICE_POLICY_CUSTOM)
                .build();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1, params);

        int deviceId = mDeviceImpl.getDeviceId();
        mDeviceImpl.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE);
        verify(mThermalManagerInternalMock).notifyDeviceThermalStatusChanged(
                deviceId, PowerManager.THERMAL_STATUS_MODERATE);

        mDeviceImpl.close();
        verify(mThermalManagerInternalMock).notifyDeviceThermalStatusChanged(
                deviceId, PowerManager.THERMAL_STATUS_INVALID);
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_TOUCH_MODE)
    @Test
    public void setDisplayInTouchMode_untrustedDisplay_throws() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class, () -> mDeviceImpl.setDisplayInTouchMode(
                DISPLAY_ID_1, true));
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_TOUCH_MODE)
    @Test
    public void setDisplayInTouchMode_unownedDisplay_throws() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        assertThrows(SecurityException.class, () -> mDeviceImpl.setDisplayInTouchMode(
                Display.DEFAULT_DISPLAY, true));
    }

    @EnableFlags(Flags.FLAG_DEVICE_AWARE_TOUCH_MODE)
    @Test
    public void setDisplayInTouchMode_setsDisplayInTouchMode() throws Exception {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1, Display.FLAG_TRUSTED);
        mDeviceImpl.setDisplayInTouchMode(DISPLAY_ID_1, true);
        verify(mIWindowManager).setInTouchMode(true, DISPLAY_ID_1);
    }

    @Test
    public void openNonBlockedAppOnVirtualDisplay_succeeds() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_1);
        doNothing().when(mContext).startActivityAsUser(any(), any(), any());

        ActivityInfo activityInfo = getActivityInfo(
                NONBLOCKED_APP_PACKAGE_NAME,
                NONBLOCKED_APP_PACKAGE_NAME,
                /* displayOnRemoteDevices */ true,
                /* targetDisplayCategory */ null);
        Intent blockedAppIntent = BlockedAppStreamingActivity.createIntent(
                activityInfo, mAssociationInfo.getDisplayName());
        gwpc.canActivityBeLaunched(activityInfo, blockedAppIntent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null);
        TestableLooper.get(this).processAllMessages();

        verify(mContext, never()).startActivityAsUser(argThat(intent ->
                intent.filterEquals(blockedAppIntent)), any(), any());
    }

    @Test
    public void openNonBlockedAppOnVirtualDisplay_cannotDisplayOnRemoteDevices_blocked() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_1);
        doNothing().when(mContext).startActivityAsUser(any(), any(), any());

        ActivityInfo activityInfo = getActivityInfo(
                NONBLOCKED_APP_PACKAGE_NAME,
                NONBLOCKED_APP_PACKAGE_NAME,
                /* displayOnRemoteDevices */ false,
                /* targetDisplayCategory */ null);
        Intent blockedAppIntent = BlockedAppStreamingActivity.createIntent(
                activityInfo, mAssociationInfo.getDisplayName());
        gwpc.canActivityBeLaunched(activityInfo, blockedAppIntent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null);
        TestableLooper.get(this).processAllMessages();

        verify(mContext).startActivityAsUser(argThat(intent ->
                intent.filterEquals(blockedAppIntent)), any(), any());
    }

    @Test
    public void openBlockedAppOnVirtualDisplay_blocked() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_1);
        doNothing().when(mContext).startActivityAsUser(any(), any(), any());

        ActivityInfo activityInfo = getActivityInfo(
                BLOCKED_APP_PACKAGE_NAME,
                BLOCKED_APP_PACKAGE_NAME,
                /* displayOnRemoteDevices */ true,
                /* targetDisplayCategory */ null);
        Intent blockedAppIntent = BlockedAppStreamingActivity.createIntent(
                activityInfo, mAssociationInfo.getDisplayName());
        gwpc.canActivityBeLaunched(activityInfo, blockedAppIntent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null);
        TestableLooper.get(this).processAllMessages();

        verify(mContext).startActivityAsUser(argThat(intent ->
                intent.filterEquals(blockedAppIntent)), any(), any());
    }

    @Test
    public void canActivityBeLaunched_activityCanLaunch() {
        Intent intent = new Intent(ACTION_VIEW, Uri.parse(TEST_SITE));
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_1);
        ActivityInfo activityInfo = getActivityInfo(
                NONBLOCKED_APP_PACKAGE_NAME,
                NONBLOCKED_APP_PACKAGE_NAME,
                /* displayOnRemoteDevices */ true,
                /* targetDisplayCategory */ null);
        assertThat(gwpc.canActivityBeLaunched(activityInfo, intent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null))
                .isTrue();
    }

    @Test
    public void canActivityBeLaunched_intentInterceptedWhenRegistered_activityNoLaunch()
            throws RemoteException {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(TEST_SITE));

        IVirtualDeviceIntentInterceptor.Stub interceptor =
                mock(IVirtualDeviceIntentInterceptor.Stub.class);
        doNothing().when(interceptor).onIntentIntercepted(any());
        doReturn(interceptor).when(interceptor).asBinder();
        doReturn(interceptor).when(interceptor).queryLocalInterface(anyString());

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_1);
        ActivityInfo activityInfo = getActivityInfo(
                NONBLOCKED_APP_PACKAGE_NAME,
                NONBLOCKED_APP_PACKAGE_NAME,
                /* displayOnRemoteDevices */ true,
                /* targetDisplayCategory */ null);

        IntentFilter intentFilter = new IntentFilter(Intent.ACTION_VIEW);
        intentFilter.addDataScheme(IntentFilter.SCHEME_HTTP);
        intentFilter.addDataScheme(IntentFilter.SCHEME_HTTPS);

        // register interceptor and intercept intent
        mDeviceImpl.registerIntentInterceptor(interceptor, intentFilter);
        assertThat(gwpc.canActivityBeLaunched(activityInfo, intent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null))
                .isFalse();
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(interceptor).onIntentIntercepted(intentCaptor.capture());
        Intent cIntent = intentCaptor.getValue();
        assertThat(cIntent).isNotNull();
        assertThat(cIntent.getAction()).isEqualTo(Intent.ACTION_VIEW);
        assertThat(cIntent.getData().toString()).isEqualTo(TEST_SITE);

        // unregister interceptor and launch activity
        mDeviceImpl.unregisterIntentInterceptor(interceptor);
        assertThat(gwpc.canActivityBeLaunched(activityInfo, intent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null))
                .isTrue();
    }

    @Test
    public void canActivityBeLaunched_noMatchIntentFilter_activityLaunches()
            throws RemoteException {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("testing"));

        IVirtualDeviceIntentInterceptor.Stub interceptor =
                mock(IVirtualDeviceIntentInterceptor.Stub.class);
        doNothing().when(interceptor).onIntentIntercepted(any());
        doReturn(interceptor).when(interceptor).asBinder();
        doReturn(interceptor).when(interceptor).queryLocalInterface(anyString());

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        GenericWindowPolicyController gwpc = mDeviceImpl.getDisplayWindowPolicyControllerForTest(
                DISPLAY_ID_1);
        ActivityInfo activityInfo = getActivityInfo(
                NONBLOCKED_APP_PACKAGE_NAME,
                NONBLOCKED_APP_PACKAGE_NAME,
                /* displayOnRemoteDevices */ true,
                /* targetDisplayCategory */ null);

        IntentFilter intentFilter = new IntentFilter(Intent.ACTION_VIEW);
        intentFilter.addDataScheme("mailto");

        // register interceptor with different filter
        mDeviceImpl.registerIntentInterceptor(interceptor, intentFilter);

        assertThat(gwpc.canActivityBeLaunched(activityInfo, intent,
                WINDOWING_MODE_FULLSCREEN, DISPLAY_ID_1, /* isNewTask= */ false,
                /* isResultExpected = */ false, /* intentSender= */ null))
                .isTrue();
    }

    @Test
    public void nonRestrictedActivityOnRestrictedVirtualDisplay_startBlockedAlertActivity() {
        Intent blockedAppIntent = createRestrictedActivityBlockedIntent(Set.of("abc"),
                /* targetDisplayCategory= */ null);
        verify(mContext).startActivityAsUser(argThat(intent ->
                intent.filterEquals(blockedAppIntent)), any(), any());
    }

    @Test
    public void restrictedActivityOnRestrictedVirtualDisplay_doesNotStartBlockedAlertActivity() {
        Intent blockedAppIntent = createRestrictedActivityBlockedIntent(Set.of("abc"), "abc");
        verify(mContext, never()).startActivityAsUser(argThat(intent ->
                intent.filterEquals(blockedAppIntent)), any(), any());
    }

    @Test
    public void restrictedActivityOnNonRestrictedVirtualDisplay_startBlockedAlertActivity() {
        Intent blockedAppIntent = createRestrictedActivityBlockedIntent(
                /* displayCategories= */ Set.of(), "abc");
        verify(mContext).startActivityAsUser(argThat(intent ->
                intent.filterEquals(blockedAppIntent)), any(), any());
    }

    @Test
    public void restrictedActivityNonMatchingRestrictedVirtualDisplay_startBlockedAlertActivity() {
        Intent blockedAppIntent = createRestrictedActivityBlockedIntent(Set.of("abc"), "def");
        verify(mContext).startActivityAsUser(argThat(intent ->
                intent.filterEquals(blockedAppIntent)), any(), any());
    }

    @Test
    public void playSoundEffect_callsSoundEffectListener() throws Exception {
        mVdm.playSoundEffect(mDeviceImpl.getDeviceId(), AudioManager.FX_KEY_CLICK);

        verify(mSoundEffectListener).onPlaySoundEffect(AudioManager.FX_KEY_CLICK);
    }

    @Test
    public void getDisplayIdsForDevice_invalidDeviceId_emptyResult() {
        ArraySet<Integer> displayIds = mLocalService.getDisplayIdsForDevice(VIRTUAL_DEVICE_ID_2);
        assertThat(displayIds).isEmpty();
    }

    @Test
    public void getDisplayIdsForDevice_noDisplays_emptyResult() {
        ArraySet<Integer> displayIds = mLocalService.getDisplayIdsForDevice(VIRTUAL_DEVICE_ID_1);
        assertThat(displayIds).isEmpty();
    }

    @Test
    public void getDisplayIdsForDevice_oneDisplay_resultContainsCorrectDisplayId() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        ArraySet<Integer> displayIds = mLocalService.getDisplayIdsForDevice(VIRTUAL_DEVICE_ID_1);
        assertThat(displayIds).containsExactly(DISPLAY_ID_1);
    }

    @Test
    public void getDisplayIdsForDevice_twoDisplays_resultContainsCorrectDisplayIds() {
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_2);
        ArraySet<Integer> displayIds = mLocalService.getDisplayIdsForDevice(VIRTUAL_DEVICE_ID_1);
        assertThat(displayIds).containsExactly(DISPLAY_ID_1, DISPLAY_ID_2);
    }

    @Test
    public void getPersistentIdForDevice_invalidDeviceId_returnsNull() {
        assertThat(mLocalService.getPersistentIdForDevice(DEVICE_ID_INVALID)).isNull();
        assertThat(mLocalService.getPersistentIdForDevice(VIRTUAL_DEVICE_ID_2)).isNull();
    }

    @Test
    public void getPersistentIdForDevice_defaultDeviceId() {
        assertThat(mLocalService.getPersistentIdForDevice(DEVICE_ID_DEFAULT)).isEqualTo(
                VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT);
    }

    @Test
    public void getPersistentIdForDevice_returnsCorrectId() {
        assertThat(mLocalService.getPersistentIdForDevice(VIRTUAL_DEVICE_ID_1))
                .isEqualTo(mDeviceImpl.getPersistentDeviceId());
    }

    @Test
    @EnableFlags(Flags.FLAG_VIEWCONFIGURATION_APIS)
    public void applyViewConfigurationParams_appliesParams() {
        ViewConfigurationParams viewConfigurationParams = new ViewConfigurationParams.Builder()
                .setTapTimeoutDuration(Duration.ofMillis(10L))
                .setDoubleTapTimeoutDuration(Duration.ofMillis(10L))
                .setDoubleTapMinTimeDuration(Duration.ofMillis(10L))
                .setScrollFriction(10f)
                .setMinimumFlingVelocityPixelsPerSecond(10)
                .setMaximumFlingVelocityPixelsPerSecond(10)
                .setTouchSlopPixels(10)
                .build();

        VirtualDeviceImpl virtualDevice = createVirtualDevice(VIRTUAL_DEVICE_ID_1,
                DEVICE_OWNER_UID_1);
        virtualDevice.applyViewConfigurationParams(viewConfigurationParams);

        verify(mViewConfigurationControllerMock).applyViewConfigurationParams(
                eq(VIRTUAL_DEVICE_ID_1), eq(viewConfigurationParams));
    }

    @Test
    public void onUserStarting_callsViewConfigurationController() {
        mDeviceImpl.close();
        int userId = 5;
        ViewConfigurationParams viewConfigurationParams =
                new ViewConfigurationParams.Builder().setDoubleTapTimeoutDuration(
                        Duration.ofMillis(10L)).build();
        mDeviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_1, DEVICE_OWNER_UID_1,
                new VirtualDeviceParams.Builder().setViewConfigurationParams(
                        viewConfigurationParams).build());

        mDeviceImpl.onUserStarting(userId);

        verify(mViewConfigurationControllerMock).applyViewConfigurationParamsForUser(userId,
                VIRTUAL_DEVICE_ID_1, viewConfigurationParams);
    }

    @Test
    public void closeVirtualDevice_closesViewConfigurationController() {
        mDeviceImpl.close();
        verify(mViewConfigurationControllerMock).close();
    }

    @Test
    public void virtualDeviceParams_clientAttributionSource_defaultAndExplicit() {
        VirtualDeviceParams defaultParams = new VirtualDeviceParams.Builder().build();
        assertThat(defaultParams.getClientAttributionSource()).isNull();

        final AttributionSource clientAttributionSource = new AttributionSource(
                Process.myUid(), "com.client.app", null);
        VirtualDeviceParams customParams = new VirtualDeviceParams.Builder()
                .setClientAttributionSource(clientAttributionSource)
                .build();
        assertThat(customParams.getClientAttributionSource()).isEqualTo(clientAttributionSource);

        Parcel parcel = Parcel.obtain();
        customParams.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        Binder.setIsDirectlyHandlingTransactionOverride(true);
        try {
            VirtualDeviceParams unparceledParams =
                    VirtualDeviceParams.CREATOR.createFromParcel(parcel);
            assertThat(unparceledParams).isEqualTo(customParams);
            assertThat(unparceledParams.getClientAttributionSource())
                    .isEqualTo(clientAttributionSource);
        } finally {
            Binder.setIsDirectlyHandlingTransactionOverride(false);
            parcel.recycle();
        }
    }

    @Test
    public void virtualDeviceImpl_logsWithClientAttributionSource_whenSpecified() {
        mDeviceImpl.close();
        final int clientUid = 54321;
        final AttributionSource clientAttributionSource = new AttributionSource(
                clientUid, "com.client.app", null);
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setClientAttributionSource(clientAttributionSource)
                .build();
        VirtualDeviceImpl device = createVirtualDevice(
                VIRTUAL_DEVICE_ID_2, Process.SYSTEM_UID, params);

        StringWriter sw = new StringWriter();
        mVirtualDeviceLog.dump(new PrintWriter(sw));
        assertThat(sw.toString()).contains(
                "START Device ID: " + VIRTUAL_DEVICE_ID_2 + " " + clientUid);
    }

    @Test
    public void virtualDeviceImpl_logsWithOwnerUid_whenClientAttributionSourceNonSystemOwner() {
        mDeviceImpl.close();
        final int clientUid = 54321;
        final AttributionSource clientAttributionSource = new AttributionSource(
                clientUid, "com.client.app", null);
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setClientAttributionSource(clientAttributionSource)
                .build();
        VirtualDeviceImpl device = createVirtualDevice(
                VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_1, params);

        StringWriter sw = new StringWriter();
        mVirtualDeviceLog.dump(new PrintWriter(sw));
        assertThat(sw.toString()).contains(
                "START Device ID: " + VIRTUAL_DEVICE_ID_2 + " " + DEVICE_OWNER_UID_1);

        device.close();
        sw = new StringWriter();
        mVirtualDeviceLog.dump(new PrintWriter(sw));
        assertThat(sw.toString()).contains(
                "CLOSE Device ID: " + VIRTUAL_DEVICE_ID_2 + " " + DEVICE_OWNER_UID_1);
    }

    @Test
    public void virtualDeviceImpl_logsWithOwnerUid_whenClientAttributionSourceUnspecified() {
        mDeviceImpl.close();
        VirtualDeviceParams params = new VirtualDeviceParams.Builder().build();
        VirtualDeviceImpl device = createVirtualDevice(
                VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_1, params);

        StringWriter sw = new StringWriter();
        mVirtualDeviceLog.dump(new PrintWriter(sw));
        assertThat(sw.toString()).contains(
                "START Device ID: " + VIRTUAL_DEVICE_ID_2 + " " + DEVICE_OWNER_UID_1);

        device.close();
        sw = new StringWriter();
        mVirtualDeviceLog.dump(new PrintWriter(sw));
        assertThat(sw.toString()).contains(
                "CLOSE Device ID: " + VIRTUAL_DEVICE_ID_2 + " " + DEVICE_OWNER_UID_1);
    }

    private VirtualDeviceImpl createComputerControlVirtualDevice() {
        return createVirtualDevice(COMPUTER_CONTROL_DEVICE_ID, DEVICE_OWNER_UID_1,
                new VirtualDeviceParams.Builder().build(),
                VirtualDevice.DEVICE_PROFILE_COMPUTER_CONTROL);
    }

    private VirtualDeviceImpl createVirtualDevice(int virtualDeviceId, int ownerUid) {
        VirtualDeviceParams params = new VirtualDeviceParams.Builder()
                .setBlockedActivities(BLOCKED_ACTIVITIES)
                .build();
        return createVirtualDevice(virtualDeviceId, ownerUid, params);
    }

    private VirtualDeviceImpl createVirtualDevice(int virtualDeviceId, int ownerUid,
            VirtualDeviceParams params) {
        return createVirtualDevice(virtualDeviceId, ownerUid, params,
                VirtualDevice.DEVICE_PROFILE_APP_STREAMING);
    }

    private VirtualDeviceImpl createVirtualDevice(int virtualDeviceId, int ownerUid,
            VirtualDeviceParams params, int deviceProfile) {
        VirtualDeviceImpl virtualDeviceImpl =
                new VirtualDeviceImpl(
                        mContext,
                        mAssociationInfo,
                        mVdms,
                        mVirtualDeviceLog,
                        new Binder(),
                        new AttributionSource(
                                ownerUid, VIRTUAL_DEVICE_OWNER_PACKAGE, "virtualdevice"),
                        virtualDeviceId,
                        deviceProfile,
                        mInputController,
                        mCameraAccessController,
                        mPendingTrampolineCallback,
                        mActivityListener,
                        mSoundEffectListener,
                        params,
                        new DisplayManagerGlobal(mIDisplayManager),
                        mIWindowManager,
                        new VirtualCameraController(DEVICE_POLICY_DEFAULT, virtualDeviceId),
                        mViewConfigurationControllerMock);
        mVdms.addVirtualDevice(virtualDeviceImpl);
        assertThat(virtualDeviceImpl.getAssociationId()).isEqualTo(mAssociationInfo.getId());
        assertThat(virtualDeviceImpl.getPersistentDeviceId())
                .isEqualTo("companion:" + mAssociationInfo.getId());
        return virtualDeviceImpl;
    }

    private void addVirtualDisplay(VirtualDeviceImpl virtualDevice, int displayId) {
        addVirtualDisplay(virtualDevice, displayId, /* flags= */ 0);
    }

    private void addVirtualDisplay(VirtualDeviceImpl virtualDevice, int displayId, int flags) {
        final String uniqueId = UNIQUE_ID + displayId;
        doAnswer(inv -> {
            final DisplayInfo displayInfo = new DisplayInfo();
            displayInfo.uniqueId = uniqueId;
            displayInfo.flags = flags;
            return displayInfo;
        }).when(mDisplayManagerInternalMock).getDisplayInfo(eq(displayId));

        when(mDisplayManagerInternalMock.createVirtualDisplay(any(), eq(mVirtualDisplayCallback),
                eq(virtualDevice), any(), any(), anyInt())).thenAnswer(inv -> {
                    mLocalService.onVirtualDisplayCreated(
                            virtualDevice, displayId, mVirtualDisplayCallback, inv.getArgument(3));
                    return displayId;
                });

        final int virtualDisplayFlags = (flags & Display.FLAG_TRUSTED) == 0
                ? 0
                : DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;
        VirtualDisplayConfig virtualDisplayConfig =
                new VirtualDisplayConfig.Builder("virtual_display", 640, 480, 400)
                        .setFlags(virtualDisplayFlags)
                        .build();
        virtualDevice.createVirtualDisplay(virtualDisplayConfig, mVirtualDisplayCallback);
    }

    private AssociationInfo createAssociationInfo(int associationId, String deviceProfile) {
        return createAssociationInfo(
                associationId, deviceProfile, /* displayName= */ deviceProfile);
    }

    private AssociationInfo createAssociationInfo(
            int associationId, String deviceProfile, CharSequence displayName) {
        return new AssociationInfo.Builder(associationId, /* userId= */ 0, /* packageName= */ null)
                .setDeviceMacAddress(MacAddress.BROADCAST_ADDRESS)
                .setDisplayName(displayName)
                .setDeviceProfile(deviceProfile)
                .setSelfManaged(true)
                .setTimeApproved(0)
                .setLastTimeConnected(0)
                .build();
    }

    private boolean isUserAllowed(int displayId, int userId) {
        GenericWindowPolicyController gwpc =
                requireNonNull(mDeviceImpl.getDisplayWindowPolicyControllerForTest(displayId));
        gwpc.setActivityLaunchDefaultAllowed(true);
        ActivityInfo activityInfo = new ActivityInfo();
        activityInfo.packageName = "com.example";
        activityInfo.name = "com.example.MainActivity";
        activityInfo.applicationInfo = new ApplicationInfo();
        activityInfo.applicationInfo.uid = UserHandle.getUid(userId, /* appId = */ 0);
        activityInfo.flags = FLAG_CAN_DISPLAY_ON_REMOTE_DEVICES;
        return gwpc.canContainActivity(
                activityInfo, WINDOWING_MODE_FULLSCREEN, displayId, /* isNewTask = */ true);
    }

    @Test
    @EnableFlags(Flags.FLAG_PUBLIC_DEVICE_PROFILE)
    public void publicVirtualDeviceObject_flagEnabled_returnsActualProfile() {
        VirtualDevice publicDevice = mDeviceImpl.getPublicVirtualDeviceObject();
        assertThat(publicDevice.getDeviceProfile())
                .isEqualTo(VirtualDevice.DEVICE_PROFILE_APP_STREAMING);
    }

    @Test
    @DisableFlags(Flags.FLAG_PUBLIC_DEVICE_PROFILE)
    public void publicVirtualDeviceObject_flagDisabled_returnsUnknownProfile() {
        VirtualDevice publicDevice = mDeviceImpl.getPublicVirtualDeviceObject();
        assertThat(publicDevice.getDeviceProfile())
                .isEqualTo(VirtualDevice.DEVICE_PROFILE_UNKNOWN);
    }

    @Test
    @DisableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferTasksFromVirtualDisplay_flagDisabled_throwsException() {
        assertThrows(UnsupportedOperationException.class,
                () -> mDeviceImpl.transferTasksFromVirtualDisplay(1, 2));
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferTasksFromVirtualDisplay_sameDisplays_returnsEarly() {
        mDeviceImpl.transferTasksFromVirtualDisplay(1, 1);
        verify(mActivityTaskManagerInternalMock, never()).moveAllTasks(anyInt(), anyInt(),
                anyInt(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferTasksFromVirtualDisplay_validDisplays_invokesMoveAllTasks() {
        int fromDisplayId = 10;
        addVirtualDisplay(mDeviceImpl, fromDisplayId);
        mDeviceImpl.transferTasksFromVirtualDisplay(fromDisplayId, Display.DEFAULT_DISPLAY);
        verify(mActivityTaskManagerInternalMock).moveAllTasks(
                eq(fromDisplayId), eq(Display.DEFAULT_DISPLAY), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferTasksFromVirtualDisplay_unownedDisplay_noPermission_throws() {
        doReturn(PERMISSION_DENIED).when(mContext).checkCallingOrSelfPermission(
                eq(android.Manifest.permission.MANAGE_ACTIVITY_TASKS));
        VirtualDeviceImpl unownedDevice =
                createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_2);
        assertThrows(SecurityException.class,
                () -> unownedDevice.transferTasksFromVirtualDisplay(10, 20));
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferMirroredTasksToVirtualDisplay_notRecordingTask_throwsException() {
        int displayId = 10;
        addVirtualDisplay(mDeviceImpl, displayId, Display.FLAG_TRUSTED);
        when(mWindowManagerInternalMock.isRecordingContentTask(eq(displayId))).thenReturn(false);
        assertThrows(IllegalArgumentException.class,
                () -> mDeviceImpl.transferMirroredTasksToVirtualDisplay(displayId));
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferMirroredTasksToVirtualDisplay_validTarget_invokesMoveRecordedTask() {
        int displayId = 10;
        addVirtualDisplay(mDeviceImpl, displayId, Display.FLAG_TRUSTED);
        when(mWindowManagerInternalMock.isRecordingContentTask(eq(displayId))).thenReturn(true);
        mDeviceImpl.transferMirroredTasksToVirtualDisplay(displayId);
        verify(mActivityTaskManagerInternalMock).moveRecordedTask(eq(displayId),
                anyInt(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferMirroredTasksToVirtualDisplay_unownedDisplay_noPermission_throws() {
        doReturn(PERMISSION_DENIED).when(mContext).checkCallingOrSelfPermission(
                eq(android.Manifest.permission.MANAGE_ACTIVITY_TASKS));
        VirtualDeviceImpl unownedDevice =
                createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_2);
        when(mWindowManagerInternalMock.isRecordingContentTask(eq(10))).thenReturn(true);
        assertThrows(SecurityException.class,
                () -> unownedDevice.transferMirroredTasksToVirtualDisplay(10));
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void transferMirroredTasksToVirtualDisplay_untrustedDisplay_movesTask() {
        int displayId = 10;
        addVirtualDisplay(mDeviceImpl, displayId, /* flags= */ 0);
        when(mWindowManagerInternalMock.isRecordingContentTask(eq(displayId))).thenReturn(true);
        mDeviceImpl.transferMirroredTasksToVirtualDisplay(displayId);
        verify(mActivityTaskManagerInternalMock).moveRecordedTask(eq(displayId),
                anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_isRestrictedAndSetRestricted() {
        int opCodeAudio = AppOpsManager.OP_RECORD_AUDIO;
        int opCodeCamera = AppOpsManager.OP_CAMERA;
        int deviceId = mDeviceImpl.getDeviceId();
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCodeAudio)).isFalse();

        mDeviceImpl.setAppOpsRestricted(new int[]{opCodeAudio}, true);
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCodeAudio)).isTrue();
        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCodeAudio}), eq(UID_1));

        mDeviceImpl.setAppOpsRestricted(new int[]{opCodeAudio}, false);
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCodeAudio)).isFalse();
        verify(mAppOpsManagerInternalMock, times(2)).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCodeAudio}), eq(UID_1));

        clearInvocations(mAppOpsManagerInternalMock);
        mDeviceImpl.setAppOpsRestricted(
                new int[]{opCodeAudio, opCodeCamera}, true);
        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCodeAudio, opCodeCamera}),
                eq(UID_1));

        clearInvocations(mAppOpsManagerInternalMock);
        mDeviceImpl.setAppOpsRestricted(new int[]{opCodeAudio}, true);
        verify(mAppOpsManagerInternalMock, never()).notifyAppOpsChangedForUid(any(), anyInt());

        mDeviceImpl.setAppOpsRestricted(new int[]{opCodeCamera}, true);
        verify(mAppOpsManagerInternalMock, never()).notifyAppOpsChangedForUid(any(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_isRestricted_onAppropriateContexts() {
        int opCode = AppOpsManager.OP_RECORD_AUDIO;
        int deviceId = mDeviceImpl.getDeviceId();
        mDeviceImpl.setAppOpsRestricted(new int[]{opCode}, true);

        // Not running on any virtual device yet
        // Accessing default device resource, running on default device context
        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_DEFAULT, opCode)).isFalse();
        // Accessing virtual device resource, running on default device context
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCode)).isFalse();

        VirtualDeviceImpl secondDevice = createVirtualDevice(
                VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_1);
        int secondDeviceId = secondDevice.getDeviceId();

        // Simulate app running on the first device
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        // VDMS restricts it globally across all contexts if it's restricted on any active context
        // Restricted accessing default device context resources
        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_DEFAULT, opCode)).isTrue();
        // Restricted accessing first device context resources
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCode)).isTrue();
        // Restricted accessing resources from the second device as well, even though it's not
        // running there
        assertThat(mLocalService.isAppOpRestricted(UID_1, secondDeviceId, opCode)).isTrue();

        // Simulate app running also on second device
        addVirtualDisplay(secondDevice, DISPLAY_ID_2);
        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_2, PACKAGE_2)));
        TestableLooper.get(this).processAllMessages();

        // The first device doesn't influence other uids that don't run in its context
        assertThat(mLocalService.isAppOpRestricted(
                UID_2, Context.DEVICE_ID_DEFAULT, opCode)).isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_2, deviceId, opCode)).isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_2, secondDeviceId, opCode)).isFalse();

        // Removed from the first device context, no longer restricted for UID_1
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet());
        TestableLooper.get(this).processAllMessages();

        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_DEFAULT, opCode)).isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCode)).isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_1, secondDeviceId, opCode)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_invalidDeviceId_doesNothing() {
        int opCode = AppOpsManager.OP_RECORD_AUDIO;

        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_INVALID, opCode)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_runningAppsChanged_withoutRestrictedAppOps_doesNotNotify() {
        int opCode = AppOpsManager.OP_RECORD_AUDIO;
        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        // App starts
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        verifyNoMoreInteractions(mAppOpsManagerInternalMock);
        // Ensure not restricted
        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_DEFAULT, opCode)).isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode))
                .isFalse();

        // App stops
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet());
        TestableLooper.get(this).processAllMessages();

        verifyNoMoreInteractions(mAppOpsManagerInternalMock);
        // Ensure still not restricted
        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_DEFAULT, opCode)).isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode))
                .isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_runningAppsChanged_notifiesAppOpsManager() {
        int opCode = AppOpsManager.OP_RECORD_AUDIO;

        mDeviceImpl.setAppOpsRestricted(new int[]{opCode}, true);

        VirtualDeviceImpl secondDevice = createVirtualDevice(VIRTUAL_DEVICE_ID_2,
                DEVICE_OWNER_UID_1);
        secondDevice.setAppOpsRestricted(new int[]{opCode}, true);

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        addVirtualDisplay(secondDevice, DISPLAY_ID_2);

        // App starts
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode}), eq(UID_1));
        clearInvocations(mAppOpsManagerInternalMock);

        // No change
        ArraySet<Pair<Integer, String>> runningApps = Sets.newArraySet(
                new Pair<>(UID_1, PACKAGE_1));
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                runningApps);
        TestableLooper.get(this).processAllMessages();

        verifyNoMoreInteractions(mAppOpsManagerInternalMock);

        // App jump between devices
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet());
        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        // Because UID_1 was already running on a VD, and is still running on a VD,
        // the set of UIDs running on *any* VD hasn't changed.
        verifyNoMoreInteractions(mAppOpsManagerInternalMock);
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode))
                .isTrue();
        assertThat(mLocalService.isAppOpRestricted(UID_1, secondDevice.getDeviceId(), opCode))
                .isTrue();

        // Multiple apps change (UID_1 stops, UID_2 starts) on secondDevice
        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_2, PACKAGE_2)));
        TestableLooper.get(this).processAllMessages();

        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode}), eq(UID_1));
        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode}), eq(UID_2));
        clearInvocations(mAppOpsManagerInternalMock);

        // App stops
        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet());
        TestableLooper.get(this).processAllMessages();

        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode}), eq(UID_2));
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_runningAppsChanged_multipleDevicesMultipleOps_notifiesAppOpsManager() {
        int opCode1 = AppOpsManager.OP_RECORD_AUDIO;
        int opCode2 = AppOpsManager.OP_CAMERA;

        mDeviceImpl.setAppOpsRestricted(new int[]{opCode1}, true);

        VirtualDeviceImpl secondDevice = createVirtualDevice(VIRTUAL_DEVICE_ID_2,
                DEVICE_OWNER_UID_1);
        secondDevice.setAppOpsRestricted(new int[]{opCode2}, true);

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        addVirtualDisplay(secondDevice, DISPLAY_ID_2);

        // App starts on device 1 (restricted for opCode1)
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode1}), eq(UID_1));
        clearInvocations(mAppOpsManagerInternalMock);

        // App starts on device 2 (restricted for opCode2)
        secondDevice.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_2).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        // Should notify for ONLY the newly restricted op, which is opCode2
        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode2}), eq(UID_1));
        clearInvocations(mAppOpsManagerInternalMock);

        // Both are restricted
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode1))
                .isTrue();
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode2))
                .isTrue();

        // App stops on device 1
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet());
        TestableLooper.get(this).processAllMessages();

        // Should notify that opCode1 is no longer restricted
        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode1}), eq(UID_1));
        clearInvocations(mAppOpsManagerInternalMock);

        // opCode2 is still restricted
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode1))
                .isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode2))
                .isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_runningAppsChanged_oneRestrictedOneNot_doesNotAffectUnrestricted() {
        int opCode1 = AppOpsManager.OP_RECORD_AUDIO;
        int opCode2 = AppOpsManager.OP_CAMERA;

        // Restrict only opCode1
        mDeviceImpl.setAppOpsRestricted(new int[]{opCode1}, true);

        // Initially neither are restricted globally because app isn't running on the VD
        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_DEFAULT, opCode1)).isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_1, DEVICE_ID_DEFAULT, opCode2)).isFalse();

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);

        // App starts on device 1
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();

        // Should notify for ONLY opCode1
        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode1}), eq(UID_1));
        clearInvocations(mAppOpsManagerInternalMock);

        // Check restrictions
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode1))
                .isTrue();  // Restricted
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode2))
                .isFalse(); // Not restricted

        // App stops on device 1
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet());
        TestableLooper.get(this).processAllMessages();

        // Should notify that opCode1 is no longer restricted
        verify(mAppOpsManagerInternalMock).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode1}), eq(UID_1));
        clearInvocations(mAppOpsManagerInternalMock);

        // Ensure both are unrestricted again
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode1))
                .isFalse();
        assertThat(mLocalService.isAppOpRestricted(UID_1, mDeviceImpl.getDeviceId(), opCode2))
                .isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_displayRemoved_notifiesAppOpsManager() {
        int opCode = AppOpsManager.OP_RECORD_AUDIO;
        int deviceId = mDeviceImpl.getDeviceId();

        mDeviceImpl.setAppOpsRestricted(new int[]{opCode}, true);

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCode)).isTrue();

        // Remove the display
        mDeviceImpl.onVirtualDisplayRemoved(DISPLAY_ID_1);
        TestableLooper.get(this).processAllMessages();

        // Verify AppOpsManager was notified and op is no longer restricted
        verify(mAppOpsManagerInternalMock, times(2)).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode}), eq(UID_1));
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCode)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void appOps_deviceClosed_notifiesAppOpsManager() {
        int opCode = AppOpsManager.OP_RECORD_AUDIO;
        int deviceId = mDeviceImpl.getDeviceId();

        mDeviceImpl.setAppOpsRestricted(new int[]{opCode}, true);

        addVirtualDisplay(mDeviceImpl, DISPLAY_ID_1);
        mDeviceImpl.getDisplayWindowPolicyControllerForTest(DISPLAY_ID_1).onRunningAppsChanged(
                Sets.newArraySet(new Pair<>(UID_1, PACKAGE_1)));
        TestableLooper.get(this).processAllMessages();
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCode)).isTrue();

        // Close the device
        mDeviceImpl.close();
        TestableLooper.get(this).processAllMessages();

        // Verify AppOpsManager was notified and op is no longer restricted
        verify(mAppOpsManagerInternalMock, times(2)).notifyAppOpsChangedForUid(
                aryEq(new int[]{opCode}), eq(UID_1));
        assertThat(mLocalService.isAppOpRestricted(UID_1, deviceId, opCode)).isFalse();
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDevice_mirrorCapable_defaultAppOps_temporarilyAllowsOverlays()
            throws Exception {
        when(mContext.getPackageManager()).thenReturn(mPackageManagerMock);
        when(mContext.getSystemService(AppOpsManager.class)).thenReturn(mAppOpsManagerMock);
        when(mContext.checkCallingOrSelfPermission(Manifest.permission.ADD_MIRROR_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        PackageInfo packageInfo = new PackageInfo();
        packageInfo.requestedPermissions = new String[] { Manifest.permission.SYSTEM_ALERT_WINDOW };
        when(mPackageManagerMock.getPackageInfoAsUser(
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE), anyInt(), anyInt()))
                .thenReturn(packageInfo);
        when(mAppOpsManagerMock.unsafeCheckOpRawNoThrow(
                eq(AppOpsManager.OP_SYSTEM_ALERT_WINDOW), anyInt(),
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE)))
                .thenReturn(AppOpsManager.MODE_DEFAULT, AppOpsManager.MODE_ALLOWED);
        when(mAppOpsManagerMock.unsafeCheckOpRawNoThrow(
                eq(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY), anyInt(),
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE)))
                .thenReturn(AppOpsManager.MODE_DEFAULT, AppOpsManager.MODE_ALLOWED);

        VirtualDeviceImpl deviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_1);

        verify(mAppOpsManagerMock).setMode(
                eq(AppOpsManager.OP_SYSTEM_ALERT_WINDOW),
                eq(DEVICE_OWNER_UID_1),
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE),
                eq(AppOpsManager.MODE_ALLOWED));
        verify(mAppOpsManagerMock).setUidMode(
                eq(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY),
                eq(DEVICE_OWNER_UID_1),
                eq(AppOpsManager.MODE_ALLOWED));

        deviceImpl.close();

        verify(mAppOpsManagerMock).setMode(
                eq(AppOpsManager.OP_SYSTEM_ALERT_WINDOW),
                eq(DEVICE_OWNER_UID_1),
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE),
                eq(AppOpsManager.MODE_DEFAULT));
        verify(mAppOpsManagerMock).setUidMode(
                eq(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY),
                eq(DEVICE_OWNER_UID_1),
                eq(AppOpsManager.MODE_DEFAULT));
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDevice_notMirrorCapable_doesNotChangeAppOps() throws Exception {
        when(mContext.getPackageManager()).thenReturn(mPackageManagerMock);
        when(mContext.getSystemService(AppOpsManager.class)).thenReturn(mAppOpsManagerMock);
        when(mContext.checkCallingOrSelfPermission(Manifest.permission.ADD_MIRROR_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        VirtualDeviceImpl deviceImpl = createComputerControlVirtualDevice();

        verify(mAppOpsManagerMock, never()).setMode(anyInt(), anyInt(), anyString(), anyInt());
        verify(mAppOpsManagerMock, never()).setUidMode(anyInt(), anyInt(), anyInt());

        deviceImpl.close();

        verify(mAppOpsManagerMock, never()).setMode(anyInt(), anyInt(), anyString(), anyInt());
        verify(mAppOpsManagerMock, never()).setUidMode(anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createVirtualDevice_userDeniedAppOp_doesNotOverrideDeniedState() throws Exception {
        when(mContext.getPackageManager()).thenReturn(mPackageManagerMock);
        when(mContext.getSystemService(AppOpsManager.class)).thenReturn(mAppOpsManagerMock);
        when(mContext.checkCallingOrSelfPermission(Manifest.permission.ADD_MIRROR_DISPLAY))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        PackageInfo packageInfo = new PackageInfo();
        packageInfo.requestedPermissions = new String[] { Manifest.permission.SYSTEM_ALERT_WINDOW };
        when(mPackageManagerMock.getPackageInfoAsUser(
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE), anyInt(), anyInt()))
                .thenReturn(packageInfo);
        when(mAppOpsManagerMock.unsafeCheckOpRawNoThrow(
                eq(AppOpsManager.OP_SYSTEM_ALERT_WINDOW), anyInt(),
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE)))
                .thenReturn(AppOpsManager.MODE_IGNORED);
        when(mAppOpsManagerMock.unsafeCheckOpRawNoThrow(
                eq(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY), anyInt(),
                eq(VIRTUAL_DEVICE_OWNER_PACKAGE)))
                .thenReturn(AppOpsManager.MODE_ERRORED);

        VirtualDeviceImpl deviceImpl = createVirtualDevice(VIRTUAL_DEVICE_ID_2, DEVICE_OWNER_UID_1);

        verify(mAppOpsManagerMock, never()).setMode(
                eq(AppOpsManager.OP_SYSTEM_ALERT_WINDOW), anyInt(), anyString(), anyInt());
        verify(mAppOpsManagerMock, never()).setUidMode(
                eq(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY), anyInt(), anyInt());

        deviceImpl.close();

        verify(mAppOpsManagerMock, never()).setMode(
                eq(AppOpsManager.OP_SYSTEM_ALERT_WINDOW), anyInt(), anyString(), anyInt());
        verify(mAppOpsManagerMock, never()).setUidMode(
                eq(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY), anyInt(), anyInt());
    }
}
