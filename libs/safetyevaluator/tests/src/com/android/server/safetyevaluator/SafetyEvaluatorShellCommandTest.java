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

package com.android.server.safetyevaluator;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.res.Resources;
import android.os.Binder;
import android.os.ParcelFileDescriptor;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;

/** Unit tests for {@link SafetyEvaluatorShellCommand}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluatorShellCommandTest {

    private SafetyEvaluatorManagerService mService;
    private SafetyEvaluatorShellCommand mShellCommand;

    @Before
    public void setUp() {
        Context mockContext = mock(Context.class);
        Resources mockResources = mock(Resources.class);
        when(mockContext.getResources()).thenReturn(mockResources);
        when(mockResources.getString(anyInt())).thenReturn("com.test.evaluator/.DefaultService");

        mService = new SafetyEvaluatorManagerService(mockContext);
        mShellCommand = new SafetyEvaluatorShellCommand(mService);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(SafetyEvaluatorManagerInternal.class);
    }

    private int exec(String... args) {
        try {
            File inFile = File.createTempFile("shell_in", ".tmp");
            File outFile = File.createTempFile("shell_out", ".tmp");
            File errFile = File.createTempFile("shell_err", ".tmp");

            try (ParcelFileDescriptor pfdIn =
                            ParcelFileDescriptor.open(
                                    inFile, ParcelFileDescriptor.MODE_READ_WRITE);
                    ParcelFileDescriptor pfdOut =
                            ParcelFileDescriptor.open(
                                    outFile, ParcelFileDescriptor.MODE_READ_WRITE);
                    ParcelFileDescriptor pfdErr =
                            ParcelFileDescriptor.open(
                                    errFile, ParcelFileDescriptor.MODE_READ_WRITE)) {
                return mShellCommand.exec(
                        new Binder(),
                        pfdIn.getFileDescriptor(),
                        pfdOut.getFileDescriptor(),
                        pfdErr.getFileDescriptor(),
                        args);
            } finally {
                inFile.delete();
                outFile.delete();
                errFile.delete();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testSetTemporaryService_invokesService() {
        int res =
                exec(
                        "set",
                        "temporary-service",
                        "0",
                        "com.example.evaluator/.TestService",
                        "30000");
        assertThat(res).isEqualTo(0);
        assertThat(mService.isTemporary(0)).isTrue();
        assertThat(mService.getServiceName(0)).isEqualTo("com.example.evaluator/.TestService");
    }

    @Test
    public void testResetTemporaryService_invokesService() {
        mService.setTemporaryService(0, "com.example.evaluator/.TestService", 30000);
        int res = exec("reset", "temporary-service", "0");
        assertThat(res).isEqualTo(0);
        assertThat(mService.isTemporary(0)).isFalse();
    }

    @Test
    public void testGetCurrentService_invokesService() {
        int res = exec("get", "current-service", "0");
        assertThat(res).isEqualTo(0);
        assertThat(mService.getServiceName(0)).isEqualTo("com.test.evaluator/.DefaultService");
    }

    @Test
    public void testGetDefaultService_invokesService() {
        int res = exec("get", "default-service", "0");
        assertThat(res).isEqualTo(0);
        assertThat(mService.getDefaultServiceName(0))
                .isEqualTo("com.test.evaluator/.DefaultService");
    }

    @Test
    public void testSetDefaultServiceEnabled_invokesService() {
        int res = exec("set", "default-service-enabled", "0", "false");
        assertThat(res).isEqualTo(0);
    }

    @Test
    public void testHelpCommand_returnsSuccess() {
        int res = exec("help");
        assertThat(res).isEqualTo(0);
    }

    @Test
    public void testInvalidCommand_returnsNonZero() {
        int res = exec("invalid_subcommand");
        assertThat(res).isNotEqualTo(0);
    }

    @Test
    public void testInvalidSetSubcommand_returnsNonZero() {
        int res = exec("set", "unknown_set_target");
        assertThat(res).isNotEqualTo(0);
    }
}
