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

package com.android.server.grammaticalinflection;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertNull;
import static junit.framework.Assert.assertTrue;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import android.app.backup.BackupAnnotations;
import android.app.backup.BackupRestoreEventLogger;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

import android.platform.test.annotations.Presubmit;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.google.common.collect.Maps;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;


@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class GrammaticalInflectionBackupTest {
    private static final int DEFAULT_USER_ID = 0;
    private static final String DEFAULT_PACKAGE_NAME = "com.test.package.name";
    private static final String SYSTEM_GENDER_DATA_TYPE = "system_gender";

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock
    private PackageManager mMockPackageManager;
    @Mock
    private GrammaticalInflectionService mGrammaticalInflectionService;
    private BackupRestoreEventLogger mBackupLogger;
    private BackupRestoreEventLogger mRestoreLogger;

    private GrammaticalInflectionBackupHelper mBackupHelper;

    @Before
    public void setUp() throws Exception {
        mBackupHelper = new GrammaticalInflectionBackupHelper(
                null, mGrammaticalInflectionService, mMockPackageManager);
        mBackupLogger = new BackupRestoreEventLogger(BackupAnnotations.OperationType.BACKUP);
        mRestoreLogger = new BackupRestoreEventLogger(BackupAnnotations.OperationType.RESTORE);
    }

    @Test
    public void testBackupPayload_noAppsInstalled_returnsNull() {
        assertNull(mBackupHelper.getBackupPayload(DEFAULT_USER_ID));
    }

    @Test
    public void testBackupPayload_AppsInstalled_returnsGender()
            throws IOException, ClassNotFoundException {
        mockAppInstalled();
        mockGetApplicationGrammaticalGender(Configuration.GRAMMATICAL_GENDER_MASCULINE);

        HashMap<String, Integer> payload =
                readFromByteArray(mBackupHelper.getBackupPayload(DEFAULT_USER_ID));

        // verify the payload
        HashMap<String, Integer> expectationMap = new HashMap<>();
        expectationMap.put(DEFAULT_PACKAGE_NAME, Configuration.GRAMMATICAL_GENDER_MASCULINE);
        assertTrue(Maps.difference(payload, expectationMap).areEqual());
    }

    @Test
    public void testApplyPayload_onPackageAdded_setApplicationGrammaticalGender()
            throws IOException {
        mockAppInstalled();

        HashMap<String, Integer> testData = new HashMap<>();
        testData.put(DEFAULT_PACKAGE_NAME, Configuration.GRAMMATICAL_GENDER_NEUTRAL);
        mBackupHelper.stageAndApplyRestoredPayload(convertToByteArray(testData), DEFAULT_USER_ID);
        mBackupHelper.onPackageAdded(DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);

        verify(mGrammaticalInflectionService).setRequestedApplicationGrammaticalGender(
                eq(DEFAULT_PACKAGE_NAME),
                eq(DEFAULT_USER_ID),
                eq(Configuration.GRAMMATICAL_GENDER_NEUTRAL));
    }

    @Test
    public void testSystemBackupPayload_returnsGender()
            throws IOException, ClassNotFoundException {
        doReturn(Configuration.GRAMMATICAL_GENDER_MASCULINE).when(mGrammaticalInflectionService)
                .getSystemGrammaticalGender(eq(DEFAULT_USER_ID));

        int gender = convertByteArrayToInt(mBackupHelper.getSystemBackupPayload(DEFAULT_USER_ID,
                                               mBackupLogger));

        assertEquals(gender, Configuration.GRAMMATICAL_GENDER_MASCULINE);
        List<BackupRestoreEventLogger.DataTypeResult> results = mBackupLogger.getLoggingResults();
        assertEquals(1, results.size());
        assertEquals(SYSTEM_GENDER_DATA_TYPE, results.get(0).getDataType());
        assertEquals(1, results.get(0).getSuccessCount());
    }

    @Test
    public void testStageAndApplyRestoredPayload_badPayload_catchesException()
            throws Exception {
        byte[] badPayload = new byte[] { 1, 2, 3, 4, 5 };

        mBackupHelper.stageAndApplyRestoredPayload(badPayload, DEFAULT_USER_ID);
        mBackupHelper.onPackageAdded(DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        verify(mGrammaticalInflectionService, org.mockito.Mockito.never())
                .setRequestedApplicationGrammaticalGender(anyString(), anyInt(), anyInt());
    }

    @Test
    public void testSystemBackupPayload_nullLogger_returnsGender()
            throws IOException, ClassNotFoundException {
        doReturn(Configuration.GRAMMATICAL_GENDER_MASCULINE).when(mGrammaticalInflectionService)
                .getSystemGrammaticalGender(eq(DEFAULT_USER_ID));

        int gender = convertByteArrayToInt(mBackupHelper.getSystemBackupPayload(DEFAULT_USER_ID,
                                               null));

        assertEquals(gender, Configuration.GRAMMATICAL_GENDER_MASCULINE);
    }

    @Test
    public void testSystemBackupPayload_exception_logsBackupFailed()
            throws IOException, ClassNotFoundException {
        doThrow(new RuntimeException("Test Exception")).when(mGrammaticalInflectionService)
                .getSystemGrammaticalGender(eq(DEFAULT_USER_ID));

        byte[] payload = mBackupHelper.getSystemBackupPayload(DEFAULT_USER_ID, mBackupLogger);

        assertNull(payload);
        List<BackupRestoreEventLogger.DataTypeResult> results = mBackupLogger.getLoggingResults();
        assertEquals(1, results.size());
        assertEquals(SYSTEM_GENDER_DATA_TYPE, results.get(0).getDataType());
        assertEquals(1, results.get(0).getFailCount());
        assertTrue(results.get(0).getErrors().containsKey(RuntimeException.class.getSimpleName()));
    }

    @Test
    public void testSystemBackupPayload_nullLogger_exception_returnsNull()
            throws IOException, ClassNotFoundException {
        doThrow(new RuntimeException("Test Exception")).when(mGrammaticalInflectionService)
                .getSystemGrammaticalGender(eq(DEFAULT_USER_ID));

        byte[] payload = mBackupHelper.getSystemBackupPayload(DEFAULT_USER_ID, null);

        assertNull(payload);
    }

    @Test
    public void testApplySystemPayload_setSystemWideGrammaticalGender()
            throws IOException {
        mBackupHelper.applyRestoredSystemPayload(
                intToByteArray(Configuration.GRAMMATICAL_GENDER_NEUTRAL),
                DEFAULT_USER_ID, mRestoreLogger);

        verify(mGrammaticalInflectionService).setSystemWideGrammaticalGender(
                eq(Configuration.GRAMMATICAL_GENDER_NEUTRAL),
                eq(DEFAULT_USER_ID));
        List<BackupRestoreEventLogger.DataTypeResult> results = mRestoreLogger.getLoggingResults();
        assertEquals(1, results.size());
        assertEquals(SYSTEM_GENDER_DATA_TYPE, results.get(0).getDataType());
        assertEquals(1, results.get(0).getSuccessCount());
    }

    @Test
    public void testApplySystemPayload_nullLogger_success()
            throws IOException {
        mBackupHelper.applyRestoredSystemPayload(
                intToByteArray(Configuration.GRAMMATICAL_GENDER_NEUTRAL),
                DEFAULT_USER_ID, null);

        verify(mGrammaticalInflectionService).setSystemWideGrammaticalGender(
                eq(Configuration.GRAMMATICAL_GENDER_NEUTRAL),
                eq(DEFAULT_USER_ID));
    }

    @Test
    public void testApplySystemPayload_exception_logsRestoreFailed()
            throws IOException {
        doThrow(new RuntimeException("Test Exception")).when(mGrammaticalInflectionService)
                .setSystemWideGrammaticalGender(eq(Configuration.GRAMMATICAL_GENDER_NEUTRAL),
                    eq(DEFAULT_USER_ID));

        mBackupHelper.applyRestoredSystemPayload(
                intToByteArray(Configuration.GRAMMATICAL_GENDER_NEUTRAL), DEFAULT_USER_ID,
                    mRestoreLogger);

        List<BackupRestoreEventLogger.DataTypeResult> results = mRestoreLogger.getLoggingResults();
        assertEquals(1, results.size());
        assertEquals(SYSTEM_GENDER_DATA_TYPE, results.get(0).getDataType());
        assertEquals(1, results.get(0).getFailCount());
        assertTrue(results.get(0).getErrors().containsKey(RuntimeException.class.getSimpleName()));
    }

    @Test
    public void testApplySystemPayload_nullLogger_exception_doesNotThrow()
            throws IOException {
        doThrow(new RuntimeException("Test Exception")).when(mGrammaticalInflectionService)
                .setSystemWideGrammaticalGender(eq(Configuration.GRAMMATICAL_GENDER_NEUTRAL),
                    eq(DEFAULT_USER_ID));

        mBackupHelper.applyRestoredSystemPayload(
                intToByteArray(Configuration.GRAMMATICAL_GENDER_NEUTRAL), DEFAULT_USER_ID,
                    null);
    }

    @Test
    public void testOnPackageDataCleared_doesNotThrowException() {
        mBackupHelper.onPackageDataCleared();
    }

    @Test
    public void testOnPackageRemoved_doesNotThrowException() {
        mBackupHelper.onPackageRemoved();
    }

    private void mockAppInstalled() {
        ApplicationInfo dummyApp = new ApplicationInfo();
        dummyApp.packageName = DEFAULT_PACKAGE_NAME;
        doReturn(List.of(dummyApp)).when(mMockPackageManager)
                .getInstalledApplicationsAsUser(any(), anyInt());
    }

    private void mockGetApplicationGrammaticalGender(int grammaticalGender) {
        doReturn(grammaticalGender).when(mGrammaticalInflectionService)
                .getApplicationGrammaticalGender(
                        eq(DEFAULT_PACKAGE_NAME), eq(DEFAULT_USER_ID));
    }

    private byte[] convertToByteArray(HashMap<String, Integer> pkgGenderInfo) throws IOException{
        try (final ByteArrayOutputStream out = new ByteArrayOutputStream();
             final ObjectOutputStream objStream = new ObjectOutputStream(out)) {
            objStream.writeObject(pkgGenderInfo);
            return out.toByteArray();
        } catch (IOException e) {
            throw e;
        }
    }

    private HashMap<String, Integer> readFromByteArray(byte[] payload)
            throws IOException, ClassNotFoundException {
        HashMap<String, Integer> data;

        try (ByteArrayInputStream byteIn = new ByteArrayInputStream(payload);
             ObjectInputStream in = new ObjectInputStream(byteIn)) {
            data = (HashMap<String, Integer>) in.readObject();
        } catch (IOException | ClassNotFoundException e) {
            throw e;
        }
        return data;
    }

    private byte[] intToByteArray(final int gender) {
        ByteBuffer bb = ByteBuffer.allocate(4);
        bb.putInt(gender);
        return bb.array();
    }

    private int convertByteArrayToInt(byte[] intBytes) {
        ByteBuffer byteBuffer = ByteBuffer.wrap(intBytes);
        return byteBuffer.getInt();
    }
}
