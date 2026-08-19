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

package com.android.server.timezonedetector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.UiAutomation;
import android.content.Context;
import android.icu.text.DateFormat;
import android.icu.text.SimpleDateFormat;
import android.icu.util.TimeZone;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.timezone.flags.Flags;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.time.Duration;

/** Unit tests for {@link TimeZoneNotificationUtils}. */
@RunWith(JUnit4.class)
public class TimeZoneNotificationUtilsTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String INTERACT_ACROSS_USERS_FULL_PERMISSION =
            "android.permission.INTERACT_ACROSS_USERS_FULL";
    private static final String WRITE_SECURE_SETTINGS_PERMISSION =
            "android.permission.WRITE_SECURE_SETTINGS";

    private Context mContext;
    private UiAutomation mUiAutomation;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().getContext();
        mUiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        mUiAutomation.adoptShellPermissionIdentity(
                INTERACT_ACROSS_USERS_FULL_PERMISSION, WRITE_SECURE_SETTINGS_PERMISSION);
    }

    @After
    public void tearDown() {
        try {
            Settings.Global.putString(
                    mContext.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID, null);
        } finally {
            mUiAutomation.dropShellPermissionIdentity();
        }
    }

    @Test
    public void formatDuration_hours() {
        String result = TimeZoneNotificationUtils.formatDuration(mContext, Duration.ofHours(3));
        assertEquals("3 hours", result);
    }

    @Test
    public void formatDuration_minutes() {
        String result = TimeZoneNotificationUtils.formatDuration(mContext, Duration.ofMinutes(30));
        assertEquals("30 minutes", result);
    }

    @Test
    public void formatDuration_hoursAndMinutesPlural() {
        String result =
                TimeZoneNotificationUtils.formatDuration(mContext, Duration.ofMinutes(60 * 4 + 30));
        assertEquals("4 hours and 30 minutes", result);
    }

    @Test
    public void formatDuration_hoursAndMinutes() {
        String result =
                TimeZoneNotificationUtils.formatDuration(
                        mContext, Duration.ofHours(1).plusMinutes(30));
        assertTrue(result.contains("1 hour"));
        assertTrue(result.contains("30 minutes"));
    }

    @Test
    public void formatDuration_zero() {
        String result = TimeZoneNotificationUtils.formatDuration(mContext, Duration.ZERO);
        assertEquals("0 minutes", result);
    }

    @Test
    public void formatInZone() {
        DateFormat offsetFormat = SimpleDateFormat.getInstanceForSkeleton("ZZZZ");
        TimeZone timeZone = TimeZone.getTimeZone("Europe/London");
        // 2025-01-01 00:00:00 UTC
        long timeMillis = 1735689600000L;
        String formatted =
                TimeZoneNotificationUtils.formatInZone(offsetFormat, timeZone, timeMillis);
        assertEquals("GMT+00:00", formatted);
    }

    @Test
    @DisableFlags({Flags.FLAG_ENABLE_HOME_TIME_ZONE_API})
    public void calculateHomeTimeZoneDifference_flagDisabled_returnsNull() {
        Settings.Global.putString(
                mContext.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID, "Europe/Paris");
        TimeZone currentZone = TimeZone.getTimeZone("Europe/London");
        long timeMillis = 1735689600000L;

        assertNull(
                TimeZoneNotificationUtils.calculateHomeTimeZoneDifference(
                        mContext, currentZone, timeMillis));
    }

    @Test
    @EnableFlags({Flags.FLAG_ENABLE_HOME_TIME_ZONE_API})
    public void calculateHomeTimeZoneDifference_noHomeTimeZone_returnsNull() {
        Settings.Global.putString(
                mContext.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID, null);
        TimeZone currentZone = TimeZone.getTimeZone("Europe/London");
        long timeMillis = 1735689600000L;

        assertNull(
                TimeZoneNotificationUtils.calculateHomeTimeZoneDifference(
                        mContext, currentZone, timeMillis));
    }

    @Test
    @EnableFlags({Flags.FLAG_ENABLE_HOME_TIME_ZONE_API})
    public void calculateHomeTimeZoneDifference_sameZoneId_returnsSame() {
        Settings.Global.putString(
                mContext.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID, "Europe/London");
        TimeZone currentZone = TimeZone.getTimeZone("Europe/London");
        long timeMillis = 1735689600000L;

        TimeZoneNotificationUtils.HomeTimeZoneDifference diff =
                TimeZoneNotificationUtils.calculateHomeTimeZoneDifference(
                        mContext, currentZone, timeMillis);
        assertNotNull(diff);
        assertTrue(diff.isSame());
        assertFalse(diff.isAhead());
        assertFalse(diff.isBehind());
        assertEquals(Duration.ZERO, diff.getDuration());
        assertNull(diff.getFormattedDuration());
    }

    @Test
    @EnableFlags({Flags.FLAG_ENABLE_HOME_TIME_ZONE_API})
    public void calculateHomeTimeZoneDifference_invalidHomeZone_returnsNull() {
        Settings.Global.putString(
                mContext.getContentResolver(),
                Settings.Global.HOME_TIME_ZONE_ID,
                "Invalid/Unknown_Zone");
        TimeZone currentZone = TimeZone.getTimeZone("Europe/London");
        long timeMillis = 1735689600000L;

        assertNull(
                TimeZoneNotificationUtils.calculateHomeTimeZoneDifference(
                        mContext, currentZone, timeMillis));
    }

    @Test
    @EnableFlags({Flags.FLAG_ENABLE_HOME_TIME_ZONE_API})
    public void calculateHomeTimeZoneDifference_sameOffset_returnsSame() {
        // Europe/Rome and Europe/Paris both have UTC+1 in winter
        Settings.Global.putString(
                mContext.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID, "Europe/Rome");
        TimeZone currentZone = TimeZone.getTimeZone("Europe/Paris");
        long timeMillis = 1735689600000L;

        TimeZoneNotificationUtils.HomeTimeZoneDifference diff =
                TimeZoneNotificationUtils.calculateHomeTimeZoneDifference(
                        mContext, currentZone, timeMillis);
        assertNotNull(diff);
        assertTrue(diff.isSame());
        assertFalse(diff.isAhead());
        assertFalse(diff.isBehind());
        assertEquals(Duration.ZERO, diff.getDuration());
        assertNull(diff.getFormattedDuration());
    }

    @Test
    @EnableFlags({Flags.FLAG_ENABLE_HOME_TIME_ZONE_API})
    public void calculateHomeTimeZoneDifference_currentBehindHome() {
        // Current is Europe/London (UTC+0 in winter), Home is Europe/Paris (UTC+1 in winter)
        Settings.Global.putString(
                mContext.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID, "Europe/Paris");
        TimeZone currentZone = TimeZone.getTimeZone("Europe/London");
        long timeMillis = 1735689600000L;

        TimeZoneNotificationUtils.HomeTimeZoneDifference diff =
                TimeZoneNotificationUtils.calculateHomeTimeZoneDifference(
                        mContext, currentZone, timeMillis);
        assertNotNull(diff);
        assertFalse(diff.isAhead());
        assertEquals(Duration.ofHours(1), diff.getDuration());
        assertEquals("1 hour", diff.getFormattedDuration());
    }

    @Test
    @EnableFlags({Flags.FLAG_ENABLE_HOME_TIME_ZONE_API})
    public void calculateHomeTimeZoneDifference_currentAheadOfHome() {
        // Current is Europe/Paris (UTC+1 in winter), Home is Europe/London (UTC+0 in winter)
        Settings.Global.putString(
                mContext.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID, "Europe/London");
        TimeZone currentZone = TimeZone.getTimeZone("Europe/Paris");
        long timeMillis = 1735689600000L;

        TimeZoneNotificationUtils.HomeTimeZoneDifference diff =
                TimeZoneNotificationUtils.calculateHomeTimeZoneDifference(
                        mContext, currentZone, timeMillis);
        assertNotNull(diff);
        assertTrue(diff.isAhead());
        assertEquals(Duration.ofHours(1), diff.getDuration());
        assertEquals("1 hour", diff.getFormattedDuration());
    }
}
