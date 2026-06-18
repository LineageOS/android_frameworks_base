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

package com.android.server.dreams;

import static android.service.dreams.Flags.dreamPolicyEnabled;
import static android.service.dreams.Flags.dreamsV2;
import static android.service.dreams.Flags.napWhenDreamEnabled;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.content.ContentResolver;
import android.content.res.Resources;
import android.os.BatteryManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.dreams.DreamPolicy;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.util.RingBuffer;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Internal state for the dream manager policy.
 *
 * Assumes all operations are called from the same thread or with a lock held.
 */
final class DreamPolicyState {
    private static final boolean DEBUG = false;
    private static final String TAG = "DreamPolicyState";
    private static final int POLICY_HISTORY_BUFFER_SIZE = 20;

    private static final int DREAM_DISABLED = 0;
    private static final int DREAM_ON_DOCK = 1 << 0;
    private static final int DREAM_ON_CHARGE = 1 << 1;
    private static final int DREAM_ON_POSTURED = 1 << 2;

    /** Constants for the when to activate dreams. */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({DREAM_DISABLED, DREAM_ON_DOCK, DREAM_ON_CHARGE, DREAM_ON_POSTURED})
    public @interface WhenToDream {}

    private record PolicyChangeRecord(long timestamp, DreamPolicy dreamPolicy) {
        PolicyChangeRecord() {
            this(System.currentTimeMillis(), new DreamPolicy());
        }

        /** Returns a short single-line string with stable formatting for debugging. */
        String toShortString(String indentation, DateTimeFormatter formatter) {
            return TextUtils.formatSimple("%s%s %s", indentation,
                    formatter.format(Instant.ofEpochMilli(timestamp)),
                    dreamPolicy.toShortString());
        }
    }

    private final RingBuffer<PolicyChangeRecord> mPolicyHistory = new RingBuffer<>(
            PolicyChangeRecord::new, PolicyChangeRecord[]::new, POLICY_HISTORY_BUFFER_SIZE);

    interface DreamPolicyCallback {
        void onDreamPolicyChanged(DreamPolicy dreamPolicy);
    }

    @NonNull
    private final DreamPolicyCallback mDreamPolicyCallback;

    private final boolean mDreamsSupportedConfig;
    private final boolean mDreamsEnabledOnBatteryConfig;
    private final boolean mDreamsDisabledByAmbientModeSuppressionConfig;
    private final boolean mSupportDreamWirelessChargingRestrictionConfig;
    private final boolean mDreamsEnabledByDefaultConfig;
    private final boolean mDreamsActivateOnDockByDefaultConfig;
    private final boolean mDreamsActivateOnSleepByDefaultConfig;
    private final boolean mDreamsActivateOnPosturedByDefaultConfig;
    private final boolean mDreamsOnlyWhileWirelessChargingByDefaultConfig;
    private final boolean mKeepDreamingWhenUnpluggingConfig;
    private final int mDreamsBatteryLevelMinimumWhenPoweredConfig;
    private final int mDreamsBatteryLevelMinimumWhenNotPoweredConfig;
    private final int mDreamsBatteryLevelDrainCutoffConfig;

    private boolean mDreamsEnabledSetting;
    private boolean mDreamsActivateOnDockSetting;
    private boolean mDreamsActivateOnSleepSetting;
    private boolean mDreamsActivateOnPosturedSetting;
    private boolean mDreamsOnlyWhileWirelessChargingSetting;

    @WhenToDream private int mWhenToDream;
    private boolean mIsDocked;
    private boolean mIsCharging;
    private boolean mIsWirelessCharging;
    private boolean mIsPostured;
    private boolean mHasSystemDreamComponent;
    private int mBatteryLevel;
    private int mDreamsBatteryLevelDrain;

    @NonNull
    private DreamPolicy mDreamPolicy;

    DreamPolicyState(Resources resources, DreamPolicyCallback dreamPolicyCallback) {
        mDreamPolicyCallback = dreamPolicyCallback;
        mDreamPolicy = new DreamPolicy();
        mDreamsSupportedConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsSupported);
        mDreamsEnabledOnBatteryConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsEnabledOnBattery);
        mDreamsDisabledByAmbientModeSuppressionConfig = resources.getBoolean(
                com.android.internal.R.bool.config_dreamsDisabledByAmbientModeSuppressionConfig);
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
        mKeepDreamingWhenUnpluggingConfig = resources.getBoolean(
                com.android.internal.R.bool.config_keepDreamingWhenUnplugging);
        mDreamsBatteryLevelMinimumWhenPoweredConfig = resources.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenPowered);
        mDreamsBatteryLevelMinimumWhenNotPoweredConfig = resources.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelMinimumWhenNotPowered);
        mDreamsBatteryLevelDrainCutoffConfig = resources.getInteger(
                com.android.internal.R.integer.config_dreamsBatteryLevelDrainCutoff);
        updateDreamPolicy();
    }

    @NonNull
    DreamPolicy getDreamPolicy() {
        return mDreamPolicy;
    }

    boolean areDreamsEnabled() {
        return mDreamsEnabledSetting;
    }

    boolean areDreamsDisabledByAmbientModeSuppression() {
        return mDreamsDisabledByAmbientModeSuppressionConfig;
    }

    boolean shouldKeepDreamingWhenUnplugging() {
        return mKeepDreamingWhenUnpluggingConfig && !mHasSystemDreamComponent;
    }

    boolean isDreamConditionActive() {
        if (((mWhenToDream & DREAM_ON_DOCK) == DREAM_ON_DOCK) && mIsDocked) {
            // Don't check wireless charging on dock as it is mutually exclusive with docking.
            return true;
        }
        if (dreamsV2() && isWirelessRestrictionEnabled() && !mIsWirelessCharging) {
            return false;
        }
        if (((mWhenToDream & DREAM_ON_CHARGE) == DREAM_ON_CHARGE) && mIsCharging) {
            return true;
        }
        if (((mWhenToDream & DREAM_ON_POSTURED) == DREAM_ON_POSTURED) && mIsPostured) {
            return true;
        }
        return false;
    }

    // TODO(b/458631623): remove this once the flag_dream_policy_enabled is removed.
    boolean isDreamConditionActiveLegacy() {
        if ((mWhenToDream & DREAM_ON_CHARGE) == DREAM_ON_CHARGE) {
            if (dreamsV2() && isWirelessRestrictionEnabled()) {
                return mIsWirelessCharging;
            } else {
                return mIsCharging;
            }
        }

        if ((mWhenToDream & DREAM_ON_DOCK) == DREAM_ON_DOCK) {
            // Don't check wireless charging on dock as wireless charging is mutually exclusive with
            // docking.
            return mIsDocked;
        }

        if ((mWhenToDream & DREAM_ON_POSTURED) == DREAM_ON_POSTURED) {
            if (dreamsV2() && isWirelessRestrictionEnabled() && !mIsWirelessCharging) {
                return false;
            }
            return mIsPostured;
        }

        return false;
    }

    void updateSettings(ContentResolver resolver) {
        mDreamsEnabledSetting = getSecureSetting(resolver,
                Settings.Secure.SCREENSAVER_ENABLED,
                mDreamsEnabledByDefaultConfig);
        mDreamsActivateOnDockSetting = getSecureSetting(resolver,
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_DOCK,
                mDreamsActivateOnDockByDefaultConfig);
        mDreamsOnlyWhileWirelessChargingSetting = getSecureSetting(resolver,
                Settings.Secure.SCREENSAVER_RESTRICT_TO_WIRELESS_CHARGING,
                mDreamsOnlyWhileWirelessChargingByDefaultConfig);
        mDreamsActivateOnSleepSetting = getSecureSetting(resolver,
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_SLEEP,
                mDreamsActivateOnSleepByDefaultConfig);
        mDreamsActivateOnPosturedSetting = getSecureSetting(resolver,
                Settings.Secure.SCREENSAVER_ACTIVATE_ON_POSTURED,
                mDreamsActivateOnPosturedByDefaultConfig);
        updateWhenToDream();
        updateDreamPolicy();
    }

    void updateBatteryStatus(boolean isCharging, boolean isWirelessCharging, int batteryLevel,
            int batteryHealth, boolean isDreaming) {
        int oldBatteryLevel = mBatteryLevel;
        mIsCharging = isCharging;
        mIsWirelessCharging = isWirelessCharging;
        mBatteryLevel = batteryLevel;
        if (isDreaming && oldBatteryLevel > 0
                && (batteryHealth != BatteryManager.BATTERY_HEALTH_OVERHEAT)) {
            mDreamsBatteryLevelDrain += Math.max(0, oldBatteryLevel - batteryLevel);
        } else if (!isDreaming) {
            // Dream stopped, reset the battery level drain.
            mDreamsBatteryLevelDrain = 0;
        }
        updateDreamPolicy();
    }

    void resetDreamsBatteryLevelDrain() {
        mDreamsBatteryLevelDrain = 0;
        updateDreamPolicy();
    }

    void updateDockStatus(boolean isDocked) {
        mIsDocked = isDocked;
        updateDreamPolicy();
    }

    void updatePosturedStatus(boolean isPostured) {
        mIsPostured = isPostured;
        updateDreamPolicy();
    }

    void updateSystemComponentStatus(boolean hasSystemDreamComponent) {
        mHasSystemDreamComponent = hasSystemDreamComponent;
        updateDreamPolicy();
    }

    void dump(PrintWriter pw) {
        pw.println("DreamPolicyState:");
        pw.println("  Configs:");
        pw.println("    mDreamsSupportedConfig=" + mDreamsSupportedConfig);
        pw.println("    mDreamsEnabledOnBatteryConfig=" + mDreamsEnabledOnBatteryConfig);
        pw.println("    mDreamsDisabledByAmbientModeSuppressionConfig="
                + mDreamsDisabledByAmbientModeSuppressionConfig);
        pw.println("    mSupportDreamWirelessChargingRestrictionConfig="
                + mSupportDreamWirelessChargingRestrictionConfig);
        pw.println("    mDreamsEnabledByDefaultConfig=" + mDreamsEnabledByDefaultConfig);
        pw.println("    mDreamsActivateOnDockByDefaultConfig="
                + mDreamsActivateOnDockByDefaultConfig);
        pw.println("    mDreamsActivateOnSleepByDefaultConfig="
                + mDreamsActivateOnSleepByDefaultConfig);
        pw.println("    mDreamsActivateOnPosturedByDefaultConfig="
                + mDreamsActivateOnPosturedByDefaultConfig);
        pw.println("    mDreamsOnlyWhileWirelessChargingByDefaultConfig="
                + mDreamsOnlyWhileWirelessChargingByDefaultConfig);
        pw.println("    mKeepDreamingWhenUnpluggingConfig=" + mKeepDreamingWhenUnpluggingConfig);
        pw.println("  mDreamsBatteryLevelMinimumWhenPoweredConfig="
                + mDreamsBatteryLevelMinimumWhenPoweredConfig);
        pw.println("  mDreamsBatteryLevelMinimumWhenNotPoweredConfig="
                + mDreamsBatteryLevelMinimumWhenNotPoweredConfig);
        pw.println("  mDreamsBatteryLevelDrainCutoffConfig="
                + mDreamsBatteryLevelDrainCutoffConfig);
        pw.println("  Settings:");
        pw.println("    mDreamsEnabledSetting=" + mDreamsEnabledSetting);
        pw.println("    mDreamsActivateOnDockSetting=" + mDreamsActivateOnDockSetting);
        pw.println("    mDreamsActivateOnSleepSetting=" + mDreamsActivateOnSleepSetting);
        pw.println("    mDreamsActivateOnPosturedSetting=" + mDreamsActivateOnPosturedSetting);
        pw.println("    mDreamsOnlyWhileWirelessChargingSetting="
                + mDreamsOnlyWhileWirelessChargingSetting);
        pw.println("  Device State:");
        pw.println("    mWhenToDream=" + mWhenToDream);
        pw.println("    mIsDocked=" + mIsDocked);
        pw.println("    mIsCharging=" + mIsCharging);
        pw.println("    mIsWirelessCharging=" + mIsWirelessCharging);
        pw.println("    mIsPostured=" + mIsPostured);
        pw.println("    mHasSystemDreamComponent=" + mHasSystemDreamComponent);
        pw.println("    mBatteryLevel=" + mBatteryLevel);
        pw.println("    mDreamsBatteryLevelDrain=" + mDreamsBatteryLevelDrain);
        if (dreamPolicyEnabled()) {
            pw.println("  Dream Policy:");
            pw.println("    mDreamPolicy=" + mDreamPolicy);
            pw.println("  Dream Policy History:");
            DateTimeFormatter formatter =
                    DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS", Locale.US)
                            .withZone(ZoneId.systemDefault());
            PolicyChangeRecord[] records = mPolicyHistory.toArray();
            for (PolicyChangeRecord record : records) {
                pw.println(record.toShortString("    ", formatter));
            }
        }
    }

    private boolean isWirelessRestrictionEnabled() {
        return mSupportDreamWirelessChargingRestrictionConfig
                && mDreamsOnlyWhileWirelessChargingSetting;
    }

    private boolean isNapEnabled() {
        return !napWhenDreamEnabled() || (mDreamsSupportedConfig && mDreamsEnabledSetting);
    }

    private boolean isBatteryLevelSufficientForDreaming() {
        if (!mIsCharging
                && mDreamsBatteryLevelMinimumWhenNotPoweredConfig >= 0
                && mBatteryLevel < mDreamsBatteryLevelMinimumWhenNotPoweredConfig) {
            return false;
        }
        if (mIsCharging
                && mDreamsBatteryLevelMinimumWhenPoweredConfig >= 0
                && mBatteryLevel < mDreamsBatteryLevelMinimumWhenPoweredConfig) {
            return false;
        }
        return true;
    }

    private boolean isDreamsBatteryLevelDrainBelowThreshold() {
        return mDreamsBatteryLevelDrainCutoffConfig < 0
                || mDreamsBatteryLevelDrain <= mDreamsBatteryLevelDrainCutoffConfig;
    }

    private void updateWhenToDream() {
        int oldWhenToDream = mWhenToDream;
        mWhenToDream = DREAM_DISABLED;
        if (mDreamsActivateOnSleepSetting) {
            mWhenToDream |= DREAM_ON_CHARGE;
        }
        if (mDreamsActivateOnDockSetting) {
            mWhenToDream |= DREAM_ON_DOCK;
        }
        if (mDreamsActivateOnPosturedSetting) {
            mWhenToDream |= DREAM_ON_POSTURED;
        }
        if (DEBUG) {
            if (oldWhenToDream != mWhenToDream) {
                Slog.d(TAG, "When to dream changed from " + oldWhenToDream + " to " + mWhenToDream);
            }
        }
    }

    private void updateDreamPolicy() {
        boolean newShouldRequestOnScreenTimeout = isNapEnabled() && isDreamConditionActive();
        boolean newShouldKeepDreamingWhenUnplugged = shouldKeepDreamingWhenUnplugging();
        boolean newIsDreamEnabled = mDreamsSupportedConfig && mDreamsEnabledSetting
                && (mIsCharging || mDreamsEnabledOnBatteryConfig)
                && (mIsCharging || isBatteryLevelSufficientForDreaming());
        int newRestrictions = calculateDreamPolicyRestrictions(newIsDreamEnabled);

        // Check if policy has changed before creating a new object to avoid overloading the GC.
        boolean isSamePolicy = mDreamPolicy.isSamePolicy(newShouldRequestOnScreenTimeout,
                newShouldKeepDreamingWhenUnplugged, newIsDreamEnabled, newRestrictions);
        if (isSamePolicy) {
            return;
        }

        DreamPolicy newDreamPolicy = new DreamPolicy(newShouldRequestOnScreenTimeout,
                newShouldKeepDreamingWhenUnplugged, newIsDreamEnabled, newRestrictions);
        if (DEBUG) {
            Slog.d(TAG, "Dream policy changed from " + mDreamPolicy + " to " + newDreamPolicy);
        }
        mDreamPolicy = newDreamPolicy;
        if (dreamPolicyEnabled()) {
            mPolicyHistory.append(
                    new PolicyChangeRecord(System.currentTimeMillis(), newDreamPolicy));
        }
        mDreamPolicyCallback.onDreamPolicyChanged(newDreamPolicy);
    }

    private int calculateDreamPolicyRestrictions(boolean isEnabled) {
        int restrictions = 0;
        if (!isEnabled) {
            return restrictions;
        }

        if (mIsCharging && !isBatteryLevelSufficientForDreaming()) {
            if (DEBUG) {
                Slog.d(TAG, "Device is charging but battery level is too low to dream: "
                        + mBatteryLevel + "%");
            }
            restrictions |= DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE;
        }

        if (!isDreamsBatteryLevelDrainBelowThreshold()) {
            if (DEBUG) {
                Slog.d(TAG, "Dream battery level drain too high: " + mDreamsBatteryLevelDrain
                        + "%, current battery level: " + mBatteryLevel + "%");
            }
            restrictions |= DreamPolicy.RESTRICTION_DEVICE_KEPT_AWAKE;
        }

        if (areDreamsDisabledByAmbientModeSuppression()) {
            if (DEBUG) {
                Slog.d(TAG, "Dreams might be disabled by ambient mode suppression");
            }
            restrictions |= DreamPolicy.RESTRICTION_AMBIENT_DISPLAY_NOT_SUPPRESSED;
        }

        return restrictions;
    }

    private boolean getSecureSetting(ContentResolver resolver, String name, boolean defaultValue) {
        return Settings.Secure.getIntForUser(resolver, name, defaultValue ? 1 : 0,
                UserHandle.USER_CURRENT) != 0;
    }
}
