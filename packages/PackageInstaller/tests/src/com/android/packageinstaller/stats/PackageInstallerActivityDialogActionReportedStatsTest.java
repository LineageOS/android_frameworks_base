/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.packageinstaller.stats;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@RunWith(JUnit4.class)
public class PackageInstallerActivityDialogActionReportedStatsTest {

    @Test
    public void testBuilderAndAccessors() {
        int sessionId = 12345;
        List<Integer> installStages = List.of(
                StatsUtil.PIA_INSTALL_STAGE_STAGING,
                StatsUtil.PIA_INSTALL_STAGE_USER_ACTION_REQUIRED);
        List<Integer> userActions = List.of(
                StatsUtil.ACTION_POSITIVE,
                StatsUtil.ACTION_DISMISSED);

        PackageInstallerActivityDialogActionReportedStats stats =
                PackageInstallerActivityDialogActionReportedStats.builder()
                .setSessionId(sessionId)
                .setInstallStages(installStages)
                .setUserActions(userActions)
                .build();

        assertEquals(sessionId, stats.sessionId());
        assertEquals(installStages, stats.installStages());
        assertEquals(userActions, stats.userActions());
    }

    @Test
    public void testEqualsAndHashCode() {
        List<Integer> installStages = List.of(
                StatsUtil.PIA_INSTALL_STAGE_STAGING,
                StatsUtil.PIA_INSTALL_STAGE_USER_ACTION_REQUIRED);
        List<Integer> userActions = List.of(
                StatsUtil.ACTION_POSITIVE,
                StatsUtil.ACTION_NEGATIVE);

        PackageInstallerActivityDialogActionReportedStats stats1 =
                PackageInstallerActivityDialogActionReportedStats.builder()
                .setSessionId(100)
                .setInstallStages(installStages)
                .setUserActions(userActions)
                .build();

        PackageInstallerActivityDialogActionReportedStats stats2 =
                PackageInstallerActivityDialogActionReportedStats.builder()
                .setSessionId(100)
                .setInstallStages(installStages)
                .setUserActions(userActions)
                .build();

        assertEquals(stats1, stats2);
        assertEquals(stats1.hashCode(), stats2.hashCode());
    }

    @Test
    public void testNotEquals() {
        List<Integer> installStages = List.of(
                StatsUtil.PIA_INSTALL_STAGE_STAGING,
                StatsUtil.PIA_INSTALL_STAGE_USER_ACTION_REQUIRED);
        List<Integer> userActions = List.of(
                StatsUtil.ACTION_POSITIVE,
                StatsUtil.ACTION_NEGATIVE);

        PackageInstallerActivityDialogActionReportedStats baseStats =
                PackageInstallerActivityDialogActionReportedStats.builder()
                .setSessionId(100)
                .setInstallStages(installStages)
                .setUserActions(userActions)
                .build();

        PackageInstallerActivityDialogActionReportedStats diffSession =
                PackageInstallerActivityDialogActionReportedStats.builder()
                .setSessionId(333)
                .setInstallStages(installStages)
                .setUserActions(userActions)
                .build();

        List<Integer> differentUserActions = List.of(
                StatsUtil.ACTION_UNSPECIFIED,
                StatsUtil.ACTION_NEUTRAL);

        PackageInstallerActivityDialogActionReportedStats diffActions =
                PackageInstallerActivityDialogActionReportedStats.builder()
                .setSessionId(100)
                .setInstallStages(installStages)
                .setUserActions(differentUserActions)
                .build();

        assertNotEquals(baseStats, diffSession);
        assertNotEquals(baseStats, diffActions);
    }
}
