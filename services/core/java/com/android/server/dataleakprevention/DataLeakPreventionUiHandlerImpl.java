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

package com.android.server.dataleakprevention;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.dataleakprevention.AppDestinationMatcher;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.AppSourceMatcher;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.SourceMatcher;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.UserHandle;
import android.service.dataleakprevention.DataLeakPreventionConstants;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

/** Default implementation of DataLeakPreventionUiHandler to build and show block dialogs. */
final class DataLeakPreventionUiHandlerImpl implements DataLeakPreventionUiHandler {
    private static final String TAG = "DataLeakPreventionUiHandlerImpl";

    @VisibleForTesting static final String DLP_PACKAGE_NAME = "com.android.dataleakprevention";

    @VisibleForTesting
    static final String BLOCK_DIALOG_ACTIVITY_NAME =
            "com.android.dataleakprevention.BlockDialogActivity";

    private final Context mContext;
    private final PackageManager mPackageManager;

    DataLeakPreventionUiHandlerImpl(Context context) {
        mContext = context;
        mPackageManager = context.getPackageManager();
    }

    @Override
    public void showClipboardBlockDialog(
            @NonNull String sourcePackage,
            @UserIdInt int sourceUserId,
            @NonNull String targetPackage,
            @UserIdInt int targetUserId,
            @NonNull DataLeakPreventionRule rule) {
        if (!isDlpPackageSystemApp(sourceUserId)) {
            return;
        }

        boolean sourceMatchesAll = matchesAllSource(rule);
        boolean destMatchesAll = matchesAllDestination(rule);
        String title = "Copying and pasting blocked";
        String sourceAppName =
                sourceMatchesAll
                        ? null
                        : getAppLabel(sourcePackage, sourceUserId, "the source app");
        String targetAppName =
                destMatchesAll
                        ? null
                        : getAppLabel(targetPackage, targetUserId, "the destination app");

        String mainContent;
        if (sourceMatchesAll && destMatchesAll) {
            mainContent = "Your IT admin doesn't allow copying to protect your organization's data";
        } else if (sourceMatchesAll) {
            mainContent =
                    String.format(
                            "Your IT admin doesn't allow pasting to %s to protect your"
                                    + " organization's data",
                            targetAppName);
        } else if (destMatchesAll) {
            mainContent =
                    String.format(
                            "Your IT admin doesn't allow copying from %s to protect your"
                                    + " organization's data",
                            sourceAppName);
        } else {
            mainContent =
                    String.format(
                            "Your IT admin doesn't allow copying and pasting from %s to %s to"
                                    + " protect your organization's data",
                            sourceAppName, targetAppName);
        }

        Intent intent = new Intent();
        intent.setComponent(new ComponentName(DLP_PACKAGE_NAME, BLOCK_DIALOG_ACTIVITY_NAME));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_TITLE, title);
        intent.putExtra(DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_MAIN_CONTENT, mainContent);

        startActivityAsUser(intent, sourceUserId);
    }

    @VisibleForTesting
    boolean isDlpPackageSystemApp(@UserIdInt int userId) {
        try {
            ApplicationInfo info =
                    mPackageManager.getApplicationInfoAsUser(DLP_PACKAGE_NAME, 0, userId);
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                Slog.e(TAG, "DataLeakPrevention package is not a system app, aborting dialog.");
                return false;
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to get application info, aborting dialog.", e);
            return false;
        }
        return true;
    }

    @VisibleForTesting
    static boolean matchesAllSource(@NonNull DataLeakPreventionRule rule) {
        SourceMatcher matcher = rule.getSourceMatcher();
        if (matcher instanceof AppSourceMatcher appSourceMatcher) {
            return isWildcardMatcher(appSourceMatcher.getAppMatcher());
        }
        return true;
    }

    @VisibleForTesting
    static boolean matchesAllDestination(@NonNull DataLeakPreventionRule rule) {
        DestinationMatcher matcher = rule.getDestinationMatcher();
        if (matcher instanceof AppDestinationMatcher appDestinationMatcher) {
            return isWildcardMatcher(appDestinationMatcher.getAppMatcher());
        }
        return true;
    }

    @VisibleForTesting
    String getAppLabel(String packageName, @UserIdInt int userId, String defaultLabel) {
        try {
            ApplicationInfo appInfo =
                    mPackageManager.getApplicationInfoAsUser(packageName, 0, userId);
            CharSequence label = mPackageManager.getApplicationLabel(appInfo);
            if (label != null) {
                return label.toString();
            }
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, "Package name not found when getting label: " + packageName, e);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to get label for package: " + packageName, e);
        }
        return defaultLabel;
    }

    @VisibleForTesting
    void startActivityAsUser(@NonNull Intent intent, @UserIdInt int userId) {
        final long token = Binder.clearCallingIdentity();
        try {
            mContext.startActivityAsUser(intent, UserHandle.of(userId));
        } catch (Exception e) {
            Slog.e(TAG, "Failed to start activity for user " + userId, e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static boolean isWildcardMatcher(@Nullable AppMatcher appMatcher) {
        return appMatcher == null
                || appMatcher.getPackageNames() == null
                || appMatcher.getPackageNames().isEmpty();
    }
}
