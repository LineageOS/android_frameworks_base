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

package com.android.server.power;

import android.content.ContentResolver;
import android.content.Intent;
import android.content.res.Resources;
import android.os.BatteryManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.dreams.Flags;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;
import java.io.PrintWriter;

/**
 * The policy is used by the {@link PowerManagerService} to decide if a device should dream.
 *
 * <p>This covers device configurations and user settings that control dream behavior, including if
 * a dream is allowed to start when the device goes to sleep, is plugged in or docked. It also
 * covers battery level thresholds that are required to start or keep a dream running.
 */
// TODO(b/458631623): remove this once dream_policy_enabled flag is removed.
final class PowerManagerDreamPolicy {
    private static final String TAG = "PowerManagerDreamPolicy";
    private static final boolean DEBUG = false;

    private final Injector mInjector;

    // True if dreams are supported on this device.
    private boolean mDreamsSupportedConfig;

    // True if dreams can run while not plugged in.
    private boolean mDreamsEnabledOnBatteryConfig;

    // Whether dreams should be disabled when ambient mode is suppressed.
    private boolean mDreamsDisabledByAmbientModeSuppressionConfig;

    // Minimum battery level to allow dreaming when powered.
    // Use -1 to disable this safety feature.
    private int mDreamsBatteryLevelMinimumWhenPoweredConfig;

    // Minimum battery level to allow dreaming when not powered.
    // Use -1 to disable this safety feature.
    private int mDreamsBatteryLevelMinimumWhenNotPoweredConfig;

    // If the battery level drops by this percentage and the user activity timeout
    // has expired, then assume the device is receiving insufficient current to charge
    // effectively and terminate the dream.  Use -1 to disable this safety feature.
    private int mDreamsBatteryLevelDrainCutoffConfig;

    // Whether dreams can be restricted to wireless charging only.
    private boolean mSupportDreamWirelessChargingRestrictionConfig;

    // Default value for dreams enabled.
    private boolean mDreamsEnabledByDefaultConfig;

    // Default value for dreams activate-on-dock
    private boolean mDreamsActivateOnDockByDefaultConfig;

    // Default value for dreams activate-on-sleep
    private boolean mDreamsActivateOnSleepByDefaultConfig;

    // Default value for dreams activate-on-postured (stationary + upright)
    private boolean mDreamsActivateOnPosturedByDefaultConfig;

    // Default value for whether dreams should only be activated while wireless charging.
    private boolean mDreamsOnlyWhileWirelessChargingByDefaultConfig;

    // True if dreams are enabled by the user.
    private boolean mDreamsEnabledSetting;

    // True if dreams should be activated on dock.
    private boolean mDreamsActivateOnDockSetting;

    // True if dreams should be activated on sleep.
    private boolean mDreamsActivateOnSleepSetting;

    // True if dreams should be activated on device being postured (stationary and upright).
    private boolean mDreamsActivateOnPosturedSetting;

    // True if dreams should only be activated while wireless charging.
    private boolean mDreamsOnlyWhileWirelessChargingSetting;

    // True if the device is plugged into a power source.
    private boolean mIsPowered;

    // The current plug type, such as BatteryManager.BATTERY_PLUGGED_WIRELESS.
    private int mPlugType;

    // The current dock state.
    private int mDockState;

    // True if the device is postured (upright and stationary).
    private boolean mIsDevicePostured;

    // The current battery level percentage.
    private int mBatteryLevel;

    // The amount of battery drained while the device has been in a dream state.
    private int mDreamsBatteryLevelDrain;

    // Whether to keep dreaming when the device is unplugging.
    private boolean mKeepDreamingWhenUnplugging;

    PowerManagerDreamPolicy(Injector injector) {
        mInjector = injector;
        mDockState = Intent.EXTRA_DOCK_STATE_UNDOCKED;
    }

    void readConfigurationLocked(Resources resources) {
        mDreamsSupportedConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsSupported);
        mDreamsEnabledOnBatteryConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsEnabledOnBattery);
        mDreamsDisabledByAmbientModeSuppressionConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig);
        mDreamsBatteryLevelMinimumWhenPoweredConfig = resources.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenPowered);
        mDreamsBatteryLevelMinimumWhenNotPoweredConfig = resources.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered);
        mDreamsBatteryLevelDrainCutoffConfig = resources.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelDrainCutoff);
        mSupportDreamWirelessChargingRestrictionConfig = resources.getBoolean(
                com.android.internal.R.bool.config_supportDreamWirelessChargingRestriction);
        mDreamsEnabledByDefaultConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsEnabledByDefault);
        mDreamsActivateOnDockByDefaultConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsActivatedOnDockByDefault);
        mDreamsActivateOnSleepByDefaultConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsActivatedOnSleepByDefault);
        mDreamsActivateOnPosturedByDefaultConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsActivatedOnPosturedByDefault);
        mDreamsOnlyWhileWirelessChargingByDefaultConfig = resources.getBoolean(
                com.android.internal.R.bool.config_onlyDreamWhenWirelessChargingDefault);
    }

    void updateSettingsLocked(ContentResolver resolver) {
        mDreamsEnabledSetting = (Settings.Secure.getIntForUser(resolver,
                Settings.Secure.SCREENSAVER_ENABLED,
                mDreamsEnabledByDefaultConfig ? 1 : 0,
                UserHandle.USER_CURRENT) != 0);
        mDreamsActivateOnDockSetting = (Settings.Secure.getIntForUser(resolver,
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK,
                mDreamsActivateOnDockByDefaultConfig ? 1 : 0,
                UserHandle.USER_CURRENT) != 0);
        mDreamsOnlyWhileWirelessChargingSetting = (Settings.Secure.getIntForUser(resolver,
                Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING,
                mDreamsOnlyWhileWirelessChargingByDefaultConfig ? 1 : 0,
                UserHandle.USER_CURRENT) != 0);
        mDreamsActivateOnSleepSetting = (Settings.Secure.getIntForUser(resolver,
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP,
                mDreamsActivateOnSleepByDefaultConfig ? 1 : 0,
                UserHandle.USER_CURRENT) != 0);
        mDreamsActivateOnPosturedSetting = (Settings.Secure.getIntForUser(resolver,
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED,
                mDreamsActivateOnPosturedByDefaultConfig ? 1 : 0,
                UserHandle.USER_CURRENT) != 0);
    }

    void updateBatteryStateLocked(boolean isPowered, int plugType, int batteryLevel,
            int batteryHealth, boolean isDreaming) {
        mIsPowered = isPowered;
        mPlugType = plugType;
        final int oldBatteryLevel = mBatteryLevel;
        mBatteryLevel = batteryLevel;
        final boolean isOverheat = batteryHealth == BatteryManager.BATTERY_HEALTH_OVERHEAT;
        final int oldDreamsBatteryLevelDrain = mDreamsBatteryLevelDrain;
        if (isDreaming && !isOverheat && oldBatteryLevel > 0) {
            mDreamsBatteryLevelDrain += (oldBatteryLevel - mBatteryLevel);
            if (DEBUG) {
                Slog.d(TAG, "updateBatteryStateLocked: mIsPowered=" + mIsPowered
                        + ", mPlugType=" + mPlugType
                        + ", oldBatteryLevel=" + oldBatteryLevel
                        + ", mBatteryLevel=" + mBatteryLevel
                        + ", oldDreamsBatteryLevelDrain=" + oldDreamsBatteryLevelDrain
                        + ", mDreamsBatteryLevelDrain=" + mDreamsBatteryLevelDrain);
            }
        }
    }

    boolean updateDockStateLocked(int dockState) {
        if (mDockState != dockState) {
            mDockState = dockState;
            return true;
        }
        return false;
    }

    void updatePosturedStateLocked(boolean isDevicePostured) {
        mIsDevicePostured = isDevicePostured;
    }

    void updateKeepDreamingWhenUnpluggingLocked(boolean keepDreaming) {
        mKeepDreamingWhenUnplugging = keepDreaming;
    }

    void resetDreamsBatteryLevelDrainLocked() {
        mDreamsBatteryLevelDrain = 0;
    }

    boolean areDreamsSupportedAndEnabledLocked() {
        return mDreamsSupportedConfig && mDreamsEnabledSetting;
    }

    boolean areDreamsDisabledByAmbientModeSuppression() {
        return mDreamsDisabledByAmbientModeSuppressionConfig;
    }

    int getDockStateLocked() {
        return mDockState;
    }

    int getDreamsBatteryLevelDrainLocked() {
        return mDreamsBatteryLevelDrain;
    }

    /** Returns true if the device is allowed to dream in its current state. */
    boolean canDreamLocked(boolean isPowerGroupBeingKeptAwake) {
        if (!mDreamsSupportedConfig || !mDreamsEnabledSetting) {
            if (DEBUG) {
                Slog.d(TAG, "Cannot dream because dreams are "
                        + (!mDreamsSupportedConfig ? "not supported" : "disabled by settings"));
            }
            return false;
        }
        if (mDreamsDisabledByAmbientModeSuppressionConfig
                && mInjector.isAmbientDisplaySuppressed()) {
            if (DEBUG) {
                Slog.d(TAG, "Cannot dream because ambient display is suppressed");
            }
            return false;
        }
        if (!mIsPowered && !mDreamsEnabledOnBatteryConfig) {
            if (DEBUG) {
                Slog.d(TAG, "Cannot dream because device is not powered");
            }
            return false;
        }
        if (!mIsPowered
                && mDreamsBatteryLevelMinimumWhenNotPoweredConfig >= 0
                && mBatteryLevel < mDreamsBatteryLevelMinimumWhenNotPoweredConfig) {
            if (DEBUG) {
                Slog.d(TAG, "Cannot dream because device battery level is lower than required");
            }
            return false;
        }
        if (isPowerGroupBeingKeptAwake) {
            if (DEBUG) {
                Slog.d(TAG, "Dream allowed because power group is being kept awake");
            }
            return true;
        }
        if (mIsPowered
                && mDreamsBatteryLevelMinimumWhenPoweredConfig >= 0
                && mBatteryLevel < mDreamsBatteryLevelMinimumWhenPoweredConfig) {
            if (DEBUG) {
                Slog.d(TAG, "Cannot dream because device is charging but battery level"
                        + " is still lower than required");
            }
            return false;
        }
        if (DEBUG) {
            Slog.d(TAG, "Dream allowed");
        }
        return true;
    }

    /** Returns true if the device can start dreaming when the user activity timeout has expired. */
    boolean canNapAtBedTimeLocked() {
        boolean napEnabled = !Flags.napWhenDreamEnabled() || mDreamsEnabledSetting;
        if (napEnabled
                && mDreamsActivateOnDockSetting
                && mDockState != Intent.EXTRA_DOCK_STATE_UNDOCKED) {
            if (DEBUG) {
                Slog.d(TAG, "Nap allowed because device is docked");
            }
            return true;
        }
        if (Flags.dreamsV2()
                && mSupportDreamWirelessChargingRestrictionConfig
                && mDreamsOnlyWhileWirelessChargingSetting
                && mPlugType != BatteryManager.BATTERY_PLUGGED_WIRELESS) {
            // Only limit dream to wireless charging for dream on sleep or dream on postured, as
            // docking (as defined by the dream setting) is mutually exclusive with wireless
            // charging.
            if (DEBUG) {
                Slog.d(TAG, "Cannot nap because of wireless charging restriction");
            }
            return false;
        }
        if (napEnabled && mDreamsActivateOnSleepSetting) {
            if (DEBUG) {
                Slog.d(TAG, "Nap allowed because settings enable dream on sleep");
            }
            return true;
        }
        if (napEnabled && mDreamsActivateOnPosturedSetting && mIsDevicePostured) {
            if (DEBUG) {
                Slog.d(TAG, "Nap allowed because device is postured");
            }
            return true;
        }
        if (DEBUG) {
            Slog.d(TAG, "Cannot nap");
        }
        return false;
    }

    /** Returns true if the device can continue dreaming in its current state. */
    boolean canKeepDreamingOnCurrentBatteryLevelLocked() {
        return mDreamsBatteryLevelDrainCutoffConfig < 0
                || mDreamsBatteryLevelDrain <= mDreamsBatteryLevelDrainCutoffConfig;
    }

    /** Returns true if the device can continue dreaming when it's being unplugged. */
    boolean canKeepDreamingWhenUnpluggingLocked() {
        return mKeepDreamingWhenUnplugging;
    }

    /** Dump dream policy as plain text. */
    void dump(PrintWriter pw) {
        pw.println("PowerManagerDreamPolicy:");
        pw.println("  mDreamsSupportedConfig=" + mDreamsSupportedConfig);
        pw.println("  mDreamsEnabledOnBatteryConfig=" + mDreamsEnabledOnBatteryConfig);
        pw.println("  mDreamsDisabledByAmbientModeSuppressionConfig="
                + mDreamsDisabledByAmbientModeSuppressionConfig);
        pw.println("  mDreamsBatteryLevelMinimumWhenPoweredConfig="
                + mDreamsBatteryLevelMinimumWhenPoweredConfig);
        pw.println("  mDreamsBatteryLevelMinimumWhenNotPoweredConfig="
                + mDreamsBatteryLevelMinimumWhenNotPoweredConfig);
        pw.println("  mDreamsBatteryLevelDrainCutoffConfig="
                + mDreamsBatteryLevelDrainCutoffConfig);
        pw.println("  mSupportDreamWirelessChargingRestrictionConfig="
                + mSupportDreamWirelessChargingRestrictionConfig);
        pw.println("  mDreamsEnabledByDefaultConfig=" + mDreamsEnabledByDefaultConfig);
        pw.println("  mDreamsActivateOnDockByDefaultConfig="
                + mDreamsActivateOnDockByDefaultConfig);
        pw.println("  mDreamsActivateOnSleepByDefaultConfig="
                + mDreamsActivateOnSleepByDefaultConfig);
        pw.println("  mDreamsActivateOnPosturedByDefaultConfig="
                + mDreamsActivateOnPosturedByDefaultConfig);
        pw.println("  mDreamsOnlyWhileWirelessChargingByDefaultConfig="
                + mDreamsOnlyWhileWirelessChargingByDefaultConfig);
        pw.println("  mDreamsEnabledSetting=" + mDreamsEnabledSetting);
        pw.println("  mDreamsActivateOnDockSetting=" + mDreamsActivateOnDockSetting);
        pw.println("  mDreamsActivateOnSleepSetting=" + mDreamsActivateOnSleepSetting);
        pw.println("  mDreamsActivateOnPosturedSetting=" + mDreamsActivateOnPosturedSetting);
        pw.println("  mDreamsOnlyWhileWirelessChargingSetting="
                + mDreamsOnlyWhileWirelessChargingSetting);
        pw.println("  mIsPowered=" + mIsPowered);
        pw.println("  mPlugType=" + mPlugType);
        pw.println("  mDockState=" + mDockState);
        pw.println("  mIsDevicePostured=" + mIsDevicePostured);
        pw.println("  mBatteryLevel=" + mBatteryLevel);
        pw.println("  mDreamsBatteryLevelDrain=" + mDreamsBatteryLevelDrain);
        pw.println("  mKeepDreamingWhenUnplugging=" + mKeepDreamingWhenUnplugging);
    }

    /** Dump dream policy into {@link PowerServiceSettingsAndConfigurationDumpProto}. */
    void dumpSettingsAndConfigurationProto(ProtoOutputStream proto) {
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto.ARE_DREAMS_SUPPORTED_CONFIG,
                mDreamsSupportedConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto.ARE_DREAMS_ENABLED_BY_DEFAULT_CONFIG,
                mDreamsEnabledByDefaultConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto
                        .ARE_DREAMS_ACTIVATED_ON_DOCK_BY_DEFAULT_CONFIG,
                mDreamsActivateOnDockByDefaultConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto
                        .ARE_DREAMS_ACTIVATED_ON_SLEEP_BY_DEFAULT_CONFIG,
                mDreamsActivateOnSleepByDefaultConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto.ARE_DREAMS_ENABLED_ON_BATTERY_CONFIG,
                mDreamsEnabledOnBatteryConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto
                        .DREAMS_BATTERY_LEVEL_MINIMUM_WHEN_POWERED_CONFIG,
                mDreamsBatteryLevelMinimumWhenPoweredConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto
                        .DREAMS_BATTERY_LEVEL_MINIMUM_WHEN_NOT_POWERED_CONFIG,
                mDreamsBatteryLevelMinimumWhenNotPoweredConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto
                        .DREAMS_BATTERY_LEVEL_DRAIN_CUTOFF_CONFIG,
                mDreamsBatteryLevelDrainCutoffConfig);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto.ARE_DREAMS_ENABLED_SETTING,
                mDreamsEnabledSetting);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto.ARE_DREAMS_ACTIVATE_ON_DOCK_SETTING,
                mDreamsActivateOnDockSetting);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto.ARE_DREAMS_ACTIVATE_ON_SLEEP_SETTING,
                mDreamsActivateOnSleepSetting);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto
                        .ARE_DREAMS_ACTIVATE_WHILE_POSTURED_SETTING,
                mDreamsActivateOnPosturedSetting);
        proto.write(
                PowerServiceSettingsAndConfigurationDumpProto
                        .ARE_DREAMS_ACTIVATE_ONLY_WHILE_WIRELESS_CHARGING,
                mDreamsOnlyWhileWirelessChargingSetting);
    }

    /** Injected dependencies, to allow for mocking in tests. */
    interface Injector {
        boolean isAmbientDisplaySuppressed();
    }
}
