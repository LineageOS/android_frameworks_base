/*
 * Copyright (C) 2008 The Android Open Source Project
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

import static android.os.Flags.FLAG_STATE_OF_HEALTH_PUBLIC;
import static android.os.Flags.FLAG_BATTERY_PART_STATUS_API;
import static android.os.Flags.FLAG_BATTERY_CHARGING_INFO_API;
import static android.os.Flags.FLAG_BATTERY_MANUFACTURER_DIAGNOSTICS_API;

import android.Manifest.permission;
import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RemovedFromApi;
import android.annotation.RequiresPermission;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.annotation.TestApi;
import android.compat.annotation.UnsupportedAppUsage;
import android.content.Context;
import android.content.Intent;
import android.hardware.health.V1_0.Constants;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.IBatteryStats;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * The BatteryManager class contains strings and constants used for values
 * in the {@link android.content.Intent#ACTION_BATTERY_CHANGED} Intent, and
 * provides a method for querying battery and charging properties.
 */
@SystemService(Context.BATTERY_SERVICE)
public class BatteryManager {
    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current status constant.
     */
    public static final String EXTRA_STATUS = "status";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current health constant.
     */
    public static final String EXTRA_HEALTH = "health";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * boolean indicating whether a battery is present.
     */
    public static final String EXTRA_PRESENT = "present";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer field containing the current battery level, from 0 to
     * {@link #EXTRA_SCALE}.
     */
    public static final String EXTRA_LEVEL = "level";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Boolean field indicating whether the battery is currently considered to be
     * low, that is whether a {@link Intent#ACTION_BATTERY_LOW} broadcast
     * has been sent.
     */
    public static final String EXTRA_BATTERY_LOW = "battery_low";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the maximum battery level.
     */
    public static final String EXTRA_SCALE = "scale";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the resource ID of a small status bar icon
     * indicating the current battery state.
     */
    public static final String EXTRA_ICON_SMALL = "icon-small";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer indicating whether the device is plugged in to a power
     * source; 0 means it is on battery, other constants are different
     * types of power sources.
     */
    public static final String EXTRA_PLUGGED = "plugged";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current battery voltage level.
     */
    public static final String EXTRA_VOLTAGE = "voltage";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current battery temperature.
     */
    public static final String EXTRA_TEMPERATURE = "temperature";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * String describing the technology of the current battery.
     */
    public static final String EXTRA_TECHNOLOGY = "technology";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value set to nonzero if an unsupported charger is attached
     * to the device.
     */
    @Hide
    @UnsupportedAppUsage
    public static final String EXTRA_INVALID_CHARGER = "invalid_charger";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value set to the maximum charging current supported by the charger in micro amperes.
     */
    @Hide
    @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
    public static final String EXTRA_MAX_CHARGING_CURRENT = "max_charging_current";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value set to the maximum charging voltage supported by the charger in micro volts.
     */
    @Hide
    @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
    public static final String EXTRA_MAX_CHARGING_VOLTAGE = "max_charging_voltage";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the charge counter present in the battery.
     * It shows the available battery power in µAh
     */
    @Hide
     @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
     public static final String EXTRA_CHARGE_COUNTER = "charge_counter";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Current int sequence number of the update.
     */
    @Hide
    public static final String EXTRA_SEQUENCE = "seq";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the battery charging cycle count.
     */
    public static final String EXTRA_CYCLE_COUNT = "android.os.extra.CYCLE_COUNT";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the battery charging status.
     */
    public static final String EXTRA_CHARGING_STATUS = "android.os.extra.CHARGING_STATUS";
    // TODO: b/461917615 - add EXTRA_CHARGING_STATUS API constants with clear definitions

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the estimated battery full charge capacity in microampere-hours.
     * @hide
     */
    public static final String EXTRA_MAXIMUM_CAPACITY = "android.os.extra.MAXIMUM_CAPACITY";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the battery full charge design capacity in microampere-hours.
     * @hide
     */
    public static final String EXTRA_DESIGN_CAPACITY = "android.os.extra.DESIGN_CAPACITY";

    /**
     * Battery capacity level is unsupported.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_CAPACITY_LEVEL_UNSUPPORTED = -1;

    /**
     * Battery capacity level is unknown.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_CAPACITY_LEVEL_UNKNOWN = 0;

    /**
     * Battery capacity level is critical. The Android framework has been notified to schedule
     * a shutdown by this value.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_CAPACITY_LEVEL_CRITICAL = 1;

    /**
     * Battery capacity level is low. The Android framework must limit background jobs to avoid
     * impacting charging speed.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_CAPACITY_LEVEL_LOW = 2;

    /**
     * Battery capacity level is normal. Battery level and charging rates are normal, battery
     * temperature is within the normal range, and adapter power is enough to charge the battery
     * at an acceptable rate. The Android framework can run light background tasks without
     * affecting charging performance severely.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_CAPACITY_LEVEL_NORMAL = 3;

    /**
     * Battery capacity level is high. Battery level is high, battery temperature is within the
     * normal range, and adapter power is enough to charge the battery at an acceptable rate
     * while running background loads. The Android framework can run background tasks without
     * affecting charging or battery performance.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_CAPACITY_LEVEL_HIGH = 4;

    /**
     * Battery capacity level is full. The battery is full, the battery temperature is within the
     * normal range, and adapter power is enough to sustain running background loads. The Android
     * framework can run background tasks without affecting the battery level or battery
     * performance.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_CAPACITY_LEVEL_FULL = 5;

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the battery's capacity level. These constants are key indicators of
     * battery status and system capabilities, guiding power management decisions for both the
     * system and apps.
     *
     * @see #BATTERY_CAPACITY_LEVEL_UNSUPPORTED
     * @see #BATTERY_CAPACITY_LEVEL_UNKNOWN
     * @see #BATTERY_CAPACITY_LEVEL_CRITICAL
     * @see #BATTERY_CAPACITY_LEVEL_LOW
     * @see #BATTERY_CAPACITY_LEVEL_NORMAL
     * @see #BATTERY_CAPACITY_LEVEL_HIGH
     * @see #BATTERY_CAPACITY_LEVEL_FULL
     */
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final String EXTRA_CAPACITY_LEVEL = "android.os.extra.CAPACITY_LEVEL";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_LEVEL_CHANGED}:
     * Contains list of Bundles representing battery events
     */
    @SystemApi
    public static final String EXTRA_EVENTS = "android.os.extra.EVENTS";

    /**
     * Extra for event in {@link android.content.Intent#ACTION_BATTERY_LEVEL_CHANGED}:
     * Long value representing time when event occurred as returned by
     * {@link android.os.SystemClock#elapsedRealtime()}
     */
    @SystemApi
    public static final String EXTRA_EVENT_TIMESTAMP = "android.os.extra.EVENT_TIMESTAMP";

    // values for "status" field in the ACTION_BATTERY_CHANGED Intent
    public static final int BATTERY_STATUS_UNKNOWN = Constants.BATTERY_STATUS_UNKNOWN;
    public static final int BATTERY_STATUS_CHARGING = Constants.BATTERY_STATUS_CHARGING;
    public static final int BATTERY_STATUS_DISCHARGING = Constants.BATTERY_STATUS_DISCHARGING;
    public static final int BATTERY_STATUS_NOT_CHARGING = Constants.BATTERY_STATUS_NOT_CHARGING;
    public static final int BATTERY_STATUS_FULL = Constants.BATTERY_STATUS_FULL;

    // values for "health" field in the ACTION_BATTERY_CHANGED Intent
    public static final int BATTERY_HEALTH_UNKNOWN = Constants.BATTERY_HEALTH_UNKNOWN;
    public static final int BATTERY_HEALTH_GOOD = Constants.BATTERY_HEALTH_GOOD;
    public static final int BATTERY_HEALTH_OVERHEAT = Constants.BATTERY_HEALTH_OVERHEAT;
    public static final int BATTERY_HEALTH_DEAD = Constants.BATTERY_HEALTH_DEAD;
    public static final int BATTERY_HEALTH_OVER_VOLTAGE = Constants.BATTERY_HEALTH_OVER_VOLTAGE;
    public static final int BATTERY_HEALTH_UNSPECIFIED_FAILURE =
            Constants.BATTERY_HEALTH_UNSPECIFIED_FAILURE;
    public static final int BATTERY_HEALTH_COLD = Constants.BATTERY_HEALTH_COLD;

    // values of the "plugged" field in the ACTION_BATTERY_CHANGED intent.
    // These must be powers of 2.
    /** Power source is an AC charger. */
    public static final int BATTERY_PLUGGED_AC = OsProtoEnums.BATTERY_PLUGGED_AC; // = 1
    /** Power source is a USB port. */
    public static final int BATTERY_PLUGGED_USB = OsProtoEnums.BATTERY_PLUGGED_USB; // = 2
    /** Power source is wireless. */
    public static final int BATTERY_PLUGGED_WIRELESS = OsProtoEnums.BATTERY_PLUGGED_WIRELESS; // = 4
    /** Power source is dock. */
    public static final int BATTERY_PLUGGED_DOCK = OsProtoEnums.BATTERY_PLUGGED_DOCK; // = 8

    @Hide
    public static final int BATTERY_PLUGGED_NONE = OsProtoEnums.BATTERY_PLUGGED_NONE; // = 0

    @Hide
    @IntDef(prefix = { "BATTERY_PLUGGED_" }, value = {
            BATTERY_PLUGGED_NONE,
            BATTERY_PLUGGED_AC,
            BATTERY_PLUGGED_USB,
            BATTERY_PLUGGED_WIRELESS,
            BATTERY_PLUGGED_DOCK,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface BatteryPluggedType {}

    @Hide
    @IntDef(prefix = { "CHARGING_POLICY_" }, value = {
            CHARGING_POLICY_DEFAULT,
            CHARGING_POLICY_ADAPTIVE_AON,
            CHARGING_POLICY_ADAPTIVE_AC,
            CHARGING_POLICY_ADAPTIVE_LONGLIFE,
            CHARGING_POLICY_FORCE_FULL_CHARGE
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface BatteryChargingPolicy {}


    // values for "charge policy" property

    /**
     * Default policy (e.g. normal).
     */
    @SystemApi
    public static final int CHARGING_POLICY_DEFAULT = OsProtoEnums.CHARGING_POLICY_DEFAULT; // = 1

    /**
     * Optimized for battery health using static thresholds (e.g stop at 80%).
     */
    @SystemApi
    public static final int CHARGING_POLICY_ADAPTIVE_AON =
                                            OsProtoEnums.CHARGING_POLICY_ADAPTIVE_AON; // = 2

    /**
     * Optimized for battery health using adaptive thresholds.
     */
    @SystemApi
    public static final int CHARGING_POLICY_ADAPTIVE_AC =
                                            OsProtoEnums.CHARGING_POLICY_ADAPTIVE_AC; // = 3

    /**
     * Optimized for battery health, devices always connected to power.
     */
    @SystemApi
    public static final int CHARGING_POLICY_ADAPTIVE_LONGLIFE =
                                            OsProtoEnums.CHARGING_POLICY_ADAPTIVE_LONGLIFE; // = 4

    /**
     * Bypassing the "LONGLIFE" policy to charge to full, which recalibrates the battery's capacity
     * estimation to maintain accuracy.
     */
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_CHARGING_INFO_API)
    public static final int CHARGING_POLICY_FORCE_FULL_CHARGE =
                                            OsProtoEnums.CHARGING_POLICY_FORCE_FULL_CHARGE; // = 5

    /**
     * Returns true if the policy is some type of adaptive charging policy.
     */
    @Hide
    public static boolean isAdaptiveChargingPolicy(int policy) {
        return policy == CHARGING_POLICY_ADAPTIVE_AC
                || policy == CHARGING_POLICY_ADAPTIVE_AON
                || policy == CHARGING_POLICY_ADAPTIVE_LONGLIFE;
    }

    // values for "battery part status" property

    /**
     * Battery part status is not supported.
     */
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int PART_STATUS_UNSUPPORTED = 0;

    /**
     * Battery is the original device battery.
     */
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int PART_STATUS_ORIGINAL = 1;

    /**
     * Battery has been replaced.
     */
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int PART_STATUS_REPLACED = 2;

    @SuppressLint("UnflaggedApi") // TestApi without associated feature.
    @TestApi
    public static final int BATTERY_PLUGGED_ANY =
            BATTERY_PLUGGED_AC | BATTERY_PLUGGED_USB | BATTERY_PLUGGED_WIRELESS
                    | BATTERY_PLUGGED_DOCK;

    /**
     * Sent when the device's battery has started charging (or has reached full charge
     * and the device is on power).  This is a good time to do work that you would like to
     * avoid doing while on battery (that is to avoid draining the user's battery due to
     * things they don't care enough about).
     *
     * This is paired with {@link #ACTION_DISCHARGING}.  The current state can always
     * be retrieved with {@link #isCharging()}.
     */
    public static final String ACTION_CHARGING = "android.os.action.CHARGING";

    /**
     * Sent when the device's battery may be discharging, so apps should avoid doing
     * extraneous work that would cause it to discharge faster.
     *
     * This is paired with {@link #ACTION_CHARGING}.  The current state can always
     * be retrieved with {@link #isCharging()}.
     */
    public static final String ACTION_DISCHARGING = "android.os.action.DISCHARGING";

    /*
     * Battery property identifiers.  These must match the values in
     * frameworks/native/include/batteryservice/BatteryService.h
     */
    /** Battery capacity in microampere-hours, as an integer. */
    public static final int BATTERY_PROPERTY_CHARGE_COUNTER = 1;

    /**
     * Instantaneous battery current in microamperes, as an integer.  Positive
     * values indicate net current entering the battery from a charge source,
     * negative values indicate net current discharging from the battery.
     */
    public static final int BATTERY_PROPERTY_CURRENT_NOW = 2;

    /**
     * Average battery current in microamperes, as an integer.  Positive
     * values indicate net current entering the battery from a charge source,
     * negative values indicate net current discharging from the battery.
     * The time period over which the average is computed may depend on the
     * fuel gauge hardware and its configuration.
     */
    public static final int BATTERY_PROPERTY_CURRENT_AVERAGE = 3;

    /**
     * Remaining battery capacity as an integer percentage of total capacity
     * (with no fractional part).
     */
    public static final int BATTERY_PROPERTY_CAPACITY = 4;

    /**
     * Battery remaining energy in nanowatt-hours, as a long integer.
     */
    public static final int BATTERY_PROPERTY_ENERGY_COUNTER = 5;

    /**
     * Battery charge status, from a BATTERY_STATUS_* value.
     */
    public static final int BATTERY_PROPERTY_STATUS = 6;

    /**
     * Battery manufacturing date is reported in epoch. The 0 timepoint
     * begins at midnight Coordinated Universal Time (UTC) on January 1, 1970.
     * It is a long integer in seconds.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     *
     * Example: <code>
     *  // The value returned from the API can be used to create a Date, used
     *  // to set the time on a calendar and coverted to a string.
     *  import java.util.Date;
     *
     *  mBatteryManager = mContext.getSystemService(BatteryManager.class);
     *  final long manufacturingDate =
     *      mBatteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_MANUFACTURING_DATE);
     *  Date date = new Date(manufacturingDate);
     *  Calendar calendar = Calendar.getInstance();
     *  calendar.setTime(date);
     * // Convert to yyyy-MM-dd HH:mm:ss format string
     *  SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
     *  String dateString = sdf.format(date);
     * </code>
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    public static final int BATTERY_PROPERTY_MANUFACTURING_DATE = 7;

    /**
     * The date of first usage is reported in epoch. The 0 timepoint
     * begins at midnight Coordinated Universal Time (UTC) on January 1, 1970.
     * It is a long integer in seconds.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     *
     * {@link BATTERY_PROPERTY_MANUFACTURING_DATE for sample code}
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    public static final int BATTERY_PROPERTY_FIRST_USAGE_DATE = 8;

    /**
     * Battery charging policy from a CHARGING_POLICY_* value..
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    public static final int BATTERY_PROPERTY_CHARGING_POLICY = 9;

    /**
     * Percentage representing the measured battery state of health.
     * This is the remaining estimated full charge capacity relative
     * to the rated capacity in %.
     */
    @FlaggedApi(FLAG_STATE_OF_HEALTH_PUBLIC)
    public static final int BATTERY_PROPERTY_STATE_OF_HEALTH = 10;

    /**
     * Battery part serial number.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_PROPERTY_SERIAL_NUMBER = 11;

    /**
     * Battery part status from a BATTERY_PART_STATUS_* value.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public static final int BATTERY_PROPERTY_PART_STATUS = 12;

    /**
     * Battery part manufacturer name, as a string.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_MANUFACTURER_DIAGNOSTICS_API)
    public static final int BATTERY_PROPERTY_MANUFACTURER = 13;

    /**
     * Battery part model name, assigned by its manufacturer, as a string.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_MANUFACTURER_DIAGNOSTICS_API)
    public static final int BATTERY_PROPERTY_MODEL_NAME = 14;

    /**
     * The minimum expected value for the battery's design voltage, as a long integer in
     * micro-Volts.
     *
     * This is usually the same as the battery's actual design voltage, but may be different if the
     * actual design voltage is not known. This represents a nominal battery voltage that has no
     * particular relationship to absolute thresholds: the battery voltage may safely fall below or
     * rise above this voltage with no particular battery behavior guaranteed to occur.
     *
     * Users should take care not to confuse this value with an absolute minimum allowed battery
     * voltage, despite its name. 'Minimum' here allows for uncertainty in what the battery's design
     * parameters are, allowing a system to report its design voltage when only a range of nominal
     * values are known. A related 'maximum design voltage' property would provide the upper bound
     * to this property's lower bound, and they would be equal if a precise design voltage were
     * known.
     *
     * This value should be treated as advisory only, reflecting design goals of the battery
     * subsystem without making any statements about the absolute limits or its guarantees.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @SystemApi
    @FlaggedApi(FLAG_BATTERY_MANUFACTURER_DIAGNOSTICS_API)
    public static final int BATTERY_PROPERTY_VOLTAGE_MIN_DESIGN = 15;

    /**
     * Return whether the device is plugged in.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_PLUGGED_IN = 16;

    /**
     * Return whether the battery defender is active.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE = 17;

    /**
     * Return whether incompatible charging is active.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_INCOMPATIBLE_CHARGING = 18;

    /**
     * Return whether power save mode is active.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_POWER_SAVE = 19;

    /**
     * Return whether extreme power save mode is enabled.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_EXTREME_POWER_SAVE = 20;

    /**
     * Return whether the battery state is unknown (meaning that the battery cannot be detected).
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_STATE_UNKNOWN = 21;

    /**
     * Return whether the show battery percent setting is enabled.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING = 22;

    /**
     * Return the battery time remaining estimate.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE = 23;

    /**
     * Return how the device is plugged in (wired, wireless, dock).
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public static final int BATTERY_PROPERTY_PLUGGED_TYPE = 24;

    private final Object mCacheLock = new Object();
    private static final long CACHE_TIMEOUT_MS = 150;
    private final Context mContext;
    private final IBatteryStats mBatteryStats;
    private final IBatteryPropertiesRegistrar mBatteryPropertiesRegistrar;

    @GuardedBy("mCacheLock")
    private BatteryState mCachedBatteryState = null;
    @GuardedBy("mCacheLock")
    private long mCacheTimestampMs = 0;

    /**
     * Removed as was previously made visible by accident.
     */
    @RemovedFromApi
    public BatteryManager() {
        mContext = null;
        mBatteryStats = IBatteryStats.Stub.asInterface(
                ServiceManager.getService(BatteryStats.SERVICE_NAME));
        mBatteryPropertiesRegistrar = IBatteryPropertiesRegistrar.Stub.asInterface(
                ServiceManager.getService("batteryproperties"));
    }

    @Hide
    public BatteryManager(Context context,
            IBatteryStats batteryStats,
            IBatteryPropertiesRegistrar batteryPropertiesRegistrar) {
        mContext = context;
        mBatteryStats = batteryStats;
        mBatteryPropertiesRegistrar = batteryPropertiesRegistrar;
    }

    /**
     * Return true if the battery is currently considered to be charging.  This means that
     * the device is plugged in and is supplying sufficient power that the battery level is
     * going up (or the battery is fully charged).  Changes in this state are matched by
     * broadcasts of {@link #ACTION_CHARGING} and {@link #ACTION_DISCHARGING}.
     */
    @SuppressLint("RequiresSystemPermission") // Existing API, do not enforce permission
    public boolean isCharging() {
        try {
            return mBatteryStats.isCharging();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    private BatteryState getBatteryStateInternal() throws RemoteException {
        if (!Flags.batteryStateChangeListener()) {
            return null;
        }
        synchronized (mCacheLock) {
            if (mCachedBatteryState != null
                    && (SystemClock.elapsedRealtime() - mCacheTimestampMs) <= CACHE_TIMEOUT_MS) {
                return mCachedBatteryState;
            }
        }
        if (mBatteryPropertiesRegistrar == null) {
            return null;
        }
        final BatteryState state = mBatteryPropertiesRegistrar.getBatteryState();
        if (state != null) {
            synchronized (mCacheLock) {
                mCachedBatteryState = state;
                mCacheTimestampMs = SystemClock.elapsedRealtime();
            }
        }
        return state;
    }

    /**
     * Set the cache timestamp for testing.
     */
    @Hide
    @VisibleForTesting
    public void setCacheTimestampForTest(long timestampMs) {
        synchronized (mCacheLock) {
            mCacheTimestampMs = timestampMs;
        }
    }

    /**
     * Reset the cached battery state for testing.
     */
    @Hide
    @VisibleForTesting
    public void resetCacheForTest() {
        synchronized (mCacheLock) {
            mCachedBatteryState = null;
            mCacheTimestampMs = 0;
        }
    }

    /**
     * Query a battery property from the batteryproperties service.
     *
     * Returns the requested value, or Long.MIN_VALUE if property not
     * supported on this system or on other error.
     */
    private long queryProperty(int id) {
        // If property is not populated in the cached state (e.g. caller lacks permission
        // or flag is disabled), break out of switch to fall through to
        // mBatteryPropertiesRegistrar.getProperty() for system_server enforcement.
        switch (id) {
            case BATTERY_PROPERTY_CAPACITY:
            case BATTERY_PROPERTY_STATUS:
            case BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE:
            case BATTERY_PROPERTY_PLUGGED_TYPE:
                try {
                    BatteryState state = getBatteryStateInternal();
                    if (state != null) {
                        if (id == BATTERY_PROPERTY_CAPACITY
                                && state.hasProperty(BatteryStateFlags.FLAG_BATTERY_LEVEL)) {
                            final int level = state.getBatteryLevel();
                            return (level == -1) ? Long.MIN_VALUE : level;
                        } else if (id == BATTERY_PROPERTY_STATUS
                                && state.hasProperty(BatteryStateFlags.FLAG_BATTERY_STATUS)) {
                            final int status = state.getBatteryStatus();
                            return (status <= 0) ? Long.MIN_VALUE : status;
                        } else if (id == BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE
                                && state.hasProperty(
                                        BatteryStateFlags.FLAG_BATTERY_TIME_REMAINING_ESTIMATE)) {
                            final long estimate =
                                    state.getBatteryTimeRemainingEstimateMillis();
                            return (estimate < 0) ? Long.MIN_VALUE : estimate;
                        } else if (id == BATTERY_PROPERTY_PLUGGED_TYPE
                                && state.hasProperty(BatteryStateFlags.FLAG_PLUGGED_TYPE)) {
                            return state.getPluggedType();
                        }
                    }
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
                break;
            default:
                break;
        }

        long ret;

        if (mBatteryPropertiesRegistrar == null) {
            return Long.MIN_VALUE;
        }

        try {
            BatteryProperty prop = new BatteryProperty();
            if (mBatteryPropertiesRegistrar.getProperty(id, prop) == 0) {
                ret = prop.getLong();
            } else {
                ret = Long.MIN_VALUE;
            }
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }

        return ret;
    }

    /**
     * Same as queryProperty, but for strings.
     */
    private String queryStringProperty(int id) {
        if (mBatteryPropertiesRegistrar == null) {
            return null;
        }

        try {
            BatteryProperty prop = new BatteryProperty();
            if (mBatteryPropertiesRegistrar.getProperty(id, prop) == 0) {
                return prop.getString();
            }
            return null;
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Same as queryProperty, but for booleans.
     */
    private boolean queryBooleanProperty(int id) {
        // If property is not populated in the cached state (e.g. caller lacks permission
        // or flag is disabled), break out of switch to fall through to
        // mBatteryPropertiesRegistrar.getProperty() for system_server enforcement.
        switch (id) {
            case BATTERY_PROPERTY_PLUGGED_IN:
            case BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE:
            case BATTERY_PROPERTY_INCOMPATIBLE_CHARGING:
            case BATTERY_PROPERTY_POWER_SAVE:
            case BATTERY_PROPERTY_EXTREME_POWER_SAVE:
            case BATTERY_PROPERTY_STATE_UNKNOWN:
            case BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING:
                try {
                    BatteryState state = getBatteryStateInternal();
                    if (state != null) {
                        if (id == BATTERY_PROPERTY_PLUGGED_IN
                                && state.hasProperty(BatteryStateFlags.FLAG_PLUGGED_IN)) {
                            return state.isPluggedIn();
                        } else if (id == BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE
                                && state.hasProperty(
                                        BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE)) {
                            return state.isBatteryDefenderActive();
                        } else if (id == BATTERY_PROPERTY_INCOMPATIBLE_CHARGING
                                && state.hasProperty(
                                        BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING)) {
                            return state.isIncompatibleCharging();
                        } else if (id == BATTERY_PROPERTY_POWER_SAVE
                                && state.hasProperty(BatteryStateFlags.FLAG_POWER_SAVE)) {
                            return state.isPowerSaveEnabled();
                        } else if (id == BATTERY_PROPERTY_EXTREME_POWER_SAVE
                                && state.hasProperty(
                                        BatteryStateFlags.FLAG_EXTREME_POWER_SAVE)) {
                            return state.isExtremePowerSaveEnabled();
                        } else if (id == BATTERY_PROPERTY_STATE_UNKNOWN
                                && state.hasProperty(BatteryStateFlags.FLAG_STATE_UNKNOWN)) {
                            return state.isStateUnknown();
                        } else if (id == BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING
                                && state.hasProperty(
                                        BatteryStateFlags.FLAG_SHOW_BATTERY_PERCENT_SETTING)) {
                            return state.isShowBatteryPercentSettingEnabled();
                        }
                    }
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
                break;
            default:
                break;
        }

        if (mBatteryPropertiesRegistrar == null) {
            return false;
        }

        try {
            BatteryProperty prop = new BatteryProperty();
            if (mBatteryPropertiesRegistrar.getProperty(id, prop) == 0) {
                return prop.getBoolean();
            }
            return false;
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Return the value of a battery property of integer type.
     *
     * @param id identifier of the requested property
     *
     * @return the property value. If the property is not supported or there is any other error,
     *    return (a) 0 if {@code targetSdkVersion < VERSION_CODES.P} or (b) Integer.MIN_VALUE
     *    if {@code targetSdkVersion >= VERSION_CODES.P}.
     */
    @SuppressLint("RequiresSystemPermission") // Existing API, do not enforce permission
    public int getIntProperty(int id) {
        long value = queryProperty(id);
        if (value == Long.MIN_VALUE && mContext != null
                && mContext.getApplicationInfo().targetSdkVersion
                    >= android.os.Build.VERSION_CODES.P) {
            return Integer.MIN_VALUE;
        }

        return (int) value;
    }

    /**
     * Return the value of a battery property of long type If the
     * platform does not provide the property queried, this value will
     * be Long.MIN_VALUE.
     *
     * @param id identifier of the requested property
     *
     * @return the property value, or Long.MIN_VALUE if not supported.
     */
    @SuppressLint("RequiresSystemPermission") // Existing API, do not enforce permission
    public long getLongProperty(int id) {
        return queryProperty(id);
    }

    /**
     * Return the value of a battery property of String type. If the
     * platform does not provide the property queried, this value will
     * be null.
     *
     * @param id identifier of the requested property.
     *
     * @return the property value, or null if not supported.
     */
    @Nullable
    @SuppressLint("RequiresSystemPermission") // Existing API, do not enforce permission
    @FlaggedApi(FLAG_BATTERY_PART_STATUS_API)
    public String getStringProperty(int id) {
        return queryStringProperty(id);
    }

    /**
     * Return the value of a battery property of boolean type.
     *
     * @param id identifier of the requested property.
     *
     * @return the property value, or {@code false} if not supported or on other error.
     */
    @RequiresPermission(permission.BATTERY_STATS)
    @Hide
    public boolean getBooleanProperty(int id) {
        return queryBooleanProperty(id);
    }

    /**
     * Return true if the plugType given is wired
     * @param plugType {@link #BATTERY_PLUGGED_AC}, {@link #BATTERY_PLUGGED_USB},
     *        or {@link #BATTERY_PLUGGED_WIRELESS}
     *
     * @return true if plugType is wired
     */
    @Hide
    public static boolean isPlugWired(int plugType) {
        return plugType == BATTERY_PLUGGED_USB || plugType == BATTERY_PLUGGED_AC;
    }

    /**
     * Compute an approximation for how much time (in milliseconds) remains until the battery is
     * fully charged. Returns -1 if no time can be computed: either there is not enough current
     * data to make a decision or the battery is currently discharging.
     *
     * @return how much time is left, in milliseconds, until the battery is fully charged or -1 if
     *         the computation fails
     */
    public long computeChargeTimeRemaining() {
        try {
            return mBatteryStats.computeChargeTimeRemaining();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the delay for reporting battery state as charging after device is plugged in.
     * This allows machine-learning or heuristics to delay the reporting and the corresponding
     * broadcast, based on battery level, charging rate, and/or other parameters.
     *
     * @param delayMillis the delay in milliseconds, negative value to reset.
     *
     * @return True if the delay was set successfully.
     *
     * @see ACTION_CHARGING
     */
    @RequiresPermission(permission.POWER_SAVER)
    @SystemApi
    public boolean setChargingStateUpdateDelayMillis(int delayMillis) {
        try {
            return mBatteryStats.setChargingStateUpdateDelayMillis(delayMillis);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Allows listeners to register for battery property changes.
     * Multiple registrations from the same client {@link Executor} will be tracked.
     * Upon registration, the callback will be immediately invoked with the current
     * values of the battery properties that are being registered.
     * @param batteryStateFilter The {@link BatteryStateFilter} acting as a filter for the
     *                           properties the receivers are interested in.
     * @param executor Allows the client to specify the thread upon which the callbacks
     *                 will be invoked.
     * @param batteryStateChangedCallback The implementation of the
     *                                    {@link BatteryStateChangedCallback} to receive
     *                                    the updated properties.
     * @throws UnsupportedOperationException if this operation is not supported.
     * @throws NullPointerException if an argument is null.
     */
    @Hide
    public void registerBatteryStateChangedCallback(
            @NonNull BatteryStateFilter batteryStateFilter,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull BatteryStateChangedCallback batteryStateChangedCallback) {
        Objects.requireNonNull(batteryStateFilter, "batteryStateFilter cannot be null");
        Objects.requireNonNull(executor, "executor cannot be null");
        Objects.requireNonNull(batteryStateChangedCallback,
                "batteryStateChangedCallback cannot be null");
        throw new UnsupportedOperationException("Not implemented");
    }

    /**
     * Allows the listeners of battery property changes to un-register.
     * @param batteryStateChangedCallback The {@link BatteryStateChangedCallback} object which
     *                                    needs to be unregistered with the manager.
     * @throws UnsupportedOperationException if this operation is not supported.
     * @throws IllegalArgumentException if de-registration fails.
     * @throws NullPointerException if an argument is null.
     */
    @Hide
    public void unregisterBatteryStateChangedCallback(
            @NonNull BatteryStateChangedCallback batteryStateChangedCallback) {
        Objects.requireNonNull(batteryStateChangedCallback,
                "batteryStateChangedCallback cannot be null");
        throw new UnsupportedOperationException("Not implemented");
    }
}
