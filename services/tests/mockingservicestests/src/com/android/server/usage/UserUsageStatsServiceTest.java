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

package com.android.server.usage;

import static android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED;
import static android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED;
import static android.app.usage.UsageEvents.Event.APP_COMPONENT_USED;
import static android.app.usage.UsageEvents.Event.NOTIFICATION_SEEN;
import static android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockitoSession;
import static org.mockito.Mockito.verify;

import android.app.supervision.SupervisionManager;
import android.app.usage.AppUsageDuration;
import android.app.usage.AppUsageDurationQuery;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEvents.Event;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.FileUtils;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.text.format.DateUtils;
import android.util.Log;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.usage.UserUsageStatsService.StatsUpdatedListener;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.File;
import java.lang.reflect.Field;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.TimeZone;

@RunWith(AndroidJUnit4.class)
public class UserUsageStatsServiceTest {
    private static final String TAG = UserUsageStatsServiceTest.class.getSimpleName();

    private static final int TEST_USER_ID = 0;
    private static final String TEST_PACKAGE_NAME = "test.package";
    private static final long TIME_INTERVAL_MILLIS = DateUtils.DAY_IN_MILLIS;
    private static final String LOS_ANGELES_TIME_ZONE = "America/Los_Angeles";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private UserUsageStatsService mService;
    private MockitoSession mMockitoSession;

    private File mDir;
    private TimeZone mOriginalTimeZone;

    @Mock private Context mContext;
    @Mock private StatsUpdatedListener mStatsUpdatedListener;

    @Before
    public void setUp() {
        mMockitoSession = mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .startMocking();

        mOriginalTimeZone = TimeZone.getDefault();

        // Deleting in tearDown() doesn't always work, so adding a unique suffix to each test
        // directory to ensure sequential test runs don't interfere with each other.
        mDir = new File(InstrumentationRegistry.getContext().getCacheDir(),
                "test_" + System.currentTimeMillis());
        mService = new UserUsageStatsService(mContext, TEST_USER_ID, mDir, mStatsUpdatedListener);

        HashMap<String, Long> installedPkgs = new HashMap<>();
        installedPkgs.put(TEST_PACKAGE_NAME, System.currentTimeMillis());

        mService.init(System.currentTimeMillis(), installedPkgs, true);
    }

    @After
    public void tearDown() {
        TimeZone.setDefault(mOriginalTimeZone);
        if (mDir != null && mDir.exists() && !mDir.delete()) {
            Log.d(TAG, "Failed to delete test directory");
        }
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    public void testReportEvent_eventAppearsInQueries() {
        Event event = new Event(ACTIVITY_RESUMED, SystemClock.elapsedRealtime());
        event.mPackage = TEST_PACKAGE_NAME;
        mService.reportEvent(event);

        // Force persist the event instead of waiting for it to be processed on the handler.
        mService.persistActiveStats();

        long now = System.currentTimeMillis();
        long startTime = now - TIME_INTERVAL_MILLIS;
        UsageEvents events = mService.queryEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, false /* includeTaskRoot */);

        boolean hasTestEvent = false;
        while (events != null && events.hasNextEvent()) {
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertTrue(hasTestEvent);
    }

    @Test
    public void testReportEvent_packageUsedEventNotTracked() {
        Event event = new Event(APP_COMPONENT_USED, SystemClock.elapsedRealtime());
        event.mPackage = TEST_PACKAGE_NAME;
        mService.reportEvent(event);

        // Force persist the event instead of waiting for it to be processed on the handler.
        mService.persistActiveStats();

        long now = System.currentTimeMillis();
        long startTime = now - TIME_INTERVAL_MILLIS;
        UsageEvents events = mService.queryEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, false /* includeTaskRoot */);

        boolean hasTestEvent = false;
        while (events != null && events.hasNextEvent()) {
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == APP_COMPONENT_USED) {
                hasTestEvent = true;
            }
        }
        assertFalse(hasTestEvent);
    }

    @Test
    public void testQueryEarliestEventsForPackage() {
        Event event1 = new Event(NOTIFICATION_SEEN, SystemClock.elapsedRealtime());
        event1.mPackage = TEST_PACKAGE_NAME;
        mService.reportEvent(event1);
        Event event2 = new Event(ACTIVITY_RESUMED, SystemClock.elapsedRealtime());
        event2.mPackage = TEST_PACKAGE_NAME;
        mService.reportEvent(event2);

        // Force persist the events instead of waiting for them to be processed on the handler.
        mService.persistActiveStats();

        long now = System.currentTimeMillis();
        long startTime = now - TIME_INTERVAL_MILLIS;
        UsageEvents events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        boolean hasTestEvent = false;
        int count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertTrue(hasTestEvent);
        assertEquals(2, count);
    }

    /** Tests that the API works as expected even with the caching system. */
    @Test
    public void testQueryEarliestEventsForPackage_Caching() throws Exception {
        final long forcedDiff = 5000;
        Event event1 = new Event(NOTIFICATION_SEEN, SystemClock.elapsedRealtime());
        event1.mPackage = TEST_PACKAGE_NAME;
        mService.reportEvent(event1);
        final long event1ReportTime = System.currentTimeMillis();
        Thread.sleep(forcedDiff);
        Event event2 = new Event(ACTIVITY_RESUMED, SystemClock.elapsedRealtime());
        event2.mPackage = TEST_PACKAGE_NAME;
        mService.reportEvent(event2);
        final long event2ReportTime = System.currentTimeMillis();

        // Force persist the events instead of waiting for them to be processed on the handler.
        mService.persistActiveStats();

        long now = System.currentTimeMillis();
        long startTime = now - forcedDiff * 2;
        UsageEvents events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        boolean hasTestEvent = false;
        int count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertTrue(hasTestEvent);
        assertEquals(2, count);

        // Query again
        events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        hasTestEvent = false;
        count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertTrue(hasTestEvent);
        assertEquals(2, count);

        // Query around just the first event
        now = event1ReportTime;
        startTime = now - forcedDiff * 2;
        events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        hasTestEvent = false;
        count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertFalse(hasTestEvent);
        assertEquals(1, count);

        // Shift query around the first event, still exclude the second
        now = event1ReportTime + forcedDiff / 2;
        startTime = event1ReportTime - forcedDiff / 2;
        events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        hasTestEvent = false;
        count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertFalse(hasTestEvent);
        assertEquals(1, count);

        // Shift query around the second event only
        now = event2ReportTime + 1;
        startTime = event1ReportTime + forcedDiff / 4;
        events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        hasTestEvent = false;
        count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertTrue(hasTestEvent);
        assertEquals(1, count);

        // Shift query around both events
        now = event2ReportTime + 1;
        startTime = now - forcedDiff * 2;
        events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        hasTestEvent = false;
        count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertTrue(hasTestEvent);
        assertEquals(2, count);

        // Query around just the first event and then shift end time to include second event
        now = event1ReportTime;
        startTime = now - forcedDiff * 2;
        events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        hasTestEvent = false;
        count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertFalse(hasTestEvent);
        assertEquals(1, count);

        now = event2ReportTime + 1;
        events = mService.queryEarliestEventsForPackage(
                startTime, now, TEST_PACKAGE_NAME, ACTIVITY_RESUMED);

        assertNotNull(events);
        hasTestEvent = false;
        count = 0;
        while (events.hasNextEvent()) {
            count++;
            Event outEvent = new Event();
            events.getNextEvent(outEvent);
            if (outEvent.mEventType == ACTIVITY_RESUMED) {
                hasTestEvent = true;
            }
        }
        assertTrue(hasTestEvent);
        assertEquals(2, count);
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testRollover_daylightSavingSpringForward_creates23HourBucket() {
        TimeZone.setDefault(TimeZone.getTimeZone(LOS_ANGELES_TIME_ZONE));

        // March 10, 2024, 1:00 AM PST. (Spring forward is at 2:00 AM, skipping to 3:00 AM).
        long currentTime = getTimeFromCalendarDay(2024, Calendar.MARCH, 10, 1, 0, 0, 0);

        mService.loadActiveStats(currentTime);

        long beginTime = mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY].beginTime;
        long expiryTime = mService.mDailyExpiryDate.getTimeInMillis();

        // Begin time should be March 10, 2024, 00:00:00 PST
        long expectedBeginTime = getTimeFromCalendarDay(2024, Calendar.MARCH, 10, 0, 0, 0, 0);
        assertEquals(expectedBeginTime, beginTime);

        // Expiry time should be March 11, 2024, 00:00:00 PDT
        long expectedExpiryTime = getTimeFromCalendarDay(2024, Calendar.MARCH, 11, 0, 0, 0, 0);
        assertEquals(expectedExpiryTime, expiryTime);

        // The duration of this day bucket should be exactly 23 hours due to spring forward
        assertEquals(23 * DateUtils.HOUR_IN_MILLIS, expiryTime - beginTime);
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testRollover_daylightSavingFallBack_creates25HourBucket() {
        TimeZone.setDefault(TimeZone.getTimeZone(LOS_ANGELES_TIME_ZONE));

        // Nov 3, 2024, 1:00 AM PDT. (Fall back is at 2:00 AM, repeating 1:00 AM as PST).
        long currentTime = getTimeFromCalendarDay(2024, Calendar.NOVEMBER, 3, 1, 0, 0, 0);

        mService.loadActiveStats(currentTime);

        long beginTime = mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY].beginTime;
        long expiryTime = mService.mDailyExpiryDate.getTimeInMillis();

        // Begin time should be Nov 3, 2024, 00:00:00 PDT
        long expectedBeginTime = getTimeFromCalendarDay(2024, Calendar.NOVEMBER, 3, 0, 0, 0, 0);
        assertEquals(expectedBeginTime, beginTime);

        // Expiry time should be Nov 4, 2024, 00:00:00 PST
        long expectedExpiryTime = getTimeFromCalendarDay(2024, Calendar.NOVEMBER, 4, 0, 0, 0, 0);
        assertEquals(expectedExpiryTime, expiryTime);

        // The duration of this day bucket should be exactly 25 hours due to fall back
        assertEquals(25 * DateUtils.HOUR_IN_MILLIS, expiryTime - beginTime);
    }

    @Test
    public void testRollover_existingBucketDoesNotAlignToMidnight() throws Exception {
        mSetFlagsRule.disableFlags(
                FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS);

        TimeZone.setDefault(TimeZone.getTimeZone(LOS_ANGELES_TIME_ZONE));

        // Simulate existing behavior: bucket created at 9:00 AM
        long nineAm = getTimeFromCalendarDay(2024, Calendar.MAY, 1, 9, 0, 0, 0);

        getDatabase()
                .putUsageStats(
                        UsageStatsManager.INTERVAL_DAILY, createIntervalStats(nineAm, nineAm + 1));

        mService.loadActiveStats(nineAm);

        // Verify current behavior expiry would be exactly 24 hours later (9:00 AM next day)
        assertEquals(nineAm + DateUtils.DAY_IN_MILLIS, mService.mDailyExpiryDate.getTimeInMillis());

        // Enable new behavior and simulate a new event coming in at 10:00 AM
        mSetFlagsRule.enableFlags(
                FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS);

        long tenAm = nineAm + DateUtils.HOUR_IN_MILLIS;
        mService.loadActiveStats(tenAm);

        // Verify the bucket was kept (beginTime is still 9:00 AM)
        long beginTime = mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY].beginTime;
        assertEquals(nineAm, beginTime);

        // Verify the expiry date was snapped to midnight (May 2, 00:00:00)
        long expectedExpiryTime = getTimeFromCalendarDay(2024, Calendar.MAY, 2, 0, 0, 0, 0);
        long expiryTime = mService.mDailyExpiryDate.getTimeInMillis();

        assertEquals(expectedExpiryTime, expiryTime);
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testLoadActiveStats_createsAlignedBuckets() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // May 15, 2024, 10:30:15 AM
        long currentTime = getTimeFromCalendarDay(2024, Calendar.MAY, 15, 10, 30, 15, 500);

        mService.loadActiveStats(currentTime);

        // Daily: May 15, 2024, 00:00:00
        long expectedDailyBeginTime = getTimeFromCalendarDay(2024, Calendar.MAY, 15, 0, 0, 0, 0);
        assertEquals(
                expectedDailyBeginTime,
                mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY].beginTime);

        // Weekly: Start of the week (e.g., May 13, 2024, 00:00:00 Monday)
        long expectedWeeklyBeginTime = getTimeFromCalendarDay(2024, Calendar.MAY, 13, 0, 0, 0, 0);
        assertEquals(
                expectedWeeklyBeginTime,
                mService.mCurrentStats[UsageStatsManager.INTERVAL_WEEKLY].beginTime);

        // Monthly: May 1, 2024, 00:00:00
        long expectedMonthlyBeginTime = getTimeFromCalendarDay(2024, Calendar.MAY, 1, 0, 0, 0, 0);
        assertEquals(
                expectedMonthlyBeginTime,
                mService.mCurrentStats[UsageStatsManager.INTERVAL_MONTHLY].beginTime);

        // Yearly: Jan 1, 2024, 00:00:00
        long expectedYearlyBeginTime =
                getTimeFromCalendarDay(2024, Calendar.JANUARY, 1, 0, 0, 0, 0);
        assertEquals(
                expectedYearlyBeginTime,
                mService.mCurrentStats[UsageStatsManager.INTERVAL_YEARLY].beginTime);
    }

    @Test
    @DisableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testLoadActiveStats_legacyPath() {
        long currentTime = System.currentTimeMillis();
        mService.loadActiveStats(currentTime);

        // Legacy path should use the exact millisecond for all intervals
        assertEquals(
                currentTime, mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY].beginTime);
        assertEquals(
                currentTime, mService.mCurrentStats[UsageStatsManager.INTERVAL_WEEKLY].beginTime);
        assertEquals(
                currentTime, mService.mCurrentStats[UsageStatsManager.INTERVAL_MONTHLY].beginTime);
        assertEquals(
                currentTime, mService.mCurrentStats[UsageStatsManager.INTERVAL_YEARLY].beginTime);
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testLoadActiveStats_existingAlignedBucketIsValid() throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // Simulate existing aligned bucket: created at exactly midnight
        long midnightToday = getTimeFromCalendarDay(2024, Calendar.MAY, 1, 0, 0, 0, 0);

        getDatabase()
                .putUsageStats(
                        UsageStatsManager.INTERVAL_DAILY,
                        createIntervalStats(midnightToday, midnightToday + 1));

        // Simulate a new event coming in at 10:00 AM today
        long tenAmToday = midnightToday + 10 * DateUtils.HOUR_IN_MILLIS;
        mService.loadActiveStats(tenAmToday);

        // Verify the existing bucket was loaded and kept
        long beginTime = mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY].beginTime;
        assertEquals(midnightToday, beginTime);

        // Verify the expiry date is exactly midnight tomorrow
        long expectedExpiryTime = getTimeFromCalendarDay(2024, Calendar.MAY, 2, 0, 0, 0, 0);
        assertEquals(expectedExpiryTime, mService.mDailyExpiryDate.getTimeInMillis());
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testLoadActiveStats_existingAlignedBucketIsExpired() throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // Simulate existing aligned bucket: created at exactly midnight yesterday
        long midnightYesterday = getTimeFromCalendarDay(2024, Calendar.MAY, 1, 0, 0, 0, 0);

        getDatabase()
                .putUsageStats(
                        UsageStatsManager.INTERVAL_DAILY,
                        createIntervalStats(midnightYesterday, midnightYesterday + 1));

        // Simulate a new event coming in at 10:00 AM today
        long midnightToday = midnightYesterday + DateUtils.DAY_IN_MILLIS;
        long tenAmToday = midnightToday + 10 * DateUtils.HOUR_IN_MILLIS;
        mService.loadActiveStats(tenAmToday);

        // Verify a NEW bucket was created for today
        long beginTime = mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY].beginTime;
        assertEquals(midnightToday, beginTime);

        // Verify the expiry date is exactly midnight tomorrow
        long expectedExpiryTime = getTimeFromCalendarDay(2024, Calendar.MAY, 3, 0, 0, 0, 0);
        assertEquals(expectedExpiryTime, mService.mDailyExpiryDate.getTimeInMillis());
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testQueryAppUsageDuration_returnsAppUsageDurationWithCorrectTimeRange()
            throws Exception {
        Instant todayMidnight = getMidnightOffsetDays(0);
        Instant yesterdayMidnight = getMidnightOffsetDays(-1);

        IntervalStats yesterdayStats =
                createIntervalStats(yesterdayMidnight.toEpochMilli(), todayMidnight.toEpochMilli());

        long eventTime = yesterdayMidnight.toEpochMilli() + 2 * DateUtils.HOUR_IN_MILLIS;
        addUsageEvent(yesterdayStats, TEST_PACKAGE_NAME, eventTime, 1000);

        getDatabase().putUsageStats(UsageStatsManager.INTERVAL_DAILY, yesterdayStats);

        List<AppUsageDuration> appUsageDurations =
                mService.queryAppUsageDuration(
                        new AppUsageDurationQuery.Builder(
                                        yesterdayMidnight.toEpochMilli(),
                                        todayMidnight.toEpochMilli(),
                                        UsageStatsManager.INTERVAL_DAILY)
                                .build());

        assertFalse(appUsageDurations.isEmpty());

        AppUsageDuration usageDuration = appUsageDurations.get(0);
        assertEquals(TEST_PACKAGE_NAME, usageDuration.getPackageName());
        assertEquals(1000, usageDuration.getTotalUsageDurationMillis());
        assertEquals(yesterdayMidnight.toEpochMilli(), usageDuration.getStartTimeMillis());
        assertEquals(todayMidnight.toEpochMilli(), usageDuration.getEndTimeMillis());
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testQueryAppUsageDuration_returnsAppUsageDurationForMultipleDays()
            throws Exception {
        Instant todayMidnight = getMidnightOffsetDays(0);
        Instant yesterdayMidnight = getMidnightOffsetDays(-1);
        Instant tomorrowMidnight = getMidnightOffsetDays(1);

        UsageStatsDatabase db = getDatabase();

        // Rebuild Yesterday
        IntervalStats yesterdayStats = createIntervalStats(
                yesterdayMidnight.toEpochMilli(), todayMidnight.toEpochMilli());
        long day1Time = yesterdayMidnight.toEpochMilli() + 2 * DateUtils.HOUR_IN_MILLIS;

        addUsageEvent(yesterdayStats, TEST_PACKAGE_NAME, day1Time, 1000);

        db.putUsageStats(UsageStatsManager.INTERVAL_DAILY, yesterdayStats);

        // Rebuild Today
        IntervalStats todayStats = createIntervalStats(
                todayMidnight.toEpochMilli(), tomorrowMidnight.toEpochMilli());

        long day2Time = todayMidnight.toEpochMilli() + 2 * DateUtils.HOUR_IN_MILLIS;

        addUsageEvent(todayStats, TEST_PACKAGE_NAME, day2Time, 2000);

        // Simulate todayStats being the current active in-memory bucket, not yet persisted to
        // DB. queryAppUsageDuration should merge historical stats from the DB with this active
        // bucket.
        mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY] = todayStats;

        List<AppUsageDuration> appUsageDurations =
                mService.queryAppUsageDuration(
                        new AppUsageDurationQuery.Builder(
                                        yesterdayMidnight.toEpochMilli(),
                                        tomorrowMidnight.toEpochMilli(),
                                        UsageStatsManager.INTERVAL_DAILY)
                                .build());

        assertEquals(2, appUsageDurations.size());

        AppUsageDuration day1Usage = appUsageDurations.get(0);
        assertEquals(TEST_PACKAGE_NAME, day1Usage.getPackageName());
        assertEquals(1000, day1Usage.getTotalUsageDurationMillis());
        assertEquals(yesterdayMidnight.toEpochMilli(), day1Usage.getStartTimeMillis());
        assertEquals(todayMidnight.toEpochMilli(), day1Usage.getEndTimeMillis());

        AppUsageDuration day2Usage = appUsageDurations.get(1);
        assertEquals(TEST_PACKAGE_NAME, day2Usage.getPackageName());
        assertEquals(todayMidnight.toEpochMilli(), day2Usage.getStartTimeMillis());
        assertEquals(tomorrowMidnight.toEpochMilli(), day2Usage.getEndTimeMillis());
        assertEquals(2000, day2Usage.getTotalUsageDurationMillis());
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testQueryAppUsageDuration_truncatesStartTimeForOlderQueries() throws Exception {
        Instant todayMidnight = getMidnightOffsetDays(0);
        Instant oldMidnight = getMidnightOffsetDays(-31);
        Instant oldMidnightNextDay = getMidnightOffsetDays(-30);
        Instant recentMidnight = getMidnightOffsetDays(-5);
        Instant recentMidnightNextDay = getMidnightOffsetDays(-4);

        UsageStatsDatabase db = getDatabase();

        // Insert data on the 31st day ago (just outside the 30-day valid window)
        IntervalStats oldStats = createIntervalStats(
                  oldMidnight.toEpochMilli(), oldMidnightNextDay.toEpochMilli());
        addUsageEvent(oldStats, TEST_PACKAGE_NAME, oldMidnight.toEpochMilli() + 1000, 1000);
        db.putUsageStats(UsageStatsManager.INTERVAL_DAILY, oldStats);

        // Insert data within the valid 30-day window (e.g., 5 days ago)
        IntervalStats recentStats = createIntervalStats(
                recentMidnight.toEpochMilli(), recentMidnightNextDay.toEpochMilli());
        addUsageEvent(recentStats, TEST_PACKAGE_NAME, recentMidnight.toEpochMilli() + 1000, 2000);
        db.putUsageStats(UsageStatsManager.INTERVAL_DAILY, recentStats);

        // Test start time older than 30 days (UsageStatsManager.MAX_QUERY_AGE_DAYS)
        Instant tooOld = todayMidnight.minus(31, ChronoUnit.DAYS);
        List<AppUsageDuration> result =
                mService.queryAppUsageDuration(
                        new AppUsageDurationQuery.Builder(
                                        tooOld.toEpochMilli(),
                                        System.currentTimeMillis(),
                                        UsageStatsManager.INTERVAL_DAILY)
                                .build());
        // Truncated start time should retrieve data inside the 30-day window but ignore too old
        // data.
        assertEquals(1, result.size());
        assertAppUsageDurationForPackage(result, TEST_PACKAGE_NAME, 2000);
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testQueryAppUsageDuration_returnsAppUsageDurationForMultiplePackages()
            throws Exception {
        Instant todayMidnight = getMidnightOffsetDays(0);
        Instant yesterdayMidnight = getMidnightOffsetDays(-1);

        IntervalStats yesterdayStats = createIntervalStats(
                yesterdayMidnight.toEpochMilli(), todayMidnight.toEpochMilli());

        long eventTime = yesterdayMidnight.toEpochMilli() + 2 * DateUtils.HOUR_IN_MILLIS;
        addUsageEvent(yesterdayStats, TEST_PACKAGE_NAME, eventTime, 1000);

        String package2 = "com.test.package2";
        addUsageEvent(yesterdayStats, package2, eventTime + 2000, 3000);

        getDatabase().putUsageStats(UsageStatsManager.INTERVAL_DAILY, yesterdayStats);

        List<AppUsageDuration> appUsageDurations =
                mService.queryAppUsageDuration(
                        new AppUsageDurationQuery.Builder(
                                        yesterdayMidnight.toEpochMilli(),
                                        todayMidnight.toEpochMilli(),
                                        UsageStatsManager.INTERVAL_DAILY)
                                .build());

        assertEquals(2, appUsageDurations.size());

        assertAppUsageDurationForPackage(appUsageDurations, TEST_PACKAGE_NAME, 1000);
        assertAppUsageDurationForPackage(appUsageDurations, package2, 3000);
    }

    private void assertAppUsageDurationForPackage(
            List<AppUsageDuration> appUsageDurations, String packageName, long expectedDuration) {
        boolean found = false;
        for (AppUsageDuration usageDuration : appUsageDurations) {
            if (packageName.equals(usageDuration.getPackageName())) {
                assertEquals(expectedDuration, usageDuration.getTotalUsageDurationMillis());
                found = true;
                break;
            }
        }
        assertTrue("Missing usage for package " + packageName, found);
    }

    private Instant getMidnightOffsetDays(int offsetDays) {
        return Instant.ofEpochMilli(System.currentTimeMillis())
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .atStartOfDay(ZoneId.systemDefault())
                .plusDays(offsetDays)
                .toInstant();
    }

    private void addUsageEvent(
            IntervalStats stats, String packageName, long startTime, long durationMillis) {
        Event resumeEvent = new Event(ACTIVITY_RESUMED, startTime);
        resumeEvent.mPackage = packageName;
        stats.addEvent(resumeEvent);
        stats.update(packageName, /* componentName= */ null, startTime, ACTIVITY_RESUMED, 0);

        long stopTime = startTime + durationMillis;
        Event stopEvent = new Event(ACTIVITY_STOPPED, stopTime);
        stopEvent.mPackage = packageName;
        stats.addEvent(stopEvent);
        stats.update(packageName, /* componentName= */ null, stopTime, ACTIVITY_STOPPED, 0);
    }

    private long getTimeFromCalendarDay(
            int year, int month, int day, int hour, int minute, int second, int millisecond) {
        Calendar cal = Calendar.getInstance();
        cal.set(year, month, day, hour, minute, second);
        cal.set(Calendar.MILLISECOND, millisecond);
        return cal.getTimeInMillis();
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testQueryAppUsageDuration_nonMidnightQuery_returnsMidnightAlignedDurations()
            throws Exception {
        long currentTimeMillis = System.currentTimeMillis();

        Instant todayMidnight =
                Instant.ofEpochMilli(currentTimeMillis)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .atStartOfDay(ZoneId.systemDefault())
                        .toInstant();
        Instant tomorrowMidnight =
                todayMidnight.atZone(ZoneId.systemDefault()).plusDays(1).toInstant();
        Instant dayAfterTomorrowMidnight =
                tomorrowMidnight.atZone(ZoneId.systemDefault()).plusDays(1).toInstant();

        // Day 1 usage at Noon today (1 second)
        IntervalStats day1Stats = createIntervalStats(
                todayMidnight.toEpochMilli(), tomorrowMidnight.toEpochMilli());
        long noonTodayEpoch = todayMidnight.toEpochMilli() + 12 * DateUtils.HOUR_IN_MILLIS;
        addUsageEvent(day1Stats, TEST_PACKAGE_NAME, noonTodayEpoch, 1000);
        getDatabase().putUsageStats(UsageStatsManager.INTERVAL_DAILY, day1Stats);

        // Day 2 usage at Noon tomorrow (2 seconds)
        IntervalStats day2Stats = createIntervalStats(
                tomorrowMidnight.toEpochMilli(), dayAfterTomorrowMidnight.toEpochMilli());
        long noonTomorrowEpoch = tomorrowMidnight.toEpochMilli() + 12 * DateUtils.HOUR_IN_MILLIS;
        addUsageEvent(day2Stats, TEST_PACKAGE_NAME, noonTomorrowEpoch, 2000);
        getDatabase().putUsageStats(UsageStatsManager.INTERVAL_DAILY, day2Stats);

        // Advance the active in-memory stats bucket past the query range (Day 3).
        // This ensures the query looks up both Day 1 and Day 2 from the database (on disk).
        mService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY] = createIntervalStats(
                dayAfterTomorrowMidnight.toEpochMilli(),
                dayAfterTomorrowMidnight.toEpochMilli() + DateUtils.HOUR_IN_MILLIS);

        // Query from 9 AM today to 9 AM tomorrow
        long queryStartTime = todayMidnight.toEpochMilli() + 9 * DateUtils.HOUR_IN_MILLIS;
        long queryEndTime = tomorrowMidnight.toEpochMilli() + 9 * DateUtils.HOUR_IN_MILLIS;

        List<AppUsageDuration> appUsageDurations =
                mService.queryAppUsageDuration(
                        new AppUsageDurationQuery.Builder(
                                        queryStartTime,
                                        queryEndTime,
                                        UsageStatsManager.INTERVAL_DAILY)
                                .build());

        assertNotNull(appUsageDurations);
        assertEquals("Expected usage for 2 separate days", 2, appUsageDurations.size());

        // Verify that despite the 9 AM query, the returned buckets are aligned to midnight
        verifyAppUsageDuration(appUsageDurations.get(0), todayMidnight, tomorrowMidnight);
        verifyAppUsageDuration(
                appUsageDurations.get(1), tomorrowMidnight, dayAfterTomorrowMidnight);
    }

    private IntervalStats createIntervalStats(long beginTime, long endTime) {
        IntervalStats stats = new IntervalStats();
        stats.beginTime = beginTime;
        stats.endTime = endTime;
        return stats;
    }

    private UsageStatsDatabase getDatabase() throws Exception {
        return getDatabase(mService);
    }

    private UsageStatsDatabase getDatabase(UserUsageStatsService service) throws Exception {
        Field dbField = UserUsageStatsService.class.getDeclaredField("mDatabase");
        dbField.setAccessible(true);
        return (UsageStatsDatabase) dbField.get(service);
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testInit_supervisionEnabled_setsRetentionTo30Days() throws Exception {
        SupervisionManager mockSm = getMockSupervisionManager();
        doReturn(true).when(mockSm).isSupervisionEnabledForUser(eq(TEST_USER_ID));

        HashMap<String, Long> installedPkgs = new HashMap<>();
        installedPkgs.put(TEST_PACKAGE_NAME, System.currentTimeMillis());

        File testDir = new File(InstrumentationRegistry.getContext().getCacheDir(),
                "test_init_1_" + System.currentTimeMillis());
        try {
            UserUsageStatsService service = new UserUsageStatsService(
                    mContext, TEST_USER_ID, testDir, mStatsUpdatedListener);
            service.init(System.currentTimeMillis(), installedPkgs, false);

            assertEquals(
                    UserUsageStatsService.SUPERVISED_DAILY_STAT_RETENTION_DAYS,
                    getDatabase(service).getDailyStatRetentionDays());
        } finally {
            FileUtils.deleteContentsAndDir(testDir);
        }
    }

    @Test
    @DisableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testInit_flagDisabled_setsRetentionTo10Days() throws Exception {
        HashMap<String, Long> installedPkgs = new HashMap<>();
        installedPkgs.put(TEST_PACKAGE_NAME, System.currentTimeMillis());

        File testDir = new File(InstrumentationRegistry.getContext().getCacheDir(),
                "test_init_2_" + System.currentTimeMillis());
        try {
            UserUsageStatsService service = new UserUsageStatsService(
                    mContext, TEST_USER_ID, testDir, mStatsUpdatedListener);
            service.init(System.currentTimeMillis(), installedPkgs, false);

            assertEquals(
                    UsageStatsDatabase.DEFAULT_DAILY_STAT_RETENTION_DAYS,
                    getDatabase(service).getDailyStatRetentionDays());
        } finally {
            FileUtils.deleteContentsAndDir(testDir);
        }
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testInit_flagEnabled_supervisionDisabled_setsRetentionTo10Days() throws Exception {
        HashMap<String, Long> installedPkgs = new HashMap<>();
        installedPkgs.put(TEST_PACKAGE_NAME, System.currentTimeMillis());

        File testDir = new File(InstrumentationRegistry.getContext().getCacheDir(),
                "test_init_3_" + System.currentTimeMillis());
        try {
            UserUsageStatsService service = new UserUsageStatsService(
                    mContext, TEST_USER_ID, testDir, mStatsUpdatedListener);
            service.init(System.currentTimeMillis(), installedPkgs, true);

            assertEquals(
                    UsageStatsDatabase.DEFAULT_DAILY_STAT_RETENTION_DAYS,
                    getDatabase(service).getDailyStatRetentionDays());
        } finally {
            FileUtils.deleteContentsAndDir(testDir);
        }
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testSupervisionStateChanges_updatesDailyRetentionDays() throws Exception {
        SupervisionManager mockSm = getMockSupervisionManager();
        doReturn(true).when(mockSm).isSupervisionEnabledForUser(eq(TEST_USER_ID));

        HashMap<String, Long> installedPkgs = new HashMap<>();
        installedPkgs.put(TEST_PACKAGE_NAME, System.currentTimeMillis());

        File testDir = new File(InstrumentationRegistry.getContext().getCacheDir(),
                "test_supervision_state_" + System.currentTimeMillis());
        try {
            UserUsageStatsService service = new UserUsageStatsService(
                    mContext, TEST_USER_ID, testDir, mStatsUpdatedListener);

            service.init(System.currentTimeMillis(), installedPkgs, false);

            // Initial daily retention days should be MAX_QUERY_AGE_DAYS
            assertEquals(
                    UserUsageStatsService.SUPERVISED_DAILY_STAT_RETENTION_DAYS,
                    getDatabase(service).getDailyStatRetentionDays());

            SupervisionManager.SupervisionListener listener = getSupervisionListener(mockSm);
            doAnswer(invocation -> {
                boolean enabled = (boolean) invocation.getArgument(1);
                service.onSupervisionChanged(enabled);
                return null;
            }).when(mStatsUpdatedListener).onSupervisionChanged(eq(TEST_USER_ID),
                    ArgumentMatchers.anyBoolean());
            // Trigger onSupervisionDisabled
            listener.onSupervisionDisabled(TEST_USER_ID);
            assertEquals(
                    UsageStatsDatabase.DEFAULT_DAILY_STAT_RETENTION_DAYS,
                    getDatabase(service).getDailyStatRetentionDays());

            // Trigger onSupervisionEnabled
            listener.onSupervisionEnabled(TEST_USER_ID);
            assertEquals(
                    UserUsageStatsService.SUPERVISED_DAILY_STAT_RETENTION_DAYS,
                    getDatabase(service).getDailyStatRetentionDays());

            // Verify unregistration on userStopped
            service.userStopped();
            verify(mockSm).unregisterSupervisionListener(listener);
        } finally {
            FileUtils.deleteContentsAndDir(testDir);
        }
    }

    @Test
    @EnableFlags({FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
    public void testSupervisionDisabled_immediatelyPrunesDatabase() throws Exception {
        SupervisionManager mockSm = getMockSupervisionManager();
        doReturn(true).when(mockSm).isSupervisionEnabledForUser(eq(TEST_USER_ID));

        HashMap<String, Long> installedPkgs = new HashMap<>();
        installedPkgs.put(TEST_PACKAGE_NAME, System.currentTimeMillis());

        File testDir = new File(InstrumentationRegistry.getContext().getCacheDir(),
                "test_supervision_pruning_" + System.currentTimeMillis());
        try {
            UserUsageStatsService service = new UserUsageStatsService(
                    mContext, TEST_USER_ID, testDir, mStatsUpdatedListener);
            service.init(System.currentTimeMillis(), installedPkgs, false);

            // Inject a mockito spy of the database back into the service
            UsageStatsDatabase databaseSpy = org.mockito.Mockito.spy(getDatabase(service));
            Field dbField = UserUsageStatsService.class.getDeclaredField("mDatabase");
            dbField.setAccessible(true);
            dbField.set(service, databaseSpy);
            doAnswer(invocation -> {
                boolean enabled = (boolean) invocation.getArgument(1);
                service.onSupervisionChanged(enabled);
                return null;
            }).when(mStatsUpdatedListener).onSupervisionChanged(eq(TEST_USER_ID),
                    ArgumentMatchers.anyBoolean());

            getSupervisionListener(mockSm).onSupervisionDisabled(TEST_USER_ID);

            // Verify that prune was called on the database
            verify(databaseSpy).prune(ArgumentMatchers.anyLong());
        } finally {
            FileUtils.deleteContentsAndDir(testDir);
        }
    }

    private void verifyAppUsageDuration(
            AppUsageDuration appUsageDuration, Instant startTime, Instant endTime) {
        assertEquals(TEST_PACKAGE_NAME, appUsageDuration.getPackageName());
        assertEquals(startTime.toEpochMilli(), appUsageDuration.getStartTimeMillis());
        assertEquals(endTime.toEpochMilli(), appUsageDuration.getEndTimeMillis());
    }

    private SupervisionManager getMockSupervisionManager() {
        SupervisionManager mockSm = mock(SupervisionManager.class);
        doReturn(mockSm).when(mContext).getSystemService(SupervisionManager.class);
        return mockSm;
    }

    private SupervisionManager.SupervisionListener getSupervisionListener(SupervisionManager mockSm)
            throws Exception {
        ArgumentCaptor<SupervisionManager.SupervisionListener> listenerCaptor =
                ArgumentCaptor.forClass(SupervisionManager.SupervisionListener.class);
        verify(mockSm)
                .registerSupervisionListenerForUser(eq(TEST_USER_ID), listenerCaptor.capture());
        return listenerCaptor.getValue();
    }
}
