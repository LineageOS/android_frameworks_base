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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.job.JobScheduler;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.platform.test.annotations.Presubmit;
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
import org.mockito.ArgumentCaptor;

import java.io.File;
import java.util.TimeZone;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class HomeTimeZoneDetectorTest {
    @Rule public final FakeSettingsProviderRule mSettingsRule = FakeSettingsProvider.rule();
    @Rule public final TemporaryFolder mTempFolder = new TemporaryFolder();

    private Context mMockContext;
    private TelephonyManager mMockTelephonyManager;
    private PackageManager mMockPackageManager;
    private JobScheduler mMockJobScheduler;
    private ContentResolver mMockContentResolver;

    private String mOriginalTimeZoneId;
    private File mTestDir;

    @Before
    public void setUp() throws Exception {
        mTestDir = mTempFolder.newFolder("HomeTimeZoneDetectorTest");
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

        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
                .thenReturn(true);
        when(mMockTelephonyManager.getSimState()).thenReturn(TelephonyManager.SIM_STATE_READY);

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
    public void testRunDetection_optOut_stopsDetection() {
        Settings.Global.putString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID, "");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        verify(mockCallback).onDetectionFinished();

        // Assert that nothing changed about the setting
        assertEquals(
                "",
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID));
    }

    @Test
    public void testRunDetection_simFallback_maxDaysLimit() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("gb");
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("jp");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        // Modify daysChecked to max limit to trigger fallback logic
        detector.setDaysCheckedForTests(15);

        detector.runDetection();

        // Sim country is UK ("gb"), so the fallback standard time should be "Europe/London"
        assertEquals(
                "Europe/London",
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID));
    }

    @Test
    public void testRunDetection_simCountryIsoNull_doesNotCrash() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn(null);
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("jp");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        // Modify daysChecked to max limit to trigger fallback logic (evaluateAndSetTimeZone)
        detector.setDaysCheckedForTests(15);

        detector.runDetection();

        // Null sim country will result in an empty sim zones list inside evaluateAndSetTimeZone(),
        // preventing any assignment. System should not crash with an NPE.
        assertNull(
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID));
    }

    @Test
    public void testRunDetection_homeTimeZoneAlreadySet() {
        Settings.Global.putString(
                mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID, "Europe/London");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        verify(mockCallback).onDetectionFinished();
    }

    @Test
    public void testRunDetection_simpleDetection_singleZoneCountry() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("gb");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        assertEquals(
                "Europe/London",
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID));
        verify(mockCallback).onDetectionFinished();

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mMockContext)
                .sendBroadcastAsUser(
                        intentCaptor.capture(), any(), eq(Manifest.permission.READ_HOME_TIME_ZONE));
        assertEquals(Intent.ACTION_HOME_TIME_ZONE_CHANGED, intentCaptor.getValue().getAction());
    }

    @Test
    public void testRunDetection_simpleDetection_multiZoneCountry_returnsNull() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("us");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        // Running first time doesn't meet threshold for multi-zone
        detector.runDetection();

        // Since advanced detection takes multiple days to reach threshold, HOME_TIME_ZONE_ID will
        // not be set immediately
        String result =
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID);
        assertNull(result);
    }

    @Test
    public void testRunDetection_noTelephonyFeature() {
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
                .thenReturn(false);

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        String result =
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID);
        assertNull(result);
    }

    @Test
    public void testRunDetection_simCountryMultiZone_accumulatesScoreOrganically() {
        when(mMockTelephonyManager.getSimState()).thenReturn(TelephonyManager.SIM_STATE_READY);
        // Using "us", which has multiple time zones, prevents single-zone fast decision.
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("us");

        TimeZone originalTimeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));

        try {
            HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
            HomeTimeZoneDetectorImpl detector =
                    new HomeTimeZoneDetectorImpl(
                            mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

            // Fast forward 20 virtual days.
            for (int i = 0; i < 20; i++) {
                detector.clearLastCheckEpochMillisForTests();
                detector.runDetection();
            }

            // America/New_York must have crossed 0.85 and updated the explicit tracker!
            assertEquals(
                    "America/New_York",
                    Settings.Global.getString(
                            mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID));
        } finally {
            TimeZone.setDefault(originalTimeZone);
        }
    }

    @Test
    public void testStateSerialization() {
        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        HomeTimeZoneDetectorImpl.State state = detector.getStateForTests();
        state.daysChecked = 42;
        state.lastCheckEpochMillis = 9876543210L;
        state.timeZoneScores.put("Europe/Paris", 0.75f);
        state.timeZoneScores.put("Asia/Tokyo", 0.5f);

        detector.writeState();

        // Create a new detector instance to force a fresh read from disk.
        HomeTimeZoneDetectorImpl newDetector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);
        newDetector.readState();

        HomeTimeZoneDetectorImpl.State loadedState = newDetector.getStateForTests();
        assertEquals(42, loadedState.daysChecked);
        assertEquals(9876543210L, loadedState.lastCheckEpochMillis);
        assertEquals(0.75f, loadedState.timeZoneScores.get("Europe/Paris"), 0.001f);
        assertEquals(0.5f, loadedState.timeZoneScores.get("Asia/Tokyo"), 0.001f);
    }

    @Test
    public void testRunDetection_simNotReady() {
        when(mMockTelephonyManager.getSimState()).thenReturn(TelephonyManager.SIM_STATE_ABSENT);

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        String result =
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID);
        assertNull(result);
    }

    @Test
    public void testRunDetection_emptySimCountryIso() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        String result =
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID);
        assertNull(result);
    }

    @Test
    public void testRunDetection_invalidCountryIso_returnsNull() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("invalid_iso");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        String result =
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID);
        assertNull(result);
    }

    @Test
    public void testRunDetection_roaming_returnsNull() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("us");
        // Roaming because network country is different from Sim country
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("gb");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.runDetection();

        String result =
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID);
        assertNull(result);
    }

    @Test
    public void testCancel_haltsDetectionImmediately() {
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("gb");

        HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
        HomeTimeZoneDetectorImpl detector =
                new HomeTimeZoneDetectorImpl(
                        mMockContext, mMockTelephonyManager, mockCallback, mTestDir);

        detector.cancel();
        detector.runDetection();

        assertNull(
                Settings.Global.getString(mMockContentResolver, Settings.Global.HOME_TIME_ZONE_ID));
        verify(mockCallback).onDetectionFinished();
    }

    @Test
    public void testRunDetection_boostMainSimCountry() throws Exception {
        when(mMockTelephonyManager.getSimState()).thenReturn(TelephonyManager.SIM_STATE_READY);
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("us");
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("us"); // LOCAL

        TimeZone originalTimeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));

        try {
            HomeTimeZoneDetector.Callback mockCallback = mock(HomeTimeZoneDetector.Callback.class);
            File localTestDir = mTempFolder.newFolder("local");
            HomeTimeZoneDetectorImpl detectorLocal =
                    new HomeTimeZoneDetectorImpl(
                            mMockContext, mMockTelephonyManager, mockCallback, localTestDir);
            detectorLocal.runDetection();
            Float scoreLocal =
                    detectorLocal.getStateForTests().timeZoneScores.get("America/New_York");

            when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("gb"); // ROAMING
            File roamingTestDir = mTempFolder.newFolder("roaming");
            HomeTimeZoneDetectorImpl detectorRoaming =
                    new HomeTimeZoneDetectorImpl(
                            mMockContext, mMockTelephonyManager, mockCallback, roamingTestDir);
            detectorRoaming.runDetection();
            Float scoreRoaming =
                    detectorRoaming.getStateForTests().timeZoneScores.get("America/New_York");

            assertNotNull(scoreLocal);
            assertNotNull(scoreRoaming);
            assertTrue(
                    "Local connections should be boosted over roaming",
                    scoreLocal > scoreRoaming);
        } finally {
            TimeZone.setDefault(originalTimeZone);
        }
    }
}