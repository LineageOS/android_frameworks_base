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

import static android.service.dreams.Flags.dreamsV2;

import android.annotation.IntDef;
import android.content.ContentResolver;
import android.content.res.Resources;
import android.os.UserHandle;
import android.provider.Settings;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Internal state for the dream manager policy.
 *
 * Assumes all operations are called from the same thread or with a lock held.
 */
final class DreamPolicyState {
    private static final int DREAM_DISABLED = 0;
    private static final int DREAM_ON_DOCK = 1 << 0;
    private static final int DREAM_ON_CHARGE = 1 << 1;
    private static final int DREAM_ON_POSTURED = 1 << 2;

    /** Constants for the when to activate dreams. */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({DREAM_DISABLED, DREAM_ON_DOCK, DREAM_ON_CHARGE, DREAM_ON_POSTURED})
    public @interface WhenToDream {}

    private final boolean mDreamsDisabledByAmbientModeSuppressionConfig;
    private final boolean mSupportDreamWirelessChargingRestrictionConfig;
    private final boolean mDreamsEnabledByDefaultConfig;
    private final boolean mDreamsActivateOnDockByDefaultConfig;
    private final boolean mDreamsActivateOnSleepByDefaultConfig;
    private final boolean mDreamsActivateOnPosturedByDefaultConfig;
    private final boolean mDreamsOnlyWhileWirelessChargingByDefaultConfig;
    private final boolean mKeepDreamingWhenUnpluggingConfig;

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

    DreamPolicyState(Resources resources) {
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
    }

    void updateBatteryStatus(boolean isCharging, boolean isWirelessCharging) {
        mIsCharging = isCharging;
        mIsWirelessCharging = isWirelessCharging;
    }

    void updateDockStatus(boolean isDocked) {
        mIsDocked = isDocked;
    }

    void updatePosturedStatus(boolean isPostured) {
        mIsPostured = isPostured;
    }

    void updateSystemComponentStatus(boolean hasSystemDreamComponent) {
        mHasSystemDreamComponent = hasSystemDreamComponent;
    }

    void dump(PrintWriter pw) {
        pw.println("DreamPolicyState:");
        pw.println("  Configs:");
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
    }

    private boolean isWirelessRestrictionEnabled() {
        return mSupportDreamWirelessChargingRestrictionConfig
                && mDreamsOnlyWhileWirelessChargingSetting;
    }

    private void updateWhenToDream() {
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
    }

    private boolean getSecureSetting(ContentResolver resolver, String name, boolean defaultValue) {
        return Settings.Secure.getIntForUser(resolver, name, defaultValue ? 1 : 0,
                UserHandle.USER_CURRENT) != 0;
    }
}
