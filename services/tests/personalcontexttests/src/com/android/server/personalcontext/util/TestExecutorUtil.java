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

package com.android.server.personalcontext.util;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;

import org.mockito.Mockito;

import java.util.concurrent.ScheduledExecutorService;

/** Util to create an ACE-friend executor. */
public class TestExecutorUtil {
    /** Creates an executor that executes tasks in-line, and never executes scheduled tasks. */
    public static ScheduledExecutorService buildInlineExecutor() {
        final ScheduledExecutorService mockExecutor = mock(ScheduledExecutorService.class);
        Mockito.doAnswer(invocation -> {
            final Runnable cmd = invocation.getArgument(0, Runnable.class);
            ExecutorUtils.markCurrentThreadAsExecutorThread(true);
            try {
                cmd.run();
            } finally {
                ExecutorUtils.markCurrentThreadAsExecutorThread(false);
            }
            return null;
        }).when(mockExecutor).execute(any());
        return mockExecutor;
    }
}
