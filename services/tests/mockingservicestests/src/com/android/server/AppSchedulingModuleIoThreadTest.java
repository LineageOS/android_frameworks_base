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

package com.android.server;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
@SmallTest
public final class AppSchedulingModuleIoThreadTest {

    @Test
    public void get_returnsThreadWithCorrectProperties() {
        AppSchedulingModuleIoThread thread = AppSchedulingModuleIoThread.get();
        assertThat(thread).isNotNull();
        assertThat(thread.getName()).isEqualTo(AppSchedulingModuleIoThread.THREAD_NAME);
        assertThat(Process.getThreadPriority(thread.getThreadId()))
                .isEqualTo(Process.THREAD_PRIORITY_DEFAULT);
    }

    @Test
    public void getHandlerAndExecutor_returnsNonNullAndValidObjects() {
        Handler handler = AppSchedulingModuleIoThread.getHandler();
        assertThat(handler).isNotNull();
        assertThat(handler.getLooper()).isEqualTo(AppSchedulingModuleIoThread.get().getLooper());

        Executor executor = AppSchedulingModuleIoThread.getExecutor();
        assertThat(executor).isNotNull();
    }

    @Test
    public void runsWork_executesOnSharedThread() throws Exception {
        Handler handler = AppSchedulingModuleIoThread.getHandler();
        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] ran = new boolean[1];

        handler.post(() -> {
            ran[0] = Thread.currentThread() == AppSchedulingModuleIoThread.get();
            latch.countDown();
        });

        assertWithMessage("Timed out waiting for handler runnable to execute")
                .that(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("Work did not run on the AppSchedulingModuleIoThread")
                .that(ran[0]).isTrue();
    }
}
