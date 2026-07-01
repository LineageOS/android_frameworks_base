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

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.backup.BackupAnnotations.OperationType;
import android.app.backup.BackupRestoreEventLogger;
import android.app.backup.BackupRestoreEventLogger.DataTypeResult;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;
import android.security.authenticationpolicy.IAuthenticationPolicyService;
import android.util.Singleton;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.List;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class AuthenticationPolicyBackupHelperTest {
    private static final int USER_ID = 10;
    private static final String KEY_SETTINGS = "authentication_policy";
    private static final String DATA_TYPE_SETTINGS = "authentication_policy:settings";
    private static final String ERROR_SERVICE_UNAVAILABLE = "service_unavailable";
    private static final String ERROR_BACKUP_FAILURE = "backup_failure";
    private static final String ERROR_RESTORE_FAILURE = "restore_failure";

    @Rule
    public MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock
    private IAuthenticationPolicyService mService;

    private BackupRestoreEventLogger mBackupLogger;
    private BackupRestoreEventLogger mRestoreLogger;
    private AuthenticationPolicyBackupHelper mHelper;

    @Before
    public void setUp() {
        mBackupLogger = new BackupRestoreEventLogger(OperationType.BACKUP);
        mRestoreLogger = new BackupRestoreEventLogger(OperationType.RESTORE);
        mHelper = new AuthenticationPolicyBackupHelper(USER_ID, asSingleton(mService));
    }

    @Test
    public void testGetBackupPayload_success_logsSuccess() throws Exception {
        mHelper.setLogger(mBackupLogger);
        byte[] expectedPayload = new byte[]{1, 2, 3};
        when(mService.getBackupPayload(eq(UserHandle.of(USER_ID)))).thenReturn(expectedPayload);

        byte[] payload = mHelper.getBackupPayload(KEY_SETTINGS);

        assertThat(payload).isEqualTo(expectedPayload);

        List<DataTypeResult> results = mBackupLogger.getLoggingResults();
        assertThat(results).hasSize(1);
        DataTypeResult result = results.get(0);
        assertThat(result.getDataType()).isEqualTo(DATA_TYPE_SETTINGS);
        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(result.getFailCount()).isEqualTo(0);
    }

    @Test
    public void testGetBackupPayload_serviceNull_logsFailure() throws Exception {
        mHelper = new AuthenticationPolicyBackupHelper(USER_ID, asSingleton(null));
        mHelper.setLogger(mBackupLogger);

        byte[] payload = mHelper.getBackupPayload(KEY_SETTINGS);

        assertThat(payload).isNull();

        List<DataTypeResult> results = mBackupLogger.getLoggingResults();
        assertThat(results).hasSize(1);
        DataTypeResult result = results.get(0);
        assertThat(result.getDataType()).isEqualTo(DATA_TYPE_SETTINGS);
        assertThat(result.getSuccessCount()).isEqualTo(0);
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors()).containsEntry(ERROR_SERVICE_UNAVAILABLE, 1);
    }

    @Test
    public void testGetBackupPayload_exception_logsFailure() throws Exception {
        mHelper.setLogger(mBackupLogger);
        when(mService.getBackupPayload(eq(UserHandle.of(USER_ID))))
                .thenThrow(new RuntimeException("Test"));

        byte[] payload = mHelper.getBackupPayload(KEY_SETTINGS);

        assertThat(payload).isNull();

        List<DataTypeResult> results = mBackupLogger.getLoggingResults();
        assertThat(results).hasSize(1);
        DataTypeResult result = results.get(0);
        assertThat(result.getDataType()).isEqualTo(DATA_TYPE_SETTINGS);
        assertThat(result.getSuccessCount()).isEqualTo(0);
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors()).containsEntry(ERROR_BACKUP_FAILURE, 1);
    }

    @Test
    public void testApplyRestoredPayload_success_logsSuccess() throws Exception {
        mHelper.setLogger(mRestoreLogger);
        byte[] payload = new byte[]{1, 2, 3};

        mHelper.applyRestoredPayload(KEY_SETTINGS, payload);

        verify(mService).applyRestoredPayload(eq(payload), eq(UserHandle.of(USER_ID)));

        List<DataTypeResult> results = mRestoreLogger.getLoggingResults();
        assertThat(results).hasSize(1);
        DataTypeResult result = results.get(0);
        assertThat(result.getDataType()).isEqualTo(DATA_TYPE_SETTINGS);
        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(result.getFailCount()).isEqualTo(0);
    }

    @Test
    public void testApplyRestoredPayload_serviceNull_logsFailure() throws Exception {
        mHelper = new AuthenticationPolicyBackupHelper(USER_ID, asSingleton(null));
        mHelper.setLogger(mRestoreLogger);
        byte[] payload = new byte[]{1, 2, 3};

        mHelper.applyRestoredPayload(KEY_SETTINGS, payload);

        List<DataTypeResult> results = mRestoreLogger.getLoggingResults();
        assertThat(results).hasSize(1);
        DataTypeResult result = results.get(0);
        assertThat(result.getDataType()).isEqualTo(DATA_TYPE_SETTINGS);
        assertThat(result.getSuccessCount()).isEqualTo(0);
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors()).containsEntry(ERROR_SERVICE_UNAVAILABLE, 1);
    }

    @Test
    public void testApplyRestoredPayload_exception_logsFailure() throws Exception {
        mHelper.setLogger(mRestoreLogger);
        byte[] payload = new byte[]{1, 2, 3};
        doThrow(new RuntimeException("Test"))
                .when(mService)
                .applyRestoredPayload(eq(payload), eq(UserHandle.of(USER_ID)));

        mHelper.applyRestoredPayload(KEY_SETTINGS, payload);

        List<DataTypeResult> results = mRestoreLogger.getLoggingResults();
        assertThat(results).hasSize(1);
        DataTypeResult result = results.get(0);
        assertThat(result.getDataType()).isEqualTo(DATA_TYPE_SETTINGS);
        assertThat(result.getSuccessCount()).isEqualTo(0);
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors()).containsEntry(ERROR_RESTORE_FAILURE, 1);
    }

    private static <T> Singleton<T> asSingleton(T instance) {
        return new Singleton<T>() {
            @Override
            protected T create() {
                return instance;
            }
        };
    }
}
