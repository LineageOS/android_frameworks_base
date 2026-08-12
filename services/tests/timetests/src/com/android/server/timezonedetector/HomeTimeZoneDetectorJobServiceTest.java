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

package com.android.server.timezonedetector;

import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.telephony.TelephonyManager;

import androidx.test.runner.AndroidJUnit4;

import com.android.internal.util.test.FakeSettingsProvider;
import com.android.internal.util.test.FakeSettingsProviderRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;

@RunWith(AndroidJUnit4.class)
public class HomeTimeZoneDetectorJobServiceTest {
    @Rule public final FakeSettingsProviderRule mSettingsRule = FakeSettingsProvider.rule();
    @Rule public final TemporaryFolder mTempFolder = new TemporaryFolder();

    private Context mMockContext;
    private TelephonyManager mMockTelephonyManager;
    private PackageManager mMockPackageManager;
    private JobScheduler mMockJobScheduler;
    private ContentResolver mMockContentResolver;

    private String mOriginalTimeZoneId;
    private File mTestDir;

    public static class TestJobService extends HomeTimeZoneDetectorJobService {
        private final File mTestDir;
        TestJobService(File testDir) {
            mTestDir = testDir;
        }

        public void setContext(Context context) {
            attachBaseContext(context);
        }

        @Override
        protected File getDataDirectory() {
            return mTestDir;
        }
    }

    @Before
    public void setUp() throws Exception {
        mTestDir = mTempFolder.newFolder("JobServiceTest");
        mMockContext = mock(Context.class);

        mMockTelephonyManager = mock(TelephonyManager.class);
        mMockPackageManager = mock(PackageManager.class);
        mMockJobScheduler = mock(JobScheduler.class);

        ApplicationInfo applicationInfo = new ApplicationInfo();
        applicationInfo.targetSdkVersion = Build.VERSION_CODES.CUR_DEVELOPMENT;
        when(mMockContext.getApplicationInfo()).thenReturn(applicationInfo);

        mMockContentResolver = mSettingsRule.mockContentResolver(mMockContext);

        when(mMockContext.getContentResolver()).thenReturn(mMockContentResolver);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockContext.getSystemServiceName(JobScheduler.class))
                .thenReturn(Context.JOB_SCHEDULER_SERVICE);
        when(mMockContext.getSystemService(Context.JOB_SCHEDULER_SERVICE))
                .thenReturn(mMockJobScheduler);
        when(mMockContext.getSystemServiceName(TelephonyManager.class))
                .thenReturn(Context.TELEPHONY_SERVICE);
        when(mMockContext.getSystemService(Context.TELEPHONY_SERVICE))
                .thenReturn(mMockTelephonyManager);

        mOriginalTimeZoneId =
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID);
    }

    @After
    public void tearDown() {
        if (mMockContentResolver != null) {
            Settings.Global.putString(
                    mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID, mOriginalTimeZoneId);
        }
    }

    @Test
    public void testHomeTimeZoneDetectorJobService_onStartJob_cancelsJobIfSet() throws Exception {
        Settings.Global.putString(
                mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID, "Europe/London");

        TestJobService jobService = spy(new TestJobService(mTestDir));
        jobService.setContext(mMockContext);
        doNothing().when(jobService).callJobFinished(any(), anyBoolean());

        JobParameters mockJobParams = mock(JobParameters.class);

        jobService.onStartJob(mockJobParams);

        // Wait for background execution to complete
        verify(mMockJobScheduler, timeout(2000)).cancel(TimeZoneDetectorService.HTZ_JOB_ID);
        verify(jobService, timeout(2000)).callJobFinished(mockJobParams, false);
    }

    @Test
    public void testHomeTimeZoneDetectorJobService_onStartJob_doesNotCancelIfNotSet()
            throws Exception {
        Settings.Global.putString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID, null);

        TestJobService jobService = spy(new TestJobService(mTestDir));
        jobService.setContext(mMockContext);
        doNothing().when(jobService).callJobFinished(any(), anyBoolean());

        JobParameters mockJobParams = mock(JobParameters.class);

        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("us");

        jobService.onStartJob(mockJobParams);

        // Assert job should not be canceled, but job should definitely finish processing
        verify(jobService, timeout(2000)).callJobFinished(mockJobParams, false);
        verify(mMockJobScheduler, org.mockito.Mockito.never())
                .cancel(TimeZoneDetectorService.HTZ_JOB_ID);
    }

    @Test
    public void testHomeTimeZoneDetectorJobService_onStopJob_cancelsDetector() throws Exception {
        TestJobService jobService = spy(new TestJobService(mTestDir));
        JobParameters mockJobParams = mock(JobParameters.class);
        HomeTimeZoneDetector mockDetector = mock(HomeTimeZoneDetector.class);
        jobService.setDetectorForTests(mockDetector);

        assertFalse(jobService.onStopJob(mockJobParams));
        verify(mockDetector).cancel();
    }
}
