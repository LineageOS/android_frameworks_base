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
import android.view.SurfaceControl.WorkDuration;

import com.android.internal.R;
import com.android.server.display.feature.flags.Flags;

import java.util.List;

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
 */
public record RefreshRateData(
        DefaultData defaults,
        LowPowerData lowPower,
        BlockingZoneData lowerBlockingZone
) {

    /**
     * Loads the {@link RefreshRateData} from the provided display device configuration,
     * falling back to device resources if the configuration is unavailable or incomplete.
     *
     * @param config The parsed display device configuration, or {@code null}.
     * @param resources The device resources to use as a fallback, or {@code null}.
     * @return The populated {@link RefreshRateData} instance.
     */
    public static RefreshRateData load(
            @Nullable DisplayConfiguration config, @Nullable Resources resources) {
        RefreshRateConfigs refreshRateConfigs = config == null ? null : config.getRefreshRate();
        return new RefreshRateData(
                DefaultData.load(refreshRateConfigs, resources),
                LowPowerData.load(refreshRateConfigs, resources),
                BlockingZoneData.loadLower(refreshRateConfigs, resources)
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
        private static final int DEFAULT_REFRESH_RATE = 60;
        private static final int DEFAULT_PEAK_REFRESH_RATE = 0;
        private static final int DEFAULT_REFRESH_RATE_IN_HBM = 0;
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

    public record BlockingZoneData(
            List<SupportedModeData> supportedModes
    ) {
        private static BlockingZoneData loadLower(
                @Nullable RefreshRateConfigs refreshRateConfigs, @Nullable Resources resources) {
            BlockingZoneConfig lowerZoneConfig = refreshRateConfigs == null ? null
                    : refreshRateConfigs.getLowerBlockingZoneConfigs();
            NonNegativeFloatToFloatMap lowerZoneModes =
                    lowerZoneConfig == null ? null : lowerZoneConfig.getSupportedModes();
            return new BlockingZoneData(SupportedModeData.load(lowerZoneModes));
        }
    }
}
