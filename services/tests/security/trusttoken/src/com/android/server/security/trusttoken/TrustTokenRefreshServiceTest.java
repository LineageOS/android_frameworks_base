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

package com.android.server.security.trusttoken;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.TestableContext;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.Clock;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Duration;
import java.time.Instant;

@RunWith(AndroidJUnit4.class)
public final class TrustTokenRefreshServiceTest {
    @Rule
    public final TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getContext());

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private TrustTokenRefreshService mService;
    private JobParameters mJobParams = mock(JobParameters.class);
    private JobScheduler mMockJobScheduler = mock(JobScheduler.class);

    private TrustTokenRefreshService.Scheduler mScheduler;
    private TrustTokenManagerInternal mInternal = mock(TrustTokenManagerInternal.class);
    private TrustTokenProvider mProvider = mock(TrustTokenProvider.class);

    private Clock mClock = mock(Clock.class);

    @Before
    public void setUp() {
        mSetFlagsRule.enableFlags(android.security.Flags.FLAG_TALISMAN_THROTTLE_REFILL);
        mContext.addMockSystemService(JobScheduler.class, mMockJobScheduler);
        when(mMockJobScheduler.forNamespace(anyString())).thenReturn(mMockJobScheduler);
        when(mMockJobScheduler.getPendingJob(anyInt())).thenReturn(null);
        when(mMockJobScheduler.schedule(any())).thenReturn(JobScheduler.RESULT_SUCCESS);
        when(mClock.currentTimeMillis()).thenReturn(0L);
        mScheduler = new TrustTokenRefreshService.Scheduler(mContext, mClock);

        mService = new TrustTokenRefreshService();
        mService.attach(
                mContext,
                null, // ActivityThread not actually used in Service
                TrustTokenRefreshService.class.getName(),
                null, // token not needed when not talking with the activity manager
                mock(Application.class),
                null // mocked services don't talk with the activity manager
        );
        mService.onCreate(mInternal, mProvider);

        when(mJobParams.toString()).thenReturn("");
        when(mJobParams.getJobId()).thenReturn(TrustTokenRefreshService.REGULAR_REFRESH_JOB_ID);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_TALISMAN_ADAPTIVE_REFILL)
    public void onStartJob_adaptiveRefillFlagOn_callsAdaptiveRefillToken() {
        mService.onStartJob(mJobParams);

        verify(mInternal, timeout(5000)).adaptiveRefillTokens(eq(mProvider), any(), any());
        verify(mInternal, never()).refillTokens(any(), anyInt(), any(), any());
    }

    @Test
    @DisableFlags(android.security.Flags.FLAG_TALISMAN_ADAPTIVE_REFILL)
    public void onStartJob_adaptiveRefillFlagOff_callsRefillTokens() {
        mService.onStartJob(mJobParams);

        verify(mInternal, timeout(5000)).refillTokens(eq(mProvider), eq(1500), any(), any());
        verify(mInternal, never()).adaptiveRefillTokens(any(), any(), any());
    }

    @Test
    public void startThenStop_shouldCancel() throws Exception {
        mService.onStartJob(mJobParams);
        // The job should take at least 100 seconds. Try to trigger a cancellation.
        Thread.sleep(2000);
        mService.onStopJob(mJobParams);
    }

    @Test
    public void scheduler_scheduleRegularRefresh() {
        mScheduler.scheduleRegularRefresh();

        org.mockito.ArgumentCaptor<JobInfo> captor =
                org.mockito.ArgumentCaptor.forClass(JobInfo.class);
        verify(mMockJobScheduler).schedule(captor.capture());
        JobInfo jobInfo = captor.getValue();
        assertEquals(TrustTokenRefreshService.REGULAR_REFRESH_JOB_ID, jobInfo.getId());
    }

    @Test
    public void scheduler_scheduleUrgentRefresh() {
        mScheduler.scheduleUrgentRefresh();

        org.mockito.ArgumentCaptor<JobInfo> captor =
                org.mockito.ArgumentCaptor.forClass(JobInfo.class);
        verify(mMockJobScheduler).schedule(captor.capture());
        JobInfo jobInfo = captor.getValue();
        assertEquals(TrustTokenRefreshService.URGENT_REFRESH_JOB_ID, jobInfo.getId());
    }

    @Test
    public void scheduler_scheduleRegularRefresh_alreadyPending() {
        JobInfo mockJobInfo = mock(JobInfo.class);
        when(mMockJobScheduler.getPendingJob(anyInt())).thenReturn(mockJobInfo);

        mScheduler.scheduleRegularRefresh();

        verify(mMockJobScheduler, never()).schedule(any());
    }

    @Test
    public void scheduler_scheduleUrgentRefresh_alreadyPending() {
        JobInfo mockJobInfo = mock(JobInfo.class);
        when(mMockJobScheduler.getPendingJob(anyInt())).thenReturn(mockJobInfo);

        mScheduler.scheduleUrgentRefresh();

        verify(mMockJobScheduler, never()).schedule(any());
    }

    @Test
    public void scheduler_scheduleLowInventoryRefresh_alreadyPending() {
        JobInfo mockJobInfo = mock(JobInfo.class);
        when(mMockJobScheduler.getPendingJob(anyInt())).thenReturn(mockJobInfo);

        mScheduler.scheduleLowInventoryRefresh();

        verify(mMockJobScheduler, never()).schedule(any());
    }

    @Test
    public void scheduler_scheduleLowInventoryRefresh() {
        mScheduler.scheduleLowInventoryRefresh();

        org.mockito.ArgumentCaptor<JobInfo> captor =
                org.mockito.ArgumentCaptor.forClass(JobInfo.class);
        verify(mMockJobScheduler).schedule(captor.capture());
        JobInfo jobInfo = captor.getValue();
        assertEquals(TrustTokenRefreshService.LOW_INVENTORY_REFRESH_JOB_ID, jobInfo.getId());
    }

    @Test
    public void scheduler_scheduleUrgentRefresh_notThrottled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastUrgentRefill(
                Instant.ofEpochMilli(now - Duration.ofMinutes(6).toMillis()));

        mScheduler.scheduleUrgentRefresh();

        verify(mMockJobScheduler).schedule(any());
    }

    @Test
    public void scheduler_scheduleUrgentRefresh_throttled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastUrgentRefill(
                Instant.ofEpochMilli(now - Duration.ofMinutes(4).toMillis()));

        mScheduler.scheduleUrgentRefresh();

        verify(mMockJobScheduler, never()).schedule(any());
    }

    @Test
    public void scheduler_scheduleUrgentRefresh_systemTimeChanged_notThrottled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastUrgentRefill(
                Instant.ofEpochMilli(now + Duration.ofMinutes(1).toMillis()));

        mScheduler.scheduleUrgentRefresh();

        verify(mMockJobScheduler).schedule(any());
    }

    @Test
    public void scheduler_scheduleLowInventoryRefresh_notThrottled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastLowInventoryRefill(
                Instant.ofEpochMilli(now - Duration.ofMinutes(31).toMillis()));

        mScheduler.scheduleLowInventoryRefresh();

        verify(mMockJobScheduler).schedule(any());
    }

    @Test
    public void scheduler_scheduleLowInventoryRefresh_throttled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastLowInventoryRefill(
                Instant.ofEpochMilli(now - Duration.ofMinutes(29).toMillis()));

        mScheduler.scheduleLowInventoryRefresh();

        verify(mMockJobScheduler, never()).schedule(any());
    }

    @Test
    public void scheduler_scheduleLowInventoryRefresh_systemTimeChanged_notThrottled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastLowInventoryRefill(
                Instant.ofEpochMilli(now + Duration.ofMinutes(1).toMillis()));

        mScheduler.scheduleLowInventoryRefresh();

        verify(mMockJobScheduler).schedule(any());
    }

    @Test
    public void scheduler_scheduleAdaptiveRefresh() {
        mScheduler.scheduleAdaptiveRefresh();

        org.mockito.ArgumentCaptor<JobInfo> captor =
                org.mockito.ArgumentCaptor.forClass(JobInfo.class);
        verify(mMockJobScheduler).schedule(captor.capture());
        JobInfo jobInfo = captor.getValue();
        assertEquals(TrustTokenRefreshService.ADAPTIVE_REFRESH_JOB_ID, jobInfo.getId());
    }

    @Test
    public void scheduler_scheduleAdaptiveRefresh_alreadyPending() {
        JobInfo mockJobInfo = mock(JobInfo.class);
        when(mMockJobScheduler.getPendingJob(anyInt())).thenReturn(mockJobInfo);

        mScheduler.scheduleAdaptiveRefresh();

        verify(mMockJobScheduler, never()).schedule(any());
    }

    @Test
    public void scheduler_scheduleAdaptiveRefresh_notThrottled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastAdaptiveRefill(
                Instant.ofEpochMilli(now - Duration.ofMinutes(31).toMillis()));

        mScheduler.scheduleAdaptiveRefresh();

        verify(mMockJobScheduler).schedule(any());
    }

    @Test
    public void scheduler_scheduleAdaptiveRefresh_throttled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastAdaptiveRefill(
                Instant.ofEpochMilli(now - Duration.ofMinutes(29).toMillis()));

        mScheduler.scheduleAdaptiveRefresh();

        verify(mMockJobScheduler, never()).schedule(any());
    }

    @Test
    public void scheduler_scheduleAdaptiveRefresh_systemTimeChanged_notThrottled() {
        long now = 1000000000L;
        when(mClock.currentTimeMillis()).thenReturn(now);
        mScheduler.setLastAdaptiveRefill(
                Instant.ofEpochMilli(now + Duration.ofMinutes(1).toMillis()));

        mScheduler.scheduleAdaptiveRefresh();

        verify(mMockJobScheduler).schedule(any());
    }
}
