/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.display.brightness.clamper;

import static android.os.PowerManager.BRIGHTNESS_MAX;

import static com.android.server.display.DisplayBrightnessState.CUSTOM_ANIMATION_RATE_NOT_SET;
import static com.android.server.display.brightness.clamper.BrightnessPowerModifier.PowerChangeListener;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.when;

import android.hardware.display.BrightnessInfo;
import android.hardware.display.DisplayManagerInternal;
import android.os.IBinder;
import android.os.IThermalService;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.Temperature;

import androidx.annotation.NonNull;

import com.android.internal.display.BrightnessSynchronizer;
import com.android.server.display.DisplayBrightnessState;
import com.android.server.display.DisplayDeviceConfig;
import com.android.server.display.DisplayDeviceConfig.PowerThrottlingConfigData;
import com.android.server.display.DisplayDeviceConfig.PowerThrottlingData;
import com.android.server.display.DisplayDeviceConfig.PowerThrottlingData.ThrottlingLevel;
import com.android.server.display.brightness.BrightnessReason;
import com.android.server.display.brightness.clamper.BrightnessClamperController.ModifiersAggregatedState;
import com.android.server.display.feature.DeviceConfigParameterProvider;
import com.android.server.testutils.FakeDeviceConfigInterface;
import com.android.server.testutils.TestHandler;

import junitparams.JUnitParamsRunner;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RunWith(JUnitParamsRunner.class)
public class BrightnessPowerModifierTest {
    private static final String DISPLAY_ID = "displayId";
    private static final int NO_MODIFIER = 0;
    private static final float CUSTOM_ANIMATION_RATE = 10f;
    private static final PowerThrottlingConfigData DEFAULT_CONFIG = new PowerThrottlingConfigData(
            0.1f, CUSTOM_ANIMATION_RATE, 20, 10);
    private static final float DEFAULT_BRIGHTNESS = 0.6f;

    @Mock
    private DisplayManagerInternal.DisplayPowerRequest mMockRequest;
    @Mock
    private DisplayDeviceConfig mMockDisplayDeviceConfig;
    @Mock
    private IBinder mMockBinder;
    @Mock
    private IThermalService mMockThermalService;
    @Mock
    private BrightnessClamperController.ClamperChangeListener mMockClamperChangeListener;
    private final FakeDeviceConfigInterface mFakeDeviceConfigInterface =
            new FakeDeviceConfigInterface();
    private final TestHandler mTestHandler = new TestHandler(null);
    private final TestInjector mTestInjector = new TestInjector();
    private BrightnessPowerModifier mModifier;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mMockDisplayDeviceConfig.getPowerThrottlingConfigData()).thenReturn(DEFAULT_CONFIG);
        mModifier = new BrightnessPowerModifier(mTestInjector, mTestHandler,
                mMockClamperChangeListener, ClamperTestUtilsKt.createDisplayDeviceData(
                mMockDisplayDeviceConfig, mMockBinder, DISPLAY_ID, DisplayDeviceConfig.DEFAULT_ID,
                DisplayDeviceConfig.DEFAULT_ID), DEFAULT_BRIGHTNESS);
        mTestHandler.flush();
    }

    @Test
    public void testNoThrottlingData() {
        assertModifierState(DEFAULT_BRIGHTNESS,
                BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS, CUSTOM_ANIMATION_RATE_NOT_SET, false);
    }

    @Test
    public void testPowerThrottlingWithThermalLevelLight() throws RemoteException {
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();
        // no config yet, modifier inactive
        assertModifierState(DEFAULT_BRIGHTNESS,
                BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS, CUSTOM_ANIMATION_RATE_NOT_SET, false);

        // update a new device config for power-throttling.
        float powerQuota = 100f;
        float avgPowerConsumed = 200f;
        onDisplayChanged(
                List.of(new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, powerQuota)));
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);

        float expectedBrightnessCap = (powerQuota / avgPowerConsumed) * DEFAULT_BRIGHTNESS;
        mTestHandler.flush();

        assertModifierState(DEFAULT_BRIGHTNESS,
                expectedBrightnessCap, expectedBrightnessCap, CUSTOM_ANIMATION_RATE, true);
    }

    @Test
    public void testPowerThrottlingWithThermalLevelSevere() throws RemoteException {
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_SEVERE);
        mTestHandler.flush();
        // no config yet, modifier inactive
        assertModifierState(DEFAULT_BRIGHTNESS,
                BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS, CUSTOM_ANIMATION_RATE_NOT_SET, false);

        // update a new device config for power-throttling.
        float powerQuota = 100f;
        float avgPowerConsumed = 200f;
        onDisplayChanged(
                List.of(new ThrottlingLevel(PowerManager.THERMAL_STATUS_SEVERE, powerQuota)));

        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);
        float expectedBrightnessCap = (powerQuota / avgPowerConsumed) * DEFAULT_BRIGHTNESS;
        mTestHandler.flush();
        // Assume current brightness as max, as there is no throttling.
        assertModifierState(DEFAULT_BRIGHTNESS,
                expectedBrightnessCap, expectedBrightnessCap, CUSTOM_ANIMATION_RATE, true);
    }

    @Test
    public void testPowerThrottlingRemoveBrightnessCap() throws RemoteException {
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();
        // no config yet, modifier inactive
        assertModifierState(DEFAULT_BRIGHTNESS,
                BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS, CUSTOM_ANIMATION_RATE_NOT_SET, false);

        // update a new device config for power-throttling.
        onDisplayChanged(
                List.of(new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, 100f)));
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(200f);

        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_NONE);
        // No cap applied for Temperature.THROTTLING_NONE
        mTestHandler.flush();

        // Modifier should not be active anymore, no throttling
        assertModifierState(DEFAULT_BRIGHTNESS,
                BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS, CUSTOM_ANIMATION_RATE_NOT_SET, false);
    }

     @Test
    public void testPowerThrottlingUnderQuota() throws RemoteException {
        // Start with Temperature.THROTTLING_LIGHT
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();

        // update a new device config for power-throttling.
        float powerQuota = 100f;
        float avgPowerConsumed = 200f;
        onDisplayChanged(
                List.of(new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, powerQuota)));
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);

        float expectedBrightnessCap = (powerQuota / avgPowerConsumed) * DEFAULT_BRIGHTNESS;
        mTestHandler.flush();

        assertModifierState(DEFAULT_BRIGHTNESS, expectedBrightnessCap, expectedBrightnessCap,
                CUSTOM_ANIMATION_RATE, true);

        // power under quota
        avgPowerConsumed = 50f;
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);
        expectedBrightnessCap = (powerQuota / avgPowerConsumed) * expectedBrightnessCap;
        mTestHandler.flush();

        assertModifierState(DEFAULT_BRIGHTNESS, expectedBrightnessCap, expectedBrightnessCap,
                CUSTOM_ANIMATION_RATE_NOT_SET, true);

        // power under quota
        avgPowerConsumed = 10f;
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);
        mTestHandler.flush();

        assertModifierState(DEFAULT_BRIGHTNESS, BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS,
                CUSTOM_ANIMATION_RATE_NOT_SET, false);
    }

    @Test
    public void testPowerThrottling_screenOffResetCap() throws RemoteException {
        // Start with Temperature.THROTTLING_LIGHT
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();

        // update a new device config for power-throttling.
        float powerQuota = 100f;
        float avgPowerConsumed = 200f;
        onDisplayChanged(
                List.of(new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, powerQuota)));
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);

        float expectedBrightnessCap = (powerQuota / avgPowerConsumed) * DEFAULT_BRIGHTNESS;
        mTestHandler.flush();

        // Cap should be 0.3
        assertModifierState(DEFAULT_BRIGHTNESS, expectedBrightnessCap, expectedBrightnessCap,
                CUSTOM_ANIMATION_RATE, true);

        // Screen goes off (brightness = 0.0)
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        stateBuilder.setBrightness(0.0f);
        mModifier.apply(mMockRequest, stateBuilder);

        // Trigger PMIC change, power is still under quota (e.g. 50f)
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(50f);
        mTestHandler.flush();

        // The cap should be reset to BRIGHTNESS_MAX (1.0) when the screen is off.
        assertModifierState(0.0f, BRIGHTNESS_MAX, 0.0f, CUSTOM_ANIMATION_RATE_NOT_SET, false);
    }

    @Test
    public void testPowerThrottling_underQuotaKeepCap() throws RemoteException {
        // Start with Temperature.THROTTLING_LIGHT (quota 100)
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();

        float powerQuota = 100f;
        float avgPowerConsumed = 200f;
        onDisplayChanged(
                List.of(new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, powerQuota)));
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);

        float expectedBrightnessCap = (powerQuota / avgPowerConsumed) * DEFAULT_BRIGHTNESS;
        mTestHandler.flush();

        // Cap should be 0.3
        assertModifierState(DEFAULT_BRIGHTNESS, expectedBrightnessCap, expectedBrightnessCap,
                CUSTOM_ANIMATION_RATE, true);

        // User dims screen manually below the cap (e.g. to 0.2f)
        float userBrightness = 0.2f;
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        stateBuilder.setBrightness(userBrightness);
        mModifier.apply(mMockRequest, stateBuilder);

        // Trigger PMIC change, power is under quota (e.g. 80f)
        // Calculated cap would be (100 / 80) * 0.2 = 0.25 (which is lower than previous cap 0.3).
        // The cap should NOT shrink to 0.25, it should stay 0.3.
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(80f);
        mTestHandler.flush();

        // Cap should stay 0.3, not shrink to 0.25
        assertModifierState(userBrightness, expectedBrightnessCap, userBrightness,
                CUSTOM_ANIMATION_RATE_NOT_SET, true);
    }

    @Test
    public void testThermalThrottlingRemoveBrightnessCap() throws RemoteException {
        // Start with Temperature.THROTTLING_LIGHT
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();

        // update a new device config for power-throttling.
        float powerQuota = 100f;
        float avgPowerConsumed = 200f;
        onDisplayChanged(
                List.of(new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, powerQuota)));
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(avgPowerConsumed);

        // cap applied for Temperature.THROTTLING_LIGHT
        mTestHandler.flush();

        // Modifier should be active
        float expectedBrightnessCap = (powerQuota / avgPowerConsumed) * DEFAULT_BRIGHTNESS;
        assertModifierState(DEFAULT_BRIGHTNESS, expectedBrightnessCap, expectedBrightnessCap,
                CUSTOM_ANIMATION_RATE, true);

        // Get the listener and notify it back to Temperature.THROTTLING_NONE
        ThermalStatusObserver listener = mModifier.getThermalStatusObserver();
        listener.notifyThrottling(
                new Temperature(20f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_NONE));
        mTestHandler.flush();

        // Modifier should not be active anymore, no throttling
        assertModifierState(DEFAULT_BRIGHTNESS,
                BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS, CUSTOM_ANIMATION_RATE_NOT_SET, false);
    }

    @Test
    public void testPmicMonitorActivationDeactivation() {
        // Start with Temperature.THROTTLING_NONE
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_NONE);
        mTestHandler.flush();
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isTrue();

        // Notify LIGHT throttling
        ThermalStatusObserver listener = mModifier.getThermalStatusObserver();
        listener.notifyThrottling(
                new Temperature(30f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_LIGHT));
        mTestHandler.flush();

        // Verify PMIC monitor started
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isFalse();

        // Notify NONE throttling
        listener.notifyThrottling(
                new Temperature(20f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_NONE));
        mTestHandler.flush();

        // Verify PMIC monitor stopped
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isTrue();
    }

    @Test
    public void testNotifyThrottling_IgnoredBeforeStart() {
        // Create a new modifier but don't flush the handler.
        // The start() task is posted but not yet executed, so mStarted is false.
        BrightnessPowerModifier modifier = new BrightnessPowerModifier(mTestInjector, mTestHandler,
                mMockClamperChangeListener, ClamperTestUtilsKt.createDisplayDeviceData(
                mMockDisplayDeviceConfig, mMockBinder, DISPLAY_ID, DisplayDeviceConfig.DEFAULT_ID,
                DisplayDeviceConfig.DEFAULT_ID), DEFAULT_BRIGHTNESS);

        ThermalStatusObserver listener = modifier.getThermalStatusObserver();

        // Notify LIGHT throttling
        listener.notifyThrottling(
                new Temperature(30f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_LIGHT));

        // Flush constructor's start() task
        mTestHandler.flush();

        // Verify PMIC monitor was NOT started because notifyThrottling returned early
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isTrue();
    }

    @Test
    public void testNotifyThrottling_IgnoredAfterStop() {
        // mModifier is already started in setUp()
        mModifier.stop();
        mTestHandler.flush();

        ThermalStatusObserver listener = mModifier.getThermalStatusObserver();

        // Notify LIGHT throttling after stop
        listener.notifyThrottling(
                new Temperature(30f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_LIGHT));
        mTestHandler.flush();

        // Verify PMIC monitor remains stopped
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isTrue();
    }

    @Test
    public void testNotifyThrottling_ActiveWhenStarted() {
        // Normal started state
        ThermalStatusObserver listener = mModifier.getThermalStatusObserver();
        listener.notifyThrottling(
                new Temperature(30f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_LIGHT));
        mTestHandler.flush();

        // Verify PMIC monitor is started
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isFalse();
    }

    @Test
    public void testNotifyThrottling_ResetsPowerWhenNone() {
        // Start with LIGHT throttling
        ThermalStatusObserver listener = mModifier.getThermalStatusObserver();
        listener.notifyThrottling(
                new Temperature(30f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_LIGHT));
        mTestHandler.flush();
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isFalse();

        // Transition to NONE
        listener.notifyThrottling(
                new Temperature(20f, Temperature.TYPE_SKIN, "test_skin_temp",
                        Temperature.THROTTLING_NONE));
        mTestHandler.flush();

        // Verify PMIC monitor stopped and brightness cap is max
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isTrue();
        assertModifierState(DEFAULT_BRIGHTNESS, BRIGHTNESS_MAX, DEFAULT_BRIGHTNESS,
                CUSTOM_ANIMATION_RATE_NOT_SET, false);
    }

    @Test
    public void testNotifyThrottling_RedundantActivationPrevention() {
        ThermalStatusObserver listener = mModifier.getThermalStatusObserver();

        // Send multiple LIGHT signals
        listener.notifyThrottling(new Temperature(30f, Temperature.TYPE_SKIN, "t",
                Temperature.THROTTLING_LIGHT));
        listener.notifyThrottling(new Temperature(31f, Temperature.TYPE_SKIN, "t",
                Temperature.THROTTLING_LIGHT));
        listener.notifyThrottling(new Temperature(32f, Temperature.TYPE_SKIN, "t",
                Temperature.THROTTLING_LIGHT));

        mTestHandler.flush();

        // Verify monitor is started (logic checks for stop state before posting,
        // so redundant posts are avoided if monitor is already active)
        assertThat(mTestInjector.mCapturedPmicMonitor.isStopped()).isFalse();
    }

    @Test
    public void testThermalCapReleasedOnCapIncrease() {
        onDisplayChanged(List.of(
                new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, 100f, 0.3f),
                new ThrottlingLevel(PowerManager.THERMAL_STATUS_SEVERE, 10f, 0.1f)
        ));

        // 1. Enter severe throttling (cap = 0.1)
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_SEVERE);
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(1000f);
        mTestHandler.flush();

        ModifiersAggregatedState state = new ModifiersAggregatedState();
        mModifier.applyStateChange(state);
        assertThat(state.mMaxBrightness).isEqualTo(0.1f);
        assertThat(state.mThermalCapReleased).isFalse();

        // 2. Transition to light throttling (cap increases 0.1 -> 0.3)
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();

        ModifiersAggregatedState state2 = new ModifiersAggregatedState();
        mModifier.applyStateChange(state2);
        assertThat(state2.mMaxBrightness).isEqualTo(0.3f);
        assertThat(state2.mThermalCapReleased).isTrue();

        // 3. Next cycle without cap increase should reset one-shot flag
        ModifiersAggregatedState state3 = new ModifiersAggregatedState();
        mModifier.applyStateChange(state3);
        assertThat(state3.mThermalCapReleased).isFalse();
    }

    @Test
    public void testThermalCapNotReleasedOnCapDecrease() {
        onDisplayChanged(List.of(
                new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, 100f, 0.3f),
                new ThrottlingLevel(PowerManager.THERMAL_STATUS_SEVERE, 10f, 0.1f)
        ));

        // 1. Enter light throttling (cap = 0.3)
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(1000f);
        mTestHandler.flush();

        ModifiersAggregatedState state = new ModifiersAggregatedState();
        mModifier.applyStateChange(state);
        assertThat(state.mMaxBrightness).isEqualTo(0.3f);
        assertThat(state.mThermalCapReleased).isFalse();

        // 2. Transition to severe throttling (cap decreases 0.3 -> 0.1)
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_SEVERE);
        mTestHandler.flush();

        ModifiersAggregatedState state2 = new ModifiersAggregatedState();
        mModifier.applyStateChange(state2);
        assertThat(state2.mMaxBrightness).isEqualTo(0.1f);
        assertThat(state2.mThermalCapReleased).isFalse();
    }

    private void onDisplayChanged(List<ThrottlingLevel> throttlingLevels) {
        Map<String, PowerThrottlingData> throttlingLevelsMap = new HashMap<>();
        throttlingLevelsMap.put(DisplayDeviceConfig.DEFAULT_ID,
                PowerThrottlingData.create(throttlingLevels));
        when(mMockDisplayDeviceConfig.getPowerThrottlingDataMapByThrottlingId())
                .thenReturn(throttlingLevelsMap);
        mModifier.onDisplayChanged(ClamperTestUtilsKt.createDisplayDeviceData(
                mMockDisplayDeviceConfig, mMockBinder, DISPLAY_ID, DisplayDeviceConfig.DEFAULT_ID,
                DisplayDeviceConfig.DEFAULT_ID));
    }

    private void assertModifierState(
            float currentBrightness,
            float maxBrightness, float brightness, float customAnimationRate,
            boolean isActive) {
        ModifiersAggregatedState modifierState = new ModifiersAggregatedState();
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        stateBuilder.setBrightness(currentBrightness);

        int maxBrightnessReason = isActive ? BrightnessInfo.BRIGHTNESS_MAX_REASON_POWER_IC
                : BrightnessInfo.BRIGHTNESS_MAX_REASON_NONE;
        int modifier = isActive ? BrightnessReason.MODIFIER_THROTTLED : NO_MODIFIER;

        mModifier.applyStateChange(modifierState);
        assertThat(modifierState.mMaxBrightness).isEqualTo(maxBrightness);
        assertThat(modifierState.mMaxBrightnessReason).isEqualTo(maxBrightnessReason);

        mModifier.apply(mMockRequest, stateBuilder);

        assertThat(stateBuilder.getMaxBrightness())
                .isWithin(BrightnessSynchronizer.EPSILON).of(maxBrightness);
        assertThat(stateBuilder.getBrightness())
                .isWithin(BrightnessSynchronizer.EPSILON).of(brightness);
        assertThat(stateBuilder.getBrightnessMaxReason()).isEqualTo(maxBrightnessReason);
        assertThat(stateBuilder.getBrightnessReason().getModifier()).isEqualTo(modifier);
        assertThat(stateBuilder.getCustomAnimationRate()).isEqualTo(customAnimationRate);
    }

    @Test
    public void testPowerThrottlingWithPerLevelBrightnessFloor() throws RemoteException {
        // Setup throttling levels with per-level caps
        // light: floor 0.3
        // moderate: floor 0.2
        // severe: floor not specified (should fall back to global floor 0.1)
        onDisplayChanged(List.of(
                new ThrottlingLevel(PowerManager.THERMAL_STATUS_LIGHT, 100f, 0.3f),
                new ThrottlingLevel(PowerManager.THERMAL_STATUS_MODERATE, 50f, 0.2f),
                new ThrottlingLevel(PowerManager.THERMAL_STATUS_SEVERE, 10f)
        ));

        // Scenario 1: LIGHT throttling, calculated cap is very low (0.03), should clamp to per-level floor (0.3)
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(2000f); // cap = (100/2000)*0.6 = 0.03 -> clamped to 0.3
        mTestHandler.flush();
        assertModifierState(DEFAULT_BRIGHTNESS, 0.3f, 0.3f, CUSTOM_ANIMATION_RATE, true);

        // Scenario 2: Transition to MODERATE throttling.
        // New quota = 50, old power = 2000 -> calculated cap = (50/2000)*0.6 = 0.015 -> clamped to moderate floor (0.2)
        // Cap changes 0.3 -> 0.2, but already throttled, so should NOT set custom animation rate.
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_MODERATE);
        mTestHandler.flush();
        assertModifierState(DEFAULT_BRIGHTNESS, 0.2f, 0.2f, CUSTOM_ANIMATION_RATE_NOT_SET, true);

        // Scenario 2b: Power updates to 1000f.
        // Calculated cap = (50/1000)*0.6 = 0.03 -> clamped to 0.2.
        // Cap does not change (remains 0.2), should NOT animate.
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(1000f);
        mTestHandler.flush();
        assertModifierState(DEFAULT_BRIGHTNESS, 0.2f, 0.2f, CUSTOM_ANIMATION_RATE_NOT_SET, true);

        // Scenario 3: Transition to SEVERE throttling (no per-level floor, falls back to global floor 0.1)
        // New quota = 10, old power = 1000 -> calculated cap = (10/1000)*0.6 = 0.006 -> clamped to global floor (0.1)
        // Cap changes 0.2 -> 0.1, but already throttled, so should NOT set custom animation rate.
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_SEVERE);
        mTestHandler.flush();
        assertModifierState(DEFAULT_BRIGHTNESS, 0.1f, 0.1f, CUSTOM_ANIMATION_RATE_NOT_SET, true);

        // Scenario 4: Transition back to LIGHT throttling.
        // New quota = 100, old power = 1000 -> calculated cap = (100/1000)*0.6 = 0.06 -> clamped to light floor (0.3)
        // Cap changes 0.1 -> 0.3, but already throttled, so should NOT set custom animation rate.
        mTestInjector.mCapturedPmicMonitor.setThermalStatus(Temperature.THROTTLING_LIGHT);
        mTestHandler.flush();
        assertModifierState(DEFAULT_BRIGHTNESS, 0.3f, 0.3f, CUSTOM_ANIMATION_RATE_NOT_SET, true);

        // Scenario 4b: Power decreases to 60f (under quota 100f, allows relaxing the cap)
        // Calculated cap = (100/60)*0.3 = 0.5 -> should relax cap to 0.5.
        // Cap changes 0.3 -> 0.5, but already throttled, so should NOT set custom animation rate.
        mTestInjector.mCapturedPmicMonitor.setAvgPowerConsumed(60f);
        mTestHandler.flush();
        assertModifierState(DEFAULT_BRIGHTNESS, 0.5f, 0.5f, CUSTOM_ANIMATION_RATE_NOT_SET, true);
    }

    private static class TestPmicMonitor extends PmicMonitor {
        private Temperature mCurrentTemperature;
        private float mCurrentAvgPower;
        private boolean mIsStopped = true;

        private final PowerChangeListener mListener;
        TestPmicMonitor(PowerChangeListener listener,
                        IThermalService thermalService,
                        int pollingTimeMax, int pollingTimeMin) {
            super(listener, thermalService, pollingTimeMax, pollingTimeMin);
            mListener = listener;
        }
        public void setAvgPowerConsumed(float power) {
            mCurrentAvgPower = power;
            mListener.onChanged(mCurrentAvgPower, mCurrentTemperature.getStatus());
        }
        public void setThermalStatus(@Temperature.ThrottlingStatus int status) {
            mCurrentTemperature = new Temperature(100, Temperature.TYPE_SKIN, "test_temp", status);
            mListener.onChanged(mCurrentAvgPower, mCurrentTemperature.getStatus());
        }

        @Override
        public void start() {
            mIsStopped = false;
        }

        @Override
        public void stop() {
            mIsStopped = true;
        }

        @Override
        public boolean isStopped() {
            return mIsStopped;
        }
    }

    private class TestInjector extends BrightnessPowerModifier.Injector {
        private TestPmicMonitor mCapturedPmicMonitor;
        @NonNull
        @Override
        TestPmicMonitor getPmicMonitor(PowerChangeListener listener, IThermalService thermalService,
                                       int minPollingTimeMillis, int maxPollingTimeMillis) {
            mCapturedPmicMonitor = new TestPmicMonitor(listener, thermalService,
                    maxPollingTimeMillis, minPollingTimeMillis);
            return mCapturedPmicMonitor;
        }

        @Override
        IThermalService getThermalService() {
            return mMockThermalService;
        }

        @Override
        DeviceConfigParameterProvider getDeviceConfigParameterProvider() {
            return new DeviceConfigParameterProvider(mFakeDeviceConfigInterface);
        }
    }
}
