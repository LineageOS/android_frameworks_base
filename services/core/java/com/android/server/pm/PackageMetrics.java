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

package com.android.server.pm;

import static android.content.pm.PackageManager.GET_RESOLVED_FILTER;
import static android.content.pm.PackageManager.MATCH_DIRECT_BOOT_AWARE;
import static android.content.pm.PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
import static android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS;
import static android.os.Process.INVALID_UID;
import static android.os.Process.SYSTEM_UID;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.admin.PackageDetails;
import android.app.admin.PackageDetailsCodec;
import android.app.admin.SecurityLog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.SigningDetails;
import android.content.pm.parsing.ApkLiteParseUtils;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.LocalServices;
import com.android.server.SystemServiceManager;
import com.android.server.pm.pkg.AndroidPackage;

import java.io.File;
import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Metrics class for reporting stats to logging infrastructures like statsd
 */
public final class PackageMetrics {
    private static final String TAG = "PackageMetrics";
    // When adding a new step, use the next available integer to preserve metrics.
    // Next step number: 10
    public static final int STEP_PREPARE = 1;
    public static final int STEP_SCAN = 2;
    public static final int STEP_RECONCILE = 3;
    public static final int STEP_COMMIT = 4;
    public static final int STEP_DEXOPT = 5;
    public static final int STEP_WAIT_DEXOPT = 8;
    public static final int STEP_FREEZE_INSTALL = 6;
    public static final int STEP_FREEZE_INSTALL_STOP_AND_KILL = 9;
    public static final int STEP_RESTORE = 7;

    @IntDef(prefix = {"STEP_"}, value = {
            STEP_PREPARE,
            STEP_SCAN,
            STEP_RECONCILE,
            STEP_COMMIT,
            STEP_DEXOPT,
            STEP_WAIT_DEXOPT,
            STEP_FREEZE_INSTALL,
            STEP_FREEZE_INSTALL_STOP_AND_KILL,
            STEP_RESTORE
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface StepInt {
    }

    // Unspecific what kind of data is stored in the cache.
    public static final int CACHE_TYPE_UNSPECIFIED =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__CACHE_TYPE__CACHE_TYPE_UNSPECIFIED;

    // The query data of ApplicationInfo and PackageInfo are stored in the cache.
    public static final int CACHE_TYPE_APPLICATION_AND_PACKAGE_INFO =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__CACHE_TYPE__CACHE_TYPE_APPLICATION_AND_PACKAGE_INFO;

    // The query data of packages for UID are stored in the cache.
    public static final int CACHE_TYPE_GET_PACKAGES_FOR_UID =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__CACHE_TYPE__CACHE_TYPE_GET_PACKAGES_FOR_UID;

    // Unspecific when to call the invalidation.
    public static final int INVALIDATION_REASON_UNSPECIFIED =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_UNSPECIFIED;

    // When install the apex package.
    public static final int INVALIDATION_REASON_INSTALL_APEX_PACKAGE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_INSTALL_APEX_PACKAGE;

    // When delete the package.
    public static final int INVALIDATION_REASON_DELETE_PACKAGE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_DELETE_PACKAGE;

    // When commit the package.
    public static final int INVALIDATION_REASON_INSTALL_PACKAGE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_INSTALL_PACKAGE;

    // When the onChanged method is called in AppsFilterImpl.
    public static final int INVALIDATION_REASON_APP_FILTER_CHANGE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_APP_FILTER_CHANGE;

    // When write the package restrictions.
    public static final int INVALIDATION_REASON_WRITE_PACKAGE_RESTRICTIONS =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_WRITE_PACKAGE_RESTRICTIONS;

    // When write the package settings.
    public static final int INVALIDATION_REASON_WRITE_SETTINGS =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_WRITE_SETTINGS;

    // When grant implicit access.
    public static final int INVALIDATION_REASON_GRANT_IMPLICIT_ACCESS =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_GRANT_IMPLICIT_ACCESS;

    // When initialize the package manager service.
    public static final int INVALIDATION_REASON_PACKAGE_MANAGER_SERVICE_INIT =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_PACKAGE_MANAGER_SERVICE_INIT;

    // When package manager service write settings.
    public static final int INVALIDATION_REASON_SCHEDULE_WRITE_SETTINGS =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_SCHEDULE_WRITE_SETTINGS;

    // When package manager service write package list.
    public static final int INVALIDATION_REASON_SCHEDULE_WRITE_PACKAGE_LIST =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_SCHEDULE_WRITE_PACKAGE_LIST;

    // When package manager service write package restrictions.
    public static final int INVALIDATION_REASON_SCHEDULE_WRITE_PACKAGE_RESTRICTIONS =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_SCHEDULE_WRITE_PACKAGE_RESTRICTIONS;

    // When package manager service enable overlay packages.
    public static final int INVALIDATION_REASON_ENABLE_OVERLAY_PACKAGES =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_ENABLE_OVERLAY_PACKAGES;

    // When package manager service disable package caches.
    public static final int INVALIDATION_REASON_DISABLE_PACKAGE_CACHES =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_DISABLE_PACKAGE_CACHES;

    // When initialize the permission service.
    public static final int INVALIDATION_REASON_PERMISSION_SERVICE_INIT =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_PERMISSION_SERVICE_INIT;

    // When initialize the permission manager service.
    public static final int INVALIDATION_REASON_PERMISSION_MANAGER_SERVICE_INIT =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_PERMISSION_MANAGER_SERVICE_INIT;

    // When the permission flag is changed.
    public static final int INVALIDATION_REASON_PERMISSION_FLAG_CHANGED =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_PERMISSION_FLAG_CHANGED;

    // When set shell permission.
    public static final int INVALIDATION_REASON_SET_SHELL_PERMISSION_DELEGATE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_SET_SHELL_PERMISSION_DELEGATE;

    // When remove shell permission.
    public static final int INVALIDATION_REASON_REMOVE_SHELL_PERMISSION_DELEGATE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_REMOVE_SHELL_PERMISSION_DELEGATE;

    // When add override permission state.
    public static final int INVALIDATION_REASON_ADD_OVERRIDE_PERMISSION_STATE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_ADD_OVERRIDE_PERMISSION_STATE;

    // When remove override permission state.
    public static final int INVALIDATION_REASON_REMOVE_OVERRIDE_PERMISSION_STATE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_REMOVE_OVERRIDE_PERMISSION_STATE;

    // When clear override permission state.
    public static final int INVALIDATION_REASON_CLEAR_OVERRIDE_PERMISSION_STATE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_CLEAR_OVERRIDE_PERMISSION_STATE;

    // When clear all override permission state.
    public static final int INVALIDATION_REASON_CLEAR_ALL_OVERRIDE_PERMISSION_STATE =
            FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED__INVALIDATION_REASON__INVALIDATION_REASON_CLEAR_ALL_OVERRIDE_PERMISSION_STATE;

    public static final String STRING_COMPONENT_STATE_CHANGED = "component_state_changed";
    public static final String STRING_COMPONENT_LABEL_ICON_CHANGED = "component_label_icon_changed";
    public static final String STRING_RESET_COMPONENT_STATE_CHANGED =
            "reset_component_state_changed";
    public static final String STRING_MIME_GROUP_CHANGED = "mime_group_changed";
    public static final String STRING_OVERLAY_CHANGED = "overlay_changed";
    public static final String STRING_STATIC_SHARED_LIBRARY_CHANGED =
            "static_shared_library_changed";
    public static final String STRING_TEST = "test";

    private static final long LOG_INVALIDATION_METRICS_TIMEOUT_MS = Duration.ofMinutes(
            5).toMillis();

    private final long mInstallStartTimestampMillis;
    private final SparseArray<InstallStep> mInstallSteps = new SparseArray<>();
    private final InstallRequest mInstallRequest;

    private static SystemServiceManager sSystemServiceManager = null;
    @GuardedBy("sInvalidationMetrics")
    private static SparseArray<SparseIntArray> sInvalidationMetrics = new SparseArray<>();
    @GuardedBy("sInvalidationMetrics")
    private static boolean sOkayToWrite = false;

    PackageMetrics(InstallRequest installRequest) {
        // New instance is used for tracking installation metrics only.
        // Other metrics should use static methods of this class.
        mInstallStartTimestampMillis = System.currentTimeMillis();
        mInstallRequest = installRequest;
    }

    public void onInstallSucceed() {
        reportInstallationToSecurityLog(mInstallRequest.getUserId());
        reportInstallationStats(true /* success */);
    }

    public void onInstallFailed() {
        if (android.app.admin.flags.Flags.packageFailureSecurityLoggingEnabled()) {
            String packageName = null;
            long versionCode = 0;
            // Fallback strategy depending on when/where the installation failed:
            // 1. Fully parsed package (AndroidPackage): Prioritize manifest metadata from the
            //    parsed APK instance.
            // 2. Mid-stage parsed manifest (ParsedPackage): Retrieve from ParsedPackage if the
            //    installation failed before AndroidPackage was built.
            // 3. Early-stage lightweight parser (PackageLite): Retrieve from lightweight APK
            //    header parser if full parsing failed or was bypassed.
            // 4. Session label / Scanned PackageSetting fallback: Retrieve from session name or
            //    scanned PackageSetting if available.
            if (mInstallRequest.getPkg() != null) {
                packageName = mInstallRequest.getPkg().getPackageName();
                versionCode = mInstallRequest.getPkg().getLongVersionCode();
            } else if (mInstallRequest.getParsedPackage() != null) {
                packageName = mInstallRequest.getParsedPackage().getPackageName();
                versionCode = mInstallRequest.getParsedPackage().getLongVersionCode();
            } else if (mInstallRequest.getPackageLite() != null) {
                packageName = mInstallRequest.getPackageLite().getPackageName();
                versionCode = mInstallRequest.getPackageLite().getVersionCode();
            } else {
                packageName = mInstallRequest.getName();
                final PackageSetting ps = mInstallRequest.getScannedPackageSetting();
                if (ps != null) {
                    versionCode = ps.getVersionCode();
                }
            }
            final String finalPackageName = packageName;
            final long finalVersionCode = versionCode;
            final int finalUserId = mInstallRequest.getUserId();
            // Dispatch security log reporting to background thread to avoid blocking caller
            // and holding PackageManager locks (e.g. mPm.mLock or mPm.mInstallLock).
            BackgroundThread.getHandler().post(() ->
                    reportInstallationFailureToSecurityLog(
                            finalPackageName, finalVersionCode, finalUserId));
        }
        reportInstallationStats(false /* success */);
    }

    private void reportInstallationStats(boolean success) {
        final UserManagerInternal userManagerInternal =
                LocalServices.getService(UserManagerInternal.class);
        if (userManagerInternal == null) {
            // UserManagerService is not available. Skip metrics reporting.
            return;
        }

        final long installDurationMillis =
                System.currentTimeMillis() - mInstallStartTimestampMillis;
        // write to stats
        final Pair<int[], long[]> stepDurations = getInstallStepDurations();
        final int[] newUsers = mInstallRequest.getNewUsers();
        final int[] originalUsers = mInstallRequest.getOriginUsers();
        final String packageName;
        // only reporting package name for failed non-adb installations
        if (success || mInstallRequest.isInstallFromAdb()) {
            packageName = null;
        } else {
            packageName = mInstallRequest.getName();
        }

        final int installerPackageUid = mInstallRequest.getInstallerPackageUid();

        long versionCode = 0, apksSize = 0;
        if (success) {
            if (mInstallRequest.isInstallForUsers()) {
                // In case of installExistingPackageAsUser, there's no scanned PackageSetting
                // in the request but the pkg object should be readily available
                AndroidPackage pkg = mInstallRequest.getPkg();
                if (pkg != null) {
                    versionCode = pkg.getLongVersionCode();
                    apksSize = getApksSize(new File(pkg.getPath()));
                }
            } else {
                final PackageSetting ps = mInstallRequest.getScannedPackageSetting();
                if (ps != null) {
                    versionCode = ps.getVersionCode();
                    apksSize = getApksSize(ps.getPath());
                }
            }
        }
        boolean isPqcSigned = false;
        if (android.security.Flags.apkPqcHybridSigning()) {
            SigningDetails signingDetails = mInstallRequest.getSigningDetails();
            if (signingDetails != null) {
                isPqcSigned = signingDetails.isPqcSigned();
            }
        }


        FrameworkStatsLog.write(FrameworkStatsLog.PACKAGE_INSTALLATION_SESSION_REPORTED,
                mInstallRequest.getSessionId() /* session_id */,
                packageName /* package_name */,
                getUid(mInstallRequest.getAppId(), mInstallRequest.getUserId()) /* uid */,
                newUsers /* user_ids */,
                userManagerInternal.getUserTypesForStatsd(newUsers) /* user_types */,
                originalUsers /* original_user_ids */,
                userManagerInternal.getUserTypesForStatsd(originalUsers) /* original_user_types */,
                mInstallRequest.getReturnCode() /* public_return_code */,
                mInstallRequest.getInternalErrorCode() /* internal_error_code */,
                apksSize /* apks_size_bytes */,
                versionCode /* version_code */,
                stepDurations.first /* install_steps */,
                stepDurations.second /* step_duration_millis */,
                installDurationMillis /* total_duration_millis */,
                mInstallRequest.getInstallFlags() /* install_flags */,
                installerPackageUid /* installer_package_uid */,
                -1 /* original_installer_package_uid */,
                mInstallRequest.getDataLoaderType() /* data_loader_type */,
                mInstallRequest.getRequireUserAction() /* user_action_required_type */,
                mInstallRequest.isInstantInstall() /* is_instant */,
                mInstallRequest.isInstallReplace() /* is_replace */,
                mInstallRequest.isInstallSystem() /* is_system */,
                mInstallRequest.isInstallInherit() /* is_inherit */,
                mInstallRequest.isInstallForUsers() /* is_installing_existing_as_user */,
                mInstallRequest.isInstallMove() /* is_move_install */,
                false /* is_staged */,
                false /* is_install_dependencies_enabled */,
                0 /* missing_dependencies_count */,
                mInstallRequest.getAppImportance() /* app_importance */,
                isPqcSigned /* is_pqc_signed */
        );
    }

    private static int getUid(int appId, int userId) {
        if (userId == UserHandle.USER_ALL) {
            userId = ActivityManager.getCurrentUser();
        }
        return UserHandle.getUid(userId, appId);
    }

    private long getApksSize(File apkDir) {
        // TODO(b/249294752): also count apk sizes for failed installs
        final AtomicLong apksSize = new AtomicLong();
        try {
            Files.walkFileTree(apkDir.toPath(), new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                        throws IOException {
                    if (dir.equals(apkDir.toPath())) {
                        return FileVisitResult.CONTINUE;
                    } else {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                        throws IOException {
                    if (file.toFile().isFile() && ApkLiteParseUtils.isApkFile(file.toFile())) {
                        apksSize.addAndGet(file.toFile().length());
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // ignore
        }
        return apksSize.get();
    }

    public void onStepStarted(@StepInt int step) {
        mInstallSteps.put(step, new InstallStep());
    }

    public void onStepFinished(@StepInt int step) {
        final InstallStep installStep = mInstallSteps.get(step);
        if (installStep != null) {
            // Only valid if the start timestamp is set; otherwise no-op
            installStep.finish();
        }
    }

    public void onStepFinished(@StepInt int step, long durationMillis) {
        mInstallSteps.put(step, new InstallStep(durationMillis));
    }

    // List of steps (e.g., 1, 2, 3) and corresponding list of durations (e.g., 200ms, 100ms, 150ms)
    private Pair<int[], long[]> getInstallStepDurations() {
        ArrayList<Integer> steps = new ArrayList<>();
        ArrayList<Long> durations = new ArrayList<>();
        for (int i = 0; i < mInstallSteps.size(); i++) {
            final long duration = mInstallSteps.valueAt(i).getDurationMillis();
            if (duration >= 0) {
                steps.add(mInstallSteps.keyAt(i));
                durations.add(mInstallSteps.valueAt(i).getDurationMillis());
            }
        }
        int[] stepsArray = new int[steps.size()];
        long[] durationsArray = new long[durations.size()];
        for (int i = 0; i < stepsArray.length; i++) {
            stepsArray[i] = steps.get(i);
            durationsArray[i] = durations.get(i);
        }
        return new Pair<>(stepsArray, durationsArray);
    }

    private static class InstallStep {
        private final long mStartTimestampMillis;
        private long mDurationMillis = -1;

        InstallStep() {
            mStartTimestampMillis = System.currentTimeMillis();
        }

        InstallStep(long durationMillis) {
            mStartTimestampMillis = -1;
            mDurationMillis = durationMillis;
        }

        void finish() {
            mDurationMillis = System.currentTimeMillis() - mStartTimestampMillis;
        }

        long getDurationMillis() {
            return mDurationMillis;
        }
    }


    /**
     * Report package uninstallation succeeded metrics to statsd and security log.
     */
    public static void onUninstallSucceeded(PackageRemovedInfo info, int deleteFlags, int userId,
            boolean isUninstallingRegisteredAppStore, int callingUid) {
        if (info.mIsUpdate) {
            // Not logging uninstalls caused by app updates
            return;
        }
        final UserManagerInternal userManagerInternal =
                LocalServices.getService(UserManagerInternal.class);
        if (userManagerInternal == null) {
            // UserManagerService is not available. Skip metrics reporting.
            return;
        }
        final int[] removedUsers = info.mRemovedUsers;
        final int[] removedUserTypes = userManagerInternal.getUserTypesForStatsd(removedUsers);
        final int[] originalUsers = info.mOrigUsers;
        final int[] originalUserTypes = userManagerInternal.getUserTypesForStatsd(originalUsers);
        FrameworkStatsLog.write(FrameworkStatsLog.PACKAGE_UNINSTALLATION_REPORTED,
                getUid(info.mUid, userId), removedUsers, removedUserTypes, originalUsers,
                originalUserTypes, deleteFlags, PackageManager.DELETE_SUCCEEDED,
                info.mIsRemovedPackageSystemUpdate, !info.mRemovedForAllUsers,
                isUninstallingRegisteredAppStore, callingUid);
        final String packageName = info.mRemovedPackage;
        final long versionCode = info.mRemovedPackageVersionCode;
        reportUninstallationToSecurityLog(packageName, versionCode, userId);
    }

    /**
     * Reports package uninstallation failure event.
     *
     * <p>The security log write operation is dispatched to a background thread to prevent
     * blocking caller threads and avoid executing write operations and IPC calls while
     * holding {@code PackageManagerService.mLock}.
     */
    public static void onUninstallFailed(String packageName, long versionCode, int userId) {
        if (android.app.admin.flags.Flags.packageFailureSecurityLoggingEnabled()) {
            // Dispatch to background thread since uninstallation failure checks are called while
            // holding PackageManagerService.mLock.
            BackgroundThread.getHandler().post(() ->
                    reportUninstallationFailureToSecurityLog(packageName, versionCode, userId));
        }
    }

    public static void onVerificationFailed(VerifyingSession verifyingSession) {
        boolean isPqcSigned = false;
        if (android.security.Flags.apkPqcHybridSigning()) {
            SigningDetails signingDetails = verifyingSession.getSigningDetails();
            if (signingDetails != null) {
                isPqcSigned = signingDetails.isPqcSigned();
            }
        }

        FrameworkStatsLog.write(FrameworkStatsLog.PACKAGE_INSTALLATION_SESSION_REPORTED,
                verifyingSession.getSessionId() /* session_id */,
                null /* package_name */,
                INVALID_UID /* uid */,
                null /* user_ids */,
                null /* user_types */,
                null /* original_user_ids */,
                null /* original_user_types */,
                verifyingSession.getRet() /* public_return_code */,
                0 /* internal_error_code */,
                0 /* apks_size_bytes */,
                0 /* version_code */,
                null /* install_steps */,
                null /* step_duration_millis */,
                0 /* total_duration_millis */,
                0 /* install_flags */,
                verifyingSession.getInstallerPackageUid() /* installer_package_uid */,
                INVALID_UID /* original_installer_package_uid */,
                verifyingSession.getDataLoaderType() /* data_loader_type */,
                verifyingSession.getUserActionRequiredType() /* user_action_required_type */,
                verifyingSession.isInstant() /* is_instant */,
                false /* is_replace */,
                false /* is_system */,
                verifyingSession.isInherit() /* is_inherit */,
                false /* is_installing_existing_as_user */,
                false /* is_move_install */,
                verifyingSession.isStaged() /* is_staged */,
                false /* is_install_dependencies_enabled */,
                0 /* missing_dependencies_count */,
                0 /* app_importance */,
                isPqcSigned /* is_pqc_signed */
        );
    }

    private void reportInstallationToSecurityLog(int userId) {
        // TODO(b/535140688): We will audit the security log enabling check under MUM
        //  environment, given it will be a per-user check.
        if (!SecurityLog.isLoggingEnabled()) {
            return;
        }
        // TODO: Remove temp try-catch to avoid IllegalStateException. The reason is because
        //  the scan result is null for installExistingPackageAsUser(). Because it's installing
        //  a package that's already existing, there's no scanning or parsing involved
        try {
            final PackageSetting ps = mInstallRequest.getScannedPackageSetting();
            if (ps == null) {
                return;
            }
            final String packageName = ps.getPackageName();
            final long versionCode = ps.getVersionCode();
            if (!mInstallRequest.isInstallReplace()) {
                SecurityLog.writeEvent(SecurityLog.TAG_PACKAGE_INSTALLED, packageName, versionCode,
                        userId);
            } else {
                SecurityLog.writeEvent(SecurityLog.TAG_PACKAGE_UPDATED, packageName, versionCode,
                        userId);
            }
        } catch (IllegalStateException | NullPointerException e) {
            // no-op
        }
    }

    private static void reportUninstallationToSecurityLog(String packageName, long versionCode,
            int userId) {
        // TODO(b/535140688): We will audit the security log enabling check under MUM
        //  environment, given it will be a per-user check.
        if (!SecurityLog.isLoggingEnabled()) {
            return;
        }
        SecurityLog.writeEvent(SecurityLog.TAG_PACKAGE_UNINSTALLED, packageName, versionCode,
                userId);
    }

    /**
     * Reports an app uninstallation failure to the security log.
     *
     * <p>Note: This method performs metadata generation, serialization, and native logging,
     * so it is dispatched to a background thread to avoid holding locks such as
     * {@code PackageManagerService.mLock}.
     */
    private static void reportUninstallationFailureToSecurityLog(
            String packageName, long versionCode, int userId) {
        if (!android.app.admin.flags.Flags.packageFailureSecurityLoggingEnabled()) {
            return;
        }
        // TODO(b/535140688): We will audit the security log enabling check under MUM
        //  environment, given it will be a per-user check.
        if (!SecurityLog.isLoggingEnabled()) {
            return;
        }
        if (packageName != null) {
            final PackageDetails event =
                    PackageMetricsHelper.getPackageDetailsForUninstallFailed(
                            packageName, versionCode, userId);
            SecurityLog.writeEvent(
                    SecurityLog.TAG_PACKAGE_UNINSTALL_FAILED,
                    userId,
                    PackageDetailsCodec.encode(event));
        }
    }

    /**
     * Reports an app installation failure to the security log.
     *
     * <p>Note: This method performs metadata generation, serialization, and native logging,
     * so it is dispatched to a background thread to avoid holding locks such as
     * {@code PackageManagerService.mLock} or {@code PackageManagerService.mInstallLock}.
     */
    private void reportInstallationFailureToSecurityLog(
            @Nullable String packageName, long versionCode, int userId) {
        if (!android.app.admin.flags.Flags.packageFailureSecurityLoggingEnabled()) {
            return;
        }
        // TODO(b/535140688): We will audit the security log enabling check under MUM
        //  environment, given it will be a per-user check.
        if (!SecurityLog.isLoggingEnabled()) {
            return;
        }
        if (packageName != null) {
            final PackageDetails event =
                    PackageMetricsHelper.getPackageDetailsForInstallFailed(
                            mInstallRequest, packageName, versionCode, userId);
            SecurityLog.writeEvent(
                    SecurityLog.TAG_PACKAGE_INSTALL_FAILED,
                    userId,
                    PackageDetailsCodec.encode(event));
        }
    }

    public static class ComponentStateMetrics {
        public int mUid;
        public int mCallingUid;
        public int mComponentOldState;
        public int mComponentNewState;
        public boolean mIsForWholeApp;
        @NonNull private String mPackageName;
        @Nullable private String mClassName;

        ComponentStateMetrics(@NonNull PackageManager.ComponentEnabledSetting setting, int uid,
                int componentOldState, int callingUid) {
            mUid = uid;
            mComponentOldState = componentOldState;
            mComponentNewState = setting.getEnabledState();
            mIsForWholeApp = !setting.isComponent();
            mPackageName = setting.getPackageName();
            mClassName = setting.getClassName();
            mCallingUid = callingUid;
        }

        public boolean isLauncherActivity(@NonNull Computer computer, @UserIdInt int userId) {
            if (mIsForWholeApp) {
                return false;
            }
            // Query the launcher activities with the package name.
            final Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setPackage(mPackageName);
            List<ResolveInfo> launcherActivities = computer.queryIntentActivitiesInternal(
                    intent, null,
                    MATCH_DIRECT_BOOT_AWARE | MATCH_DIRECT_BOOT_UNAWARE | GET_RESOLVED_FILTER
                            | MATCH_DISABLED_COMPONENTS, SYSTEM_UID, userId);
            final int launcherActivitiesSize =
                    launcherActivities != null ? launcherActivities.size() : 0;
            for (int i = 0; i < launcherActivitiesSize; i++) {
                ResolveInfo resolveInfo = launcherActivities.get(i);
                if (isSameComponent(resolveInfo.activityInfo)) {
                    return true;
                }
            }
            return false;
        }

        private boolean isSameComponent(@Nullable ActivityInfo activityInfo) {
            if (activityInfo == null) {
                return false;
            }
            return mIsForWholeApp ? TextUtils.equals(activityInfo.packageName, mPackageName)
                    : activityInfo.getComponentName().equals(
                            new ComponentName(mPackageName, mClassName));
        }
    }

    public static void reportComponentStateChanged(@NonNull Computer computer,
            List<ComponentStateMetrics> componentStateMetricsList, @UserIdInt int userId) {
        if (componentStateMetricsList == null || componentStateMetricsList.isEmpty()) {
            Slog.d(TAG, "Fail to report component state due to metrics is empty");
            return;
        }
        final int metricsSize = componentStateMetricsList.size();
        for (int i = 0; i < metricsSize; i++) {
            final ComponentStateMetrics componentStateMetrics = componentStateMetricsList.get(i);
            reportComponentStateChanged(componentStateMetrics.mUid,
                    componentStateMetrics.mComponentOldState,
                    componentStateMetrics.mComponentNewState,
                    componentStateMetrics.isLauncherActivity(computer, userId),
                    componentStateMetrics.mIsForWholeApp,
                    componentStateMetrics.mCallingUid);
        }
    }

    private static void reportComponentStateChanged(int uid, int componentOldState,
            int componentNewState, boolean isLauncher, boolean isForWholeApp, int callingUid) {
        FrameworkStatsLog.write(FrameworkStatsLog.COMPONENT_STATE_CHANGED_REPORTED,
                uid, componentOldState, componentNewState, isLauncher, isForWholeApp, callingUid);
    }

    /**
     * Metrics for reporting what kind of reason to call the invalidation.
     */
    public static void reportCacheInvalidationEvent(int cacheType, int invalidationReason) {
        storeInvalidationMetrics(cacheType, invalidationReason);
    }

    private static void storeInvalidationMetrics(int cacheType, int invalidationReason) {
        synchronized (sInvalidationMetrics) {
            SparseIntArray invalidationMetrics = sInvalidationMetrics.get(cacheType);
            if (invalidationMetrics == null) {
                invalidationMetrics = new SparseIntArray();
                sInvalidationMetrics.put(cacheType, invalidationMetrics);
            }
            invalidationMetrics.put(invalidationReason,
                    invalidationMetrics.get(invalidationReason) + 1);
        }
    }

    /**
     * Log invalidation metrics to statsd.
     */
    public static void logInvalidationMetrics() {
        synchronized (sInvalidationMetrics) {
            if (sSystemServiceManager == null) {
                sSystemServiceManager = LocalServices.getService(SystemServiceManager.class);
            }
            if (!sOkayToWrite && sSystemServiceManager != null
                    && sSystemServiceManager.isBootCompleted()) {
                sOkayToWrite = true;
            }
            if (sOkayToWrite) {
                final int cacheTypeSize = sInvalidationMetrics.size();
                for (int i = 0; i < cacheTypeSize; i++) {
                    final int cacheType = sInvalidationMetrics.keyAt(i);
                    final SparseIntArray invalidationMetrics = sInvalidationMetrics.get(cacheType);
                    if (invalidationMetrics == null) {
                        continue;
                    }
                    final int reasonSize = invalidationMetrics.size();
                    for (int j = 0; j < reasonSize; j++) {
                        final int reason = invalidationMetrics.keyAt(j);
                        final int counts = invalidationMetrics.get(reason);
                        FrameworkStatsLog.write(
                                FrameworkStatsLog.PACKAGE_MANAGER_CACHE_INVALIDATION_REPORTED,
                                cacheType, reason, counts);
                    }
                }
                sInvalidationMetrics.clear();
            }
            BackgroundThread.getHandler().postDelayed(() -> logInvalidationMetrics(),
                    LOG_INVALIDATION_METRICS_TIMEOUT_MS);
        }
    }
}
