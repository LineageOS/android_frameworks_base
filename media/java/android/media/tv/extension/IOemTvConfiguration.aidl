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

package android.media.tv.extension;

/**
 * Interface for querying OEM-specific TV configurations.
 *
 * <p>OEM should implement this interface to provide OEM-specific TV configurations
 * as a service that shall be started at boot. Client App should bind to this service
 * by querying the intent instead of accessing through
 * {@link android.media.tv.TvInputManager#getExtensionInterfaces}
 * @hide
 */
interface IOemTvConfiguration {
    /**
     * Controls whether the HbbTV (Hybrid Broadcast Broadband TV) feature is enabled.
     */
    const String FEATURE_HBBTV = "hbbtv";

    /**
     * Controls whether the time-shifting feature (pause and rewind live TV) is enabled.
     */
    const String FEATURE_TIMESHIFT = "timeshift";

    /**
     * Controls whether the teletext enable column is present/enabled in TV settings.
     */
    const String FEATURE_TELETEXT_ENABLE_COLUMN = "teletext_enable_column";

    /**
     * Controls whether Common Interface (CI / CI+) for conditional access modules is enabled.
     */
    const String FEATURE_CI = "ci";

    /**
     * Controls whether the Personal Video Recorder (PVR) feature is enabled.
     */
    const String FEATURE_PVR = "pvr";

    /**
     * Controls whether Blue Mute (displaying a colored screen when signal is missing)
     * is enabled.
     */
    const String FEATURE_BLUE_MUTE = "blue_mute";

    /**
     * Controls whether the virtual keyboard / remote control unit (RCU) feature is enabled.
     * When true, Live TV provides an option to open the virtual keyboard.
     * When false, the virtual keyboard feature is disabled.
     */
    const String FEATURE_VIRTUAL_RCU = "virtual_rcu";

    /**
     * Controls whether Over-Air Download (OAD) for broadcast software updates is enabled.
     */
    const String FEATURE_OAD = "oad";

    /**
     * Controls whether PVR is a paid feature requiring user payment activation.
     * When true, Live TV prompts for payment managed by the OEM activity before running PVR.
     * When false, PVR is free of charge and runs immediately upon launch.
     */
    const String FEATURE_PVR_ACTIVE_ENABLE = "pvr_active_enable";

    /**
     * Class name of the OEM activity launched by Live TV for PVR payment or activation.
     * Used in the Intent component specification to trigger the OEM activity.
     */
    const String FEATURE_PVR_ACTIVE_CLASS = "pvr_active_class";

    /**
     * Package or component name of the OEM activity launched by Live TV for PVR activation.
     * Used in the Intent component specification to trigger the OEM activity.
     */
    const String FEATURE_PVR_ACTIVE_ACTIVITY = "pvr_active_activity";

    /**
     * Controls whether the Ginga interactive TV middleware feature is enabled.
     */
    const String FEATURE_GINGA = "ginga";

    /**
     * Controls whether the app attempts direct tuning to analog channels using
     * platform-specific APIs.
     */
    const String FEATURE_ATV_SCAN = "atv_scan";

    /**
     * Check if a specific feature is enabled by the OEM configuration.
     * @param featureId The ID of the feature to check.
     * @return true if enabled, false otherwise.
     */
    boolean isFeatureEnabled(in String featureId);
    /**
     * Get a string configuration value.
     * @param configId The ID of the configuration to get.
     * @return The configuration value, or null if not found.
     */
    String getStringConfig(in String configId);
}
