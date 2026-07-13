/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.job;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.DeviceIdleManager;
import android.os.SystemClock;

import androidx.annotation.RequiresApi;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.FlakyTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.job.MockBiasJobService.TestEnvironment;
import com.android.server.job.MockBiasJobService.TestEnvironment.Event;

import libcore.junit.util.compat.CoreCompatChangeRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

@RequiresApi(24)
@RunWith(AndroidJUnit4.class)
public class BiasSchedulingTest {
    /** Environment that notifies of JobScheduler callbacks. */
    private static final TestEnvironment sTestEnvironment = TestEnvironment.getTestEnvironment();
    private static final int STARTING_JOB_ID = 100;
    private static final long MIN_LATENCY_MILLIS = TimeUnit.SECONDS.toMillis(2);
    private static final long DEADLINE = TimeUnit.SECONDS.toMillis(3);
    private static final long HIGHER_BIAS_JOB_DEADLINE_MS = TimeUnit.SECONDS.toMillis(4);
    private static final long WAIT_DURATION_MILLIS = TimeUnit.SECONDS.toMillis(10);
    /** Handle for the service which receives the execution callbacks from the JobScheduler. */
    private static ComponentName sJobServiceComponent;
    private JobScheduler mJobScheduler;

    // The system overrides the test app bias to be a minimum of FOREGROUND_SERVICE. We can
    // bypass that override by using a bias of at least bound foreground service.
    private static final int HIGH_BIAS = JobInfo.BIAS_BOUND_FOREGROUND_SERVICE + 1;
    private static final int LOW_BIAS = JobInfo.BIAS_BOUND_FOREGROUND_SERVICE;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        sTestEnvironment.setUp();
        sJobServiceComponent = new ComponentName(context, MockBiasJobService.class);
        mJobScheduler = context.getSystemService(JobScheduler.class);
        mJobScheduler.cancelAll();
        context.getSystemService(DeviceIdleManager.class).endIdle("BiasSchedulingTest");
    }

    @After
    public void tearDown() {
        mJobScheduler.cancelAll();
    }

    @FlakyTest(bugId = 293589359)
    @CoreCompatChangeRule.DisableCompatChanges({JobInfo.ENFORCE_MINIMUM_TIME_WINDOWS})
    @Test
    public void testLowerBiasJobPreempted() {
        scheduleJobs(JobConcurrencyManager.MAX_CONCURRENCY_LIMIT, STARTING_JOB_ID, LOW_BIAS);

        final int higherBiasJobId = STARTING_JOB_ID + JobConcurrencyManager.MAX_CONCURRENCY_LIMIT;
        JobInfo jobHigher = new JobInfo.Builder(higherBiasJobId, sJobServiceComponent)
                .setBias(HIGH_BIAS)
                .setMinimumLatency(MIN_LATENCY_MILLIS)
                .setOverrideDeadline(HIGHER_BIAS_JOB_DEADLINE_MS)
                .build();
        mJobScheduler.schedule(jobHigher);
        // Wait for jobHigher to preempt one of the lower bias jobs
        SystemClock.sleep(WAIT_DURATION_MILLIS);

        final Event jobHigherExecution = new Event(TestEnvironment.EVENT_START_JOB,
                higherBiasJobId);
        final ArrayList<Event> executedEvents = sTestEnvironment.getExecutedEvents();
        final boolean wasSomeJobPreempted = executedEvents.stream()
                .anyMatch(event -> event.event == TestEnvironment.EVENT_PREEMPT_JOB);

        assertTrue("No job was preempted.", wasSomeJobPreempted);
        assertTrue("Lower bias jobs were not preempted.",
                executedEvents.contains(jobHigherExecution));
    }

    @CoreCompatChangeRule.DisableCompatChanges({JobInfo.ENFORCE_MINIMUM_TIME_WINDOWS})
    @Test
    public void testHigherBiasJobNotPreempted() {
        scheduleJobs(JobConcurrencyManager.DEFAULT_CONCURRENCY_LIMIT, STARTING_JOB_ID, HIGH_BIAS);

        final int lowerBiasJobId =
                STARTING_JOB_ID + JobConcurrencyManager.DEFAULT_CONCURRENCY_LIMIT;
        JobInfo jobLower = new JobInfo.Builder(lowerBiasJobId, sJobServiceComponent)
                .setBias(LOW_BIAS)
                .setMinimumLatency(MIN_LATENCY_MILLIS)
                .setOverrideDeadline(DEADLINE)
                .build();
        mJobScheduler.schedule(jobLower);
        SystemClock.sleep(WAIT_DURATION_MILLIS);

        Event jobLowerExecution = new Event(TestEnvironment.EVENT_START_JOB, lowerBiasJobId);
        boolean wasLowerExecuted = sTestEnvironment.getExecutedEvents().contains(jobLowerExecution);
        assertFalse("Higher bias job was preempted.", wasLowerExecuted);
    }

    /**
     * Schedules a given number of jobs with a specific bias.
     *
     * @param numJobs       The number of jobs to schedule.
     * @param startingJobId The job ID to start from. The job IDs will be sequential from this
     *                      value.
     * @param bias          The bias to set for each job.
     */
    private void scheduleJobs(int numJobs, int startingJobId, int bias) {
        for (int i = 0; i < numJobs; ++i) {
            JobInfo job = new JobInfo.Builder(startingJobId + i, sJobServiceComponent)
                    .setBias(bias)
                    .setOverrideDeadline(0)
                    .build();
            mJobScheduler.schedule(job);
        }
    }
}
