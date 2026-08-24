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

package com.android.server.pm;

import android.Manifest;
import android.annotation.NonNull;
import android.app.ActivityThread;
import android.app.admin.PackageDetails;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.util.PackageUtils;

import com.android.server.pm.parsing.pkg.AndroidPackageUtils;
import com.android.server.pm.pkg.AndroidPackage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Helper class for constructing {@link PackageDetails} payloads for security logging events on
 * package install and uninstall failures.
 */
final class PackageMetricsHelper {

    private PackageMetricsHelper() {}

    /** Constructs the {@link PackageDetails} payload for install failure security logs. */
    static PackageDetails getPackageDetailsForInstallFailed(
            @NonNull InstallRequest installRequest,
            @NonNull String packageName,
            long versionCode,
            int userId) {
        try {
            AndroidPackage pkg = installRequest.getPkg();
            if (pkg == null) {
                pkg = installRequest.getParsedPackage();
            }

            // =========================================================================
            // 1. versionName
            // =========================================================================
            // Retrieve the user-visible version name from the resolved package metadata.
            String versionName = null;
            if (pkg != null) {
                versionName = pkg.getVersionName();
            }

            // =========================================================================
            // 2. displayName
            // =========================================================================
            // Resolve the localized application label (display name).
            // Since the package has not been fully installed or registered in the
            // system, we construct a transient, state-free ApplicationInfo instance
            // using AndroidPackageUtils.generateAppInfoWithoutState(). This allows the
            // PackageManager to resolve the label from the staged APK's resources
            // without creating synchronous database or disk I/O bottlenecks.
            String displayName = null;
            PackageManager pm = null;
            final ActivityThread activityThread = ActivityThread.currentActivityThread();
            if (activityThread != null) {
                final Context context = activityThread.getSystemContext();
                if (context != null) {
                    pm = context.getPackageManager();
                    if (pkg != null && pm != null) {
                        try {
                            final ApplicationInfo appInfo =
                                    AndroidPackageUtils.generateAppInfoWithoutState(pkg);
                            final CharSequence label = pm.getApplicationLabel(appInfo);
                            if (label != null) {
                                displayName = label.toString();
                            }
                        } catch (Exception e) {
                            // Suppress resource resolution errors to preserve cleanup stability
                        }
                    }
                }
            }

            // =========================================================================
            // 3. installerPackageName
            // =========================================================================
            // Retrieve the package name of the application that initiated this install
            // session (e.g., Google Play Store or a sideloading application).
            final String installerPackageName = installRequest.getInstallerPackageName();

            // =========================================================================
            // 4. installationSource
            // =========================================================================
            // Determine the installation source category:
            //   - INSTALLATION_SOURCE_SYSTEM_APP_FACTORY: Pre-installed system app.
            //   - INSTALLATION_SOURCE_SYSTEM_APP_UPDATED: Overwritten/updated system app.
            //   - INSTALLATION_SOURCE_PRIVILEGED_INSTALLER: Installed via privileged installer.
            //   - INSTALLATION_SOURCE_CUSTOM: Sideloaded, local ADB, or enterprise installations.
            int installationSource = PackageDetails.INSTALLATION_SOURCE_CUSTOM;
            final boolean isSystem = installRequest.isInstallSystem();
            final boolean isReplace = installRequest.isInstallReplace();
            if (isSystem) {
                if (isReplace) {
                    installationSource = PackageDetails.INSTALLATION_SOURCE_SYSTEM_APP_UPDATED;
                } else {
                    installationSource = PackageDetails.INSTALLATION_SOURCE_SYSTEM_APP_FACTORY;
                }
            } else if (installerPackageName != null
                    && pm != null
                    && pm.checkPermission(
                                    Manifest.permission.INSTALL_PACKAGES, installerPackageName)
                            == PackageManager.PERMISSION_GRANTED) {
                installationSource = PackageDetails.INSTALLATION_SOURCE_PRIVILEGED_INSTALLER;
            }

            // =========================================================================
            // 5. userFacingType
            // =========================================================================
            // Classify the application as USER_FACING if it declares at least one
            // activity containing a launcher intent filter (ACTION_MAIN + CATEGORY_LAUNCHER).
            // Otherwise, classify it as NOT_USER_FACING (e.g., background services,
            // libraries, or system middleware).
            boolean isUserFacing = false;
            if (pkg != null) {
                isUserFacing = InstallPackageHelper.hasLauncherEntry(pkg);
            }
            final int userFacingType =
                    isUserFacing
                            ? PackageDetails.USER_FACING_TYPE_USER_FACING
                            : PackageDetails.USER_FACING_TYPE_NOT_USER_FACING;

            // =========================================================================
            // 6. signingKeyCerts
            // =========================================================================
            // Extract the SHA-256 certificate fingerprints of all signing keys
            // associated with this application, represented as lowercase hex strings.
            // We check the install request, fallback to parsed package details, and
            // finally fallback to early package-lite stubs.
            SigningDetails sd = installRequest.getSigningDetails();
            if (sd == null || SigningDetails.UNKNOWN.equals(sd)) {
                if (installRequest.getParsedPackage() != null) {
                    sd = installRequest.getParsedPackage().getSigningDetails();
                } else if (installRequest.getPackageLite() != null) {
                    sd = installRequest.getPackageLite().getSigningDetails();
                }
            }
            final List<String> certsList = new ArrayList<>();
            if (sd != null && !SigningDetails.UNKNOWN.equals(sd) && sd.getSignatures() != null) {
                for (Signature sig : sd.getSignatures()) {
                    final String certFingerprint =
                            PackageUtils.computeSha256Digest(sig.toByteArray());
                    if (certFingerprint != null) {
                        certsList.add(certFingerprint.toLowerCase(Locale.ROOT));
                    }
                }
            }

            return new PackageDetails.Builder(packageName)
                    .setVersionCode(versionCode)
                    .setVersionName(versionName)
                    .setDisplayName(displayName)
                    .setInstallerPackageName(installerPackageName)
                    .setInstallationSource(installationSource)
                    .setUserFacingType(userFacingType)
                    .setSigningKeyCerts(certsList)
                    .build();
        } catch (Exception e) {
            return new PackageDetails.Builder(packageName)
                    .setVersionCode(versionCode)
                    .build();
        }
    }

    /** Constructs the {@link PackageDetails} payload for uninstallation failure security logs. */
    static PackageDetails getPackageDetailsForUninstallFailed(
            @NonNull String packageName, long versionCode, int userId) {
        try {
            String versionName = null;
            String displayName = null;
            String installerPackageName = null;
            int installationSource = PackageDetails.INSTALLATION_SOURCE_CUSTOM;
            int userFacingType = PackageDetails.USER_FACING_TYPE_NOT_USER_FACING;
            final List<String> certsList = new ArrayList<>();

            PackageManager pm = null;
            final ActivityThread activityThread = ActivityThread.currentActivityThread();
            if (activityThread != null) {
                final Context context = activityThread.getSystemContext();
                if (context != null) {
                    pm = context.getPackageManager();
                }
            }

            if (pm != null && packageName != null) {
                // =========================================================================
                // 1. displayName & system installationSource
                // =========================================================================
                // Resolve the localized application label (display name) and check if the
                // target package is a pre-installed factory or updated system application.
                // Using MATCH_UNINSTALLED_PACKAGES ensures we can resolve metadata even if
                // the package has already been uninstalled or retained for the specified user.
                try {
                    final ApplicationInfo appInfo =
                            pm.getApplicationInfoAsUser(
                                    packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES, userId);
                    if (appInfo != null) {
                        final CharSequence label = pm.getApplicationLabel(appInfo);
                        if (label != null) {
                            displayName = label.toString();
                        }
                        if (appInfo.isSystemApp()) {
                            if (appInfo.isUpdatedSystemApp()) {
                                installationSource =
                                        PackageDetails.INSTALLATION_SOURCE_SYSTEM_APP_UPDATED;
                            } else {
                                installationSource =
                                        PackageDetails.INSTALLATION_SOURCE_SYSTEM_APP_FACTORY;
                            }
                        }
                    }
                } catch (Exception e) {
                    // Suppress resource resolution errors
                }

                // =========================================================================
                // 2. installerPackageName & privileged installerSource
                // =========================================================================
                // Retrieve the package name of the installer that originally installed this
                // application. If the installer holds INSTALL_PACKAGES permission, classify
                // as INSTALLATION_SOURCE_PRIVILEGED_INSTALLER.
                try {
                    installerPackageName = pm.getInstallerPackageName(packageName);
                    if (installationSource == PackageDetails.INSTALLATION_SOURCE_CUSTOM
                            && installerPackageName != null
                            && pm.checkPermission(
                                            Manifest.permission.INSTALL_PACKAGES,
                                            installerPackageName)
                                    == PackageManager.PERMISSION_GRANTED) {
                        installationSource =
                                PackageDetails.INSTALLATION_SOURCE_PRIVILEGED_INSTALLER;
                    }
                } catch (Exception e) {
                    // Suppress installer package resolution errors
                }

                // =========================================================================
                // 3. versionName & signingKeyCerts
                // =========================================================================
                // Retrieve the user-visible version name and extract SHA-256 certificate
                // fingerprints of all signing keys, represented as lowercase hex strings.
                try {
                    final PackageInfo pkgInfo =
                            pm.getPackageInfoAsUser(
                                    packageName,
                                    PackageManager.GET_SIGNING_CERTIFICATES
                                            | PackageManager.MATCH_UNINSTALLED_PACKAGES,
                                    userId);
                    if (pkgInfo != null) {
                        versionName = pkgInfo.versionName;
                        if (pkgInfo.signingInfo != null) {
                            final Signature[] signatures =
                                    pkgInfo.signingInfo.getApkContentsSigners();
                            if (signatures != null) {
                                for (Signature sig : signatures) {
                                    final String certFingerprint =
                                            PackageUtils.computeSha256Digest(sig.toByteArray());
                                    if (certFingerprint != null) {
                                        certsList.add(certFingerprint.toLowerCase(Locale.ROOT));
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    // Suppress package info resolution errors
                }

                // =========================================================================
                // 4. userFacingType
                // =========================================================================
                // Classify the application as USER_FACING if it declares at least one
                // launcher activity (ACTION_MAIN + CATEGORY_LAUNCHER) for the given user.
                // Otherwise, classify it as NOT_USER_FACING.
                try {
                    final Intent launcherIntent =
                            new Intent(Intent.ACTION_MAIN)
                                    .addCategory(Intent.CATEGORY_LAUNCHER)
                                    .setPackage(packageName);
                    final List<?> activities =
                            pm.queryIntentActivitiesAsUser(
                                    launcherIntent,
                                    PackageManager.MATCH_UNINSTALLED_PACKAGES,
                                    userId);
                    if (activities != null && !activities.isEmpty()) {
                        userFacingType = PackageDetails.USER_FACING_TYPE_USER_FACING;
                    }
                } catch (Exception e) {
                    // Suppress launcher activity query errors
                }
            }

            return new PackageDetails.Builder(packageName)
                    .setVersionCode(versionCode)
                    .setVersionName(versionName)
                    .setDisplayName(displayName)
                    .setInstallerPackageName(installerPackageName)
                    .setInstallationSource(installationSource)
                    .setUserFacingType(userFacingType)
                    .setSigningKeyCerts(certsList)
                    .build();
        } catch (Exception e) {
            return new PackageDetails.Builder(packageName)
                    .setVersionCode(versionCode)
                    .build();
        }
    }
}
