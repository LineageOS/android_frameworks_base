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

import android.app.backup.BackupAgent;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupDataOutput;
import android.app.backup.BackupManager;
import android.app.backup.FullBackupDataOutput;
import android.os.ParcelFileDescriptor;
import android.util.Slog;

import java.io.IOException;

public class CustomizationBackupAgent extends BackupAgent {
    private static final String TAG = "CustomizationBackup";
    private static final boolean DEBUG = false;

    private BackupManager mBackupManager;
    private CustomizationEventLogger mEventLogger;

    @Override
    public void onCreate() {
        if (DEBUG) {
            Slog.v(TAG, "onCreate()");
        }

        mBackupManager = new BackupManager(getBaseContext());
        mEventLogger = new CustomizationEventLogger(mBackupManager, this);
    }

    @Override
    public void onBackup(ParcelFileDescriptor oldState, BackupDataOutput data,
            ParcelFileDescriptor newState) throws IOException {
        // TODO: Implement backup logic
    }

    @Override
    public void onRestore(BackupDataInput data, int appVersionCode,
            ParcelFileDescriptor newState) throws IOException {
        // TODO: Implement restore logic
    }

    @Override
    public void onFullBackup(FullBackupDataOutput data) throws IOException {
        // TODO: Implement full backup logic
        if (DEBUG) {
            Slog.v(TAG, "onFullBackup()");
        }
    }

    @Override
    public void onRestoreFinished() {
        // TODO: Implement restore finished logic
        if (DEBUG) {
            Slog.v(TAG, "onRestoreFinished()");
        }
    }
}
