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

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.app.job.JobParameters;
import android.content.Context;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class TrustTokenRefreshServiceTest {
    private TrustTokenRefreshService mService;
    private Context mContext;
    private JobParameters mJobParams = mock(JobParameters.class);

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getContext();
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
}
