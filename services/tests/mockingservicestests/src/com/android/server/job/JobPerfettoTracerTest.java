/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.app.job.JobInfo;
import android.app.job.JobParameters;

import com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob;
import com.android.internal.util.FrameworkStatsLog;

import org.junit.Test;

public final class JobPerfettoTracerTest {

    @Test
    public void testCreate_returnsNonNullTracer() {
        JobPerfettoTracer tracer = JobPerfettoTracer.create();

        // Due to the way the Perfetto class provides a static cache of the
        // runtime flag to check the state of the Perfetto API version, there is
        // no safe way to validate the distinction between JobPerfettoTracerV3
        // and JobPerfettoTracerLegacy versions of the object. Therefore, just
        // verify that the tracer is not null.
        assertNotNull("Tracer should not be null", tracer);

        try {
            // The fluent API of the tracer should be safe to call.
            tracer.startEvent("event")
                    .addField(1L, 1)
                    .addField(2L, 2L)
                    .emit();
        } catch (Exception e) {
            throw new AssertionError("Tracer methods should not throw exceptions", e);
        }
    }

    @Test
    public void testInternalStopReasonToProto() {
        // Displaced zero value
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_CANCELLED,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_CANCELED));

        // 1:1 range (1..14)
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_CONSTRAINTS_NOT_SATISFIED,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_CONSTRAINTS_NOT_SATISFIED));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_PREEMPT,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_PREEMPT));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_TIMEOUT,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_TIMEOUT));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_DEVICE_IDLE,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_DEVICE_IDLE));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_DEVICE_THERMAL,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_DEVICE_THERMAL));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_RESTRICTED_BUCKET,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_RESTRICTED_BUCKET));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_UNINSTALL,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_UNINSTALL));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_DATA_CLEARED,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_DATA_CLEARED));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_RTC_UPDATED,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_RTC_UPDATED));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_USER_UI_STOP,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_USER_UI_STOP));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_ANR,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_ANR));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_TIMEOUT_ABANDONED,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_TIMEOUT_ABANDONED));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_DEVICE_STATE_BATTERY_SAVER,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_DEVICE_STATE_BATTERY_SAVER));

        // Negative UNKNOWN and invalid out-of-bounds inputs default to 0 (UNKNOWN)
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_UNKNOWN,
                JobPerfettoTracer.internalStopReasonToProto(
                        JobParameters.INTERNAL_STOP_REASON_UNKNOWN));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_UNKNOWN,
                JobPerfettoTracer.internalStopReasonToProto(-99));
        assertEquals(AndroidJobSchedulerJob.INTERNAL_STOP_REASON_UNKNOWN,
                JobPerfettoTracer.internalStopReasonToProto(100));
    }

    @Test
    public void testJobStateToProto() {
        // Displaced zero value
        assertEquals(AndroidJobSchedulerJob.JOB_STATE_FINISHED,
                JobPerfettoTracer.jobStateToProto(
                        FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__FINISHED));

        // 1:1 range (1..3)
        assertEquals(AndroidJobSchedulerJob.JOB_STATE_STARTED,
                JobPerfettoTracer.jobStateToProto(
                        FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__STARTED));
        assertEquals(AndroidJobSchedulerJob.JOB_STATE_SCHEDULED,
                JobPerfettoTracer.jobStateToProto(
                        FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__SCHEDULED));
        assertEquals(AndroidJobSchedulerJob.JOB_STATE_CANCELLED,
                JobPerfettoTracer.jobStateToProto(
                        FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__CANCELLED));

        // Out-of-bounds inputs default to 0 (UNKNOWN)
        assertEquals(AndroidJobSchedulerJob.JOB_STATE_UNKNOWN,
                JobPerfettoTracer.jobStateToProto(-1));
        assertEquals(AndroidJobSchedulerJob.JOB_STATE_UNKNOWN,
                JobPerfettoTracer.jobStateToProto(99));
    }

    @Test
    public void testStandbyBucketToProto() {
        // Displaced zero value
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_ACTIVE,
                JobPerfettoTracer.standbyBucketToProto(JobSchedulerService.ACTIVE_INDEX));

        // 1:1 range (1..6)
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_WORKING_SET,
                JobPerfettoTracer.standbyBucketToProto(JobSchedulerService.WORKING_INDEX));
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_FREQUENT,
                JobPerfettoTracer.standbyBucketToProto(JobSchedulerService.FREQUENT_INDEX));
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_RARE,
                JobPerfettoTracer.standbyBucketToProto(JobSchedulerService.RARE_INDEX));
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_NEVER,
                JobPerfettoTracer.standbyBucketToProto(JobSchedulerService.NEVER_INDEX));
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_RESTRICTED,
                JobPerfettoTracer.standbyBucketToProto(JobSchedulerService.RESTRICTED_INDEX));
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_EXEMPTED,
                JobPerfettoTracer.standbyBucketToProto(JobSchedulerService.EXEMPTED_INDEX));

        // Out-of-bounds inputs default to 0 (UNKNOWN)
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_UNKNOWN,
                JobPerfettoTracer.standbyBucketToProto(-1));
        assertEquals(AndroidJobSchedulerJob.STANDBY_BUCKET_UNKNOWN,
                JobPerfettoTracer.standbyBucketToProto(99));
    }

    @Test
    public void testBackoffPolicyToProto() {
        // Displaced zero value
        assertEquals(AndroidJobSchedulerJob.BACKOFF_POLICY_LINEAR,
                JobPerfettoTracer.backoffPolicyToProto(JobInfo.BACKOFF_POLICY_LINEAR));

        // 1:1 match (1)
        assertEquals(AndroidJobSchedulerJob.BACKOFF_POLICY_EXPONENTIAL,
                JobPerfettoTracer.backoffPolicyToProto(JobInfo.BACKOFF_POLICY_EXPONENTIAL));

        // Out-of-bounds inputs default to 0 (UNKNOWN)
        assertEquals(AndroidJobSchedulerJob.BACKOFF_POLICY_UNKNOWN,
                JobPerfettoTracer.backoffPolicyToProto(-1));
        assertEquals(AndroidJobSchedulerJob.BACKOFF_POLICY_UNKNOWN,
                JobPerfettoTracer.backoffPolicyToProto(99));
    }
}
