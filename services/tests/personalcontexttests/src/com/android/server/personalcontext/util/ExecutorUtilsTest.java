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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

import android.os.Build;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.ExecutionException;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ExecutorUtilsTest {
    @Before
    public void setUp() {
        assumeTrue(Build.IS_DEBUGGABLE);
    }

    @Before
    @After
    public void cleanup() {
        ExecutorUtils.markCurrentThreadAsExecutorThread(false);
    }

    @Test
    public void testPlainThreadNotOnExecutor() {
        assertThat(ExecutorUtils.isOnExecutorThread()).isFalse();
    }

    @Test
    public void testExecutorThread() throws ExecutionException, InterruptedException {
        assertThat(ExecutorUtils.isOnExecutorThread()).isFalse();

        ExecutorUtils.createNewExecutor().submit(
                () -> assertThat(ExecutorUtils.isOnExecutorThread()).isTrue())
                .get();
    }

    @Test
    public void testMockExecutor() {
        assertThat(ExecutorUtils.isOnExecutorThread()).isFalse();

        TestExecutorUtil.buildInlineExecutor().execute(() ->
                assertThat(ExecutorUtils.isOnExecutorThread()).isTrue());

        assertThat(ExecutorUtils.isOnExecutorThread()).isFalse();
    }

    @Test
    public void testAssertions() throws ExecutionException, InterruptedException {
        assertThrows(
                ExecutorUtils.NotOnExecutorException.class, ExecutorUtils::assertOnExecutorThread);

        ExecutorUtils.createNewExecutor().submit(
                () -> ExecutorUtils.assertOnExecutorThread())
                .get();
    }
}
