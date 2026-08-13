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

package com.android.server.people.prediction.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.annotation.NonNull;
import android.app.people.PeopleInferenceConfig;
import android.app.people.RankingSpec;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@RunWith(JUnit4.class)
public class ServerConfigRegistryTest {

    private static final int TEST_UID = 10001;

    @NonNull
    private ServerConfigRegistry mRegistry;

    @Before
    public void setUp() {
        mRegistry = ServerConfigRegistry.getInstance();
        mRegistry.clearCache();
    }

    @After
    public void tearDown() {
        mRegistry.clearCache();
    }

    @Test
    public void testRegisterAndGetSessionConfig() {
        RankingSpec spec = new RankingSpec.Builder().build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(spec)
                .build();
        mRegistry.registerSessionConfig(TEST_UID, config);

        assertEquals(config, mRegistry.getSessionConfig(TEST_UID, "session1"));
    }

    @Test
    public void testGetSessionConfig_crossUidIsolation() {
        final int uidA = 10001;
        final int uidB = 10002;
        RankingSpec spec = new RankingSpec.Builder().build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(spec)
                .build();
        mRegistry.registerSessionConfig(uidA, config);

        assertNotNull(mRegistry.getSessionConfig(uidA, "session1"));
        assertNull(mRegistry.getSessionConfig(uidB, "session1"));
    }

    @Test
    public void testUnregisterSessionConfig() {
        RankingSpec spec = new RankingSpec.Builder().build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(spec)
                .build();
        mRegistry.registerSessionConfig(TEST_UID, config);
        assertNotNull(mRegistry.getSessionConfig(TEST_UID, "session1"));

        mRegistry.unregisterSessionConfig(TEST_UID, "session1");
        assertNull(mRegistry.getSessionConfig(TEST_UID, "session1"));
    }

    @Test
    public void testGetRankingSpec() {
        RankingSpec spec = new RankingSpec.Builder().build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(spec)
                .build();

        mRegistry.registerSessionConfig(TEST_UID, config);

        assertEquals(spec, mRegistry.getRankingSpec(TEST_UID, "session1"));
    }

    @Test
    public void testGetRankingSpec_deduplicatesIdenticalSpecs() {
        RankingSpec spec1 = new RankingSpec.Builder().build();
        RankingSpec spec2 = new RankingSpec.Builder().build();

        PeopleInferenceConfig config1 = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(spec1)
                .build();
        PeopleInferenceConfig config2 = new PeopleInferenceConfig.Builder("session2")
                .setRankingSpec(spec2)
                .build();

        mRegistry.registerSessionConfig(TEST_UID, config1);
        mRegistry.registerSessionConfig(TEST_UID, config2);

        RankingSpec retrieved1 = mRegistry.getRankingSpec(TEST_UID, "session1");
        RankingSpec retrieved2 = mRegistry.getRankingSpec(TEST_UID, "session2");

        // Both sessions should resolve to the exact same canonical instance
        assertSame(retrieved1, retrieved2);
        assertSame(retrieved1, mRegistry.getSessionConfig(TEST_UID, "session2").getRankingSpec());
    }

    @Test
    public void testGetRankingSpec_predefinedVanillaReturnsVanillaSpec() {
        RankingSpec predefinedSpec = new RankingSpec.Builder()
                .setPredefinedSpecName(VanillaConfigs.PREDEFINED_VANILLA)
                .build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(predefinedSpec)
                .build();

        mRegistry.registerSessionConfig(TEST_UID, config);

        assertEquals(
                VanillaConfigs.VANILLA_RANKING_SPEC,
                mRegistry.getRankingSpec(TEST_UID, "session1"));
    }

    @Test
    public void testGetRankingSpec_unknownPredefinedNameReturnsNull() {
        RankingSpec unknownSpec = new RankingSpec.Builder()
                .setPredefinedSpecName("unknown_model_xyz")
                .build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(unknownSpec)
                .build();

        mRegistry.registerSessionConfig(TEST_UID, config);

        assertNull(mRegistry.getRankingSpec(TEST_UID, "session1"));
    }

    @Test
    public void testVanillaConfigs_getPredefinedRankingSpec() {
        assertEquals(
                VanillaConfigs.VANILLA_RANKING_SPEC,
                VanillaConfigs.getPredefinedRankingSpec(VanillaConfigs.PREDEFINED_VANILLA));
        assertNull(VanillaConfigs.getPredefinedRankingSpec(null));
        assertNull(VanillaConfigs.getPredefinedRankingSpec("unknown_model_xyz"));
    }

    @Test
    public void testGetRankingSpec_unregisteredSessionReturnsNull() {
        assertNull(mRegistry.getRankingSpec(TEST_UID, "non_existent"));
    }

    @Test
    public void testGetSessionConfig_nonExistent() {
        assertNull(mRegistry.getSessionConfig(TEST_UID, "non_existent"));
    }

    @Test
    public void testMaxSessionsPerApp_eviction() {
        final int maxSessions = ServerConfigRegistry.MAX_SESSIONS_PER_APP;
        final int overflow = 3;
        final int totalSessions = maxSessions + overflow;

        for (int i = 1; i <= totalSessions; i++) {
            RankingSpec spec = new RankingSpec.Builder().build();
            PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session_" + i)
                    .setRankingSpec(spec)
                    .build();
            mRegistry.registerSessionConfig(TEST_UID, config);
        }

        // Oldest 'overflow' sessions should have been evicted
        for (int i = 1; i <= overflow; i++) {
            assertNull(mRegistry.getSessionConfig(TEST_UID, "session_" + i));
        }

        // Newest 'maxSessions' should still be present
        for (int i = overflow + 1; i <= totalSessions; i++) {
            assertNotNull(mRegistry.getSessionConfig(TEST_UID, "session_" + i));
        }
    }

    @Test
    public void testMaxApps_eviction() {
        final int maxApps = ServerConfigRegistry.MAX_APPS;
        final int overflow = 3;
        final int totalApps = maxApps + overflow;
        final int baseUid = 10001;

        for (int i = 0; i < totalApps; i++) {
            int uid = baseUid + i;
            RankingSpec spec = new RankingSpec.Builder().build();
            PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session_1")
                    .setRankingSpec(spec)
                    .build();
            mRegistry.registerSessionConfig(uid, config);
        }

        // Oldest 'overflow' apps should have been evicted
        for (int i = 0; i < overflow; i++) {
            assertNull(mRegistry.getSessionConfig(baseUid + i, "session_1"));
        }

        // Newest 'maxApps' should still be present
        for (int i = overflow; i < totalApps; i++) {
            assertNotNull(mRegistry.getSessionConfig(baseUid + i, "session_1"));
        }
    }

    @Test
    public void testWeakReference_purgedAfterLruEviction() {
        assertEquals(0, mRegistry.getCanonicalSpecsCount());

        RankingSpec spec = new RankingSpec.Builder().build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session_temp")
                .setRankingSpec(spec)
                .build();

        mRegistry.registerSessionConfig(TEST_UID, config);
        assertEquals(1, mRegistry.getCanonicalSpecsCount());

        // Drop caller strong references
        spec = null;
        config = null;

        // Unregister session config (evicts from inner LRU cache)
        mRegistry.unregisterSessionConfig(TEST_UID, "session_temp");

        // Request garbage collection to reclaim weakly-referenced keys
        Runtime.getRuntime().gc();
        System.runFinalization();
        Runtime.getRuntime().gc();

        // WeakHashMap automatically drops unreferenced entries
        assertEquals(0, mRegistry.getCanonicalSpecsCount());
    }

    @Test
    public void testConcurrency_parallelReadsAndWrites() throws InterruptedException {
        final int numThreads = Math.min(8, ServerConfigRegistry.MAX_APPS);
        final int operationsPerThread = 30;
        final ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(numThreads);
        final AtomicBoolean hadFailure = new AtomicBoolean(false);

        for (int t = 0; t < numThreads; t++) {
            final int threadId = t;
            executor.execute(() -> {
                try {
                    startLatch.await();
                    int uid = 20000 + threadId;
                    for (int i = 0; i < operationsPerThread; i++) {
                        String sessionId = "sess_" + i;
                        RankingSpec spec = new RankingSpec.Builder().build();
                        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder(sessionId)
                                .setRankingSpec(spec)
                                .build();
                        mRegistry.registerSessionConfig(uid, config);
                        RankingSpec retrieved = mRegistry.getRankingSpec(uid, sessionId);
                        if (retrieved == null) {
                            hadFailure.set(true);
                        }
                    }
                } catch (Exception e) {
                    hadFailure.set(true);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        try {
            startLatch.countDown();
            assertTrue("Concurrency test timed out", doneLatch.await(10, TimeUnit.SECONDS));
            assertFalse("Unexpected error during parallel read/writes", hadFailure.get());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void testDump() {
        RankingSpec spec = new RankingSpec.Builder().build();
        PeopleInferenceConfig config = new PeopleInferenceConfig.Builder("session1")
                .setRankingSpec(spec)
                .build();
        mRegistry.registerSessionConfig(TEST_UID, config);

        StringWriter stringWriter = new StringWriter();
        PrintWriter printWriter = new PrintWriter(stringWriter);
        mRegistry.dump(printWriter, "  ");

        String dumpOutput = stringWriter.toString();
        assertTrue(dumpOutput.contains("ServerConfigRegistry:"));
        assertTrue(dumpOutput.contains("UID: " + TEST_UID));
    }
}
