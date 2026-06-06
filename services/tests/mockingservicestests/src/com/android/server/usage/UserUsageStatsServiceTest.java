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
import static android.app.usage.UsageEvents.Event.APP_COMPONENT_USED;
import static android.app.usage.UsageEvents.Event.NOTIFICATION_SEEN;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockitoSession;

import android.app.usage.UsageEvents;
import android.app.usage.UsageEvents.Event;
import android.app.usage.UsageStatsManager;
import android.content.Context;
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
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Calendar;
import java.util.HashMap;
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

    @Mock
    private Context mContext;
    @Mock
    private StatsUpdatedListener mStatsUpdatedListener;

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
    @EnableFlags({android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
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
    @EnableFlags({android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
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
                android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS);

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
                android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS);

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
    @EnableFlags({android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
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
    @DisableFlags({android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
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
    @EnableFlags({android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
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
    @EnableFlags({android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS})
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

    private long getTimeFromCalendarDay(
            int year, int month, int day, int hour, int minute, int second, int millisecond) {
        Calendar cal = Calendar.getInstance();
        cal.set(year, month, day, hour, minute, second);
        cal.set(Calendar.MILLISECOND, millisecond);
        return cal.getTimeInMillis();
    }

    private IntervalStats createIntervalStats(long beginTime, long endTime) {
        IntervalStats stats = new IntervalStats();
        stats.beginTime = beginTime;
        stats.endTime = endTime;
        return stats;
    }

    private UsageStatsDatabase getDatabase() throws Exception {
        Field dbField = UserUsageStatsService.class.getDeclaredField("mDatabase");
        dbField.setAccessible(true);
        return (UsageStatsDatabase) dbField.get(mService);
    }
}
