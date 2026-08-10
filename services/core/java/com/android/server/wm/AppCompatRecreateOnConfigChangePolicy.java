/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.wm;

import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.content.pm.ActivityInfo.CONFIG_ASSETS_PATHS;
import static android.content.pm.ActivityInfo.CONFIG_COLOR_MODE;
import static android.content.pm.ActivityInfo.CONFIG_DENSITY;
import static android.content.pm.ActivityInfo.CONFIG_KEYBOARD;
import static android.content.pm.ActivityInfo.CONFIG_KEYBOARD_HIDDEN;
import static android.content.pm.ActivityInfo.CONFIG_NAVIGATION;
import static android.content.pm.ActivityInfo.CONFIG_RESOURCES_UNUSED;
import static android.content.pm.ActivityInfo.CONFIG_TOUCHSCREEN;
import static android.content.pm.ActivityInfo.CONFIG_UI_MODE;
import static android.content.res.Configuration.UI_MODE_TYPE_MASK;
import static android.os.Build.VERSION_CODES.O;

import static com.android.server.wm.AppCompatUtils.isInDeskUiMode;
import static com.android.window.flags.Flags.enableLessActivityRecreationOnConfigChange;

import android.annotation.NonNull;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.UserHandle;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;

/**
 * Policy to determine whether the activity should be recreated on configuration changes, based on
 * whether they contain resources for that specific configuration.
 */
public class AppCompatRecreateOnConfigChangePolicy {
    private static final String TAG = "AppCompatRecreateOnConfigChangePolicy";

    @NonNull
    final ActivityRecord mActivityRecord;

    @NonNull private final AppCompatOverrides mAppCompatOverrides;

    /**
     * Bitmask to store whether the package has resources for a specific configuration type.
     * If a configuration change occurs that is covered by this mask, recreate the activity.
     */
    private int mRecreateConfigMask;

    /**
     * Indicates whether the configurations of the package resources has been checked.
     */
    private boolean mResourcesChecked;

    AppCompatRecreateOnConfigChangePolicy(
            @NonNull ActivityRecord activityRecord,
            @NonNull AppCompatOverrides appCompatOverrides) {
        mActivityRecord = activityRecord;
        mAppCompatOverrides = appCompatOverrides;
    }

    /**
     * Returns true if the app explicitly opted out of size config changes consolidation via
     * manifest property {@link ActivityInfo#PROPERTY_COMPAT_CONSOLIDATE_SIZE_CONFIG_CHANGES}.
     */
    boolean isConsolidateSizeConfigChangesOptOut() {
        return mAppCompatOverrides.getResizeOverrides().isConsolidateSizeConfigChangesOptOut();
    }

    /**
     * When assessing a configuration change, decide if the changes flags and the new configurations
     * should cause the Activity to relaunch.
     *
     * @param changes the changes due to the given configuration.
     * @param changesConfig the configuration that was used to calculate the given changes via a
     *        call to getConfigurationChanges.
     */
    boolean shouldRelaunchLocked(int changes, Configuration changesConfig) {
        // Bitmask of configuration changes that will be handled by the activity itself. If a
        // configuration change occurs that is covered by this mask, skip relaunching the activity.
        int skipRelaunchConfigMask = mActivityRecord.getHandledConfigChanges();

        if ((skipRelaunchConfigMask & CONFIG_RESOURCES_UNUSED) != 0) {
            // Don't relaunch any activities that claim they do not use resources at all.
            // If they still do, the onConfigurationChanged() callback will get called to
            // let them know anyway.
            return false;
        }

        boolean onlyVrUiModeChanged = onlyVrUiModeChanged(changes, changesConfig);

        // Override for apps targeting pre-O sdks
        // If a device is in VR mode, and we're transitioning into VR ui mode, add ignore ui mode
        // to the config change.
        // For O and later, apps will be required to add configChanges="uimode" to their manifest.
        if (mActivityRecord.info.applicationInfo.targetSdkVersion < O
                && mActivityRecord.requestedVrComponent != null && onlyVrUiModeChanged) {
            skipRelaunchConfigMask |= CONFIG_UI_MODE;
        }

        // Don't restart due to desk mode change if the app does not have desk resources.
        if (mActivityRecord.shouldSkipActivityRelaunchWhenDocking()
                && onlyDeskInUiModeChanged(changesConfig) && !mActivityRecord.hasDeskResources()) {
            skipRelaunchConfigMask |= CONFIG_UI_MODE;
        }

        // Don't restart due to density changes when in picture-in-picture.
        if (mActivityRecord.getWindowingMode() == WINDOWING_MODE_PINNED) {
            skipRelaunchConfigMask |= CONFIG_DENSITY;
        }

        // Some apps relaunch unexpectedly with display move and crash.
        skipRelaunchConfigMask |= mActivityRecord.mAppCompatController.getDisplayCompatPolicy()
                                          .getDisplayCompatModeConfigMask();

        // For CONFIG_ASSETS_PATHS change, check the constraints for the resource overlays which
        // have been added/removed, and figure out if they are going to affect this activity at all.
        // If the activity already handles CONFIG_ASSETS_PATHS changes, then nothing needs to be
        // done.
        // TODO(b/454293961): Explore if display-specific configuration changes can be applied for
        // RROs with constraints, and if so, then remove this temporary solution.
        if ((skipRelaunchConfigMask & CONFIG_ASSETS_PATHS) == 0
                && (changes & CONFIG_ASSETS_PATHS) != 0
                && !mActivityRecord.mAppCompatController.getResourceOverlayPolicy()
                        .doResourceOverlayChangesAffectActivity()) {
            skipRelaunchConfigMask |= CONFIG_ASSETS_PATHS;
        }

        // If the app has resource for a specific config, relaunch the activity.
        skipRelaunchConfigMask &= ~getRecreateConfigMask();

        return (changes & (~skipRelaunchConfigMask)) != 0;
    }

    /**
     * Returns true if the configuration change is solely due to the UI mode switching into or out
     * of UI_MODE_TYPE_VR_HEADSET.
     */
    private boolean onlyVrUiModeChanged(int changes, Configuration lastReportedConfig) {
        final Configuration currentConfig = mActivityRecord.getConfiguration();
        return changes == CONFIG_UI_MODE
                && (AppCompatUtils.isInVrUiMode(currentConfig)
                        != AppCompatUtils.isInVrUiMode(lastReportedConfig));
    }

    /**
     * Returns true if the uiMode configuration changed, and desk mode
     * ({@link android.content.res.Configuration#UI_MODE_TYPE_DESK}) was the only change to uiMode.
     */
    private boolean onlyDeskInUiModeChanged(Configuration lastReportedConfig) {
        final Configuration currentConfig = mActivityRecord.getConfiguration();

        boolean deskModeChanged =
                isInDeskUiMode(currentConfig) != isInDeskUiMode(lastReportedConfig);
        // UI mode contains fields other than the UI mode type, so determine if any other fields
        // changed.
        boolean uiModeOtherFieldsChanged = (currentConfig.uiMode & ~UI_MODE_TYPE_MASK)
                != (lastReportedConfig.uiMode & ~UI_MODE_TYPE_MASK);

        return deskModeChanged && !uiModeOtherFieldsChanged;
    }

    /**
     * Check whether the package has resources for each specific type of configuration.
     *
     * @return A bit mask of configuration change kinds that should cause the activity to be
     * recreated by the system to ensure the activity uses the correct resources.
     **/
    @VisibleForTesting
    int getRecreateConfigMask() {
        if (!enableLessActivityRecreationOnConfigChange()) {
            return 0;
        }

        if (!mActivityRecord.info.isChangeEnabled(
                ActivityInfo.SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)) {
            return 0;
        }

        if (mResourcesChecked) {
            return mRecreateConfigMask;
        }

        checkConfigResources();
        return mRecreateConfigMask;
    }

    /**
     * Check whether the package has resources for {@link CONFIG_KEYBOARD},
     * {@link CONFIG_KEYBOARD_HIDDEN}, {@link CONFIG_NAVIGATION}, {@link CONFIG_TOUCHSCREEN} and
     * {@link CONFIG_COLOR_MODE}.
     */
    private void checkConfigResources() {
        mResourcesChecked = true;

        Resources packageResources = null;
        try {
            packageResources = mActivityRecord.mAtmService.mContext
                    .createPackageContextAsUser(mActivityRecord.packageName,
                            /*flags=*/ 0, UserHandle.of(mActivityRecord.mUserId)).getResources();
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, "Failed to find the package: " + mActivityRecord.packageName, e);
        }

        if (packageResources == null) {
            return;
        }

        final Configuration[] configs = packageResources.getResourceConfigurations();

        if (configs == null) {
            return;
        }

        for (Configuration config : configs) {
            if (config.keyboard != Configuration.KEYBOARD_UNDEFINED) {
                mRecreateConfigMask |= CONFIG_KEYBOARD;
            }
            if (config.keyboardHidden != Configuration.KEYBOARDHIDDEN_UNDEFINED) {
                mRecreateConfigMask |= CONFIG_KEYBOARD_HIDDEN;
            }
            if (config.navigation != Configuration.NAVIGATION_UNDEFINED) {
                mRecreateConfigMask |= CONFIG_NAVIGATION;
            }
            if (config.touchscreen != Configuration.TOUCHSCREEN_UNDEFINED) {
                mRecreateConfigMask |= CONFIG_TOUCHSCREEN;
            }
            if (config.colorMode != Configuration.COLOR_MODE_UNDEFINED) {
                mRecreateConfigMask |= CONFIG_COLOR_MODE;
            }
        }
    }

    void dump(@NonNull PrintWriter pw, @NonNull String prefix) {
        if (mResourcesChecked) {
            pw.println(prefix +  "mRecreateConfigMask=" + mRecreateConfigMask);
        }
    }
}
