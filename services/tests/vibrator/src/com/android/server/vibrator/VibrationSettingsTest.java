/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.vibrator;

import static android.os.BatteryManager.BATTERY_PLUGGED_USB;
import static android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS;
import static android.os.BatteryManager.EXTRA_PLUGGED;
import static android.os.VibrationAttributes.USAGE_ACCESSIBILITY;
import static android.os.VibrationAttributes.USAGE_ALARM;
import static android.os.VibrationAttributes.USAGE_COMMUNICATION_REQUEST;
import static android.os.VibrationAttributes.USAGE_GESTURE_INPUT;
import static android.os.VibrationAttributes.USAGE_HARDWARE_FEEDBACK;
import static android.os.VibrationAttributes.USAGE_IME_FEEDBACK;
import static android.os.VibrationAttributes.USAGE_MEDIA;
import static android.os.VibrationAttributes.USAGE_NOTIFICATION;
import static android.os.VibrationAttributes.USAGE_PHYSICAL_EMULATION;
import static android.os.VibrationAttributes.USAGE_RINGTONE;
import static android.os.VibrationAttributes.USAGE_TOUCH;
import static android.os.VibrationAttributes.USAGE_UNKNOWN;
import static android.os.Vibrator.VIBRATION_INTENSITY_HIGH;
import static android.os.Vibrator.VIBRATION_INTENSITY_LOW;
import static android.os.Vibrator.VIBRATION_INTENSITY_MEDIUM;
import static android.os.Vibrator.VIBRATION_INTENSITY_OFF;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.IActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManagerInternal;
import android.media.AudioManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.PowerManagerInternal;
import android.os.PowerSaveState;
import android.os.Process;
import android.os.UserHandle;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.test.TestLooper;
import android.os.vibrator.VibrationConfig;
import android.provider.Settings;

import androidx.test.InstrumentationRegistry;

import com.android.internal.util.test.FakeSettingsProvider;
import com.android.internal.util.test.FakeSettingsProviderRule;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.vibrator.VibrationSession.CallerInfo;
import com.android.server.vibrator.VibrationSession.Status;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class VibrationSettingsTest {
    private static final int USER_ID = 123;
    private static final int NON_SYSTEM_UID = USER_ID * 100_000 + 123;
    private static final int SECONDARY_USER_SYSTEM_UID = USER_ID * 100_000 + Process.SYSTEM_UID;
    private static final int VIRTUAL_DEVICE_ID = 1;
    private static final String SYSUI_PACKAGE_NAME = "sysui";
    private static final PowerSaveState NORMAL_POWER_STATE = new PowerSaveState.Builder().build();
    private static final PowerSaveState LOW_POWER_STATE = new PowerSaveState.Builder()
            .setBatterySaverEnabled(true).build();

    private static final int[] ALL_USAGES = new int[] {
            USAGE_UNKNOWN,
            USAGE_ACCESSIBILITY,
            USAGE_ALARM,
            USAGE_COMMUNICATION_REQUEST,
            USAGE_HARDWARE_FEEDBACK,
            USAGE_MEDIA,
            USAGE_NOTIFICATION,
            USAGE_PHYSICAL_EMULATION,
            USAGE_RINGTONE,
            USAGE_TOUCH,
            USAGE_IME_FEEDBACK,
            USAGE_GESTURE_INPUT,
    };

    @Rule public MockitoRule mMockitoRule = MockitoJUnit.rule();
    @Rule public FakeSettingsProviderRule mSettingsProviderRule = FakeSettingsProvider.rule();

    @Mock private VibrationSettings.OnVibratorSettingsChanged mListenerMock;
    @Mock private PowerManagerInternal mPowerManagerInternalMock;
    @Mock private VirtualDeviceManagerInternal mVirtualDeviceManagerInternalMock;
    @Mock private PackageManagerInternal mPackageManagerInternalMock;
    @Mock private AudioManager mAudioManagerMock;
    @Mock private IActivityManager mActivityManagerMock;

    private TestLooper mTestLooper;
    private ContextWrapper mContextSpy;
    private VibrationConfig.Builder mVibrationConfigBuilder;
    private VibrationSettings mVibrationSettings;

    @Before
    public void setUp() throws Exception {
        mTestLooper = new TestLooper();
        mContextSpy = spy(new ContextWrapper(InstrumentationRegistry.getContext()));

        ContentResolver contentResolver = mSettingsProviderRule.mockContentResolver(mContextSpy);
        doReturn(contentResolver).when(mContextSpy).getContentResolver();

        // Make sure broadcast receivers are not registered for this test, to avoid flakes.
        doReturn(null).when(mContextSpy)
                .registerReceiver(any(BroadcastReceiver.class), any(IntentFilter.class), anyInt());

        when(mPackageManagerInternalMock.getSystemUiServiceComponent())
                .thenReturn(new ComponentName(SYSUI_PACKAGE_NAME, ""));

        mVibrationConfigBuilder = new VibrationConfig.Builder(null); // use defaults

        mockGoToSleep(/* goToSleepTime= */ 0, PowerManager.GO_TO_SLEEP_REASON_TIMEOUT);

        createSystemReadyVibrationSettings();
    }

    private void createSystemReadyVibrationSettings() {
        mVibrationSettings = new VibrationSettings(mContextSpy,
                new Handler(mTestLooper.getLooper()), mVibrationConfigBuilder.build());

        // Simulate System defaults.
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        setUserSetting(Settings.System.VIBRATE_INPUT_DEVICES, 0);
        setUserSetting(Settings.System.VIBRATE_WHEN_RINGING, 1);
        setUserSetting(Settings.System.APPLY_RAMPING_RINGER, 0);
        setRingerMode(AudioManager.RINGER_MODE_NORMAL);

        mVibrationSettings.onSystemReady(mPackageManagerInternalMock, mPowerManagerInternalMock,
                mActivityManagerMock, mVirtualDeviceManagerInternalMock, mAudioManagerMock);
    }

    @Test
    public void create_withOnlyRequiredSystemServices() {
        VibrationSettings minimalVibrationSettings = new VibrationSettings(mContextSpy,
                new Handler(mTestLooper.getLooper()), mVibrationConfigBuilder.build());

        // The only core services that we depend on are Power, Package and Activity managers
        minimalVibrationSettings.onSystemReady(mPackageManagerInternalMock,
                mPowerManagerInternalMock, mActivityManagerMock, null, null);
    }

    @Test
    public void addListener_switchUserTriggerListener() {
        mVibrationSettings.addListener(mListenerMock);

        // Testing the broadcast flow manually.
        mVibrationSettings.mUserSwitchObserver.onUserSwitching(USER_ID);
        mVibrationSettings.mUserSwitchObserver.onUserSwitchComplete(USER_ID);

        verify(mListenerMock, times(2)).onChange();
    }

    @Test
    public void addListener_ringerModeChangeTriggerListener() {
        mVibrationSettings.addListener(mListenerMock);

        // Testing the broadcast flow manually.
        mVibrationSettings.mRingerModeBroadcastReceiver.onReceive(mContextSpy,
                new Intent(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION));
        mVibrationSettings.mRingerModeBroadcastReceiver.onReceive(mContextSpy,
                new Intent(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION));

        verify(mListenerMock, times(2)).onChange();
    }

    @Test
    public void addListener_settingsChangeTriggerListener() {
        mVibrationSettings.addListener(mListenerMock);

        // Testing the broadcast flow manually.
        mVibrationSettings.mSettingObserver.onChange(false);
        mVibrationSettings.mSettingObserver.onChange(false);

        verify(mListenerMock, times(2)).onChange();
    }

    @Test
    public void addListener_lowPowerModeChangeTriggerListener() {
        mVibrationSettings.addListener(mListenerMock);

        // Testing the broadcast flow manually.
        mVibrationSettings.mLowPowerModeListener.onLowPowerModeChanged(LOW_POWER_STATE);
        mVibrationSettings.mLowPowerModeListener.onLowPowerModeChanged(NORMAL_POWER_STATE);
        mVibrationSettings.mLowPowerModeListener.onLowPowerModeChanged(NORMAL_POWER_STATE); // Noop.

        verify(mListenerMock, times(2)).onChange();
    }

    @Test
    public void removeListener_noMoreCallbacksToListener() {
        mVibrationSettings.addListener(mListenerMock);

        mVibrationSettings.mSettingObserver.onChange(false);
        verify(mListenerMock).onChange();

        mVibrationSettings.removeListener(mListenerMock);

        // Trigger multiple observers manually.
        mVibrationSettings.mSettingObserver.onChange(false);
        mVibrationSettings.mLowPowerModeListener.onLowPowerModeChanged(LOW_POWER_STATE);
        mVibrationSettings.mUserSwitchObserver.onUserSwitchComplete(USER_ID);
        mVibrationSettings.mRingerModeBroadcastReceiver.onReceive(mContextSpy,
                new Intent(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION));

        verifyNoMoreInteractions(mListenerMock);
    }

    @Test
    public void shouldIgnoreVibration_fromBackground_doesNotIgnoreUsagesFromAllowlist() {
        Set<Integer> expectedAllowedVibrations = new HashSet<>(Arrays.asList(
                USAGE_RINGTONE,
                USAGE_ALARM,
                USAGE_NOTIFICATION,
                USAGE_COMMUNICATION_REQUEST,
                USAGE_HARDWARE_FEEDBACK,
                USAGE_PHYSICAL_EMULATION
        ));

        mVibrationSettings.mUidObserver.onUidStateChanged(
                NON_SYSTEM_UID, ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND, 0, 0);

        for (int usage : ALL_USAGES) {
            if (expectedAllowedVibrations.contains(usage)) {
                assertVibrationNotIgnoredForUsage(usage);
            } else {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_BACKGROUND);
            }
        }
    }

    @Test
    public void shouldIgnoreVibration_fromForeground_allowsAnyUsage() {
        mVibrationSettings.mUidObserver.onUidStateChanged(
                NON_SYSTEM_UID, ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND, 0, 0);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void wirelessChargingVibrationsEnabled_doesNotRegisterBatteryReceiver_allowsAnyUsage() {
        mVibrationConfigBuilder.setIgnoreVibrationsOnWirelessCharger(false);
        createSystemReadyVibrationSettings();

        verify(mContextSpy, never()).registerReceiver(any(BroadcastReceiver.class),
                argThat(filter -> filter.matchAction(Intent.ACTION_BATTERY_CHANGED)), anyInt());

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_noBatteryIntentWhenSystemReady_allowsAnyUsage() {
        mVibrationConfigBuilder.setIgnoreVibrationsOnWirelessCharger(true);
        createSystemReadyVibrationSettings();

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_onNonWirelessChargerWhenSystemReady_allowsAnyUsage() {
        Intent nonWirelessChargingIntent = getBatteryChangedIntent(BATTERY_PLUGGED_USB);
        doReturn(nonWirelessChargingIntent).when(mContextSpy).registerReceiver(
                any(BroadcastReceiver.class),
                argThat(filter -> filter.matchAction(Intent.ACTION_BATTERY_CHANGED)), anyInt());

        mVibrationConfigBuilder.setIgnoreVibrationsOnWirelessCharger(true);
        createSystemReadyVibrationSettings();

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_onWirelessChargerWhenSystemReady_doesNotAllowFromAnyUsage() {
        Intent wirelessChargingIntent = getBatteryChangedIntent(BATTERY_PLUGGED_WIRELESS);
        doReturn(wirelessChargingIntent).when(mContextSpy).registerReceiver(
                any(BroadcastReceiver.class),
                argThat(filter -> filter.matchAction(Intent.ACTION_BATTERY_CHANGED)), anyInt());

        mVibrationConfigBuilder.setIgnoreVibrationsOnWirelessCharger(true);
        createSystemReadyVibrationSettings();

        for (int usage : ALL_USAGES) {
            assertVibrationIgnoredForUsage(usage, Status.IGNORED_ON_WIRELESS_CHARGER);
        }
    }

    @Test
    public void shouldIgnoreVibration_receivesWirelessChargingIntent_doesNotAllowFromAnyUsage() {
        mVibrationConfigBuilder.setIgnoreVibrationsOnWirelessCharger(true);
        createSystemReadyVibrationSettings();

        Intent wirelessChargingIntent = getBatteryChangedIntent(BATTERY_PLUGGED_WIRELESS);
        mVibrationSettings.mBatteryBroadcastReceiver.onReceive(
                mContextSpy, wirelessChargingIntent);

        for (int usage : ALL_USAGES) {
            assertVibrationIgnoredForUsage(usage, Status.IGNORED_ON_WIRELESS_CHARGER);
        }
    }

    @Test
    public void shouldIgnoreVibration_receivesNonWirelessChargingIntent_allowsAnyUsage() {
        mVibrationConfigBuilder.setIgnoreVibrationsOnWirelessCharger(true);
        createSystemReadyVibrationSettings();

        Intent wirelessChargingIntent = getBatteryChangedIntent(BATTERY_PLUGGED_WIRELESS);
        mVibrationSettings.mBatteryBroadcastReceiver.onReceive(
                mContextSpy, wirelessChargingIntent);

        // Check that initially, all usages are ignored due to the wireless charging.
        for (int usage : ALL_USAGES) {
            assertVibrationIgnoredForUsage(usage, Status.IGNORED_ON_WIRELESS_CHARGER);
        }

        Intent nonWirelessChargingIntent = getBatteryChangedIntent(BATTERY_PLUGGED_USB);
        mVibrationSettings.mBatteryBroadcastReceiver.onReceive(
                mContextSpy, nonWirelessChargingIntent);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_inBatterySaverMode_doesNotIgnoreUsagesFromAllowlist() {
        Set<Integer> expectedAllowedVibrations = new HashSet<>(Arrays.asList(
                USAGE_RINGTONE,
                USAGE_ALARM,
                USAGE_COMMUNICATION_REQUEST,
                USAGE_PHYSICAL_EMULATION,
                USAGE_HARDWARE_FEEDBACK
        ));

        mVibrationSettings.mLowPowerModeListener.onLowPowerModeChanged(LOW_POWER_STATE);

        for (int usage : ALL_USAGES) {
            if (expectedAllowedVibrations.contains(usage)) {
                assertVibrationNotIgnoredForUsage(usage);
            } else {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_POWER);
            }
        }
    }

    @Test
    public void shouldIgnoreVibration_notInBatterySaverMode_allowsAnyUsage() {
        mVibrationSettings.mLowPowerModeListener.onLowPowerModeChanged(NORMAL_POWER_STATE);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_withRingerModeSilent_ignoresRingtoneAndNotification() {
        // Vibrating settings on are overruled by ringer mode.
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        setRingerMode(AudioManager.RINGER_MODE_SILENT);

        for (int usage : ALL_USAGES) {
            if (usage == USAGE_RINGTONE || usage == USAGE_NOTIFICATION) {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_RINGER_MODE);
            } else {
                assertVibrationNotIgnoredForUsage(usage);
            }
        }
    }

    @Test
    public void shouldIgnoreVibration_withRingerModeSilentAndBypassFlag_allowsAllVibrations() {
        setRingerMode(AudioManager.RINGER_MODE_SILENT);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_INTERRUPTION_POLICY);
        }
    }

    @Test
    public void shouldIgnoreVibration_withRingerModeVibrate_allowsAllVibrations() {
        setRingerMode(AudioManager.RINGER_MODE_VIBRATE);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_withRingerModeNormal_allowsAllVibrations() {
        setRingerMode(AudioManager.RINGER_MODE_NORMAL);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_withoutAudioManager_allowsAllVibrations() {
        mVibrationSettings = new VibrationSettings(mContextSpy,
                new Handler(mTestLooper.getLooper()), mVibrationConfigBuilder.build());
        mVibrationSettings.onSystemReady(mPackageManagerInternalMock,
                mPowerManagerInternalMock, mActivityManagerMock, mVirtualDeviceManagerInternalMock,
                /* audioManager= */ null);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_vibrateOnDisabled_ignoresUsagesNotAccessibility() {
        setUserSetting(Settings.System.VIBRATE_ON, 0);

        for (int usage : ALL_USAGES) {
            if (usage == USAGE_ACCESSIBILITY) {
                assertVibrationNotIgnoredForUsage(usage);
            } else {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_SETTINGS);
            }
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF);
        }
    }

    @Test
    public void shouldIgnoreVibration_vibrateOnEnabledOrUnset_allowsAnyUsage() {
        deleteUserSetting(Settings.System.VIBRATE_ON);
        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }

        setUserSetting(Settings.System.VIBRATE_ON, 1);
        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
        }
    }

    @Test
    public void shouldIgnoreVibration_withRingSettingsOff_allowsAllVibrations() {
        // VIBRATE_WHEN_RINGING is deprecated and should have no effect on the ring vibration
        // setting. The ramping ringer is also independent now, instead of a 3-state setting.
        setUserSetting(Settings.System.VIBRATE_WHEN_RINGING, 0);
        setUserSetting(Settings.System.APPLY_RAMPING_RINGER, 0);

        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsage(usage);
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF);
        }
    }

    @Test
    public void shouldIgnoreVibration_withHapticFeedbackDisabled_ignoresTouchVibration() {
        // HAPTIC_FEEDBACK_ENABLED is deprecated but it was the only setting used to disable touch
        // feedback vibrations. Continue to apply this on top of the intensity setting.
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_ENABLED, 0);

        for (int usage : ALL_USAGES) {
            if (usage == USAGE_TOUCH) {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_SETTINGS);
            } else {
                assertVibrationNotIgnoredForUsage(usage);
            }
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF);
        }
    }

    @Test
    public void shouldIgnoreVibration_withHapticFeedbackSettingsOff_ignoresTouchVibration() {
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_OFF);

        for (int usage : ALL_USAGES) {
            if (usage == USAGE_TOUCH || usage == USAGE_IME_FEEDBACK) {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_SETTINGS);
            } else {
                assertVibrationNotIgnoredForUsage(usage);
            }
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF);
        }
    }

    @Test
    public void shouldIgnoreVibration_withHardwareFeedbackSettingsOff_ignoresHardwareVibrations() {
        setUserSetting(Settings.System.HARDWARE_HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_OFF);

        for (int usage : ALL_USAGES) {
            if (usage == USAGE_HARDWARE_FEEDBACK || usage == USAGE_PHYSICAL_EMULATION) {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_SETTINGS);
            } else {
                assertVibrationNotIgnoredForUsage(usage);
            }
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF);
        }
    }

    @Test
    public void shouldIgnoreVibration_withNotificationSettingsOff_ignoresNotificationVibrations() {
        setUserSetting(Settings.System.NOTIFICATION_VIBRATION_INTENSITY, VIBRATION_INTENSITY_OFF);

        for (int usage : ALL_USAGES) {
            if (usage == USAGE_NOTIFICATION) {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_SETTINGS);
            } else {
                assertVibrationNotIgnoredForUsage(usage);
            }
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF);
        }
    }

    @Test
    public void shouldIgnoreVibration_withRingSettingsOff_ignoresRingtoneVibrations() {
        // Vibrating settings on are overruled by ring intensity setting.
        setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        setUserSetting(Settings.System.RING_VIBRATION_INTENSITY, VIBRATION_INTENSITY_OFF);

        for (int usage : ALL_USAGES) {
            if (usage == USAGE_RINGTONE) {
                assertVibrationIgnoredForUsage(usage, Status.IGNORED_FOR_SETTINGS);
            } else {
                assertVibrationNotIgnoredForUsage(usage);
            }
            assertVibrationNotIgnoredForUsageAndFlags(usage,
                    VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF);
        }
    }

    @Test
    public void shouldIgnoreVibration_updateTriggeredAfterInternalRingerModeChanged() {
        // Vibrating settings on are overruled by ringer mode.
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        setUserSetting(Settings.System.APPLY_RAMPING_RINGER, 1);
        setRingerMode(AudioManager.RINGER_MODE_NORMAL);

        assertVibrationNotIgnoredForUsage(USAGE_RINGTONE);

        // Testing the broadcast flow manually.
        when(mAudioManagerMock.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        mVibrationSettings.mRingerModeBroadcastReceiver.onReceive(mContextSpy,
                new Intent(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION));

        assertVibrationIgnoredForUsage(USAGE_RINGTONE, Status.IGNORED_FOR_RINGER_MODE);
    }

    @Test
    public void shouldIgnoreVibration_withKeyboardSettingsOff_shouldIgnoreKeyboardVibration() {
        mVibrationConfigBuilder.setKeyboardVibrationSettingsSupported(true);
        createSystemReadyVibrationSettings();
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_MEDIUM);
        setUserSetting(Settings.System.KEYBOARD_VIBRATION_ENABLED, 0 /* OFF*/);

        // Keyboard touch ignored.
        assertVibrationIgnoredForAttributes(
                new VibrationAttributes.Builder()
                        .setUsage(USAGE_IME_FEEDBACK)
                        .build(),
                Status.IGNORED_FOR_SETTINGS);

        // General touch and keyboard touch with bypass flag not ignored.
        assertVibrationNotIgnoredForUsage(USAGE_TOUCH);
        assertVibrationNotIgnoredForAttributes(
                new VibrationAttributes.Builder()
                        .setUsage(USAGE_IME_FEEDBACK)
                        .setFlags(VibrationAttributes.FLAG_BYPASS_USER_VIBRATION_INTENSITY_OFF)
                        .build());
    }

    @Test
    public void shouldIgnoreVibration_withKeyboardSettingsOn_shouldNotIgnoreKeyboardVibration() {
        mVibrationConfigBuilder.setKeyboardVibrationSettingsSupported(true);
        createSystemReadyVibrationSettings();
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.KEYBOARD_VIBRATION_ENABLED, 1 /* ON */);

        // General touch ignored.
        assertVibrationIgnoredForUsage(USAGE_TOUCH, Status.IGNORED_FOR_SETTINGS);

        // Keyboard touch not ignored.
        assertVibrationNotIgnoredForAttributes(
                new VibrationAttributes.Builder()
                        .setUsage(USAGE_IME_FEEDBACK)
                        .build());
    }

    @Test
    public void shouldIgnoreVibration_notSupportKeyboardVibration_followsTouchFeedbackSettings() {
        mVibrationConfigBuilder.setKeyboardVibrationSettingsSupported(false);
        createSystemReadyVibrationSettings();
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.KEYBOARD_VIBRATION_ENABLED, 1 /* ON */);

        // General touch ignored.
        assertVibrationIgnoredForUsage(USAGE_TOUCH, Status.IGNORED_FOR_SETTINGS);

        // Keyboard touch ignored.
        assertVibrationIgnoredForAttributes(
                new VibrationAttributes.Builder()
                        .setUsage(USAGE_IME_FEEDBACK)
                        .build(),
                Status.IGNORED_FOR_SETTINGS);
    }

    @Test
    public void shouldIgnoreVibrationFromVirtualDevices_defaultDevice_neverIgnored() {
        // Vibrations from the primary device is never ignored.
        for (int usage : ALL_USAGES) {
            assertVibrationNotIgnoredForUsageAndDevice(usage, Context.DEVICE_ID_DEFAULT);
        }
    }

    @Test
    public void shouldIgnoreVibrationFromVirtualDevices_virtualDevice_alwaysIgnored() {
        // Ignore the vibration when the coming device id represents a virtual device.
        for (int usage : ALL_USAGES) {
            assertVibrationIgnoredForUsageAndDevice(usage, VIRTUAL_DEVICE_ID,
                    Status.IGNORED_FROM_VIRTUAL_DEVICE);
        }
    }

    @Test
    public void shouldVibrateInputDevices_returnsSettingsValue() {
        setUserSetting(Settings.System.VIBRATE_INPUT_DEVICES, 1);
        assertTrue(mVibrationSettings.shouldVibrateInputDevices());

        setUserSetting(Settings.System.VIBRATE_INPUT_DEVICES, 0);
        assertFalse(mVibrationSettings.shouldVibrateInputDevices());
    }

    @Test
    public void shouldCancelVibrationOnScreenOff_withEventBeforeVibration_returnsAlwaysFalse() {
        long vibrateStartTime = 100;
        mockGoToSleep(vibrateStartTime - 10, PowerManager.GO_TO_SLEEP_REASON_APPLICATION);

        for (int usage : ALL_USAGES) {
            // Non-system vibration
            assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(createCallerInfo(
                    NON_SYSTEM_UID, "some.app", usage), vibrateStartTime));
            // Vibration with ROOT UID
            assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                    createCallerInfo(Process.ROOT_UID, "", usage), vibrateStartTime));
            // System vibration
            assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                    createCallerInfo(Process.SYSTEM_UID, "", usage), vibrateStartTime));
            assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                    createCallerInfo(SECONDARY_USER_SYSTEM_UID, "", usage), vibrateStartTime));
            // SysUI vibration
            assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                    createCallerInfo(NON_SYSTEM_UID, SYSUI_PACKAGE_NAME, usage), vibrateStartTime));
        }
    }

    @Test
    public void shouldCancelVibrationOnScreenOff_withSleepReasonInAllowlist_returnsAlwaysFalse() {
        long vibrateStartTime = 100;
        int[] allowedSleepReasons = new int[]{
                PowerManager.GO_TO_SLEEP_REASON_TIMEOUT,
                PowerManager.GO_TO_SLEEP_REASON_INATTENTIVE,
        };

        for (int sleepReason : allowedSleepReasons) {
            mockGoToSleep(vibrateStartTime + 10, sleepReason);

            for (int usage : ALL_USAGES) {
                // Non-system vibration
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(NON_SYSTEM_UID, "some.app", usage), vibrateStartTime));
                // Vibration with UID zero
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(Process.ROOT_UID, "", usage), vibrateStartTime));
                // System vibration
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(Process.SYSTEM_UID, "", usage), vibrateStartTime));
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(SECONDARY_USER_SYSTEM_UID, "", usage), vibrateStartTime));
                // SysUI vibration
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(NON_SYSTEM_UID, SYSUI_PACKAGE_NAME, usage),
                        vibrateStartTime));
            }
        }
    }

    @Test
    public void shouldCancelVibrationOnScreenOff_withNonSystem_returnsTrueIfReasonNotInAllowlist() {
        long vibrateStartTime = 100;
        mockGoToSleep(vibrateStartTime + 10, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON);

        for (int usage : ALL_USAGES) {
            assertTrue(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                    createCallerInfo(NON_SYSTEM_UID, "some.app", usage), vibrateStartTime));
        }
    }

    @Test
    public void shouldCancelVibrationOnScreenOff_withRootUid_returnsFalseForUsagesInAllowlist() {
        long vibrateStartTime = 100;
        mockGoToSleep(vibrateStartTime + 10, PowerManager.GO_TO_SLEEP_REASON_DEVICE_ADMIN);

        Set<Integer> expectedAllowedVibrations = new HashSet<>(Arrays.asList(
                USAGE_TOUCH,
                USAGE_ACCESSIBILITY,
                USAGE_PHYSICAL_EMULATION,
                USAGE_HARDWARE_FEEDBACK
        ));

        for (int usage : ALL_USAGES) {
            if (expectedAllowedVibrations.contains(usage)) {
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(Process.ROOT_UID, "", usage), vibrateStartTime));
            } else {
                assertTrue(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(Process.ROOT_UID, "", usage), vibrateStartTime));
            }
        }
    }

    @Test
    public void shouldCancelVibrationOnScreenOff_withSystemUid__returnsFalseForUsagesInAllowlist() {
        long vibrateStartTime = 100;
        mockGoToSleep(vibrateStartTime + 10, PowerManager.GO_TO_SLEEP_REASON_DEVICE_FOLD);

        Set<Integer> expectedAllowedVibrations = new HashSet<>(Arrays.asList(
                USAGE_TOUCH,
                USAGE_ACCESSIBILITY,
                USAGE_PHYSICAL_EMULATION,
                USAGE_HARDWARE_FEEDBACK
        ));

        for (int usage : ALL_USAGES) {
            if (expectedAllowedVibrations.contains(usage)) {
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(Process.SYSTEM_UID, "", usage), vibrateStartTime));
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(SECONDARY_USER_SYSTEM_UID, "", usage), vibrateStartTime));
            } else {
                assertTrue(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(Process.SYSTEM_UID, "", usage), vibrateStartTime));
                assertTrue(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(SECONDARY_USER_SYSTEM_UID, "", usage), vibrateStartTime));
            }
        }
    }

    @Test
    public void shouldCancelVibrationOnScreenOff_withSysUiPkg_returnsFalseForUsagesInAllowlist() {
        long vibrateStartTime = 100;
        mockGoToSleep(vibrateStartTime + 10, PowerManager.GO_TO_SLEEP_REASON_HDMI);

        Set<Integer> expectedAllowedVibrations = new HashSet<>(Arrays.asList(
                USAGE_TOUCH,
                USAGE_ACCESSIBILITY,
                USAGE_PHYSICAL_EMULATION,
                USAGE_HARDWARE_FEEDBACK
        ));

        for (int usage : ALL_USAGES) {
            if (expectedAllowedVibrations.contains(usage)) {
                assertFalse(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(NON_SYSTEM_UID, SYSUI_PACKAGE_NAME, usage),
                        vibrateStartTime));
            } else {
                assertTrue(mVibrationSettings.shouldCancelVibrationOnScreenOff(
                        createCallerInfo(NON_SYSTEM_UID, SYSUI_PACKAGE_NAME, usage),
                        vibrateStartTime));
            }
        }
    }

    @Test
    public void getDefaultIntensity_returnsIntensityFromVibratorConfig() {
        mVibrationConfigBuilder.setDefaultAlarmVibrationIntensity(VIBRATION_INTENSITY_HIGH);
        mVibrationConfigBuilder.setDefaultRingVibrationIntensity(VIBRATION_INTENSITY_HIGH);
        mVibrationConfigBuilder.setDefaultNotificationVibrationIntensity(VIBRATION_INTENSITY_HIGH);
        mVibrationConfigBuilder.setDefaultHapticFeedbackIntensity(VIBRATION_INTENSITY_HIGH);
        mVibrationConfigBuilder.setDefaultMediaVibrationIntensity(VIBRATION_INTENSITY_HIGH);
        mVibrationConfigBuilder.setDefaultKeyboardVibrationIntensity(VIBRATION_INTENSITY_HIGH);
        createSystemReadyVibrationSettings();
        setUserSetting(Settings.System.ALARM_VIBRATION_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.HARDWARE_HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.NOTIFICATION_VIBRATION_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.MEDIA_VIBRATION_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.RING_VIBRATION_INTENSITY, VIBRATION_INTENSITY_OFF);
        setUserSetting(Settings.System.GESTURE_INPUT_VIBRATION_INTENSITY, VIBRATION_INTENSITY_OFF);

        for (int usage : ALL_USAGES) {
            assertEquals(VIBRATION_INTENSITY_HIGH, mVibrationSettings.getDefaultIntensity(usage));
        }
    }

    @Test
    public void getCurrentIntensity_returnsIntensityFromSettings() {
        mVibrationConfigBuilder.setDefaultAlarmVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultRingVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultNotificationVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultHapticFeedbackIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultMediaVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultKeyboardVibrationIntensity(VIBRATION_INTENSITY_OFF);
        createSystemReadyVibrationSettings();
        setUserSetting(Settings.System.ALARM_VIBRATION_INTENSITY, VIBRATION_INTENSITY_LOW);
        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_LOW);
        setUserSetting(Settings.System.HARDWARE_HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_LOW);
        setUserSetting(Settings.System.NOTIFICATION_VIBRATION_INTENSITY, VIBRATION_INTENSITY_LOW);
        setUserSetting(Settings.System.MEDIA_VIBRATION_INTENSITY, VIBRATION_INTENSITY_LOW);
        setUserSetting(Settings.System.RING_VIBRATION_INTENSITY, VIBRATION_INTENSITY_LOW);
        setUserSetting(Settings.System.GESTURE_INPUT_VIBRATION_INTENSITY, VIBRATION_INTENSITY_LOW);

        for (int usage : ALL_USAGES) {
            assertEquals(errorMessageForUsage(usage),
                    VIBRATION_INTENSITY_LOW,
                    mVibrationSettings.getCurrentIntensity(usage));
        }
    }

    @Test
    public void getCurrentIntensity_updateTriggeredAfterUserSwitched() {
        mVibrationConfigBuilder.setDefaultAlarmVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultRingVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultNotificationVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultHapticFeedbackIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultMediaVibrationIntensity(VIBRATION_INTENSITY_OFF);
        mVibrationConfigBuilder.setDefaultKeyboardVibrationIntensity(VIBRATION_INTENSITY_OFF);
        createSystemReadyVibrationSettings();
        setUserSetting(Settings.System.RING_VIBRATION_INTENSITY, VIBRATION_INTENSITY_HIGH);
        assertEquals(VIBRATION_INTENSITY_HIGH,
                mVibrationSettings.getCurrentIntensity(USAGE_RINGTONE));

        // Test early update of settings based on new user id.
        putUserSetting(Settings.System.RING_VIBRATION_INTENSITY, VIBRATION_INTENSITY_LOW, USER_ID);
        mVibrationSettings.mUserSwitchObserver.onUserSwitching(USER_ID);
        assertEquals(VIBRATION_INTENSITY_LOW,
                mVibrationSettings.getCurrentIntensity(USAGE_RINGTONE));

        // Test later update of settings for UserHandle.USER_CURRENT.
        putUserSetting(Settings.System.RING_VIBRATION_INTENSITY, VIBRATION_INTENSITY_LOW,
                UserHandle.USER_CURRENT);
        mVibrationSettings.mUserSwitchObserver.onUserSwitchComplete(USER_ID);
        assertEquals(VIBRATION_INTENSITY_LOW,
                mVibrationSettings.getCurrentIntensity(USAGE_RINGTONE));
    }

    @Test
    public void getCurrentIntensity_noHardwareFeedbackValueUsesHapticFeedbackValue() {
        mVibrationConfigBuilder.setDefaultHapticFeedbackIntensity(VIBRATION_INTENSITY_MEDIUM);
        createSystemReadyVibrationSettings();

        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_OFF);
        assertEquals(VIBRATION_INTENSITY_OFF, mVibrationSettings.getCurrentIntensity(USAGE_TOUCH));
        // If haptic feedback is off, fallback to default value.
        assertEquals(VIBRATION_INTENSITY_MEDIUM,
                mVibrationSettings.getCurrentIntensity(USAGE_HARDWARE_FEEDBACK));
        assertEquals(VIBRATION_INTENSITY_MEDIUM,
                mVibrationSettings.getCurrentIntensity(USAGE_PHYSICAL_EMULATION));

        setUserSetting(Settings.System.HAPTIC_FEEDBACK_INTENSITY, VIBRATION_INTENSITY_HIGH);
        assertEquals(VIBRATION_INTENSITY_HIGH,
                mVibrationSettings.getCurrentIntensity(USAGE_TOUCH));
        // If haptic feedback is on, fallback to that value.
        assertEquals(VIBRATION_INTENSITY_HIGH,
                mVibrationSettings.getCurrentIntensity(USAGE_HARDWARE_FEEDBACK));
        assertEquals(VIBRATION_INTENSITY_HIGH,
                mVibrationSettings.getCurrentIntensity(USAGE_PHYSICAL_EMULATION));
    }

    @Test
    public void getCurrentIntensity_ImeFeedbackValueReflectsToKeyboardVibrationSettings() {
        mVibrationConfigBuilder.setDefaultKeyboardVibrationIntensity(VIBRATION_INTENSITY_MEDIUM);
        mVibrationConfigBuilder.setDefaultHapticFeedbackIntensity(VIBRATION_INTENSITY_HIGH);
        mVibrationConfigBuilder.setKeyboardVibrationSettingsSupported(false);
        createSystemReadyVibrationSettings();
        assertEquals(VIBRATION_INTENSITY_HIGH,
                mVibrationSettings.getCurrentIntensity(USAGE_IME_FEEDBACK));

        mVibrationConfigBuilder.setKeyboardVibrationSettingsSupported(true);
        createSystemReadyVibrationSettings();
        assertEquals(VIBRATION_INTENSITY_MEDIUM,
                mVibrationSettings.getCurrentIntensity(USAGE_IME_FEEDBACK));
    }

    @Test
    public void getRampDownDuration_returnsValueFromConfig() {
        int rampDownDuration = 123;
        mVibrationConfigBuilder.setRampDownDurationMs(rampDownDuration);
        createSystemReadyVibrationSettings();

        assertEquals(rampDownDuration, mVibrationSettings.getRampDownDuration());
    }

    @Test
    public void createEffectFromStringArray_validWaveform_returnsComposedEffect() {
        String[] strings = new String[]{"waveform:255, 10", "waveform:0, 20"};
        VibrationEffect effect = VibrationSettings.createEffectFromStringArray(strings);
        assertNotNull(effect);
        assertTrue(effect instanceof VibrationEffect.Composed);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertEquals(2, composed.getSegments().size());

        android.os.vibrator.StepSegment step1 =
                (android.os.vibrator.StepSegment) composed.getSegments().get(0);
        assertEquals(1.0f, step1.getAmplitude(), 0.01f);
        assertEquals(10, step1.getDuration());

        android.os.vibrator.StepSegment step2 =
                (android.os.vibrator.StepSegment) composed.getSegments().get(1);
        assertEquals(0.0f, step2.getAmplitude(), 0.01f);
        assertEquals(20, step2.getDuration());
    }

    @Test
    public void createEffectFromStringArray_validBasicPwle_returnsComposedEffect() {
        String[] strings = new String[]{
                "basicPwle:0.5, 0.0, 0",
                "basicPwle:1.0, 1.0, 50",
                "basicPwle:0.0, 0.0, 50"
        };
        VibrationEffect effect = VibrationSettings.createEffectFromStringArray(strings);
        assertNotNull(effect);
        assertTrue(effect instanceof VibrationEffect.Composed);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertEquals(2, composed.getSegments().size());

        android.os.vibrator.BasicPwleSegment segment1 =
                (android.os.vibrator.BasicPwleSegment) composed.getSegments().get(0);
        assertEquals(0.0f, segment1.getStartIntensity(), 0.01f);
        assertEquals(1.0f, segment1.getEndIntensity(), 0.01f);
        assertEquals(0.5f, segment1.getStartSharpness(), 0.01f);
        assertEquals(1.0f, segment1.getEndSharpness(), 0.01f);
        assertEquals(50, segment1.getDuration());

        android.os.vibrator.BasicPwleSegment segment2 =
                (android.os.vibrator.BasicPwleSegment) composed.getSegments().get(1);
        assertEquals(1.0f, segment2.getStartIntensity(), 0.01f);
        assertEquals(0.0f, segment2.getEndIntensity(), 0.01f);
        assertEquals(1.0f, segment2.getStartSharpness(), 0.01f);
        assertEquals(0.0f, segment2.getEndSharpness(), 0.01f);
        assertEquals(50, segment2.getDuration());
    }

    @Test
    public void createEffectFromStringArray_invalidFormat_returnsNull() {
        String[] strings = new String[]{"invalid"};
        VibrationEffect effect = VibrationSettings.createEffectFromStringArray(strings);
        assertNull(effect);
    }

    @Test
    public void createEffectFromStringArray_invalidInitialIntensity_returnsNull() {
        String[] strings = new String[]{"basicPwle:0.5, 0.5, 0"};
        VibrationEffect effect = VibrationSettings.createEffectFromStringArray(strings);
        assertNull(effect);
    }

    @Test
    public void createEffectFromStringArray_mixedTypes_returnsNull() {
        String[] strings = new String[]{
                "waveform:255, 10",
                "basicPwle:0.5, 0.0, 0"
        };
        VibrationEffect effect = VibrationSettings.createEffectFromStringArray(strings);
        assertNull(effect);

        String[] strings2 = new String[]{
                "basicPwle:0.5, 0.0, 0",
                "waveform:255, 10"
        };
        VibrationEffect effect2 = VibrationSettings.createEffectFromStringArray(strings2);
        assertNull(effect2);
    }

    private void assertVibrationIgnoredForUsage(@VibrationAttributes.Usage int usage,
            Status expectedStatus) {
        assertVibrationIgnoredForUsageAndDevice(usage, Context.DEVICE_ID_DEFAULT, expectedStatus);
    }

    private void assertVibrationIgnoredForUsageAndDevice(@VibrationAttributes.Usage int usage,
            int deviceId, Status expectedStatus) {
        CallerInfo callerInfo = new CallerInfo(
                VibrationAttributes.createForUsage(usage), NON_SYSTEM_UID, deviceId, null, null);
        assertEquals(errorMessageForUsage(usage), expectedStatus,
                mVibrationSettings.shouldIgnoreVibration(callerInfo));
    }

    private void assertVibrationIgnoredForAttributes(VibrationAttributes attrs,
            Status expectedStatus) {
        CallerInfo callerInfo = new CallerInfo(attrs, NON_SYSTEM_UID,
                Context.DEVICE_ID_DEFAULT, null, null);
        assertEquals(errorMessageForAttributes(attrs), expectedStatus,
                mVibrationSettings.shouldIgnoreVibration(callerInfo));
    }

    private void assertVibrationNotIgnoredForUsage(@VibrationAttributes.Usage int usage) {
        assertVibrationNotIgnoredForUsageAndFlags(usage, /* flags= */ 0);
    }

    private void assertVibrationNotIgnoredForUsageAndFlags(@VibrationAttributes.Usage int usage,
            @VibrationAttributes.Flag int flags) {
        assertVibrationNotIgnoredForUsageAndFlagsAndDevice(usage, Context.DEVICE_ID_DEFAULT, flags);
    }

    private void assertVibrationNotIgnoredForUsageAndDevice(@VibrationAttributes.Usage int usage,
            int deviceId) {
        assertVibrationNotIgnoredForUsageAndFlagsAndDevice(usage, deviceId, /* flags= */ 0);
    }

    private void assertVibrationNotIgnoredForUsageAndFlagsAndDevice(
            @VibrationAttributes.Usage int usage, int deviceId,
            @VibrationAttributes.Flag int flags) {
        CallerInfo callerInfo = new CallerInfo(
                new VibrationAttributes.Builder().setUsage(usage).setFlags(flags).build(),
                NON_SYSTEM_UID, deviceId, null, null);
        assertNull(errorMessageForUsage(usage),
                mVibrationSettings.shouldIgnoreVibration(callerInfo));
    }

    private void assertVibrationNotIgnoredForAttributes(VibrationAttributes attrs) {
        CallerInfo callerInfo = new CallerInfo(attrs, NON_SYSTEM_UID,
                Context.DEVICE_ID_DEFAULT, null, null);
        assertNull(errorMessageForAttributes(attrs),
                mVibrationSettings.shouldIgnoreVibration(callerInfo));
    }

    private String errorMessageForUsage(int usage) {
        return "Error for usage " + VibrationAttributes.usageToString(usage);
    }

    private String errorMessageForAttributes(VibrationAttributes attrs) {
        return "Error for attributes " + attrs;
    }

    private void deleteUserSetting(String settingName) {
        Settings.System.putStringForUser(
                mContextSpy.getContentResolver(), settingName, null, UserHandle.USER_CURRENT);
        // FakeSettingsProvider doesn't support testing triggering ContentObserver yet.
        mVibrationSettings.mSettingObserver.onChange(false);
    }

    private void setUserSetting(String settingName, int value) {
        putUserSetting(settingName, value, UserHandle.USER_CURRENT);
        // FakeSettingsProvider doesn't support testing triggering ContentObserver yet.
        mVibrationSettings.mSettingObserver.onChange(false);
    }

    private void putUserSetting(String settingName, int value, int userHandle) {
        Settings.System.putIntForUser(
                mContextSpy.getContentResolver(), settingName, value, userHandle);
    }

    private void setRingerMode(int ringerMode) {
        when(mAudioManagerMock.getRingerModeInternal()).thenReturn(ringerMode);
        // Mock AudioManager broadcast of internal ringer mode change.
        mVibrationSettings.mRingerModeBroadcastReceiver.onReceive(mContextSpy,
                new Intent(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION));
    }

    private void mockGoToSleep(long sleepTime, int reason) {
        when(mPowerManagerInternalMock.getLastGoToSleep()).thenReturn(
                new PowerManager.SleepData(sleepTime, reason));
    }

    private CallerInfo createCallerInfo(int uid, String opPkg,
            @VibrationAttributes.Usage int usage) {
        VibrationAttributes attrs = VibrationAttributes.createForUsage(usage);
        return new CallerInfo(attrs, uid, VIRTUAL_DEVICE_ID, opPkg, null);
    }

    private Intent getBatteryChangedIntent(int extraPluggedValue) {
        Intent batteryIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        batteryIntent.putExtra(EXTRA_PLUGGED, extraPluggedValue);
        return batteryIntent;
    }

    @Test
    public void shouldFallbackToOnOffDirectly_defaultFalse() {
        assertFalse(mVibrationSettings.shouldFallbackToOnOffDirectly());
    }

    @Test
    public void shouldFallbackToOnOffDirectly_reflectsConfig() {
        mVibrationConfigBuilder.setHapticsFallbackToOnOffDirectly(true);
        createSystemReadyVibrationSettings();
        assertTrue(mVibrationSettings.shouldFallbackToOnOffDirectly());
    }
}
