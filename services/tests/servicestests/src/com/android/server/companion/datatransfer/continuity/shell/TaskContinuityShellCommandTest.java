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

package com.android.server.companion.datatransfer.continuity.shell;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.Binder;
import android.platform.test.annotations.Presubmit;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.FileDescriptor;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class TaskContinuityShellCommandTest {

    @Mock private HandoffShellCommand mMockHandoffShellCommand;
    @Mock private Binder mMockBinder;

    private TaskContinuityShellCommand mTaskContinuityShellCommand;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mTaskContinuityShellCommand = new TaskContinuityShellCommand(mMockHandoffShellCommand);
    }

    @Test
    public void testHandoffCommand_defersToHandoffShellCommand() {
        FileDescriptor in = FileDescriptor.in;
        FileDescriptor out = FileDescriptor.out;
        FileDescriptor err = FileDescriptor.err;

        when(mMockHandoffShellCommand.exec(any(), any(), any(), any(), any())).thenReturn(0);

        mTaskContinuityShellCommand.exec(mMockBinder, in, out, err, new String[]{"handoff"});

        verify(mMockHandoffShellCommand)
                .exec(eq(mMockBinder), eq(in), eq(out), eq(err), any(String[].class));
    }
}
