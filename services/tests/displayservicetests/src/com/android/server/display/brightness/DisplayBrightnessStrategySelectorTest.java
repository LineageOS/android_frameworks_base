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

package com.android.server.display.brightness;

import static junit.framework.Assert.assertFalse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.hardware.display.DisplayManagerInternal;
import android.os.PowerManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.R;
import com.android.internal.util.test.FakeSettingsProvider;
import com.android.internal.util.test.FakeSettingsProviderRule;
import com.android.server.display.DisplayDeviceConfig;
import com.android.server.display.brightness.strategy.AutoBrightnessFallbackStrategy;
import com.android.server.display.brightness.strategy.AutomaticBrightnessStrategy;
import com.android.server.display.brightness.strategy.BoostBrightnessStrategy;
import com.android.server.display.brightness.strategy.DisplayBrightnessStrategy;
import com.android.server.display.brightness.strategy.DozeBrightnessStrategy;
import com.android.server.display.brightness.strategy.FallbackBrightnessStrategy;
import com.android.server.display.brightness.strategy.FollowerBrightnessStrategy;
import com.android.server.display.brightness.strategy.InvalidBrightnessStrategy;
import com.android.server.display.brightness.strategy.OffloadBrightnessStrategy;
import com.android.server.display.brightness.strategy.OverrideBrightnessStrategy;
import com.android.server.display.brightness.strategy.ScreenOffBrightnessStrategy;
import com.android.server.display.brightness.strategy.TemporaryBrightnessStrategy;
import com.android.server.display.feature.flags.Flags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(AndroidJUnit4.class)
public final class DisplayBrightnessStrategySelectorTest {
    private static final boolean STYLUS_IS_NOT_BEING_USED = false;
    private static final boolean STYLUS_IS_BEING_USED = true;
    private static final int DISPLAY_ID = 1;

    @Mock
    private ScreenOffBrightnessStrategy mScreenOffBrightnessModeStrategy;
    @Mock
    private DozeBrightnessStrategy mDozeBrightnessModeStrategy;
    @Mock
    private OverrideBrightnessStrategy mOverrideBrightnessStrategy;
    @Mock
    private TemporaryBrightnessStrategy mTemporaryBrightnessStrategy;
    @Mock
    private BoostBrightnessStrategy mBoostBrightnessStrategy;
    @Mock
    private InvalidBrightnessStrategy mInvalidBrightnessStrategy;
    @Mock
    private FollowerBrightnessStrategy mFollowerBrightnessStrategy;
    @Mock
    private AutomaticBrightnessStrategy mAutomaticBrightnessStrategy;
    @Mock
    private OffloadBrightnessStrategy mOffloadBrightnessStrategy;
    @Mock
    private AutoBrightnessFallbackStrategy mAutoBrightnessFallbackStrategy;
    @Mock
    private FallbackBrightnessStrategy mFallbackBrightnessStrategy;
    @Mock
    private Resources mResources;
    @Mock
    private DisplayManagerInternal.DisplayOffloadSession mDisplayOffloadSession;
    @Mock
    private DisplayDeviceConfig mDisplayDeviceConfig;

    private DisplayBrightnessStrategySelector mDisplayBrightnessStrategySelector;
    private Context mContext;
    private final DisplayBrightnessStrategySelector.Injector mInjector =
            new DisplayBrightnessStrategySelector.Injector() {
                @Override
                ScreenOffBrightnessStrategy getScreenOffBrightnessStrategy() {
                    return mScreenOffBrightnessModeStrategy;
                }

                @Override
                DozeBrightnessStrategy getDozeBrightnessStrategy(
                        Context context, int displayId, float defaultDozeBrightness) {
                    return mDozeBrightnessModeStrategy;
                }

                @Override
                OverrideBrightnessStrategy getOverrideBrightnessStrategy() {
                    return mOverrideBrightnessStrategy;
                }

                @Override
                TemporaryBrightnessStrategy getTemporaryBrightnessStrategy() {
                    return mTemporaryBrightnessStrategy;
                }

                @Override
                BoostBrightnessStrategy getBoostBrightnessStrategy() {
                    return mBoostBrightnessStrategy;
                }

                @Override
                FollowerBrightnessStrategy getFollowerBrightnessStrategy(int displayId) {
                    return mFollowerBrightnessStrategy;
                }

                @Override
                InvalidBrightnessStrategy getInvalidBrightnessStrategy() {
                    return mInvalidBrightnessStrategy;
                }

                @Override
                AutomaticBrightnessStrategy getAutomaticBrightnessStrategy(Context context,
                        int displayId) {
                    return mAutomaticBrightnessStrategy;
                }

                @Override
                OffloadBrightnessStrategy getOffloadBrightnessStrategy() {
                    return mOffloadBrightnessStrategy;
                }

                @Override
                AutoBrightnessFallbackStrategy getAutoBrightnessFallbackStrategy() {
                    return mAutoBrightnessFallbackStrategy;
                }

                @Override
                FallbackBrightnessStrategy getFallbackBrightnessStrategy() {
                    return mFallbackBrightnessStrategy;
                }
            };

    @Rule
    public FakeSettingsProviderRule mSettingsProviderRule = FakeSettingsProvider.rule();
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void before() {
        MockitoAnnotations.initMocks(this);
        mContext = spy(new ContextWrapper(ApplicationProvider.getApplicationContext()));
        ContentResolver contentResolver = mSettingsProviderRule.mockContentResolver(mContext);
        when(mContext.getContentResolver()).thenReturn(contentResolver);
        when(mContext.getResources()).thenReturn(mResources);
        when(mInvalidBrightnessStrategy.getName()).thenReturn("InvalidBrightnessStrategy");
        when(mOverrideBrightnessStrategy.getWindowManagerBrightnessOverride())
                .thenReturn(PowerManager.BRIGHTNESS_INVALID_FLOAT);
        when(mDisplayDeviceConfig.getSensorsConfigData())
                .thenReturn(
                        com.android.server.display.config.SensorsConfigData.loadDefaultValues());
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);

    }

    @Test
    public void selectDozeStrategyWhenOverrideSet() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;
        displayPowerRequest.dozeScreenBrightness = 0.2f;
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_DOZE,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mDozeBrightnessModeStrategy);
    }

    @Test
    public void selectStrategyWhenValid_useNormalBrightnessForDozeFalse_SelectsDozeStrategy() {
        when(mResources.getBoolean(R.bool.config_allowNormalBrightnessForDozePolicy)).thenReturn(
                true);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;
        displayPowerRequest.dozeScreenBrightness = 0.2f;
        displayPowerRequest.useNormalBrightnessForDoze = false;
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mDozeBrightnessModeStrategy);
    }

    @Test
    public void selectStrategy_useNormalBrightnessForDozeTrue_stateOn_doesNotSelectDozeStrategy() {
        when(mResources.getBoolean(R.bool.config_allowNormalBrightnessForDozePolicy)).thenReturn(
                true);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;
        displayPowerRequest.dozeScreenBrightness = 0.2f;
        displayPowerRequest.useNormalBrightnessForDoze = true;
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        assertNotEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mDozeBrightnessModeStrategy);
    }

    @Test
    public void selectStrategy_useNormalBrightnessForDozeTrue_stateDoze_selectsDozeStrategy() {
        when(mResources.getBoolean(R.bool.config_allowNormalBrightnessForDozePolicy)).thenReturn(
                true);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;
        displayPowerRequest.dozeScreenBrightness = 0.2f;
        displayPowerRequest.useNormalBrightnessForDoze = true;
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_DOZE,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mDozeBrightnessModeStrategy);
    }

    @Test
    public void selectDozeStrategyWhenNoOverride() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;
        displayPowerRequest.dozeScreenBrightness = Float.NaN;
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(false);
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        assertEquals(mDozeBrightnessModeStrategy, mDisplayBrightnessStrategySelector.selectStrategy(
                new StrategySelectionRequest(displayPowerRequest, Display.STATE_DOZE,
                        /* lastUserSetScreenBrightness= */ 0.1f, /* userSetBrightnessChanged= */
                        false, mDisplayOffloadSession,
                        STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                        /* isChargingModeEnabled= */ false)));
    }

    @Test
    public void selectStrategyDoesNotSelectDozeStrategyWhenPolicyNotDoze() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT;
        displayPowerRequest.dozeScreenBrightness = 0.3f;
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        assertNotEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mDozeBrightnessModeStrategy);
    }

    @Test
    public void selectStrategySelectsScreenOffStrategyWhenValid() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_OFF,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mScreenOffBrightnessModeStrategy);
    }

    @Test
    public void selectStrategySelectsOverrideStrategyWhenValid() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = 0.4f;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                0.1f, false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mOverrideBrightnessStrategy);
    }

    @Test
    public void selectStrategySelectsOverrideStrategyWhenWindowManagerOverrideIsValid() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mOverrideBrightnessStrategy.getWindowManagerBrightnessOverride()).thenReturn(0.4f);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mOverrideBrightnessStrategy);
    }

    @Test
    public void selectStrategySelectsOverrideStrategyWhenAppOverrideActiveAndBypassDisabled() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mOverrideBrightnessStrategy.getWindowManagerBrightnessOverride()).thenReturn(0.4f);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false,
                                /* isAppOverrideBypassed= */ false)),
                mOverrideBrightnessStrategy);
    }

    @Test
    @EnableFlags(Flags.FLAG_BRIGHTNESS_SLIDER_CONSTRAINT_BYPASS)
    public void selectStrategySkipsOverrideStrategyWhenAppOverrideActiveAndBypassEnabled() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mOverrideBrightnessStrategy.getWindowManagerBrightnessOverride()).thenReturn(0.4f);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mOffloadBrightnessStrategy.getOffloadScreenBrightness()).thenReturn(Float.NaN);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false,
                                /* isAppOverrideBypassed= */ true)),
                mFallbackBrightnessStrategy);
        verify(mFallbackBrightnessStrategy).setFallbackReason(
                BrightnessReason.FALLBACK_REASON_SETTINGS_DISABLED);
    }

    @Test
    @EnableFlags(Flags.FLAG_BRIGHTNESS_SLIDER_CONSTRAINT_BYPASS)
    public void selectStrategySelectsOverrideStrategyWhenSystemOverrideActiveAndBypassEnabled() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = 0.5f;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mOverrideBrightnessStrategy.getWindowManagerBrightnessOverride())
                .thenReturn(Float.NaN);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false,
                                /* isAppOverrideBypassed= */ true)),
                mOverrideBrightnessStrategy);
    }

    @Test
    public void selectStrategySelectsTemporaryStrategyWhenValid() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(0.3f);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mTemporaryBrightnessStrategy);
    }

    @Test
    public void selectStrategySelectsBoostStrategyWhenValid() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.boostScreenBrightness = true;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mBoostBrightnessStrategy);
    }

    @Test
    public void selectStrategySelectsInvalidStrategyWhenNoStrategyIsValid() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mOffloadBrightnessStrategy.getOffloadScreenBrightness()).thenReturn(Float.NaN);
        assertEquals(mFallbackBrightnessStrategy, mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)));
        verify(mFallbackBrightnessStrategy).setFallbackReason(
                BrightnessReason.FALLBACK_REASON_SETTINGS_DISABLED);
    }

    @Test
    public void selectStrategySelectsFollowerStrategyWhenValid() {
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(0.3f);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mFollowerBrightnessStrategy);
    }

    @Test
    public void selectStrategySelectsOffloadStrategyWhenValid() {
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(true);
        when(mOffloadBrightnessStrategy.getOffloadScreenBrightness()).thenReturn(0.3f);
        assertEquals(mOffloadBrightnessStrategy, mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)));
    }

    @Test
    public void selectStrategy_selectsAutomaticStrategyWhenValid() {
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(true);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(true);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mAutomaticBrightnessStrategy);
        verify(mAutomaticBrightnessStrategy).setAutoBrightnessState(Display.STATE_ON,
                /* allowAutoBrightnessWhileDozingConfig= */ false, BrightnessReason.REASON_UNKNOWN,
                DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT,
                /* useNormalBrightnessForDoze= */ false, /* lastUserSetScreenBrightness= */ 0.1f,
                /* userSetBrightnessChanged= */ false, /* isBedtimeModeWearEnabled= */ false,
                /* isChargingModeEnabled= */ false);
    }

    @Test
    public void selectStrategy_selectsAutomaticStrategyInDoze() {
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(true);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(true);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(true);
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(true);
        mDisplayBrightnessStrategySelector.setAllowAutoBrightnessWhileDozing(mDisplayOffloadSession,
                true);
        assertEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_DOZE,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mAutomaticBrightnessStrategy);
        verify(mAutomaticBrightnessStrategy).setAutoBrightnessState(Display.STATE_DOZE,
                true, BrightnessReason.REASON_UNKNOWN,
                DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE,
                /* useNormalBrightnessForDoze= */ false, /* lastUserSetScreenBrightness= */ 0.1f,
                /* userSetBrightnessChanged= */ false, /* isBedtimeModeWearEnabled= */ false,
                /* isChargingModeEnabled= */ false);
    }

    @Test
    public void selectStrategy_doesNotSelectAutomaticStrategyWhenStylusInUse() {
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(true);
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(
                true);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(true);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(true);
        assertNotEquals(mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)),
                mAutomaticBrightnessStrategy);
    }

    @Test
    public void selectStrategy_selectsAutomaticFallbackStrategyWhenValid() {
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(true);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(false);
        when(mAutoBrightnessFallbackStrategy.isValid()).thenReturn(true);
        when(mOffloadBrightnessStrategy.getOffloadScreenBrightness()).thenReturn(Float.NaN);
        assertEquals(mAutoBrightnessFallbackStrategy,
                mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)));
    }

    @Test
    public void selectStrategy_selectsFallbackStrategyAsAnUltimateFallback() {
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(false);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(false);
        assertEquals(mFallbackBrightnessStrategy, mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)));
        verify(mFallbackBrightnessStrategy).setFallbackReason(
                BrightnessReason.FALLBACK_REASON_SETTINGS_DISABLED);
    }

    @Test
    public void selectStrategyCallsPostProcessorForAllStrategies() {
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(0.3f);

        mDisplayBrightnessStrategySelector.selectStrategy(
                new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                        /* lastUserSetScreenBrightness= */ 0.1f,
                        /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                        STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                        /* isChargingModeEnabled= */ false));

        StrategySelectionNotifyRequest strategySelectionNotifyRequest =
                new StrategySelectionNotifyRequest(displayPowerRequest, Display.STATE_ON,
                        mFollowerBrightnessStrategy, /* lastUserSetScreenBrightness= */ 0.1f,
                        /* userSetBrightnessChanged= */ false,
                        /* allowAutoBrightnessWhileDozingConfig= */ false,
                        /* isAutoBrightnessEnabled= */ false,
                        /* isBedtimeModeWearEnabled= */ false,
                        /* isChargingModeEnabled= */ false);

        for (DisplayBrightnessStrategy displayBrightnessStrategy :
                mDisplayBrightnessStrategySelector.mDisplayBrightnessStrategies) {
            if (displayBrightnessStrategy != null) {
                verify(displayBrightnessStrategy).strategySelectionPostProcessor(
                        eq(strategySelectionNotifyRequest));
            }
        }
    }

    @Test
    public void selectStrategy_selectsAutomaticStrategyInDozeWhenDisplayInChargingMode() {
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(true);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(false);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(true);
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(true);
        mDisplayBrightnessStrategySelector.setAllowAutoBrightnessWhileDozing(mDisplayOffloadSession,
                true);
        assertEquals(mAutomaticBrightnessStrategy,
                mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_DOZE,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ true)));
        verify(mAutomaticBrightnessStrategy).setAutoBrightnessState(Display.STATE_DOZE,
                /* allowAutoBrightnessWhileDozingConfig= */ true, BrightnessReason.REASON_UNKNOWN,
                DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE,
                /* useNormalBrightnessForDoze= */ false, /* lastUserSetScreenBrightness= */ 0.1f,
                /* userSetBrightnessChanged= */ false, /* isBedtimeModeWearEnabled= */ false,
                /* isChargingModeEnabled= */ true);
    }

    @Test
    public void getAutomaticBrightnessStrategy_getsAutomaticStrategyIfRefactoringFlagIsSet() {
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        assertEquals(mAutomaticBrightnessStrategy,
                mDisplayBrightnessStrategySelector.getAutomaticBrightnessStrategy());
    }

    @Test
    public void setAllowAutoBrightnessWhileDozing_enabledWhenConfigAndOffloadSessionAreEnabled() {
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(true);
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(true);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        mDisplayBrightnessStrategySelector
                .setAllowAutoBrightnessWhileDozing(mDisplayOffloadSession,
                        /* useNormalBrightnessForDoze= */ false);
        assertTrue(mDisplayBrightnessStrategySelector.isAllowAutoBrightnessWhileDozing());
    }

    @Test
    public void setAllowAutoBrightnessWhileDozing_disabledWhenOffloadSessionFlagIsDisabled() {
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(false);
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(true);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        mDisplayBrightnessStrategySelector
                .setAllowAutoBrightnessWhileDozing(mDisplayOffloadSession,
                        /* useNormalBrightnessForDoze= */ false);
        assertFalse(mDisplayBrightnessStrategySelector.isAllowAutoBrightnessWhileDozing());
    }

    @Test
    public void setAllowAutoBrightnessWhileDozing_disabledWhenABWhileDozingConfigIsDisabled() {
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(true);
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(false);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        mDisplayBrightnessStrategySelector
                .setAllowAutoBrightnessWhileDozing(mDisplayOffloadSession,
                        /* useNormalBrightnessForDoze= */ false);
        assertFalse(mDisplayBrightnessStrategySelector.isAllowAutoBrightnessWhileDozing());
    }

    @Test
    public void setAllowAutoBrightnessWhileDozing_EnabledWhenOffloadSessionIsNotSet() {
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(true);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        mDisplayBrightnessStrategySelector.setAllowAutoBrightnessWhileDozing(null,
                /* useNormalBrightnessForDoze= */ false);
        assertTrue(mDisplayBrightnessStrategySelector.isAllowAutoBrightnessWhileDozing());
    }

    @Test
    public void setAllowAutoBrightnessWhileDozing_enabledWhenUseNormalBrightnessForDoze() {
        // This is the case for dream screen on. This overrides the decision of Displayoffload.
        // i.e. even if Displayoffload doesn't allow auto-brightness while doze, if the request is
        // made for dream-screen-on, the auto-brightness is allowed.
        when(mDisplayOffloadSession.allowAutoBrightnessInDoze()).thenReturn(false);
        when(mResources.getBoolean(R.bool.config_allowAutoBrightnessWhileDozing)).thenReturn(true);
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        mDisplayBrightnessStrategySelector
                .setAllowAutoBrightnessWhileDozing(mDisplayOffloadSession,
                        /* useNormalBrightnessForDoze= */ true);
        assertTrue(mDisplayBrightnessStrategySelector.isAllowAutoBrightnessWhileDozing());
    }

    @Test
    public void selectStrategy_selectsFallbackStrategyWhenStylusInUse_setsStylusReason() {
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(true);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(true);
        when(mOffloadBrightnessStrategy.getOffloadScreenBrightness()).thenReturn(Float.NaN);

        assertEquals(mFallbackBrightnessStrategy,
                mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)));

        verify(mFallbackBrightnessStrategy).setFallbackReason(
                BrightnessReason.FALLBACK_REASON_STYLUS_IN_USE);
    }

    @Test
    public void selectStrategy_selectsFallbackWhenAutoBrightnessInvalid_setsReason() {
        mDisplayBrightnessStrategySelector = new DisplayBrightnessStrategySelector(mContext,
                mInjector, DISPLAY_ID, mDisplayDeviceConfig);
        DisplayManagerInternal.DisplayPowerRequest displayPowerRequest = mock(
                DisplayManagerInternal.DisplayPowerRequest.class);
        displayPowerRequest.policy = DisplayManagerInternal.DisplayPowerRequest.POLICY_BRIGHT;
        displayPowerRequest.screenBrightnessOverride = Float.NaN;
        when(mFollowerBrightnessStrategy.getBrightnessToFollow()).thenReturn(Float.NaN);
        when(mTemporaryBrightnessStrategy.getTemporaryScreenBrightness()).thenReturn(Float.NaN);
        when(mAutomaticBrightnessStrategy.shouldUseAutoBrightness()).thenReturn(true);
        when(mAutomaticBrightnessStrategy.isAutoBrightnessValid()).thenReturn(false);
        when(mAutomaticBrightnessStrategy.getReasonForInvalid()).thenReturn(
                BrightnessReason.FALLBACK_REASON_INVALID_LUX);
        when(mOffloadBrightnessStrategy.getOffloadScreenBrightness()).thenReturn(Float.NaN);

        assertEquals(mFallbackBrightnessStrategy,
                mDisplayBrightnessStrategySelector.selectStrategy(
                        new StrategySelectionRequest(displayPowerRequest, Display.STATE_ON,
                                /* lastUserSetScreenBrightness= */ 0.1f,
                                /* userSetBrightnessChanged= */ false, mDisplayOffloadSession,
                                STYLUS_IS_NOT_BEING_USED, /* isBedtimeModeWearEnabled= */ false,
                                /* isChargingModeEnabled= */ false)));

        verify(mFallbackBrightnessStrategy).setFallbackReason(
                BrightnessReason.FALLBACK_REASON_INVALID_LUX);
    }
}
