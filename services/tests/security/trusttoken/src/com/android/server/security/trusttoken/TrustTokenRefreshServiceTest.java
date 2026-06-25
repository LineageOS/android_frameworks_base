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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.testing.TestableContext;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class TrustTokenRefreshServiceTest {
    @Rule
    public final TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getContext());

    private TrustTokenRefreshService mService;
    private JobParameters mJobParams = mock(JobParameters.class);
    private JobScheduler mMockJobScheduler = mock(JobScheduler.class);
    private TrustTokenRefreshService.Scheduler mScheduler;

    @Before
    public void setUp() {
        mContext.addMockSystemService(JobScheduler.class, mMockJobScheduler);
        when(mMockJobScheduler.forNamespace(anyString())).thenReturn(mMockJobScheduler);
        when(mMockJobScheduler.getPendingJob(anyInt())).thenReturn(null);
        when(mMockJobScheduler.schedule(any())).thenReturn(JobScheduler.RESULT_SUCCESS);
        mScheduler = new TrustTokenRefreshService.Scheduler(mContext);

        mService = new TrustTokenRefreshService();
        mService.attach(
                mContext,
                null, // ActivityThread not actually used in Service
                TrustTokenRefreshService.class.getName(),
                null, // token not needed when not talking with the activity manager
                mock(Application.class),
                null // mocked services don't talk with the activity manager
        );
        when(mJobParams.toString()).thenReturn("");
        when(mJobParams.getJobId()).thenReturn(TrustTokenRefreshService.REGULAR_REFRESH_JOB_ID);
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
}
