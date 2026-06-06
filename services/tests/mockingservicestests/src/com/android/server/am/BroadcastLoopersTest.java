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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.ref.WeakReference;

/**
 * Tests for {@link BroadcastLoopers}.
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class BroadcastLoopersTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    private static final int GC_RETRY_COUNT = 50;
    private static final int GC_RETRY_SLEEP_MS = 100;

    @Before
    public void setUp() {
        BroadcastLoopers.clearLoopers();
    }

    /**
     * Verifies that when the flag is disabled, no pruning occurs even if a thread dies.
     * This replicates the legacy memory leak behavior.
     */
    @DisableFlags(Flags.FLAG_CLEANUP_INACTIVE_BROADCAST_LOOPERS)
    @Test
    public void testPruning_FlagDisabled() throws Exception {
        final HandlerThread thread = new HandlerThread("testPruning_FlagDisabled");
        thread.start();
        final Looper looper = thread.getLooper();

        BroadcastLoopers.addLooper(looper);
        assertTrue(BroadcastLoopers.containsLooper(looper));

        thread.quit();
        thread.join();

        assertTrue("Dead looper should be retained",
                BroadcastLoopers.containsLooper(looper));
    }

    /**
     * Verifies that when the flag is enabled, dead threads are pruned during the search.
     */
    @EnableFlags(Flags.FLAG_CLEANUP_INACTIVE_BROADCAST_LOOPERS)
    @Test
    public void testPruning() throws Exception {
        final HandlerThread thread = new HandlerThread("testPruning_FlagEnabled");
        thread.start();
        final Looper looper = thread.getLooper();

        BroadcastLoopers.addLooper(looper);
        assertTrue(BroadcastLoopers.containsLooper(looper));

        thread.quit();
        thread.join();

        BroadcastLoopers.pruneInactiveLoopers();
        assertFalse("Dead looper should be pruned",
                BroadcastLoopers.containsLooper(looper));
    }

    /**
     * Verifies that when the flag is enabled, garbage-collected loopers are pruned.
     */
    @EnableFlags(Flags.FLAG_CLEANUP_INACTIVE_BROADCAST_LOOPERS)
    @Test
    public void testPruning_GCedLooper() throws Exception {
        final WeakReference<Looper> weakRef = createAndRegisterDeadLooperRef("testGC");

        waitForGc(weakRef);

        assertNull("GC failed to reclaim looper", weakRef.get());

        assertEquals("GC'd looper should be gone",
                0, BroadcastLoopers.getLoopersCount());
    }

    /**
     * Verifies that multiple loopers are processed correctly, pruning only the dead ones.
     */
    @EnableFlags(Flags.FLAG_CLEANUP_INACTIVE_BROADCAST_LOOPERS)
    @Test
    public void testPruning_MixedStates() throws Exception {
        final Looper mainLooper = Looper.getMainLooper();
        BroadcastLoopers.addLooper(mainLooper);

        final HandlerThread deadThread = new HandlerThread("deadThread");
        deadThread.start();
        final Looper deadLooper = deadThread.getLooper();
        BroadcastLoopers.addLooper(deadLooper);

        deadThread.quit();
        deadThread.join();

        BroadcastLoopers.pruneInactiveLoopers();
        assertTrue("Live looper should be kept", BroadcastLoopers.containsLooper(mainLooper));
        assertFalse("Dead looper should be pruned", BroadcastLoopers.containsLooper(deadLooper));
    }

    /**
     * Verifies that waitForIdle returns eventually even when the system has a mix of
     * active, dead, and garbage-collected loopers.
     */
    @EnableFlags(Flags.FLAG_CLEANUP_INACTIVE_BROADCAST_LOOPERS)
    @Test
    public void testWaitForIdle_MultipleStates() throws Exception {
        final HandlerThread liveThread = new HandlerThread("liveThread");
        liveThread.start();
        try {
            final Looper liveLooper = liveThread.getLooper();
            BroadcastLoopers.addLooper(liveLooper);

            final Looper deadLooper = createAndRegisterDeadLooper("deadThread");

            final WeakReference<Looper> gcedLooperRef =
                    createAndRegisterDeadLooperRef("gcedThread");

            waitForGc(gcedLooperRef);
            assertNull("GC failed to reclaim looper", gcedLooperRef.get());

            final PrintWriter pw = new PrintWriter(new StringWriter());
            BroadcastLoopers.waitForIdle(pw);

            assertFalse("Dead looper should be pruned",
                    BroadcastLoopers.containsLooper(deadLooper));
            assertEquals("Only live looper should remain", 1, BroadcastLoopers.getLoopersCount());
        } finally {
            liveThread.quit();
            liveThread.join();
        }
    }

    /**
     * Verifies that waitForBarrier returns eventually even when the system has a mix of
     * active, dead, and garbage-collected loopers.
     */
    @EnableFlags(Flags.FLAG_CLEANUP_INACTIVE_BROADCAST_LOOPERS)
    @Test
    public void testWaitForBarrier_MultipleStates() throws Exception {
        final HandlerThread liveThread = new HandlerThread("liveThread");
        liveThread.start();
        try {
            BroadcastLoopers.addLooper(liveThread.getLooper());

            final Looper deadLooper = createAndRegisterDeadLooper("deadThread");

            final WeakReference<Looper> gcedLooperRef =
                    createAndRegisterDeadLooperRef("gcedThread");
            waitForGc(gcedLooperRef);
            assertNull("GC failed to reclaim looper", gcedLooperRef.get());

            final PrintWriter pw = new PrintWriter(new StringWriter());
            BroadcastLoopers.waitForBarrier(pw);

            assertFalse("Dead looper should be pruned",
                    BroadcastLoopers.containsLooper(deadLooper));
            assertEquals("Only live looper should remain", 1, BroadcastLoopers.getLoopersCount());
        } finally {
            liveThread.quit();
            liveThread.join();
        }
    }

    /**
     * Helper method to create a looper from a dead thread and register it.
     */
    private Looper createAndRegisterDeadLooper(String threadName) throws Exception {
        HandlerThread thread = new HandlerThread(threadName);
        thread.start();
        Looper looper = thread.getLooper();
        BroadcastLoopers.addLooper(looper);
        thread.quit();
        thread.join();
        return looper;
    }

    /**
     * Helper method to create a looper from a dead thread, register it, and return a WeakReference.
     * This helps to avoid keeping a strong reference on the stack.
     */
    private WeakReference<Looper> createAndRegisterDeadLooperRef(String threadName)
            throws Exception {
        return new WeakReference<>(createAndRegisterDeadLooper(threadName));
    }

    /**
     * Helper method to wait for an object to be reclaimed by GC.
     */
    private void waitForGc(WeakReference<?> ref) {
        int retries = 0;
        while (ref.get() != null && retries < GC_RETRY_COUNT) {
            Runtime.getRuntime().gc();
            Runtime.getRuntime().runFinalization();
            SystemClock.sleep(GC_RETRY_SLEEP_MS);
            retries++;
        }
    }
}
