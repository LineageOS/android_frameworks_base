/*
 * Copyright (C) 2009 The Android Open Source Project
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

package com.android.server.backup;

import android.app.IWallpaperManager;
import android.app.backup.BackupAgentHelper;
import android.app.backup.BackupAnnotations.BackupDestination;
import android.app.backup.BackupAnnotations.OperationType;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupHelperInternal;
import android.app.backup.BackupRestoreEventLogger;
import android.app.backup.FullBackup;
import android.app.backup.FullBackupDataOutput;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Slog;

import com.android.server.display.DisplayBackupHelper;
import com.android.server.notification.NotificationBackupHelper;

import com.google.android.collect.Sets;

import java.io.File;
import java.io.IOException;
import java.util.Set;

/**
 * Backup agent for various system-managed data.  Wallpapers are now handled by a
 * separate package, but we still process restores from legacy datasets here.
 */
public class SystemBackupAgent extends BackupAgentHelper {
    private static final String TAG = "SystemBackupAgent";

    // Names of the helper tags within the dataset.  Changing one of these names will
    // break the ability to restore from datasets that predate the change.
    private static final String SYNC_SETTINGS_HELPER = "account_sync_settings";
    private static final String PREFERRED_HELPER = "preferred_activities";
    private static final String NOTIFICATION_HELPER = "notifications";
    private static final String PERMISSION_HELPER = "permissions";
    private static final String USAGE_STATS_HELPER = "usage_stats";
    private static final String SHORTCUT_MANAGER_HELPER = "shortcut_manager";
    private static final String ACCOUNT_MANAGER_HELPER = "account_manager";
    private static final String SLICES_HELPER = "slices";
    private static final String PEOPLE_HELPER = "people";
    private static final String APP_LOCALES_HELPER = "app_locales";
    private static final String APP_GENDER_HELPER = "app_gender";
    private static final String COMPANION_HELPER = "companion";
    private static final String SYSTEM_GENDER_HELPER = "system_gender";
    private static final String NETWORK_POLICY_HELPER = "network_policy";
    private static final String DISPLAY_HELPER = "display";
    private static final String INPUT_HELPER = "input";
    private static final String WEAR_BACKUP_HELPER = "wear";
    private static final String DISPLAY_WINDOW_HELPER = "display_window";
    private static final String AUTHENTICATION_POLICY_HELPER = "authentication_policy";

    /**
     * Helpers that are enabled for "profile" users (such as work profile). See {@link
     * UserManager#isProfile()}. This is a subset of {@link #sEligibleHelpersForNonSystemUser}.
     */
    private static final Set<String> sEligibleHelpersForProfileUser =
            Sets.newArraySet(
                    PERMISSION_HELPER,
                    NOTIFICATION_HELPER,
                    SYNC_SETTINGS_HELPER,
                    APP_LOCALES_HELPER,
                    COMPANION_HELPER,
                    APP_GENDER_HELPER,
                    SYSTEM_GENDER_HELPER,
                    NETWORK_POLICY_HELPER,
                    DISPLAY_HELPER,
                    DISPLAY_WINDOW_HELPER,
                    AUTHENTICATION_POLICY_HELPER);

    /** Helpers that are enabled for full, non-system users. */
    private static final Set<String> sEligibleHelpersForNonSystemUser =
            SetUtils.union(sEligibleHelpersForProfileUser,
                    Sets.newArraySet(ACCOUNT_MANAGER_HELPER, USAGE_STATS_HELPER, PREFERRED_HELPER,
                            SHORTCUT_MANAGER_HELPER, INPUT_HELPER, WEAR_BACKUP_HELPER));

    /** Helpers that are enabled for SDK downgrade scenarios */
    private static final Set<String> sEligibleHelpersForDowngrade = Sets.newArraySet();

    private int mUserId = UserHandle.USER_SYSTEM;
    private boolean mIsProfileUser = false;
    private BackupRestoreEventLogger mLogger;
    private boolean mIsDowngradeRestore = false;
    private int mSourceSdk = -1;

    @Override
    public void onCreate(
            UserHandle user,
            @BackupDestination int backupDestination,
            @OperationType int operationType) {
        super.onCreate(user, backupDestination, operationType);
        mLogger = this.getBackupRestoreEventLogger();

        mUserId = user.getIdentifier();
        if (mUserId != UserHandle.USER_SYSTEM) {
            Context context = createContextAsUser(user, /* flags= */ 0);
            UserManager userManager = context.getSystemService(UserManager.class);
            mIsProfileUser = userManager.isProfile();
        }

        // Helpers are added later during onRestore for RESTORE operations, when the downgrade
        // feature is enabled.
        // We add them in onCreate when this is not the case.
        boolean addHelpersInOnCreate = !(Flags.enableRestoreAnyVersionSystemBackupAgent()
                && operationType == OperationType.RESTORE);

        if (addHelpersInOnCreate) {
            addEligibleHelpersForOperationType(operationType);
        }
    }

    @Override
    public void onFullBackup(FullBackupDataOutput data) throws IOException {
        // At present we don't back up anything
    }

    @Override
    public void onRestore(BackupDataInput data, int appVersionCode, ParcelFileDescriptor newState)
            throws IOException {
        if (!Flags.enableRestoreAnyVersionSystemBackupAgent() && (appVersionCode
                > Build.VERSION.SDK_INT)) {
            Slog.i(TAG, "RestoreAnyVersion disabled by flag, ignoring the data");
            return;
        }

        if (Flags.enableRestoreAnyVersionSystemBackupAgent()) {
            mIsDowngradeRestore = appVersionCode > Build.VERSION.SDK_INT;
            mSourceSdk = appVersionCode;
            // Add eligible helpers since we did not add them in onCreate for restore operations.
            addEligibleHelpersForOperationType(OperationType.RESTORE);
        }
        super.onRestore(data, appVersionCode, newState);
    }

    private void addEligibleHelpersForOperationType(@OperationType int operationType) {
        // Helpers for which we do both backup and restore
        addHelperIfEligibleForUser(
                SYNC_SETTINGS_HELPER, new AccountSyncSettingsBackupHelper(this, mUserId));
        addHelperIfEligibleForUser(PREFERRED_HELPER, new PreferredActivityBackupHelper(mUserId));
        addHelperIfEligibleForUser(NOTIFICATION_HELPER, new NotificationBackupHelper(mUserId));
        addHelperIfEligibleForUser(PERMISSION_HELPER, new PermissionBackupHelper(mUserId));
        addHelperIfEligibleForUser(USAGE_STATS_HELPER, new UsageStatsBackupHelper(mUserId));
        addHelperIfEligibleForUser(SHORTCUT_MANAGER_HELPER, new ShortcutBackupHelper(mUserId));
        addHelperIfEligibleForUser(ACCOUNT_MANAGER_HELPER, new AccountManagerBackupHelper(mUserId));
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_SLICES_DISABLED)) {
            addHelperIfEligibleForUser(SLICES_HELPER, new SliceBackupHelper(this));
        }
        addHelperIfEligibleForUser(PEOPLE_HELPER, new PeopleBackupHelper(mUserId));
        addHelperIfEligibleForUser(APP_LOCALES_HELPER, new AppSpecificLocalesBackupHelper(mUserId));
        addHelperIfEligibleForUser(APP_GENDER_HELPER,
                new AppGrammaticalGenderBackupHelper(mUserId));
        addHelperIfEligibleForUser(COMPANION_HELPER, new CompanionBackupHelper(mUserId));
        addHelperIfEligibleForUser(SYSTEM_GENDER_HELPER,
                new SystemGrammaticalGenderBackupHelper(mUserId));
        addHelperIfEligibleForUser(NETWORK_POLICY_HELPER, new NetworkPolicyBackupHelper(mUserId));
        addHelperIfEligibleForUser(DISPLAY_HELPER, new DisplayBackupHelper(mUserId));
        addHelperIfEligibleForUser(INPUT_HELPER, new InputBackupHelper(mUserId));
        addHelperIfEligibleForUser(DISPLAY_WINDOW_HELPER,
                new DisplayWindowSettingsBackupHelper(mUserId));
        addHelperIfEligibleForUser(AUTHENTICATION_POLICY_HELPER,
                new AuthenticationPolicyBackupHelper(mUserId));
        // Add Wear helper only if the device is a watch
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH)) {
            addHelperIfEligibleForUser(WEAR_BACKUP_HELPER, new WearBackupHelper());
        }
    }

    private void addHelperIfEligibleForUser(String keyPrefix, BackupHelperInternal helper) {
        if (Flags.enableRestoreAnyVersionSystemBackupAgent() && mIsDowngradeRestore) {
            if (!sEligibleHelpersForDowngrade.contains(keyPrefix)) {
                return;
            }
        }
        if (isHelperEligibleForUser(keyPrefix)) {
            addHelper(keyPrefix, helper);
            helper.setLogger(mLogger);
            if (Flags.enableRestoreAnyVersionSystemBackupAgent() && mSourceSdk > -1) {
                helper.setSourceVersion(mSourceSdk);
            }
        }
    }

    private boolean isHelperEligibleForUser(String keyPrefix) {
        // All helpers are eligible for the system user.
        if (mUserId == UserHandle.USER_SYSTEM) {
            return true;
        }

        // Profile users (such as work profile) have their own allow list.
        if (mIsProfileUser) {
            return sEligibleHelpersForProfileUser.contains(keyPrefix);
        }

        // Full, non-system users have their own allow list.
        return sEligibleHelpersForNonSystemUser.contains(keyPrefix);
    }
}
