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

package com.android.customizationbackup;

import android.app.backup.BackupManager;
import android.app.backup.BackupRestoreEventLogger;

import com.android.internal.annotations.VisibleForTesting;

/** Log backup / restore related events using {@link BackupRestoreEventLogger}. */
public class CustomizationEventLogger {

    // Telemetry Data Types
    @VisibleForTesting static final String DATA_TYPE_CLOCK_DESCRIPTION = "clock_description";
    @VisibleForTesting static final String DATA_TYPE_CLOCK_ASSET = "clock_asset";
    @VisibleForTesting static final String DATA_TYPE_GENERAL_CLOCK = "clock_general";

    private final BackupRestoreEventLogger mLogger;

    CustomizationEventLogger(BackupManager backupManager, CustomizationBackupAgent agent) {
        mLogger = backupManager.getBackupRestoreEventLogger(agent);
    }

    @VisibleForTesting
    CustomizationEventLogger(BackupRestoreEventLogger logger) {
        mLogger = logger;
    }

    public BackupRestoreEventLogger getBackupRestoreLogger() {
        return mLogger;
    }

    void onBackupException(Exception exception) {
        String errorMsg = getErrorMessage(exception);
        mLogger.logItemsBackupFailed(DATA_TYPE_GENERAL_CLOCK, 1, errorMsg);
    }

    void onRestoreException(Exception exception) {
        String errorMsg = getErrorMessage(exception);
        mLogger.logItemsRestoreFailed(DATA_TYPE_GENERAL_CLOCK, 1, errorMsg);
    }

    void onClockManagerNotAvailable() {
        if (mLogger.getOperationType() == android.app.backup.BackupAnnotations.OperationType.BACKUP) {
            mLogger.logItemsBackupFailed(DATA_TYPE_GENERAL_CLOCK, 1, "ClockManager is null");
        } else {
            mLogger.logItemsRestoreFailed(DATA_TYPE_GENERAL_CLOCK, 1, "ClockManager is null");
        }
    }

    void onNoClockToBackup() {
        // Logging 0 items backed up indicates a successful run where nothing needed backing up
        mLogger.logItemsBackedUp(DATA_TYPE_GENERAL_CLOCK, 0);
    }

    void onClockDescriptionMissing() {
        mLogger.logItemsBackupFailed(
                DATA_TYPE_CLOCK_DESCRIPTION, 1, "Clock description file missing");
    }

    void onClockAssetsMapNull() {
        mLogger.logItemsBackupFailed(
                DATA_TYPE_CLOCK_ASSET, 1, "Assets map is null but asset names exist");
    }

    void onClockAssetMissing(String assetName) {
        mLogger.logItemsBackupFailed(DATA_TYPE_CLOCK_ASSET, 1, "Missing asset: " + assetName);
    }

    void onClockDescriptionBackupSuccess() {
        mLogger.logItemsBackedUp(DATA_TYPE_CLOCK_DESCRIPTION, 1);
    }

    void onClockAssetsBackupSuccess() {
        mLogger.logItemsBackedUp(DATA_TYPE_CLOCK_ASSET, 1);
    }

    void onRestoreSuccess() {
        // Logging successful restore for both description and asset block
        mLogger.logItemsRestored(DATA_TYPE_CLOCK_DESCRIPTION, 1);
        mLogger.logItemsRestored(DATA_TYPE_CLOCK_ASSET, 1);
    }

    /**
     * Helper method to safely extract a meaningful error string from an Exception without exceeding
     * potential max string length limits in telemetry events.
     */
    private String getErrorMessage(Exception e) {
        if (e == null) {
            return "Unknown error";
        }
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }
        return e.getClass().getSimpleName() + ": " + message;
    }
}
