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

import android.annotation.NonNull;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.os.PerfettoCategories;

import com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.internal.dev.perfetto.sdk.PerfettoTrackEventBuilder;
import com.android.internal.util.FrameworkStatsLog;

/**
 * Wrapper class for Perfetto tracing to abstract away the v3 and non-v3 APIs.
 */
public abstract class JobPerfettoTracer {
    /**
     * The field ID for the JobSchedulerJob message in the Perfetto trace.
     * See {@code external/perfetto/protos/perfetto/trace/android/android_track_event.proto}.
     */
    static final long JOB_SCHEDULER_JOB_FIELD_ID = 2006L;

    /**
     * The generic name for JobScheduler events to avoid privacy leaks in the event name buffer.
     */
    public static final String JOB_SCHEDULER_EVENT_NAME = "JobSchedulerStateEvent";

    /**
     * Creates a new instance of the appropriate {@link JobPerfettoTracer} implementation.
     */
    public static JobPerfettoTracer create() {
        return new JobPerfettoTracer.JobPerfettoTracerV3();
    }

    /**
     * Starts a new instant event trace for a job.
     *
     * @param eventName The name of the event.
     * @return this The builder to add fields to the trace.
     */
    public abstract JobPerfettoTracer startEvent(String eventName);

    /**
     * Adds a field to the trace event.
     *
     * @param fieldId The ID of the field from {@code
     *     external/perfetto/protos/perfetto/trace/android/android_track_event.proto}.
     * @param value The value of the field.
     * @return this The builder to add more fields to the trace.
     */
    public abstract JobPerfettoTracer addField(long fieldId, long value);

    /**
     * Adds a field with string interning support to the trace event.
     *
     * @param fieldId        The field ID from {@code external/perfetto/protos/perfetto/trace/
     *                       android/android_track_event.proto}.
     * @param value          The string value of the field to be interned.
     * @param internedTypeId The interning type ID from {@code external/perfetto/protos/
     *                       perfetto/trace/interned_data/interned_data.proto}.
     * @return this The builder to add more fields to the trace.
     */
    public abstract JobPerfettoTracer addFieldWithInterning(
            long fieldId, String value, long internedTypeId);

    /**
     * Adds repeated int values to the trace event field.
     *
     * @param fieldId The ID of the field from {@code
     *     external/perfetto/protos/perfetto/trace/android/android_track_event.proto}.
     * @param values The array of int values of the field.
     * @return this The builder to add more fields to the trace.
     */
    public abstract JobPerfettoTracer addIntArrayField(long fieldId, @NonNull int[] values);

    /**
     * Adds repeated long values to the trace event field.
     *
     * @param fieldId The ID of the field from {@code
     *     external/perfetto/protos/perfetto/trace/android/android_track_event.proto}.
     * @param values The array of long values of the field.
     * @return this The builder to add more fields to the trace.
     */
    public abstract JobPerfettoTracer addLongArrayField(long fieldId, @NonNull long[] values);

    /**
     * Emits the trace event to the Perfetto buffer.
     */
    public abstract void emit();

    /**
     * Returns whether the JobScheduler Perfetto category is enabled.
     */
    @VisibleForTesting
    protected boolean isTraceEnabled() {
        return PerfettoCategories.JOB_SCHEDULER_CATEGORY.isEnabled();
    }

    // LINT.IfChange(InternalStopReason)
    /**
     * Maps {@code JobParameters.INTERNAL_STOP_REASON_*} constants to Perfetto protobuf enum
     * {@link AndroidJobSchedulerJob.InternalStopReason}.
     *
     * <p>Mapping Summary:
     * <ul>
     *   <li>Reasons 1..14 (CONSTRAINTS_NOT_SATISFIED through DEVICE_STATE_BATTERY_SAVER)
     *       match Java integer constants 1:1.
     *   <li>INTERNAL_STOP_REASON_UNKNOWN (-1) and invalid values map to 0 (UNKNOWN) to
     *       avoid 10-byte negative varints and ensure proto3 conformance.
     *   <li>INTERNAL_STOP_REASON_CANCELLED (0 in Java) is displaced to 15 in Proto so 0
     *       remains reserved for UNKNOWN while reasons 1..14 stay aligned with Java.
     * </ul>
     */
    public static int internalStopReasonToProto(int reason) {
        if (reason == JobParameters.INTERNAL_STOP_REASON_CANCELED) {
            return AndroidJobSchedulerJob.INTERNAL_STOP_REASON_CANCELLED;
        }
        // Note: Java value 0 (CANCELED) is displaced to 15 in Proto. If a new stop reason
        // (e.g. 15) is added to JobParameters:
        // 1. Assign the new enum constant the next available integer (16) in the proto.
        // 2. Add an explicit mapping branch here to avoid colliding with Proto's CANCELLED (15).
        if (reason >= JobParameters.INTERNAL_STOP_REASON_CONSTRAINTS_NOT_SATISFIED
                && reason <= JobParameters.INTERNAL_STOP_REASON_DEVICE_STATE_BATTERY_SAVER) {
            return reason;
        }
        return AndroidJobSchedulerJob.INTERNAL_STOP_REASON_UNKNOWN;
    }
    // CHECKSTYLE:OFF LineLength
    // LINT.ThenChange(
    //     /apex/jobscheduler/framework/java/android/app/job/JobParameters.java:InternalStopReason,
    //     /proto/tracing/frameworks_base_track_event.proto:InternalStopReason
    // )
    // CHECKSTYLE:ON LineLength

    // LINT.IfChange(BackoffPolicyMapping)
    /**
     * Maps JobInfo backoff policy constants to Proto enums.
     *
     * <p>Mapping Summary:
     * <ul>
     *   <li>EXPONENTIAL (1) matches Java 1:1.
     *   <li>LINEAR (0 in Java) is displaced to 2 in Proto to reserve 0 for UNKNOWN.
     *   <li>Unrecognized values map to 0 (UNKNOWN).
     * </ul>
     */
    public static int backoffPolicyToProto(int backoffPolicy) {
        // Note: Java value 0 (LINEAR) is displaced to 2 in Proto. If a new policy (e.g. value 2)
        // is added to JobInfo:
        // 1. Assign the new enum constant the next available integer (3) in the proto.
        // 2. Add an explicit mapping branch here to avoid colliding with Proto's LINEAR (2).
        if (backoffPolicy == JobInfo.BACKOFF_POLICY_LINEAR) {
            return AndroidJobSchedulerJob.BACKOFF_POLICY_LINEAR;
        }
        if (backoffPolicy == JobInfo.BACKOFF_POLICY_EXPONENTIAL) {
            return AndroidJobSchedulerJob.BACKOFF_POLICY_EXPONENTIAL;
        }
        return AndroidJobSchedulerJob.BACKOFF_POLICY_UNKNOWN;
    }
    // LINT.ThenChange(/proto/tracing/frameworks_base_track_event.proto:BackoffPolicy)

    // LINT.IfChange(StandbyBucketMapping)
    /**
     * Maps JobScheduler standby bucket indices to Proto enum values.
     *
     * <p>Mapping Summary:
     * <ul>
     *   <li>Indices 1..6 (WORKING_INDEX through EXEMPTED_INDEX) match Java 1:1.
     *   <li>ACTIVE_INDEX (0 in Java) is displaced to 7 in Proto to reserve 0 for UNKNOWN.
     *   <li>Invalid/unknown indices map to 0 (UNKNOWN).
     * </ul>
     */
    public static int standbyBucketToProto(int bucketIndex) {
        if (bucketIndex == JobSchedulerService.ACTIVE_INDEX) {
            return AndroidJobSchedulerJob.STANDBY_BUCKET_ACTIVE;
        }
        // Note: Java index 0 (ACTIVE) is displaced to 7 in Proto. If a new index (e.g. 7) is
        // added to JobSchedulerService:
        // 1. Assign the new enum constant the next available integer (8) in the proto.
        // 2. Add an explicit mapping branch here to avoid colliding with Proto's ACTIVE (7).
        if (bucketIndex >= JobSchedulerService.WORKING_INDEX
                && bucketIndex <= JobSchedulerService.EXEMPTED_INDEX) {
            return bucketIndex;
        }
        return AndroidJobSchedulerJob.STANDBY_BUCKET_UNKNOWN;
    }
    // CHECKSTYLE:OFF LineLength
    // LINT.ThenChange(
    //     /apex/jobscheduler/service/java/com/android/server/job/JobSchedulerService.java:StandbyBucketIndices,
    //     /proto/tracing/frameworks_base_track_event.proto:StandbyBucket
    // )
    // CHECKSTYLE:ON LineLength

    // LINT.IfChange(JobStateMapping)
    /**
     * Maps JobScheduler statsd state constants to Proto enum values.
     *
     * <p>Mapping Summary:
     * <ul>
     *   <li>States 1..3 (STARTED=1, SCHEDULED=2, CANCELLED=3) match Java 1:1.
     *   <li>FINISHED (0 in Java) is displaced to 4 in Proto to reserve 0 for UNKNOWN.
     *   <li>Unrecognized states map to 0 (UNKNOWN).
     * </ul>
     */
    public static int jobStateToProto(int statsdState) {
        if (statsdState == FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__FINISHED) {
            return AndroidJobSchedulerJob.JOB_STATE_FINISHED;
        }
        // Note: Java state 0 (FINISHED) is displaced to 4 in Proto. If a new state (e.g. 4) is
        // added to FrameworkStatsLog:
        // 1. Assign the new enum constant the next available integer (5) in the proto.
        // 2. Add an explicit mapping branch here to avoid colliding with Proto's FINISHED (4).
        if (statsdState >= FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__STARTED
                && statsdState <= FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__CANCELLED) {
            return statsdState;
        }
        return AndroidJobSchedulerJob.JOB_STATE_UNKNOWN;
    }
    // LINT.ThenChange(
    //     /proto/tracing/frameworks_base_track_event.proto:JobState
    // )

    static final class JobPerfettoTracerV3 extends JobPerfettoTracer {
        private PerfettoTrackEventBuilder mBuilder;

        @Override
        public JobPerfettoTracer startEvent(String eventName) {
            mBuilder = PerfettoTrace.instant(
                            PerfettoCategories.JOB_SCHEDULER_CATEGORY,
                            eventName)
                    .beginProto()
                    .beginNested(JOB_SCHEDULER_JOB_FIELD_ID);
            return this;
        }

        @Override
        public JobPerfettoTracer addField(long fieldId, long value) {
            if (mBuilder != null) {
                mBuilder.addField(fieldId, value);
            }
            return this;
        }

        @Override
        public JobPerfettoTracer addFieldWithInterning(
                long fieldId, String value, long internedTypeId) {
            if (mBuilder != null) {
                mBuilder.addFieldWithInterning(fieldId, value, internedTypeId);
            }
            return this;
        }

        @Override
        public JobPerfettoTracer addIntArrayField(long fieldId, @NonNull int[] values) {
            if (mBuilder != null && values != null) {
                for (int val : values) {
                    mBuilder.addField(fieldId, val);
                }
            }
            return this;
        }

        @Override
        public JobPerfettoTracer addLongArrayField(long fieldId, @NonNull long[] values) {
            if (mBuilder != null && values != null) {
                for (long val : values) {
                    mBuilder.addField(fieldId, val);
                }
            }
            return this;
        }

        @Override
        public void emit() {
            if (mBuilder != null) {
                mBuilder.endNested().endProto().emit();
            }
        }
    }
}
