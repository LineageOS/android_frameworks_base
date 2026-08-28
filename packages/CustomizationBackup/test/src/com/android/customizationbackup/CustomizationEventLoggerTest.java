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

import static com.android.customizationbackup.CustomizationEventLogger.DATA_TYPE_CLOCK_ASSET;
import static com.android.customizationbackup.CustomizationEventLogger.DATA_TYPE_CLOCK_DESCRIPTION;
import static com.android.customizationbackup.CustomizationEventLogger.DATA_TYPE_GENERAL_CLOCK;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.backup.BackupRestoreEventLogger;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.IOException;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CustomizationEventLoggerTest {

    @Mock private BackupRestoreEventLogger mMockLogger;

    private CustomizationEventLogger mEventLogger;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mEventLogger = new CustomizationEventLogger(mMockLogger);
    }

    @Test
    public void testOnBackupException_withMessage_logsProperly() {
        Exception e = new IOException("Disk full");
        mEventLogger.onBackupException(e);

        verify(mMockLogger)
                .logItemsBackupFailed(DATA_TYPE_GENERAL_CLOCK, 1, "IOException: Disk full");
    }

    @Test
    public void testOnBackupException_withoutMessage_logsClassName() {
        Exception e = new NullPointerException();

        mEventLogger.onBackupException(e);

        verify(mMockLogger)
                .logItemsBackupFailed(DATA_TYPE_GENERAL_CLOCK, 1, "NullPointerException");
    }

    @Test
    public void testOnRestoreException_logsProperly() {
        Exception e = new SecurityException("Access denied");

        mEventLogger.onRestoreException(e);

        verify(mMockLogger)
                .logItemsRestoreFailed(
                        DATA_TYPE_GENERAL_CLOCK, 1, "SecurityException: Access denied");
    }

    @Test
    public void testOnNoClockToBackup_logsZeroItems() {
        mEventLogger.onNoClockToBackup();

        verify(mMockLogger).logItemsBackedUp(DATA_TYPE_GENERAL_CLOCK, 0);
    }

    @Test
    public void testOnClockManagerNotAvailable_duringBackup_logsBackupFailure() {
        when(mMockLogger.getOperationType())
                .thenReturn(android.app.backup.BackupAnnotations.OperationType.BACKUP);

        mEventLogger.onClockManagerNotAvailable();

        verify(mMockLogger)
                .logItemsBackupFailed(DATA_TYPE_GENERAL_CLOCK, 1, "ClockManager is null");
    }

    @Test
    public void testOnClockManagerNotAvailable_duringRestore_logsRestoreFailure() {
        when(mMockLogger.getOperationType())
                .thenReturn(android.app.backup.BackupAnnotations.OperationType.RESTORE);

        mEventLogger.onClockManagerNotAvailable();

        verify(mMockLogger)
                .logItemsRestoreFailed(DATA_TYPE_GENERAL_CLOCK, 1, "ClockManager is null");
    }

    @Test
    public void testOnClockDescriptionMissing_logsFailure() {
        mEventLogger.onClockDescriptionMissing();

        verify(mMockLogger)
                .logItemsBackupFailed(
                        DATA_TYPE_CLOCK_DESCRIPTION, 1, "Clock description file missing");
    }

    @Test
    public void testOnClockAssetsMapNull_logsFailure() {
        mEventLogger.onClockAssetsMapNull();

        verify(mMockLogger)
                .logItemsBackupFailed(
                        DATA_TYPE_CLOCK_ASSET, 1, "Assets map is null but asset names exist");
    }

    @Test
    public void testOnClockAssetMissing_logsFailure() {
        mEventLogger.onClockAssetMissing("my_asset.png");

        verify(mMockLogger)
                .logItemsBackupFailed(DATA_TYPE_CLOCK_ASSET, 1, "Missing asset: my_asset.png");
    }

    @Test
    public void testOnClockDescriptionBackupSuccess_logsSuccess() {
        mEventLogger.onClockDescriptionBackupSuccess();

        verify(mMockLogger).logItemsBackedUp(DATA_TYPE_CLOCK_DESCRIPTION, 1);
    }

    @Test
    public void testOnClockAssetsBackupSuccess_logsSuccess() {
        mEventLogger.onClockAssetsBackupSuccess();

        verify(mMockLogger).logItemsBackedUp(DATA_TYPE_CLOCK_ASSET, 1);
    }

    @Test
    public void testOnRestoreSuccess_logsBothTypes() {
        mEventLogger.onRestoreSuccess();

        verify(mMockLogger).logItemsRestored(DATA_TYPE_CLOCK_DESCRIPTION, 1);
        verify(mMockLogger).logItemsRestored(DATA_TYPE_CLOCK_ASSET, 1);
    }
}
