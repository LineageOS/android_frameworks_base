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

package com.android.server.am;

import static com.android.server.am.Flags.FLAG_ENABLE_GARBAGE_COLLECT_COMMAND_IN_ACTIVITY_MANAGER;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import static java.io.FileDescriptor.err;
import static java.io.FileDescriptor.in;
import static java.io.FileDescriptor.out;

import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;

/**
 * Test class for {@link ActivityManagerShellCommand}.
 *
 * Build/Install/Run:
 *  atest FrameworksMockingServicesTests:ActivityManagerShellCommandTest
 */
public class ActivityManagerShellCommandTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private ActivityManagerService mService;

    private ActivityManagerShellCommand mCommand;
    private final Binder mBinder = new Binder();
    private final ShellCallback mShellCallback = new ShellCallback();
    private final ResultReceiver mResultReceiver = new ResultReceiver(
            new Handler(Looper.getMainLooper()));
    private ByteArrayOutputStream mOutStream;
    private ByteArrayOutputStream mErrStream;
    private PrintWriter mOutWriter;
    private PrintWriter mErrWriter;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mOutStream = new ByteArrayOutputStream();
        mErrStream = new ByteArrayOutputStream();
        mOutWriter = new PrintWriter(new PrintStream(mOutStream));
        mErrWriter = new PrintWriter(new PrintStream(mErrStream));

        mCommand = spy(new ActivityManagerShellCommand(mService, false));
        doReturn(mOutWriter).when(mCommand).getOutPrintWriter();
        doReturn(mErrWriter).when(mCommand).getErrPrintWriter();
    }

    @After
    public void tearDown() throws Exception {
        mOutWriter.close();
        mErrWriter.close();
    }

    @Test
    @EnableFlags({FLAG_ENABLE_GARBAGE_COLLECT_COMMAND_IN_ACTIVITY_MANAGER})
    public void testRunGarbageCollect_exitsWithError_whenProcessIsNotFound() throws Exception {
        doReturn(null).when(mCommand).getProcessFromShell();

        String[] args = {"gc", "non.existent.process"};
        int result = mCommand.exec(mBinder, in, out, err, args, mShellCallback, mResultReceiver);

        assertEquals(-1, result);
    }

    @Test
    @EnableFlags({FLAG_ENABLE_GARBAGE_COLLECT_COMMAND_IN_ACTIVITY_MANAGER})
    public void testRunGarbageCollect_performsGc() throws Exception {
        ProcessRecord app = mock(ProcessRecord.class);

        app.mPid = 1234;
        doReturn(app).when(mCommand).getProcessFromShell();

        String[] args = {"gc", "com.android.test"};
        int result = mCommand.exec(mBinder, in, out, err, args, mShellCallback, mResultReceiver);

        assertEquals(0, result);
    }

    @Test
    @DisableFlags({FLAG_ENABLE_GARBAGE_COLLECT_COMMAND_IN_ACTIVITY_MANAGER})
    public void testRunGarbageCollect_isDisabledByFlag() throws Exception {
        String[] args = {"gc", "com.android.test"};
        int result = mCommand.exec(mBinder, in, out, err, args, mShellCallback, mResultReceiver);

        assertEquals(-1, result);
        verify(mCommand, never()).getProcessFromShell();

        mErrWriter.flush();
        String output = mErrStream.toString();
        assertTrue(output.contains("Error: Executing garbage collection not supported"));
    }

    @Test
    @EnableFlags({FLAG_ENABLE_GARBAGE_COLLECT_COMMAND_IN_ACTIVITY_MANAGER})
    public void testCapabilities_includesGc_whenFlagIsEnabled() {
        String[] args = {"capabilities"};
        mCommand.exec(mBinder, in, out, err, args, mShellCallback, mResultReceiver);

        mOutWriter.flush();
        String output = mOutStream.toString();
        boolean containsGcCapability = output.lines().anyMatch(line -> line.equals("gc"));
        assertTrue("Output should contain 'gc' capability", containsGcCapability);
    }

    @Test
    @DisableFlags({FLAG_ENABLE_GARBAGE_COLLECT_COMMAND_IN_ACTIVITY_MANAGER})
    public void testCapabilities_excludesGc_whenFlagIsDisabled() {
        String[] args = {"capabilities"};
        mCommand.exec(mBinder, in, out, err, args, mShellCallback, mResultReceiver);

        mOutWriter.flush();
        String output = mOutStream.toString();
        boolean containsGcCapability = output.lines().anyMatch(line -> line.equals("gc"));
        assertFalse("Output should not contain 'gc' capability", containsGcCapability);
    }
}
