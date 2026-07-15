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

import android.annotation.IntDef;
import android.annotation.Nullable;
import android.util.Slog;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Stores data about why the brightness was changed. Made up of one main
 * {@code BrightnessReason.REASON_*} reason and various {@code BrightnessReason.MODIFIER_*}
 * modifiers.
 */
public final class BrightnessReason {
    private static final String TAG = "BrightnessReason";

    public static final int REASON_UNKNOWN = 0;
    public static final int REASON_MANUAL = 1;
    public static final int REASON_DOZE = 2;
    public static final int REASON_DOZE_DEFAULT = 3;
    public static final int REASON_AUTOMATIC = 4;
    public static final int REASON_SCREEN_OFF = 5;
    public static final int REASON_OVERRIDE = 6;
    public static final int REASON_TEMPORARY = 7;
    public static final int REASON_BOOST = 8;
    public static final int REASON_SCREEN_OFF_BRIGHTNESS_SENSOR = 9;
    public static final int REASON_FOLLOWER = 10;
    public static final int REASON_OFFLOAD = 11;
    public static final int REASON_DOZE_MANUAL = 12;
    public static final int REASON_MAX = REASON_DOZE_MANUAL;

    // Reasons for falling back to manual brightness strategy
    public static final int FALLBACK_REASON_NONE = 0;
    public static final int FALLBACK_REASON_SETTINGS_DISABLED = 1;
    // Auto-brightness is disabled because the display is off.
    public static final int FALLBACK_REASON_DISPLAY_OFF = 2;
    public static final int FALLBACK_REASON_DOZE_DISABLED = 3;
    public static final int FALLBACK_REASON_BRIGHTNESS_OVERRIDE = 4;
    public static final int FALLBACK_REASON_CONTROLLER_NULL = 5;
    public static final int FALLBACK_REASON_INVALID_LUX = 6;
    public static final int FALLBACK_REASON_STYLUS_IN_USE = 7;
    // Auto-brightness is disabled because the display is in a state that doesn't support it
    // (e.g. VR, SUSPEND) and it is not explicitly OFF or DOZE.
    public static final int FALLBACK_REASON_DISPLAY_STATE_RESTRICTION = 8;
    public static final int FALLBACK_REASON_UNKNOWN = 9;

    @IntDef(prefix = {"FALLBACK_REASON_"}, value = {
            FALLBACK_REASON_NONE,
            FALLBACK_REASON_SETTINGS_DISABLED,
            FALLBACK_REASON_DISPLAY_OFF,
            FALLBACK_REASON_DOZE_DISABLED,
            FALLBACK_REASON_BRIGHTNESS_OVERRIDE,
            FALLBACK_REASON_CONTROLLER_NULL,
            FALLBACK_REASON_INVALID_LUX,
            FALLBACK_REASON_STYLUS_IN_USE,
            FALLBACK_REASON_DISPLAY_STATE_RESTRICTION,
            FALLBACK_REASON_UNKNOWN
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface FallbackReason {}

    public static final int MODIFIER_NONE = 0x0;
    public static final int MODIFIER_DIMMED = 0x1;
    public static final int MODIFIER_LOW_POWER = 0x2;
    public static final int MODIFIER_HDR = 0x4;
    public static final int MODIFIER_THROTTLED = 0x8;
    public static final int MODIFIER_MIN_LUX = 0x10;
    public static final int MODIFIER_STYLUS_UNDER_USE = 0x20;
    public static final int MODIFIER_SUNLIGHT = 0x40;
    public static final int MODIFIER_MAX_LUX = 0x80;
    public static final int MODIFIER_RANGE_OVERRIDE = 0x100;
    public static final int MODIFIER_MASK = MODIFIER_DIMMED | MODIFIER_LOW_POWER | MODIFIER_HDR
            | MODIFIER_THROTTLED | MODIFIER_MIN_LUX | MODIFIER_STYLUS_UNDER_USE | MODIFIER_SUNLIGHT
            | MODIFIER_MAX_LUX | MODIFIER_RANGE_OVERRIDE;

    @IntDef(flag = true, prefix = {"MODIFIER_"}, value = {
            MODIFIER_NONE,
            MODIFIER_DIMMED,
            MODIFIER_LOW_POWER,
            MODIFIER_HDR,
            MODIFIER_THROTTLED,
            MODIFIER_MIN_LUX,
            MODIFIER_MAX_LUX,
            MODIFIER_RANGE_OVERRIDE,
            MODIFIER_STYLUS_UNDER_USE,
            MODIFIER_SUNLIGHT
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Modifier {}

    // ADJUSTMENT_*
    // These things can happen at any point, even if the main brightness reason doesn't
    // fundamentally change, so they're not stored.

    // Auto-brightness adjustment factor changed
    public static final int ADJUSTMENT_AUTO_TEMP = 0x1;
    // Temporary adjustment to the auto-brightness adjustment factor.
    public static final int ADJUSTMENT_AUTO = 0x2;

    // One of REASON_*
    private int mReason;

    @Modifier
    private int mModifier;

    // Tag used to identify the source of the brightness (usually a specific activity/window).
    private CharSequence mTag;

    public BrightnessReason() {
    }

    public BrightnessReason(int reason) {
        setReason(reason);
    }

    /**
     * A utility to clone a BrightnessReason from another BrightnessReason event
     *
     * @param other The BrightnessReason object which is to be cloned
     */
    public void set(BrightnessReason other) {
        setReason(other == null ? REASON_UNKNOWN : other.mReason);
        setModifier(other == null ? 0 : other.mModifier);
        setTag(other == null ? null : other.mTag);
    }

    /**
     * A utility to add a modifier to the BrightnessReason object
     *
     * @param modifier The modifier which is to be added
     */
    public void addModifier(@Modifier int modifier) {
        setModifier(modifier | this.mModifier);
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof BrightnessReason)) {
            return false;
        }
        BrightnessReason other = (BrightnessReason) obj;
        return other.mReason == mReason
                && other.mModifier == mModifier
                && Objects.equals(other.mTag != null ? other.mTag.toString() : null, mTag);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mReason, mModifier, mTag);
    }

    @Override
    public String toString() {
        return toString(0);
    }

    /**
     * A utility to stringify a BrightnessReason
     *
     * @param adjustments Indicates if the adjustments field is to be added in the stringify version
     *                    of the BrightnessReason
     * @return A stringified BrightnessReason
     */
    public String toString(int adjustments) {
        final StringBuilder sb = new StringBuilder();
        sb.append(reasonToString(mReason));

        if (mTag != null) {
            sb.append("(").append(mTag).append(")");
        }

        sb.append(" [");
        if ((adjustments & ADJUSTMENT_AUTO_TEMP) != 0) {
            sb.append(" temp_adj");
        }
        if ((adjustments & ADJUSTMENT_AUTO) != 0) {
            sb.append(" auto_adj");
        }
        if ((mModifier & MODIFIER_LOW_POWER) != 0) {
            sb.append(" low_pwr");
        }
        if ((mModifier & MODIFIER_DIMMED) != 0) {
            sb.append(" dim");
        }
        if ((mModifier & MODIFIER_HDR) != 0) {
            sb.append(" hdr");
        }
        if ((mModifier & MODIFIER_THROTTLED) != 0) {
            sb.append(" throttled");
        }
        if ((mModifier & MODIFIER_MIN_LUX) != 0) {
            sb.append(" lux_lower_bound");
        }
        if ((mModifier & MODIFIER_STYLUS_UNDER_USE) != 0) {
            sb.append(" stylus_under_use");
        }
        if ((mModifier & MODIFIER_SUNLIGHT) != 0) {
            sb.append(" sunlight");
        }
        if ((mModifier & MODIFIER_MAX_LUX) != 0) {
            sb.append(" lux_upper_bound");
        }
        if ((mModifier & MODIFIER_RANGE_OVERRIDE) != 0) {
            sb.append(" range_override");
        }
        int strlen = sb.length();
        if (sb.charAt(strlen - 1) == '[') {
            sb.setLength(strlen - 2);
        } else {
            sb.append(" ]");
        }
        return sb.toString();
    }

    public void setTag(@Nullable CharSequence tag) {
        mTag = tag;
    }

    /**
     * Gets the tag to identify who requested the brightness.
     */
    @Nullable public CharSequence getTag() {
        return mTag;
    }

    public int getReason() {
        return mReason;
    }

    /**
     * Sets the reason of the BrightnessReason object
     *
     * @param reason The value to which the reason is to be updated.
     */
    public void setReason(int reason) {
        if (reason < REASON_UNKNOWN || reason > REASON_MAX) {
            Slog.w(TAG, "brightness reason out of bounds: " + reason);
        } else {
            this.mReason = reason;
        }
    }

    @Modifier
    public int getModifier() {
        return mModifier;
    }

    /**
     * Sets the modifier bitflags of the current BrightnessReason object
     *
     * @param modifier The value to which the modifier is to be updated
     */
    public void setModifier(@Modifier int modifier) {
        if ((modifier & ~MODIFIER_MASK) != 0) {
            Slog.w(TAG, "brightness modifier out of bounds: 0x"
                    + Integer.toHexString(modifier));
        } else {
            this.mModifier = modifier;
        }
    }

    private String reasonToString(int reason) {
        switch (reason) {
            case REASON_MANUAL:
                return "manual";
            case REASON_DOZE:
                return "doze";
            case REASON_DOZE_DEFAULT:
                return "doze_default";
            case REASON_AUTOMATIC:
                return "automatic";
            case REASON_SCREEN_OFF:
                return "screen_off";
            case REASON_OVERRIDE:
                return "override";
            case REASON_TEMPORARY:
                return "temporary";
            case REASON_BOOST:
                return "boost";
            case REASON_SCREEN_OFF_BRIGHTNESS_SENSOR:
                return "screen_off_brightness_sensor";
            case REASON_FOLLOWER:
                return "follower";
            case REASON_OFFLOAD:
                return "offload";
            case REASON_DOZE_MANUAL:
                return "doze_manual";
            default:
                return Integer.toString(reason);
        }
    }

    /**
     * Translates a fallback reason integer code into a logging string.
     */
    @Nullable
    public static String fallbackReasonToString(@FallbackReason int fallbackReason) {
        switch (fallbackReason) {
            case FALLBACK_REASON_SETTINGS_DISABLED:
                return "settings_disabled";
            case FALLBACK_REASON_DISPLAY_OFF:
                return "display_off";
            case FALLBACK_REASON_DOZE_DISABLED:
                return "doze_disabled";
            case FALLBACK_REASON_BRIGHTNESS_OVERRIDE:
                return "brightness_override";
            case FALLBACK_REASON_CONTROLLER_NULL:
                return "controller_null";
            case FALLBACK_REASON_INVALID_LUX:
                return "invalid_lux";
            case FALLBACK_REASON_STYLUS_IN_USE:
                return "stylus_in_use";
            case FALLBACK_REASON_DISPLAY_STATE_RESTRICTION:
                return "display_state_restriction";
            case FALLBACK_REASON_UNKNOWN:
                return "unknown";
            case FALLBACK_REASON_NONE:
            default:
                return null;
        }
    }
}
