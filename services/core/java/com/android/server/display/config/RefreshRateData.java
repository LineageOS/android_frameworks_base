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

package com.android.server.display.config;

import android.annotation.Nullable;
import android.content.res.Resources;
import android.hardware.display.DisplayManagerInternal.RefreshRateLimitation;
import android.text.TextUtils;
import android.view.FrameRateVelocityPoint;
import android.view.SurfaceControl.RefreshRateRange;
import android.view.SurfaceControl.WorkDuration;

import com.android.internal.R;
import com.android.server.display.feature.flags.Flags;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * RefreshRates configuration for display
 * <pre>
 * {@code
 *  <displayConfiguration>
 *   ...
 *   <refreshRateConfigs>
 *      <defaultRefreshRate>120</defaultRefreshRate>
 *      <defaultPeakRefreshRate">75</defaultPeakRefreshRate>
 *      <refreshRateZoneProfiles>
 *          <refreshRateZone id="zone1">
 *              <refreshRateRange>
 *                  <minimum>60</minimum>
 *                  <maximum>60</maximum>
 *              </refreshRateRange>
 *          </refreshRateZone>
 *          <refreshRateZone id="zone2">
 *               <refreshRateRange>
 *                   <minimum>30</minimum>
 *                   <maximum>30</maximum>
 *               </refreshRateRange>
 *           </refreshRateZone>
 *      </refreshRateZoneProfiles>
 *
 *      <defaultRefreshRateInHbmHdr>90</defaultRefreshRateInHbmHdr>
 *      <defaultRefreshRateInHbmSunlight>60</defaultRefreshRateInHbmSunlight>
 *      <defaultWorkDurations>
 *          <lateWorkDuration>10500000</lateWorkDuration>
 *          <earlyWorkDuration>16600000</earlyWorkDuration>
 *          <appWorkDuration>16600000</appWorkDuration>
 *      </defaultWorkDurations>
 *
 *      <lowerBlockingZoneConfigs>
 *          <!-- optional supportedModes for lowerBlockingZoneConfigs -->
 *          <supportedModes>
 *              <point>
 *                  <first>30</first>   <!-- refreshRate -->
 *                  <second>30</second> <!-- vsyncRate -->
 *              </point>
 *          </supportedModes>
 *          <defaultRefreshRate>60</defaultRefreshRate>
 *          <refreshRateThermalThrottlingId>block_rr_thermal_low</refreshRateThermalThrottlingId>
 *          <blockingZoneThreshold>
 *              <displayBrightnessPoint>
 *                  <lux>0</lux>
 *                  <nits>2.0</nits>
 *              </displayBrightnessPoint>
 *              <displayBrightnessPoint>
 *                  <lux>10</lux>
 *                  <nits>5.0</nits>
 *              </displayBrightnessPoint>
 *          </blockingZoneThreshold>
 *      </lowerBlockingZoneConfigs>
 *      <higherBlockingZoneConfigs>
 *          <!-- supportedModes is NOT supported for higherBlockingZoneConfigs -->
 *          <defaultRefreshRate>120</defaultRefreshRate>
 *          <refreshRateThermalThrottlingId>block_rr_thermal_high</refreshRateThermalThrottlingId>
 *          <blockingZoneThreshold>
 *              <displayBrightnessPoint>
 *                  <lux>800</lux>
 *                  <nits>400.0</nits>
 *              </displayBrightnessPoint>
 *              <displayBrightnessPoint>
 *                  <lux>1200</lux>
 *                  <nits>500.0</nits>
 *              </displayBrightnessPoint>
 *          </blockingZoneThreshold>
 *      </higherBlockingZoneConfigs>
 *      <lowPowerSupportedModes>
 *          <point>
 *              <first>60</first>   <!-- refreshRate -->
 *              <second>60</second> <!-- vsyncRate -->
 *          </point>
 *          <point>
 *              <first>30</first>   <!-- refreshRate -->
 *              <second>30</second> <!-- vsyncRate -->
 *          </point>
 *      </lowPowerSupportedModes>
 *      <lowPowerWorkDurations>
 *          <lateWorkDuration>10500000</lateWorkDuration>
 *          <earlyWorkDuration>16600000</earlyWorkDuration>
 *          <appWorkDuration>16600000</appWorkDuration>
 *      </lowPowerWorkDurations>
 *    </refreshRateConfigs>
 *  </displayConfiguration>
 * }
 * </pre>
 *
 * @param defaultData Default refresh rate configurations for standard display states.
 * @param lowPowerData Low power mode configurations (supported modes and work durations).
 * @param lowerBlockingZoneData Lower blocking zone configuration to prevent flicker at
 *                              lower brightness levels.
 * @param higherBlockingZoneData Higher blocking zone configuration to prevent flicker
 *                               at higher brightness levels.
 * @param idleScreenTimeoutData Idle screen refresh rate timeout thresholds.
 * @param arrData Adaptive Refresh Rate (ARR) configurations.
 * @param profilesData Refresh rate profiles, currently only for concurrent mode profile
 *                     controlled by Layout.
 * @param limitationsData Refresh rate limitations (e.g. for High Brightness Mode).
 */
public record RefreshRateData(
        DefaultData defaultData,
        LowPowerData lowPowerData,
        BlockingZoneData lowerBlockingZoneData,
        BlockingZoneData higherBlockingZoneData,
        IdleScreenTimeoutData idleScreenTimeoutData,
        AdaptiveRefreshRateData arrData,
        RefreshRateProfileData profilesData,
        RefreshRateLimitationData limitationsData
) {

    /**
     * Loads the {@link RefreshRateData} from the provided display device configuration,
     * falling back to device resources if the configuration is unavailable or incomplete.
     *
     * @param config The parsed display device configuration, or {@code null}.
     * @param resources The device resources to use as a fallback, or {@code null}.
     * @param nitsToSystemBrightness The function to convert nits to system brightness.
     * @param isGlobalFallback Whether to fall back to global resources for blocking zones.
     * @param refreshRateLimit The HBM refresh rate limit, or {@code null}.
     * @return The populated {@link RefreshRateData} instance.
     */
    public static RefreshRateData load(
            @Nullable DisplayConfiguration config,
            @Nullable Resources resources,
            Function<Float, Float> nitsToSystemBrightness,
            boolean isGlobalFallback,
            @Nullable RefreshRateRange refreshRateLimit) {
        RefreshRateConfigs refreshRateConfigs = config == null ? null : config.getRefreshRate();
        return new RefreshRateData(
                DefaultData.load(refreshRateConfigs, resources),
                LowPowerData.load(refreshRateConfigs, resources),
                BlockingZoneData.loadLower(refreshRateConfigs, resources, nitsToSystemBrightness,
                        isGlobalFallback),
                BlockingZoneData.loadHigher(refreshRateConfigs, resources, nitsToSystemBrightness,
                        isGlobalFallback),
                IdleScreenTimeoutData.load(config),
                AdaptiveRefreshRateData.load(config),
                RefreshRateProfileData.load(refreshRateConfigs),
                RefreshRateLimitationData.load(refreshRateLimit)
        );
    }

    /**
     *
     * @param refreshRate
     * The default refresh rate for a given device. This value sets the higher default
     * refresh rate. If the hardware composer on the device supports display modes with
     * a higher refresh rate than the default value specified here, the framework may use those
     * higher refresh rate modes if an app chooses one by setting preferredDisplayModeId or calling
     * setFrameRate(). We have historically allowed fallback to mDefaultPeakRefreshRate if
     * defaultRefreshRate is set to 0, but this is not supported anymore.
     * @param peakRefreshRate
     * The default peak refresh rate for a given device. This value prevents the framework from
     * using higher refresh rates, even if display modes with higher refresh rates are available
     * from hardware composer. Only has an effect if the value is non-zero.
     * @param refreshRateInHbmHdr
     * Default refresh rate while the device has high brightness mode enabled for HDR.
     * @param refreshRateInHbmSunlight
     * Default refresh rate while the device has high brightness mode enabled for Sunlight.
     * @param workDurations
     * Default work durations in nanoseconds.
     */
    public record DefaultData(
            int refreshRate,
            int peakRefreshRate,
            int refreshRateInHbmHdr,
            int refreshRateInHbmSunlight,
            WorkDuration workDurations
    ) {
        public static final int DEFAULT_REFRESH_RATE = 60;
        public static final int DEFAULT_PEAK_REFRESH_RATE = 0;
        public static final int DEFAULT_REFRESH_RATE_IN_HBM = 0;
        private static DefaultData load(
                @Nullable RefreshRateConfigs refreshRateConfigs, @Nullable Resources resources) {
            int refreshRate = loadRefreshRate(refreshRateConfigs, resources);
            int peakRefreshRate = loadPeakRefreshRate(refreshRateConfigs, resources);
            int refreshRateInHbmHdr = loadRefreshRateInHbm(
                    refreshRateConfigs, resources);
            int refreshRateInHbmSunlight = loadRefreshRateInHbmSunlight(
                    refreshRateConfigs, resources);

            WorkDuration workDurations = refreshRateConfigs == null ? null
                    : WorkDurationsConfigLoader.loadDefaultWorkDurations(refreshRateConfigs);

            if (Flags.enableGlobalDefaultWorkDurations() && workDurations == null
                    && resources != null) {
                int lateWorkDuration = resources.getInteger(
                        R.integer.config_globalDefaultLateWorkDuration);
                int earlyWorkDuration = resources.getInteger(
                        R.integer.config_globalDefaultEarlyWorkDuration);
                int appWorkDuration = resources.getInteger(
                        R.integer.config_globalDefaultAppWorkDuration);
                if (lateWorkDuration != -1 && earlyWorkDuration != -1 && appWorkDuration != -1) {
                    workDurations = new WorkDuration(
                            lateWorkDuration, earlyWorkDuration, appWorkDuration);
                }
            }
            return new DefaultData(refreshRate, peakRefreshRate,
                    refreshRateInHbmHdr, refreshRateInHbmSunlight,
                    workDurations);
        }

        private static int loadRefreshRate(
                @Nullable RefreshRateConfigs refreshRateConfigs, @Nullable Resources resources) {
            if (refreshRateConfigs != null && refreshRateConfigs.getDefaultRefreshRate() != null) {
                return refreshRateConfigs.getDefaultRefreshRate().intValue();
            } else if (resources != null) {
                return resources.getInteger(R.integer.config_defaultRefreshRate);
            }
            return DEFAULT_REFRESH_RATE;
        }

        private static int loadPeakRefreshRate(
                @Nullable RefreshRateConfigs refreshRateConfigs, @Nullable Resources resources) {
            if (refreshRateConfigs != null
                    && refreshRateConfigs.getDefaultPeakRefreshRate() != null) {
                return refreshRateConfigs.getDefaultPeakRefreshRate().intValue();
            } else if (resources != null) {
                return resources.getInteger(R.integer.config_defaultPeakRefreshRate);
            }
            return DEFAULT_PEAK_REFRESH_RATE;
        }

        private static int loadRefreshRateInHbm(
                @Nullable RefreshRateConfigs refreshRateConfigs, @Nullable Resources resources) {
            if (refreshRateConfigs != null
                    && refreshRateConfigs.getDefaultRefreshRateInHbmHdr() != null) {
                return refreshRateConfigs.getDefaultRefreshRateInHbmHdr().intValue();
            } else if (resources != null) {
                return resources.getInteger(R.integer.config_defaultRefreshRateInHbmHdr);
            }
            return DEFAULT_REFRESH_RATE_IN_HBM;
        }

        private static int loadRefreshRateInHbmSunlight(
                @Nullable RefreshRateConfigs refreshRateConfigs, @Nullable Resources resources) {
            if (refreshRateConfigs != null
                    && refreshRateConfigs.getDefaultRefreshRateInHbmSunlight() != null) {
                return refreshRateConfigs.getDefaultRefreshRateInHbmSunlight().intValue();
            } else if (resources != null) {
                return resources.getInteger(R.integer.config_defaultRefreshRateInHbmSunlight);
            }
            return DEFAULT_REFRESH_RATE_IN_HBM;
        }
    }

    /**
     * Low power mode refresh rate configurations.
     *
     * @param supportedModes Supported display modes in low power mode.
     * @param workDurations Low power work durations in nanoseconds.
     */
    public record LowPowerData(
            List<SupportedModeData> supportedModes,
            WorkDuration workDurations
    ) {
        private static LowPowerData load(
                @Nullable RefreshRateConfigs refreshRateConfigs, @Nullable Resources resources) {
            NonNegativeFloatToFloatMap lowPowerModes =
                    refreshRateConfigs == null
                            ? null : refreshRateConfigs.getLowPowerSupportedModes();
            List<SupportedModeData> supportedModes = SupportedModeData.load(lowPowerModes);
            WorkDuration workDurations = refreshRateConfigs == null ? null
                    : WorkDurationsConfigLoader.loadLowPowerWorkDurations(refreshRateConfigs);
            return new LowPowerData(supportedModes, workDurations);
        }
    }

    /**
     * @param supportedModes Optional list of supported refresh rate and vsync pairs for the
     *                       blocking zone.
     *
     * @param defaultRefreshRate Default refresh rate in the high/low zone defined by brightness
     *                           and ambient thresholds. If non-positive, then the refresh rate
     *                           is unchanged even if thresholds are configured.
     *
     * @param displayBrightnessThresholds An array of display brightness thresholds. This, in
     *                                    combination with ambient brightness thresholds help define
     *                                    buckets in which the refresh rate switching is not
     *                                    allowed.
     *                                    <p>
     *                                    The display uses different gamma curves for different
     *                                    refresh rates. It's hard for panel vendors to tune the
     *                                    curves to have exact same brightness for different refresh
     *                                    rate. So brightness flickers could be observed at switch
     *                                    time. The issue is worse at the gamma lower end. In
     *                                    addition, human eyes are more sensitive to the flicker at
     *                                    darker environment. To prevent flicker, we only support
     *                                    higher refresh rates if the display brightness is above a
     *                                    threshold. For example, no higher refresh rate if
     *                                    display brightness <= disp0 && ambient brightness <= amb0
     *                                    || display brightness <= disp1
     *                                    && ambient brightness <= amb1.
     *                                    <p>
     *                                    A negative threshold value means that only the lux
     *                                    threshold is applied.
     *
     * @param ambientBrightnessThresholds An array of ambient brightness thresholds. This, in
     *                                    combination with display brightness thresholds help define
     *                                    buckets in which the refresh rate switching is not
     *                                    allowed.
     *                                    <p>
     *                                    Brightness thresholds are paired with lux thresholds -
     *                                    they both have to be met.
     *                                    <p>
     *                                    A negative threshold value means that only the display
     *                                    brightness threshold is applied.
     *
     * @param thermalMapId Thermal throttling map ID used to retrieve the thermal refresh rate
     *                     throttling data from
     *                     {@link com.android.server.display.DisplayDeviceConfig}.
     */
    public record BlockingZoneData(
            List<SupportedModeData> supportedModes,
            int defaultRefreshRate,
            float[] displayBrightnessThresholds,
            float[] ambientBrightnessThresholds,
            @Nullable String thermalMapId
    ) {
        public static final int DEFAULT_LOW_REFRESH_RATE = 60;
        public static final int DEFAULT_HIGH_REFRESH_RATE = 0;

        private static BlockingZoneData loadLower(
                @Nullable RefreshRateConfigs refreshRateConfigs,
                @Nullable Resources resources,
                Function<Float, Float> nitsToSystemBrightness,
                boolean isGlobalFallback) {
            BlockingZoneConfig lowerZoneConfig = refreshRateConfigs == null ? null
                    : refreshRateConfigs.getLowerBlockingZoneConfigs();

            List<SupportedModeData> supportedModes = SupportedModeData.load(
                    lowerZoneConfig == null ? null : lowerZoneConfig.getSupportedModes());

            return load(lowerZoneConfig, supportedModes, true, resources,
                    nitsToSystemBrightness, isGlobalFallback);
        }

        private static BlockingZoneData loadHigher(
                @Nullable RefreshRateConfigs refreshRateConfigs,
                @Nullable Resources resources,
                Function<Float, Float> nitsToSystemBrightness,
                boolean isGlobalFallback) {
            BlockingZoneConfig higherZoneConfig = refreshRateConfigs == null ? null
                    : refreshRateConfigs.getHigherBlockingZoneConfigs();
            // Higher blocking zone does not support modes
            List<SupportedModeData> supportedModes = java.util.Collections.emptyList();

            return load(higherZoneConfig, supportedModes, false, resources,
                    nitsToSystemBrightness, isGlobalFallback);
        }

        private static BlockingZoneData load(
                @Nullable BlockingZoneConfig config,
                List<SupportedModeData> supportedModes,
                boolean isLower,
                @Nullable Resources resources,
                Function<Float, Float> nitsToSystemBrightness,
                boolean isGlobalFallback) {
            int defaultRR;
            if (config != null && config.getDefaultRefreshRate() != null) {
                defaultRR = config.getDefaultRefreshRate().intValue();
            } else if (resources != null) {
                defaultRR = resources.getInteger(isLower
                        ? R.integer.config_defaultRefreshRateInZone
                        : R.integer.config_fixedRefreshRateInHighZone);
            } else {
                defaultRR = isLower ? DEFAULT_LOW_REFRESH_RATE : DEFAULT_HIGH_REFRESH_RATE;
            }

            float[] displayThresholds = new float[0];
            float[] ambientThresholds = new float[0];
            String thermalMapId = null;

            if (config != null) {
                thermalMapId = config.getRefreshRateThermalThrottlingId();
            }

            if (config != null && config.getBlockingZoneThreshold() != null) {
                List<DisplayBrightnessPoint> points =
                        config.getBlockingZoneThreshold().getDisplayBrightnessPoint();
                if (points != null) {
                    int size = points.size();
                    displayThresholds = new float[size];
                    ambientThresholds = new float[size];
                    for (int i = 0; i < size; i++) {
                        float thresholdNits = points.get(i).getNits().floatValue();
                        if (thresholdNits < 0) {
                            // A negative value means that there's no threshold
                            displayThresholds[i] = thresholdNits;
                        } else {
                            displayThresholds[i] = nitsToSystemBrightness.apply(thresholdNits);
                        }
                        ambientThresholds[i] = points.get(i).getLux().floatValue();
                    }
                }
            } else if (isGlobalFallback && resources != null) {
                int[] displayInt = resources.getIntArray(isLower
                        ? R.array.config_brightnessThresholdsOfPeakRefreshRate
                        : R.array.config_highDisplayBrightnessThresholdsOfFixedRefreshRate);
                int[] ambientInt = resources.getIntArray(isLower
                        ? R.array.config_ambientThresholdsOfPeakRefreshRate
                        : R.array.config_highAmbientBrightnessThresholdsOfFixedRefreshRate);

                if (displayInt == null || ambientInt == null
                        || displayInt.length != ambientInt.length) {
                    throw new RuntimeException("display threshold array and ambient "
                            + "threshold array have different length, or one of them is null");
                }

                displayThresholds = com.android.server.display.utils.DeviceConfigParsingUtils
                        .displayBrightnessThresholdsIntToFloat(displayInt);
                ambientThresholds = com.android.server.display.utils.DeviceConfigParsingUtils
                        .ambientBrightnessThresholdsIntToFloat(ambientInt);
            }

            return new BlockingZoneData(supportedModes, defaultRR, displayThresholds,
                    ambientThresholds, thermalMapId);
        }
    }

    /**
     * Idle screen refresh rate timeout configurations.
     *
     * @param thresholds List of idle screen refresh rate timeout (in ms) configuration points in
     * ascending order of lux. For each entry, the lux value represents the lower bound of the lux
     * range, and the value of the lux in the next point (INF if not present) represents the upper
     * bound for the corresponding timeout (in ms).
     */
    public record IdleScreenTimeoutData(
            List<IdleScreenRefreshRateTimeoutLuxThresholdPoint> thresholds
    ) {
        private static IdleScreenTimeoutData load(@Nullable DisplayConfiguration config) {
            List<IdleScreenRefreshRateTimeoutLuxThresholdPoint> idleTimeouts =
                    Collections.emptyList();
            if (config != null
                    && config.getIdleScreenRefreshRateTimeout() != null
                    && config.getIdleScreenRefreshRateTimeout().getLuxThresholds() != null) {
                idleTimeouts = config
                        .getIdleScreenRefreshRateTimeout().getLuxThresholds().getPoint();
                int previousLux = -1;
                for (IdleScreenRefreshRateTimeoutLuxThresholdPoint point : idleTimeouts) {
                    int newLux = point.getLux().intValue();
                    if (previousLux >= newLux) {
                        throw new RuntimeException("Lux values should be in ascending order in "
                                + "idle screen refresh rate timeout config");
                    }
                    int timeout = point.getTimeout().intValue();
                    if (timeout < 0) {
                        throw new RuntimeException("The timeout value cannot be negative in "
                                + "idle screen refresh rate timeout config");
                    }
                    previousLux = newLux;
                }
            }
            return new IdleScreenTimeoutData(idleTimeouts);
        }
    }

    /**
     * Adaptive Refresh Rate (ARR) configurations.
     *
     * @param enabled
     * True if Adaptive Refresh Rate (ARR) is supported on this device.
     * @param velocityMapping
     * The mapping between frame rate and velocity that can be used to determine the
     * appropriate frame rate based on the content velocity.
     */
    public record AdaptiveRefreshRateData(
            boolean enabled,
            List<FrameRateVelocityPoint> velocityMapping
    ) {
        private static AdaptiveRefreshRateData load(@Nullable DisplayConfiguration config) {
            return new AdaptiveRefreshRateData(
                    config != null && config.getSupportsVrr(),
                    config == null ? Collections.emptyList()
                            : FrameRateVelocityData.load(config)
            );
        }
    }

    /**
     * Refresh rate profiles, currently only for concurrent mode profile and controlled by Layout.
     *
     * @param map Map of profile ID to refresh rate range.
     */
    public record RefreshRateProfileData(
            Map<String, RefreshRateRange> map
    ) {
        /**
         * Gets the refresh rate range for a given profile ID.
         *
         * @param id The ID of the refresh rate profile, or null/empty for the default profile.
         * @return The refresh rate range for the given profile ID, or null if it doesn't exist.
         */
        @Nullable
        public RefreshRateRange getRefreshRange(@Nullable String id) {
            if (TextUtils.isEmpty(id)) {
                return null;
            }
            return map.get(id);
        }

        private static RefreshRateProfileData load(@Nullable RefreshRateConfigs config) {
            Map<String, RefreshRateRange> profiles = new HashMap<>();
            if (config != null && config.getRefreshRateZoneProfiles() != null) {
                for (RefreshRateZone zone :
                        config.getRefreshRateZoneProfiles().getRefreshRateZoneProfile()) {
                    com.android.server.display.config.RefreshRateRange range =
                            zone.getRefreshRateRange();
                    String id = zone.getId() == null ? "" : zone.getId();
                    profiles.put(id, new RefreshRateRange(
                            range.getMinimum().floatValue(), range.getMaximum().floatValue()));
                }
            }
            return new RefreshRateProfileData(profiles);
        }

    }

    /**
     * Refresh rate limitations applied during specific display states (e.g. High Brightness Mode).
     *
     * @param list List of refresh rate limitations.
     */
    public record RefreshRateLimitationData(
            List<RefreshRateLimitation> list
    ) {
        private static RefreshRateLimitationData load(
                @Nullable RefreshRateRange refreshRateLimit) {
            List<RefreshRateLimitation> limitations = new ArrayList<>(2);
            if (refreshRateLimit != null) {
                limitations.add(new RefreshRateLimitation(
                        android.hardware.display.DisplayManagerInternal
                                .REFRESH_RATE_LIMIT_HIGH_BRIGHTNESS_MODE,
                        refreshRateLimit));
            }
            return new RefreshRateLimitationData(limitations);
        }
    }
}
