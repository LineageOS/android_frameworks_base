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

package com.android.server.backup;

import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.UserIdInt;
import android.app.backup.BlobBackupHelper;
import android.app.backup.BackupRestoreEventLogger;
import android.app.backup.BackupRestoreEventLogger.BackupRestoreDataType;
import android.app.backup.BackupRestoreEventLogger.BackupRestoreError;
import android.content.Context;
import com.android.internal.annotations.VisibleForTesting;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.security.authenticationpolicy.IAuthenticationPolicyService;
import android.util.Singleton;
import android.util.Slog;

/**
 * Helper for backing up and restoring AuthenticationPolicyService settings.
 */
@Hide
public class AuthenticationPolicyBackupHelper extends BlobBackupHelper {
    private static final String TAG = "AuthenticationPolicyBackupHelper";

    private static final int BLOB_VERSION = 1;
    private static final String KEY_SETTINGS = "authentication_policy";

    @BackupRestoreDataType
    private static final String DATA_TYPE_SETTINGS = "authentication_policy:settings";
    @BackupRestoreError
    private static final String ERROR_SERVICE_UNAVAILABLE = "service_unavailable";
    @BackupRestoreError
    private static final String ERROR_BACKUP_FAILURE = "backup_failure";
    @BackupRestoreError
    private static final String ERROR_RESTORE_FAILURE = "restore_failure";

    @UserIdInt
    private final int mUserId;
    private final Singleton<IAuthenticationPolicyService> mService;

    public AuthenticationPolicyBackupHelper(@UserIdInt int userId) {
        this(userId, new Singleton<IAuthenticationPolicyService>() {
            @Override
            protected IAuthenticationPolicyService create() {
                return IAuthenticationPolicyService.Stub.asInterface(
                        ServiceManager.getService(Context.AUTHENTICATION_POLICY_SERVICE));
            }
        });
    }

    @VisibleForTesting
    public AuthenticationPolicyBackupHelper(
            @UserIdInt int userId, Singleton<IAuthenticationPolicyService> serviceSingleton) {
        super(BLOB_VERSION, KEY_SETTINGS);
        mUserId = userId;
        mService = serviceSingleton;
    }

    @Override
    @RequiresPermission(android.Manifest.permission.BACKUP)
    public byte[] getBackupPayload(String key) {
        if (KEY_SETTINGS.equals(key)) {
            final BackupRestoreEventLogger logger = getLogger();
            final IAuthenticationPolicyService service = mService.get();

            try {
                if (service != null) {
                    byte[] payload = service.getBackupPayload(UserHandle.of(mUserId));
                    if (logger != null) {
                        logger.logItemsBackedUp(DATA_TYPE_SETTINGS, /* count */ 1);
                    }
                    return payload;
                } else {
                    Slog.w(TAG, "AuthenticationPolicyService is not available for backup.");
                    if (logger != null) {
                        logger.logItemsBackupFailed(
                                DATA_TYPE_SETTINGS,
                                /* count */ 1,
                                ERROR_SERVICE_UNAVAILABLE);
                    }
                }
            } catch (Exception e) {
                Slog.e(TAG, "Error getting backup from AuthenticationPolicyService.", e);
                if (logger != null) {
                    logger.logItemsBackupFailed(
                            DATA_TYPE_SETTINGS,
                            /* count */ 1,
                            ERROR_BACKUP_FAILURE);
                }
            }
        }

        return null;
    }

    @Override
    @RequiresPermission(android.Manifest.permission.BACKUP)
    public void applyRestoredPayload(String key, byte[] payload) {
        if (KEY_SETTINGS.equals(key)) {
            final BackupRestoreEventLogger logger = getLogger();
            final IAuthenticationPolicyService service = mService.get();

            try {
                if (service != null) {
                    service.applyRestoredPayload(payload, UserHandle.of(mUserId));
                    if (logger != null) {
                        logger.logItemsRestored(DATA_TYPE_SETTINGS, /* count */ 1);
                    }
                } else {
                    Slog.w(TAG, "AuthenticationPolicyService is not available for restore.");
                    if (logger != null) {
                        logger.logItemsRestoreFailed(
                                DATA_TYPE_SETTINGS,
                                /* count */ 1,
                                ERROR_SERVICE_UNAVAILABLE);
                    }
                }
            } catch (Exception e) {
                Slog.e(TAG, "Error applying restored payload to AuthenticationPolicyService.", e);
                if (logger != null) {
                    logger.logItemsRestoreFailed(
                            DATA_TYPE_SETTINGS,
                            /* count */ 1,
                            ERROR_RESTORE_FAILURE);
                }
            }
        }
    }
}
