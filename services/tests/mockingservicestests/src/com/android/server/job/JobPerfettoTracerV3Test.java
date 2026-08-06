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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.internal.FrameworksBaseInternedDataOuterClass.FrameworksBaseInternedData.ANDROID_JOB_NAME;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.JOB_ID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.JOB_NAME_IID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PENDING_DURATIONS_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PENDING_REASONS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.SOURCE_UID;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.os.PerfettoCategories;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import com.android.internal.dev.perfetto.sdk.PerfettoTrackEventBuilder;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

public final class JobPerfettoTracerV3Test {
    @ClassRule
    public static final SetFlagsRule.ClassRule mSetFlagsClassRule = new SetFlagsRule.ClassRule();
    @Rule
    public final SetFlagsRule mSetFlagsRule = mSetFlagsClassRule.createSetFlagsRule();

    private MockitoSession mMockingSession;

    private static final String TEST_EVENT_NAME = "test_event_v3";
    private static final String TEST_EVENT_NAME_NULLS = "test_event_v3_nulls";
    private static final long TEST_JOB_ID = 100L;
    private static final long TEST_SOURCE_UID = 200L;
    private static final int[] TEST_PENDING_REASONS = new int[]{1, 2};
    private static final long[] TEST_PENDING_DURATIONS = new long[]{500L, 1000L};

    @Before
    public void setUp() {
        mMockingSession = mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(com.android.internal.dev.perfetto.sdk.PerfettoTrace.class)
                .startMocking();
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    @Test
    @DisableFlags(com.android.server.job.Flags.FLAG_INTERN_JOB_NAMES_IN_PERFETTO)
    public void v3Tracer() {
        runV3TracerTest();
    }

    @Test
    @EnableFlags(com.android.server.job.Flags.FLAG_INTERN_JOB_NAMES_IN_PERFETTO)
    public void v3Tracer_interningEnabled() {
        runV3TracerTest();
    }

    private void runV3TracerTest() {
        final PerfettoTrackEventBuilder mockBuilderV3 =
                Mockito.mock(PerfettoTrackEventBuilder.class, Mockito.RETURNS_SELF);
        doReturn(mockBuilderV3)
                .when(() -> com.android.internal.dev.perfetto.sdk.PerfettoTrace.instant(
                        eq(PerfettoCategories.JOB_SCHEDULER_CATEGORY), anyString()));
        JobPerfettoTracer tracer = new JobPerfettoTracer.JobPerfettoTracerV3();

        JobPerfettoTracer event = tracer.startEvent(TEST_EVENT_NAME)
                .addField(JOB_ID, TEST_JOB_ID)
                .addField(SOURCE_UID, TEST_SOURCE_UID)
                .addIntArrayField(PENDING_REASONS, TEST_PENDING_REASONS)
                .addLongArrayField(PENDING_DURATIONS_MS, TEST_PENDING_DURATIONS);
        if (com.android.server.job.Flags.internJobNamesInPerfetto()) {
            event = event.addFieldWithInterning(JOB_NAME_IID, "interned_val",
                    ANDROID_JOB_NAME);
        }
        event.emit();

        InOrder inOrder = Mockito.inOrder(mockBuilderV3);

        inOrder.verify(mockBuilderV3).beginProto();
        inOrder.verify(mockBuilderV3).beginNested(JobPerfettoTracer.JOB_SCHEDULER_JOB_FIELD_ID);
        inOrder.verify(mockBuilderV3).addField(JOB_ID, TEST_JOB_ID);
        inOrder.verify(mockBuilderV3).addField(SOURCE_UID, TEST_SOURCE_UID);
        inOrder.verify(mockBuilderV3).addField(PENDING_REASONS, 1L);
        inOrder.verify(mockBuilderV3).addField(PENDING_REASONS, 2L);
        inOrder.verify(mockBuilderV3).addField(PENDING_DURATIONS_MS, 500L);
        inOrder.verify(mockBuilderV3).addField(PENDING_DURATIONS_MS, 1000L);
        if (com.android.server.job.Flags.internJobNamesInPerfetto()) {
            inOrder.verify(mockBuilderV3).addFieldWithInterning(JOB_NAME_IID, "interned_val",
                    ANDROID_JOB_NAME);
        }
        inOrder.verify(mockBuilderV3).endNested();
        inOrder.verify(mockBuilderV3).endProto();
        inOrder.verify(mockBuilderV3).emit();
    }

    @Test
    public void v3Tracer_nullArrayValuesHandledSafely() {
        final PerfettoTrackEventBuilder mockBuilderV3 =
                Mockito.mock(PerfettoTrackEventBuilder.class, Mockito.RETURNS_SELF);
        doReturn(mockBuilderV3)
                .when(() -> com.android.internal.dev.perfetto.sdk.PerfettoTrace.instant(
                        eq(PerfettoCategories.JOB_SCHEDULER_CATEGORY), anyString()));
        JobPerfettoTracer tracer = new JobPerfettoTracer.JobPerfettoTracerV3();

        tracer.startEvent(TEST_EVENT_NAME_NULLS)
                .addField(JOB_ID, TEST_JOB_ID)
                .addIntArrayField(PENDING_REASONS, null)
                .addLongArrayField(PENDING_DURATIONS_MS, null)
                .emit();

        InOrder inOrder = Mockito.inOrder(mockBuilderV3);
        inOrder.verify(mockBuilderV3).beginProto();
        inOrder.verify(mockBuilderV3).beginNested(JobPerfettoTracer.JOB_SCHEDULER_JOB_FIELD_ID);
        inOrder.verify(mockBuilderV3).addField(JOB_ID, TEST_JOB_ID);
        inOrder.verify(mockBuilderV3).endNested();
        inOrder.verify(mockBuilderV3).endProto();
        inOrder.verify(mockBuilderV3).emit();

        verify(mockBuilderV3, never()).addField(eq((long) PENDING_REASONS), anyLong());
        verify(mockBuilderV3, never()).addField(eq((long) PENDING_DURATIONS_MS), anyLong());
    }
}
