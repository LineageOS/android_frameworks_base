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

package com.android.server.am;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.MemoryBudget;
import android.content.pm.PackageManager;
import android.content.pm.ProcessInfo;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ManifestMemoryBudgetsTest {

    private Context mContext;
    private PackageManager mPackageManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mPackageManager = mock(PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
    }

    private ApplicationInfo createApplicationInfo(MemoryBudget... budgets) {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.memoryBudgets.addAll(Arrays.asList(budgets));
        return appInfo;
    }

    private ProcessInfo createProcessInfo(MemoryBudget... budgets) {
        return new ProcessInfo(
                "proc",
                null,
                0,
                0,
                0,
                false,
                false,
                Arrays.asList(budgets)
        );
    }

    @Test
    public void testEmptyBudgets() {
        ApplicationInfo appInfo = createApplicationInfo();
        ProcessInfo procInfo = createProcessInfo();

        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, procInfo);

        assertTrue(budgets.getApplicableAppBudgets(
                mContext, MemoryBudget.STATE_FOREGROUND).isEmpty());
        assertTrue(budgets.getApplicableProcessBudgets(
                mContext, MemoryBudget.STATE_FOREGROUND).isEmpty());
    }

    @Test
    public void testNullProcessInfo() {
        ApplicationInfo appInfo = createApplicationInfo();

        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        assertTrue(budgets.getApplicableAppBudgets(
                mContext, MemoryBudget.STATE_FOREGROUND).isEmpty());
        assertTrue(budgets.getApplicableProcessBudgets(
                mContext, MemoryBudget.STATE_FOREGROUND).isEmpty());
    }

    @Test
    public void testStateFiltering() {
        MemoryBudget fgBudget = new MemoryBudget(100, MemoryBudget.STATE_FOREGROUND);
        MemoryBudget percBudget = new MemoryBudget(200, MemoryBudget.STATE_PERCEPTIBLE);
        MemoryBudget bgBudget = new MemoryBudget(300, MemoryBudget.STATE_BACKGROUND);

        ApplicationInfo appInfo = createApplicationInfo(fgBudget, percBudget, bgBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Request FOREGROUND: should only get FOREGROUND budget
        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertEquals(1, result.size());
        assertTrue(result.contains(fgBudget));

        // Request PERCEPTIBLE: should get FOREGROUND and PERCEPTIBLE
        result = budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_PERCEPTIBLE);
        assertEquals(2, result.size());
        assertTrue(result.contains(fgBudget));
        assertTrue(result.contains(percBudget));

        // Request BACKGROUND: should get all
        result = budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_BACKGROUND);
        assertEquals(3, result.size());
        assertTrue(result.contains(fgBudget));
        assertTrue(result.contains(percBudget));
        assertTrue(result.contains(bgBudget));
    }

    @Test
    public void testFeatureFiltering_noFeature() {
        MemoryBudget budget = new MemoryBudget(100, MemoryBudget.STATE_FOREGROUND,
                MemoryBudget.FEATURE_UNSPECIFIED, 0, 0);
        ApplicationInfo appInfo = createApplicationInfo(budget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertEquals(1, result.size());
        assertTrue(result.contains(budget));
    }

    @Test
    public void testFeatureFiltering_noFeature_deviceHasFeatures() {
        MemoryBudget budget = new MemoryBudget(100, MemoryBudget.STATE_FOREGROUND,
                MemoryBudget.FEATURE_UNSPECIFIED, 0, 0);
        ApplicationInfo appInfo = createApplicationInfo(budget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Device has a feature, but the budget has no feature requirement.
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(true);

        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertEquals(1, result.size());
        assertTrue(result.contains(budget));
    }

    @Test
    public void testFeatureFiltering_automotive() {
        MemoryBudget autoBudget =
                new MemoryBudget(
                    100,
                    MemoryBudget.STATE_FOREGROUND,
                    MemoryBudget.FEATURE_AUTOMOTIVE,
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(autoBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Device has automotive
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(true);
        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertEquals(1, result.size());
        assertTrue(result.contains(autoBudget));

        // Device does not have automotive
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(false);
        result = budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertTrue(result.isEmpty());
    }

    @Test
    public void testFeatureFiltering_tv() {
        MemoryBudget tvBudget =
                new MemoryBudget(
                    100,
                    MemoryBudget.STATE_FOREGROUND,
                    MemoryBudget.FEATURE_LEANBACK,
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(tvBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Device has TV
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(true);
        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertEquals(1, result.size());
        assertTrue(result.contains(tvBudget));

        // Device does not have TV
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(false);
        result = budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertTrue(result.isEmpty());
    }

    @Test
    public void testFeatureFiltering_watch() {
        MemoryBudget watchBudget =
                new MemoryBudget(
                    100,
                    MemoryBudget.STATE_FOREGROUND,
                    MemoryBudget.FEATURE_WATCH,
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(watchBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Device has watch
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true);
        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertEquals(1, result.size());
        assertTrue(result.contains(watchBudget));

        // Device does not have watch
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(false);
        result = budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertTrue(result.isEmpty());
    }

    @Test
    public void testFeatureFiltering_unsupportedFeature() {
        MemoryBudget unsupportedBudget =
                new MemoryBudget(
                    100,
                    MemoryBudget.STATE_FOREGROUND,
                    1000, // Some large number, representing an unknown feature
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(unsupportedBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Even if the device might have some features, this unsupported one should be ignored
        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertTrue(result.isEmpty());
    }

    @Test
    public void testStateAndFeatureFilteringCombo() {
        MemoryBudget autoFgBudget =
                new MemoryBudget(
                    100,
                    MemoryBudget.STATE_FOREGROUND,
                    MemoryBudget.FEATURE_AUTOMOTIVE,
                    0,
                    0);
        MemoryBudget autoBgBudget =
                new MemoryBudget(
                    200,
                    MemoryBudget.STATE_BACKGROUND,
                    MemoryBudget.FEATURE_AUTOMOTIVE,
                    0,
                    0);
        MemoryBudget tvFgBudget =
                new MemoryBudget(
                    300,
                    MemoryBudget.STATE_FOREGROUND,
                    MemoryBudget.FEATURE_LEANBACK,
                    0,
                    0);
        MemoryBudget noFeatureBgBudget = new MemoryBudget(400, MemoryBudget.STATE_BACKGROUND);

        ApplicationInfo appInfo =
                createApplicationInfo(autoFgBudget, autoBgBudget, tvFgBudget, noFeatureBgBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Scenario: Device is Automotive
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(true);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(false);

        // Request FOREGROUND: should get autoFgBudget
        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        assertEquals(1, result.size());
        assertTrue(result.contains(autoFgBudget));

        // Request BACKGROUND: should get autoFgBudget, autoBgBudget, and noFeatureBgBudget
        result = budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_BACKGROUND);
        assertEquals(3, result.size());
        assertTrue(result.contains(autoFgBudget));
        assertTrue(result.contains(autoBgBudget));
        assertTrue(result.contains(noFeatureBgBudget));
    }

    @Test
    public void testAppAndProcessBudgetsCombo() {
        MemoryBudget appBudget = new MemoryBudget(100, MemoryBudget.STATE_FOREGROUND);
        MemoryBudget procBudget = new MemoryBudget(200, MemoryBudget.STATE_FOREGROUND);

        ApplicationInfo appInfo = createApplicationInfo(appBudget);
        ProcessInfo procInfo = createProcessInfo(procBudget);

        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, procInfo);

        List<MemoryBudget> appResult =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        List<MemoryBudget> procResult =
                budgets.getApplicableProcessBudgets(mContext, MemoryBudget.STATE_FOREGROUND);

        assertEquals(1, appResult.size());
        assertTrue(appResult.contains(appBudget));

        assertEquals(1, procResult.size());
        assertTrue(procResult.contains(procBudget));
    }

    @Test
    public void testImmutability() {
        MemoryBudget budget = new MemoryBudget(100, MemoryBudget.STATE_FOREGROUND);
        ApplicationInfo appInfo = createApplicationInfo(budget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        List<MemoryBudget> result =
                budgets.getApplicableAppBudgets(mContext, MemoryBudget.STATE_FOREGROUND);
        try {
            result.add(new MemoryBudget(200, MemoryBudget.STATE_FOREGROUND));
            fail("Expected UnsupportedOperationException");
        } catch (UnsupportedOperationException e) {
            // Expected
        }
    }
}
