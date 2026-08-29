/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.server.job.controllers;

import static android.app.usage.UsageStatsManager.REASON_MAIN_DEFAULT;
import static android.app.usage.UsageStatsManager.REASON_MAIN_FORCED_BY_SYSTEM;
import static android.app.usage.UsageStatsManager.REASON_MAIN_PREDICTED;
import static android.app.usage.UsageStatsManager.REASON_MAIN_TIMEOUT;
import static android.app.usage.UsageStatsManager.REASON_MAIN_USAGE;
import static android.app.usage.UsageStatsManager.STANDBY_BUCKET_FREQUENT;
import static android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET;
import static android.text.format.DateUtils.HOUR_IN_MILLIS;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.JOB_ID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PENDING_DURATIONS_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PENDING_REASONS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PROC_STATE;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PROXY_UID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.SOURCE_UID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.STANDBY_BUCKET;
import static com.android.server.job.JobSchedulerService.ACTIVE_INDEX;
import static com.android.server.job.JobSchedulerService.EXEMPTED_INDEX;
import static com.android.server.job.JobSchedulerService.FREQUENT_INDEX;
import static com.android.server.job.JobSchedulerService.NEVER_INDEX;
import static com.android.server.job.JobSchedulerService.RARE_INDEX;
import static com.android.server.job.JobSchedulerService.RESTRICTED_INDEX;
import static com.android.server.job.JobSchedulerService.WORKING_INDEX;
import static com.android.server.job.JobSchedulerService.sElapsedRealtimeClock;
import static com.android.server.job.JobSchedulerService.standbyBucketToBucketIndex;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_BACKGROUND_NOT_RESTRICTED;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_BATTERY_NOT_LOW;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_CHARGING;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_CONNECTIVITY;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_CONTENT_TRIGGER;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_DEADLINE;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_DEVICE_NOT_DOZING;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_FLEXIBLE;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_IDLE;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_STORAGE_NOT_LOW;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_TIMING_DELAY;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_WITHIN_QUOTA;
import static com.android.server.job.controllers.JobStatus.NO_EARLIEST_RUNTIME;
import static com.android.server.job.controllers.JobStatus.NO_LATEST_RUNTIME;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobProtoEnums;
import android.app.job.JobScheduler;
import android.app.usage.UsageStatsManagerInternal;
import android.content.ComponentName;
import android.content.pm.PackageManagerInternal;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.ParcelDuration;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.MediaStore;
import android.util.ArrayMap;
import android.util.IndentingPrintWriter;
import android.util.Pair;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.util.IntPair;
import com.android.server.LocalServices;
import com.android.server.job.JobPerfettoTracer;
import com.android.server.job.JobSchedulerInternal;
import com.android.server.job.JobSchedulerService;
import com.android.server.job.restrictions.JobRestriction;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.StringWriter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
public class JobStatusTest {
    private static final double DELTA = 0.00001;
    private static final String TEST_PACKAGE = "job.test.package";
    private static final ComponentName TEST_JOB_COMPONENT = new ComponentName(TEST_PACKAGE, "test");
    private static final String SOURCE_PACKAGE = "com.android.frameworks.mockingservicestests";
    private static final int SOURCE_USER_ID = 0;

    private static final Uri IMAGES_MEDIA_URI = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    private static final Uri VIDEO_MEDIA_URI = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;

    private static final String TEST_TRACE_TAG = "test_trace_tag";
    private static final String TEST_DEBUG_TAG1 = "test_debug_tag1";
    private static final String TEST_DEBUG_TAG2 = "test_debug_tag2";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private JobSchedulerInternal mJobSchedulerInternal;
    @Mock
    private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private UsageStatsManagerInternal mUsageStatsManagerInternal;
    private MockitoSession mMockingSession;

    @Before
    public void setUp() throws Exception {
        mMockingSession = mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(LocalServices.class)
                .mockStatic(FrameworkStatsLog.class)
                .startMocking();
        doReturn(mJobSchedulerInternal)
                .when(() -> LocalServices.getService(JobSchedulerInternal.class));
        doReturn(mPackageManagerInternal)
                .when(() -> LocalServices.getService(PackageManagerInternal.class));
        doReturn(mUsageStatsManagerInternal)
                .when(() -> LocalServices.getService(UsageStatsManagerInternal.class));
        JobSchedulerService.sUsageStatsManagerInternal = mUsageStatsManagerInternal;

        // Freeze the clocks at this moment in time
        JobSchedulerService.sSystemClock =
                Clock.fixed(Clock.systemUTC().instant(), ZoneOffset.UTC);
        JobSchedulerService.sUptimeMillisClock =
                Clock.fixed(SystemClock.uptimeClock().instant(), ZoneOffset.UTC);
        sElapsedRealtimeClock =
                Clock.fixed(SystemClock.elapsedRealtimeClock().instant(), ZoneOffset.UTC);
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    private static void assertEffectiveBucketForMediaExemption(JobStatus jobStatus,
            boolean exemptionGranted) {
        assertEffectiveBucketForMediaExemption(jobStatus, exemptionGranted,
                /* allowRestrictedWithResonTimeout= */ true);
    }

    private static void assertEffectiveBucketForMediaExemption(JobStatus jobStatus,
            boolean exemptionGranted, boolean allowRestrictedWithResonTimeout) {
        final ArrayMap<Pair<Integer, Integer>, Integer> effectiveBucket = new ArrayMap<>();
        effectiveBucket.put(new Pair<>(ACTIVE_INDEX, REASON_MAIN_DEFAULT), ACTIVE_INDEX);
        effectiveBucket.put(new Pair<>(WORKING_INDEX, REASON_MAIN_USAGE), WORKING_INDEX);
        effectiveBucket.put(new Pair<>(FREQUENT_INDEX, REASON_MAIN_USAGE),
                exemptionGranted ? WORKING_INDEX : FREQUENT_INDEX);
        effectiveBucket.put(new Pair<>(RARE_INDEX, REASON_MAIN_TIMEOUT),
                exemptionGranted ? WORKING_INDEX : RARE_INDEX);
        effectiveBucket.put(new Pair<>(NEVER_INDEX, REASON_MAIN_DEFAULT), NEVER_INDEX);
        effectiveBucket.put(new Pair<>(RESTRICTED_INDEX, REASON_MAIN_TIMEOUT),
                (exemptionGranted && allowRestrictedWithResonTimeout)
                        ? WORKING_INDEX : RESTRICTED_INDEX);
        effectiveBucket.put(new Pair<>(RESTRICTED_INDEX, REASON_MAIN_FORCED_BY_SYSTEM),
                RESTRICTED_INDEX);
        for (int i = 0; i < effectiveBucket.size(); i++) {
            jobStatus.setStandbyBucket(effectiveBucket.keyAt(i).first,
                    effectiveBucket.keyAt(i).second);
            assertEquals(effectiveBucket.valueAt(i).intValue(),
                    jobStatus.getEffectiveStandbyBucket());
        }
    }

    @Test
    public void testApplyBasicPiiFilters_email() {
        assertEquals("[EMAIL]", JobStatus.applyBasicPiiFilters("test@email.com"));
        assertEquals("[EMAIL]", JobStatus.applyBasicPiiFilters("test+plus@email.com"));
        assertEquals("[EMAIL]", JobStatus.applyBasicPiiFilters("t.e_st+plus-minus@email.com"));

        assertEquals("prefix:[EMAIL]", JobStatus.applyBasicPiiFilters("prefix:test@email.com"));

        assertEquals("not-an-email", JobStatus.applyBasicPiiFilters("not-an-email"));
    }

    @Test
    public void testApplyBasicPiiFilters_mixture() {
        assertEquals("[PHONE]:[EMAIL]",
                JobStatus.applyBasicPiiFilters("123-456-7890:test+plus@email.com"));
        assertEquals("prefix:[PHONE]:[EMAIL]",
                JobStatus.applyBasicPiiFilters("prefix:123-456-7890:test+plus@email.com"));
    }

    @Test
    public void testApplyBasicPiiFilters_phone() {
        assertEquals("[PHONE]", JobStatus.applyBasicPiiFilters("123-456-7890"));
        assertEquals("[PHONE]", JobStatus.applyBasicPiiFilters("+1-234-567-8900"));

        assertEquals("prefix:[PHONE]", JobStatus.applyBasicPiiFilters("prefix:123-456-7890"));

        assertEquals("not-a-phone-number", JobStatus.applyBasicPiiFilters("not-a-phone-number"));
    }

    @Test
    public void testCanRunInBatterySaver_regular() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        JobStatus job = createJobStatus(jobInfo);
        assertFalse(job.canRunInBatterySaver());
        job.disallowRunInBatterySaverAndDoze();
        assertFalse(job.canRunInBatterySaver());
    }

    @Test
    public void testCanRunInBatterySaver_expedited() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setExpedited(true)
                        .build();
        JobStatus job = createJobStatus(jobInfo);
        markExpeditedQuotaApproved(job, true);
        assertTrue(job.canRunInBatterySaver());
        job.disallowRunInBatterySaverAndDoze();
        assertFalse(job.canRunInBatterySaver());

        // Reset the job
        job = createJobStatus(jobInfo);
        markExpeditedQuotaApproved(job, true);
        spyOn(job);
        when(job.shouldTreatAsExpeditedJob()).thenReturn(false);
        job.startedAsExpeditedJob = true;
        assertTrue(job.canRunInBatterySaver());
        job.disallowRunInBatterySaverAndDoze();
        assertFalse(job.canRunInBatterySaver());
    }

    @Test
    public void testCanRunInBatterySaver_userInitiated() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setUserInitiated(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
        JobStatus job = createJobStatus(jobInfo);
        assertTrue(job.canRunInBatterySaver());
        // User-initiated privilege should trump bs & doze requirement.
        job.disallowRunInBatterySaverAndDoze();
        assertTrue(job.canRunInBatterySaver());
    }

    @Test
    public void testCanRunInDoze_regular() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        JobStatus job = createJobStatus(jobInfo);
        assertFalse(job.canRunInDoze());
        job.disallowRunInBatterySaverAndDoze();
        assertFalse(job.canRunInDoze());
    }

    @Test
    public void testCanRunInDoze_expedited() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setExpedited(true)
                        .build();
        JobStatus job = createJobStatus(jobInfo);
        markExpeditedQuotaApproved(job, true);
        assertTrue(job.canRunInDoze());
        job.disallowRunInBatterySaverAndDoze();
        assertFalse(job.canRunInDoze());

        // Reset the job
        job = createJobStatus(jobInfo);
        markExpeditedQuotaApproved(job, true);
        spyOn(job);
        when(job.shouldTreatAsExpeditedJob()).thenReturn(false);
        job.startedAsExpeditedJob = true;
        assertTrue(job.canRunInDoze());
        job.disallowRunInBatterySaverAndDoze();
        assertFalse(job.canRunInDoze());
    }

    @Test
    public void testCanRunInDoze_userInitiated() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setUserInitiated(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
        JobStatus job = createJobStatus(jobInfo);
        assertTrue(job.canRunInDoze());
        // User-initiated privilege should trump bs & doze requirement.
        job.disallowRunInBatterySaverAndDoze();
        assertTrue(job.canRunInDoze());
    }

    @Test
    public void testFlexibleConstraintCounts() {
        JobStatus js = createJobStatus(new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setUserInitiated(false)
                .build());

        js.setNumAppliedFlexibleConstraints(3);
        js.setNumDroppedFlexibleConstraints(2);
        assertEquals(3, js.getNumAppliedFlexibleConstraints());
        assertEquals(2, js.getNumDroppedFlexibleConstraints());
        assertEquals(1, js.getNumRequiredFlexibleConstraints());
    }

    @Test
    public void testGetFilteredDebugTags() {
        final JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .addDebugTag("test@email.com")
                .addDebugTag("123-456-7890")
                .addDebugTag("random")
                .build();
        JobStatus job = createJobStatus(jobInfo);
        String[] expected = new String[]{"[EMAIL]", "[PHONE]", "random"};
        String[] result = job.getFilteredDebugTags();
        Arrays.sort(expected);
        Arrays.sort(result);
        assertArrayEquals(expected, result);
    }

    @Test
    public void testGetFilteredTraceTag() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setTraceTag("test@email.com")
                .build();
        JobStatus job = createJobStatus(jobInfo);
        assertEquals("[EMAIL]", job.getFilteredTraceTag());

        jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setTraceTag("123-456-7890")
                .build();
        job = createJobStatus(jobInfo);
        assertEquals("[PHONE]", job.getFilteredTraceTag());

        jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setTraceTag("random")
                .build();
        job = createJobStatus(jobInfo);
        assertEquals("random", job.getFilteredTraceTag());
    }

    @Test
    public void testIsUserVisibleJob() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setUserInitiated(false)
                .build();
        JobStatus job = createJobStatus(jobInfo);

        assertFalse(job.isUserVisibleJob());

        // User-initiated jobs are always user-visible unless they've been demoted.
        jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setUserInitiated(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build();
        job = createJobStatus(jobInfo);

        assertTrue(job.isUserVisibleJob());

        job.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        assertFalse(job.isUserVisibleJob());

        job.startedAsUserInitiatedJob = true;
        assertTrue(job.isUserVisibleJob());

        job.startedAsUserInitiatedJob = false;
        assertFalse(job.isUserVisibleJob());
    }

    @Test
    public void testMediaBackupExemption_lateConstraint() {
        final JobInfo.Builder triggerContentJobBuilder = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .addTriggerContentUri(new JobInfo.TriggerContentUri(IMAGES_MEDIA_URI, 0))
                .setOverrideDeadline(HOUR_IN_MILLIS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        when(mJobSchedulerInternal.getCloudMediaProviderPackage(eq(0))).thenReturn(TEST_PACKAGE);
        assertEffectiveBucketForMediaExemption(
                createJobStatus(triggerContentJobBuilder.build()), false);

        // High priority job from the cloud media package should be exempted.
        triggerContentJobBuilder.setPriority(JobInfo.PRIORITY_HIGH);
        assertEffectiveBucketForMediaExemption(
                createJobStatus(triggerContentJobBuilder.build()), true);
    }

    @Test
    public void testMediaBackupExemption_noConnectivityConstraint() {
        final JobInfo.Builder triggerContentJobBuilder = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .addTriggerContentUri(new JobInfo.TriggerContentUri(IMAGES_MEDIA_URI, 0));

        when(mJobSchedulerInternal.getCloudMediaProviderPackage(eq(0))).thenReturn(TEST_PACKAGE);
        assertEffectiveBucketForMediaExemption(
                createJobStatus(triggerContentJobBuilder.build()), false);

        triggerContentJobBuilder.setPriority(JobInfo.PRIORITY_HIGH);
        // High priority job from the cloud media package should be exempted.
        assertEffectiveBucketForMediaExemption(
                createJobStatus(triggerContentJobBuilder.setPriority(JobInfo.PRIORITY_HIGH)
                        .build()), true);
    }

    @Test
    public void testMediaBackupExemption_noContentTriggerConstraint() {
        final JobInfo.Builder networkJobBuilder = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        when(mJobSchedulerInternal.getCloudMediaProviderPackage(eq(0))).thenReturn(TEST_PACKAGE);

        assertEffectiveBucketForMediaExemption(createJobStatus(networkJobBuilder.build()), false);
        networkJobBuilder.setPriority(JobInfo.PRIORITY_HIGH);
        // High priority job from the cloud media package should be exempted.
        assertEffectiveBucketForMediaExemption(createJobStatus(networkJobBuilder.build()), true);
    }

    @Test
    public void testMediaBackupExemption_wrongSourcePackage() {
        final JobInfo networkContentJob = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .setPriority(JobInfo.PRIORITY_HIGH)
                .build();
        when(mJobSchedulerInternal.getCloudMediaProviderPackage(eq(0)))
                .thenReturn("not.test.package");
        assertEffectiveBucketForMediaExemption(createJobStatus(networkContentJob), false);
    }

    @Test
    public void testMediaBackupExemption_nonEligibleUri() {
        final Uri nonEligibleUri = MediaStore.AUTHORITY_URI.buildUpon()
                .appendPath("any_path").build();
        final JobInfo.Builder networkContentJobBuilder = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .addTriggerContentUri(new JobInfo.TriggerContentUri(IMAGES_MEDIA_URI, 0))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(nonEligibleUri, 0))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        when(mJobSchedulerInternal.getCloudMediaProviderPackage(eq(0))).thenReturn(TEST_PACKAGE);

        assertEffectiveBucketForMediaExemption(
                createJobStatus(networkContentJobBuilder.build()), false);
        networkContentJobBuilder.setPriority(JobInfo.PRIORITY_HIGH);
        assertEffectiveBucketForMediaExemption(
                createJobStatus(networkContentJobBuilder.build()), true);
    }

    @Test
    public void testMediaBackupExemption_priority() {
        when(mJobSchedulerInternal.getCloudMediaProviderPackage(eq(0)))
                .thenReturn(TEST_PACKAGE);
        final JobInfo.Builder jobBuilder = new JobInfo.Builder(42, TEST_JOB_COMPONENT);

        // DEFAULT job priority.
        assertEffectiveBucketForMediaExemption(createJobStatus(jobBuilder.build()), false);
        // LOW priority.
        assertEffectiveBucketForMediaExemption(
                createJobStatus(jobBuilder.setPriority(JobInfo.PRIORITY_LOW).build()), false);
        // MIN priority.
        assertEffectiveBucketForMediaExemption(
                createJobStatus(jobBuilder.setPriority(JobInfo.PRIORITY_MIN).build()), false);
        // HIGH priority.
        assertEffectiveBucketForMediaExemption(
                createJobStatus(jobBuilder.setPriority(JobInfo.PRIORITY_HIGH).build()), true);
    }

    @Test
    public void testMediaBackupExemptionGranted_policyUpdateEnabled() {
        when(mJobSchedulerInternal.getCloudMediaProviderPackage(eq(0))).thenReturn(TEST_PACKAGE);
        final JobInfo job = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .setPriority(JobInfo.PRIORITY_HIGH)
                .build();
        assertEffectiveBucketForMediaExemption(createJobStatus(job), true);
    }

    @Test
    public void testFraction() throws Exception {
        final long now = sElapsedRealtimeClock.millis();

        assertEquals(1, createJobStatus(0, Long.MAX_VALUE).getFractionRunTime(), DELTA);

        assertEquals(1, createJobStatus(0, now - 1000).getFractionRunTime(), DELTA);
        assertEquals(0, createJobStatus(0, now + 1000).getFractionRunTime(), DELTA);

        assertEquals(1, createJobStatus(now - 1000, Long.MAX_VALUE).getFractionRunTime(), DELTA);
        assertEquals(0, createJobStatus(now + 1000, Long.MAX_VALUE).getFractionRunTime(), DELTA);

        assertEquals(0, createJobStatus(now, now + 2000).getFractionRunTime(), DELTA);
        assertEquals(0.25, createJobStatus(now - 500, now + 1500).getFractionRunTime(), DELTA);
        assertEquals(0.5, createJobStatus(now - 1000, now + 1000).getFractionRunTime(), DELTA);
        assertEquals(0.75, createJobStatus(now - 1500, now + 500).getFractionRunTime(), DELTA);
        assertEquals(1, createJobStatus(now - 2000, now).getFractionRunTime(), DELTA);
    }

    @Test
    public void testGetEffectivePriority_Expedited() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setExpedited(true)
                        .build();
        JobStatus job = createJobStatus(jobInfo);

        // Less than 2 failures, priority shouldn't be affected.
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());
        int numFailures = 1;
        int numSystemStops = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());

        // 2+ failures, priority should be lowered as much as possible.
        numFailures = 2;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());
        numFailures = 5;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());
        numFailures = 8;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());

        // System stops shouldn't factor in the downgrade.
        numSystemStops = 10;
        numFailures = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());

        // Less than 2 failures, but job is downgraded.
        numFailures = 1;
        numSystemStops = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        job.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());
    }

    @Test
    public void testGetEffectivePriority_Regular_High() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setPriority(JobInfo.PRIORITY_HIGH)
                        .build();
        JobStatus job = createJobStatus(jobInfo);

        // Less than 2 failures, priority shouldn't be affected.
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());
        int numFailures = 1;
        int numSystemStops = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());

        // Failures in [2,4), priority should be lowered slightly.
        numFailures = 2;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_DEFAULT, job.getEffectivePriority());
        numFailures = 3;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_DEFAULT, job.getEffectivePriority());

        // Failures in [4,6), priority should be lowered more.
        numFailures = 4;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());
        numFailures = 5;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());

        // 6+ failures, priority should be lowered as much as possible.
        numFailures = 6;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MIN, job.getEffectivePriority());
        numFailures = 12;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MIN, job.getEffectivePriority());

        // System stops shouldn't factor in the downgrade.
        numSystemStops = 10;
        numFailures = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());
    }

    /**
     * Test that LOW priority jobs don't have their priority lowered as quickly as higher priority
     * jobs.
     */
    @Test
    public void testGetEffectivePriority_Regular_Low() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setPriority(JobInfo.PRIORITY_LOW)
                        .build();
        JobStatus job = createJobStatus(jobInfo);

        // Less than 6 failures, priority shouldn't be affected.
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());
        int numFailures = 1;
        int numSystemStops = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());
        numFailures = 4;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());
        numFailures = 5;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());

        // 6+ failures, priority should be lowered as much as possible.
        numFailures = 6;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MIN, job.getEffectivePriority());
        numFailures = 12;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MIN, job.getEffectivePriority());

        // System stops shouldn't factor in the downgrade.
        numSystemStops = 10;
        numFailures = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());
    }

    @Test
    public void testGetEffectivePriority_UserInitiated() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setUserInitiated(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
        JobStatus job = createJobStatus(jobInfo);

        // Less than 2 failures, priority shouldn't be affected.
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());
        int numFailures = 1;
        int numSystemStops = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());

        // 2+ failures, priority shouldn't be affected while job is still a UI job
        numFailures = 2;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());
        numFailures = 5;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());
        numFailures = 8;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());

        // System stops shouldn't factor in the downgrade.
        numSystemStops = 10;
        numFailures = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MAX, job.getEffectivePriority());

        // Job can no long run as user-initiated. Downgrades should be effective.
        // Priority can't be max.
        job = createJobStatus(jobInfo);
        job.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        assertFalse(job.shouldTreatAsUserInitiatedJob());

        // Less than 2 failures.
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());
        numFailures = 1;
        numSystemStops = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());

        // 2+ failures, priority should start getting lower
        numFailures = 2;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_DEFAULT, job.getEffectivePriority());
        numFailures = 5;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_LOW, job.getEffectivePriority());
        numFailures = 8;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_MIN, job.getEffectivePriority());

        // System stops shouldn't factor in the downgrade.
        numSystemStops = 10;
        numFailures = 0;
        job = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME, numFailures,
                0, numSystemStops, 0, 0, 0);
        assertEquals(JobInfo.PRIORITY_HIGH, job.getEffectivePriority());
    }

    @Test
    public void testGetEffectiveStandbyBucket_buggyApp() {
        when(mJobSchedulerInternal.isAppConsideredBuggy(
                anyInt(), anyString(), anyInt(), anyString()))
                .thenReturn(true);

        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT).build();
        JobStatus job = createJobStatus(jobInfo);

        // Exempt apps be exempting.
        job.setStandbyBucket(EXEMPTED_INDEX, REASON_MAIN_DEFAULT);
        assertEquals(EXEMPTED_INDEX, job.getEffectiveStandbyBucket());

        // Actual bucket is higher than the buggy cap, so the cap comes into effect.
        job.setStandbyBucket(ACTIVE_INDEX, REASON_MAIN_USAGE);
        assertEquals(WORKING_INDEX, job.getEffectiveStandbyBucket());

        // Buckets at the cap or below shouldn't be affected.
        job.setStandbyBucket(WORKING_INDEX, REASON_MAIN_USAGE);
        assertEquals(WORKING_INDEX, job.getEffectiveStandbyBucket());

        job.setStandbyBucket(FREQUENT_INDEX, REASON_MAIN_PREDICTED);
        assertEquals(FREQUENT_INDEX, job.getEffectiveStandbyBucket());

        job.setStandbyBucket(RARE_INDEX, REASON_MAIN_TIMEOUT);
        assertEquals(RARE_INDEX, job.getEffectiveStandbyBucket());

        job.setStandbyBucket(RESTRICTED_INDEX, REASON_MAIN_TIMEOUT);
        assertEquals(RESTRICTED_INDEX, job.getEffectiveStandbyBucket());

        // Any other reason should not trigger the bucket elevation
        job.setStandbyBucket(RESTRICTED_INDEX, REASON_MAIN_FORCED_BY_SYSTEM);
        assertEquals(RESTRICTED_INDEX, job.getEffectiveStandbyBucket());

        job.setStandbyBucket(NEVER_INDEX, REASON_MAIN_DEFAULT);
        assertEquals(NEVER_INDEX, job.getEffectiveStandbyBucket());
    }

    @Test
    public void testModifyingInternalFlags() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setExpedited(true)
                        .build();
        JobStatus job = createJobStatus(jobInfo);

        assertEquals(0, job.getInternalFlags());

        // Add single flag
        job.addInternalFlags(JobStatus.INTERNAL_FLAG_HAS_FOREGROUND_EXEMPTION);
        assertEquals(JobStatus.INTERNAL_FLAG_HAS_FOREGROUND_EXEMPTION, job.getInternalFlags());

        // Add multiple flags
        job.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER
                | JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ);
        assertEquals(JobStatus.INTERNAL_FLAG_HAS_FOREGROUND_EXEMPTION
                        | JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER
                        | JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ,
                job.getInternalFlags());

        // Add flag that's already set
        job.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ);
        assertEquals(JobStatus.INTERNAL_FLAG_HAS_FOREGROUND_EXEMPTION
                        | JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER
                        | JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ,
                job.getInternalFlags());

        // Remove multiple
        job.removeInternalFlags(JobStatus.INTERNAL_FLAG_HAS_FOREGROUND_EXEMPTION
                | JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        assertEquals(JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ, job.getInternalFlags());

        // Remove one that isn't set
        job.removeInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        assertEquals(JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ, job.getInternalFlags());

        // Remove final flag.
        job.removeInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ);
        assertEquals(0, job.getInternalFlags());
    }

    @Test
    public void testShouldTreatAsUserInitiated() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setUserInitiated(false)
                .build();
        JobStatus job = createJobStatus(jobInfo);

        assertFalse(job.shouldTreatAsUserInitiatedJob());

        jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setUserInitiated(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build();
        job = createJobStatus(jobInfo);

        assertTrue(job.shouldTreatAsUserInitiatedJob());
    }

    @Test
    public void testShouldTreatAsUserInitiated_userDemoted() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setUserInitiated(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build();
        JobStatus job = createJobStatus(jobInfo);

        assertTrue(job.shouldTreatAsUserInitiatedJob());

        JobStatus rescheduledJob = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME,
                0, 0, 0, 0, 0, 0);
        assertTrue(rescheduledJob.shouldTreatAsUserInitiatedJob());

        job.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        assertFalse(job.shouldTreatAsUserInitiatedJob());

        rescheduledJob = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME,
                0, 0, 0, 0, 0, 0);
        assertFalse(rescheduledJob.shouldTreatAsUserInitiatedJob());

        rescheduledJob.removeInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        assertTrue(rescheduledJob.shouldTreatAsUserInitiatedJob());
    }

    @Test
    public void testShouldTreatAsUserInitiated_systemDemoted() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setUserInitiated(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build();
        JobStatus job = createJobStatus(jobInfo);

        assertTrue(job.shouldTreatAsUserInitiatedJob());

        JobStatus rescheduledJob = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME,
                0, 0, 0, 0, 0, 0);
        assertTrue(rescheduledJob.shouldTreatAsUserInitiatedJob());

        job.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ);
        assertFalse(job.shouldTreatAsUserInitiatedJob());

        rescheduledJob = new JobStatus(job, NO_EARLIEST_RUNTIME, NO_LATEST_RUNTIME,
                0, 0, 0, 0, 0, 0);
        assertFalse(rescheduledJob.shouldTreatAsUserInitiatedJob());

        rescheduledJob.removeInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_SYSTEM_UIJ);
        assertTrue(rescheduledJob.shouldTreatAsUserInitiatedJob());
    }

    /**
     * Test {@link JobStatus#wouldBeReadyWithConstraint} on explicit constraints that weren't
     * requested.
     */
    @Test
    public void testWouldBeReadyWithConstraint_NonRequestedConstraints() {
        // Job with no explicit constraints.
        final JobStatus job = createJobStatus(
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());

        markImplicitConstraintsSatisfied(job, false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        markImplicitConstraintsSatisfied(job, true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedCharging() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiresCharging(true)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));

        markImplicitConstraintsSatisfied(job, false);
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedDeviceIdle() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiresDeviceIdle(true)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setIdleConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        job.setIdleConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));

        markImplicitConstraintsSatisfied(job, false);
        job.setIdleConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        job.setIdleConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedBatteryNotLow() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiresBatteryNotLow(true)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setBatteryNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        job.setBatteryNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));

        markImplicitConstraintsSatisfied(job, false);
        job.setBatteryNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        job.setBatteryNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedStorageNotLow() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiresStorageNotLow(true)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setStorageNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        job.setStorageNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));

        markImplicitConstraintsSatisfied(job, false);
        job.setStorageNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        job.setStorageNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedTimingDelay() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setMinimumLatency(60_000)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setTimingDelayConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        job.setTimingDelayConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));

        markImplicitConstraintsSatisfied(job, false);
        job.setTimingDelayConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        job.setTimingDelayConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedOverrideDeadline() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setOverrideDeadline(HOUR_IN_MILLIS)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        markImplicitConstraintsSatisfied(job, false);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        job.setDeviceNotDozingConstraintSatisfied(
                sElapsedRealtimeClock.millis(), /* state= */ false, /* allowlisted= */ false);

        final StringWriter stringWriter = new StringWriter();
        final IndentingPrintWriter pw = new IndentingPrintWriter(stringWriter);
        job.dump(pw, /* full= */ true, sElapsedRealtimeClock.millis());

        final List<String> unsatisfiedLines = getLinesContaining(
                stringWriter.toString(), "Unsatisfied");
        assertFalse(unsatisfiedLines.isEmpty());
        for (int i = 0; i < unsatisfiedLines.size(); i++) {
            assertTrue(unsatisfiedLines.get(i).contains("DEVICE_NOT_DOZING"));
        }
    }

    /**
     * Get lines in the dump output that contain the string
     *
     * @param dumpString string of the dump output
     * @param string string to check for
     * @return list of all lines in the dump output that contain the string
     */
    private static List<String> getLinesContaining(String dumpString, String string) {
        return Arrays.stream(dumpString.split("\n")).filter(
                line -> line.contains(string)).toList();
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonStats_ConstraintsStartSatisfied() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Set charging constraint satisfied at enqueue
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        testClock.advanceTime(1000);

        // Stats should not have charging duration since it was satisfied
        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertTrue(chargingDuration == null || chargingDuration.getDuration().isZero());

        // Make it unsatisfied
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), false);

        testClock.advanceTime(2000);

        // Make it satisfied again
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        stats = jobStatus.getPendingJobReasonStats();
        chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(2000, chargingDuration.getDuration().toMillis());
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonStats_RunningJob() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Initially charging is unsatisfied
        testClock.advanceTime(1000);

        // Satisfy charging constraint (job becomes ready)
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        testClock.advanceTime(2000); // Simulate running time

        // Query stats. Charging duration should be 1000 (the time it was pending)
        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());

        // Advance time again while still satisfied
        testClock.advanceTime(3000);

        // Query stats again. Charging duration should still be 1000
        stats = jobStatus.getPendingJobReasonStats();
        chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonStats_Reschedule() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Initially charging is unsatisfied
        testClock.advanceTime(1000);

        // Query stats for original job
        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());

        // Reschedule the job
        JobStatus rescheduledJob = new JobStatus(jobStatus,
                0, /* newEarliestRuntimeElapsedMillis */
                0, /* newLatestRuntimeElapsedMillis */
                1, /* numFailures */
                0, /* mNumAbandonedFailures */
                0, /* numSystemStops */
                0, /* lastSuccessfulRunTime */
                0, /* lastFailedRunTime */
                0 /* cumulativeExecutionTimeMs */);

        // Verify rescheduled job inherited stats
        stats = rescheduledJob.getPendingJobReasonStats();
        chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());

        // Advance time again
        testClock.advanceTime(2000);

        // Query stats for rescheduled job. It should continue to accumulate.
        stats = rescheduledJob.getPendingJobReasonStats();
        chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        // 1000 (inherited) + 2000 (new pending time) = 3000
        assertEquals(3000, chargingDuration.getDuration().toMillis());
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedConnectivity() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));

        markImplicitConstraintsSatisfied(job, false);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
    }

    @Test
    public void testConnectivityGranularReasons() {
        final JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build();
        final JobStatus job = createJobStatus(jobInfo);
        markImplicitConstraintsSatisfied(job, true);
        job.setConstraintSatisfied(JobStatus.CONSTRAINT_FLEXIBLE,
                sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);

        // Test default reasons
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertEquals(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CONNECTIVITY,
                job.getPendingJobReasons(null)[0]);
        assertEquals(JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY, job.getStopReason());

        // Test NETWORK_UNAVAILABLE
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false,
                JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CONNECTIVITY_NETWORK_UNAVAILABLE,
                JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY_NETWORK_UNAVAILABLE);
        assertEquals(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CONNECTIVITY_NETWORK_UNAVAILABLE,
                job.getPendingJobReasons(null)[0]);
        assertEquals(JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY_NETWORK_UNAVAILABLE,
                job.getStopReason());

        // Test METERED_RESTRICTED
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false,
                JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CONNECTIVITY_METERED_RESTRICTED,
                JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY_METERED_RESTRICTED);
        assertEquals(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CONNECTIVITY_METERED_RESTRICTED,
                job.getPendingJobReasons(null)[0]);
        assertEquals(JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY_METERED_RESTRICTED,
                job.getStopReason());

        // Test satisfied clears reasons (logic in JobStatus.setConstraintSatisfied)
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        // When satisfied, pending reason is usually PENDING_JOB_REASON_UNDEFINED
        // (or APP if process is null)
        // Since createJobStatus might not set serviceProcessName, it might be UNDEFINED.
        int reason = job.getPendingJobReasons(null)[0];
        assertTrue(reason == JobScheduler.PENDING_JOB_REASON_UNDEFINED
                || reason == JobScheduler.PENDING_JOB_REASON_APP);
    }

    @EnableFlags(
            com.android.server.job.Flags.FLAG_PRIORITIZE_ACTIVE_RESTRICTIONS_OVER_SOFT_CONSTRAINTS)
    @Test
    public void testPendingJobReasons_orderRestrictionsFirst_flagEnabled() {
        final JobStatus job = createJobStatusWithUnsatisfiedFlexibleConstraint();

        // Verify that the flexible constraint is not satisfied.
        assertFalse(job.isConstraintSatisfied(CONSTRAINT_FLEXIBLE));

        final JobRestriction restriction = mockJobRestriction(
                JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_THERMAL);

        final int[] reasons = job.getPendingJobReasons(restriction);

        assertArrayEquals(new int[] {
                JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_THERMAL,
                JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        }, reasons);
    }

    @DisableFlags(
            com.android.server.job.Flags.FLAG_PRIORITIZE_ACTIVE_RESTRICTIONS_OVER_SOFT_CONSTRAINTS)
    @Test
    public void testPendingJobReasons_orderRestrictionsFirst_flagDisabled() {
        final JobStatus job = createJobStatusWithUnsatisfiedFlexibleConstraint();
        final JobRestriction restriction = mockJobRestriction(
                JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_THERMAL);

        final int[] reasons = job.getPendingJobReasons(restriction);

        assertArrayEquals(new int[] {
                JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION,
                JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_THERMAL
        }, reasons);
    }

    /**
     * Creates a {@link JobStatus} instance with pre-configured unsatisfied flexible constraints.
     *
     * @return a {@link JobStatus} instance with {@link JobStatus#CONSTRAINT_FLEXIBLE} unsatisfied.
     */
    private JobStatus createJobStatusWithUnsatisfiedFlexibleConstraint() {
        final JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        final JobStatus job = createJobStatus(jobInfo);
        markImplicitConstraintsSatisfied(job, /* isSatisfied= */ true);
        job.setConstraintSatisfied(
                JobStatus.CONSTRAINT_FLEXIBLE, sElapsedRealtimeClock.millis(), /* state= */ false);
        return job;
    }

    /**
     * Mocks a {@link JobRestriction} to return the given pending reason when queried.
     *
     * @param pendingReason the pending reason for the mock restriction to return
     * @return a mocked {@link JobRestriction} instance.
     */
    private JobRestriction mockJobRestriction(int pendingReason) {
        final JobRestriction restriction = mock(JobRestriction.class);
        when(restriction.getPendingReason()).thenReturn(pendingReason);
        return restriction;
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedContentTrigger() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(
                                MediaStore.Images.Media.INTERNAL_CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        markImplicitConstraintsSatisfied(job, false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedMixture_NoDeadline() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiresCharging(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_CELLULAR)
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(
                                MediaStore.Images.Media.INTERNAL_CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, false);

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        // Still false because implicit constraints aren't satisfied.
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        markImplicitConstraintsSatisfied(job, true);

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        // Turn on constraints one at a time.
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        // With two of the 3 constraints satisfied (and implicit constraints also satisfied), only
        // the unsatisfied constraint should return true.
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
    }

    @Test
    public void testWouldBeReadyWithConstraint_RequestedMixture_WithDeadline() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiresCharging(true)
                        .setOverrideDeadline(HOUR_IN_MILLIS)
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(
                                MediaStore.Images.Media.INTERNAL_CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        markImplicitConstraintsSatisfied(job, false);

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        // Still false because implicit constraints aren't satisfied.
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        markImplicitConstraintsSatisfied(job, true);

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        // Turn on constraints one at a time.
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        // Deadline should force isReady to be true, but isn't needed for the job to be
        // considered ready.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        // Since the deadline constraint is satisfied, none of the other explicit constraints are
        // needed.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        // With two of the 3 constraints satisfied (and implicit constraints also satisfied), only
        // the unsatisfied constraint should return true.
        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));

        job.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        job.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        // Once implicit constraint are satisfied, deadline constraint should always return true.
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
    }

    @Test
    public void testWouldBeReadyWithConstraint_ImplicitDeviceNotDozing() {
        // Job with no explicit constraints.
        final JobStatus job = createJobStatus(
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());

        markImplicitConstraintsSatisfied(job, false);
        job.setDeviceNotDozingConstraintSatisfied(sElapsedRealtimeClock.millis(), false, false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEVICE_NOT_DOZING));
        job.setDeviceNotDozingConstraintSatisfied(sElapsedRealtimeClock.millis(), true, false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEVICE_NOT_DOZING));

        markImplicitConstraintsSatisfied(job, true);
        job.setDeviceNotDozingConstraintSatisfied(sElapsedRealtimeClock.millis(), false, false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEVICE_NOT_DOZING));
        job.setDeviceNotDozingConstraintSatisfied(sElapsedRealtimeClock.millis(), true, false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEVICE_NOT_DOZING));
    }

    @Test
    public void testWouldBeReadyWithConstraint_ImplicitQuota() {
        // Job with no explicit constraints.
        final JobStatus job = createJobStatus(
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());

        markImplicitConstraintsSatisfied(job, false);
        job.setQuotaConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_WITHIN_QUOTA));
        job.setQuotaConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_WITHIN_QUOTA));

        markImplicitConstraintsSatisfied(job, true);
        job.setQuotaConstraintSatisfied(sElapsedRealtimeClock.millis(), false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_WITHIN_QUOTA));
        job.setQuotaConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_WITHIN_QUOTA));
    }

    @Test
    public void testWouldBeReadyWithConstraint_ImplicitBackgroundNotRestricted() {
        // Job with no explicit constraints.
        final JobStatus job = createJobStatus(
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());

        markImplicitConstraintsSatisfied(job, false);
        job.setBackgroundNotRestrictedConstraintSatisfied(
                sElapsedRealtimeClock.millis(), false, false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_BACKGROUND_NOT_RESTRICTED));
        job.setBackgroundNotRestrictedConstraintSatisfied(
                sElapsedRealtimeClock.millis(), true, false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_BACKGROUND_NOT_RESTRICTED));

        markImplicitConstraintsSatisfied(job, true);
        job.setBackgroundNotRestrictedConstraintSatisfied(
                sElapsedRealtimeClock.millis(), false, false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_BACKGROUND_NOT_RESTRICTED));
        job.setBackgroundNotRestrictedConstraintSatisfied(
                sElapsedRealtimeClock.millis(), true, false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_BACKGROUND_NOT_RESTRICTED));
    }

    @Test
    public void testWouldBeReadyWithConstraint_FlexibilityDoesNotAffectReadiness() {
        final JobStatus job = createJobStatus(
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());

        markImplicitConstraintsSatisfied(job, false);
        job.setFlexibilityConstraintSatisfied(0, false);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_FLEXIBLE));

        markImplicitConstraintsSatisfied(job, true);
        job.setFlexibilityConstraintSatisfied(0, false);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_FLEXIBLE));

        markImplicitConstraintsSatisfied(job, false);
        job.setFlexibilityConstraintSatisfied(0, true);
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        assertFalse(job.wouldBeReadyWithConstraint(CONSTRAINT_FLEXIBLE));

        markImplicitConstraintsSatisfied(job, true);
        job.setFlexibilityConstraintSatisfied(0, true);
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CHARGING));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_IDLE));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_BATTERY_NOT_LOW));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_STORAGE_NOT_LOW));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_TIMING_DELAY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_DEADLINE));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONNECTIVITY));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_CONTENT_TRIGGER));
        assertTrue(job.wouldBeReadyWithConstraint(CONSTRAINT_FLEXIBLE));
    }

    @Test
    public void testReadinessStatusWithConstraint_FlexibilityConstraint() {
        final JobStatus job = createJobStatus(
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());
        job.setConstraintSatisfied(CONSTRAINT_FLEXIBLE, sElapsedRealtimeClock.millis(), false);
        markImplicitConstraintsSatisfied(job, true);
        assertTrue(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, true));
        assertFalse(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, false));

        markImplicitConstraintsSatisfied(job, false);
        assertFalse(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, true));
        assertFalse(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, false));

        job.setConstraintSatisfied(CONSTRAINT_FLEXIBLE, sElapsedRealtimeClock.millis(), true);
        markImplicitConstraintsSatisfied(job, true);
        assertTrue(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, true));
        assertFalse(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, false));

        markImplicitConstraintsSatisfied(job, false);
        assertFalse(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, true));
        assertFalse(job.readinessStatusWithConstraint(CONSTRAINT_FLEXIBLE, false));
    }

    @Test
    public void testJobName_WithoutTraceTagWithoutNamespaceWithoutTag() {
        final JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        JobStatus jobStatus = createJobStatus(jobInfo, null, -1, null, null);
        assertEquals("foo/bar", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_WithoutTraceTagWithNamespaceWithoutTag() {
        final JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        JobStatus jobStatus = createJobStatus(jobInfo, null, -1, "TestNamespace", null);
        assertEquals("@TestNamespace@foo/bar", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_WithoutTraceTagWithoutNamespaceWithTag() {
        final JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        JobStatus jobStatus = createJobStatus(jobInfo, SOURCE_PACKAGE, 0, null, "TestTag");
        assertEquals("TestTag:foo", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_WithoutTraceTagWithNamespaceWithTag() {
        final JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        JobStatus jobStatus = createJobStatus(jobInfo, SOURCE_PACKAGE, 0,
                "TestNamespace", "TestTag");
        assertEquals("@TestNamespace@TestTag:foo", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_WithTraceTagWithoutNamespaceWithoutTag() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setTraceTag("TestTraceTag")
                        .build();
        JobStatus jobStatus = createJobStatus(jobInfo, null, -1, null, null);
        assertEquals("#TestTraceTag#foo/bar", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_WithTraceTagWithNamespaceWithoutTag() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setTraceTag("TestTraceTag")
                        .build();
        JobStatus jobStatus = createJobStatus(jobInfo, null, -1, "TestNamespace", null);
        assertEquals("#TestTraceTag#@TestNamespace@foo/bar", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_WithTraceTagWithoutNamespaceWithTag() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setTraceTag("TestTraceTag")
                        .build();
        JobStatus jobStatus = createJobStatus(jobInfo, SOURCE_PACKAGE, 0, null, "TestTag");
        assertEquals("#TestTraceTag#TestTag:foo", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_WithTraceTagWithNamespaceWithTag() {
        JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setTraceTag("TestTraceTag")
                        .build();
        JobStatus jobStatus =
                createJobStatus(jobInfo, SOURCE_PACKAGE, 0, "TestNamespace", "TestTag");
        assertEquals("#TestTraceTag#@TestNamespace@TestTag:foo", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_FilteredTraceTagEmail() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setTraceTag("test@email.com")
                        .build();
        JobStatus jobStatus = createJobStatus(jobInfo, SOURCE_PACKAGE, 0, null, "TestTag");
        assertEquals("#[EMAIL]#TestTag:foo", jobStatus.getBatteryName());
    }

    @Test
    public void testJobName_FilteredTraceTagPhone() {
        JobInfo jobInfo = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setTraceTag("123-456-7890")
                        .build();
        JobStatus jobStatus = createJobStatus(jobInfo, SOURCE_PACKAGE, 0, null, "TestTag");
        assertEquals("#[PHONE]#TestTag:foo", jobStatus.getBatteryName());
    }

    @Test
    public void testCreateJobStatus_validateStandbyBucketAndReason() {
        doReturn(IntPair.of(STANDBY_BUCKET_FREQUENT, REASON_MAIN_PREDICTED))
                .when(mUsageStatsManagerInternal)
                .getAppStandbyBucketAndReason(eq(TEST_PACKAGE), anyInt(), anyLong());

        final JobInfo jobInfo = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .build();
        final JobStatus jobStatus = createJobStatus(jobInfo);

        assertEquals(standbyBucketToBucketIndex(STANDBY_BUCKET_FREQUENT),
                jobStatus.getStandbyBucket());
        assertEquals(REASON_MAIN_PREDICTED, jobStatus.getStandbyBucketReason());
    }

    @Test
    public void testCreateJobStatus_validateTags() {
        final NetworkRequest networkRequest = new NetworkRequest.Builder()
                .addCapability(NET_CAPABILITY_INTERNET)
                .build();
        final JobInfo jobInfo = new JobInfo.Builder(42, TEST_JOB_COMPONENT)
                .setRequiredNetwork(networkRequest)
                .setTraceTag(TEST_TRACE_TAG)
                .addDebugTags(Set.of(TEST_DEBUG_TAG1, TEST_DEBUG_TAG2))
                .build();
        final JobStatus jobStatus = createJobStatus(jobInfo);
        assertEquals(TEST_TRACE_TAG, jobStatus.getJob().getTraceTag());
        assertEquals(Set.of(TEST_DEBUG_TAG1, TEST_DEBUG_TAG2), jobStatus.getJob().getDebugTags());
    }

    private void markExpeditedQuotaApproved(JobStatus job, boolean isApproved) {
        if (job.isRequestedExpeditedJob()) {
            job.setExpeditedJobQuotaApproved(sElapsedRealtimeClock.millis(), isApproved);
        }
    }

    private void markImplicitConstraintsSatisfied(JobStatus job, boolean isSatisfied) {
        job.setQuotaConstraintSatisfied(sElapsedRealtimeClock.millis(), isSatisfied);
        job.setDeviceNotDozingConstraintSatisfied(
                sElapsedRealtimeClock.millis(), isSatisfied, false);
        job.setBackgroundNotRestrictedConstraintSatisfied(
                sElapsedRealtimeClock.millis(), isSatisfied, false);
    }

    private static JobStatus createJobStatus(long earliestRunTimeElapsedMillis,
            long latestRunTimeElapsedMillis) {
        return createJobStatus(
                /* standbyBucketIndex= */ 0,
                /* standbyBucketReason= */ 0,
                earliestRunTimeElapsedMillis,
                latestRunTimeElapsedMillis);
    }

    private static JobStatus createJobStatus(int standbyBucketIndex, int standbyBucketReason,
            long earliestRunTimeElapsedMillis, long latestRunTimeElapsedMillis) {
        final JobInfo job = new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build();
        return new JobStatus(
                /* job= */ job,
                /* callingUid= */ 0,
                /* sourcePkgName= */ null,
                /* sourceUserId= */ -1,
                standbyBucketIndex,
                standbyBucketReason,
                /* namespace= */ null,
                /* sourceTag= */ null,
                /* earliestRunTimeElapsedMillis= */ earliestRunTimeElapsedMillis,
                /* latestRunTimeElapsedMillis= */ latestRunTimeElapsedMillis,
                /* lastSuccessfulRunTime= */ 0,
                /* lastFailedRunTime= */ 0,
                /* cumulativeExecutionTimeMs= */ 0,
                /* persistedExecutionTimesUTC= */ null,
                /* innerFlags= */ 0,
                /* dynamicConstraints= */ 0);
    }

    private static JobStatus createJobStatus(JobInfo job) {
        JobStatus jobStatus = JobStatus.createFromJobInfo(job, 0, null, -1, "JobStatusTest", null);
        jobStatus.serviceProcessName = "testProcess";
        return jobStatus;
    }

    private static JobStatus createJobStatus(
            JobInfo job, String packageName, int callingUid, String namespace, String tag) {
        JobStatus jobStatus = JobStatus.createFromJobInfo(
                        job, callingUid, packageName, SOURCE_USER_ID, namespace, tag);
        jobStatus.serviceProcessName = "testProcess";
        return jobStatus;
    }

    @Test
    public void testPackStatesToBits_NoConstraints() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        final JobStatus jobStatus = createJobStatus(jobInfo);
        final long states = JobStatus.packStatesToBits(jobStatus);

        assertEquals("Default job should have flexibility constraint",
                JobStatus.JOB_STATE_FLAG_HAS_FLEXIBILITY_CONSTRAINT, states);
    }

    @Test
    public void testPackStatesToBits_WithConstraints() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiresCharging(true)
                        .setRequiresDeviceIdle(true)
                        .setRequiresBatteryNotLow(true)
                        .setRequiresStorageNotLow(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .addTriggerContentUri(
                                new JobInfo.TriggerContentUri(
                                        MediaStore.Images.Media.INTERNAL_CONTENT_URI, 0))
                        .setMinimumLatency(1000)
                        .setOverrideDeadline(5000)
                        .build();
        final JobStatus jobStatus = createJobStatus(jobInfo);
        final long expected = JobStatus.JOB_STATE_FLAG_HAS_CHARGING_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_IDLE_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_BATTERY_NOT_LOW_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_STORAGE_NOT_LOW_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_CONNECTIVITY_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_CONTENT_TRIGGER_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_TIMING_DELAY_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_DEADLINE_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_CAN_APPLY_TRANSPORT_AFFINITIES
                | JobStatus.JOB_STATE_FLAG_HAS_FLEXIBILITY_CONSTRAINT;

        // A job with various constraints will also have the flexibility constraint.
        assertEquals("Job with various constraints should also have flexibility constraint",
                expected, JobStatus.packStatesToBits(jobStatus));
    }

    @Test
    public void testPackStatesToBits_WithUserInitiatedJob() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setUserInitiated(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
        final JobStatus jobStatus = createJobStatus(jobInfo);
        final long expected = JobStatus.JOB_STATE_FLAG_IS_REQUESTED_USER_INITIATED_JOB
                | JobStatus.JOB_STATE_FLAG_IS_RUNNING_AS_USER_INITIATED_JOB
                | JobStatus.JOB_STATE_FLAG_HAS_CONNECTIVITY_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_CAN_APPLY_TRANSPORT_AFFINITIES;

        // A user-initiated job will not have the flexibility constraint.
        assertEquals("User-initiated job should not have flexibility constraint",
                expected, JobStatus.packStatesToBits(jobStatus));
    }

    @Test
    public void testPackStatesToBits_WithUserInitiatedJobDemoted() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setUserInitiated(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
        final JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.addInternalFlags(JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
        final long expected = JobStatus.JOB_STATE_FLAG_IS_REQUESTED_USER_INITIATED_JOB
                | JobStatus.JOB_STATE_FLAG_HAS_CONNECTIVITY_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_CAN_APPLY_TRANSPORT_AFFINITIES;

        // A user-initiated job should not be present
        assertEquals("Demoted user-initiated job should not have UIJ running flag",
                expected, JobStatus.packStatesToBits(jobStatus));
    }

    @Test
    public void testPackStatesToBits_WithPeriodicJob() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setPeriodic(JobInfo.getMinPeriodMillis())
                        .build();
        final JobStatus jobStatus = createJobStatus(jobInfo);
        final long expected = JobStatus.JOB_STATE_FLAG_IS_PERIODIC
                | JobStatus.JOB_STATE_FLAG_HAS_TIMING_DELAY_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_DEADLINE_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_HAS_FLEXIBILITY_CONSTRAINT;

        assertEquals("Periodic job should have periodic, timing, and deadline flags",
                expected, JobStatus.packStatesToBits(jobStatus));
    }

    @Test
    public void testPackStatesToBits_WithSatisfiedConstraints() {
        final JobStatus jobStatus =
                createJobStatus(new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());
        final long expected = JobStatus.JOB_STATE_FLAG_HAS_FLEXIBILITY_CONSTRAINT
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_CHARGING_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_IDLE_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_BATTERY_NOT_LOW_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_STORAGE_NOT_LOW_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_CONNECTIVITY_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_CONTENT_TRIGGER_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_TIMING_DELAY_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_DEADLINE_SATISFIED
                | JobStatus.JOB_STATE_FLAG_IS_CONSTRAINT_FLEXIBLE_SATISFIED;

        // Now, satisfy all constraints, even if not requested by the job.
        jobStatus.setChargingConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setIdleConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setBatteryNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setStorageNotLowConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setConnectivityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setContentTriggerConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setTimingDelayConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setDeadlineConstraintSatisfied(sElapsedRealtimeClock.millis(), true);
        jobStatus.setFlexibilityConstraintSatisfied(sElapsedRealtimeClock.millis(), true);

        assertEquals("Job with all constraints satisfied should have all satisfied flags set",
                expected, JobStatus.packStatesToBits(jobStatus));
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonLoggingStats() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .setRequiresBatteryNotLow(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Initially both constraints are unsatisfied.
        testClock.advanceTime(1000);
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        testClock.advanceTime(2000);
        jobStatus.setBatteryNotLowConstraintSatisfied(testClock.millis(), true);

        JobStatus.PendingReasonStats stats = jobStatus.getPendingJobReasonLoggingStats();
        // Here 2 explicit constraints are following:
        //  1. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING
        //  2. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_BATTERY_NOT_LOW
        // and the 4 implicit constraint are following:
        //  1. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE (DOZE mode)
        //  2. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_BATTERY_SAVER
        //  3. JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        //  4. JobScheduler.PENDING_JOB_REASON_QUOTA
        assertEquals(6, stats.getReasons().length);
        assertEquals(6, stats.getDurationsMs().length);

        int chargingIndex = -1;
        int batteryNotLowIndex = -1;
        for (int i = 0; i < stats.getReasons().length; i++) {
            if (stats.getReasons()[i] == JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING) {
                chargingIndex = i;
            } else if (stats.getReasons()[i]
                    == JobScheduler.PENDING_JOB_REASON_CONSTRAINT_BATTERY_NOT_LOW) {
                batteryNotLowIndex = i;
            }
        }

        assertTrue(chargingIndex >= 0);
        assertEquals(1000, stats.getDurationsMs()[chargingIndex]);

        assertTrue(batteryNotLowIndex >= 0);
        assertEquals(3000, stats.getDurationsMs()[batteryNotLowIndex]);
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonStats() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .setRequiresBatteryNotLow(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Initially both constraints are unsatisfied.
        testClock.advanceTime(1000);
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        testClock.advanceTime(2000);
        jobStatus.setBatteryNotLowConstraintSatisfied(testClock.millis(), true);

        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();
        // Here 2 explicit constraints are following:
        //  1. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING
        //  2. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_BATTERY_NOT_LOW
        // and the 4 implicit constraint are following:
        //  1. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE (DOZE mode)
        //  2. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_BATTERY_SAVER
        //  3. JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        //  4. JobScheduler.PENDING_JOB_REASON_QUOTA
        assertEquals(6, stats.size());
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());

        ParcelDuration batteryNotLowDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_BATTERY_NOT_LOW));
        assertNotNull(batteryNotLowDuration);
        assertEquals(3000, batteryNotLowDuration.getDuration().toMillis());
    }


    @DisableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testDisabledFlagGetPendingJobReasonStats() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .setRequiresBatteryNotLow(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Initially both constraints are unsatisfied.
        testClock.advanceTime(1000);
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        testClock.advanceTime(2000);
        jobStatus.setBatteryNotLowConstraintSatisfied(testClock.millis(), true);

        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();
        // Here 2 explicit constraints are following:
        //  1. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING
        //  2. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_BATTERY_NOT_LOW
        // and the 3 implicit constraint are following:
        //  1. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE
        //  2. JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        //  3. JobScheduler.PENDING_JOB_REASON_QUOTA
        assertEquals(5, stats.size());
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());

        ParcelDuration batteryNotLowDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_BATTERY_NOT_LOW));
        assertNotNull(batteryNotLowDuration);
        assertEquals(3000, batteryNotLowDuration.getDuration().toMillis());
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonStats_BatterySaver() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build();
        JobStatus job = createJobStatus(jobInfo);
        job.enqueueTime = testClock.millis();

        assertFalse(job.canRunInBatterySaver());
        job.disallowRunInBatterySaverAndDoze();

        // Constraint is unsatisfied.
        testClock.advanceTime(5000);

        Map<String, ParcelDuration> stats = job.getPendingJobReasonStats();
        ParcelDuration batterySaverDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_BATTERY_SAVER));
        assertNotNull(batterySaverDuration);
        assertEquals(5000, batterySaverDuration.getDuration().toMillis());
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonStats_StillPending() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Constraint is unsatisfied.
        testClock.advanceTime(1000);

        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();

        // Here the only constraint is:
        //  1. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING
        // and the 4 implicit constraint are following:
        //  1. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE (DOZE mode)
        //  2. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_BATTERY_SAVER
        //  3. JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        //  4. JobScheduler.PENDING_JOB_REASON_QUOTA
        assertEquals(5, stats.size());
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());
    }

    @DisableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testDisabledFlagGetPendingJobReasonStats_StillPending() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        // Constraint is unsatisfied.
        testClock.advanceTime(1000);

        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();

        // Here the only constraint is:
        //  1. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING
        // and the 3 implicit constraint are following:
        //  1. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE
        //  2. JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        //  3. JobScheduler.PENDING_JOB_REASON_QUOTA
        assertEquals(4, stats.size());
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());
    }

    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testGetPendingJobReasonStats_correctlyAccumulates() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        testClock.advanceTime(1000);
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();
        // Here the only constraint is:
        //  1. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING
        // and the 4 implicit constraint are following:
        //  1. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE (DOZE mode)
        //  2. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_BATTERY_SAVER
        //  3. JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        //  4. JobScheduler.PENDING_JOB_REASON_QUOTA
        assertEquals(5, stats.size());
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());

        // Unsatisfy the same constraint
        testClock.advanceTime(1000); // now + 2000
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), false);

        // Satisfy the same constraint again
        testClock.advanceTime(1000); // now + 3000
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        stats = jobStatus.getPendingJobReasonStats();
        assertEquals(5, stats.size()); // no new constraints added
        chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(2000, chargingDuration.getDuration().toMillis());
    }

    @DisableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testDisabledFlagGetPendingJobReasonStats_correctlyAccumulates() {
        final TestClock testClock = new TestClock();
        JobSchedulerService.sElapsedRealtimeClock = testClock;

        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);
        jobStatus.enqueueTime = testClock.millis();

        testClock.advanceTime(1000);
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        Map<String, ParcelDuration> stats = jobStatus.getPendingJobReasonStats();
        // Here the only constraint is:
        //  1. JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING
        // and the 3 implicit constraint are following:
        //  1. JobScheduler.PENDING_JOB_REASON_DEVICE_STATE
        //  2. JobScheduler.PENDING_JOB_REASON_JOB_SCHEDULER_OPTIMIZATION
        //  3. JobScheduler.PENDING_JOB_REASON_QUOTA
        assertEquals(4, stats.size());
        ParcelDuration chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(1000, chargingDuration.getDuration().toMillis());

        // Unsatisfy the same constraint
        testClock.advanceTime(1000); // now + 2000
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), false);

        // Satisfy the same constraint again
        testClock.advanceTime(1000); // now + 3000
        jobStatus.setChargingConstraintSatisfied(testClock.millis(), true);

        stats = jobStatus.getPendingJobReasonStats();
        assertEquals(4, stats.size()); // no new constraints added
        chargingDuration = stats.get(
                String.valueOf(JobScheduler.PENDING_JOB_REASON_CONSTRAINT_CHARGING));
        assertNotNull(chargingDuration);
        assertEquals(2000, chargingDuration.getDuration().toMillis());
    }

    @Test
    public void testDump_UnsatisfiedConstraints_IncludesExplicitConstraints() {
        final JobInfo jobInfo =
                new JobInfo.Builder(101, new ComponentName("foo", "bar"))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
        final JobStatus job = createJobStatus(jobInfo);

        final StringWriter stringWriter = new StringWriter();
        final IndentingPrintWriter pw = new IndentingPrintWriter(stringWriter);
        job.dump(pw, /* full= */ true, sElapsedRealtimeClock.millis());

        final List<String> unsatisfiedLines = getLinesContaining(
                stringWriter.toString(), "Unsatisfied");
        assertFalse(unsatisfiedLines.isEmpty());
        for (int i = 0; i < unsatisfiedLines.size(); i++) {
            assertTrue(unsatisfiedLines.get(i).contains("CONNECTIVITY"));
        }
    }

    @Test
    public void testDump_UnsatisfiedConstraints_IncludesImplicitConstraints() {
        // Job with no explicit constraints but implicit constraint unsatisfied.
        final JobStatus job = createJobStatus(
                new JobInfo.Builder(101, new ComponentName("foo", "bar")).build());
        job.setDeviceNotDozingConstraintSatisfied(
                sElapsedRealtimeClock.millis(), /* state= */ false, /* allowlisted= */ false);

        final StringWriter stringWriter = new StringWriter();
        final IndentingPrintWriter pw = new IndentingPrintWriter(stringWriter);
        job.dump(pw, /* full= */ true, sElapsedRealtimeClock.millis());

        final List<String> unsatisfiedLines = getLinesContaining(
                stringWriter.toString(), "Unsatisfied");
        assertFalse(unsatisfiedLines.isEmpty());
        for (int i = 0; i < unsatisfiedLines.size(); i++) {
            assertTrue(unsatisfiedLines.get(i).contains("DEVICE_NOT_DOZING"));
        }
    }

    private static class TestClock extends Clock {
        private long mCurrentTime = 0;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public long millis() {
            return mCurrentTime;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(mCurrentTime);
        }

        void advanceTime(long millis) {
            mCurrentTime += millis;
        }
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    public void testLogJobStateChanged_Started() {
        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        JobStatus jobStatus = createJobStatus(jobInfo);

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__STARTED,
                JobProtoEnums.INTERNAL_STOP_REASON_UNKNOWN,
                JobProtoEnums.STOP_REASON_UNDEFINED,
                JobStatus.packStatesToBits(jobStatus),
                1000L, /* jobStartLatencyMs */
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, /* aggressiveBackoff */
                0L, 0L, 0L, 0L /* systemMeasured bytes */
        );
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    public void testLogJobStateChanged_Scheduled() {
        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT).build();
        JobStatus jobStatus = createJobStatus(jobInfo);

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__SCHEDULED,
                JobProtoEnums.INTERNAL_STOP_REASON_UNKNOWN,
                JobProtoEnums.STOP_REASON_UNDEFINED,
                JobStatus.packStatesToBits(jobStatus)
                        & JobStatus.JOB_STATE_FLAGS_TO_CLEAR_ON_SCHEDULE,
                0L,
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, 0L, 0L, 0L, 0L);
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    public void testLogJobStateChanged_Cancelled() {
        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT).build();
        JobStatus jobStatus = createJobStatus(jobInfo);

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__CANCELLED,
                JobParameters.INTERNAL_STOP_REASON_CANCELED,
                JobParameters.STOP_REASON_CANCELLED_BY_APP,
                JobStatus.packStatesToBits(jobStatus)
                        & JobStatus.JOB_STATE_FLAGS_TO_CLEAR_ON_CANCEL,
                0L,
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, 0L, 0L, 0L, 0L);
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    public void testLogJobStateChanged_Finished() {
        JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT).build();
        JobStatus jobStatus = createJobStatus(jobInfo);

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__FINISHED,
                JobProtoEnums.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH,
                JobParameters.STOP_REASON_UNDEFINED,
                JobStatus.packStatesToBits(jobStatus),
                1000L,
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, 0L, 0L, 0L, 0L);
    }

    @Test
    public void testAddCommonTraceFields_withUnsatisfiedConstraintsAndDuration() {
        final long delayMs = 5000L;
        final JobInfo job = new JobInfo.Builder(101, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        final JobStatus jobStatus = JobStatus.createFromJobInfo(
                job, SOURCE_USER_ID, SOURCE_PACKAGE, 0, TEST_TRACE_TAG, null);
        // Advance clock by 5 seconds to simulate pending duration
        JobSchedulerService.sElapsedRealtimeClock = Clock.offset(
                JobSchedulerService.sElapsedRealtimeClock, Duration.ofMillis(delayMs));
        final JobPerfettoTracer mockTracer = mock(JobPerfettoTracer.class);
        when(mockTracer.addField(anyLong(), anyLong())).thenReturn(mockTracer);
        when(mockTracer.addIntArrayField(anyLong(), any())).thenReturn(mockTracer);
        when(mockTracer.addLongArrayField(anyLong(), any())).thenReturn(mockTracer);
        when(mockTracer.addFieldWithInterning(anyLong(), anyString(), anyLong()))
                .thenReturn(mockTracer);

        final int procState = ActivityManager.PROCESS_STATE_TOP;
        jobStatus.addCommonTraceFields(mockTracer,
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__STARTED, procState);

        verify(mockTracer).addField(eq((long) JOB_ID), eq(jobStatus.getLoggingJobId()));
        verify(mockTracer).addField(eq((long) SOURCE_UID), eq((long) jobStatus.getSourceUid()));
        verify(mockTracer).addField(eq((long) PROXY_UID),
                eq(jobStatus.isProxyJob() ? (long) jobStatus.getUid() : -1L));
        verify(mockTracer).addField(
                eq((long) STANDBY_BUCKET), eq((long) JobPerfettoTracer.standbyBucketToProto(
                        jobStatus.getStandbyBucket())));
        verify(mockTracer).addField(eq((long) PROC_STATE),
                eq((long) ActivityManager.processStateAmToProto(procState)));
        ArgumentCaptor<int[]> reasonsCaptor = ArgumentCaptor.forClass(int[].class);
        ArgumentCaptor<long[]> durationsCaptor = ArgumentCaptor.forClass(long[].class);
        verify(mockTracer).addIntArrayField(
                eq((long) PENDING_REASONS), reasonsCaptor.capture());
        verify(mockTracer).addLongArrayField(
                eq((long) PENDING_DURATIONS_MS), durationsCaptor.capture());
        final JobStatus.PendingReasonStats expectedStats =
                jobStatus.getPendingJobReasonLoggingStats();
        assertArrayEquals(expectedStats.getReasons(), reasonsCaptor.getValue());
        assertArrayEquals(expectedStats.getDurationsMs(), durationsCaptor.getValue());
    }

    @Test
    public void testAddCommonTraceFields_skipsPendingStatsForScheduledAndFinished() {
        final JobInfo job = new JobInfo.Builder(101, TEST_JOB_COMPONENT)
                .setRequiresCharging(true)
                .build();
        final JobStatus jobStatus = JobStatus.createFromJobInfo(
                job, SOURCE_USER_ID, SOURCE_PACKAGE, 0, TEST_TRACE_TAG, null);
        final JobPerfettoTracer mockTracer = mock(JobPerfettoTracer.class);
        when(mockTracer.addField(anyLong(), anyLong())).thenReturn(mockTracer);
        when(mockTracer.addFieldWithInterning(anyLong(), anyString(), anyLong()))
                .thenReturn(mockTracer);

        final int procState = ActivityManager.PROCESS_STATE_TOP;

        // SCHEDULED state -> skip pending stats
        jobStatus.addCommonTraceFields(mockTracer,
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__SCHEDULED, procState);
        verify(mockTracer, never()).addIntArrayField(eq((long) PENDING_REASONS), any());
        verify(mockTracer, never()).addLongArrayField(eq((long) PENDING_DURATIONS_MS), any());

        // FINISHED state -> skip pending stats
        jobStatus.addCommonTraceFields(mockTracer,
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__FINISHED, procState);
        verify(mockTracer, never()).addIntArrayField(eq((long) PENDING_REASONS), any());
        verify(mockTracer, never()).addLongArrayField(eq((long) PENDING_DURATIONS_MS), any());
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testEffectiveStandbyBucket_RegisteredAppStoreJob_compliant() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setCategory(JobInfo.CATEGORY_APP_UPDATES)
                .build();
        final JobStatus job = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");
        job.setStandbyBucket(RESTRICTED_INDEX, JobParameters.STOP_REASON_APP_STANDBY);
        when(mPackageManagerInternal.isCompliantRegisteredAppStore(
                eq(TEST_PACKAGE), eq(SOURCE_USER_ID)))
                .thenReturn(true);

        assertEquals(EXEMPTED_INDEX, job.getEffectiveStandbyBucket());
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testEffectiveStandbyBucket_RegisteredAppStoreJob_nonCompliant() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setCategory(JobInfo.CATEGORY_APP_UPDATES)
                .build();
        final JobStatus job = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");
        job.setStandbyBucket(RESTRICTED_INDEX, JobParameters.STOP_REASON_APP_STANDBY);
        when(mPackageManagerInternal.isCompliantRegisteredAppStore(
                eq(TEST_PACKAGE), eq(SOURCE_USER_ID)))
                .thenReturn(false);

        assertEquals(RESTRICTED_INDEX, job.getEffectiveStandbyBucket());
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testEffectiveStandbyBucket_NormalJob_compliantStore() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .build();
        final JobStatus job = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");
        job.setStandbyBucket(RESTRICTED_INDEX, JobParameters.STOP_REASON_APP_STANDBY);
        when(mPackageManagerInternal.isCompliantRegisteredAppStore(
                eq(TEST_PACKAGE), eq(SOURCE_USER_ID)))
                .thenReturn(true);

        assertEquals(RESTRICTED_INDEX, job.getEffectiveStandbyBucket());
    }

    @Test
    @DisableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testEffectiveStandbyBucket_RegisteredAppStoreJob_flagDisabled() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setCategory(JobInfo.CATEGORY_APP_UPDATES)
                .build();
        final JobStatus job = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");
        job.setStandbyBucket(RESTRICTED_INDEX, JobParameters.STOP_REASON_APP_STANDBY);
        when(mPackageManagerInternal.isCompliantRegisteredAppStore(
                eq(TEST_PACKAGE), eq(SOURCE_USER_ID)))
                .thenReturn(true);

        assertEquals(RESTRICTED_INDEX, job.getEffectiveStandbyBucket());
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testLogJobStateChanged_Started_withCategory() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setCategory(JobInfo.CATEGORY_APP_UPDATES)
                .build();
        final JobStatus jobStatus = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__STARTED,
                JobProtoEnums.INTERNAL_STOP_REASON_UNKNOWN,
                JobProtoEnums.STOP_REASON_UNDEFINED,
                JobStatus.packStatesToBits(jobStatus),
                1000L, /* jobStartLatencyMs */
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, /* aggressiveBackoff */
                0L, 0L, 0L, 0L /* systemMeasured bytes */
        );
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testLogJobStateChanged_Scheduled_withCategory() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setCategory(JobInfo.CATEGORY_APP_UPDATES)
                .build();
        final JobStatus jobStatus = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__SCHEDULED,
                JobProtoEnums.INTERNAL_STOP_REASON_UNKNOWN,
                JobProtoEnums.STOP_REASON_UNDEFINED,
                JobStatus.packStatesToBits(jobStatus)
                        & JobStatus.JOB_STATE_FLAGS_TO_CLEAR_ON_SCHEDULE,
                0L,
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, 0L, 0L, 0L, 0L);
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testLogJobStateChanged_Cancelled_withCategory() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setCategory(JobInfo.CATEGORY_APP_UPDATES)
                .build();
        final JobStatus jobStatus = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__CANCELLED,
                JobParameters.INTERNAL_STOP_REASON_CANCELED,
                JobParameters.STOP_REASON_CANCELLED_BY_APP,
                JobStatus.packStatesToBits(jobStatus)
                        & JobStatus.JOB_STATE_FLAGS_TO_CLEAR_ON_CANCEL,
                0L,
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, 0L, 0L, 0L, 0L);
    }

    // TODO(b/553707527): This is currently a smoke test to avoid maintaining Mockito matchers
    // for FrameworkStatsLog.write's many parameters. Verify it is called with expected parameters.
    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testLogJobStateChanged_Finished_withCategory() {
        final JobInfo jobInfo = new JobInfo.Builder(1234, TEST_JOB_COMPONENT)
                .setCategory(JobInfo.CATEGORY_APP_UPDATES)
                .build();
        final JobStatus jobStatus = createJobStatus(jobInfo, TEST_PACKAGE, 1234, null, "test");

        jobStatus.logJobStateChanged(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__STATE__FINISHED,
                JobProtoEnums.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH,
                JobParameters.STOP_REASON_UNDEFINED,
                JobStatus.packStatesToBits(jobStatus),
                1000L /* jobStartLatencyMs */,
                android.app.ActivityManager.PROCESS_STATE_TOP,
                false, 0L, 0L, 0L, 0L);
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testGetCategoryForLogging() {
        assertEquals(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__CATEGORY__CATEGORY_APP_UPDATES,
                JobStatus.getCategoryForLogging(JobInfo.CATEGORY_APP_UPDATES));
        assertEquals(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__CATEGORY__CATEGORY_NONE,
                JobStatus.getCategoryForLogging(JobInfo.CATEGORY_NONE));
        assertEquals(
                FrameworkStatsLog.SCHEDULED_JOB_STATE_CHANGED__CATEGORY__CATEGORY_UNSPECIFIED,
                JobStatus.getCategoryForLogging(-1));
    }
}
