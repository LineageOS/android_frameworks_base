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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.backup.BackupAnnotations;
import android.app.backup.BackupManager;
import android.app.backup.BackupRestoreEventLogger;
import android.app.backup.BackupRestoreEventLogger.DataTypeResult;
import android.app.backup.FullBackupDataOutput;
import android.app.customization.clock.ClockDescription;
import android.app.customization.clock.ClockInstance;
import android.app.customization.clock.ClockManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.util.ArrayMap;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CustomizationBackupAgentTest {

    @Rule public TemporaryFolder mTempFolder = new TemporaryFolder();

    @Mock private Context mMockContext;
    @Mock private ClockManager mMockClockManager;
    @Mock private BackupManager mMockBackupManager;
    @Mock private SharedPreferences mMockSharedPreferences;
    @Mock private SharedPreferences.Editor mMockEditor;
    @Mock private FullBackupDataOutput mMockBackupDataOutput;
    @Mock private ClockInstance mMockClockInstance;
    @Mock private ClockDescription mMockClockDescription;

    private TestCustomizationBackupAgent mAgent;
    private File mFilesDir;
    private CustomizationEventLogger mEventLogger;

    // A list to track which files the agent attempted to back up
    private List<String> mBackedUpFiles = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mFilesDir = mTempFolder.newFolder("files");

        // Set up SharedPreferences mocks
        when(mMockContext.getSharedPreferences(anyString(), anyInt()))
                .thenReturn(mMockSharedPreferences);
        when(mMockSharedPreferences.getString(anyString(), anyString()))
                .thenReturn(null); // Default to no previous backup
        when(mMockSharedPreferences.edit()).thenReturn(mMockEditor);
        when(mMockEditor.putString(anyString(), anyString())).thenReturn(mMockEditor);

        // Instantiate the test agent
        mAgent = new TestCustomizationBackupAgent();

        BackupRestoreEventLogger logger =
                new BackupRestoreEventLogger(BackupAnnotations.OperationType.BACKUP);
        mEventLogger = new CustomizationEventLogger(logger);

        // Inject dependencies
        injectField(mAgent, "mClockManager", mMockClockManager);
        injectField(mAgent, "mBackupManager", mMockBackupManager);
        injectField(mAgent, "mEventLogger", mEventLogger);
    }

    @After
    public void tearDown() {
        mBackedUpFiles.clear();
    }

    @Test
    public void testOnFullBackup_noClock_backsUpEmptySentinel() throws Exception {
        when(mMockClockManager.getClockInstance()).thenReturn(null);

        mAgent.onFullBackup(mMockBackupDataOutput);

        assertThat(mBackedUpFiles).contains(CustomizationBackupAgent.EMPTY_SENTINEL);
        assertThat(mBackedUpFiles).doesNotContain(CustomizationBackupAgent.CLOCK_DESCRIPTION_STAGE);
        // Verify Event Logger tracked the skip (0 items backed up)
        DataTypeResult result =
                getLoggingResult(
                        DATA_TYPE_GENERAL_CLOCK,
                        mEventLogger.getBackupRestoreLogger().getLoggingResults());
        assertThat(result).isNotNull();
        assertThat(result.getSuccessCount()).isEqualTo(0);
    }

    @Test
    public void testOnFullBackup_nullClockManager_logsErrorAndReturns() throws Exception {
        injectField(mAgent, "mClockManager", null);

        mAgent.onFullBackup(mMockBackupDataOutput);

        assertThat(mBackedUpFiles).isEmpty();
        DataTypeResult result =
                getLoggingResult(
                        DATA_TYPE_GENERAL_CLOCK,
                        mEventLogger.getBackupRestoreLogger().getLoggingResults());
        assertThat(result).isNotNull();
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors()).containsKey("ClockManager is null");
    }

    @Test
    public void testOnFullBackup_withChangedClock_backsUpDescriptionAndAssets() throws Exception {
        // Setup: Clock has changed (Last ID = null, Current ID = "clock_id")
        when(mMockSharedPreferences.getString(CustomizationBackupAgent.BACKUP_CLOCK_ID, null))
                .thenReturn(null);
        when(mMockClockInstance.getClockDescription()).thenReturn(mMockClockDescription);
        when(mMockClockDescription.getId()).thenReturn("clock_id");
        when(mMockClockManager.getClockInstance()).thenReturn(mMockClockInstance);
        // Mock the XML description file PFD
        File dummyXmlFile = mTempFolder.newFile("dummy_desc.xml");
        ParcelFileDescriptor dummyXmlPfd =
                ParcelFileDescriptor.open(dummyXmlFile, ParcelFileDescriptor.MODE_READ_ONLY);
        when(mMockClockManager.getClockDescriptionFile()).thenReturn(dummyXmlPfd);
        // Mock the Asset PNG PFD
        String assetName = "clock_asset_1.png";
        List<String> assetNames = new ArrayList<>();
        assetNames.add(assetName);
        when(mMockClockDescription.getAssetNames()).thenReturn(assetNames);
        File dummyAssetFile = mTempFolder.newFile("dummy_asset.png");
        ParcelFileDescriptor dummyAssetPfd =
                ParcelFileDescriptor.open(dummyAssetFile, ParcelFileDescriptor.MODE_READ_ONLY);
        Map<String, ParcelFileDescriptor> assetMap = new ArrayMap<>();
        assetMap.put(assetName, dummyAssetPfd);
        when(mMockClockInstance.getAssets()).thenReturn(assetMap);

        mAgent.onFullBackup(mMockBackupDataOutput);

        assertThat(mBackedUpFiles).contains(CustomizationBackupAgent.CLOCK_DESCRIPTION_STAGE);
        assertThat(mBackedUpFiles).contains(assetName);
        verify(mMockEditor).putString(CustomizationBackupAgent.BACKUP_CLOCK_ID, "clock_id");
        verify(mMockEditor).apply();
        // Verify Event Logger tracked successes
        List<DataTypeResult> logResults = mEventLogger.getBackupRestoreLogger().getLoggingResults();

        DataTypeResult descResult = getLoggingResult(DATA_TYPE_CLOCK_DESCRIPTION, logResults);
        assertThat(descResult).isNotNull();
        assertThat(descResult.getSuccessCount()).isEqualTo(1);

        DataTypeResult assetResult = getLoggingResult(DATA_TYPE_CLOCK_ASSET, logResults);
        assertThat(assetResult).isNotNull();
        assertThat(assetResult.getSuccessCount()).isEqualTo(1);
    }

    @Test
    public void testOnRestoreFinished_clearsStagingFilesButKeepsPrefs() throws Exception {
        // Swap to RESTORE mode logger for this specific test
        BackupRestoreEventLogger restoreLogger =
                new BackupRestoreEventLogger(BackupAnnotations.OperationType.RESTORE);
        mEventLogger = new CustomizationEventLogger(restoreLogger);
        injectField(mAgent, "mEventLogger", mEventLogger);

        File xmlStage = new File(mFilesDir, CustomizationBackupAgent.CLOCK_DESCRIPTION_STAGE);
        File assetStage = new File(mFilesDir, "clock_asset_1.png");
        File prefsFile =
                new File(mFilesDir, "customization_backup_prefs.xml"); // Standard prefs format
        new FileOutputStream(xmlStage).close();
        new FileOutputStream(assetStage).close();
        new FileOutputStream(prefsFile).close();

        // Note: Because we are writing empty dummy XML files, restoreClockDescriptionFromXml
        // will throw an internal XmlPullParserException, catch it, log an error, and return null.
        mAgent.onRestoreFinished();

        assertThat(xmlStage.exists()).isFalse();
        assertThat(assetStage.exists()).isFalse();
        assertThat(prefsFile.exists()).isTrue();
        verify(mMockEditor).putString(CustomizationBackupAgent.BACKUP_CLOCK_ID, "");
        verify(mMockEditor).apply();
        // Verify Event Logger captured the parsing/restore exception properly
        DataTypeResult result =
                getLoggingResult(
                        DATA_TYPE_GENERAL_CLOCK,
                        mEventLogger.getBackupRestoreLogger().getLoggingResults());
        assertThat(result).isNotNull();
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors())
                .containsKey("XmlPullParserException: No START_TAG found in XML");
    }

    @Test
    public void testOnRestoreFinished_nullClockManager_logsErrorAndReturns() throws Exception {
        BackupRestoreEventLogger restoreLogger =
                new BackupRestoreEventLogger(BackupAnnotations.OperationType.RESTORE);
        mEventLogger = new CustomizationEventLogger(restoreLogger);
        injectField(mAgent, "mEventLogger", mEventLogger);
        injectField(mAgent, "mClockManager", null);

        mAgent.onRestoreFinished();

        DataTypeResult result =
                getLoggingResult(
                        DATA_TYPE_GENERAL_CLOCK,
                        mEventLogger.getBackupRestoreLogger().getLoggingResults());
        assertThat(result).isNotNull();
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors()).containsKey("ClockManager is null");
    }

    @Test
    public void testOnFullBackup_maliciousAssetName_isSkipped() throws Exception {
        // Setup Clock
        when(mMockSharedPreferences.getString(CustomizationBackupAgent.BACKUP_CLOCK_ID, null))
                .thenReturn(null);
        when(mMockClockInstance.getClockDescription()).thenReturn(mMockClockDescription);
        when(mMockClockDescription.getId()).thenReturn("malicious_clock_id");
        when(mMockClockManager.getClockInstance()).thenReturn(mMockClockInstance);

        // Mock the XML description file PFD
        File dummyXmlFile = mTempFolder.newFile("dummy_desc.xml");
        ParcelFileDescriptor dummyXmlPfd =
                ParcelFileDescriptor.open(dummyXmlFile, ParcelFileDescriptor.MODE_READ_ONLY);
        when(mMockClockManager.getClockDescriptionFile()).thenReturn(dummyXmlPfd);

        // Setup malicious asset name
        String maliciousAssetName = "../shared_prefs/customization_backup_prefs.xml";
        List<String> assetNames = new ArrayList<>();
        assetNames.add(maliciousAssetName);
        when(mMockClockDescription.getAssetNames()).thenReturn(assetNames);

        File dummyAssetFile = mTempFolder.newFile("dummy_asset.png");
        ParcelFileDescriptor dummyAssetPfd =
                ParcelFileDescriptor.open(dummyAssetFile, ParcelFileDescriptor.MODE_READ_ONLY);
        Map<String, ParcelFileDescriptor> assetMap = new ArrayMap<>();
        assetMap.put(maliciousAssetName, dummyAssetPfd);
        when(mMockClockInstance.getAssets()).thenReturn(assetMap);

        // Execute the backup
        mAgent.onFullBackup(mMockBackupDataOutput);

        // Assert the description was backed up, but the malicious file was completely ignored.
        assertThat(mBackedUpFiles).contains(CustomizationBackupAgent.CLOCK_DESCRIPTION_STAGE);
        assertThat(mBackedUpFiles).doesNotContain(maliciousAssetName);
    }

    @Test
    public void testOnFullBackup_absolutePathAssetName_isSkipped() throws Exception {
        when(mMockSharedPreferences.getString(CustomizationBackupAgent.BACKUP_CLOCK_ID, null))
                .thenReturn(null);
        when(mMockClockInstance.getClockDescription()).thenReturn(mMockClockDescription);
        when(mMockClockDescription.getId()).thenReturn("clock_id");
        when(mMockClockManager.getClockInstance()).thenReturn(mMockClockInstance);

        File dummyXmlFile = mTempFolder.newFile("dummy_desc2.xml");
        ParcelFileDescriptor dummyXmlPfd =
                ParcelFileDescriptor.open(dummyXmlFile, ParcelFileDescriptor.MODE_READ_ONLY);
        when(mMockClockManager.getClockDescriptionFile()).thenReturn(dummyXmlPfd);

        // Setup malicious absolute path asset
        String absolutePathAsset = "/etc/passwd";
        List<String> assetNames = new ArrayList<>();
        assetNames.add(absolutePathAsset);
        when(mMockClockDescription.getAssetNames()).thenReturn(assetNames);

        File dummyAssetFile = mTempFolder.newFile("dummy_asset2.png");
        ParcelFileDescriptor dummyAssetPfd =
                ParcelFileDescriptor.open(dummyAssetFile, ParcelFileDescriptor.MODE_READ_ONLY);
        Map<String, ParcelFileDescriptor> assetMap = new ArrayMap<>();
        assetMap.put(absolutePathAsset, dummyAssetPfd);
        when(mMockClockInstance.getAssets()).thenReturn(assetMap);

        // Execute the backup
        mAgent.onFullBackup(mMockBackupDataOutput);

        // Assert
        assertThat(mBackedUpFiles).doesNotContain(absolutePathAsset);
    }

    @Test
    public void testOnFullBackup_exceptionDuringDescriptionBackup_closesDescriptionFd()
            throws Exception {
        // Setup: Clock hasn't changed (Last ID = "clock_id", Current ID = "clock_id")
        when(mMockSharedPreferences.getString(CustomizationBackupAgent.BACKUP_CLOCK_ID, null))
                .thenReturn("clock_id");
        when(mMockClockInstance.getClockDescription()).thenReturn(mMockClockDescription);
        when(mMockClockDescription.getId()).thenReturn("clock_id");
        when(mMockClockManager.getClockInstance()).thenReturn(mMockClockInstance);
        // Spy the XML description file PFD so we can verify .close()
        File dummyXmlFile = mTempFolder.newFile("dummy_desc.xml");
        ParcelFileDescriptor dummyXmlPfd =
                spy(ParcelFileDescriptor.open(dummyXmlFile, ParcelFileDescriptor.MODE_READ_ONLY));
        when(mMockClockManager.getClockDescriptionFile()).thenReturn(dummyXmlPfd);
        // Create an existing stage file so the agent skips the copy/AutoCloseInputStream step
        File stageFile = new File(mFilesDir, CustomizationBackupAgent.CLOCK_DESCRIPTION_STAGE);
        new FileOutputStream(stageFile).close();
        // Tell the agent to crash exactly when it tries to back up the description file
        mAgent.setThrowExceptionOnFileName(CustomizationBackupAgent.CLOCK_DESCRIPTION_STAGE);

        // Execute (The exception will be caught and logged internally by the agent)
        mAgent.onFullBackup(mMockBackupDataOutput);

        // Verify the finally block safely closed the PFD despite the runtime exception
        verify(dummyXmlPfd, atLeastOnce()).close();
        // Verify Event Logger captured the exception
        DataTypeResult result =
                getLoggingResult(
                        DATA_TYPE_GENERAL_CLOCK,
                        mEventLogger.getBackupRestoreLogger().getLoggingResults());
        assertThat(result).isNotNull();
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors())
                .containsKey("RuntimeException: Simulated exception to test finally block");
    }

    @Test
    public void testOnFullBackup_exceptionDuringAssetBackup_closesAssetFds() throws Exception {
        // Setup: Clock hasn't changed
        when(mMockSharedPreferences.getString(CustomizationBackupAgent.BACKUP_CLOCK_ID, null))
                .thenReturn("clock_id");
        when(mMockClockInstance.getClockDescription()).thenReturn(mMockClockDescription);
        when(mMockClockDescription.getId()).thenReturn("clock_id");
        when(mMockClockManager.getClockInstance()).thenReturn(mMockClockInstance);
        // Setup a valid description PFD so it passes the first backup phase
        File dummyXmlFile = mTempFolder.newFile("dummy_desc.xml");
        ParcelFileDescriptor dummyXmlPfd =
                ParcelFileDescriptor.open(dummyXmlFile, ParcelFileDescriptor.MODE_READ_ONLY);
        when(mMockClockManager.getClockDescriptionFile()).thenReturn(dummyXmlPfd);
        new FileOutputStream(new File(mFilesDir, CustomizationBackupAgent.CLOCK_DESCRIPTION_STAGE))
                .close();
        // Spy the Asset PNG PFD
        String assetName = "clock_asset_1.png";
        List<String> assetNames = new ArrayList<>();
        assetNames.add(assetName);
        when(mMockClockDescription.getAssetNames()).thenReturn(assetNames);
        File dummyAssetFile = mTempFolder.newFile("dummy_asset.png");
        ParcelFileDescriptor dummyAssetPfd =
                spy(ParcelFileDescriptor.open(dummyAssetFile, ParcelFileDescriptor.MODE_READ_ONLY));
        Map<String, ParcelFileDescriptor> assetMap = new ArrayMap<>();
        assetMap.put(assetName, dummyAssetPfd);
        when(mMockClockInstance.getAssets()).thenReturn(assetMap);
        // Create an existing asset stage file so the agent skips the copy step
        File stageAssetFile = new File(mFilesDir, assetName);
        new FileOutputStream(stageAssetFile).close();
        // Tell the agent to crash exactly when it tries to back up the asset
        mAgent.setThrowExceptionOnFileName(assetName);

        // Execute the backup
        mAgent.onFullBackup(mMockBackupDataOutput);

        // Verify the finally block safely closed the asset PFD despite the exception
        verify(dummyAssetPfd, atLeastOnce()).close();
        // Verify Event Logger captured the runtime exception
        DataTypeResult result =
                getLoggingResult(
                        DATA_TYPE_GENERAL_CLOCK,
                        mEventLogger.getBackupRestoreLogger().getLoggingResults());
        assertThat(result).isNotNull();
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors())
                .containsKey("RuntimeException: Simulated exception to test finally block");
    }

    /**
     * A test implementation of the agent that overrides Android Context lookups and intercepts the
     * final file streaming step.
     */
    private class TestCustomizationBackupAgent extends CustomizationBackupAgent {
        private String mExceptionTriggerFileName = null;

        public void setThrowExceptionOnFileName(String fileName) {
            mExceptionTriggerFileName = fileName;
        }

        @Override
        public Context getBaseContext() {
            return mMockContext;
        }

        @Override
        public File getFilesDir() {
            return mFilesDir;
        }

        @Override
        public SharedPreferences getSharedPreferences(String name, int mode) {
            return mMockSharedPreferences;
        }

        @Override
        protected void backupFile(File file, FullBackupDataOutput data) {
            if (file.getName().equals(mExceptionTriggerFileName)) {
                // Simulate a failure during the backup process
                throw new RuntimeException("Simulated exception to test finally block");
            }
            mBackedUpFiles.add(file.getName());
        }
    }

    /**
     * Helper method to inject mocked managers into private fields using reflection, bypassing the
     * need to call standard Context system services.
     */
    private void injectField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getSuperclass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    /** Helper to pull the specific logging result based on data type */
    private static DataTypeResult getLoggingResult(String dataType, List<DataTypeResult> results) {
        for (DataTypeResult result : results) {
            if ((result.getDataType()).equals(dataType)) {
                return result;
            }
        }
        return null;
    }
}
