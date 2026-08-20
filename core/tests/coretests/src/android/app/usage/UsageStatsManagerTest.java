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

package android.app.usage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.ParceledListSlice;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public final class UsageStatsManagerTest {

    private static final String TEST_PKG = "com.android.test";
    private static final int TEST_USER_ID = 0;
    private static final long TEST_START_TIME_MILLIS = 1000L;
    private static final long TEST_END_TIME_MILLIS = 2000L;
    private static final long TEST_USAGE_DURATION_MILLIS = 1000L;

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private Context mContext;
    @Mock private IUsageStatsManager mService;

    private UsageStatsManager mUsageStatsManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mContext.getOpPackageName()).thenReturn(TEST_PKG);
        when(mContext.getUserId()).thenReturn(TEST_USER_ID);
        mUsageStatsManager = new UsageStatsManager(mContext, mService);
    }

    @Test
    @DisableFlags(android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_flagDisabled_returnsEmptyList() throws Exception {
        AppUsageDurationQuery query =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS,
                                TEST_END_TIME_MILLIS,
                                UsageStatsManager.INTERVAL_DAILY)
                        .build();

        List<AppUsageDuration> result = mUsageStatsManager.queryAppUsageDuration(query);

        assertTrue(result.isEmpty());
    }

    @Test
    @EnableFlags(android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_serviceReturnsNull_returnsEmptyList() throws Exception {
        AppUsageDurationQuery query =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS,
                                TEST_END_TIME_MILLIS,
                                UsageStatsManager.INTERVAL_DAILY)
                        .build();

        when(mService.queryAppUsageDuration(query, TEST_USER_ID, TEST_PKG)).thenReturn(null);

        List<AppUsageDuration> result = mUsageStatsManager.queryAppUsageDuration(query);

        assertTrue(result.isEmpty());
    }

    @Test
    @EnableFlags(android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_serviceThrowsRemoteException_throwsRuntimeException()
            throws Exception {
        AppUsageDurationQuery query =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS,
                                TEST_END_TIME_MILLIS,
                                UsageStatsManager.INTERVAL_DAILY)
                        .build();

        when(mService.queryAppUsageDuration(query, TEST_USER_ID, TEST_PKG))
                .thenThrow(new RemoteException("test exception"));

        try {
            mUsageStatsManager.queryAppUsageDuration(query);
            fail("Expected RuntimeException");
        } catch (RuntimeException e) {
            assertEquals("test exception", e.getCause().getMessage());
        }
    }

    @Test
    @EnableFlags(android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_serviceReturnsData_returnsData() throws Exception {
        AppUsageDurationQuery query =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS,
                                TEST_END_TIME_MILLIS,
                                UsageStatsManager.INTERVAL_DAILY)
                        .build();

        List<AppUsageDuration> expectedList = new ArrayList<>();
        expectedList.add(
                new AppUsageDuration(
                        TEST_PKG,
                        TEST_USAGE_DURATION_MILLIS,
                        TEST_START_TIME_MILLIS,
                        TEST_END_TIME_MILLIS));
        ParceledListSlice<AppUsageDuration> parceledList = new ParceledListSlice<>(expectedList);

        when(mService.queryAppUsageDuration(query, TEST_USER_ID, TEST_PKG))
                .thenReturn(parceledList);

        List<AppUsageDuration> result = mUsageStatsManager.queryAppUsageDuration(query);

        assertEquals(1, result.size());
        assertEquals(TEST_PKG, result.get(0).getPackageName());
        assertEquals(TEST_USAGE_DURATION_MILLIS, result.get(0).getTotalUsageDurationMillis());
        assertEquals(TEST_START_TIME_MILLIS, result.get(0).getStartTimeMillis());
        assertEquals(TEST_END_TIME_MILLIS, result.get(0).getEndTimeMillis());
    }

    @Test
    public void getAppStandbyBucket_serviceReturnsRare_returnsRare() throws Exception {
        when(mService.getAppStandbyBucket(TEST_PKG, TEST_PKG, TEST_USER_ID))
                .thenReturn(UsageStatsManager.STANDBY_BUCKET_RARE);
        int bucket = mUsageStatsManager.getAppStandbyBucket();
        assertEquals(UsageStatsManager.STANDBY_BUCKET_RARE, bucket);
    }

    @Test
    public void getAppStandbyBucket_serviceThrowsException_returnsActiveBucket() throws Exception {
        when(mService.getAppStandbyBucket(TEST_PKG, TEST_PKG, TEST_USER_ID))
                .thenThrow(new RemoteException("test exception"));
        int bucket = mUsageStatsManager.getAppStandbyBucket();
        assertEquals(UsageStatsManager.STANDBY_BUCKET_ACTIVE, bucket);
    }
}
