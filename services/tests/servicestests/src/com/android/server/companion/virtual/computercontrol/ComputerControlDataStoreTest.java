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

package com.android.server.companion.virtual.computercontrol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.platform.test.annotations.Presubmit;
import android.util.ArrayMap;
import android.util.SparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlDataStoreTest {

    private File mFile;
    private ComputerControlDataStore mDataStore;

    @Before
    public void setUp() throws IOException {
        mFile = File.createTempFile("test_automatable_apps", ".xml");
        mDataStore = new ComputerControlDataStore(mFile);
    }

    @After
    public void tearDown() {
        mFile.delete();
    }

    @Test
    public void writeAndReadAutomatableApps_multipleAgentsAndTargets() {
        SparseArray<Map<String, Map<String, Integer>>> data = new SparseArray<>();
        int agentUid1 = 12345;
        String agentPkg1 = "com.agent1";
        String targetPkg1 = "com.target1";
        String targetPkg2 = "com.target2";

        int agentUid2 = 67890;
        String agentPkg2 = "com.agent2";
        String targetPkg3 = "com.target3";

        Map<String, Map<String, Integer>> agentMap1 = new ArrayMap<>();
        Map<String, Integer> targets1 = new ArrayMap<>();
        targets1.put(targetPkg1, ComputerControlConsentManager.ALLOWED);
        targets1.put(targetPkg2, ComputerControlConsentManager.ALLOWED);
        agentMap1.put(agentPkg1, targets1);
        data.put(agentUid1, agentMap1);

        Map<String, Map<String, Integer>> agentMap2 = new ArrayMap<>();
        Map<String, Integer> targets2 = new ArrayMap<>();
        targets2.put(targetPkg3, ComputerControlConsentManager.ALLOWED);
        agentMap2.put(agentPkg2, targets2);
        data.put(agentUid2, agentMap2);

        mDataStore.writeAutomatableAppList(data);

        SparseArray<Map<String, Map<String, Integer>>> result = mDataStore.readAutomatableAppList();
        assertEquals(2, result.size());

        Map<String, Map<String, Integer>> resultAgentMap1 = result.get(agentUid1);
        assertEquals(1, resultAgentMap1.size());
        Map<String, Integer> resultTargets1 = resultAgentMap1.get(agentPkg1);
        assertEquals(2, resultTargets1.size());
        assertTrue(resultTargets1.containsKey(targetPkg1));
        assertTrue(resultTargets1.containsKey(targetPkg2));

        Map<String, Map<String, Integer>> resultAgentMap2 = result.get(agentUid2);
        assertEquals(1, resultAgentMap2.size());
        Map<String, Integer> resultTargets2 = resultAgentMap2.get(agentPkg2);
        assertEquals(1, resultTargets2.size());
        assertTrue(resultTargets2.containsKey(targetPkg3));
    }

    @Test
    public void readAutomatableApps_empty() {
        SparseArray<Map<String, Map<String, Integer>>> result = mDataStore.readAutomatableAppList();
        assertEquals(0, result.size());
    }

    @Test
    public void readAutomatableApps_corruptedFile() throws IOException {
        try (FileOutputStream fos = new FileOutputStream(mFile)) {
            fos.write("corrupt data".getBytes());
        }
        SparseArray<Map<String, Map<String, Integer>>> result = mDataStore.readAutomatableAppList();
        assertEquals(0, result.size());
    }

    @Test
    public void writeAutomatableApps_corruptedFile_overwritesData() throws IOException {
        try (FileOutputStream fos = new FileOutputStream(mFile)) {
            fos.write("corrupt data".getBytes());
        }
        SparseArray<Map<String, Map<String, Integer>>> data = new SparseArray<>();
        int agentUid = 12345;
        Map<String, Map<String, Integer>> agentMap = new ArrayMap<>();
        Map<String, Integer> targetMap = new ArrayMap<>();
        targetMap.put("com.target", ComputerControlConsentManager.ALLOWED);
        agentMap.put("com.agent", targetMap);
        data.put(agentUid, agentMap);
        mDataStore.writeAutomatableAppList(data);

        SparseArray<Map<String, Map<String, Integer>>> result = mDataStore.readAutomatableAppList();
        assertEquals(1, result.size());
    }

    @Test
    public void writeAndReadAutomatableApps_triState() {
        SparseArray<Map<String, Map<String, Integer>>> data = new SparseArray<>();
        int agentUid = 12345;
        String agentPkg = "com.agent";
        String targetPkg1 = "com.target1";
        String targetPkg2 = "com.target2";

        Map<String, Map<String, Integer>> agentMap = new ArrayMap<>();
        Map<String, Integer> targets = new ArrayMap<>();
        targets.put(targetPkg1, ComputerControlConsentManager.ALLOWED);
        targets.put(targetPkg2, ComputerControlConsentManager.NOT_ALLOWED);
        agentMap.put(agentPkg, targets);
        data.put(agentUid, agentMap);

        mDataStore.writeAutomatableAppList(data);

        SparseArray<Map<String, Map<String, Integer>>> result = mDataStore.readAutomatableAppList();
        assertEquals(1, result.size());

        Map<String, Map<String, Integer>> resultAgentMap = result.get(agentUid);
        Map<String, Integer> resultTargets = resultAgentMap.get(agentPkg);
        assertEquals(2, resultTargets.size());
        assertEquals(ComputerControlConsentManager.ALLOWED,
                (int) resultTargets.get(targetPkg1));
        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                (int) resultTargets.get(targetPkg2));
    }

    @Test
    public void readAutomatableApps_migrationFromOldFormat() throws IOException {
        int agentUid = 12345;
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        // Manually write old format XML (missing 'consent' attribute)
        try (FileOutputStream fos = new FileOutputStream(mFile)) {
            fos.write(("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
                    + "<computer-control-automatable-apps>\n"
                    + "    <agent uid=\"" + agentUid + "\" package=\"" + agentPkg + "\">\n"
                    + "        <target package=\"" + targetPkg + "\" />\n"
                    + "    </agent>\n"
                    + "</computer-control-automatable-apps>").getBytes());
        }

        SparseArray<Map<String, Map<String, Integer>>> result = mDataStore.readAutomatableAppList();
        assertEquals(1, result.size());

        Map<String, Map<String, Integer>> resultAgentMap = result.get(agentUid);
        Map<String, Integer> resultTargets = resultAgentMap.get(agentPkg);
        assertEquals(1, resultTargets.size());
        assertEquals(ComputerControlConsentManager.ALLOWED, (int) resultTargets.get(targetPkg));
    }

    @Test
    public void testGetInstance_returnsSingleton() {
        ComputerControlDataStore instance1 = ComputerControlDataStore.getInstance();
        ComputerControlDataStore instance2 = ComputerControlDataStore.getInstance();
        assertSame(instance1, instance2);
    }
}
