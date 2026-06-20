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

package com.android.internal.policy;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_DREAM;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_ASSISTANT;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.os.UserHandle.USER_SYSTEM;
import static android.os.UserManager.isHeadlessSystemUserMode;
import static android.view.WindowManager.PROPERTY_PREFER_FULLSCREEN_IN_NEW_TASK;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.app.AppCompatTaskInfo;
import android.app.TaskInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;

import com.android.internal.R;
import com.android.window.flags.Flags;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

public class DesktopModeCompatPolicy {
    @NonNull
    private final Context mContext;
    @NonNull
    private final String mSystemUiPackage;
    @NonNull
    private final List<String> mConfigExemptPackages;
    @NonNull
    private final List<String> mConfigTransparentExemptionIgnoreList;
    private final Map<String, Boolean> mPackageInfoCache = new HashMap<>();
    private PackageManager mPackageManager = null;
    @NonNull private final List<String> mConfigHomeFreeformActivities;
    @NonNull private final List<String> mConfigLaunchInFullscreenPackages;

    public Supplier<String> mDefaultHomePackageSupplier;

    public DesktopModeCompatPolicy(@NonNull Context context) {
        mContext = context;
        mSystemUiPackage = context.getResources().getString(R.string.config_systemUi);
        mConfigExemptPackages = Arrays.asList(context.getResources().getStringArray(
                R.array.config_desktopExemptPackages));
        mConfigTransparentExemptionIgnoreList = Arrays.asList(context.getResources().getStringArray(
                R.array.config_desktopTransparentExemptionIgnoreList));
        mConfigHomeFreeformActivities =
                Arrays.asList(
                        context.getResources()
                                .getStringArray(
                                        R.array.config_desktopHomePackageFreeformActivities));
        mConfigLaunchInFullscreenPackages =
                Arrays.asList(context.getResources().getStringArray(
                        R.array.config_desktopLaunchInFullscreenPackages));
    }

    public void setDefaultHomePackageSupplier(
            @NonNull Supplier<String> defaultHomePackageSupplier) {
        mDefaultHomePackageSupplier = defaultHomePackageSupplier;
    }

    @NonNull
    private PackageManager getPackageManager() {
        if (mPackageManager != null) {
            return mPackageManager;
        }

        mPackageManager = mContext.getPackageManager();
        return mPackageManager;
    }

    @Nullable
    public String getDefaultHomePackage(int userId) {
        if (mDefaultHomePackageSupplier != null) {
            return mDefaultHomePackageSupplier.get();
        }
        final ResolveInfo homeActivityInfo = getPackageManager().resolveActivityAsUser(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0, userId);
        if (homeActivityInfo == null) return null;
        return homeActivityInfo.activityInfo.packageName;
    }

    /**
     * @see #isTopActivityExemptFromDesktopWindowing(WindowingExemptionsInfo)
     */
    public boolean isTopActivityExemptFromDesktopWindowing(@NonNull TaskInfo task) {
        return isTopActivityExemptFromDesktopWindowing(WindowingExemptionsInfo.fromTaskInfo(task));
    }

    /**
     * If the top activity should be exempt from desktop windowing and forced back to fullscreen.
     * Currently includes all system ui, default home and transparent stack activities with the
     * relevant permission or signature. However if the top activity is not being displayed,
     * regardless of its configuration, we will not exempt it as to remain in the desktop windowing
     * environment.
     */
    public boolean isTopActivityExemptFromDesktopWindowing(@NonNull WindowingExemptionsInfo info) {
        if (isHeadlessSystemUserMode() && info.getUserId() == USER_SYSTEM) {
            // An activity for system user in HSUM should not activate desktop windowing.
            return true;
        }
        final String packageName = info.getBaseActivity() != null
                ? info.getBaseActivity().getPackageName() : null;
        final String className = info.getBaseActivity() != null
                ? info.getBaseActivity().getClassName() : null;
        if (packageName == null) {
            return false;
        }
        // If activity is not being displayed, window mode change has no visual affect so leave
        // unchanged.
        if (info.isTopActivityNoDisplay()) {
            return false;
        }
        // Dream and assistant activities should be fullscreen and thus should be forced out of
        // desktop.
        if (info.getTopActivityType() == ACTIVITY_TYPE_DREAM
                || info.getTopActivityType() == ACTIVITY_TYPE_ASSISTANT) {
            return true;
        }
        // If activity belongs to package exempt via device config, force out of desktop.
        if (isPackageExemptViaConfig(packageName) && !info.isActivityStackTransparent()) {
            return true;
        }
        // If activity belongs to system ui package, safe to force out of desktop.
        if (isSystemUiTask(packageName)) {
            return true;
        }
        // If activity belongs to default home package, safe to force out of desktop.
        if (isPartOfDefaultHomePackageOrNoHomeAvailable(packageName, info.getUserId(), className)) {
            return true;
        }
        // If transparent task qualifies, force out of desktop.
        return isTransparentTaskExempt(info, packageName);
    }

    /**
     * @see #shouldDisableDesktopEntryPoints(WindowingExemptionsInfo)
     */
    public boolean shouldDisableDesktopEntryPoints(@NonNull TaskInfo task) {
        return shouldDisableDesktopEntryPoints(WindowingExemptionsInfo.fromTaskInfo(task));
    }

    /**
     * Whether all desktop entry points should be disabled for a given activity. Currently includes
     * all system ui, default home, transparent stack and no display activities.
     */
    public boolean shouldDisableDesktopEntryPoints(@NonNull WindowingExemptionsInfo info) {
        final String packageName = info.getBaseActivity() != null
                ? info.getBaseActivity().getPackageName() : null;
        final String className = info.getBaseActivity() != null
                ? info.getBaseActivity().getClassName() : null;
        if (packageName == null) {
            return true;
        }

        // Activity will not be displayed, no need to show desktop entry point.
        if (info.isTopActivityNoDisplay()) {
            return true;
        }
        // Dream activities should be fullscreen and thus not allowed to enter desktop.
        if (info.getTopActivityType() == ACTIVITY_TYPE_DREAM) {
            return true;
        }
        // If activity belongs to system ui package, hide desktop entry point.
        if (isSystemUiTask(packageName)) {
            return true;
        }
        // If activity belongs to default home package, safe to force out of desktop.
        if (isPartOfDefaultHomePackageOrNoHomeAvailable(packageName, info.getUserId(), className)) {
            return true;
        }
        // If activity belongs to package exempt via device config, hide desktop entry point.
        if (isPackageExemptViaConfig(packageName)) {
            return true;
        }
        // If all activities in task stack are transparent AND package has the relevant fullscreen
        // transparent permission, safe to force out of desktop.
        return isTransparentTask(info.isActivityStackTransparent(), info.getNumActivities());
    }


    /** @see DesktopModeCompatUtils#shouldExcludeCaptionFromAppBounds */
    public boolean shouldExcludeCaptionFromAppBounds(@NonNull TaskInfo taskInfo) {
        final AppCompatTaskInfo appCompatInfo = taskInfo.appCompatTaskInfo;
        return appCompatInfo != null && appCompatInfo.hasIsExcludeCaptionInsets();
    }

    /**
     * Returns true if all activities in a tasks stack are transparent. If there are no activities
     * will return false.
     */
    public boolean isTransparentTask(@NonNull TaskInfo task) {
        return isTransparentTask(task.isActivityStackTransparent, task.numActivities);
    }

    /** Returns true if the package should be launched in fullscreen by default when in desktop. */
    public boolean isPackageLaunchInFullscreen(@Nullable ActivityInfo activityInfo) {
        if (!Flags.launchGamesInFullscreenByAllowlist()) return false;
        if (activityInfo == null) return false;
        if (activityInfo.isChangeEnabled(ActivityInfo.FORCE_LAUNCH_FULLSCREEN_FROM_DESKTOP)) {
            return true;
        }
        final String packageName = activityInfo.packageName;
        if (packageName == null) return false;
        return mConfigLaunchInFullscreenPackages.contains(packageName);
    }

    private boolean isTransparentTask(boolean isActivityStackTransparent, int numActivities) {
        return isActivityStackTransparent && numActivities > 0;
    }

    private boolean isSystemUiTask(@Nullable String packageName) {
        return Objects.equals(packageName, mSystemUiPackage);
    }

    private boolean isPackageExemptViaConfig(@NonNull String packageName) {
        return mConfigExemptPackages.contains(packageName);
    }

    private boolean isTransparentTaskExempt(WindowingExemptionsInfo info, String packageName) {
        if (Flags.enableFullscreenInNewTaskPreference()
                && Flags.enablePropertyBasedTransparentWindowExemptions()) {
            if (info.getTopActivity() == null) {
                return false;
            }
            final PackageManager.Property property;
            try {
                property = getPackageManager().getProperty(
                        PROPERTY_PREFER_FULLSCREEN_IN_NEW_TASK,
                        info.getTopActivity());
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
            return property.isBoolean()
                    && property.getBoolean()
                    && hasPermission(
                    Manifest.permission.PREFER_FULLSCREEN_IN_NEW_TASK,
                    packageName,
                    info.getUserId())
                    && isTransparentTask(info.isActivityStackTransparent(),
                    info.getNumActivities())
                    && !mConfigTransparentExemptionIgnoreList.contains(packageName);
        }
        // If all activities in task stack are transparent AND package has the relevant
        // fullscreen transparent permission OR is signed with platform key, safe to force out
        // of desktop.
        return isTransparentTask(info.isActivityStackTransparent(), info.getNumActivities())
                && (hasSystemAlertWindowPermission(packageName, info.getUserId(),
                info.getTopActivityInfo())
                || hasPlatformSignature(info.getTopActivityInfo())
                || (Flags.enablePrivilegedAppTransparentWindowingExemptions()
                && isPrivilegedApp(info.getTopActivityInfo())))
                && !mConfigTransparentExemptionIgnoreList.contains(packageName);
    }

    private boolean hasSystemAlertWindowPermission(
            @NonNull String packageName, int userId, ActivityInfo info) {
        if (info != null && info.applicationInfo != null) {
            int uid = info.applicationInfo.uid;
            boolean appOpState = Settings.isCallingPackageAllowedToDrawOverlays(
                    mContext, uid, packageName, false);
            if (appOpState) return true;
        }
        return hasPermission(Manifest.permission.SYSTEM_ALERT_WINDOW, packageName, userId);
    }

    // Checks if the package holds the desired permission for the given user.
    private boolean hasPermission(@NonNull String desiredPermission, @NonNull String packageName,
            int userId) {
        final String cacheKey = userId + "@" + desiredPermission + "@" + packageName;
        if (mPackageInfoCache.containsKey(cacheKey)) {
            return mPackageInfoCache.get(cacheKey);
        }
        boolean hasPermission = false;
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfoAsUser(
                    packageName,
                    PackageManager.GET_PERMISSIONS,
                    userId
            );
            if (packageInfo != null && packageInfo.requestedPermissions != null) {
                for (int i = 0; i < packageInfo.requestedPermissions.length; i++) {
                    if (Objects.equals(
                            packageInfo.requestedPermissions[i],
                            desiredPermission)) {
                        if ((packageInfo.requestedPermissionsFlags[i]
                                & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                            hasPermission = true;
                        }
                        break;
                    }
                }
            }
        } catch (PackageManager.NameNotFoundException e) {
            // Package not found, so no permission
        }
        mPackageInfoCache.put(cacheKey, hasPermission);
        return hasPermission;
    }

    // Checks if the app is signed with the platform signature.
    private boolean hasPlatformSignature(@Nullable ActivityInfo info) {
        return info != null
                && info.applicationInfo != null
                && info.applicationInfo.isSignedWithPlatformKey();
    }

    // Checks if the app is a privileged application.
    @RequiresPermission(Manifest.permission.INSTALL_PACKAGES)
    private boolean isPrivilegedApp(@Nullable ActivityInfo info) {
        return info != null
                && info.applicationInfo != null
                && info.applicationInfo.isPrivilegedApp();
    }

    /**
     * Returns true if the tasks base activity is part of the default home package, or there is
     * currently no default home package available.
     */
    public boolean isPartOfDefaultHomePackageOrNoHomeAvailable(
            @NonNull String packageName, int userId, @Nullable String className) {
        final String defaultHomePackage = getDefaultHomePackage(userId);
        return (defaultHomePackage == null || packageName.equals(defaultHomePackage))
                && (className == null || !mConfigHomeFreeformActivities.contains(className));
    }

    /**
    * Returns true if the task is transparent and full screen.
    * Examples are Gemini and circle to search that overlay on top of other apps.
    */
    public boolean isTransparentOverlay(@NonNull TaskInfo task) {
        return isTransparentOverlay(task.isActivityStackTransparent, task.numActivities,
                task.getWindowingMode());
    }

   /**
    * Returns true if the task is transparent and full screen.
    * Examples are Gemini and circle to search that overlay on top of other apps.
    */
    public boolean isTransparentOverlay(boolean isActivityStackTransparent,
            int numActivities, int windowingMode) {
        return isTransparentTask(isActivityStackTransparent, numActivities)
                && windowingMode == WINDOWING_MODE_FULLSCREEN;
    }
}