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

package com.android.server.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class DataLeakPreventionEventReporterTest {

    private DataLeakPreventionEventReporter mReporter;
    private ExecutorService mExecutor;

    @Before
    public void setUp() throws Exception {
        mExecutor = Executors.newSingleThreadExecutor();
        mReporter = new DataLeakPreventionEventReporter(mExecutor);
    }

    @After
    public void tearDown() throws Exception {
        if (mExecutor != null) {
            mExecutor.shutdown();
        }
    }

    @Test
    public void testBuildAndReportEvent_executesEventBuilderOnExecutorThread() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        final boolean[] executed = {false};
        final Thread[] executionThread = {null};

        DataLeakPreventionEventReporter.EventBuilder builder =
                () -> {
                    executed[0] = true;
                    executionThread[0] = Thread.currentThread();
                    latch.countDown();
                    return null;
                };

        mReporter.buildAndReportEvent(builder);

        boolean completed = latch.await(2, TimeUnit.SECONDS);
        assertThat(completed).isTrue();
        assertThat(executed[0]).isTrue();
        assertThat(executionThread[0]).isNotEqualTo(Thread.currentThread());
    }
}
