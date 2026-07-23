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

/**
 * Log backup / restore related events using {@link BackupRestoreEventLogger}.
 */
public class CustomizationEventLogger {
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
        // TODO: Map exception to specific BackupRestoreError tags and log via mLogger
    }

    void onRestoreException(Exception exception) {
        // TODO: Map exception to specific BackupRestoreError tags and log via mLogger
    }
}
