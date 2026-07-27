/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.providers.settings;

import static android.provider.Settings.Secure.HDR_BRIGHTNESS_BOOST_LEVEL;
import static android.provider.Settings.System.MIN_REFRESH_RATE;
import static android.provider.Settings.System.PEAK_REFRESH_RATE;

import static com.android.providers.settings.SettingsProvider.SETTINGS_TYPE_GLOBAL;
import static com.android.providers.settings.SettingsProvider.SETTINGS_TYPE_SECURE;
import static com.android.providers.settings.SettingsProvider.SETTINGS_TYPE_SYSTEM;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.os.SystemConfigManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.util.MathUtils;

import androidx.test.core.app.ApplicationProvider;

import com.android.internal.display.BrightnessUtils;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class UpgradeControllerTest {
    private static final int USER_ID = UserHandle.USER_SYSTEM;
    private static final int DEVICE_ID = Context.DEVICE_ID_DEFAULT;
    private static final float HIGHEST_REFRESH_RATE = 130f;

    private final Context mContext =
            spy(new ContextWrapper(ApplicationProvider.getApplicationContext()));
    private final SettingsProvider.SettingsRegistry.UpgradeController.Injector mInjector =
            new SettingsProvider.SettingsRegistry.UpgradeController.Injector() {
                @Override
                float findHighestRefreshRateForDefaultDisplay(Context context) {
                    return HIGHEST_REFRESH_RATE;
                }
            };
    private final SettingsProvider mSettingsProvider = new SettingsProvider() {
        @Override
        public boolean onCreate() {
            return true;
        }
    };
    private final SettingsProvider.SettingsRegistry mSettingsRegistry =
            mSettingsProvider.new SettingsRegistry(Looper.getMainLooper());
    private final SettingsProvider.SettingsRegistry.UpgradeController mUpgradeController =
            mSettingsRegistry.new UpgradeController(mInjector, USER_ID, DEVICE_ID);

    @Mock
    private UserManager mUserManager;

    @Mock
    private IPackageManager mPackageManager;

    @Mock
    private SystemConfigManager mSysConfigManager;

    @Mock
    private SettingsState mSystemSettings;

    @Mock
    private SettingsState mSecureSettings;

    @Mock
    private SettingsState mGlobalSettings;

    @Mock
    private SettingsState.Setting mMockSetting;

    @Mock
    private SettingsState.Setting mPeakRefreshRateSetting;

    @Mock
    private SettingsState.Setting mMinRefreshRateSetting;

    @Mock
    private SettingsState.Setting mHdrBrightnessBoostSetting;

    @Mock
    private SettingsState.Setting mAdaptiveConnectivitySetting;

    @Mock
    private SettingsState.Setting mKeyboardVibrationEnabledSetting;

    @Mock
    private PackageManager mMockPackageManager;

    @Mock
    private SettingsState.Setting mMagnificationCapabilitiesSetting;

    @Mock
    private SettingsState.Setting mMagnificationModeSetting;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mSettingsProvider.attachInfoForTesting(mContext, /* info= */ null);
        mSettingsProvider.injectServices(mUserManager, mPackageManager, mSysConfigManager);
        when(mSystemSettings.getSettingLocked(any())).thenReturn(mMockSetting);
        when(mSecureSettings.getSettingLocked(any())).thenReturn(mMockSetting);
        when(mGlobalSettings.getSettingLocked(any())).thenReturn(mMockSetting);
        when(mMockSetting.isNull()).thenReturn(true);
        when(mMockSetting.getValue()).thenReturn("0");

        when(mSystemSettings.getSettingLocked(PEAK_REFRESH_RATE)).thenReturn(
                mPeakRefreshRateSetting);
        when(mSystemSettings.getSettingLocked(MIN_REFRESH_RATE)).thenReturn(mMinRefreshRateSetting);
        when(mSecureSettings.getSettingLocked(HDR_BRIGHTNESS_BOOST_LEVEL)).thenReturn(
                mHdrBrightnessBoostSetting);

        when(mPeakRefreshRateSetting.isNull()).thenReturn(true);
        when(mMinRefreshRateSetting.isNull()).thenReturn(true);
        when(mHdrBrightnessBoostSetting.isNull()).thenReturn(true);

        when(mSecureSettings.getSettingLocked(Settings.Secure.ADAPTIVE_CONNECTIVITY_ENABLED))
                .thenReturn(mAdaptiveConnectivitySetting);
        when(mAdaptiveConnectivitySetting.isNull()).thenReturn(true);

        when(mContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mSecureSettings.getSettingLocked(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY))
                .thenReturn(mMagnificationCapabilitiesSetting);
        when(mSecureSettings.getSettingLocked(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE))
                .thenReturn(mMagnificationModeSetting);
        when(mMagnificationCapabilitiesSetting.isNull()).thenReturn(true);
        when(mMagnificationModeSetting.isNull()).thenReturn(true);

        mSettingsRegistry.injectSettings(mSystemSettings, SETTINGS_TYPE_SYSTEM, USER_ID, DEVICE_ID);
        mSettingsRegistry.injectSettings(mSecureSettings, SETTINGS_TYPE_SECURE, USER_ID, DEVICE_ID);
        mSettingsRegistry.injectSettings(mGlobalSettings, SETTINGS_TYPE_GLOBAL, USER_ID, DEVICE_ID);

        // Lowest version so that all upgrades are run
        when(mSecureSettings.getVersionLocked()).thenReturn(118);
    }

    @Test
    public void testUpgrade_defaultValues() {
        mUpgradeController.upgradeIfNeededLocked();

        // Should remain unchanged
        verify(mSystemSettings, never()).insertSettingLocked(eq(PEAK_REFRESH_RATE),
                /* value= */ any(), /* tag= */ any(), /* makeDefault= */ anyBoolean(),
                /* packageName= */ any());
        verify(mSystemSettings, never()).insertSettingLocked(eq(MIN_REFRESH_RATE),
                /* value= */ any(), /* tag= */ any(), /* makeDefault= */ anyBoolean(),
                /* packageName= */ any());
        verify(mSecureSettings, never()).insertSettingLocked(eq(HDR_BRIGHTNESS_BOOST_LEVEL),
                /* value= */ any(), /* tag= */ any(), /* makeDefault= */ anyBoolean(),
                /* packageName= */ any());
    }

    @Test
    public void testUpgrade_refreshRateSettings_enabled() {
        when(mPeakRefreshRateSetting.isNull()).thenReturn(false);
        when(mMinRefreshRateSetting.isNull()).thenReturn(false);
        when(mPeakRefreshRateSetting.getValue()).thenReturn(String.valueOf(HIGHEST_REFRESH_RATE));
        when(mMinRefreshRateSetting.getValue()).thenReturn(String.valueOf(HIGHEST_REFRESH_RATE));

        mUpgradeController.upgradeIfNeededLocked();

        // Highest refresh rate gets converted to infinity
        verify(mSystemSettings).insertSettingLocked(eq(PEAK_REFRESH_RATE),
                eq(String.valueOf(Float.POSITIVE_INFINITY)), /* tag= */ any(),
                /* makeDefault= */ anyBoolean(), /* packageName= */ any());
        verify(mSystemSettings).insertSettingLocked(eq(MIN_REFRESH_RATE),
                eq(String.valueOf(Float.POSITIVE_INFINITY)), /* tag= */ any(),
                /* makeDefault= */ anyBoolean(), /* packageName= */ any());
    }

    @Test
    public void testUpgrade_refreshRateSettings_disabled() {
        when(mPeakRefreshRateSetting.isNull()).thenReturn(false);
        when(mMinRefreshRateSetting.isNull()).thenReturn(false);
        when(mPeakRefreshRateSetting.getValue()).thenReturn("70f");
        when(mMinRefreshRateSetting.getValue()).thenReturn("70f");

        mUpgradeController.upgradeIfNeededLocked();

        // Should remain unchanged
        verify(mSystemSettings, never()).insertSettingLocked(eq(PEAK_REFRESH_RATE),
                /* value= */ any(), /* tag= */ any(), /* makeDefault= */ anyBoolean(),
                /* packageName= */ any());
        verify(mSystemSettings, never()).insertSettingLocked(eq(MIN_REFRESH_RATE),
                /* value= */ any(), /* tag= */ any(), /* makeDefault= */ anyBoolean(),
                /* packageName= */ any());
    }

    @Test
    public void testUpgrade_hdrBrightnessBoostLevel_0() {
        when(mHdrBrightnessBoostSetting.isNull()).thenReturn(false);
        when(mHdrBrightnessBoostSetting.getValue()).thenReturn("0f");

        mUpgradeController.upgradeIfNeededLocked();

        verify(mSecureSettings, never()).insertSettingLocked(eq(HDR_BRIGHTNESS_BOOST_LEVEL),
                /* value= */ any(), /* tag= */ any(), /* makeDefault= */ anyBoolean(),
                /* packageName= */ any());
    }

    @Test
    public void testUpgrade_hdrBrightnessBoostLevel_1() {
        when(mHdrBrightnessBoostSetting.isNull()).thenReturn(false);
        when(mHdrBrightnessBoostSetting.getValue()).thenReturn("1f");

        mUpgradeController.upgradeIfNeededLocked();

        verify(mSecureSettings, never()).insertSettingLocked(eq(HDR_BRIGHTNESS_BOOST_LEVEL),
                /* value= */ any(), /* tag= */ any(), /* makeDefault= */ anyBoolean(),
                /* packageName= */ any());
    }

    @Test
    public void testUpgrade_hdrBrightnessBoostLevel_convert() {
        when(mHdrBrightnessBoostSetting.isNull()).thenReturn(false);
        float hdrBrightnessBoostLevel = 0.14f;
        when(mHdrBrightnessBoostSetting.getValue()).thenReturn(
                String.valueOf(hdrBrightnessBoostLevel));

        mUpgradeController.upgradeIfNeededLocked();

        float ratioScaleFactor = BrightnessUtils.convertGammaToLinear(hdrBrightnessBoostLevel);
        float newHdrBrightnessBoostLevel = MathUtils.sqrt(ratioScaleFactor);
        verify(mSecureSettings).insertSettingLocked(eq(HDR_BRIGHTNESS_BOOST_LEVEL),
                eq(String.valueOf(newHdrBrightnessBoostLevel)), /* tag= */ any(),
                /* makeDefault= */ anyBoolean(), /* packageName= */ any());
    }

    @Test
    public void testUpgrade_adaptiveConnectivity_enabled() {
        when(mAdaptiveConnectivitySetting.isNull()).thenReturn(false);
        when(mAdaptiveConnectivitySetting.getValue()).thenReturn("1");

        mUpgradeController.upgradeIfNeededLocked();

        verify(mSecureSettings).insertSettingOverrideableByRestoreLocked(
                eq(Settings.Secure.ADAPTIVE_CONNECTIVITY_WIFI_ENABLED),
                eq("1"),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
        verify(mSecureSettings).insertSettingOverrideableByRestoreLocked(
                eq(Settings.Secure.ADAPTIVE_CONNECTIVITY_MOBILE_NETWORK_ENABLED),
                eq("1"),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
    }

    @Test
    public void testUpgrade_adaptiveConnectivity_disabled() {
        when(mAdaptiveConnectivitySetting.isNull()).thenReturn(false);
        when(mAdaptiveConnectivitySetting.getValue()).thenReturn("0");

        mUpgradeController.upgradeIfNeededLocked();

        verify(mSecureSettings).insertSettingOverrideableByRestoreLocked(
                eq(Settings.Secure.ADAPTIVE_CONNECTIVITY_WIFI_ENABLED),
                eq("0"),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
        verify(mSecureSettings).insertSettingOverrideableByRestoreLocked(
                eq(Settings.Secure.ADAPTIVE_CONNECTIVITY_MOBILE_NETWORK_ENABLED),
                eq("0"),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
    }

    @Test
    public void testUpgrade_adaptiveConnectivity_missing() {
        when(mAdaptiveConnectivitySetting.isNull()).thenReturn(true);

        mUpgradeController.upgradeIfNeededLocked();

        verify(mSecureSettings, never()).insertSettingOverrideableByRestoreLocked(
                eq(Settings.Secure.ADAPTIVE_CONNECTIVITY_WIFI_ENABLED),
                any(), any(), anyBoolean(), any());
        verify(mSecureSettings, never()).insertSettingOverrideableByRestoreLocked(
                eq(Settings.Secure.ADAPTIVE_CONNECTIVITY_MOBILE_NETWORK_ENABLED),
                any(), any(), anyBoolean(), any());
    }

    @Test
    public void testUpgrade_keyboardVibrationMigration_enabled() {
        when(mSystemSettings.getSettingLocked(Settings.System.KEYBOARD_VIBRATION_ENABLED))
                .thenReturn(mKeyboardVibrationEnabledSetting);
        when(mKeyboardVibrationEnabledSetting.isNull()).thenReturn(false);
        when(mKeyboardVibrationEnabledSetting.getValue()).thenReturn("1");

        mUpgradeController.upgradeIfNeededLocked();

        int defaultIntensity = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_defaultKeyboardVibrationIntensity);
        verify(mSystemSettings).insertSettingOverrideableByRestoreLocked(
                eq(Settings.System.KEYBOARD_VIBRATION_INTENSITY),
                eq(String.valueOf(defaultIntensity)),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
    }

    @Test
    public void testUpgrade_keyboardVibrationMigration_disabled() {
        when(mSystemSettings.getSettingLocked(Settings.System.KEYBOARD_VIBRATION_ENABLED))
                .thenReturn(mKeyboardVibrationEnabledSetting);
        when(mKeyboardVibrationEnabledSetting.isNull()).thenReturn(false);
        when(mKeyboardVibrationEnabledSetting.getValue()).thenReturn("0");

        mUpgradeController.upgradeIfNeededLocked();

        verify(mSystemSettings).insertSettingOverrideableByRestoreLocked(
                eq(Settings.System.KEYBOARD_VIBRATION_INTENSITY),
                eq("0"),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testUpgrade_windowMagnificationSupported() {
        when(mMockPackageManager.hasSystemFeature(
                PackageManager.FEATURE_WINDOW_MAGNIFICATION)).thenReturn(true);

        mUpgradeController.upgradeIfNeededLocked();

        // When window magnification is supported, upgrade initializes default capabilities.
        int defaultCapabilities = mContext.getResources().getInteger(
                R.integer.def_accessibility_magnification_capabilities);
        verify(mSecureSettings).insertSettingLocked(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY),
                eq(String.valueOf(defaultCapabilities)),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testUpgrade_windowMagnificationUnsupported() {
        when(mMockPackageManager.hasSystemFeature(
                PackageManager.FEATURE_WINDOW_MAGNIFICATION)).thenReturn(false);

        mUpgradeController.upgradeIfNeededLocked();

        // When window magnification is unsupported, upgrade sets default capability to fullscreen.
        verify(mSecureSettings).insertSettingLocked(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY),
                eq(String.valueOf(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN)),
                /* tag= */ any(),
                /* makeDefault= */ eq(true),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testUpgrade_windowMagnificationUnsupported_resetsInvalidMode() {
        when(mMockPackageManager.hasSystemFeature(
                PackageManager.FEATURE_WINDOW_MAGNIFICATION)).thenReturn(false);
        when(mMagnificationCapabilitiesSetting.isNull()).thenReturn(false);
        when(mMagnificationCapabilitiesSetting.getValue()).thenReturn(
                String.valueOf(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW));
        when(mMagnificationModeSetting.isNull()).thenReturn(false);
        when(mMagnificationModeSetting.getValue()).thenReturn(
                String.valueOf(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW));

        mUpgradeController.upgradeIfNeededLocked();

        // On devices without window magnification support, any existing window capability
        // or mode settings are corrected and forced back to fullscreen.
        verify(mSecureSettings).insertSettingLocked(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY),
                eq(String.valueOf(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN)),
                /* tag= */ any(),
                /* makeDefault= */ eq(false),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
        verify(mSecureSettings).insertSettingLocked(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE),
                eq(String.valueOf(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN)),
                /* tag= */ any(),
                /* makeDefault= */ eq(false),
                /* packageName= */ eq(SettingsState.SYSTEM_PACKAGE_NAME));
    }
}
