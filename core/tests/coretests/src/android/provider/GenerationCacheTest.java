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

package android.provider;

import android.util.MemoryIntArray;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;
import java.io.IOException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.Assert;
import org.junit.runner.RunWith;

/**
 * Tests for {@link GenerationCache}.
 *
 * Note: Tested APIs are public and annotated with {@link android.annotation.Hide}
 * to allow compile-time access from platform tests while remaining hidden from SDK.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class GenerationCacheTest {

    @Test
    public void testPutAndGet() {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";
        String value = "value1";
        int gen = 42;

        cache.put(key, value, gen);

        GenerationCache.CacheEntry<String> entry = cache.getCacheEntry(key);
        Assert.assertNotNull(entry);
        Assert.assertEquals(value, entry.value);
        Assert.assertEquals(gen, entry.generation);
    }

    @Test
    public void testRegisterTrackerAndReadGeneration() throws Exception {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";
        try (MemoryIntArray array = new MemoryIntArray(1)) {
            array.set(0, 100);
            cache.registerTracker(key, array, 0);
            Assert.assertEquals(100, cache.readLiveGeneration(key));
        } finally {
            cache.clear();
        }
    }

    @Test
    public void testPutIfUnchanged() throws Exception {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";
        String value = "value1";
        try (MemoryIntArray array = new MemoryIntArray(1)) {
            array.set(0, 100);

            // Should fail if no tracker registered
            Assert.assertFalse(cache.putIfUnchanged(key, value, 100));
            Assert.assertNull(cache.getCacheEntry(key));

            cache.registerTracker(key, array, 0);

            // Should fail if generation mismatch
            Assert.assertFalse(cache.putIfUnchanged(key, value, 99));
            Assert.assertNull(cache.getCacheEntry(key));

            // Should succeed if generation matches
            Assert.assertTrue(cache.putIfUnchanged(key, value, 100));
            GenerationCache.CacheEntry<String> entry = cache.getCacheEntry(key);
            Assert.assertNotNull(entry);
            Assert.assertEquals(value, entry.value);
            Assert.assertEquals(100, entry.generation);
        } finally {
            cache.clear();
        }
    }

    @Test
    public void testInvalidate() {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";
        cache.put(key, "value1", 42);

        cache.invalidate(key);

        Assert.assertNull(cache.getCacheEntry(key));
    }

    @Test
    public void testDestroyTracker() throws Exception {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";
        try (MemoryIntArray array = new MemoryIntArray(1)) {
            array.set(0, 100);

            cache.registerTracker(key, array, 0);
            cache.put(key, "value1", 100);

            cache.destroyTracker(key);

            // Should remove cached value
            Assert.assertNull(cache.getCacheEntry(key));
            // Tracker should be gone (read live generation returns -1)
            Assert.assertEquals(-1, cache.readLiveGeneration(key));
        } finally {
            cache.clear();
        }
    }

    @Test
    public void testClear() throws Exception {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key1 = "key1";
        String key2 = "key2";
        try (MemoryIntArray array = new MemoryIntArray(1)) {
            cache.registerTracker(key1, array, 0);
            cache.put(key1, "value1", 100);
            cache.put(key2, "value2", 200);

            cache.clear();

            Assert.assertNull(cache.getCacheEntry(key1));
            Assert.assertNull(cache.getCacheEntry(key2));
            Assert.assertEquals(-1, cache.readLiveGeneration(key1));
        }
    }

    @Test
    public void testPutIfUnchanged_doesNotOverwriteNewerGeneration() throws Exception {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";
        try (MemoryIntArray array = new MemoryIntArray(1)) {
            array.set(0, 100);
            cache.registerTracker(key, array, 0);

            // Put initial value at gen 100
            Assert.assertTrue(cache.putIfUnchanged(key, "value1", 100));

            // Try to put stale value at gen 99
            Assert.assertFalse(cache.putIfUnchanged(key, "valueStale", 99));

            // Value should still be "value1"
            GenerationCache.CacheEntry<String> entry = cache.getCacheEntry(key);
            Assert.assertEquals("value1", entry.value);
            Assert.assertEquals(100, entry.generation);
        } finally {
            cache.clear();
        }
    }

    @Test
    public void testRegisterTracker_destroysDuplicate() throws Exception {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";
        try (MemoryIntArray array1 = new MemoryIntArray(1);
             MemoryIntArray array2 = new MemoryIntArray(1)) {

            cache.registerTracker(key, array1, 0);
            // Registering second tracker should destroy it immediately because array1 is kept
            cache.registerTracker(key, array2, 0);

            Assert.assertFalse(array1.isClosed());
            Assert.assertTrue(array2.isClosed());
        } finally {
            cache.clear();
        }
    }

    /**
     * Regression test for b/542387701.
     * Tests concurrent read and destroy of generation trackers in GenerationCache.
     */
    @Test
    public void testConcurrentReadAndDestroy() throws Exception {
        final GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        final String key = "test_key";
        final int NUM_WRITES = 500;
        final AtomicBoolean running = new AtomicBoolean(true);
        final CopyOnWriteArrayList<Throwable> errors =
                new CopyOnWriteArrayList<>();

        int numReaders = 4;
        Thread[] readers = new Thread[numReaders];
        for (int i = 0; i < numReaders; i++) {
            readers[i] = new Thread(() -> {
                while (running.get()) {
                    try {
                        cache.readLiveGeneration(key);
                    } catch (Throwable t) {
                        errors.add(t);
                        running.set(false);
                        break;
                    }
                }
            });
        }

        Thread writer = new Thread(() -> {
            for (int j = 0; j < NUM_WRITES && running.get(); j++) {
                try {
                    cache.destroyTracker(key);
                    MemoryIntArray array = new MemoryIntArray(1);
                    cache.registerTracker(key, array, 0);
                    Thread.yield();
                } catch (IOException e) {
                    // Ignore MemoryIntArray creation failures
                } catch (Throwable t) {
                    errors.add(t);
                    running.set(false);
                    break;
                }
            }
            running.set(false);
        });

        // Initialize with one tracker so readers don't just read -1 initially
        MemoryIntArray initialArray = new MemoryIntArray(1);
        cache.registerTracker(key, initialArray, 0);

        for (Thread r : readers) r.start();
        writer.start();

        for (Thread r : readers) r.join();
        writer.join();

        cache.clear();

        if (!errors.isEmpty()) {
            StringBuilder sb = new StringBuilder("Concurrent test failed with errors:\n");
            for (Throwable t : errors) {
                sb.append(t.toString()).append("\n");
            }
            Assert.fail(sb.toString());
        }
    }

    /**
     * Regression test for b/542643077.
     * Tests that registering a new tracker replaces an existing closed tracker.
     */
    @Test
    public void testRegisterTracker_replacesClosedTracker() throws Exception {
        GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        String key = "key1";

        try (MemoryIntArray array1 = new MemoryIntArray(1);
             MemoryIntArray array2 = new MemoryIntArray(1)) {

            array1.set(0, 100);
            array2.set(0, 200);

            // Register first tracker
            cache.registerTracker(key, array1, 0);
            Assert.assertEquals(100, cache.readLiveGeneration(key));

            // Close the first array (mimics it being closed externally or by error)
            array1.close();
            // Note: Do NOT call cache.readLiveGeneration(key) here. Doing so would
            // trigger the error handler and remove the tracker from the cache,
            // making the subsequent registerTracker call trivially succeed without
            // exercising the eviction logic we want to test.

            // Register second tracker. It should replace the closed one.
            cache.registerTracker(key, array2, 0);

            // The new tracker should be active (read live generation returns 200)
            Assert.assertEquals(200, cache.readLiveGeneration(key));
            Assert.assertFalse(array2.isClosed());
        } finally {
            cache.clear();
        }
    }

    @Test
    public void testMonotonicallyIncreasingGeneration() throws Exception {
        final GenerationCache<String, String> cache = new GenerationCache<>(key -> {});
        final String key = "test_key";
        final int NUM_ITERATIONS = 10000;
        final AtomicBoolean running = new AtomicBoolean(true);
        final CopyOnWriteArrayList<Throwable> errors =
                new CopyOnWriteArrayList<>();

        try (MemoryIntArray array = new MemoryIntArray(1)) {
            cache.registerTracker(key, array, 0);

            // Thread 1: putIfUnchanged
            Thread thread1 = new Thread(() -> {
                for (int i = 0; i < NUM_ITERATIONS && running.get(); i++) {
                    try {
                        array.set(0, i);
                        cache.putIfUnchanged(key, "val1_" + i, i);
                        Thread.yield();
                    } catch (Throwable t) {
                        errors.add(t);
                        running.set(false);
                        break;
                    }
                }
            });

            // Thread 2: putIfUnchanged (simulating concurrent conditional updates)
            Thread thread2 = new Thread(() -> {
                for (int i = 0; i < NUM_ITERATIONS && running.get(); i++) {
                    try {
                        cache.putIfUnchanged(key, "val2_" + i, i);
                        Thread.yield();
                    } catch (Throwable t) {
                        errors.add(t);
                        running.set(false);
                        break;
                    }
                }
            });

            // Thread 3: Reader (verifies monotonicity)
            Thread reader = new Thread(() -> {
                int lastSeenGen = -1;
                while (running.get()) {
                    GenerationCache.CacheEntry<String> entry = cache.getCacheEntry(key);
                    if (entry != null) {
                        if (entry.generation < lastSeenGen) {
                            errors.add(new AssertionError("Generation went backwards! "
                                    + "Last seen: " + lastSeenGen + ", Current: " + entry.generation
                                    + " (value: " + entry.value + ")"));
                            running.set(false);
                            break;
                        }
                        lastSeenGen = entry.generation;
                    }
                }
            });

            reader.start();
            thread1.start();
            thread2.start();

            thread1.join();
            thread2.join();
            running.set(false); // Stop reader
            reader.join();

        } finally {
            cache.clear();
        }

        if (!errors.isEmpty()) {
            StringBuilder sb = new StringBuilder("Monotonicity test failed:\n");
            for (Throwable t : errors) {
                sb.append(t.toString()).append("\n");
            }
            Assert.fail(sb.toString());
        }
    }
}
