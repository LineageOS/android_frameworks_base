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

package android.os;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Internal flags representing battery properties for registration.
 */
@Hide
@RavenwoodKeepWholeClass
public final class BatteryStateFlags {
    @IntDef(flag = true, prefix = { "FLAG_" }, value = {
            FLAG_BATTERY_LEVEL,
            FLAG_BATTERY_STATUS,
            FLAG_PLUGGED_IN,
            FLAG_BATTERY_DEFENDER_ACTIVE,
            FLAG_INCOMPATIBLE_CHARGING,
            FLAG_POWER_SAVE,
            FLAG_EXTREME_POWER_SAVE,
            FLAG_STATE_UNKNOWN,
            FLAG_SHOW_BATTERY_PERCENT_SETTING,
            FLAG_BATTERY_TIME_REMAINING_ESTIMATE,
            FLAG_PLUGGED_TYPE,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface BatteryStateFlag {}

    public static final int FLAG_BATTERY_LEVEL = 1 << 0;
    public static final int FLAG_BATTERY_STATUS = 1 << 1;
    public static final int FLAG_PLUGGED_IN = 1 << 2;
    public static final int FLAG_BATTERY_DEFENDER_ACTIVE = 1 << 3;
    public static final int FLAG_INCOMPATIBLE_CHARGING = 1 << 4;
    public static final int FLAG_POWER_SAVE = 1 << 5;
    public static final int FLAG_EXTREME_POWER_SAVE = 1 << 6;
    public static final int FLAG_STATE_UNKNOWN = 1 << 7;
    public static final int FLAG_SHOW_BATTERY_PERCENT_SETTING = 1 << 8;
    public static final int FLAG_BATTERY_TIME_REMAINING_ESTIMATE = 1 << 9;
    public static final int FLAG_PLUGGED_TYPE = 1 << 10;

    /**
     * Bitmask of all battery property flags that are publicly accessible without permissions.
     */
    public static final int UNPRIVILEGED_PROPERTIES_MASK = FLAG_BATTERY_LEVEL
            | FLAG_BATTERY_STATUS;

    /**
     * Bitmask of all battery property flags that require
     * {@link android.Manifest.permission#BATTERY_STATS}.
     */
    public static final int BATTERY_STATS_PROPERTIES_MASK = FLAG_PLUGGED_IN
            | FLAG_BATTERY_DEFENDER_ACTIVE
            | FLAG_INCOMPATIBLE_CHARGING
            | FLAG_POWER_SAVE
            | FLAG_EXTREME_POWER_SAVE
            | FLAG_STATE_UNKNOWN
            | FLAG_SHOW_BATTERY_PERCENT_SETTING
            | FLAG_BATTERY_TIME_REMAINING_ESTIMATE
            | FLAG_PLUGGED_TYPE;

    /**
     * Bitmask of all known battery property flags.
     */
    public static final int ALL_PROPERTIES_MASK = UNPRIVILEGED_PROPERTIES_MASK
            | BATTERY_STATS_PROPERTIES_MASK;

    private BatteryStateFlags() {}
}
