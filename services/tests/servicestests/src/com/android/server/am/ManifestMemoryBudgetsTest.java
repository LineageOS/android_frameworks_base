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

import static android.content.pm.MemoryBudgetInfo.FEATURE_AUTOMOTIVE;
import static android.content.pm.MemoryBudgetInfo.FEATURE_LEANBACK;
import static android.content.pm.MemoryBudgetInfo.FEATURE_UNSPECIFIED;
import static android.content.pm.MemoryBudgetInfo.FEATURE_WATCH;
import static android.content.pm.MemoryBudgetInfo.STATE_BACKGROUND;
import static android.content.pm.MemoryBudgetInfo.STATE_FOREGROUND;
import static android.content.pm.MemoryBudgetInfo.STATE_PERCEPTIBLE;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.MemoryBudgetInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProcessInfo;

import android.platform.test.annotations.Presubmit;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

@Presubmit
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

    private ApplicationInfo createApplicationInfo(MemoryBudgetInfo... budgets) {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.memoryBudgets = new java.util.ArrayList<>(Arrays.asList(budgets));
        return appInfo;
    }

    private ProcessInfo createProcessInfo(MemoryBudgetInfo... budgets) {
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

    private void initFeatures() {
        ManifestMemoryBudgets.initialize(mContext);
    }

    @Test
    public void testEmptyBudgets() {
        ApplicationInfo appInfo = createApplicationInfo();
        ProcessInfo procInfo = createProcessInfo();

        initFeatures();

        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, procInfo);

        assertThat(budgets.getPackageBudget(STATE_FOREGROUND)).isNull();
        assertThat(budgets.getProcessBudget(STATE_FOREGROUND)).isNull();
    }

    @Test
    public void testNullProcessInfo() {
        ApplicationInfo appInfo = createApplicationInfo();

        initFeatures();

        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        assertThat(budgets.getPackageBudget(STATE_FOREGROUND)).isNull();
        assertThat(budgets.getProcessBudget(STATE_FOREGROUND)).isNull();
    }

    @Test
    public void testStateFiltering() {
        initFeatures();

        MemoryBudgetInfo fgBudget = new MemoryBudgetInfo(100, STATE_FOREGROUND);
        MemoryBudgetInfo percBudget = new MemoryBudgetInfo(200, STATE_PERCEPTIBLE);
        MemoryBudgetInfo bgBudget = new MemoryBudgetInfo(300, STATE_BACKGROUND);

        ApplicationInfo appInfo = createApplicationInfo(fgBudget, percBudget, bgBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Request FOREGROUND: should only get FOREGROUND budget
        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isEqualTo(fgBudget);

        // Request PERCEPTIBLE: should get FOREGROUND and PERCEPTIBLE
        result = budgets.getPackageBudget(STATE_PERCEPTIBLE);
        assertThat(result).isEqualTo(percBudget);

        // Request BACKGROUND: should get all
        result = budgets.getPackageBudget(STATE_BACKGROUND);
        assertThat(result).isEqualTo(bgBudget);
    }

    @Test
    public void testFeatureFiltering_noFeature() {
        initFeatures();

        MemoryBudgetInfo budget = new MemoryBudgetInfo(
                100, STATE_FOREGROUND, FEATURE_UNSPECIFIED, 0, 0);
        ApplicationInfo appInfo = createApplicationInfo(budget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isEqualTo(budget);
    }

    @Test
    public void testFeatureFiltering_noFeature_deviceHasFeatures() {
        // Device has a feature, but the budget has no feature requirement.
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(true);
        initFeatures();

        MemoryBudgetInfo budget = new MemoryBudgetInfo(
                100, STATE_FOREGROUND, FEATURE_UNSPECIFIED, 0, 0);
        ApplicationInfo appInfo = createApplicationInfo(budget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isEqualTo(budget);

    }

    @Test
    public void testFeatureFiltering_automotive() {
        MemoryBudgetInfo autoBudget =
                new MemoryBudgetInfo(
                    100,
                    STATE_FOREGROUND,
                    FEATURE_AUTOMOTIVE,
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(autoBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Device has automotive
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(true);
        initFeatures();

        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isEqualTo(autoBudget);

        // Device does not have automotive
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(false);
        initFeatures();

        result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isNull();
    }

    @Test
    public void testFeatureFiltering_tv() {
        MemoryBudgetInfo tvBudget =
                new MemoryBudgetInfo(
                    100,
                    STATE_FOREGROUND,
                    FEATURE_LEANBACK,
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(tvBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Device has TV
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(true);
        initFeatures();
        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isEqualTo(tvBudget);

        // Device does not have TV
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(false);
        initFeatures();
        result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isNull();
    }

    @Test
    public void testFeatureFiltering_watch() {
        MemoryBudgetInfo watchBudget =
                new MemoryBudgetInfo(
                    100,
                    STATE_FOREGROUND,
                    FEATURE_WATCH,
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(watchBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Device has watch
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true);
        initFeatures();
        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isEqualTo(watchBudget);

        // Device does not have watch
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(false);
        initFeatures();
        result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isNull();
    }

    @Test
    public void testFeatureFiltering_unsupportedFeature() {
        MemoryBudgetInfo unsupportedBudget =
                new MemoryBudgetInfo(
                    100,
                    STATE_FOREGROUND,
                    1001,               // An unsupported feature.
                    0,
                    0);
        ApplicationInfo appInfo = createApplicationInfo(unsupportedBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Even if the device might have some features, this unsupported one should be ignored
        initFeatures();
        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isNull();
    }

    @Test
    public void testStateAndFeatureFilteringCombo() {
        MemoryBudgetInfo autoFgBudget =
                new MemoryBudgetInfo(
                    100,
                    STATE_FOREGROUND,
                    FEATURE_AUTOMOTIVE,
                    0,
                    0);
        MemoryBudgetInfo autoBgBudget =
                new MemoryBudgetInfo(
                    200,
                    STATE_BACKGROUND,
                    FEATURE_AUTOMOTIVE,
                    0,
                    0);
        MemoryBudgetInfo tvFgBudget =
                new MemoryBudgetInfo(
                    300,
                    STATE_FOREGROUND,
                    FEATURE_LEANBACK,
                    0,
                    0);
        MemoryBudgetInfo noFeatureBgBudget = new MemoryBudgetInfo(400, STATE_BACKGROUND);

        ApplicationInfo appInfo =
                createApplicationInfo(autoFgBudget, autoBgBudget, tvFgBudget, noFeatureBgBudget);
        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, null);

        // Scenario: Device is Automotive
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(true);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(false);
        initFeatures();

        // Request FOREGROUND: should get autoFgBudget.
        MemoryBudgetInfo result = budgets.getPackageBudget(STATE_FOREGROUND);
        assertThat(result).isEqualTo(autoFgBudget);

        // Request BACKGROUND: should get noFeatureBgBudget.
        result = budgets.getPackageBudget(STATE_BACKGROUND);
        assertThat(result).isEqualTo(noFeatureBgBudget);
    }

    @Test
    public void testAppAndProcessBudgetsCombo() {
        MemoryBudgetInfo appBudget = new MemoryBudgetInfo(100, STATE_FOREGROUND);
        MemoryBudgetInfo procBudget = new MemoryBudgetInfo(200, STATE_FOREGROUND);

        ApplicationInfo appInfo = createApplicationInfo(appBudget);
        ProcessInfo procInfo = createProcessInfo(procBudget);

        ManifestMemoryBudgets budgets = new ManifestMemoryBudgets(appInfo, procInfo);

        initFeatures();

        MemoryBudgetInfo appResult = budgets.getPackageBudget(STATE_FOREGROUND);
        MemoryBudgetInfo procResult = budgets.getProcessBudget(STATE_FOREGROUND);

        assertThat(appResult).isEqualTo(appBudget);
        assertThat(procResult).isEqualTo(procBudget);
    }
}
