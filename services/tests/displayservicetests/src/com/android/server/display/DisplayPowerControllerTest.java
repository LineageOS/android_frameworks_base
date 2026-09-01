/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.inOrder;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.server.display.AutomaticBrightnessController.AUTO_BRIGHTNESS_MODE_BEDTIME_WEAR;
import static com.android.server.display.AutomaticBrightnessController.AUTO_BRIGHTNESS_MODE_CHARGING;
import static com.android.server.display.AutomaticBrightnessController.AUTO_BRIGHTNESS_MODE_DEFAULT;
import static com.android.server.display.AutomaticBrightnessController.AUTO_BRIGHTNESS_MODE_DOZE;
import static com.android.server.display.AutomaticBrightnessController.AUTO_BRIGHTNESS_MODE_IDLE;
import static com.android.server.display.TestUtilsKt.TEST_SENSOR_NAME;
import static com.android.server.display.TestUtilsKt.createSensor;
import static com.android.server.display.TestUtilsKt.createSensorEvent;
import static com.android.server.display.config.DisplayDeviceConfigTestUtilsKt.createSensorData;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.description;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.Resources;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.DisplayManagerInternal.DisplayPowerCallbacks;
import android.hardware.display.DisplayManagerInternal.DisplayPowerRequest;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.os.test.TestLooper;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.testing.TestableContext;
import android.util.FloatProperty;
import android.util.SparseArray;
import android.util.Spline;
import android.view.Display;
import android.view.DisplayInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.app.IBatteryStats;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.LocalServices;
import com.android.server.am.BatteryStatsService;
import com.android.server.display.RampAnimator.DualRampAnimator;
import com.android.server.display.brightness.BrightnessEvent;
import com.android.server.display.brightness.BrightnessOverride;
import com.android.server.display.brightness.BrightnessRangeOverride;
import com.android.server.display.brightness.BrightnessReason;
import com.android.server.display.brightness.clamper.BrightnessClamperController;
import com.android.server.display.brightness.clamper.BrightnessClamperController.DisplayDeviceData;
import com.android.server.display.brightness.strategy.AutoBrightnessFallbackStrategy;
import com.android.server.display.brightness.strategy.AutomaticBrightnessStrategy;
import com.android.server.display.brightness.strategy.DozeBrightnessStrategy;
import com.android.server.display.brightness.strategy.FallbackBrightnessStrategy;
import com.android.server.display.brightness.strategy.OverrideBrightnessStrategy;
import com.android.server.display.brightness.strategy.ScreenOffBrightnessStrategy;
import com.android.server.display.brightness.strategy.TemporaryBrightnessStrategy;
import com.android.server.display.color.ColorDisplayService;
import com.android.server.display.config.AutoBrightnessConfigData;
import com.android.server.display.config.BrightnessAnimationConfigData;
import com.android.server.display.config.DisplayConfigSourceReason;
import com.android.server.display.config.HighBrightnessModeData;
import com.android.server.display.config.HysteresisLevels;
import com.android.server.display.feature.flags.Flags;
import com.android.server.display.layout.Layout;
import com.android.server.display.plugin.PluginManager;
import com.android.server.display.whitebalance.DisplayWhiteBalanceController;
import com.android.server.policy.WindowManagerPolicy;
import com.android.server.testutils.OffsettableClock;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;

import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public final class DisplayPowerControllerTest {
    private static final int DISPLAY_ID = Display.DEFAULT_DISPLAY;
    private static final String UNIQUE_ID = "unique_id_test123";
    private static final int FOLLOWER_DISPLAY_ID = DISPLAY_ID + 1;
    private static final String FOLLOWER_UNIQUE_ID = "unique_id_456";
    private static final int SECOND_FOLLOWER_DISPLAY_ID = FOLLOWER_DISPLAY_ID + 1;
    private static final String SECOND_FOLLOWER_UNIQUE_DISPLAY_ID = "unique_id_789";
    private static final float PROX_SENSOR_MAX_RANGE = 5;
    private static final float DOZE_SCALE_FACTOR = 0.34f;
    private static final float DEFAULT_DOZE_BRIGHTNESS = 0.121f;
    private static final float OVERRIDE_BRIGHTNESS = 0.567f;

    private static final float BRIGHTNESS_RAMP_RATE_FAST_DECREASE = 0.3f;
    private static final float BRIGHTNESS_RAMP_RATE_FAST_INCREASE = 0.4f;
    private static final float BRIGHTNESS_RAMP_RATE_SLOW_DECREASE = 0.1f;
    private static final float BRIGHTNESS_RAMP_RATE_SLOW_INCREASE = 0.2f;
    private static final float BRIGHTNESS_RAMP_RATE_SLOW_INCREASE_IDLE = 0.5f;
    private static final float BRIGHTNESS_RAMP_RATE_SLOW_DECREASE_IDLE = 0.6f;

    private static final long BRIGHTNESS_RAMP_INCREASE_MAX = 1000;
    private static final long BRIGHTNESS_RAMP_DECREASE_MAX = 2000;
    private static final long BRIGHTNESS_RAMP_INCREASE_MAX_IDLE = 3000;
    private static final long BRIGHTNESS_RAMP_DECREASE_MAX_IDLE = 4000;
    private static final float BRIGHTENING_RAMP_GAMMA = 0.234f;
    private static final float DARKENING_RAMP_GAMMA = 0.123f;

    private OffsettableClock mClock;
    private TestLooper mTestLooper;
    private Handler mHandler;
    private DisplayPowerControllerHolder mHolder;
    private DisplayBrightnessState mDisplayBrightnessState;
    private Sensor mProxSensor;

    @Mock
    private DisplayPowerCallbacks mDisplayPowerCallbacksMock;
    @Mock
    private SensorManager mSensorManagerMock;
    @Mock
    private DisplayBlanker mDisplayBlankerMock;
    @Mock
    private BrightnessTracker mBrightnessTrackerMock;
    @Mock
    private WindowManagerPolicy mWindowManagerPolicyMock;
    @Mock
    private PowerManager mPowerManagerMock;
    @Mock
    private ColorDisplayService.ColorDisplayServiceInternal mCdsiMock;
    @Mock
    private DisplayWhiteBalanceController mDisplayWhiteBalanceControllerMock;
    @Mock
    private PluginManager mMockPluginManager;
    @Mock
    private DisplayManagerInternal.DisplayOffloadSession mDisplayOffloadSession;
    @Mock
    private IBatteryStats mMockBatteryStats;
    @Mock
    private Spline mLuxDeltaToRampIncreaseMaxMillis;
    @Mock
    private Spline mLuxDeltaToRampDecreaseMaxMillis;
    @Captor
    private ArgumentCaptor<SensorEventListener> mSensorEventListenerCaptor;

    @Rule
    public final TestableContext mContext = new TestableContext(
            InstrumentationRegistry.getInstrumentation().getContext());

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .setStrictness(Strictness.LENIENT)
                    .spyStatic(SystemProperties.class)
                    .spyStatic(BatteryStatsService.class)
                    .build();

    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() throws Exception {
        mClock = new OffsettableClock.Stopped();
        mTestLooper = new TestLooper(mClock::now);
        mHandler = new Handler(mTestLooper.getLooper());
        mDisplayBrightnessState = DisplayBrightnessState.builder().build();

        // Set some settings to minimize unexpected events and have a consistent starting state
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putFloatForUser(mContext.getContentResolver(),
                Settings.System.SCREEN_AUTO_BRIGHTNESS_ADJ, 0, UserHandle.USER_CURRENT);

        addLocalServiceMock(WindowManagerPolicy.class, mWindowManagerPolicyMock);
        addLocalServiceMock(ColorDisplayService.ColorDisplayServiceInternal.class,
                mCdsiMock);

        mContext.addMockSystemService(PowerManager.class, mPowerManagerMock);

        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_displayColorFadeDisabled, false);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.fraction.config_screenAutoBrightnessDozeScaleFactor,
                DOZE_SCALE_FACTOR);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.integer.config_temporaryBrightnessTimeout, 5000);

        doAnswer((Answer<Void>) invocationOnMock -> null).when(() ->
                SystemProperties.set(anyString(), any()));
        doAnswer((Answer<IBatteryStats>) invocationOnMock -> mMockBatteryStats)
                .when(BatteryStatsService::getService);

        setUpSensors();
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(WindowManagerPolicy.class);
        LocalServices.removeServiceForTest(ColorDisplayService.ColorDisplayServiceInternal.class);
    }

    @Test
    public void testReleaseProxSuspendBlockersOnExit() throws Exception {
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        // Send a display power request
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        dpr.useProximitySensor = true;
        mHolder.dpc.requestPowerState(dpr, false /* waitForNegativeProximity */);

        // Run updatePowerState to start listener for the prox sensor
        advanceTime(1);

        SensorEventListener listener = getSensorEventListener(mProxSensor);
        assertNotNull(listener);

        listener.onSensorChanged(createSensorEvent(mProxSensor, /* value= */ 5));
        advanceTime(1);

        // two times, one for unfinished business and one for proximity
        verify(mHolder.wakelockController).acquireWakelock(
                WakelockController.WAKE_LOCK_UNFINISHED_BUSINESS);
        verify(mHolder.wakelockController).acquireWakelock(
                WakelockController.WAKE_LOCK_PROXIMITY_DEBOUNCE);

        mHolder.dpc.stop();
        advanceTime(1);
        verify(mHolder.wakelockController).releaseAll();
    }

    @Test
    public void testScreenOffBecauseOfProximity() throws Exception {
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        // Send a display power request
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        dpr.useProximitySensor = true;
        mHolder.dpc.requestPowerState(dpr, false /* waitForNegativeProximity */);

        // Run updatePowerState to start listener for the prox sensor
        advanceTime(1);

        SensorEventListener listener = getSensorEventListener(mProxSensor);
        assertNotNull(listener);

        // Send a positive proximity event
        listener.onSensorChanged(createSensorEvent(mProxSensor, /* value= */ 1));
        advanceTime(1);

        // The display should have been turned off
        verify(mHolder.displayPowerState)
                .setScreenState(Display.STATE_OFF, Display.STATE_REASON_DEFAULT_POLICY);

        clearInvocations(mHolder.displayPowerState);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);
        // Send a negative proximity event
        listener.onSensorChanged(createSensorEvent(mProxSensor,
                (int) PROX_SENSOR_MAX_RANGE + 1));
        // Advance time by less than PROXIMITY_SENSOR_NEGATIVE_DEBOUNCE_DELAY
        advanceTime(1);

        // The prox sensor is debounced so the display should not have been turned back on yet
        verify(mHolder.displayPowerState, never())
                .setScreenState(Display.STATE_ON, Display.STATE_REASON_DEFAULT_POLICY);

        // Advance time by more than PROXIMITY_SENSOR_NEGATIVE_DEBOUNCE_DELAY
        advanceTime(1000);

        // The display should have been turned back on
        verify(mHolder.displayPowerState)
                .setScreenState(Display.STATE_ON, Display.STATE_REASON_DEFAULT_POLICY);
    }

    @Test
    public void testScreenOffBecauseOfProximity_ProxSensorGone() throws Exception {
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        // Send a display power request
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        dpr.useProximitySensor = true;
        mHolder.dpc.requestPowerState(dpr, false /* waitForNegativeProximity */);

        // Run updatePowerState to start listener for the prox sensor
        advanceTime(1);

        SensorEventListener listener = getSensorEventListener(mProxSensor);
        assertNotNull(listener);

        // Send a positive proximity event
        listener.onSensorChanged(createSensorEvent(mProxSensor, /* value= */ 1));
        advanceTime(1);

        // The display should have been turned off
        verify(mHolder.displayPowerState)
                .setScreenState(Display.STATE_OFF, Display.STATE_REASON_DEFAULT_POLICY);

        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);
        // The display device changes and we no longer have a prox sensor
        reset(mSensorManagerMock);
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mock(DisplayDeviceConfig.class), /* isEnabled= */ true);
        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);

        advanceTime(1); // Run updatePowerState

        // The display should have been turned back on and the listener should have been
        // unregistered
        verify(mHolder.displayPowerState)
                .setScreenState(Display.STATE_ON, Display.STATE_REASON_DEFAULT_POLICY);
        verify(mSensorManagerMock).unregisterListener(listener);
    }

    @Test
    public void testProximitySensorListenerNotRegisteredForNonDefaultDisplay() {
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        // send a display power request
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        dpr.useProximitySensor = true;
        final DisplayPowerControllerHolder followerDpc =
                createDisplayPowerController(FOLLOWER_DISPLAY_ID, FOLLOWER_UNIQUE_ID);
        followerDpc.dpc.requestPowerState(dpr, false /* waitForNegativeProximity */);

        // Run updatePowerState
        advanceTime(1);

        verify(mSensorManagerMock, never()).registerListener(any(SensorEventListener.class),
                eq(mProxSensor), anyInt(), any(Handler.class));
    }

    @Test
    public void testDisplayBrightnessFollowers_BothDpcsSupportNits() {
        DisplayPowerControllerHolder followerDpc =
                createDisplayPowerController(FOLLOWER_DISPLAY_ID, FOLLOWER_UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(followerDpc.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        followerDpc.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();

        mHolder.dpc.addDisplayBrightnessFollower(followerDpc.dpc);

        // Test different float scale values
        float leadBrightness = 0.3f;
        float followerBrightness = 0.4f;
        float nits = 300;
        when(mHolder.automaticBrightnessController.convertToNits(leadBrightness)).thenReturn(nits);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(followerBrightness);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(leadBrightness);
        listener.onBrightnessChanged(leadBrightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(leadBrightness), anyFloat(), anyFloat(), eq(false),
                anyFloat());
        verify(followerDpc.animator).animateTo(eq(followerBrightness), anyFloat(),
                anyFloat(), eq(false), anyFloat());

        clearInvocations(mHolder.animator, followerDpc.animator);

        // Test the same float scale value
        float brightness = 0.6f;
        nits = 600;
        when(mHolder.automaticBrightnessController.convertToNits(brightness)).thenReturn(nits);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(brightness);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerDpc.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
    }

    @Test
    public void testDisplayBrightnessFollowers_FollowerDoesNotSupportNits() {
        DisplayPowerControllerHolder followerDpc =
                createDisplayPowerController(FOLLOWER_DISPLAY_ID, FOLLOWER_UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(followerDpc.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        followerDpc.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();

        mHolder.dpc.addDisplayBrightnessFollower(followerDpc.dpc);

        float brightness = 0.3f;
        when(mHolder.automaticBrightnessController.convertToNits(brightness)).thenReturn(300f);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(anyFloat()))
                .thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerDpc.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
    }

    @Test
    public void testDisplayBrightnessFollowers_LeadDpcDoesNotSupportNits() {
        DisplayPowerControllerHolder followerDpc =
                createDisplayPowerController(FOLLOWER_DISPLAY_ID, FOLLOWER_UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(followerDpc.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        followerDpc.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();

        mHolder.dpc.addDisplayBrightnessFollower(followerDpc.dpc);

        float brightness = 0.3f;
        when(mHolder.automaticBrightnessController.convertToNits(anyFloat())).thenReturn(-1f);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerDpc.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
    }

    @Test
    public void testDisplayBrightnessFollowers_NeitherDpcSupportsNits() {
        DisplayPowerControllerHolder followerDpc =
                createDisplayPowerController(FOLLOWER_DISPLAY_ID, FOLLOWER_UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(followerDpc.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        followerDpc.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();

        mHolder.dpc.addDisplayBrightnessFollower(followerDpc.dpc);

        float brightness = 0.3f;
        when(mHolder.automaticBrightnessController.convertToNits(anyFloat())).thenReturn(-1f);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(anyFloat()))
                .thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerDpc.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
    }

    @Test
    public void testDisplayBrightnessFollowers_AutomaticBrightness() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        DisplayPowerControllerHolder followerDpc =
                createDisplayPowerController(FOLLOWER_DISPLAY_ID, FOLLOWER_UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(followerDpc.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        float leadBrightness = 0.1f;
        float rawLeadBrightness = 0.3f;
        float followerBrightness = 0.4f;
        float nits = 300;
        float ambientLux = 3000;
        when(mHolder.automaticBrightnessController.getRawAutomaticScreenBrightness())
                .thenReturn(rawLeadBrightness);
        when(mHolder.automaticBrightnessController
                .getAutomaticScreenBrightness(any(BrightnessEvent.class)))
                .thenReturn(leadBrightness);
        when(mHolder.automaticBrightnessController.convertToNits(rawLeadBrightness))
                .thenReturn(nits);
        when(mHolder.automaticBrightnessController.getAmbientLux()).thenReturn(ambientLux);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(followerBrightness);
        when(mHolder.dpc.mDisplayBrightnessController.convertToNits(leadBrightness))
                .thenReturn(nits);
        when(mHolder.dpc.mDisplayBrightnessController.getBrightnessFromNits(anyFloat()))
                .thenReturn(followerBrightness);

        mHolder.dpc.addDisplayBrightnessFollower(followerDpc.dpc);
        advanceTime(1);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        followerDpc.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(leadBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerDpc.hbmController).onAmbientLuxChange(ambientLux);
        verify(followerDpc.animator).animateTo(eq(followerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(leadBrightness);
        when(followerDpc.displayPowerState.getScreenBrightness()).thenReturn(followerBrightness);
        clearInvocations(mHolder.animator, followerDpc.animator);

        leadBrightness = 0.05f;
        rawLeadBrightness = 0.2f;
        followerBrightness = 0.3f;
        nits = 200;
        ambientLux = 2000;
        when(mHolder.automaticBrightnessController.getRawAutomaticScreenBrightness())
                .thenReturn(rawLeadBrightness);
        when(mHolder.automaticBrightnessController
                .getAutomaticScreenBrightness(any(BrightnessEvent.class)))
                .thenReturn(leadBrightness);
        when(mHolder.automaticBrightnessController.convertToNits(rawLeadBrightness))
                .thenReturn(nits);
        when(mHolder.automaticBrightnessController.getAmbientLux()).thenReturn(ambientLux);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(followerBrightness);
        when(mHolder.dpc.mDisplayBrightnessController.convertToNits(leadBrightness))
                .thenReturn(nits);
        when(mHolder.dpc.mDisplayBrightnessController.getBrightnessFromNits(anyFloat()))
                .thenReturn(followerBrightness);

        mHolder.dpc.updateBrightness();
        advanceTime(1); // Run updatePowerState

        // The second time, the animation rate should be slow
        verify(mHolder.animator).animateTo(eq(leadBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_SLOW_DECREASE), eq(false), anyFloat());
        verify(followerDpc.hbmController).onAmbientLuxChange(ambientLux);
        verify(followerDpc.animator).animateTo(eq(followerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_SLOW_DECREASE), eq(false), anyFloat());
    }

    @Test
    public void testDisplayBrightnessFollowersRemoval_RemoveSingleFollower() {
        DisplayPowerControllerHolder followerDpc = createDisplayPowerController(FOLLOWER_DISPLAY_ID,
                FOLLOWER_UNIQUE_ID);
        DisplayPowerControllerHolder secondFollowerDpc = createDisplayPowerController(
                SECOND_FOLLOWER_DISPLAY_ID, SECOND_FOLLOWER_UNIQUE_DISPLAY_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(followerDpc.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(secondFollowerDpc.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        followerDpc.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        secondFollowerDpc.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();

        // Set the initial brightness on the DPC we're going to remove so we have a fixed value for
        // it to return to.
        listenerCaptor = ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(followerDpc.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener followerListener = listenerCaptor.getValue();
        final float initialFollowerBrightness = 0.3f;
        when(followerDpc.brightnessSetting.getBrightness()).thenReturn(initialFollowerBrightness);
        followerListener.onBrightnessChanged(initialFollowerBrightness);
        advanceTime(1);
        verify(followerDpc.animator).animateTo(eq(initialFollowerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(followerDpc.displayPowerState.getScreenBrightness())
                .thenReturn(initialFollowerBrightness);

        mHolder.dpc.addDisplayBrightnessFollower(followerDpc.dpc);
        mHolder.dpc.addDisplayBrightnessFollower(secondFollowerDpc.dpc);
        clearInvocations(followerDpc.animator);

        // Validate both followers are correctly registered and receiving brightness updates
        float brightness = 0.6f;
        float nits = 600;
        when(mHolder.automaticBrightnessController.convertToNits(brightness)).thenReturn(nits);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(brightness);
        when(secondFollowerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(brightness);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerDpc.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(secondFollowerDpc.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(brightness);
        when(followerDpc.displayPowerState.getScreenBrightness()).thenReturn(brightness);
        when(secondFollowerDpc.displayPowerState.getScreenBrightness()).thenReturn(brightness);
        clearInvocations(mHolder.animator, followerDpc.animator, secondFollowerDpc.animator);

        // Remove the first follower and validate it goes back to its original brightness.
        mHolder.dpc.removeDisplayBrightnessFollower(followerDpc.dpc);
        advanceTime(1);
        verify(followerDpc.animator).animateTo(eq(initialFollowerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_DECREASE), eq(false), anyFloat());

        when(followerDpc.displayPowerState.getScreenBrightness())
                .thenReturn(initialFollowerBrightness);
        clearInvocations(followerDpc.animator);

        // Change the brightness of the lead display and validate only the second follower responds
        brightness = 0.7f;
        nits = 700;
        when(mHolder.automaticBrightnessController.convertToNits(brightness)).thenReturn(nits);
        when(followerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(brightness);
        when(secondFollowerDpc.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(brightness);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerDpc.animator, never()).animateTo(anyFloat(), anyFloat(), anyFloat(),
                anyBoolean(), anyFloat());
        verify(secondFollowerDpc.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
    }

    @Test
    public void testDisplayBrightnessFollowersRemoval_RemoveAllFollowers() {
        DisplayPowerControllerHolder followerHolder =
                createDisplayPowerController(FOLLOWER_DISPLAY_ID, FOLLOWER_UNIQUE_ID);
        DisplayPowerControllerHolder secondFollowerHolder =
                createDisplayPowerController(SECOND_FOLLOWER_DISPLAY_ID,
                        SECOND_FOLLOWER_UNIQUE_DISPLAY_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(followerHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(secondFollowerHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        followerHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        secondFollowerHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();

        // Set the initial brightness on the DPCs we're going to remove so we have a fixed value for
        // it to return to.
        listenerCaptor = ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(followerHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener followerListener = listenerCaptor.getValue();
        listenerCaptor = ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(secondFollowerHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener secondFollowerListener =
                listenerCaptor.getValue();
        final float initialFollowerBrightness = 0.3f;
        when(followerHolder.brightnessSetting.getBrightness()).thenReturn(
                initialFollowerBrightness);
        when(secondFollowerHolder.brightnessSetting.getBrightness()).thenReturn(
                initialFollowerBrightness);
        followerListener.onBrightnessChanged(initialFollowerBrightness);
        secondFollowerListener.onBrightnessChanged(initialFollowerBrightness);
        advanceTime(1);
        verify(followerHolder.animator).animateTo(eq(initialFollowerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(secondFollowerHolder.animator).animateTo(eq(initialFollowerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(followerHolder.displayPowerState.getScreenBrightness())
                .thenReturn(initialFollowerBrightness);
        when(secondFollowerHolder.displayPowerState.getScreenBrightness())
                .thenReturn(initialFollowerBrightness);

        mHolder.dpc.addDisplayBrightnessFollower(followerHolder.dpc);
        mHolder.dpc.addDisplayBrightnessFollower(secondFollowerHolder.dpc);
        clearInvocations(followerHolder.animator, secondFollowerHolder.animator);

        // Validate both followers are correctly registered and receiving brightness updates
        float brightness = 0.6f;
        float nits = 600;
        when(mHolder.automaticBrightnessController.convertToNits(brightness)).thenReturn(nits);
        when(followerHolder.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(brightness);
        when(secondFollowerHolder.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(brightness);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(followerHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        verify(secondFollowerHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(brightness);
        when(followerHolder.displayPowerState.getScreenBrightness()).thenReturn(brightness);
        when(secondFollowerHolder.displayPowerState.getScreenBrightness()).thenReturn(brightness);
        clearInvocations(mHolder.animator, followerHolder.animator, secondFollowerHolder.animator);

        // Stop the lead DPC and validate that the followers go back to their original brightness.
        mHolder.dpc.stop();
        advanceTime(1);
        verify(followerHolder.animator).animateTo(eq(initialFollowerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_DECREASE), eq(false), anyFloat());
        verify(secondFollowerHolder.animator).animateTo(eq(initialFollowerBrightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_DECREASE), eq(false), anyFloat());
        clearInvocations(followerHolder.animator, secondFollowerHolder.animator);
    }

    @Test
    public void testDisplayBrightnessHdr_SkipAnimationOnHdrAppearance() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        final float sdrBrightness = 0.1f;
        final float hdrBrightness = 0.3f;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(sdrBrightness);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(sdrBrightness), eq(sdrBrightness),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(sdrBrightness);
        when(mHolder.displayPowerState.getSdrScreenBrightness()).thenReturn(sdrBrightness);

        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenReturn(new DisplayBrightnessState.Builder()
                        .setBrightness(sdrBrightness)
                        .setHdrBrightness(hdrBrightness)
                        .build());
        clearInvocations(mHolder.animator);

        mHolder.dpc.updateBrightness();
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(hdrBrightness), eq(sdrBrightness),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
    }

    @Test
    public void testDisplayBrightnessHdr_SkipAnimationOnHdrRemoval() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        final float sdrBrightness = 0.1f;
        final float hdrBrightness = 0.3f;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.automaticBrightnessController.isInIdleMode()).thenReturn(true);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(sdrBrightness);

        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenReturn(new DisplayBrightnessState.Builder()
                        .setBrightness(sdrBrightness)
                        .setHdrBrightness(hdrBrightness)
                        .build());

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(hdrBrightness), eq(sdrBrightness),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(hdrBrightness);
        when(mHolder.displayPowerState.getSdrScreenBrightness()).thenReturn(sdrBrightness);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenReturn(new DisplayBrightnessState.Builder()
                        .setBrightness(sdrBrightness)
                        .build());

        clearInvocations(mHolder.animator);

        mHolder.dpc.updateBrightness();
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(sdrBrightness), eq(sdrBrightness),
                eq(BRIGHTNESS_RAMP_RATE_FAST_DECREASE), eq(false), anyFloat());
    }

    @Test
    public void testDoesNotSetScreenStateForNonDefaultDisplayUntilBootCompleted() {
        // We should still set screen state for the default display
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.displayPowerState).setScreenState(anyInt(), anyInt());

        mHolder = createDisplayPowerController(42, UNIQUE_ID);

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.displayPowerState, never()).setScreenState(anyInt(), anyInt());

        mHolder.dpc.onBootCompleted();
        advanceTime(1); // Run updatePowerState
        verify(mHolder.displayPowerState).setScreenState(anyInt(), anyInt());
    }

    @Test
    public void testSetScreenOffBrightnessSensorEnabled_PolicyIsOff() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);

        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof ScreenOffBrightnessStrategy);

        // The display turns on and we use the brightness value recommended by
        // ScreenOffBrightnessSensorController
        float brightness = 0.14f;
        setScreenOffLightSensorController(brightness);

        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(null))
                .thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof AutoBrightnessFallbackStrategy);
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(), anyFloat(), eq(false),
                anyFloat());
    }

    @Test
    public void testSetScreenOffBrightnessSensorEnabled_PolicyBright_DisplayIsOff() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);

        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof ScreenOffBrightnessStrategy);

        // The display turns on and we use the brightness value recommended by
        // ScreenOffBrightnessSensorController
        float brightness = 0.14f;
        setScreenOffLightSensorController(brightness);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(null))
                .thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);

        mHolder.dpc.updateBrightness();
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(), anyFloat(), eq(false),
                anyFloat());
        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof AutoBrightnessFallbackStrategy);
    }

    @Test
    public void testSetScreenOffBrightnessSensorEnabled_DisplayIsInDoze() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, false);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);

        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);

        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        dpr.dozeScreenBrightness = 0.1f;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof DozeBrightnessStrategy);

        // The display turns on and we use the brightness value recommended by
        // ScreenOffBrightnessSensorController
        float brightness = 0.121f;
        setScreenOffLightSensorController(brightness);
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(null))
                .thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);

        clearInvocations(mHolder.animator);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof AutoBrightnessFallbackStrategy);
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(), anyFloat(), eq(false),
                anyFloat());
    }

    @Test
    public void testSetScreenOffBrightnessSensorDisabled_AutoBrightnessIsDisabled() {
        // Tests are set up with manual brightness by default, so no need to set it here.
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof FallbackBrightnessStrategy);
    }

    @Test
    public void testSetScreenOffBrightnessSensorDisabled_DisplayIsDisabled() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID, /* isEnabled= */ false);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof FallbackBrightnessStrategy);
    }

    @Test
    public void testSetScreenOffBrightnessSensorDisabled_DisplayIsOn() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                null)).thenReturn(0.3f);

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof FallbackBrightnessStrategy);
    }

    @Test
    public void testSetScreenOffBrightnessSensorDisabled_AutoBrightnessInDoze() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, true);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof AutomaticBrightnessStrategy);
    }

    @Test
    public void testAutoBrightnessEnabled_DisplayIsOn() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        float brightness = 0.12f;
        float luxDelta = 200;
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(any()))
                .thenReturn(brightness);
        when(mHolder.automaticBrightnessController.getLuxDelta()).thenReturn(luxDelta);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_BRIGHT,
                Display.STATE_ON, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        verify(mHolder.hbmController)
                .setAutoBrightnessEnabled(AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED);
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(), anyFloat(), eq(false),
                eq(luxDelta));
    }

    @Test
    public void testAutoBrightnessEnabled_DisplayIsInDoze() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, true);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_DOZE,
                Display.STATE_DOZE, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        verify(mHolder.hbmController)
                .setAutoBrightnessEnabled(AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED);
    }

    @Test
    public void testAutoBrightnessEnabled_DisplayIsInDoze_OffloadAllows() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, true);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(true);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_DOZE,
                Display.STATE_DOZE, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        verify(mHolder.hbmController)
                .setAutoBrightnessEnabled(AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED);
    }

    @Test
    public void testAutoBrightnessDisabled_ManualBrightnessMode() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_DISABLED,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_BRIGHT,
                Display.STATE_ON, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        verify(mHolder.hbmController)
                .setAutoBrightnessEnabled(AutomaticBrightnessController.AUTO_BRIGHTNESS_DISABLED);
    }

    @Test
    public void testAutoBrightnessDisabled_DisplayIsOff() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_OFF_DUE_TO_DISPLAY_STATE,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_OFF,
                Display.STATE_OFF, /* useNormalBrightnessForDoze */ false,
                /* shouldResetShortTermModel= */ false
        );
        verify(mHolder.hbmController).setAutoBrightnessEnabled(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_OFF_DUE_TO_DISPLAY_STATE);
    }

    @Test
    public void testAutoBrightnessDisabled_DisplayIsInDoze_ConfigDoesNotAllow() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, false);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_OFF_DUE_TO_DISPLAY_STATE,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_DOZE,
                Display.STATE_DOZE, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        verify(mHolder.hbmController).setAutoBrightnessEnabled(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_OFF_DUE_TO_DISPLAY_STATE);
    }

    @Test
    public void testAutoBrightnessDisabled_DisplayIsInDoze_OffloadDoesNotAllow() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, true);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(false);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_OFF_DUE_TO_DISPLAY_STATE,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_DOZE,
                Display.STATE_DOZE, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        verify(mHolder.hbmController).setAutoBrightnessEnabled(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_OFF_DUE_TO_DISPLAY_STATE);
    }

    @Test
    public void testAutoBrightnessDisabled_FollowerDisplay() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mHolder.dpc.setBrightnessToFollow(0.3f, -1, 0, /* slowChange= */ false);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_DISABLED,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_BRIGHT,
                Display.STATE_ON, /* useNormalBrightnessForDoze */ false,
                /* shouldResetShortTermModel= */ false
        );

        // HBM should be allowed for the follower display
        verify(mHolder.hbmController)
                .setAutoBrightnessEnabled(AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED);
    }

    @Test
    public void testAutoBrightnessUnavailable_ExternalDisplay() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_BRIGHT,
                Display.STATE_ON, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        clearInvocations(mHolder.automaticBrightnessController);

        // The display becomes external
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mock(DisplayDeviceConfig.class), /* isEnabled= */ true);
        mHolder.display.getPrimaryDisplayDeviceLocked().getDisplayDeviceInfoLocked().type =
                Display.TYPE_EXTERNAL;
        mHolder.display.getDisplayInfoLocked().type = Display.TYPE_EXTERNAL;
        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController, never()).configure(
                /* state= */ anyInt(), /* configuration= */ any(), /* brightness= */ anyFloat(),
                /* userChangedBrightness= */ anyBoolean(), /* adjustment= */ anyFloat(),
                /* userChangedAutoBrightnessAdjustment= */ anyBoolean(),
                /* displayPolicy= */ anyInt(), /* displayState= */ anyInt(),
                /* useNormalBrightnessForDoze= */ anyBoolean(),
                /* shouldResetShortTermModel= */ anyBoolean()
        );
        clearInvocations(mHolder.automaticBrightnessController);

        // The display becomes internal
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mock(DisplayDeviceConfig.class), /* isEnabled= */ true);
        mHolder.display.getPrimaryDisplayDeviceLocked().getDisplayDeviceInfoLocked().type =
                Display.TYPE_INTERNAL;
        mHolder.display.getDisplayInfoLocked().type = Display.TYPE_INTERNAL;
        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController).configure(
                AutomaticBrightnessController.AUTO_BRIGHTNESS_ENABLED,
                /* configuration= */ null, PowerManager.BRIGHTNESS_INVALID_FLOAT,
                /* userChangedBrightness= */ false, /* adjustment= */ 0,
                /* userChangedAutoBrightnessAdjustment= */ false, DisplayPowerRequest.POLICY_BRIGHT,
                Display.STATE_ON, /* useNormalBrightnessForDoze= */ false,
                /* shouldResetShortTermModel= */ false
        );
        clearInvocations(mHolder.automaticBrightnessController);
    }

    @Test
    public void testBrightnessNitsPersistWhenDisplayDeviceChanges() {
        float brightness = 0.3f;
        float nits = 500;
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_persistBrightnessNitsForDefaultDisplay,
                true);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.automaticBrightnessController.convertToNits(brightness)).thenReturn(nits);

        mHolder.dpc.setBrightness(brightness);
        verify(mHolder.brightnessSetting).setBrightnessNitsForDefaultDisplay(nits);

        float newBrightness = 0.4f;
        when(mHolder.brightnessSetting.getBrightnessNitsForDefaultDisplay()).thenReturn(nits);
        when(mHolder.automaticBrightnessController.getBrightnessFromNits(nits))
                .thenReturn(newBrightness);
        mHolder.dpc.mDisplayBrightnessController.setAndNotifyCurrentScreenBrightness(newBrightness);
        // New display device
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mock(DisplayDeviceConfig.class), /* isEnabled= */ true);
        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof FallbackBrightnessStrategy);
        verify(mHolder.animator, times(2)).animateTo(eq(newBrightness),
                anyFloat(), anyFloat(), eq(false), anyFloat());
    }

    @Test
    public void testLightSensorChangedBeforeSetupAutoBrightness() throws Exception {
        // Initialize mPowerState
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        clearInvocations(mHolder.injector);

        // Now simulate a display change with a different light sensor
        Sensor newLightSensor = createSensor(Sensor.TYPE_LIGHT, Sensor.STRING_TYPE_LIGHT,
                "new_light_sensor_name", 10000);
        when(mSensorManagerMock.getSensorList(eq(Sensor.TYPE_ALL)))
                .thenReturn(List.of(mProxSensor, newLightSensor));

        DisplayDeviceConfig configMock = mock(DisplayDeviceConfig.class);
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                configMock, /* isEnabled= */ true);
        when(configMock.getAmbientLightSensor()).thenReturn(
                createSensorData(Sensor.STRING_TYPE_LIGHT, "new_light_sensor_name"));

        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);
        advanceTime(1); // Process the display change

        // Verify getAutomaticBrightnessController was called with the new light sensor
        verify(mHolder.injector).getAutomaticBrightnessController(
                any(AutomaticBrightnessController.Callbacks.class),
                any(Looper.class),
                eq(mSensorManagerMock),
                /* lightSensor= */ eq(newLightSensor),
                /* brightnessMappingStrategyMap= */ any(SparseArray.class),
                /* lightSensorWarmUpTime= */ anyInt(),
                /* brightnessMin= */ anyFloat(),
                /* brightnessMax= */ anyFloat(),
                /* dozeScaleFactor */ anyFloat(),
                /* lightSensorRate= */ anyInt(),
                /* initialLightSensorRate= */ anyInt(),
                any(AutoBrightnessConfigData.class),
                /* resetAmbientLuxAfterWarmUpConfig= */ anyBoolean(),
                any(HysteresisLevels.class),
                any(HysteresisLevels.class),
                any(HysteresisLevels.class),
                any(HysteresisLevels.class),
                any(Context.class),
                any(HighBrightnessModeController.class),
                any(BrightnessClamperController.class),
                /* ambientLightHorizonShort= */ anyInt(),
                /* ambientLightHorizonLong= */ anyInt(),
                anyFloat(),
                anyFloat()
        );
    }

    @Test
    public void testShortTermModelPersistsWhenDisplayDeviceChanges() {
        float lux = 2000;
        float nits = 500;
        when(mHolder.automaticBrightnessController.getUserLux()).thenReturn(lux);
        when(mHolder.automaticBrightnessController.getUserNits()).thenReturn(nits);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);
        clearInvocations(mHolder.injector);

        // New display device
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mock(DisplayDeviceConfig.class), /* isEnabled= */ true);
        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);
        advanceTime(1);

        verify(mHolder.injector).getAutomaticBrightnessController(
                any(AutomaticBrightnessController.Callbacks.class),
                any(Looper.class),
                eq(mSensorManagerMock),
                /* lightSensor= */ any(),
                /* brightnessMappingStrategyMap= */ any(SparseArray.class),
                /* lightSensorWarmUpTime= */ anyInt(),
                /* brightnessMin= */ anyFloat(),
                /* brightnessMax= */ anyFloat(),
                /* dozeScaleFactor */ anyFloat(),
                /* lightSensorRate= */ anyInt(),
                /* initialLightSensorRate= */ anyInt(),
                any(AutoBrightnessConfigData.class),
                /* resetAmbientLuxAfterWarmUpConfig= */ anyBoolean(),
                any(HysteresisLevels.class),
                any(HysteresisLevels.class),
                any(HysteresisLevels.class),
                any(HysteresisLevels.class),
                any(Context.class),
                any(HighBrightnessModeController.class),
                any(BrightnessClamperController.class),
                /* ambientLightHorizonShort= */ anyInt(),
                /* ambientLightHorizonLong= */ anyInt(),
                eq(lux),
                eq(nits)
        );
    }

    @Test
    public void testUpdateBrightnessThrottlingDataId() {
        String throttlingDataId = "throttling-data-id";
        mHolder.display.getDisplayInfoLocked().thermalBrightnessThrottlingDataId =
                throttlingDataId;
        clearInvocations(mHolder.display.getPrimaryDisplayDeviceLocked().getDisplayDeviceConfig());

        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        ArgumentCaptor<DisplayDeviceData> argumentCaptor = ArgumentCaptor.forClass(
                DisplayDeviceData.class);
        verify(mHolder.clamperController).onDisplayChanged(argumentCaptor.capture());
        assertEquals(throttlingDataId, argumentCaptor.getValue().getThermalThrottlingDataId());
    }

    @Test
    public void testSetBrightness_BrightnessShouldBeUnlamped() {
        float clampedBrightness = 0.6f;
        float unclampedBrightness = 0.8f;
        int userSerial = 123;
        when(mHolder.hbmController.getCurrentBrightnessMax()).thenReturn(clampedBrightness);

        mHolder.dpc.setBrightness(PowerManager.BRIGHTNESS_MAX);
        mHolder.dpc.setBrightness(unclampedBrightness, userSerial);

        InOrder inOrder = inOrder(mHolder.brightnessSetting);
        inOrder.verify(mHolder.brightnessSetting).setBrightness(PowerManager.BRIGHTNESS_MAX);
        inOrder.verify(mHolder.brightnessSetting).setUserSerial(userSerial);
        inOrder.verify(mHolder.brightnessSetting).setBrightness(unclampedBrightness);
    }

    @Test
    public void testDwbcCallsHappenOnHandler() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);

        // Send a display power request
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        dpr.useProximitySensor = true;
        mHolder.dpc.requestPowerState(dpr, false /* waitForNegativeProximity */);

        // Run updatePowerState
        advanceTime(1);

        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mHolder.config, /* isEnabled= */ true);

        // dispatch handler looper
        advanceTime(1);
        clearInvocations(mDisplayWhiteBalanceControllerMock, mHolder.automaticBrightnessController,
                mHolder.animator);
        mHolder.dpc.setAutomaticScreenBrightnessMode(AUTO_BRIGHTNESS_MODE_IDLE);
        verifyNoMoreInteractions(mDisplayWhiteBalanceControllerMock,
                mHolder.automaticBrightnessController,
                mHolder.animator);

        // dispatch handler looper
        advanceTime(1);
        verify(mHolder.automaticBrightnessController).switchMode(AUTO_BRIGHTNESS_MODE_IDLE,
                /* sendUpdate= */ true);
        verify(mHolder.animator).setAnimationTimeLimits(BRIGHTNESS_RAMP_INCREASE_MAX_IDLE,
                BRIGHTNESS_RAMP_DECREASE_MAX_IDLE, mLuxDeltaToRampIncreaseMaxMillis,
                mLuxDeltaToRampDecreaseMaxMillis);
        verify(mDisplayWhiteBalanceControllerMock).setStrongModeEnabled(true);
    }

    @Test
    public void testRampRatesIdle() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        float brightness = 0.6f;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.automaticBrightnessController.isInIdleMode()).thenReturn(true);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(brightness);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());

        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(brightness);
        brightness = 0.05f;
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(brightness);

        mHolder.dpc.updateBrightness();
        advanceTime(1); // Run updatePowerState

        // The second time, the animation rate should be slow
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_SLOW_DECREASE_IDLE), eq(false), anyFloat());

        brightness = 0.9f;
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(brightness);

        mHolder.dpc.updateBrightness();
        advanceTime(1); // Run updatePowerState
        // The third time, the animation rate should be slow
        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_SLOW_INCREASE_IDLE), eq(false), anyFloat());
    }

    @Test
    public void testRampRateForClampersControllerApplied() {
        float transitionRate = 1.5f;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(.2f);
        when(mHolder.displayPowerState.getSdrScreenBrightness()).thenReturn(.1f);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(),
                anyBoolean(), anyInt())).thenAnswer(
                invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                        .setIsSlowChange(invocation.getArgument(3))
                        .setBrightness(invocation.getArgument(2))
                        .setMaxBrightness(PowerManager.BRIGHTNESS_MAX)
                        .setCustomAnimationRate(transitionRate).build());

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator, atLeastOnce()).animateTo(anyFloat(), anyFloat(),
                eq(transitionRate), anyBoolean(), anyFloat());
    }

    @Test
    public void testRampRateForClampersControllerNotApplied_ifDoze() {
        float transitionRate = 1.5f;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        dpr.dozeScreenState = Display.STATE_UNKNOWN;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(.2f);
        when(mHolder.displayPowerState.getSdrScreenBrightness()).thenReturn(.1f);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(),
                anyBoolean(), anyInt())).thenAnswer(
                invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                        .setIsSlowChange(invocation.getArgument(3))
                        .setBrightness(invocation.getArgument(2))
                        .setMaxBrightness(PowerManager.BRIGHTNESS_MAX)
                        .setCustomAnimationRate(transitionRate).build());

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator, atLeastOnce()).animateTo(anyFloat(), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_DECREASE), anyBoolean(), anyFloat());
        verify(mHolder.animator, never()).animateTo(anyFloat(), anyFloat(),
                eq(transitionRate), anyBoolean(), anyFloat());
    }

    @Test
    public void testRampMaxTimeInteractiveThenIdle_DifferentValues() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID, /* isEnabled= */ true);

        // Send a display power request
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        dpr.useProximitySensor = true;
        mHolder.dpc.requestPowerState(dpr, false /* waitForNegativeProximity */);

        // Run updatePowerState
        advanceTime(1);

        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mHolder.config, /* isEnabled= */ true);
        verify(mHolder.animator).setAnimationTimeLimits(BRIGHTNESS_RAMP_INCREASE_MAX,
                BRIGHTNESS_RAMP_DECREASE_MAX, mLuxDeltaToRampIncreaseMaxMillis,
                mLuxDeltaToRampDecreaseMaxMillis);
        verify(mHolder.animator).setRampGammaValues(BRIGHTENING_RAMP_GAMMA, DARKENING_RAMP_GAMMA);

        // switch to idle mode
        mHolder.dpc.setAutomaticScreenBrightnessMode(AUTO_BRIGHTNESS_MODE_IDLE);
        advanceTime(1);

        // A second time, when switching to idle mode.
        verify(mHolder.animator).setAnimationTimeLimits(BRIGHTNESS_RAMP_INCREASE_MAX_IDLE,
                BRIGHTNESS_RAMP_DECREASE_MAX_IDLE, mLuxDeltaToRampIncreaseMaxMillis,
                mLuxDeltaToRampDecreaseMaxMillis);
    }

    @Test
    public void testRampMaxTimeIdle_DifferentValues() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID, /* isEnabled= */ true);

        // Send a display power request
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        dpr.useProximitySensor = true;
        mHolder.dpc.requestPowerState(dpr, false /* waitForNegativeProximity */);

        // Run updatePowerState
        advanceTime(1);

        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mHolder.config, /* isEnabled= */ true);

        // switch to idle mode
        mHolder.dpc.setAutomaticScreenBrightnessMode(AUTO_BRIGHTNESS_MODE_IDLE);

        // Process the MSG_SWITCH_AUTOBRIGHTNESS_MODE event
        advanceTime(1);
        verify(mHolder.animator).setAnimationTimeLimits(BRIGHTNESS_RAMP_INCREASE_MAX_IDLE,
                BRIGHTNESS_RAMP_DECREASE_MAX_IDLE, mLuxDeltaToRampIncreaseMaxMillis,
                mLuxDeltaToRampDecreaseMaxMillis);
    }

    @Test
    public void testDozeScreenStateOverride_toSupportedOffloadStateFromDoze_DisplayStateChanges() {
        // set up.
        int initState = Display.STATE_DOZE;
        int supportedTargetState = Display.STATE_DOZE_SUSPEND;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        doAnswer(invocation -> {
            when(mHolder.displayPowerState.getScreenState()).thenReturn(invocation.getArgument(0));
            return null;
        }).when(mHolder.displayPowerState).setScreenState(anyInt(), anyInt());
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);

        // start with DOZE.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        reset(mHolder.wakelockController);
        when(mHolder.wakelockController
                .acquireWakelock(WakelockController.WAKE_LOCK_OVERRIDE_DOZE_SCREEN_STATE))
                .thenReturn(true);
        mHolder.dpc.overrideDozeScreenState(
                supportedTargetState, Display.STATE_REASON_DEFAULT_POLICY);

        // Should get a wakelock to notify powermanager
        verify(mHolder.wakelockController).acquireWakelock(
                eq(WakelockController.WAKE_LOCK_OVERRIDE_DOZE_SCREEN_STATE));

        advanceTime(1); // Run updatePowerState
        verify(mHolder.displayPowerState)
                .setScreenState(supportedTargetState, Display.STATE_REASON_DEFAULT_POLICY);
        verify(mHolder.wakelockController).releaseWakelock(
                eq(WakelockController.WAKE_LOCK_OVERRIDE_DOZE_SCREEN_STATE));
    }

    @Test
    public void testDozeScreenStateOverride_toUnSupportedOffloadStateFromDoze_stateRemains() {
        // set up.
        int initState = Display.STATE_DOZE;
        int unSupportedTargetState = Display.STATE_ON;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        doAnswer(invocation -> {
            when(mHolder.displayPowerState.getScreenState()).thenReturn(invocation.getArgument(0));
            return null;
        }).when(mHolder.displayPowerState).setScreenState(anyInt(), anyInt());
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);

        // start with DOZE.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        mHolder.dpc.overrideDozeScreenState(
                unSupportedTargetState, Display.STATE_REASON_DEFAULT_POLICY);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.displayPowerState, never())
                .setScreenState(anyInt(), eq(Display.STATE_REASON_DEFAULT_POLICY));
    }

    @Test
    public void testDozeScreenStateOverride_toSupportedOffloadStateFromOFF_stateRemains() {
        // set up.
        int initState = Display.STATE_OFF;
        int supportedTargetState = Display.STATE_DOZE_SUSPEND;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        doAnswer(invocation -> {
            when(mHolder.displayPowerState.getScreenState()).thenReturn(invocation.getArgument(0));
            return null;
        }).when(mHolder.displayPowerState).setScreenState(anyInt(), anyInt());
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);

        // start with OFF.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        mHolder.dpc.overrideDozeScreenState(
                supportedTargetState, Display.STATE_REASON_DEFAULT_POLICY);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.displayPowerState, never()).setScreenState(anyInt(), anyInt());
    }

    @Test
    public void testOffloadBlocker_turnON_screenOnBlocked() {
        // set up.
        int initState = Display.STATE_OFF;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        when(mDisplayOffloadSession.blockScreenOn(any())).thenReturn(true);

        // start with OFF.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // go to ON.
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mDisplayOffloadSession).blockScreenOn(any(Runnable.class));
        verify(mDisplayOffloadSession, never()).cancelBlockScreenOn();

        // Set brightness
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        float brightness = 0.34f;
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        // Brightness should not be set if screen on blocked
        verify(mHolder.animator, never()).animateTo(/* linearFirstTarget= */ anyFloat(),
                /* linearSecondTarget= */ anyFloat(), /* rate= */ anyFloat(),
                /* ignoreAnimationLimits= */ anyBoolean(), anyFloat());
    }

    @Test
    public void testOffloadBlocker_turnON_noOffloadSession_screenOnNotBlocked() {
        // set up, do not set the offload session
        int initState = Display.STATE_OFF;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mDisplayOffloadSession.blockScreenOn(any())).thenReturn(true);

        // start with OFF.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // go to ON.
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mDisplayOffloadSession, never()).blockScreenOn(any(Runnable.class));
        verify(mDisplayOffloadSession, never()).cancelBlockScreenOn();

        // Set brightness
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        float brightness = 0.34f;
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness), /* linearSecondTarget= */ anyFloat(),
                /* rate= */ eq(0f), /* ignoreAnimationLimits= */ eq(false), anyFloat());
    }

    @Test
    public void testOffloadBlocker_turnOFF_screenOnNotBlocked() {
        // set up.
        int initState = Display.STATE_ON;
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        when(mDisplayOffloadSession.blockScreenOn(any())).thenReturn(true);

        // start with ON.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // go to OFF.
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // No cancelBlockScreenOn call because we didn't block.
        verify(mDisplayOffloadSession, never()).cancelBlockScreenOn();
    }

    @Test
    public void testOffloadBlocker_turnON_thenOFF_cancelBlockScreenOnNotCalledIfUnblocked() {
        // Set up.
        int initState = Display.STATE_OFF;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        ArgumentCaptor<Runnable> argumentCaptor = ArgumentCaptor.forClass(Runnable.class);
        when(mDisplayOffloadSession.blockScreenOn(argumentCaptor.capture())).thenReturn(true);

        // Start with OFF.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // Go to ON.
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mDisplayOffloadSession).blockScreenOn(any());

        // Unblocked
        argumentCaptor.getValue().run();
        advanceTime(1); // Run updatePowerState

        // Go to OFF immediately
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // No cancelBlockScreenOn call because we already unblocked
        verify(mDisplayOffloadSession, never()).cancelBlockScreenOn();
    }

    @Test
    public void testOffloadBlocker_turnON_thenOFF_cancelBlockScreenOn() {
        // Set up.
        int initState = Display.STATE_OFF;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        when(mDisplayOffloadSession.blockScreenOn(any())).thenReturn(true);

        // Start with OFF.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(initState);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // Go to ON.
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // We should call blockScreenOn
        verify(mDisplayOffloadSession).blockScreenOn(any(Runnable.class));

        // Go to OFF immediately
        dpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // We should call cancelBlockScreenOn
        verify(mDisplayOffloadSession).cancelBlockScreenOn();
    }

    @Test
    public void testBrightnessFromOffload() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        float brightness = 0.34f;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(null))
                .thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);

        mHolder.dpc.setBrightnessFromOffload(brightness);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        assertEquals(BrightnessReason.REASON_OFFLOAD, mHolder.dpc.mBrightnessReason.getReason());
    }

    @Test
    public void testBrightness_AutomaticHigherPriorityThanOffload() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        float brightness = 0.34f;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                null)).thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);

        mHolder.dpc.setBrightnessFromOffload(brightness);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        assertEquals(BrightnessReason.REASON_OFFLOAD, mHolder.dpc.mBrightnessReason.getReason());

        clearInvocations(mHolder.animator);
        // Now automatic brightness becomes available
        brightness = 0.22f;
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                null)).thenReturn(brightness);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(brightness);

        mHolder.dpc.updateBrightness();
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness), anyFloat(),
                eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE), eq(false), anyFloat());
        assertEquals(BrightnessReason.REASON_AUTOMATIC, mHolder.dpc.mBrightnessReason.getReason());
    }

    @Test
    public void testSwitchToDozeAutoBrightnessMode() {
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(AUTO_BRIGHTNESS_MODE_DOZE, /* sendUpdate= */ false);

        // Back to default mode
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(AUTO_BRIGHTNESS_MODE_DEFAULT, /* sendUpdate= */ false);
    }

    @Test
    public void testDoesNotSwitchFromIdleToDozeAutoBrightnessMode() {
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);
        when(mHolder.automaticBrightnessController.isInIdleMode()).thenReturn(true);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController, never())
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_DOZE), /* sendUpdate= */ anyBoolean());
    }

    @Test
    public void testSwitchToBedtimeAutoBrightnessMode_wearBedtimeEnabledAndBrightRequest() {
        Settings.Global.putInt(mContext.getContentResolver(), Settings.Global.Wearable.BEDTIME_MODE,
                /* value= */ 1);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_BEDTIME_WEAR), /* sendUpdate= */ anyBoolean());
    }

    @Test
    public void testNotSwitchToBedtimeAutoBrightnessMode_wearBedtimeDisabled() {
        Settings.Global.putInt(mContext.getContentResolver(), Settings.Global.Wearable.BEDTIME_MODE,
                /* value= */ 0);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_DEFAULT), /* sendUpdate= */ anyBoolean());
    }

    @Test
    public void testSwitchToDozeAutoBrightnessMode_wearBedtimeEnabledAndDozeRequest() {
        Settings.Global.putInt(mContext.getContentResolver(), Settings.Global.Wearable.BEDTIME_MODE,
                /* value= */ 1);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_BEDTIME_WEAR), /* sendUpdate= */ anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_BRIGHTNESS_MODE_CHARGING)
    public void testSwitchToChargingAutoBrightnessMode_chargingEnabledAndBrightRequest() {
        Settings.Global.putInt(mContext.getContentResolver(),
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, /* value= */ 1);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        mHolder.dpc.mChargingStateReceiver.setPlugged(true);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_DEFAULT), /* sendUpdate= */ anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_BRIGHTNESS_MODE_CHARGING)
    public void testSwitchToChargingAutoBrightnessMode_chargingEnabledAndDozeRequest() {
        Settings.Global.putInt(mContext.getContentResolver(),
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, /* value= */ 1);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        mHolder.dpc.mChargingStateReceiver.setPlugged(true);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_CHARGING), /* sendUpdate= */ anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_BRIGHTNESS_MODE_CHARGING)
    public void testNotSwitchToChargingAutoBrightnessMode_chargingExperienceDisabled()  {
        Settings.Global.putInt(mContext.getContentResolver(),
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, /* value= */ 0);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        mHolder.dpc.mChargingStateReceiver.setPlugged(true);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_DOZE), /* sendUpdate= */ anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_BRIGHTNESS_MODE_CHARGING)
    public void testNotSwitchToChargingAutoBrightnessMode_deviceUnplugged()  {
        Settings.Global.putInt(mContext.getContentResolver(),
                Settings.Global.Wearable.WEAR_CHARGING_EXPERIENCE_ENABLED, /* value= */ 0);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        mHolder.dpc.mChargingStateReceiver.setPlugged(false);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.automaticBrightnessController)
                .switchMode(eq(AUTO_BRIGHTNESS_MODE_DOZE), /* sendUpdate= */ anyBoolean());
    }

    @Test
    public void testOnSwitchUserUpdatesBrightness() {
        int userSerial = 12345;
        float brightness = 0.65f;

        mHolder.dpc.onSwitchUser(/* newUserId= */ 15, userSerial, brightness);
        advanceTime(1);

        verify(mHolder.brightnessSetting).setUserSerial(userSerial);
        verify(mHolder.brightnessSetting).setBrightness(brightness);
    }

    @Test
    public void testOnSwitchUserDoesNotAddUserDataPoint() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        int userSerial = 12345;
        float brightness = 0.65f;
        when(mHolder.automaticBrightnessController.hasValidAmbientLux()).thenReturn(true);
        when(mHolder.automaticBrightnessController.convertToAdjustedNits(brightness))
                .thenReturn(500f);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();

        mHolder.dpc.onSwitchUser(/* newUserId= */ 15, userSerial, brightness);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        verify(mHolder.automaticBrightnessController, never()).configure(
                /* state= */ anyInt(),
                /* configuration= */ any(),
                eq(brightness),
                /* userChangedBrightness= */ eq(true),
                /* adjustment= */ anyFloat(),
                /* userChangedAutoBrightnessAdjustment= */ anyBoolean(),
                /* displayPolicy= */ anyInt(),
                /* displayState= */ anyInt(),
                /* useNormalBrightnessForDoze= */ anyBoolean(),
                /* shouldResetShortTermModel= */ anyBoolean());
        verify(mBrightnessTrackerMock, never()).notifyBrightnessChanged(
                /* brightness= */ anyFloat(),
                /* userInitiated= */ eq(true),
                /* powerBrightnessFactor= */ anyFloat(),
                /* wasShortTermModelActive= */ anyBoolean(),
                /* isDefaultBrightnessConfig= */ anyBoolean(),
                /* uniqueDisplayId= */ any(),
                /* luxValues */ any(),
                /* luxTimestamps= */ any());
    }

    @Test
    public void testDozeManualBrightness_DpcRefactorDisabled() {
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        float brightness = 0.277f;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        when(mHolder.hbmController.getCurrentBrightnessMax())
                .thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState, initialize

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness * DOZE_SCALE_FACTOR),
                /* linearSecondTarget= */ anyFloat(), /* rate= */ anyFloat(),
                /* ignoreAnimationLimits= */ anyBoolean(), anyFloat());
        assertEquals(brightness * DOZE_SCALE_FACTOR, mHolder.dpc.getDozeBrightnessForOffload(),
                /* delta= */ 0);
        // This brightness shouldn't be stored in the setting
        verify(mHolder.brightnessSetting, never()).setBrightness(brightness * DOZE_SCALE_FACTOR);
    }

    @Test
    public void testDozeManualBrightness_DpcRefactorEnabled() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        float brightness = 0.277f;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        when(mHolder.hbmController.getCurrentBrightnessMax())
                .thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState, initialize

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness * DOZE_SCALE_FACTOR),
                /* linearSecondTarget= */ anyFloat(), /* rate= */ anyFloat(),
                /* ignoreAnimationLimits= */ anyBoolean(), anyFloat());
        assertEquals(brightness * DOZE_SCALE_FACTOR, mHolder.dpc.getDozeBrightnessForOffload(),
                /* delta= */ 0);
        // This brightness shouldn't be stored in the setting
        verify(mHolder.brightnessSetting, never()).setBrightness(brightness * DOZE_SCALE_FACTOR);
    }

    @Test
    public void testManualBrightness_stateOnPolicyDozeUseNormalBrightnessForDozeFalse_brightnessDoze() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowNormalBrightnessForDozePolicy, true);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        float brightness = 0.277f;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        when(mHolder.hbmController.getCurrentBrightnessMax())
                .thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.dozeScreenState = Display.STATE_ON;
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        dpr.useNormalBrightnessForDoze = false;
        // Confirm using doze brightness for dozing device.
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState, initialize

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness * DOZE_SCALE_FACTOR),
                /* linearSecondTarget= */ anyFloat(), /* rate= */ anyFloat(),
                /* ignoreAnimationLimits= */ anyBoolean(), anyFloat());
    }

    @Test
    public void testManualBrightness_stateOnPolicyDozeUseNormalBrightnessForDozeTrue_brightnessNormal() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowNormalBrightnessForDozePolicy, true);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        float brightness = 0.277f;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        when(mHolder.hbmController.getCurrentBrightnessMax())
                .thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.dozeScreenState = Display.STATE_ON;
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        dpr.useNormalBrightnessForDoze = true;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState, initialize

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness),
                /* linearSecondTarget= */ anyFloat(), /* rate= */ anyFloat(),
                /* ignoreAnimationLimits= */ anyBoolean(), anyFloat());
    }

    @Test
    public void testDozeManualBrightness_AbcIsNull() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID, /* isEnabled= */ true,
                /* isAutoBrightnessAvailable= */ false);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        float brightness = 0.277f;
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.brightnessSetting.getBrightness()).thenReturn(brightness);
        when(mHolder.hbmController.getCurrentBrightnessMax())
                .thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState, initialize

        ArgumentCaptor<BrightnessSetting.BrightnessSettingListener> listenerCaptor =
                ArgumentCaptor.forClass(BrightnessSetting.BrightnessSettingListener.class);
        verify(mHolder.brightnessSetting).registerListener(listenerCaptor.capture());
        BrightnessSetting.BrightnessSettingListener listener = listenerCaptor.getValue();
        listener.onBrightnessChanged(brightness);
        advanceTime(1); // Send messages, run updatePowerState

        verify(mHolder.animator).animateTo(eq(brightness * DOZE_SCALE_FACTOR),
                /* linearSecondTarget= */ anyFloat(), /* rate= */ anyFloat(),
                /* ignoreAnimationLimits= */ anyBoolean(), anyFloat());
        assertEquals(brightness * DOZE_SCALE_FACTOR, mHolder.dpc.getDozeBrightnessForOffload(),
                /* delta= */ 0);
    }

    @Test
    public void testDefaultDozeBrightness() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, false);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);
        when(mHolder.hbmController.getCurrentBrightnessMax())
                .thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(DEFAULT_DOZE_BRIGHTNESS),
                /* linearSecondTarget= */ anyFloat(), eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE),
                eq(false), anyFloat());
        // This brightness shouldn't be stored in the setting
        verify(mHolder.brightnessSetting, never()).setBrightness(DEFAULT_DOZE_BRIGHTNESS);

        // The display device changes and the default doze brightness changes
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mHolder.config, /* isEnabled= */ true);
        when(mHolder.config.getDefaultDozeBrightness()).thenReturn(DEFAULT_DOZE_BRIGHTNESS / 2);
        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);

        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(DEFAULT_DOZE_BRIGHTNESS / 2),
                /* linearSecondTarget= */ anyFloat(), eq(BRIGHTNESS_RAMP_RATE_FAST_INCREASE),
                eq(false), anyFloat());
    }

    @Test
    public void testDefaultDozeBrightness_ShouldNotBeUsedIfAutoBrightnessAllowedInDoze() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_allowAutoBrightnessWhileDozing, true);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.automaticBrightnessController.getAutomaticScreenBrightness(
                any(BrightnessEvent.class))).thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);
        when(mHolder.hbmController.getCurrentBrightnessMax())
                .thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.animator, never()).animateTo(eq(DEFAULT_DOZE_BRIGHTNESS),
                /* linearSecondTarget= */ anyFloat(), /* rate= */ anyFloat(),
                /* ignoreAnimationLimits= */ anyBoolean(), anyFloat());
    }

    @Test
    public void testManualBrightnessModeSavesBrightness() {
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Initialize

        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        advanceTime(1);

        verify(mHolder.brightnessSetting).saveIfNeeded();
    }

    @Test
    public void testBatteryStatNotes_enabledOnDefaultDisplay() throws Exception {
        verifyNoteScreenState(
                Display.DEFAULT_DISPLAY, Display.TYPE_INTERNAL, /* expectNote= */ true);
    }

    @Test
    public void testBatteryStatNotes_enabledOnlyOnInternalOrExternalDisplays() throws Exception {
        for (int displayType = 0; displayType < Display.TYPE_MAX; displayType++) {
            boolean expectNote =
                    (displayType == Display.TYPE_INTERNAL)
                            || (displayType == Display.TYPE_EXTERNAL);
            verifyNoteScreenState(/* displayId= */ 2, displayType, expectNote);
        }
    }

    private void verifyNoteScreenState(int displayId, int displayDeviceType, boolean expectNote)
            throws Exception {
        clearInvocations(mMockBatteryStats);
        DisplayDeviceInfo deviceInfo = new DisplayDeviceInfo();
        deviceInfo.type = displayDeviceType;
        deviceInfo.uniqueId = UNIQUE_ID;
        mHolder = createDisplayPowerController(displayId, deviceInfo);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        final String baseErrorMessage =
                String.format("[display id=%d type=%d]", displayId, displayDeviceType);
        final String errorMessage;
        if (expectNote) {
            errorMessage = "Expected battery stats: " + baseErrorMessage;
            verify(mMockBatteryStats, description(errorMessage))
                    .noteScreenState(
                            displayId, Display.STATE_ON, Display.STATE_REASON_DEFAULT_POLICY);
            verify(mMockBatteryStats, description(errorMessage))
                    .noteScreenBrightness(eq(displayId), anyInt());
        } else {
            errorMessage = "Expected no battery stats: " + baseErrorMessage;
            verify(mMockBatteryStats, never().description(errorMessage))
                    .noteScreenState(anyInt(), anyInt(), anyInt());
            verify(mMockBatteryStats, never().description(errorMessage))
                    .noteScreenBrightness(anyInt(), anyInt());
        }
    }

    @Test
    public void stylusUsageStarted_disablesAutomaticBrightnessStrategy() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        mHolder.dpc.setDisplayOffloadSession(mDisplayOffloadSession);
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        advanceTime(2);
        clearInvocations(mHolder.automaticBrightnessController);
        mHolder.dpc.stylusGestureStarted(2000000);

        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.automaticBrightnessController, times(0))
                .getAutomaticScreenBrightness(any());

        // Stylus usage timed out, hence autobrightness is now enabled back again
        advanceTime(6);
        verify(mHolder.automaticBrightnessController).getAutomaticScreenBrightness(null);

        // Ideally we should be able to assert against new BrightnessEvent(Display.DEFAULT_DISPLAY),
        // but because brightnessEvent has the mTime field which refers to the current time,
        // asserting against that is non-trivial
        verify(mHolder.automaticBrightnessController).getAutomaticScreenBrightness(
                any(BrightnessEvent.class));
    }

    @Test
    public void brightnessOverrideInPowerRequest_enablesOverrideBrightnessStrategy() {
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.screenBrightnessOverride = OVERRIDE_BRIGHTNESS;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);  // Run updatePowerState

        verify(mHolder.animator).animateTo(eq(OVERRIDE_BRIGHTNESS), anyFloat(), anyFloat(),
                eq(false), anyFloat());
    }

    @Test
    public void brightnessOverrideRequest_enablesOverrideBrightnessStrategy() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);  // Run updatePowerState

        var dbor = new BrightnessOverride(OVERRIDE_BRIGHTNESS, "test");
        mHolder.dpc.setBrightnessOverrideRequest(dbor);
        advanceTime(1);  // Process the WM brightness override request

        verify(mHolder.animator).animateTo(eq(OVERRIDE_BRIGHTNESS), anyFloat(), anyFloat(),
                eq(false), anyFloat());
        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof OverrideBrightnessStrategy);

        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(OVERRIDE_BRIGHTNESS);
        when(mHolder.displayPowerState.getSdrScreenBrightness()).thenReturn(OVERRIDE_BRIGHTNESS);

        // Clear the request
        mHolder.dpc.setBrightnessOverrideRequest(null);
        advanceTime(1);  // Process the WM brightness override request

        verify(mHolder.animator).animateTo(eq(0f), anyFloat(), anyFloat(), eq(false), anyFloat());
        assertFalse(mHolder.dpc.getLastSelectedStrategy() instanceof OverrideBrightnessStrategy);
    }

    @Test
    public void brightnessRangeOverrideRequest_forwardsToClamperController() {
        BrightnessRangeOverride override =
                new BrightnessRangeOverride(
                        /* minBrightness= */ 0.1f, /* maxBrightness= */ 0.8f, /* reason= */ 1,
                        /* animationDurationMillis= */ 500L, /* token= */ mock(IBinder.class));
        mHolder.dpc.setBrightnessRangeOverrideRequest(override);
        verify(mHolder.clamperController).setBrightnessRangeOverride(eq(override));
    }

    @Test
    public void onDisplayChange_canceledAfterStop() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);

        // stop the dpc (turn it down)
        mHolder.dpc.stop();
        advanceTime(1);

        // To trigger all the changes that can happen, we will completely change the underlying
        // display device.
        setUpDisplay(DISPLAY_ID, "new_unique_id", mHolder.display, mock(DisplayDevice.class),
                mock(DisplayDeviceConfig.class), /* isEnabled= */ true);

        // Call onDisplayChange after we stopped DPC and make sure it doesn't crash
        mHolder.dpc.onDisplayChanged(mHolder.hbmMetadata, Layout.NO_LEAD_DISPLAY);
        advanceTime(1);

        // No crash = success
    }

    @Test
    @EnableFlags(Flags.FLAG_ENSURE_COLOR_FADE_WHEN_TURNING_ON)
    public void testScreenOff_thenTurnOn_ensureColorFade() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);

        // Ensure the initial screen state is OFF.
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);

        // Run the DPC logic.
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        // The conditions are met, so prepareColorFade() is invoked.
        verify(mHolder.displayPowerState).prepareColorFade(any(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_TEMPORARY_BRIGHTNESS_TIMEOUT)
    public void testTemporaryBrightness_timesOut() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        float tempBrightness = 0.35f;
        mHolder.dpc.setTemporaryBrightness(tempBrightness);
        advanceTime(1);

        verify(mHolder.animator).animateTo(eq(tempBrightness), anyFloat(), anyFloat(),
                eq(false), anyFloat());
        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);

        // Advance time past the timeout
        advanceTime(DisplayPowerController.TEMPORARY_BRIGHTNESS_TIMEOUT_MILLIS);

        assertFalse(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);
    }

    @Test
    public void testTemporaryBrightness_resetsOnScreenOff() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        float tempBrightness = 0.35f;
        mHolder.dpc.setTemporaryBrightness(tempBrightness);
        advanceTime(1);

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);

        // Turn screen off
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);
        DisplayPowerRequest offDpr = new DisplayPowerRequest();
        offDpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(offDpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        // Turn screen back on
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        assertFalse(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);
    }

    @Test
    public void testTemporaryBrightness_resetsOnDoze() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        float tempBrightness = 0.35f;
        mHolder.dpc.setTemporaryBrightness(tempBrightness);
        advanceTime(1);

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);

        // Turn screen to DOZE
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_DOZE);
        DisplayPowerRequest dozeDpr = new DisplayPowerRequest();
        dozeDpr.policy = DisplayPowerRequest.POLICY_DOZE;
        mHolder.dpc.requestPowerState(dozeDpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        // Turn screen back on
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        assertFalse(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);
    }

    @Test
    @EnableFlags(Flags.FLAG_TEMPORARY_BRIGHTNESS_TIMEOUT)
    public void testTemporaryAutoBrightnessAdjustment_timesOut() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        float tempAdj = 0.5f;
        mHolder.dpc.setTemporaryAutoBrightnessAdjustment(tempAdj);
        advanceTime(1);

        assertTrue(mHolder.dpc.mDisplayBrightnessController.getAutomaticBrightnessStrategy()
                .isTemporaryAutoBrightnessAdjustmentApplied());

        // Advance time past the timeout
        advanceTime(DisplayPowerController.TEMPORARY_BRIGHTNESS_TIMEOUT_MILLIS);

        assertFalse(mHolder.dpc.mDisplayBrightnessController.getAutomaticBrightnessStrategy()
                .isTemporaryAutoBrightnessAdjustmentApplied());
    }

    @Test
    public void testTemporaryAutoBrightnessAdjustment_resetsOnScreenOff() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        float tempAdj = 0.5f;
        mHolder.dpc.setTemporaryAutoBrightnessAdjustment(tempAdj);
        advanceTime(1);

        assertTrue(mHolder.dpc.mDisplayBrightnessController.getAutomaticBrightnessStrategy()
                .isTemporaryAutoBrightnessAdjustmentApplied());

        // Turn screen off
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_OFF);
        DisplayPowerRequest offDpr = new DisplayPowerRequest();
        offDpr.policy = DisplayPowerRequest.POLICY_OFF;
        mHolder.dpc.requestPowerState(offDpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        // Turn screen back on
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        assertFalse(mHolder.dpc.mDisplayBrightnessController.getAutomaticBrightnessStrategy()
                .isTemporaryAutoBrightnessAdjustmentApplied());
    }

    @Test
    @EnableFlags(Flags.FLAG_TEMPORARY_BRIGHTNESS_TIMEOUT)
    public void testTemporaryBrightness_usesConfigurableTimeout() {
        int customTimeout = 3000;
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.integer.config_temporaryBrightnessTimeout, customTimeout);
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        assertEquals(customTimeout, mHolder.dpc.getTemporaryBrightnessTimeoutMillis());

        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        float tempBrightness = 0.35f;
        mHolder.dpc.setTemporaryBrightness(tempBrightness);
        advanceTime(1);

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);

        // Advance time before custom timeout expires
        advanceTime(customTimeout - 100);
        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);

        // Advance time past custom timeout
        advanceTime(200);
        assertFalse(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);
    }

    @Test
    @DisableFlags(Flags.FLAG_TEMPORARY_BRIGHTNESS_TIMEOUT)
    public void testTemporaryBrightness_flagDisabled_doesNotTimeout() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1);

        float tempBrightness = 0.35f;
        mHolder.dpc.setTemporaryBrightness(tempBrightness);
        advanceTime(1);

        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);

        // Advance time past the default timeout
        advanceTime(DisplayPowerController.TEMPORARY_BRIGHTNESS_TIMEOUT_MILLIS);

        // Without the flag enabled, temporary brightness should not time out
        assertTrue(mHolder.dpc.getLastSelectedStrategy() instanceof TemporaryBrightnessStrategy);
    }

    /**
     * Creates a mock and registers it to {@link LocalServices}.
     */
    private static <T> void addLocalServiceMock(Class<T> clazz, T mock) {
        LocalServices.removeServiceForTest(clazz);
        LocalServices.addService(clazz, mock);
    }

    private void advanceTime(long timeMs) {
        mClock.fastForward(timeMs);
        mTestLooper.dispatchAll();
    }

    private void setUpSensors() throws Exception {
        mProxSensor = createSensor(Sensor.TYPE_PROXIMITY, Sensor.STRING_TYPE_PROXIMITY,
                TEST_SENSOR_NAME, PROX_SENSOR_MAX_RANGE);
        Sensor screenOffBrightnessSensor = createSensor(
                Sensor.TYPE_LIGHT, Sensor.STRING_TYPE_LIGHT);
        when(mSensorManagerMock.getSensorList(eq(Sensor.TYPE_ALL)))
                .thenReturn(List.of(mProxSensor, screenOffBrightnessSensor));
    }

    private SensorEventListener getSensorEventListener(Sensor sensor) {
        verify(mSensorManagerMock).registerListener(mSensorEventListenerCaptor.capture(),
                eq(sensor), eq(SensorManager.SENSOR_DELAY_NORMAL), isA(Handler.class));
        return mSensorEventListenerCaptor.getValue();
    }

    private void setUpDisplay(int displayId, String uniqueId, LogicalDisplay logicalDisplayMock,
            DisplayDevice displayDeviceMock, DisplayDeviceConfig displayDeviceConfigMock,
            boolean isEnabled) {
        DisplayDeviceInfo deviceInfo = new DisplayDeviceInfo();
        deviceInfo.uniqueId = uniqueId;
        deviceInfo.type = Display.TYPE_INTERNAL;
        setUpDisplay(displayId, deviceInfo, logicalDisplayMock, displayDeviceMock,
                displayDeviceConfigMock, isEnabled, "display_name");
    }

    private void setUpDisplay(int displayId, DisplayDeviceInfo deviceInfo,
            LogicalDisplay logicalDisplayMock, DisplayDevice displayDeviceMock,
            DisplayDeviceConfig displayDeviceConfigMock, boolean isEnabled, String displayName) {
        DisplayInfo info = new DisplayInfo();
        info.type = Display.TYPE_INTERNAL;

        when(logicalDisplayMock.getDisplayIdLocked()).thenReturn(displayId);
        when(logicalDisplayMock.getPrimaryDisplayDeviceLocked()).thenReturn(displayDeviceMock);
        when(logicalDisplayMock.getDisplayInfoLocked()).thenReturn(info);
        when(logicalDisplayMock.isEnabledLocked()).thenReturn(isEnabled);
        when(logicalDisplayMock.isInTransitionLocked()).thenReturn(false);
        when(displayDeviceMock.getDisplayDeviceInfoLocked()).thenReturn(deviceInfo);
        when(displayDeviceMock.getUniqueId()).thenReturn(deviceInfo.uniqueId);
        when(displayDeviceMock.getNameLocked()).thenReturn(displayName);
        when(displayDeviceMock.getDisplayDeviceConfig()).thenReturn(displayDeviceConfigMock);
        when(displayDeviceConfigMock.getProximitySensor()).thenReturn(
                createSensorData(Sensor.STRING_TYPE_PROXIMITY));
        when(displayDeviceConfigMock.getNits()).thenReturn(new float[]{2, 500});
        when(displayDeviceConfigMock.isAutoBrightnessAvailable()).thenReturn(true);
        when(displayDeviceConfigMock.getAmbientLightSensor()).thenReturn(
                createSensorData());
        when(displayDeviceConfigMock.getScreenOffBrightnessSensor()).thenReturn(
                createSensorData(Sensor.STRING_TYPE_LIGHT));
        when(displayDeviceConfigMock.getScreenOffBrightnessSensorValueToLux())
                .thenReturn(new int[]{50, 100});
        when(displayDeviceConfigMock.getDefaultDozeBrightness())
                .thenReturn(DEFAULT_DOZE_BRIGHTNESS);
        when(displayDeviceConfigMock.getIdleStylusTimeoutMillis()).thenReturn(5);
        when(displayDeviceConfigMock.getLuxDeltaToRampIncreaseMaxMillis()).thenReturn(
                mLuxDeltaToRampIncreaseMaxMillis);
        when(displayDeviceConfigMock.getLuxDeltaToRampDecreaseMaxMillis()).thenReturn(
                mLuxDeltaToRampDecreaseMaxMillis);

        DisplayConfigSourceReason defaultReason = new DisplayConfigSourceReason(
                DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE);
        AutoBrightnessConfigData autoBrightnessConfig = new AutoBrightnessConfigData(
                new AutoBrightnessConfigData.LightDebounces(
                        0L, defaultReason, 0L, defaultReason,
                        0L, defaultReason, 0L, defaultReason
                ),
                new AutoBrightnessConfigData.RampGammas(
                        BRIGHTENING_RAMP_GAMMA, defaultReason,
                        DARKENING_RAMP_GAMMA, defaultReason
                )
        );
        when(displayDeviceConfigMock.getAutoBrightnessConfigData())
                    .thenReturn(autoBrightnessConfig);

        DisplayConfigSourceReason unspecifiedReason = new DisplayConfigSourceReason(
                DisplayConfigSourceReason.SOURCE_UNKNOWN, 0);

        BrightnessAnimationConfigData.RampRates rates = new BrightnessAnimationConfigData
                .RampRates(
                BRIGHTNESS_RAMP_RATE_FAST_DECREASE, unspecifiedReason,
                BRIGHTNESS_RAMP_RATE_FAST_INCREASE, unspecifiedReason,
                BRIGHTNESS_RAMP_RATE_SLOW_DECREASE, unspecifiedReason,
                BRIGHTNESS_RAMP_RATE_SLOW_INCREASE, unspecifiedReason,
                BRIGHTNESS_RAMP_RATE_SLOW_DECREASE_IDLE, unspecifiedReason,
                BRIGHTNESS_RAMP_RATE_SLOW_INCREASE_IDLE, unspecifiedReason
        );

        BrightnessAnimationConfigData.RampDurations durations = new BrightnessAnimationConfigData
                .RampDurations(
                BRIGHTNESS_RAMP_DECREASE_MAX, unspecifiedReason,
                BRIGHTNESS_RAMP_INCREASE_MAX, unspecifiedReason,
                BRIGHTNESS_RAMP_DECREASE_MAX_IDLE, unspecifiedReason,
                BRIGHTNESS_RAMP_INCREASE_MAX_IDLE, unspecifiedReason
        );

        BrightnessAnimationConfigData animationConfigData =
                new BrightnessAnimationConfigData(rates, durations);

        when(displayDeviceConfigMock.getBrightnessAnimationConfigData())
                .thenReturn(animationConfigData);

        final HysteresisLevels hysteresisLevels = mock(HysteresisLevels.class);
        when(displayDeviceConfigMock.getAmbientBrightnessHysteresis()).thenReturn(hysteresisLevels);
        when(displayDeviceConfigMock.getAmbientBrightnessIdleHysteresis()).thenReturn(
                hysteresisLevels);
        when(displayDeviceConfigMock.getScreenBrightnessHysteresis()).thenReturn(hysteresisLevels);
        when(displayDeviceConfigMock.getScreenBrightnessIdleHysteresis()).thenReturn(
                hysteresisLevels);
    }

    private DisplayPowerControllerHolder createDisplayPowerController(
            int displayId, DisplayDeviceInfo info) {
        return createDisplayPowerController(
                displayId, info, /* isEnabled= */ true, /* isAutoBrightnessAvailable= */ true);
    }

    private DisplayPowerControllerHolder createDisplayPowerController(int displayId,
            String uniqueId) {
        return createDisplayPowerController(displayId, uniqueId, /* isEnabled= */ true);
    }

    private DisplayPowerControllerHolder createDisplayPowerController(int displayId,
            String uniqueId, boolean isEnabled) {
        return createDisplayPowerController(displayId, uniqueId, isEnabled,
                /* isAutoBrightnessAvailable= */ true);
    }

    private DisplayPowerControllerHolder createDisplayPowerController(int displayId,
            String uniqueId, boolean isEnabled, boolean isAutoBrightnessAvailable) {
        DisplayDeviceInfo deviceInfo = new DisplayDeviceInfo();
        deviceInfo.uniqueId = uniqueId;
        deviceInfo.type = Display.TYPE_INTERNAL;
        return createDisplayPowerController(
                displayId, deviceInfo, isEnabled, isAutoBrightnessAvailable);
    }

    private void setScreenOffLightSensorController(float brightness) {
        ScreenOffBrightnessSensorController screenOffBrightnessSensorController =
                mHolder.dpc.mDisplayBrightnessController.getScreenOffBrightnessSensorController();
        screenOffBrightnessSensorController.setLightSensorEnabled(true);
        screenOffBrightnessSensorController.registerAndSetLastSensorValue(1);
        when(mHolder.brightnessMappingStrategy.getBrightness(100)).thenReturn(brightness);
    }

    private DisplayPowerControllerHolder createDisplayPowerController(int displayId,
            DisplayDeviceInfo deviceInfo, boolean isEnabled, boolean isAutoBrightnessAvailable) {
        final DisplayPowerState displayPowerState = mock(DisplayPowerState.class);
        final DualRampAnimator<DisplayPowerState> animator = mock(DualRampAnimator.class);
        final AutomaticBrightnessController automaticBrightnessController =
                mock(AutomaticBrightnessController.class);
        final WakelockController wakelockController = mock(WakelockController.class);
        final BrightnessMappingStrategy brightnessMappingStrategy =
                mock(BrightnessMappingStrategy.class);
        final HysteresisLevels hysteresisLevels = mock(HysteresisLevels.class);
        final HighBrightnessModeController hbmController = mock(HighBrightnessModeController.class);
        BrightnessClamperController clamperController = mock(BrightnessClamperController.class);

        when(hbmController.getCurrentBrightnessMax()).thenReturn(PowerManager.BRIGHTNESS_MAX);
        when(clamperController.clamp(any(), any(), anyFloat(), anyBoolean(),
                anyInt())).thenAnswer(
                invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                        .setIsSlowChange(invocation.getArgument(3))
                        .setBrightness(invocation.getArgument(2))
                        .setMaxBrightness(PowerManager.BRIGHTNESS_MAX)
                        .setCustomAnimationRate(-1).build());

        TestInjector injector = spy(new TestInjector(displayPowerState, animator,
                automaticBrightnessController, wakelockController, brightnessMappingStrategy,
                hbmController, clamperController));

        final LogicalDisplay display = mock(LogicalDisplay.class);
        final DisplayDevice device = mock(DisplayDevice.class);
        final HighBrightnessModeMetadata hbmMetadata = mock(HighBrightnessModeMetadata.class);
        final BrightnessSetting brightnessSetting = mock(BrightnessSetting.class);
        final DisplayDeviceConfig config = mock(DisplayDeviceConfig.class);

        when(config.getAmbientBrightnessHysteresis()).thenReturn(hysteresisLevels);
        when(config.getAmbientBrightnessIdleHysteresis()).thenReturn(hysteresisLevels);
        when(config.getScreenBrightnessHysteresis()).thenReturn(hysteresisLevels);
        when(config.getScreenBrightnessIdleHysteresis()).thenReturn(hysteresisLevels);

        setUpDisplay(displayId, deviceInfo, display, device, config, isEnabled, "display_name");
        when(config.isAutoBrightnessAvailable()).thenReturn(isAutoBrightnessAvailable);

        final Context contextWrapper = new ContextWrapper(mContext) {
            @Override
            public void sendBroadcast(Intent intent, String receiverPermission) {
                // Do nothing to avoid SecurityException for protected broadcast in tests
            }
        };

        final DisplayPowerController dpc = new DisplayPowerController(
                contextWrapper, injector, mDisplayPowerCallbacksMock, mHandler,
                mSensorManagerMock, mDisplayBlankerMock, display,
                mBrightnessTrackerMock, brightnessSetting, () -> {
        },
                hbmMetadata, /* bootCompleted= */ false,
                mMockPluginManager);

        mTestLooper.dispatchAll();
        return new DisplayPowerControllerHolder(dpc, display, displayPowerState, brightnessSetting,
                animator, automaticBrightnessController, wakelockController, hbmController,
                clamperController, hbmMetadata, brightnessMappingStrategy, injector, config);
    }

    @Test
    public void testGetBrightnessEvents_filtersAllowedCallingPackage() {
        final String allowedPackage = "com.allowed.capping.package";
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.string.config_brightnessCappingAccessPackage,
                allowedPackage);

        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);

        // Allowed calling package
        mHolder.dpc.getBrightnessEvents(0, true, allowedPackage);
        verify(mBrightnessTrackerMock).getEvents(0, true, true);

        // Disallowed calling package
        mHolder.dpc.getBrightnessEvents(0, true, "com.disallowed.package");
        verify(mBrightnessTrackerMock).getEvents(0, true, false);

        // Null calling package
        mHolder.dpc.getBrightnessEvents(0, true, null);
        verify(mBrightnessTrackerMock, times(2)).getEvents(0, true, false);
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testRampRateForCustomDuration_useRampAnimatorToCalculateRate() {
        long transitionDuration = 5000L;
        float startBrightness = 0.2f;
        float targetBrightness = 0.8f;
        float calculatedRampRate = 0.15f;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.animator.calculateAnimationRate(eq(targetBrightness), eq(targetBrightness),
                eq(transitionDuration))).thenReturn(calculatedRampRate);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(startBrightness);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenAnswer(
                        invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                                .setIsSlowChange(invocation.getArgument(3))
                                .setBrightness(targetBrightness)
                                .setCustomAnimationDurationMillis(transitionDuration)
                                .build());
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.animator, atLeastOnce()).animateTo(eq(targetBrightness),
                eq(targetBrightness), eq(calculatedRampRate), anyBoolean(), anyFloat());
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testRampRateForCustomDurationAndRate_durationRateFaster() {
        float transitionRate = 0.1f;
        long transitionDuration = 5000L;
        float startBrightness = 0.2f;
        float targetBrightness = 0.8f;
        float calculatedRampRate = 0.15f; // faster than transitionRate
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.animator.calculateAnimationRate(eq(targetBrightness), eq(targetBrightness),
                eq(transitionDuration))).thenReturn(calculatedRampRate);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(startBrightness);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenAnswer(
                        invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                                .setIsSlowChange(invocation.getArgument(3))
                                .setBrightness(targetBrightness)
                                .setCustomAnimationRate(transitionRate)
                                .setCustomAnimationDurationMillis(transitionDuration)
                                .build());
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.animator, atLeastOnce()).animateTo(eq(targetBrightness),
                eq(targetBrightness), eq(calculatedRampRate), anyBoolean(), anyFloat());
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testRampRateForCustomDurationAndRate_customRateFaster() {
        float transitionRate = 0.1f;
        long transitionDuration = 5000L;
        float startBrightness = 0.2f;
        float targetBrightness = 0.8f;
        float calculatedRampRate = 0.05f; // slower than transitionRate
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.animator.calculateAnimationRate(eq(targetBrightness), eq(targetBrightness),
                eq(transitionDuration))).thenReturn(calculatedRampRate);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(startBrightness);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenAnswer(
                        invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                                .setIsSlowChange(invocation.getArgument(3))
                                .setBrightness(targetBrightness)
                                .setCustomAnimationRate(transitionRate)
                                .setCustomAnimationDurationMillis(transitionDuration)
                                .build());
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.animator, atLeastOnce()).animateTo(eq(targetBrightness),
                eq(targetBrightness), eq(transitionRate), anyBoolean(), anyFloat());
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testRampRateForCustomDuration_durationZeroIsIgnored() {
        float transitionRate = 0.1f;
        long transitionDuration = 0L;
        float startBrightness = 0.2f;
        float targetBrightness = 0.8f;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(startBrightness);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenAnswer(
                        invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                                .setIsSlowChange(invocation.getArgument(3))
                                .setBrightness(targetBrightness)
                                .setCustomAnimationRate(transitionRate)
                                .setCustomAnimationDurationMillis(transitionDuration)
                                .build());
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.animator, never()).calculateAnimationRate(eq(targetBrightness),
                eq(targetBrightness), eq(transitionDuration));
        verify(mHolder.animator, atLeastOnce()).animateTo(eq(targetBrightness),
                eq(targetBrightness), eq(transitionRate), anyBoolean(), anyFloat());
    }

    @Test
    @EnableFlags(Flags.FLAG_MIN_BRIGHTNESS_OVERRIDE_ENABLED)
    public void testRampRateForCustomDuration_unsetValueIsIgnored() {
        float transitionRate = 0.1f;
        float startBrightness = 0.2f;
        float targetBrightness = 0.8f;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenBrightness()).thenReturn(startBrightness);
        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenAnswer(
                        invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                                .setIsSlowChange(invocation.getArgument(3))
                                .setBrightness(targetBrightness)
                                .setCustomAnimationRate(transitionRate)
                                .setCustomAnimationDurationMillis(
                                        DisplayBrightnessState.CUSTOM_ANIMATION_DURATION_NOT_SET)
                                .build());
        DisplayPowerRequest dpr = new DisplayPowerRequest();
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState
        verify(mHolder.animator, never()).calculateAnimationRate(eq(targetBrightness),
                eq(targetBrightness), anyLong());
        verify(mHolder.animator, atLeastOnce()).animateTo(eq(targetBrightness),
                eq(targetBrightness), eq(transitionRate), anyBoolean(), anyFloat());
    }

    @Test
    public void testThermalCapReleased_resetsShortTermModel() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.clamperController.isThermalCapReleased()).thenReturn(true);
        ((TestInjector) mHolder.injector).mCapturedClamperChangeListener.onChanged();
        verify(mHolder.automaticBrightnessController).resetShortTermModel();
        verify(mHolder.automaticBrightnessController).update();
    }

    @Test
    public void testThermalCapNotReleased_doesNotResetShortTermModel() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.clamperController.isThermalCapReleased()).thenReturn(false);
        ((TestInjector) mHolder.injector).mCapturedClamperChangeListener.onChanged();
        verify(mHolder.automaticBrightnessController, never()).resetShortTermModel();
    }

    @Test
    public void testThermalCapReleased_autoBrightnessNotAvailable_doesNotCrash() {
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID,
                /* isEnabled= */ true, /* isAutoBrightnessAvailable= */ false);
        when(mHolder.clamperController.isThermalCapReleased()).thenReturn(true);
        ((TestInjector) mHolder.injector).mCapturedClamperChangeListener.onChanged();
    }


    @Test
    public void testHdrBoostApplied() {
        float hdrBrightness = 0.85f;
        mHolder = createDisplayPowerController(DISPLAY_ID, UNIQUE_ID);
        when(mHolder.displayPowerState.getColorFadeLevel()).thenReturn(1.0f);
        when(mHolder.displayPowerState.getScreenState()).thenReturn(Display.STATE_ON);

        when(mHolder.clamperController.clamp(any(), any(), anyFloat(), anyBoolean(), anyInt()))
                .thenAnswer(
                        invocation -> DisplayBrightnessState.Builder.from(mDisplayBrightnessState)
                                .setIsSlowChange(invocation.getArgument(3))
                                .setBrightness(0.5f)
                                .setHdrBrightness(hdrBrightness)
                                .build());

        DisplayPowerRequest dpr = new DisplayPowerRequest();
        dpr.policy = DisplayPowerRequest.POLICY_BRIGHT;
        mHolder.dpc.requestPowerState(dpr, /* waitForNegativeProximity= */ false);
        advanceTime(1); // Run updatePowerState

        verify(mHolder.hbmController).onHdrBoostApplied(true);
    }
    /**
     * A class for holding a DisplayPowerController under test and all the mocks specifically
     * related to it.
     */
    private static class DisplayPowerControllerHolder {
        public final DisplayPowerController dpc;
        public final LogicalDisplay display;
        public final DisplayPowerState displayPowerState;
        public final BrightnessSetting brightnessSetting;
        public final DualRampAnimator<DisplayPowerState> animator;
        public final AutomaticBrightnessController automaticBrightnessController;
        public final WakelockController wakelockController;
        public final HighBrightnessModeController hbmController;

        public final BrightnessClamperController clamperController;
        public final HighBrightnessModeMetadata hbmMetadata;
        public final BrightnessMappingStrategy brightnessMappingStrategy;
        public final DisplayPowerController.Injector injector;
        public final DisplayDeviceConfig config;

        DisplayPowerControllerHolder(DisplayPowerController dpc, LogicalDisplay display,
                DisplayPowerState displayPowerState, BrightnessSetting brightnessSetting,
                DualRampAnimator<DisplayPowerState> animator,
                AutomaticBrightnessController automaticBrightnessController,
                WakelockController wakelockController,
                HighBrightnessModeController hbmController,
                BrightnessClamperController clamperController,
                HighBrightnessModeMetadata hbmMetadata,
                BrightnessMappingStrategy brightnessMappingStrategy,
                DisplayPowerController.Injector injector,
                DisplayDeviceConfig config) {
            this.dpc = dpc;
            this.display = display;
            this.displayPowerState = displayPowerState;
            this.brightnessSetting = brightnessSetting;
            this.animator = animator;
            this.automaticBrightnessController = automaticBrightnessController;
            this.wakelockController = wakelockController;
            this.hbmController = hbmController;
            this.clamperController = clamperController;
            this.hbmMetadata = hbmMetadata;
            this.brightnessMappingStrategy = brightnessMappingStrategy;
            this.injector = injector;
            this.config = config;
        }
    }

    private class TestInjector extends DisplayPowerController.Injector {
        private final DisplayPowerState mDisplayPowerState;
        private final DualRampAnimator<DisplayPowerState> mAnimator;
        private final AutomaticBrightnessController mAutomaticBrightnessController;
        private final WakelockController mWakelockController;
        private final BrightnessMappingStrategy mBrightnessMappingStrategy;
        private final HighBrightnessModeController mHighBrightnessModeController;
        private final BrightnessClamperController mClamperController;

        TestInjector(DisplayPowerState dps, DualRampAnimator<DisplayPowerState> animator,
                AutomaticBrightnessController automaticBrightnessController,
                WakelockController wakelockController,
                BrightnessMappingStrategy brightnessMappingStrategy,
                HighBrightnessModeController highBrightnessModeController,
                BrightnessClamperController clamperController) {
            mDisplayPowerState = dps;
            mAnimator = animator;
            mAutomaticBrightnessController = automaticBrightnessController;
            mWakelockController = wakelockController;
            mBrightnessMappingStrategy = brightnessMappingStrategy;
            mHighBrightnessModeController = highBrightnessModeController;
            mClamperController = clamperController;
        }

        @Override
        DisplayPowerController.Clock getClock() {
            return mClock::now;
        }

        @Override
        DisplayPowerState getDisplayPowerState(DisplayBlanker blanker, ColorFade colorFade,
                int displayId, int displayState) {
            return mDisplayPowerState;
        }

        @Override
        DualRampAnimator<DisplayPowerState> getDualRampAnimator(DisplayPowerState dps,
                FloatProperty<DisplayPowerState> firstProperty,
                FloatProperty<DisplayPowerState> secondProperty) {
            return mAnimator;
        }

        @Override
        WakelockController getWakelockController(int displayId,
                DisplayPowerCallbacks displayPowerCallbacks) {
            return mWakelockController;
        }

        @Override
        DisplayPowerProximityStateController getDisplayPowerProximityStateController(
                WakelockController wakelockController, DisplayDeviceConfig displayDeviceConfig,
                Looper looper, Runnable nudgeUpdatePowerState, int displayId,
                SensorManager sensorManager) {
            return new DisplayPowerProximityStateController(wakelockController,
                    displayDeviceConfig, looper, nudgeUpdatePowerState, displayId,
                    sensorManager,
                    new DisplayPowerProximityStateController.Injector() {
                        @Override
                        DisplayPowerProximityStateController.Clock createClock() {
                            return mClock::now;
                        }
                    });
        }

        @Override
        AutomaticBrightnessController getAutomaticBrightnessController(
                AutomaticBrightnessController.Callbacks callbacks, Looper looper,
                SensorManager sensorManager, Sensor lightSensor,
                SparseArray<BrightnessMappingStrategy> brightnessMappingStrategyMap,
                int lightSensorWarmUpTime, float brightnessMin, float brightnessMax,
                float dozeScaleFactor, int lightSensorRate, int initialLightSensorRate,
                AutoBrightnessConfigData autoBrightnessConfigData,
                boolean resetAmbientLuxAfterWarmUpConfig,
                HysteresisLevels ambientBrightnessThresholds,
                HysteresisLevels screenBrightnessThresholds,
                HysteresisLevels ambientBrightnessThresholdsIdle,
                HysteresisLevels screenBrightnessThresholdsIdle, Context context,
                HighBrightnessModeController hbmController,
                BrightnessClamperController clamperController, int ambientLightHorizonShort,
                int ambientLightHorizonLong, float userLux, float userNits) {
            return mAutomaticBrightnessController;
        }

        @Override
        BrightnessMappingStrategy getDefaultModeBrightnessMapper(Context context,
                DisplayDeviceConfig displayDeviceConfig,
                DisplayWhiteBalanceController displayWhiteBalanceController) {
            return mBrightnessMappingStrategy;
        }


        Runnable mCapturedHbmChangeCallback;

        @Override
        HighBrightnessModeController getHighBrightnessModeController(Handler handler, int width,
                int height, String displayUniqueId, float brightnessMin,
                float brightnessMax, HighBrightnessModeData hbmData,
                Runnable hbmChangeCallback, HighBrightnessModeMetadata hbmMetadata,
                Context context) {
            mCapturedHbmChangeCallback = hbmChangeCallback;
            return mHighBrightnessModeController;
        }


        BrightnessClamperController.ClamperChangeListener mCapturedClamperChangeListener;

        @Override
        BrightnessClamperController getBrightnessClamperController(Handler handler,
                BrightnessClamperController.ClamperChangeListener clamperChangeListener,
                DisplayDeviceData data, Context context,
                SensorManager sensorManager,
                PluginManager pluginManager, float currentBrightness) {
            mCapturedClamperChangeListener = clamperChangeListener;
            return mClamperController;
        }

        @Override
        DisplayWhiteBalanceController getDisplayWhiteBalanceController(Handler handler,
                SensorManager sensorManager, Resources resources,
                DisplayDeviceConfig displayDeviceConfig) {
            return mDisplayWhiteBalanceControllerMock;
        }

        @Override
        boolean isColorFadeEnabled(Context context) {
            return true;
        }

        @Override
        DisplayPowerController.ChargingStateReceiver getChargingStateReceiver(
                DisplayPowerController dpc) {
            return dpc.new ChargingStateReceiver(true);
        }
    }
}
