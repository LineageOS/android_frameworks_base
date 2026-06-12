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

package com.android.server.display;

import android.annotation.Nullable;
import android.hardware.display.BrightnessInfo;

import com.android.internal.util.FrameworkStatsLog;
import com.android.server.display.config.HighBrightnessModeData;

import java.io.PrintWriter;

/**
 * Holds the state of high-brightness mode controls for devices that support it.
 */
class HighBrightnessModeState {

    /** Reports metrics for high brightness mode state. */
    public interface StatsReporter {
        void reportHbmStateChange(int display, int state, int reason);
    }

    private final StatsReporter mStatsReporter;

    @Nullable
    private HighBrightnessModeData mHbmData;
    private boolean mIsInAllowedAmbientRange = false;
    private boolean mIsTimeAvailable = false;
    private boolean mIsAutoBrightnessEnabled = false;
    private boolean mIsAutoBrightnessOffByState = false;

    // The following values are typically reported by DisplayPowerController.
    // This value includes brightness throttling effects.
    private float mBrightness;
    // This value excludes brightness throttling effects.
    private float mUnthrottledBrightness;
    private @BrightnessInfo.BrightnessMaxReason int mThrottlingReason =
            BrightnessInfo.BRIGHTNESS_MAX_REASON_NONE;

    private int mHbmMode = BrightnessInfo.HIGH_BRIGHTNESS_MODE_OFF;
    private boolean mIsHdrLayerPresent = false;
    private boolean mIsBlockedByLowPowerMode = false;

    // The following values are used for reporting HBM metrics.
    private int mDisplayStatsId;
    private int mHbmStatsState = FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF;

    HighBrightnessModeState(StatsReporter statsReporter, String displayUniqueId, float brightness,
            HighBrightnessModeData hbmData) {
        mStatsReporter = statsReporter;
        mBrightness = brightness;
        mHbmData = hbmData;
        setDisplayUniqueId(displayUniqueId);
    }

    int getHbmMode() {
        return mHbmMode;
    }

    @Nullable
    HighBrightnessModeData getHbmData() {
        return mHbmData;
    }

    float getBrightness() {
        return mBrightness;
    }

    float getUnthrottledBrightness() {
        return mUnthrottledBrightness;
    }

    int getThrottlingReason() {
        return mThrottlingReason;
    }

    boolean isAutoBrightnessEnabled() {
        return mIsAutoBrightnessEnabled;
    }

    boolean isInAllowedAmbientRange() {
        return mIsInAllowedAmbientRange;
    }

    boolean isBlockedByLowPowerMode() {
        return mIsBlockedByLowPowerMode;
    }

    boolean isTimeAvailable() {
        return mIsTimeAvailable;
    }

    boolean isHdrLayerPresent() {
        return mIsHdrLayerPresent;
    }

    boolean isThermalThrottlingActive() {
        // We would've liked HBM, but we got NBM (normal brightness mode) because of thermals.
        return mUnthrottledBrightness > mHbmData.transitionPoint
                && mBrightness <= mHbmData.transitionPoint
                && mThrottlingReason == BrightnessInfo.BRIGHTNESS_MAX_REASON_THERMAL;
    }

    void setHbmMode(int hbmMode) {
        mHbmMode = hbmMode;
    }

    void setHbmData(@Nullable HighBrightnessModeData hbmData) {
        mHbmData = hbmData;
    }

    void setAutoBrightnessEnabled(boolean enabled) {
        mIsAutoBrightnessEnabled = enabled;
    }

    void setAutoBrightnessOffByState(boolean isOffByState) {
        mIsAutoBrightnessOffByState = isOffByState;
    }

    void setInAllowedAmbientRange(boolean inAllowedAmbientRange) {
        mIsInAllowedAmbientRange = inAllowedAmbientRange;
    }

    void setBlockedByLowPowerMode(boolean blocked) {
        mIsBlockedByLowPowerMode = blocked;
    }

    void setTimeAvailable(boolean timeAvailable) {
        mIsTimeAvailable = timeAvailable;
    }

    void setHdrLayerPresent(boolean hdrLayerPresent) {
        mIsHdrLayerPresent = hdrLayerPresent;
    }

    void setBrightness(float brightness, float unthrottledBrightness,
            @BrightnessInfo.BrightnessMaxReason int throttlingReason) {
        mBrightness = brightness;
        mUnthrottledBrightness = unthrottledBrightness;
        mThrottlingReason = throttlingReason;
    }

    void setDisplayUniqueId(String displayUniqueId) {
        mDisplayStatsId = displayUniqueId.hashCode();
    }

    void reportHbmStateChange(float hdrBrightnessValue) {
        int state = FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF;
        if (mHbmMode == BrightnessInfo.HIGH_BRIGHTNESS_MODE_HDR
                && hdrBrightnessValue > mHbmData.transitionPoint) {
            state = FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_HDR;
        } else if (mHbmMode == BrightnessInfo.HIGH_BRIGHTNESS_MODE_SUNLIGHT
                && mBrightness > mHbmData.transitionPoint) {
            state = FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT;
        }
        if (state == mHbmStatsState) {
            return;
        }

        int reason =
                FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN;
        final boolean oldHbmSv = (mHbmStatsState
                == FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT);
        final boolean newHbmSv =
                (state == FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT);
        if (oldHbmSv && !newHbmSv) {
            // If more than one conditions are flipped and turn off HBM sunlight
            // visibility, only one condition will be reported to make it simple.
            if (!mIsAutoBrightnessEnabled && mIsAutoBrightnessOffByState) {
                reason = FrameworkStatsLog
                        .DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_DISPLAY_OFF;
            } else if (!mIsAutoBrightnessEnabled) {
                reason = FrameworkStatsLog
                        .DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_AUTOBRIGHTNESS_OFF;
            } else if (!mIsInAllowedAmbientRange) {
                reason = FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_LUX_DROP;
            } else if (!mIsTimeAvailable) {
                reason = FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_TIME_LIMIT;
            } else if (isThermalThrottlingActive()) {
                reason = FrameworkStatsLog
                        .DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_THERMAL_LIMIT;
            } else if (mIsHdrLayerPresent) {
                reason = FrameworkStatsLog
                        .DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_HDR_PLAYING;
            } else if (mIsBlockedByLowPowerMode) {
                reason = FrameworkStatsLog
                        .DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_BATTERY_SAVE_ON;
            } else if (mBrightness <= mHbmData.transitionPoint) {
                // This must be after external thermal check.
                reason = FrameworkStatsLog
                        .DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_LOW_REQUESTED_BRIGHTNESS;
            }
        }

        mStatsReporter.reportHbmStateChange(mDisplayStatsId, state, reason);
        mHbmStatsState = state;
    }

    void dump(PrintWriter pw) {
        pw.println("HighBrightnessModeState:");
        pw.println("  mBrightness=" + mBrightness);
        pw.println("  mUnthrottledBrightness=" + mUnthrottledBrightness);
        pw.println("  mThrottlingReason=" + BrightnessInfo.briMaxReasonToString(mThrottlingReason));
        pw.println("  mHbmMode=" + BrightnessInfo.hbmToString(mHbmMode));
        pw.println("  mHbmStatsState=" + hbmStatsStateToString(mHbmStatsState));
        pw.println("  mHbmData=" + mHbmData);
        pw.println("  mIsInAllowedAmbientRange=" + mIsInAllowedAmbientRange);
        pw.println("  mIsAutoBrightnessEnabled=" + mIsAutoBrightnessEnabled);
        pw.println("  mIsAutoBrightnessOffByState=" + mIsAutoBrightnessOffByState);
        pw.println("  mIsHdrLayerPresent=" + mIsHdrLayerPresent);
        pw.println("  mIsTimeAvailable= " + mIsTimeAvailable);
        pw.println("  mIsBlockedByLowPowerMode=" + mIsBlockedByLowPowerMode);
    }

    private static String hbmStatsStateToString(int hbmStatsState) {
        return switch (hbmStatsState) {
            case FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF -> "HBM_OFF";
            case FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_HDR -> "HBM_ON_HDR";
            case FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT ->
                    "HBM_ON_SUNLIGHT";
            default -> String.valueOf(hbmStatsState);
        };
    }
}
