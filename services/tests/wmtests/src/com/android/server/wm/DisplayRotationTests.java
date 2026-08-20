/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.server.wm;

import static android.app.AppOpsManager.OP_NONE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_NOSENSOR;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT;
import static android.hardware.devicestate.DeviceState.PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY;
import static android.hardware.devicestate.DeviceState.PROPERTY_FOLDABLE_HARDWARE_CONFIGURATION_FOLD_IN_CLOSED;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.IWindowManager.FIXED_TO_USER_ROTATION_DEFAULT;
import static android.view.IWindowManager.FIXED_TO_USER_ROTATION_DISABLED;
import static android.view.IWindowManager.FIXED_TO_USER_ROTATION_ENABLED;
import static android.view.IWindowManager.FIXED_TO_USER_ROTATION_IF_NO_AUTO_ROTATION;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyBoolean;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyInt;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyString;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.atLeast;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.atMost;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.eq;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.reset;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.same;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.times;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.clearInvocations;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.devicestate.DeviceState;
import android.hardware.devicestate.DeviceStateManager;
import android.hardware.input.InputSensorInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.testing.DexmakerShareClassLoaderRule;
import android.view.Display;
import android.view.DisplayAddress;
import android.view.IRotationWatcher;
import android.view.IWindow;
import android.view.IWindowManager;
import android.view.InsetsState;
import android.view.Surface;
import android.view.WindowManager;
import android.window.DisplayAreaInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerToken;

import androidx.annotation.Nullable;
import androidx.test.filters.SmallTest;

import com.android.internal.R;
import com.android.internal.util.test.FakeSettingsProvider;
import com.android.server.UiThread;
import com.android.server.policy.WindowManagerPolicy;
import com.android.server.statusbar.StatusBarManagerInternal;
import com.android.server.testutils.OffsettableClock;
import com.android.server.testutils.TestHandler;
import com.android.window.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/**
 * Test class for {@link DisplayRotation}.
 *
 * Build/Install/Run:
 *  atest WmTests:DisplayRotationTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class DisplayRotationTests {
    @Rule(order = 0)
    public final DexmakerShareClassLoaderRule mDexmakerShareClassLoaderRule =
            new DexmakerShareClassLoaderRule();

    @Rule(order = 1)
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule(order = 2)
    public final SystemServicesTestRule mSystemServicesTestRule = new SystemServicesTestRule();

    @WindowTestRunner.MethodWrapperRule
    public final WindowManagerGlobalLockRule mLockRule =
            new WindowManagerGlobalLockRule(mSystemServicesTestRule);

    private static final long UI_HANDLER_WAIT_TIMEOUT_MS = 50;
    private static final DeviceState DEFAULT_DEVICE_STATE = new DeviceState(
            new DeviceState.Configuration.Builder(0, "DEFAULT").build());
    private static final DeviceState FOLDED_DEVICE_STATE = new DeviceState(
            new DeviceState.Configuration.Builder(1, "FOLDED").setPhysicalProperties(
                    Set.of(PROPERTY_FOLDABLE_HARDWARE_CONFIGURATION_FOLD_IN_CLOSED,
                            PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY)).build());
    private static final OffsettableClock sClock = new OffsettableClock.Stopped();
    private static long sCurrentUptimeMillis = 10_000;

    private TestHandler mHandler;
    private WindowManagerService mWmService;
    private DisplayContent mDisplayContent;
    private Display mDisplay;
    @Mock private DisplayPolicy mMockDisplayPolicy;
    @Mock private DisplayAddress mMockDisplayAddress;
    @Mock private Context mMockContext;
    @Mock private Resources mMockRes;
    @Mock private SensorManager mMockSensorManager;
    @Mock private Sensor mMockHingeAngleSensor;
    @Mock private DisplayWindowSettings mMockDisplayWindowSettings;
    @Mock private ContentResolver mMockResolver;
    @Mock private StatusBarManagerInternal mMockStatusBarManagerInternal;
    @Mock private DeviceStateManager mMockDeviceStateManager;
    @Mock private DeviceStateController mMockDeviceStateController;
    private Sensor mFakeOrientationSensor;
    private FakeSettingsProvider mFakeSettingsProvider;
    private TransitionController mTransitionController;

    // Fields below are callbacks captured from test target.
    private ContentObserver mShowRotationSuggestionsObserver;
    private ContentObserver mAccelerometerRotationObserver;
    private ContentObserver mUserRotationObserver;
    private SensorEventListener mOrientationSensorListener;

    ArgumentCaptor<SensorEventListener> mHingeAngleSensorListenerCaptor = ArgumentCaptor.forClass(
            SensorEventListener.class);

    private DisplayRotationBuilder mBuilder;
    private TestDisplayRotation mTarget;
    @Nullable
    private DisplayRotationImmersiveAppCompatPolicy mDisplayRotationImmersiveAppCompatPolicyMock;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mWmService = mSystemServicesTestRule.getWindowManagerService();
        mDisplayContent = mWmService.getDefaultDisplayContentLocked();

        mDisplay = mDisplayContent.getDisplay();
        spyOn(mDisplay);
        setIsDefaultDisplay(true);
        setDisplayType(Display.TYPE_INTERNAL);

        mTransitionController = mWmService.mAtmService.getTransitionController();
        spyOn(mTransitionController);
        setIsTransitionFlushing(true);

        setIsFoldable(false);
        setIsLaptop(false);

        when(mMockDisplayPolicy.getStatusBarManagerInternal()).thenReturn(
                mMockStatusBarManagerInternal);

        when(mMockContext.getResources()).thenReturn((mMockRes));

        when(mMockContext.getSystemService(SensorManager.class))
                .thenReturn(mMockSensorManager);
        when(mMockContext.getSystemService(Context.SENSOR_SERVICE))
                .thenReturn(mMockSensorManager);

        mFakeOrientationSensor = createSensor(Sensor.TYPE_DEVICE_ORIENTATION);
        when(mMockSensorManager.getSensorList(Sensor.TYPE_DEVICE_ORIENTATION)).thenReturn(
                Collections.singletonList(mFakeOrientationSensor));

        when(mMockSensorManager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)).thenReturn(
                mMockHingeAngleSensor);

        when(mMockContext.getContentResolver()).thenReturn(mMockResolver);
        mFakeSettingsProvider = new FakeSettingsProvider();
        when(mMockResolver.acquireProvider(Settings.AUTHORITY))
                .thenReturn(mFakeSettingsProvider.getIContentProvider());

        when(mMockContext.getSystemService(eq(DeviceStateManager.class)))
                .thenReturn(mMockDeviceStateManager);

        mHandler = new TestHandler(null, sClock);
        final WindowManagerService.H wmHandler = mWmService.mH;
        spyOn(wmHandler);
        when(wmHandler.getLooper()).thenReturn(mHandler.getLooper());

        mWmService.mAtmService.mChainTracker = mock(ActionChain.Tracker.class);
        mWmService.mRoot.mDeviceStateAutoRotateSettingController = null;

        FakeSettingsProvider.clearSettingsProvider();

        mDisplayRotationImmersiveAppCompatPolicyMock = null;
        mBuilder = new DisplayRotationBuilder();
    }

    @After
    public void tearDown() {
        mWmService.mRoot.mDeviceStateAutoRotateSettingController = null;
        FakeSettingsProvider.clearSettingsProvider();
    }

    // ================================
    // Display Settings Related Tests
    // ================================
    @Test
    public void testLocksUserRotation_LockRotation_DefaultDisplay() throws Exception {
        mBuilder.build();

        freezeRotation(Surface.ROTATION_180);

        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, mTarget.getUserRotationMode());
        assertEquals(Surface.ROTATION_180, mTarget.getUserRotation());

        assertEquals(0, Settings.System.getInt(mMockResolver,
                Settings.System.ACCELEROMETER_ROTATION));
        assertEquals(Surface.ROTATION_180, Settings.System.getInt(mMockResolver,
                Settings.System.USER_ROTATION));
    }

    @Test
    public void testPersistsUserRotation_LockRotation_NonDefaultDisplay() throws Exception {
        setIsDefaultDisplay(false);
        setDisplayType(Display.TYPE_INTERNAL);
        mBuilder.build();

        freezeRotation(Surface.ROTATION_180);

        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, mTarget.getUserRotationMode());
        assertEquals(Surface.ROTATION_180, mTarget.getUserRotation());

        verify(mMockDisplayWindowSettings).setUserRotation(mDisplayContent,
                WindowManagerPolicy.USER_ROTATION_LOCKED, Surface.ROTATION_180);
    }

    @Test
    public void freezeRotation_settingControllerIsNotNull_requestSettingChange()
            throws Exception {
        final DeviceStateAutoRotateSettingController mockDeviceStateAutoRotateSettingController =
                mock(DeviceStateAutoRotateSettingController.class);
        mWmService.mRoot.mDeviceStateAutoRotateSettingController =
                mockDeviceStateAutoRotateSettingController;
        mBuilder.build();

        freezeRotation(Surface.ROTATION_180);

        verify(mockDeviceStateAutoRotateSettingController, times(1))
                .requestAccelerometerRotationSettingChange(
                        /* autoRotate= */ eq(false),
                        /* userRotation= */ eq(Surface.ROTATION_180),
                        /* caller= */ anyString());
    }

    @Test
    public void thawRotation_settingControllerIsNotNull_requestSettingChange()
            throws Exception {
        final DeviceStateAutoRotateSettingController mockDeviceStateAutoRotateSettingController =
                mock(DeviceStateAutoRotateSettingController.class);
        mWmService.mRoot.mDeviceStateAutoRotateSettingController =
                mockDeviceStateAutoRotateSettingController;
        mBuilder.build();

        thawRotation();

        verify(mockDeviceStateAutoRotateSettingController, times(1))
                .requestAccelerometerRotationSettingChange(
                        /* autoRotate= */ eq(true),
                        /* userRotation= */ anyInt(),
                        /* caller= */ anyString());
    }

    @Test
    public void freezeRotationWithCurrentRotation_settingControllerIsNotNull_requestSettingChange()
            throws Exception {
        final DeviceStateAutoRotateSettingController mockDeviceStateAutoRotateSettingController =
                mock(DeviceStateAutoRotateSettingController.class);
        mWmService.mRoot.mDeviceStateAutoRotateSettingController =
                mockDeviceStateAutoRotateSettingController;
        mBuilder.build();
        mTarget.setRotation(Surface.ROTATION_90);

        freezeRotation(DisplayRotation.USE_CURRENT_ROTATION);

        verify(mockDeviceStateAutoRotateSettingController, times(1))
                .requestAccelerometerRotationSettingChange(
                        /* autoRotate= */ eq(false),
                        /* userRotation= */ eq(Surface.ROTATION_90),
                        /* caller= */ anyString());
    }

    @Test
    public void freezeRotationWithCurrentRotation_settingControllerIsNull_updatesUserRotation()
            throws Exception {
        mBuilder.build();
        mTarget.setRotation(Surface.ROTATION_90);

        freezeRotation(DisplayRotation.USE_CURRENT_ROTATION);

        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, mTarget.getUserRotationMode());
        assertEquals(Surface.ROTATION_90, mTarget.getUserRotation());
        assertEquals(0, Settings.System.getInt(mMockResolver,
                Settings.System.ACCELEROMETER_ROTATION));
        assertEquals(Surface.ROTATION_90, Settings.System.getInt(mMockResolver,
                Settings.System.USER_ROTATION));
    }

    @Test
    public void requestSettingChange_settingControllerIsNotNull_requestSettingChange()
            throws Exception {
        final DeviceStateAutoRotateSettingController mockDeviceStateAutoRotateSettingController =
                mock(DeviceStateAutoRotateSettingController.class);
        mWmService.mRoot.mDeviceStateAutoRotateSettingController =
                mockDeviceStateAutoRotateSettingController;
        mBuilder.build();

        mTarget.requestDeviceStateAutoRotateSettingChange(1, false);

        verify(mockDeviceStateAutoRotateSettingController,
                times(1)).requestDeviceStateAutoRotateSettingChange(eq(1), eq(false));
    }

    @Test
    public void createDeviceStateAutoRotateDependencies_autoRotateAvailable_controllerNotNull() {
        final DeviceStateAutoRotateSettingController settingController =
                createDeviceStateAutoRotateDependencies(/* isFoldable= */ true,
                        /* autoRotateEnabled= */ true, /* isDeviceStateConfigNonEmpty= */ true);

        assertNotNull(settingController);
    }

    @Test
    public void createDeviceStateAutoRotateDependencies_notFoldable_settingControllerNull() {
        final DeviceStateAutoRotateSettingController settingController =
                createDeviceStateAutoRotateDependencies(/* isFoldable= */ false,
                        /* autoRotateEnabled= */ true, /* isDeviceStateConfigNonEmpty= */ true);

        assertNull(settingController);
    }

    @Test
    public void createDeviceStateAutoRotateDependencies_autoRotateDisabled_settingControllerNull() {
        final DeviceStateAutoRotateSettingController settingController =
                createDeviceStateAutoRotateDependencies(/* isFoldable= */ true,
                        /* autoRotateEnabled= */ false, /* isDeviceStateConfigNonEmpty= */ true);

        assertNull(settingController);
    }

    @Test
    public void createDeviceStateAutoRotateDependencies_dSAutoRotateConfigNull_settingControllerNull() {
        final DeviceStateAutoRotateSettingController settingController =
                createDeviceStateAutoRotateDependencies(/* isFoldable= */ true,
                        /* autoRotateEnabled= */ true, /* isDeviceStateConfigNonEmpty= */ false);

        assertNull(settingController);
    }

    @Test
    public void testUserRotationSystemProperty_NonDefault_InternalDisplay() throws Exception {
        setIsDefaultDisplay(false);
        setDisplayType(Display.TYPE_INTERNAL);
        mBuilder.build();
        spyOn(mTarget);
        when(mTarget.getDemoUserRotationOverride()).thenReturn(Surface.ROTATION_90);

        mTarget.restoreSettings(WindowManagerPolicy.USER_ROTATION_FREE, Surface.ROTATION_270,
                /*fixedToUserRotation=*/ 0);

        assertEquals(Surface.ROTATION_270, mTarget.getUserRotation());
        assertEquals(WindowManagerPolicy.USER_ROTATION_FREE, mTarget.getUserRotationMode());
        assertEquals(0, mTarget.getFixedToUserRotationMode());
    }

    @Test
    public void testUserRotationSystemProperty_NonDefault_ExternalDisplay() throws Exception {
        setIsDefaultDisplay(false);
        setDisplayType(Display.TYPE_EXTERNAL);
        mBuilder.build();
        spyOn(mTarget);
        when(mTarget.getDemoUserRotationOverride()).thenReturn(Surface.ROTATION_90);

        mTarget.restoreSettings(WindowManagerPolicy.USER_ROTATION_FREE, Surface.ROTATION_270,
                /*fixedToUserRotation=*/ 0);

        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, mTarget.getUserRotationMode());
        assertEquals(Surface.ROTATION_90, mTarget.getUserRotation());
        assertEquals(0, mTarget.getFixedToUserRotationMode());
    }

    @Test
    public void testUserRotationSystemProperty_NonDefault_OverlayDisplay() throws Exception {
        setIsDefaultDisplay(false);
        setDisplayType(Display.TYPE_OVERLAY);
        mBuilder.build();
        spyOn(mTarget);
        when(mTarget.getDemoUserRotationOverride()).thenReturn(Surface.ROTATION_90);

        mTarget.restoreSettings(WindowManagerPolicy.USER_ROTATION_FREE, Surface.ROTATION_270,
                /*fixedToUserRotation=*/ 0);

        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, mTarget.getUserRotationMode());
        assertEquals(Surface.ROTATION_90, mTarget.getUserRotation());
        assertEquals(0, mTarget.getFixedToUserRotationMode());
    }

    @Test
    public void testUserRotationSystemProperty_NonDefault_VirtualDisplay() throws Exception {
        setIsDefaultDisplay(false);
        setDisplayType(Display.TYPE_VIRTUAL);
        mBuilder.build();
        final var packageName = "abc";
        doReturn(packageName).when(mDisplay).getOwnerPackageName();
        spyOn(mTarget);
        when(mTarget.getDemoUserRotationOverride()).thenReturn(Surface.ROTATION_90);

        // Without package name
        when(mTarget.getDemoUserRotationPackage()).thenReturn("");
        mTarget.restoreSettings(WindowManagerPolicy.USER_ROTATION_FREE, Surface.ROTATION_270,
                /*fixedToUserRotation=*/ 0);

        assertEquals(WindowManagerPolicy.USER_ROTATION_FREE, mTarget.getUserRotationMode());
        assertEquals(Surface.ROTATION_270, mTarget.getUserRotation());
        assertEquals(0, mTarget.getFixedToUserRotationMode());

        // Use package name
        when(mTarget.getDemoUserRotationPackage()).thenReturn(packageName);
        mTarget.restoreSettings(WindowManagerPolicy.USER_ROTATION_FREE, Surface.ROTATION_270,
                /*fixedToUserRotation=*/ 0);

        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, mTarget.getUserRotation());
        assertEquals(Surface.ROTATION_90, mTarget.getUserRotationMode());
        assertEquals(0, mTarget.getFixedToUserRotationMode());
    }

    @Test
    public void testPersistUserRotation_UnlockRotation_DefaultDisplay() throws Exception {
        mBuilder.build();

        thawRotation();

        assertEquals(WindowManagerPolicy.USER_ROTATION_FREE, mTarget.getUserRotationMode());

        assertEquals(1, Settings.System.getInt(mMockResolver,
                Settings.System.ACCELEROMETER_ROTATION));
    }

    @Test
    public void testPersistsUserRotation_UnlockRotation_NonDefaultDisplay() throws Exception {
        setIsDefaultDisplay(false);
        setDisplayType(Display.TYPE_INTERNAL);
        mBuilder.build();

        thawRotation();

        assertEquals(WindowManagerPolicy.USER_ROTATION_FREE, mTarget.getUserRotationMode());

        verify(mMockDisplayWindowSettings).setUserRotation(same(mDisplayContent),
                eq(WindowManagerPolicy.USER_ROTATION_FREE), anyInt());
    }

    @Test
    public void testPersistsFixedToUserRotation() throws Exception {
        mBuilder.build();

        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_ENABLED);

        verify(mMockDisplayWindowSettings).setFixedToUserRotation(mDisplayContent,
                FIXED_TO_USER_ROTATION_ENABLED);

        reset(mMockDisplayWindowSettings);
        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_DISABLED);

        verify(mMockDisplayWindowSettings).setFixedToUserRotation(mDisplayContent,
                FIXED_TO_USER_ROTATION_DISABLED);

        reset(mMockDisplayWindowSettings);
        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_DEFAULT);

        verify(mMockDisplayWindowSettings).setFixedToUserRotation(mDisplayContent,
                FIXED_TO_USER_ROTATION_DEFAULT);
    }

    // ========================================
    // Tests for User Rotation based Rotation
    // ========================================
    @Test
    public void testReturnsUserRotation_UserRotationLocked_NoAppRequest()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        freezeRotation(Surface.ROTATION_180);

        assertEquals(Surface.ROTATION_180, mTarget.rotationForOrientation(
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_90));
    }

    @Test
    public void testReturnsLandscape_UserRotationLockedSeascape_AppRequestsLandscape()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false /* isCar */,
                false /* isTv */);

        freezeRotation(Surface.ROTATION_180);

        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Surface.ROTATION_90));
    }

    @Test
    public void testReturnsSeascape_UserRotationLockedSeascape_AppRequestsSeascape()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false /* isCar */,
                false /* isTv */);

        freezeRotation(Surface.ROTATION_180);

        assertEquals(Surface.ROTATION_180, mTarget.rotationForOrientation(
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, Surface.ROTATION_90));
    }

    @Test
    public void testReturnsPortrait_UserRotationLockedPortrait_AppRequestsPortrait()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false /* isCar */,
                false /* isTv */);

        freezeRotation(Surface.ROTATION_270);

        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Surface.ROTATION_0));
    }

    @Test
    public void setRotationAtAngleIfAllowed_AutoRotateOff_RotationLockNotEnforced_ShouldRotate()
            throws Exception {
        setupImmersiveAppCompatPolicyEnforcement(Surface.ROTATION_90);
        freezeRotation(Surface.ROTATION_0);
        setImmersiveAppCompatRotationLockEnforced(/* isRotationLockEnforced= */ false,
                Surface.ROTATION_90);

        setRotationAtAngleIfAllowed(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_90, mTarget.getUserRotation());
    }

    @Test
    public void setRotationAtAngleIfAllowed_AutoRotateOff_RotationLockEnforced_ShouldRotate()
            throws Exception {
        setupImmersiveAppCompatPolicyEnforcement(Surface.ROTATION_90);
        freezeRotation(Surface.ROTATION_0);

        setRotationAtAngleIfAllowed(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_90, mTarget.getUserRotation());
    }

    @Test
    public void setRotationAtAngleIfAllowed_AutoRotateOn_RotationLockNotEnforced_ShouldNotRotate()
            throws Exception {
        setupImmersiveAppCompatPolicyEnforcement(Surface.ROTATION_90);
        freezeRotation(Surface.ROTATION_0);
        thawRotation();
        setImmersiveAppCompatRotationLockEnforced(/* isRotationLockEnforced= */ false,
                Surface.ROTATION_90);

        setRotationAtAngleIfAllowed(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_0, mTarget.getUserRotation());
    }

    @Test
    public void setRotationAtAngleIfAllowed_AutoRotateOn_RotationLockEnforced_ShouldRotate()
            throws Exception {
        setupImmersiveAppCompatPolicyEnforcement(Surface.ROTATION_90);
        freezeRotation(Surface.ROTATION_0);
        thawRotation();

        setRotationAtAngleIfAllowed(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_90, mTarget.getUserRotation());
    }

    @Test
    public void testReturnsUpsideDown_UserRotationLockedUpsideDown_AppRequestsUpsideDown()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false /* isCar */,
                false /* isTv */);

        freezeRotation(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, Surface.ROTATION_0));
    }

    @Test
    public void testReturnsSideways_UserRotationLocked_IncompatibleAppRequest()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        freezeRotation(Surface.ROTATION_180);

        final int rotation = mTarget.rotationForOrientation(
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Surface.ROTATION_90);
        assertTrue("Rotation should be sideways, but it's "
                        + Surface.rotationToString(rotation),
                rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270);
    }

    // =================================
    // Tests for Sensor based Rotation
    // =================================
    private void verifyOrientationListenerRegistration(int numOfInvocation) {
        final ArgumentCaptor<SensorEventListener> listenerCaptor = ArgumentCaptor.forClass(
                SensorEventListener.class);
        waitForUiHandler();
        verify(mMockSensorManager, times(numOfInvocation)).registerListener(
                listenerCaptor.capture(),
                same(mFakeOrientationSensor),
                anyInt(),
                any());
        if (numOfInvocation > 0) {
            mOrientationSensorListener = listenerCaptor.getValue();
        }
    }

    @Test
    public void testNotEnablesSensor_AutoRotationNotSupported() throws Exception {
        mBuilder.setSupportAutoRotation(false).build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    @Test
    public void testNotEnablesSensor_ScreenNotOn() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(false);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    @Test
    public void testNotEnablesSensor_NotAwake() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(false);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    @Test
    public void testNotEnablesSensor_KeyguardNotDrawnCompletely() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(false);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    @Test
    public void testNotEnablesSensor_WindowManagerNotDrawnCompletely() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(false);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    @Test
    public void testNotEnablesSensor_FixedUserRotation() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_ENABLED);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    @Test
    public void testNotEnablesSensor_ForceDefaultRotation_Car() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, true, false);

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    @Test
    public void testNotEnablesSensor_ForceDefaultRotation_Tv() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, true);

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(0);
    }

    private void enableOrientationSensor() {
        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);
        mTarget.updateOrientationListener();
        verifyOrientationListenerRegistration(1);
    }

    private SensorEvent createSensorEvent(int rotation) throws Exception {
        return createSensorEvent(mFakeOrientationSensor, rotation);
    }

    private SensorEvent createSensorEvent(Sensor sensor, int value) {
        return new SensorEvent(sensor, 0 /* accuracy */, SystemClock.elapsedRealtimeNanos(),
                new float[]{value});
    }

    @Test
    public void testReturnsSensorRotation_RotationThawed() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));

        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testReverseRotation() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        when(mMockDeviceStateController.shouldReverseRotationDirectionAroundZAxis(mDisplayContent))
                .thenReturn(true);

        thawRotation();

        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_270));
        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_0));
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        assertEquals(Surface.ROTATION_180, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_180));
    }

    @Test
    public void testFreezeRotation_reverseRotationDirectionAroundZAxis_yes() throws Exception {
        mBuilder.build();
        when(mMockDeviceStateController.shouldReverseRotationDirectionAroundZAxis(mDisplayContent))
                .thenReturn(true);

        freezeRotation(Surface.ROTATION_90);
        assertEquals(Surface.ROTATION_270, mTarget.getUserRotation());
    }

    @Test
    public void testFreezeRotation_reverseRotationDirectionAroundZAxis_no() throws Exception {
        mBuilder.build();
        when(mMockDeviceStateController.shouldReverseRotationDirectionAroundZAxis(mDisplayContent))
                .thenReturn(false);

        freezeRotation(Surface.ROTATION_90);
        assertEquals(Surface.ROTATION_90, mTarget.getUserRotation());
    }

    @Test
    public void testUpdateRotationUnchecked_sendNewInsetsStateWithRotation() throws Exception {
        mBuilder.build();
        setIsTransitionFlushing(false);
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();

        final InsetsState endInsetsState = setupInsetsStateForShellTransitions();

        // Set current rotation and target rotation for orientation
        mTarget.setRotation(Surface.ROTATION_0);
        spyOn(mTarget);
        doReturn(Surface.ROTATION_90).when(mTarget).rotationForOrientation(anyInt(), anyInt());

        // Trigger rotation change
        mTarget.updateOrientation(SCREEN_ORIENTATION_UNSPECIFIED, true /* forceUpdate */);
        assertTrue(waitForUiHandler());

        // Verify that requestChangeTransition was called with the new InsetsState
        final ArgumentCaptor<TransitionRequestInfo.DisplayChange> displayChangeCaptor =
                ArgumentCaptor.forClass(TransitionRequestInfo.DisplayChange.class);
        verify(mDisplayContent).requestChangeTransition(anyInt(), displayChangeCaptor.capture(),
                any());

        assertNotNull(displayChangeCaptor.getValue().getEndInsetsState());
        assertEquals(endInsetsState, displayChangeCaptor.getValue().getEndInsetsState());
        assertEquals(Surface.ROTATION_90, displayChangeCaptor.getValue().getEndRotation());
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY)
    public void testUpdateRotationUnchecked_modesetMultiDisplay() throws Exception {
        mBuilder.build();
        setIsTransitionFlushing(false);
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();

        final InsetsState endInsetsState = setupInsetsStateForShellTransitions();

        // Prepare DisplayAreaInfo
        final WindowContainerToken token = mock(WindowContainerToken.class);
        final DisplayAreaInfo displayAreaInfo = new DisplayAreaInfo(token, DEFAULT_DISPLAY, 0);
        doReturn(displayAreaInfo).when(mDisplayContent).getDisplayAreaInfo();

        // Stub computeScreenConfiguration to simulate real behavior of updating configuration
        org.mockito.Mockito.doAnswer(invocation -> {
            final android.content.res.Configuration config = invocation.getArgument(0);
            final int rotation = invocation.getArgument(1);
            config.windowConfiguration.setRotation(rotation);
            config.windowConfiguration.setDisplayRotation(rotation);
            return new android.view.DisplayInfo();
        }).when(mDisplayContent).computeScreenConfiguration(any(), anyInt());

        // Set current rotation and target rotation for orientation
        mTarget.setRotation(Surface.ROTATION_0);
        spyOn(mTarget);
        doReturn(Surface.ROTATION_90).when(mTarget).rotationForOrientation(anyInt(), anyInt());

        // Trigger rotation change
        mTarget.updateOrientation(SCREEN_ORIENTATION_UNSPECIFIED, true /* forceUpdate */);
        assertTrue(waitForUiHandler());

        // Verify that requestChangeTransition was called with the new InsetsState
        final ArgumentCaptor<TransitionRequestInfo.DisplayChange> displayChangeCaptor =
                ArgumentCaptor.forClass(TransitionRequestInfo.DisplayChange.class);
        verify(mDisplayContent).requestChangeTransition(anyInt(), displayChangeCaptor.capture(),
                any());

        assertNotNull(displayChangeCaptor.getValue().getEndInsetsState());
        assertEquals(endInsetsState, displayChangeCaptor.getValue().getEndInsetsState());
        assertEquals(Surface.ROTATION_0, displayChangeCaptor.getValue().getStartRotation());
        assertEquals(Surface.ROTATION_90, displayChangeCaptor.getValue().getEndRotation());
    }

    private InsetsState setupInsetsStateForShellTransitions() throws Exception {
        doReturn(true).when(mDisplayContent).getLastHasContent();
        doReturn(false).when(mDisplayContent).inTransition();
        doReturn(true).when(mMockDisplayPolicy).isScreenOnFully();

        final ActionChain mockChain = mock(ActionChain.class);
        doReturn(mockChain).when(mWmService.mAtmService.mChainTracker).startTransit(anyString());
        when(mockChain.isCollecting()).thenReturn(false);

        // Prepare end InsetsState
        final InsetsState endInsetsState = new InsetsState();
        endInsetsState.setDisplayFrame(new Rect(0, 0, 100, 100));
        doReturn(endInsetsState).when(mDisplayContent).getInsetsStateForRotation(anyInt());
        doNothing().when(mDisplayContent).requestChangeTransition(anyInt(), any(), any());

        return endInsetsState;
    }

    private boolean waitForUiHandler() {
        final CountDownLatch latch = new CountDownLatch(1);
        UiThread.getHandler().post(latch::countDown);
        try {
            return latch.await(UI_HANDLER_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
        throw new AssertionError("Failed to wait for ui handler");
    }

    @Test
    public void testUpdatesRotationWhenSensorUpdates_RotationThawed() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        enableOrientationSensor();

        clearInvocations(mWmService);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertTrue(waitForUiHandler());

        verify(mWmService).updateRotation(false, false);
    }

    @Test
    public void testNotifiesChoiceWhenSensorUpdates_RotationLocked() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        freezeRotation(Surface.ROTATION_270);

        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertTrue(waitForUiHandler());

        verify(mMockStatusBarManagerInternal).onProposedRotationChanged(DEFAULT_DISPLAY,
                Surface.ROTATION_90, true);
    }

    @Test
    public void testNotifiesChoiceWhenSensorUpdates_immersiveApp() throws Exception {
        mDisplayRotationImmersiveAppCompatPolicyMock = mock(
                DisplayRotationImmersiveAppCompatPolicy.class);
        when(mDisplayRotationImmersiveAppCompatPolicyMock.isRotationLockEnforced(
                Surface.ROTATION_90)).thenReturn(true);

        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertTrue(waitForUiHandler());

        verify(mMockStatusBarManagerInternal).onProposedRotationChanged(DEFAULT_DISPLAY,
                Surface.ROTATION_90, true);

        // An imaginary ActivityRecord.setRequestedOrientation call disables immersive mode:
        when(mDisplayRotationImmersiveAppCompatPolicyMock.isRotationLockEnforced(
                Surface.ROTATION_90)).thenReturn(false);

        clearInvocations(mWmService);
        // And then ActivityRecord.setRequestedOrientation calls onSetRequestedOrientation.
        mTarget.onSetRequestedOrientation();

        // onSetRequestedOrientation should lead to a second call to
        // mOrientationListener.onProposedRotationChanged
        // but now, instead of notifying mMockStatusBarManagerInternal, it calls updateRotation:
        verify(mWmService).updateRotation(false, false);
    }

    @Test
    public void testAllowAllRotations_allowsUpsideDownSuggestion()
            throws Exception {
        mBuilder.build();
        mTarget.updateOrientation(SCREEN_ORIENTATION_UNSPECIFIED, true);
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(true);
        freezeRotation(Surface.ROTATION_0);
        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        assertTrue(waitForUiHandler());

        verify(mMockStatusBarManagerInternal)
                .onProposedRotationChanged(DEFAULT_DISPLAY, Surface.ROTATION_180, true);
    }

    @Test
    public void testDoNotAllowAllRotations_doesNotAllowUpsideDownSuggestion()
            throws Exception {
        mBuilder.build();
        mTarget.updateOrientation(SCREEN_ORIENTATION_UNSPECIFIED, true);
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(false);
        freezeRotation(Surface.ROTATION_0);
        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        assertTrue(waitForUiHandler());

        verify(mMockStatusBarManagerInternal)
                .onProposedRotationChanged(DEFAULT_DISPLAY, Surface.ROTATION_180, false);
    }

    @Test
    public void testAllowAllRotations_allowAllRotationsBecomesDisabled_forbidsUpsideDownSuggestion()
            throws Exception {
        mBuilder.build();
        mTarget.updateOrientation(SCREEN_ORIENTATION_UNSPECIFIED, true);
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(true);
        freezeRotation(Surface.ROTATION_0);
        enableOrientationSensor();
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_0));
        assertTrue(waitForUiHandler());

        // Change resource to disallow all rotations.
        // Reset "allowAllRotations".
        mTarget.applyCurrentRotation(Surface.ROTATION_0);
        clearInvocations(mMockStatusBarManagerInternal);
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(false);
        mTarget.resetAllowAllRotations();
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        assertTrue(waitForUiHandler());

        verify(mMockStatusBarManagerInternal)
                .onProposedRotationChanged(DEFAULT_DISPLAY, Surface.ROTATION_180, false);
    }

    @Test
    public void testReturnsCompatibleRotation_SensorEnabled_RotationThawed() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        thawRotation();

        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));

        final int rotation = mTarget.rotationForOrientation(SCREEN_ORIENTATION_LANDSCAPE,
                Surface.ROTATION_0);
        assertTrue("Rotation should be sideways but it's "
                        + Surface.rotationToString(rotation),
                rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270);
    }

    @Test
    public void testReturnsUserRotation_SensorEnabled_RotationLocked() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        freezeRotation(Surface.ROTATION_270);

        enableOrientationSensor();

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));

        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testReturnsSensorRotation_180degrees_allRotationsAllowed()
            throws Exception {
        mBuilder.build();
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(true);
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        enableOrientationSensor();
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));

        assertEquals(Surface.ROTATION_180, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_0));
    }

    @Test
    public void testReturnLastRotation_sensor180_allRotationsNotAllowed()
            throws Exception {
        mBuilder.build();
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(false);
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        enableOrientationSensor();
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));

        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_0));
    }

    @Test
    public void testAllowRotationsIsCached()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        enableOrientationSensor();

        // Rotate once to read the resource
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(true);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        mTarget.rotationForOrientation(SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_0);

        // Change resource to disallow all rotations.
        // Rotate again and 180 degrees rotation should still be returned even if "disallowed".
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(false);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        assertEquals(Surface.ROTATION_180, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_0));
    }

    @Test
    public void testResetAllowRotations()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        enableOrientationSensor();

        // Rotate once to read the resource
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(true);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        mTarget.rotationForOrientation(SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_0);

        // Change resource to disallow all rotations.
        // Reset "allowAllRotations".
        // Rotate again and 180 degrees rotation should not be allowed anymore.
        when(mMockRes.getBoolean(com.android.internal.R.bool.config_allowAllRotations))
                .thenReturn(false);
        mTarget.resetAllowAllRotations();
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_180));
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_0));
    }

    @Test
    public void testProposedRotationListener() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        enableOrientationSensor();

        final int[] receivedRotation = new int[1];
        final IBinder listenerBinder = mock(IBinder.class);
        final IRotationWatcher listener = new IRotationWatcher() {
            @Override
            public IBinder asBinder() {
                return listenerBinder;
            }

            @Override
            public void onRotationChanged(int rotation) {
                receivedRotation[0] = rotation;
            }
        };
        final RotationWatcherController controller = new RotationWatcherController(mWmService) {
            final WindowContainer<?> mContainer = mock(WindowContainer.class);

            @Override
            WindowContainer<?> getAssociatedWindowContainer(IBinder token) {
                return mContainer;
            }
        };
        mTarget.mProposedRotationCallback =
                rotation -> controller.dispatchProposedRotation(null /* display */, rotation);
        controller.registerProposedRotationListener(listener, mock(IBinder.class));
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_90, receivedRotation[0]);

        controller.removeRotationWatcher(listener);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_0));
        assertEquals(Surface.ROTATION_90, receivedRotation[0]);
    }

    // ====================================================
    // Tests for half-fold auto-rotate override of rotation
    // ====================================================
    @Test
    public void testUpdatesRotationWhenSensorUpdates_RotationLocked_HalfFolded() throws Exception {
        setIsFoldable(true);
        mBuilder.setSupportHalfFoldAutoRotateOverride(true);
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        enableOrientationSensor();

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.OPEN);
        freezeRotation(Surface.ROTATION_270);

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_0));
        assertTrue(waitForUiHandler());
        // No rotation...
        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        clearInvocations(mWmService);
        // ... until half-fold
        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.HALF_FOLDED);
        assertTrue(waitForUiHandler());
        verify(mWmService).updateRotation(false, false);
        assertTrue(waitForUiHandler());
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        // ... then transition back to flat
        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.OPEN);
        assertTrue(waitForUiHandler());
        verify(mWmService, atLeast(1)).updateRotation(false, false);
        assertTrue(waitForUiHandler());
        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void sensorRotation_locked_halfFolded_configOff_rotationUnchanged() throws Exception {
        setIsFoldable(true);
        mBuilder.setSupportHalfFoldAutoRotateOverride(false);
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        enableOrientationSensor();

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.OPEN);
        freezeRotation(Surface.ROTATION_270);

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_0));
        assertTrue(waitForUiHandler());
        // No rotation...
        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        clearInvocations(mWmService);
        // ... half-fold -> still no rotation
        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.HALF_FOLDED);
        assertTrue(waitForUiHandler());
        verify(mWmService).updateRotation(false, false);
        assertTrue(waitForUiHandler());
        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    // =================================
    // Tests for Policy based Rotation
    // =================================
    @Test
    public void testReturnsUserRotation_ForceDefaultRotation_Car() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, true, false);

        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(SCREEN_ORIENTATION_PORTRAIT,
                Surface.ROTATION_180));
    }

    @Test
    public void testReturnsUserRotation_ForceDefaultRotation_Tv() throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, true);

        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(SCREEN_ORIENTATION_PORTRAIT,
                Surface.ROTATION_180));
    }

    @Test
    public void testReturnsLidOpenRotation_LidOpen() throws Exception {
        mBuilder.setLidOpenRotation(Surface.ROTATION_90).build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        when(mMockDisplayPolicy.getLidState()).thenReturn(
                WindowManagerPolicy.WindowManagerFuncs.LID_OPEN);

        freezeRotation(Surface.ROTATION_270);

        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testReturnsCarDockRotation_CarDockedMode() throws Exception {
        mBuilder.setCarDockRotation(Surface.ROTATION_270).build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        when(mMockDisplayPolicy.getDockMode()).thenReturn(Intent.EXTRA_DOCK_STATE_CAR);

        freezeRotation(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_90));
    }

    @Test
    public void testReturnsDeskDockRotation_DeskDockedMode() throws Exception {
        mBuilder.setDeskDockRotation(Surface.ROTATION_270).build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        when(mMockDisplayPolicy.getDockMode()).thenReturn(Intent.EXTRA_DOCK_STATE_DESK);

        freezeRotation(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_270, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_90));
    }

    @Test
    public void testIgnoresDeskDockRotation_whenNoSensorAndLockedRespected() throws Exception {
        mBuilder.setDeskDockRotation(Surface.ROTATION_270).build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        when(mMockDisplayPolicy.getDockMode()).thenReturn(Intent.EXTRA_DOCK_STATE_DESK);

        freezeRotation(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_LOCKED, Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_NOSENSOR, Surface.ROTATION_90));
    }

    @Test
    public void testReturnsUserRotation_FixedToUserRotation_IgnoreIncompatibleAppRequest()
            throws Exception {
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);

        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_ENABLED);

        freezeRotation(Surface.ROTATION_180);

        final int rotation = mTarget.rotationForOrientation(
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Surface.ROTATION_90);
        assertEquals(Surface.ROTATION_180, rotation);
    }

    @Test
    public void testReturnsUserRotation_NonDefaultDisplay() throws Exception {
        setIsDefaultDisplay(false);
        setDisplayType(Display.TYPE_INTERNAL);
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        freezeRotation(Surface.ROTATION_90);

        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testShouldRotateSeamlessly() throws Exception {
        mBuilder.build();


        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams();
        attrs.rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_SEAMLESS;
        final WindowState win = createWindowState(mWmService, attrs);
        win.mToken = win.mActivityRecord = mock(ActivityRecord.class);

        doReturn(true).when(mMockDisplayPolicy).navigationBarCanMove();
        doReturn(win).when(mMockDisplayPolicy).getTopFullscreenOpaqueWindow();
        mDisplayContent.mCurrentFocus = win;
        // This should not affect the condition of shouldRotateSeamlessly.
        mTarget.mUpsideDownRotation = Surface.ROTATION_90;

        doReturn(true).when(win.mActivityRecord).matchParentBounds();
        // The focused fullscreen opaque window without override bounds should be able to be
        // rotated seamlessly.
        assertTrue(mTarget.shouldRotateSeamlessly(
                Surface.ROTATION_0, Surface.ROTATION_90, false /* forceUpdate */));
        // Reject any 180 degree because non-movable navbar will be placed in a different position.
        doReturn(false).when(mMockDisplayPolicy).navigationBarCanMove();
        assertFalse(mTarget.shouldRotateSeamlessly(
                Surface.ROTATION_90, Surface.ROTATION_180, false /* forceUpdate */));

        doReturn(true).when(mMockDisplayPolicy).navigationBarCanMove();
        doReturn(false).when(win.mActivityRecord).matchParentBounds();
        // No seamless rotation if the window may be positioned with offset after rotation.
        assertFalse(mTarget.shouldRotateSeamlessly(
                Surface.ROTATION_0, Surface.ROTATION_90, false /* forceUpdate */));
    }

    @Test
    public void testSensorRotationAfterDisplayChangeBeforeTimeout_ignoresSensor() throws Exception {
        setIsFoldable(true);
        mBuilder.setPauseRotationWhenUnfolding(true)
                .setDisplaySwitchRotationBlockTimeMs(1000)
                .build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();
        enableOrientationSensor();

        mTarget.physicalDisplayChanged();

        moveTimeForward(900);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testSensorRotationAfterDisplayChangeAfterTimeout_usesSensor() throws Exception {
        setIsFoldable(true);
        mBuilder.setPauseRotationWhenUnfolding(true)
                .setDisplaySwitchRotationBlockTimeMs(1000)
                .build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();
        enableOrientationSensor();

        mTarget.physicalDisplayChanged();

        moveTimeForward(1100);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testSensorRotationAfterHingeEventBeforeTimeout_ignoresSensor() throws Exception {
        setIsFoldable(true);
        mBuilder.setPauseRotationWhenUnfolding(true)
                .setMaxHingeAngle(165)
                .setHingeAngleRotationBlockTimeMs(400)
                .build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();
        enableOrientationSensor();

        sendHingeAngleEvent(130);

        moveTimeForward( 300);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testSensorRotationAfterHingeEventBeforeTimeoutFlagDisabled_usesSensorData()
            throws Exception {
        setIsFoldable(true);
        mBuilder.setPauseRotationWhenUnfolding(false)
                .setMaxHingeAngle(165)
                .setHingeAngleRotationBlockTimeMs(400)
                .build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();
        enableOrientationSensor();

        sendHingeAngleEvent(130);

        moveTimeForward( 300);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testSensorRotationAfterHingeEventAfterTimeout_usesSensorData() throws Exception {
        setIsFoldable(true);
        mBuilder.setPauseRotationWhenUnfolding(true)
                .setMaxHingeAngle(165)
                .setHingeAngleRotationBlockTimeMs(400)
                .build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();
        enableOrientationSensor();

        sendHingeAngleEvent(180);

        moveTimeForward(1010);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }


    @Test
    public void testSensorRotationAfterLargeHingeEventBeforeTimeout_usesSensor() throws Exception {
        setIsFoldable(true);
        mBuilder.setPauseRotationWhenUnfolding(true)
                .setMaxHingeAngle(165)
                .setHingeAngleRotationBlockTimeMs(400)
                .build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        thawRotation();
        enableOrientationSensor();

        sendHingeAngleEvent(180);

        moveTimeForward(300);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    public void testReturnsUserRotation_FixedToUserRotationIfNoAutoRotation_AutoRotationNotSupport()
            throws Exception {
        mBuilder.setSupportAutoRotation(false).build();
        configureDisplayRotation(SCREEN_ORIENTATION_PORTRAIT, false, false);
        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_IF_NO_AUTO_ROTATION);

        freezeRotation(Surface.ROTATION_180);

        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, mTarget.getUserRotationMode());
        assertEquals(Surface.ROTATION_180, mTarget.getUserRotation());

        assertEquals(Surface.ROTATION_180, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    // ========================
    // Non-rotation API Tests
    // ========================
    @Test
    public void testIsNotFixedToUserRotationByDefault() throws Exception {
        mBuilder.build();

        assertFalse("Display rotation should respect app requested orientation by"
                + " default.", mTarget.isFixedToUserRotation());
    }

    @Test
    public void testIsFixedToUserRotation() throws Exception {
        mBuilder.build();
        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_ENABLED);

        assertTrue("Display rotation shouldn't respect app requested orientation if"
                + " fixed to user rotation.", mTarget.isFixedToUserRotation());
    }

    @Test
    public void testIsFixedToUserRotation_displayShouldNotRotateWithContent() throws Exception {
        mBuilder.build();
        doReturn(false).when(mDisplayContent).shouldRotateWithContent();

        assertFalse("Display rotation should respect app requested orientation if"
                + " the display does not rotate with content.", mTarget.isFixedToUserRotation());
    }

    @Test
    public void testIsFixedToUserRotation_FixedToUserRotationIfNoAutoRotation() throws Exception {
        mBuilder.build();
        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_IF_NO_AUTO_ROTATION);

        assertFalse("Display rotation should respect app requested orientation if"
                + " fixed to user rotation if no auto rotation.", mTarget.isFixedToUserRotation());
    }

    // ====================================================
    // Tests for laptop state auto-rotate override
    // ====================================================
    @Test
    public void testUpdatesRotationWhenSensorUpdatesInLaptopStates() throws Exception {
        setIsLaptop(true);
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.LID_OPEN);
        assertEquals(IWindowManager.FIXED_TO_USER_ROTATION_DEFAULT,
                mTarget.getFixedToUserRotationMode());

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.LID_CLOSED);
        assertEquals(IWindowManager.FIXED_TO_USER_ROTATION_DEFAULT,
                mTarget.getFixedToUserRotationMode());

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.SLATE);
        assertEquals(IWindowManager.FIXED_TO_USER_ROTATION_DISABLED,
                mTarget.getFixedToUserRotationMode());

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.DOCKED);
        assertEquals(IWindowManager.FIXED_TO_USER_ROTATION_DEFAULT,
                mTarget.getFixedToUserRotationMode());
    }

    @Test
    public void testUpdateRotationOnlyInSlateState() throws Exception {
        mWmService.setIsPc(true);

        setIsLaptop(true);
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        when(mMockDisplayPolicy.isScreenOnEarly()).thenReturn(true);
        when(mMockDisplayPolicy.isAwake()).thenReturn(true);
        when(mMockDisplayPolicy.isKeyguardDrawComplete()).thenReturn(true);
        when(mMockDisplayPolicy.isWindowManagerDrawComplete()).thenReturn(true);

        thawRotation();

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.SLATE);
        verifyOrientationListenerRegistration(1);

        // Display rotation based on sensor input is enabled in SLATE state
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_90, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_0));
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));

        // Display rotation based on sensor input is disabled in DOCKED state
        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.DOCKED);
        mOrientationSensorListener.onSensorChanged(createSensorEvent(Surface.ROTATION_90));
        assertEquals(Surface.ROTATION_0, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0));
    }

    @Test
    @EnableFlags(Flags.FLAG_FORCE_LAPTOP_MODE_LANDSCAPE_ROTATION)
    public void testLaptopModeForcesLandscapeOnPc() throws Exception {
        mWmService.setIsPc(true);

        setIsLaptop(true);
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, true, true);

        // 1. Start in SLATE mode and lock to PORTRAIT
        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.SLATE);
        freezeRotation(Surface.ROTATION_270);
        assertEquals(Surface.ROTATION_270, mTarget.getUserRotation());

        // 2. Switch to LID_OPEN (laptop) mode
        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.LID_OPEN);
        if (mUserRotationObserver != null) {
            mUserRotationObserver.onChange(false);
        }

        // 3. Verify it forces LANDSCAPE (mLandscapeRotation)
        assertEquals(mTarget.mLandscapeRotation, mTarget.getUserRotation());
        assertEquals(mTarget.mLandscapeRotation, mTarget.rotationForOrientation(
                SCREEN_ORIENTATION_UNSPECIFIED, mTarget.mLandscapeRotation));
    }


    @Test
    public void testRestoreSettings_updatesLaptopMode() throws Exception {
        setIsLaptop(true);
        mBuilder.build();
        configureDisplayRotation(SCREEN_ORIENTATION_LANDSCAPE, false, false);

        mTarget.foldStateChanged(DeviceStateController.DeviceStateEnum.SLATE);
        assertEquals(IWindowManager.FIXED_TO_USER_ROTATION_DISABLED,
                mTarget.getFixedToUserRotationMode());

        // Restore settings with default fixed rotation.
        mTarget.restoreSettings(WindowManagerPolicy.USER_ROTATION_FREE, Surface.ROTATION_0,
                IWindowManager.FIXED_TO_USER_ROTATION_DEFAULT);

        // Laptop mode should still enforce disabled fixed rotation.
        assertEquals(IWindowManager.FIXED_TO_USER_ROTATION_DISABLED,
                mTarget.getFixedToUserRotationMode());
    }

    @Test
    public void testUseDefaultSettingsProvider_ExternalDisplay_ReturnsFalse() throws Exception {
        setIsDefaultDisplay(true);
        setDisplayType(Display.TYPE_EXTERNAL);
        mBuilder.build();

        assertFalse(mTarget.useDefaultSettingsProvider());
    }

    private void setIsDefaultDisplay(boolean isDefaultDisplay) {
        mDisplayContent.isDefaultDisplay = isDefaultDisplay;
    }

    private void setDisplayType(int displayType) {
        doReturn(displayType).when(mDisplay).getType();
        mDisplayContent.getDisplayInfo().type = displayType;
    }

    private void setIsFoldable(boolean isFoldable) {
        when(mMockDeviceStateController.isFoldable()).thenReturn(isFoldable);
    }

    private void setIsLaptop(boolean isLaptop) {
        when(mMockDeviceStateController.isLaptop()).thenReturn(isLaptop);
    }

    private void setIsTransitionFlushing(boolean isFlushing) {
        doReturn(isFlushing).when(mTransitionController).isFlushing();
    }

    private DeviceStateAutoRotateSettingController createDeviceStateAutoRotateDependencies(
            boolean isFoldable, boolean autoRotateEnabled, boolean isDeviceStateConfigNonEmpty) {
        // init
        final Context context = mWmService.mContext;
        final Resources resources = mock(Resources.class);
        final DeviceStateController deviceStateController = mock(DeviceStateController.class);
        final DeviceStateManager deviceStateManager = mock(DeviceStateManager.class);
        // setup context
        doReturn(resources).when(context).getResources();
        doReturn(deviceStateManager).when(context).getSystemService(eq(DeviceStateManager.class));
        doReturn(mMockResolver).when(context).getContentResolver();

        setDeviceTypeFoldable(isFoldable, deviceStateManager, resources);
        setAutoRotateEnabled(autoRotateEnabled, resources);
        setDeviceStateAutoRotateConfig(isDeviceStateConfigNonEmpty, resources);

        return DisplayRotation.createDeviceStateAutoRotateDependencies(context,
                deviceStateController, mWmService);
    }

    private void setAutoRotateEnabled(boolean isEnabled, Resources mockResources) {
        when(mockResources.getBoolean(R.bool.config_supportAutoRotation)).thenReturn(isEnabled);
    }

    private void setDeviceTypeFoldable(boolean isFoldable,
            DeviceStateManager mockDeviceStateManager, Resources mockResources) {
        if (mockDeviceStateManager != null) {
            List<DeviceState> deviceStates;
            if (isFoldable) {
                deviceStates = List.of(DEFAULT_DEVICE_STATE, FOLDED_DEVICE_STATE);
            } else {
                deviceStates = List.of(DEFAULT_DEVICE_STATE);
            }
            when(mockDeviceStateManager.getSupportedDeviceStates()).thenReturn(deviceStates);
        }

        if (mockResources != null) {
            when(mockResources.getIntArray(R.array.config_foldedDeviceStates)).thenReturn(
                    new int[]{PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY,
                            PROPERTY_FOLDABLE_HARDWARE_CONFIGURATION_FOLD_IN_CLOSED});
        }
    }

    private void setDeviceStateAutoRotateConfig(boolean isNonEmpty, Resources mockResources) {
        if (isNonEmpty) {
            when(mockResources.getStringArray(
                    R.array.config_perDeviceStateRotationLockDefaults)).thenReturn(
                        new String[]{"0:1"});
        } else {
            when(mockResources.getStringArray(
                    R.array.config_perDeviceStateRotationLockDefaults)).thenReturn(new String[]{});
        }
    }

    private void setImmersiveAppCompatRotationLockEnforced(boolean isRotationLockEnforced,
            int proposedRotation) {
        when(mDisplayRotationImmersiveAppCompatPolicyMock.isRotationLockEnforced(
                proposedRotation)).thenReturn(isRotationLockEnforced);
    }

    private void setupImmersiveAppCompatPolicyEnforcement(int proposedRotation) throws Exception {
        mDisplayRotationImmersiveAppCompatPolicyMock = mock(
                DisplayRotationImmersiveAppCompatPolicy.class);
        mBuilder.build();

        setImmersiveAppCompatRotationLockEnforced(true, proposedRotation);
        when(mMockDisplayPolicy.getLidState()).thenReturn(
                WindowManagerPolicy.WindowManagerFuncs.LID_CLOSED);
        when(mMockDisplayPolicy.getDockMode()).thenReturn(Intent.EXTRA_DOCK_STATE_UNDOCKED);
        when(mMockDisplayPolicy.isHdmiPlugged()).thenReturn(false);
        when(mMockDisplayPolicy.isPersistentVrModeEnabled()).thenReturn(false);
        mTarget.updateOrientation(SCREEN_ORIENTATION_USER_PORTRAIT, /* forceUpdate= */ true);
        mTarget.setFixedToUserRotation(FIXED_TO_USER_ROTATION_DISABLED);
    }

    private void moveTimeForward(long timeMillis) {
        sCurrentUptimeMillis += timeMillis;
        sClock.fastForward(timeMillis);
        mHandler.timeAdvance();
    }

    /**
     * Call {@link DisplayRotation#configure(int, int)} to configure {@link #mTarget}
     * according to given parameters.
     */
    private void configureDisplayRotation(int displayOrientation, boolean isCar, boolean isTv) {
        final int width;
        final int height;
        switch (displayOrientation) {
            case SCREEN_ORIENTATION_LANDSCAPE:
                width = 1920;
                height = 1080;
                break;
            case SCREEN_ORIENTATION_PORTRAIT:
                width = 1080;
                height = 1920;
                break;
            default:
                throw new IllegalArgumentException("displayOrientation needs to be either landscape"
                        + " or portrait, but we got "
                        + ActivityInfo.screenOrientationToString(displayOrientation));
        }

        final PackageManager mockPackageManager = mock(PackageManager.class);
        when(mMockContext.getPackageManager()).thenReturn(mockPackageManager);
        when(mockPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE))
                .thenReturn(isCar);
        when(mockPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK))
                .thenReturn(isTv);

        mTarget.configure(width, height);
    }

    private void sendHingeAngleEvent(int hingeAngle) {
        mHingeAngleSensorListenerCaptor.getAllValues().forEach(sensorEventListener -> {
            try {
                sensorEventListener.onSensorChanged(createSensorEvent(mMockHingeAngleSensor,
                        hingeAngle));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private void setRotationAtAngleIfAllowed(int rotation) {
        mTarget.setRotationAtAngleIfAllowed(rotation, /* caller= */ "DisplayRotationTests");

        if (mTarget.isDefaultDisplay) {
            mAccelerometerRotationObserver.onChange(false);
            mUserRotationObserver.onChange(false);
        }
    }

    private void freezeRotation(int rotation) {
        mTarget.freezeRotation(rotation, /* caller= */ "DisplayRotationTests");

        if (mTarget.isDefaultDisplay) {
            mAccelerometerRotationObserver.onChange(false);
            mUserRotationObserver.onChange(false);
        }
    }

    private void thawRotation() {
        mTarget.thawRotation(/* caller= */ "DisplayRotationTests");

        if (mTarget.isDefaultDisplay) {
            mAccelerometerRotationObserver.onChange(false);
            mUserRotationObserver.onChange(false);
        }
    }

    private Sensor createSensor(int type) {
        String stringType = type == Sensor.TYPE_DEVICE_ORIENTATION
                ? Sensor.STRING_TYPE_DEVICE_ORIENTATION
                : Sensor.STRING_TYPE_HINGE_ANGLE;

        InputSensorInfo info = new InputSensorInfo(
                "Mock " + stringType + "/" + type, // name
                "Mock Vendor", // vendor
                1, // version
                -1, // handle
                type, // type
                10f, // maxRange
                1f, // resolution
                1f, // power
                1000, // minDelay
                0, // fifoReservedEventCount
                0, // fifoMaxEventCount
                stringType, // stringType
                "", // requiredPermission
                1000000000, // maxDelay
                0, // flags
                -1 // id
        );
        return new Sensor(info);
    }

    private WindowState createWindowState(WindowManagerService service,
            WindowManager.LayoutParams attrs) {
        Session session = WindowTestsBase.createTestSession(service.mAtmService);
        WindowToken token = new WindowToken.Builder(service, mock(IBinder.class), 0).build();
        token.mDisplayContent = mock(DisplayContent.class);

        return new WindowState(service, session, mock(IWindow.class), token, null, OP_NONE,
                attrs, 0, 0, false);
    }

    private class DisplayRotationBuilder {
        private boolean mSupportAutoRotation = true;
        private boolean mPauseRotationWhenUnfolding = false;
        private boolean mSupportHalfFoldAutoRotateOverride = false;
        private int mDisplaySwitchRotationBlockTimeMs;
        private int mHingeAngleRotationBlockTimeMs;
        private int mMaxHingeAngle;

        private int mLidOpenRotation = WindowManagerPolicy.WindowManagerFuncs.LID_ABSENT;
        private int mCarDockRotation;
        private int mDeskDockRotation;
        private int mUndockedHdmiRotation;

        public DisplayRotationBuilder setPauseRotationWhenUnfolding(
                boolean pauseRotationWhenUnfolding) {
            mPauseRotationWhenUnfolding = pauseRotationWhenUnfolding;
            return this;
        }

        public DisplayRotationBuilder setDisplaySwitchRotationBlockTimeMs(
                int displaySwitchRotationBlockTimeMs) {
            mDisplaySwitchRotationBlockTimeMs = displaySwitchRotationBlockTimeMs;
            return this;
        }

        public DisplayRotationBuilder setHingeAngleRotationBlockTimeMs(
                int hingeAngleRotationBlockTimeMs) {
            mHingeAngleRotationBlockTimeMs = hingeAngleRotationBlockTimeMs;
            return this;
        }

        public DisplayRotationBuilder setMaxHingeAngle(int maxHingeAngle) {
            mMaxHingeAngle = maxHingeAngle;
            return this;
        }

        private DisplayRotationBuilder setSupportAutoRotation(boolean supportAutoRotation) {
            mSupportAutoRotation = supportAutoRotation;
            return this;
        }

        private DisplayRotationBuilder setLidOpenRotation(int rotation) {
            mLidOpenRotation = rotation;
            return this;
        }

        private DisplayRotationBuilder setCarDockRotation(int rotation) {
            mCarDockRotation = rotation;
            return this;
        }

        private DisplayRotationBuilder setDeskDockRotation(int rotation) {
            mDeskDockRotation = rotation;
            return this;
        }

        private DisplayRotationBuilder setUndockedHdmiRotation(int rotation) {
            mUndockedHdmiRotation = rotation;
            return this;
        }

        private DisplayRotationBuilder setSupportHalfFoldAutoRotateOverride(
                boolean supportHalfFoldAutoRotateOverride) {
            mSupportHalfFoldAutoRotateOverride = supportHalfFoldAutoRotateOverride;
            return this;
        }

        private void captureObservers() {
            ArgumentCaptor<ContentObserver> captor = ArgumentCaptor.forClass(
                    ContentObserver.class);
            verify(mMockResolver, atMost(1)).registerContentObserver(
                    eq(Settings.Secure.getUriFor(Settings.Secure.SHOW_ROTATION_SUGGESTIONS)),
                    anyBoolean(),
                    captor.capture(),
                    anyInt());
            if (!captor.getAllValues().isEmpty()) {
                mShowRotationSuggestionsObserver = captor.getValue();
            }

            captor = ArgumentCaptor.forClass(ContentObserver.class);
            verify(mMockResolver, atMost(1)).registerContentObserver(
                    eq(Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION)),
                    anyBoolean(),
                    captor.capture(),
                    anyInt());
            if (!captor.getAllValues().isEmpty()) {
                mAccelerometerRotationObserver = captor.getValue();
            }

            captor = ArgumentCaptor.forClass(ContentObserver.class);
            verify(mMockResolver, atMost(1)).registerContentObserver(
                    eq(Settings.System.getUriFor(Settings.System.USER_ROTATION)),
                    anyBoolean(),
                    captor.capture(),
                    anyInt());
            if (!captor.getAllValues().isEmpty()) {
                mUserRotationObserver = captor.getValue();
            }
        }

        private int convertRotationToDegrees(@Surface.Rotation int rotation) {
            switch (rotation) {
                case Surface.ROTATION_0:
                    return 0;
                case Surface.ROTATION_90:
                    return 90;
                case Surface.ROTATION_180:
                    return 180;
                case Surface.ROTATION_270:
                    return 270;
                default:
                    return -1;
            }
        }

        private void build() throws Exception {
            configMockParams();

            mTarget = new TestDisplayRotation(mDisplayContent, mMockDisplayAddress,
                    mMockDisplayPolicy, mMockDisplayWindowSettings, mMockContext,
                    mMockDeviceStateController);

            verifySetup();
        }

        private void configMockParams() {
            when(mMockRes.getBoolean(com.android.internal.R.bool
                    .config_windowManagerPauseRotationWhenUnfolding))
                    .thenReturn(mPauseRotationWhenUnfolding);
            when(mMockRes.getInteger(com.android.internal.R.integer
                    .config_pauseRotationWhenUnfolding_displaySwitchTimeout))
                    .thenReturn(mDisplaySwitchRotationBlockTimeMs);
            when(mMockRes.getInteger(com.android.internal.R.integer
                    .config_pauseRotationWhenUnfolding_hingeEventTimeout))
                    .thenReturn(mHingeAngleRotationBlockTimeMs);
            when(mMockRes.getInteger(com.android.internal.R.integer
                    .config_pauseRotationWhenUnfolding_maxHingeAngle))
                    .thenReturn(mMaxHingeAngle);
            when(mMockRes.getBoolean(com.android.internal.R.bool.config_supportAutoRotation))
                    .thenReturn(mSupportAutoRotation);
            when(mMockRes.getInteger(com.android.internal.R.integer.config_lidOpenRotation))
                    .thenReturn(convertRotationToDegrees(mLidOpenRotation));
            when(mMockRes.getInteger(com.android.internal.R.integer.config_carDockRotation))
                    .thenReturn(convertRotationToDegrees(mCarDockRotation));
            when(mMockRes.getInteger(com.android.internal.R.integer.config_deskDockRotation))
                    .thenReturn(convertRotationToDegrees(mDeskDockRotation));
            when(mMockRes.getInteger(com.android.internal.R.integer.config_undockedHdmiRotation))
                    .thenReturn(convertRotationToDegrees(mUndockedHdmiRotation));
            when(mMockRes.getBoolean(
                    com.android.internal.R.bool.config_windowManagerHalfFoldAutoRotateOverride))
                    .thenReturn(mSupportHalfFoldAutoRotateOverride);
        }

        private void verifySetup() {
            verify(mMockSensorManager, atLeast(0)).registerListener(
                    mHingeAngleSensorListenerCaptor.capture(), eq(mMockHingeAngleSensor), anyInt(),
                    any());

            captureObservers();
        }
    }

    private class TestDisplayRotation extends DisplayRotation {
        IntConsumer mProposedRotationCallback;

        TestDisplayRotation(DisplayContent dc, DisplayAddress address, DisplayPolicy policy,
                DisplayWindowSettings displayWindowSettings, Context context,
                DeviceStateController deviceStateController) {
            super(mWmService, dc, address, policy, displayWindowSettings, context, new Object(),
                    deviceStateController, mock(DisplayRotationCoordinator.class));
        }

        @Override
        DisplayRotationImmersiveAppCompatPolicy initImmersiveAppCompatPolicy(
                WindowManagerService service, DisplayContent displayContent) {
            return mDisplayRotationImmersiveAppCompatPolicyMock;
        }

        @Override
        void dispatchProposedRotation(int rotation) {
            if (mProposedRotationCallback != null) {
                mProposedRotationCallback.accept(rotation);
            }
        }

        @Override
        Handler getHandler() {
            return mHandler;
        }

        @Override
        long uptimeMillis() {
            return sCurrentUptimeMillis;
        }
    }
}
