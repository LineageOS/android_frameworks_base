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

package android.graphics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.ParcelFileDescriptor.AutoCloseInputStream;
import android.os.ParcelFileDescriptor.AutoCloseOutputStream;
import android.os.SystemClock;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;

import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.compatibility.common.util.SystemUtil;
import com.android.graphics.flags.Flags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import perfetto.protos.DataSourceConfigOuterClass.DataSourceConfig;
import perfetto.protos.FtraceConfigOuterClass.FtraceConfig;
import perfetto.protos.FtraceEventOuterClass.FtraceEvent;
import perfetto.protos.TraceConfigOuterClass.TraceConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig.BufferConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig.BufferConfig.FillPolicy;
import perfetto.protos.TraceConfigOuterClass.TraceConfig.DataSource;
import perfetto.protos.TracePacketOuterClass.TracePacket;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tests for process-local deduplication of shared ashmem and hardware bitmaps.
 *
 * To run:
 * atest FrameworksCoreTests:android.graphics.BitmapDeduplicationTest
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
@DisabledOnRavenwood(reason = "Ravenwood doesn't use ashmem")
public class BitmapDeduplicationTest {
    private static final String TAG = "BitmapDeduplicationTest";

    // Constants for test bitmaps (8,000,000 bytes ~7.63 MB each)
    private static final int TEST_WIDTH = 1000;
    private static final int TEST_HEIGHT = 2000;
    private static final int CLONE_COUNT = 10;
    private static final long EXPECTED_SINGLE_SIZE_BYTES = 8_000_000;
    private static final long EXPECTED_SINGLE_SIZE_KB = EXPECTED_SINGLE_SIZE_BYTES / 1024;

    // Thresholds for deduplication validation
    private static final long MAX_ALLOWED_DEDUPE_SIZE_BYTES = 20 * 1024 * 1024;
    private static final long MIN_EXPECTED_DEDUPE_SIZE_BYTES = 5 * 1024 * 1024;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private Instrumentation mInstrumentation;

    @Before
    public void setup() {
        mInstrumentation = InstrumentationRegistry.getInstrumentation();
    }

    /**
     * Verifies that shared bitmaps correctly report their identity.
     */
    @Test
    @DisabledOnRavenwood
    public void testAshmemDeduplicationIdentity() throws Exception {
        Bitmap source = null;
        Bitmap clone = null;
        Parcel p = null;
        try {
            source = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).asShared();
            long sourceId = source.getSharedId();

            // Ensure sourceId is valid
            assertNotEquals("Source ID should not be undefined", -1L, sourceId);

            // Create a "clone" by parcelling and unparcelling
            p = Parcel.obtain();
            source.writeToParcel(p, 0);
            p.setDataPosition(0);
            clone = Bitmap.CREATOR.createFromParcel(p);

            long cloneId = clone.getSharedId();
            assertEquals("Clone should share the same ID", sourceId, cloneId);
        } finally {
            if (p != null) p.recycle();
            if (source != null) source.recycle();
            if (clone != null) clone.recycle();
        }
    }

    /**
     * Verifies Java-side memory deduplication via dumpsys meminfo.
     */
    @Test
    @RequiresFlagsEnabled(Flags.FLAG_NATIVE_ALLOCATION_REGISTRY_DEDUPE_ASHMEM_BITMAPS_V2)
    public void testAshmemDeduplicationJavaMemory() throws Exception {
        // 1. Baseline cleanup
        System.gc();
        mInstrumentation.waitForIdleSync();

        Bitmap source = null;
        List<Bitmap> clones = new ArrayList<>();
        try {
            // 2. Create shared bitmaps
            source = Bitmap.createBitmap(TEST_WIDTH, TEST_HEIGHT,
                    Bitmap.Config.ARGB_8888).asShared();
            for (int i = 0; i < CLONE_COUNT; i++) {
                Parcel p = Parcel.obtain();
                try {
                    source.writeToParcel(p, 0);
                    p.setDataPosition(0);
                    clones.add(Bitmap.CREATOR.createFromParcel(p));
                } finally {
                    p.recycle();
                }
            }

            // 3. Verify via dumpsys
            String meminfo = SystemUtil.runShellCommand(
                    "dumpsys meminfo " + mInstrumentation.getContext().getPackageName());
            long reportedSizeKb = parseNonMallocedBitmapSize(meminfo);

            Log.i(TAG, "Reported Bitmap (nonmalloced) size: " + reportedSizeKb + " KB");

            // If deduplication is working, reported size should be roughly 1x the size,
            // even though we have 11 instances (1 source + 10 clones).
            assertTrue("Reported size " + reportedSizeKb + " KB is too high! Deduplication failed.",
                    reportedSizeKb < (EXPECTED_SINGLE_SIZE_KB * 3));
        } finally {
            for (Bitmap b : clones) b.recycle();
            if (source != null) source.recycle();
        }
    }

    /**
     * Verifies that memory accounting is correctly released when shared bitmaps are GC'ed.
     */
    @Test
    @RequiresFlagsEnabled(Flags.FLAG_NATIVE_ALLOCATION_REGISTRY_DEDUPE_ASHMEM_BITMAPS_V2)
    public void testAshmemDeduplicationCleanup() throws Exception {
        // 1. Baseline cleanup
        System.gc();
        mInstrumentation.waitForIdleSync();

        String packageName = mInstrumentation.getContext().getPackageName();
        String meminfoBaseline = SystemUtil.runShellCommand("dumpsys meminfo " + packageName);
        long baselineSizeKb = parseNonMallocedBitmapSize(meminfoBaseline);
        Log.i(TAG, "Baseline Bitmap (nonmalloced) size: " + baselineSizeKb + " KB");

        {
            // 2. Create shared bitmaps and hold them in a local scope
            Bitmap source = Bitmap.createBitmap(TEST_WIDTH, TEST_HEIGHT,
                    Bitmap.Config.ARGB_8888).asShared();
            List<Bitmap> clones = new ArrayList<>();
            try {
                for (int i = 0; i < CLONE_COUNT; i++) {
                    Parcel p = Parcel.obtain();
                    try {
                        source.writeToParcel(p, 0);
                        p.setDataPosition(0);
                        clones.add(Bitmap.CREATOR.createFromParcel(p));
                    } finally {
                        p.recycle();
                    }
                }

                // Verify size is registered (roughly 1x size)
                String meminfoActive = SystemUtil.runShellCommand("dumpsys meminfo " + packageName);
                long activeSizeKb = parseNonMallocedBitmapSize(meminfoActive);
                Log.i(TAG, "Active Bitmap (nonmalloced) size: " + activeSizeKb + " KB");
                assertTrue("Memory should be registered (Active: " + activeSizeKb
                        + " KB, Baseline: " + baselineSizeKb + " KB)",
                        activeSizeKb > baselineSizeKb);
            } finally {
                // We DON'T recycle here to test the GC/Cleaner path
                source = null;
                clones.clear();
            }
        }

        // 3. Force GC and wait for Cleaners to run
        for (int i = 0; i < 5; i++) {
            System.gc();
            System.runFinalization();
            mInstrumentation.waitForIdleSync();
            SystemClock.sleep(200); // Small sleep to let Async cleaners catch up
        }

        // 4. Verify memory dropped back to baseline
        String meminfoPost = SystemUtil.runShellCommand("dumpsys meminfo " + packageName);
        long finalSizeKb = parseNonMallocedBitmapSize(meminfoPost);
        Log.i(TAG, "Final Bitmap (nonmalloced) size: " + finalSizeKb + " KB");

        // Use a small delta for flakiness (other bitmaps might be created by system)
        long deltaKb = Math.abs(finalSizeKb - baselineSizeKb);
        assertTrue("Memory leak detected! Size did not drop back to baseline. Delta: "
                + deltaKb + " KB", deltaKb < (EXPECTED_SINGLE_SIZE_KB / 2));
    }

    /**
     * Verifies native tracing deduplication via Perfetto traces.
     */
    @Test
    @RequiresFlagsEnabled(com.android.graphics.hwui.flags.Flags
            .FLAG_PERFETTO_TRACKING_DEDUPE_ASHMEM_BITMAPS_V2)
    public void testAshmemDeduplicationTraceCounters_Perfetto() throws Exception {
        final int pid = android.os.Process.myPid();
        int perfettoPid = -1;

        String sessionName = "bitmap_dedupe_trace_" + System.nanoTime();
        String tracePath = "/data/misc/perfetto-traces/" + sessionName + ".perfetto-trace";

        Bitmap source = null;
        List<Bitmap> clones = new ArrayList<>();

        try {
            byte[] configBytes = getTraceConfig(sessionName);

            // Start Perfetto session
            String cmd = "perfetto -c - -o " + tracePath + " --background-wait";
            ParcelFileDescriptor[] fds = mInstrumentation.getUiAutomation()
                    .executeShellCommandRw(cmd);

            try (FileOutputStream out = new AutoCloseOutputStream(fds[1])) {
                out.write(configBytes);
            }

            // Read the PID of the background perfetto process
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new AutoCloseInputStream(fds[0])))) {
                String pidStr = reader.readLine();
                if (pidStr != null && !pidStr.isEmpty()) {
                    perfettoPid = Integer.parseInt(pidStr.trim());
                }
            }

            // Perform allocations
            source = Bitmap.createBitmap(TEST_WIDTH, TEST_HEIGHT,
                    Bitmap.Config.ARGB_8888).asShared();
            for (int i = 0; i < CLONE_COUNT; i++) {
                Parcel p = Parcel.obtain();
                try {
                    source.writeToParcel(p, 0);
                    p.setDataPosition(0);
                    clones.add(Bitmap.CREATOR.createFromParcel(p));
                } finally {
                    p.recycle();
                }
            }

            // Wait a bit for events to hit the trace buffer
            SystemClock.sleep(2000);

            // Stop session and wait for it to flush.
            stopPerfetto(perfettoPid);
            SystemClock.sleep(1000); // Wait for flush

            byte[] traceBytes = SystemUtil.runShellCommandByteOutput(
                    mInstrumentation.getUiAutomation(), "cat " + tracePath);
            Log.i(TAG, "Retrieved trace size: "
                    + (traceBytes != null ? traceBytes.length : 0) + " bytes");

            verifyTrace(traceBytes, pid);

        } finally {
            stopPerfetto(perfettoPid);
            SystemUtil.runShellCommand("rm -f " + tracePath);
            for (Bitmap b : clones) b.recycle();
            if (source != null) source.recycle();
        }
    }

    private byte[] getTraceConfig(String sessionName) {
        BufferConfig bufferConfig = BufferConfig.newBuilder()
                .setSizeKb(16384)
                .setFillPolicy(FillPolicy.DISCARD)
                .build();

        FtraceConfig ftraceConfig = FtraceConfig.newBuilder()
                .addAtraceCategories("gfx")
                .addAtraceApps("*")
                .addFtraceEvents("ftrace/print")
                .build();

        DataSourceConfig dsFtraceConfig = DataSourceConfig.newBuilder()
                .setName("linux.ftrace")
                .setFtraceConfig(ftraceConfig)
                .build();

        return TraceConfig.newBuilder()
                .addBuffers(bufferConfig)
                .addDataSources(DataSource.newBuilder().setConfig(dsFtraceConfig))
                .setUniqueSessionName(sessionName)
                .setDurationMs(30_000)
                .build()
                .toByteArray();
    }

    private void stopPerfetto(int perfettoPid) throws Exception {
        if (perfettoPid <= 0) return;

        // Try graceful stop first
        SystemUtil.runShellCommand("kill -INT " + perfettoPid);

        // Poll for process exit using /proc filesystem (efficient)
        long startTimeMillis = System.currentTimeMillis();
        File procDir = new File("/proc/" + perfettoPid);
        while (System.currentTimeMillis() - startTimeMillis < 5_000) {
            if (!procDir.exists()) {
                return;
            }
            SystemClock.sleep(100);
        }

        // Force kill if still running
        if (procDir.exists()) {
            SystemUtil.runShellCommand("kill -9 " + perfettoPid);
        }
    }

    private void verifyTrace(byte[] traceBytes, int pid) throws Exception {
        perfetto.protos.TraceOuterClass.Trace trace =
                perfetto.protos.TraceOuterClass.Trace.parseFrom(traceBytes);

        long peakMemory = 0;
        String pattern = "C|" + pid + "|Bitmap Memory|";
        Log.i(TAG, "Searching for trace pattern: " + pattern);

        for (TracePacket packet : trace.getPacketList()) {
            if (packet.hasFtraceEvents()) {
                for (FtraceEvent ftraceEvent : packet.getFtraceEvents().getEventList()) {
                    if (ftraceEvent.hasPrint()) {
                        String buf = ftraceEvent.getPrint().getBuf();
                        if (buf.contains(pattern)) {
                            int idx = buf.lastIndexOf('|');
                            if (idx != -1) {
                                try {
                                    long val = Long.parseLong(buf.substring(idx + 1).trim());
                                    if (val > peakMemory) peakMemory = val;
                                } catch (NumberFormatException e) {
                                    Log.w(TAG, "Failed to parse trace counter value", e);
                                }
                            }
                        }
                    }
                }
            }
        }

        Log.i(TAG, "Peak Bitmap Memory in trace: " + peakMemory + " bytes");

        assertTrue("Peak trace memory " + peakMemory + " is too high! Deduplication failed.",
                peakMemory < MAX_ALLOWED_DEDUPE_SIZE_BYTES);
        assertTrue("Peak trace memory " + peakMemory + " is too low! Counters not found.",
                peakMemory >= MIN_EXPECTED_DEDUPE_SIZE_BYTES);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_NATIVE_ALLOCATION_REGISTRY_DEDUPE_ASHMEM_BITMAPS_V2)
    public void testSharedBitmapCleanupSpeed() throws Exception {
        // Allocate many shared bitmaps in a loop, dropping references immediately.
        // If reclamation is slow, we will accumulate registered native memory and OOM.
        // If it is fast, we should survive.
        final int iterations = 500;
        final int width = 1000;
        final int height = 2000; // ~8MB

        for (int i = 0; i < iterations; i++) {
            Bitmap source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).asShared();
            // Drop reference
            source = null;
            if (i % 50 == 0) {
                long allocated = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
                long nativeAllocated = android.os.Debug.getNativeHeapAllocatedSize();
                Log.i(TAG, "CleanupSpeed: Iteration " + i
                        + ", Java heap: " + (allocated / 1024 / 1024) + " MB"
                        + ", Native heap: " + (nativeAllocated / 1024 / 1024) + " MB");
            }
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_NATIVE_ALLOCATION_REGISTRY_DEDUPE_ASHMEM_BITMAPS_V2)
    public void measureReclamationLatency() throws Exception {
        // Clear garbage first
        System.gc();
        System.runFinalization();
        SystemClock.sleep(200);

        int initialSize = getSharedAllocationsMapSize();

        // Allocate one shared bitmap
        Bitmap bmp = Bitmap.createBitmap(TEST_WIDTH, TEST_HEIGHT, Bitmap.Config.ARGB_8888).asShared();
        assertEquals(initialSize + 1, getSharedAllocationsMapSize());

        // Drop reference
        bmp = null;

        // Record start time
        long startTime = System.nanoTime();

        // Trigger GC
        System.gc();
        System.runFinalization();

        // Measure how long it takes for the map size to drop back
        long endTime = startTime;
        boolean reclaimed = false;
        for (int i = 0; i < 1000; i++) {
            if (getSharedAllocationsMapSize() == initialSize) {
                endTime = System.nanoTime();
                reclaimed = true;
                break;
            }
            SystemClock.sleep(1); // Sleep 1ms
        }

        assertTrue("Memory should be reclaimed", reclaimed);
        long latencyMs = (endTime - startTime) / 1_000_000;
        Log.i(TAG, "LATENCY_MEASUREMENT: Reclamation latency: " + latencyMs + " ms");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_NATIVE_ALLOCATION_REGISTRY_DEDUPE_ASHMEM_BITMAPS_V2)
    public void testSharedBitmapCleanupReflection() throws Exception {
        int initialSize = getSharedAllocationsMapSize();

        final int count = 10;
        Bitmap[] bitmaps = new Bitmap[count];
        for (int i = 0; i < count; i++) {
            bitmaps[i] = Bitmap.createBitmap(100 + i, 100, Bitmap.Config.ARGB_8888).asShared();
        }

        int activeSize = getSharedAllocationsMapSize();
        assertEquals("Bitmaps should be registered", initialSize + count, activeSize);

        for (int i = 0; i < count; i++) {
            bitmaps[i] = null;
        }

        System.gc();
        System.runFinalization();

        int finalSize = getSharedAllocationsMapSize();
        assertEquals("Memory should be reclaimed immediately", initialSize, finalSize);
    }

    /**
     * Stress test to verify that concurrent shared bitmap creation, unmarshaling,
     * recycling, and GC do not trigger race conditions or NPE in SharedAllocationHolder.
     */
    @Test
    @EnableFlags(Flags.FLAG_NATIVE_ALLOCATION_REGISTRY_DEDUPE_ASHMEM_BITMAPS_V2)
    public void testSharedBitmapConcurrentGCRace() throws Exception {
        final int numWorkers = 6;
        final int durationMs = 10_000;
        final AtomicBoolean running = new AtomicBoolean(true);
        final AtomicReference<Throwable> firstError = new AtomicReference<>();

        // Pool size: numWorkers for parcel clones + 2 GC churn threads + 1 shared Bitmap generator
        ExecutorService executor = Executors.newFixedThreadPool(numWorkers + 3);
        CountDownLatch startLatch = new CountDownLatch(1);

        // Capture uncaught exceptions on background threads (such as
        // ReferenceQueueDaemon/Cleaner)
        Thread.UncaughtExceptionHandler originalHandler =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            Log.e(TAG, "Uncaught exception on thread " + thread.getName(), throwable);
            firstError.compareAndSet(null, throwable);
            if (originalHandler != null) {
                originalHandler.uncaughtException(thread, throwable);
            }
        });

        try {
            // 1. Dedicated GC & allocation churn threads
            executor.execute(() -> {
                try {
                    startLatch.await();
                    while (running.get() && firstError.get() == null) {
                        for (int i = 0; i < 20; i++) {
                            byte[] unusedJunk = new byte[16 * 1024];
                        }
                        System.gc();
                        System.runFinalization();
                        SystemClock.sleep(1);
                    }
                } catch (Throwable t) {
                    firstError.compareAndSet(null, t);
                }
            });
            executor.execute(() -> {
                try {
                    startLatch.await();
                    while (running.get() && firstError.get() == null) {
                        for (int i = 0; i < 20; i++) {
                            byte[] unusedJunk = new byte[32 * 1024];
                        }
                        Runtime.getRuntime().gc();
                        SystemClock.sleep(2);
                    }
                } catch (Throwable t) {
                    firstError.compareAndSet(null, t);
                }
            });

            // 2. Dedicated shared Bitmap generator thread (creating new shared IDs continuously)
            executor.execute(() -> {
                try {
                    startLatch.await();
                    int w = 32;
                    while (running.get() && firstError.get() == null) {
                        Bitmap b = Bitmap.createBitmap(w, 32, Bitmap.Config.ARGB_8888).asShared();
                        if ((w & 1) == 0) {
                            b.recycle();
                        } else {
                            b = null;
                        }
                        w = (w >= 64) ? 32 : w + 1;
                        SystemClock.sleep(1);
                    }
                } catch (Throwable t) {
                    firstError.compareAndSet(null, t);
                }
            });

            // 3. Worker threads creating and cloning shared Bitmaps via Parcel
            for (int i = 0; i < numWorkers; i++) {
                final int workerId = i;
                executor.execute(() -> {
                    try {
                        startLatch.await();
                        while (running.get() && firstError.get() == null) {
                            Bitmap src = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                                    .asShared();
                            Parcel p = Parcel.obtain();
                            try {
                                src.writeToParcel(p, 0);
                                p.setDataPosition(0);
                                Bitmap clone = Bitmap.CREATOR.createFromParcel(p);
                                if ((workerId & 1) == 0) {
                                    clone.recycle();
                                } else {
                                    clone = null;
                                }
                            } finally {
                                p.recycle();
                                src.recycle();
                            }
                            SystemClock.sleep(1);
                        }
                    } catch (Throwable t) {
                        firstError.compareAndSet(null, t);
                    }
                });
            }

            // Start all workers simultaneously
            startLatch.countDown();

            // Run for the duration or until an error is encountered
            long deadline = SystemClock.uptimeMillis() + durationMs;
            while (SystemClock.uptimeMillis() < deadline && firstError.get() == null) {
                SystemClock.sleep(200);
            }
            running.set(false);

            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);

            // Final cleanup to release any un-recycled Bitmaps
            System.gc();
            System.runFinalization();

            if (firstError.get() != null) {
                throw new AssertionError(
                        "Encountered exception during concurrent Bitmap stress test",
                        firstError.get());
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(originalHandler);
            executor.shutdownNow();
        }
    }

    private int getSharedAllocationsMapSize() throws Exception {
        java.lang.reflect.Field field = Bitmap.class.getDeclaredField("sSharedAllocations");
        field.setAccessible(true);
        java.util.concurrent.ConcurrentHashMap<?, ?> map =
                (java.util.concurrent.ConcurrentHashMap<?, ?>) field.get(null);
        return map.size();
    }

    private long parseNonMallocedBitmapSize(String meminfo) {
        for (String line : meminfo.split("\n")) {
            if (line.contains("Bitmap (nonmalloced)")) {
                String[] parts = line.trim().split("\\s+");
                return Long.parseLong(parts[parts.length - 1]);
            }
        }
        return 0;
    }
}
