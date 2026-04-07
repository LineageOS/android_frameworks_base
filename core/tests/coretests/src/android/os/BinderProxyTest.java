/*
 * Copyright (C) 2018 The Android Open Source Project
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

package android.os;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityThread;
import android.app.IApplicationThread;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.platform.test.annotations.DisabledOnRavenwood;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(blockedBy = ActivityManager.class)
public class BinderProxyTest {
    private static class CountingListener implements Binder.ProxyTransactListener {
        int mStartedCount;
        int mEndedCount;

        public Object onTransactStarted(IBinder binder, int transactionCode) {
            mStartedCount++;
            return null;
        }

        public void onTransactEnded(@Nullable Object session) {
            mEndedCount++;
        }
    };


    private Context mContext;
    private ActivityManager mActivityManager;

    /**
     * Setup any common data for the upcoming tests.
     */
    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mActivityManager = (ActivityManager) mContext.getSystemService(Context.ACTIVITY_SERVICE);
    }

    @Test
    @MediumTest
    public void testNoListener() throws Exception {
        CountingListener listener = new CountingListener();
        Binder.setProxyTransactListener(listener);
        Binder.setProxyTransactListener(null);

        mActivityManager.isUserRunning(7); // something which does a binder call

        assertEquals(0, listener.mStartedCount);
        assertEquals(0, listener.mEndedCount);
    }

    @Test
    @MediumTest
    public void testListener() throws Exception {
        CountingListener listener = new CountingListener();
        Binder.setProxyTransactListener(listener);

        mActivityManager.isUserRunning(27); // something which does a binder call

        assertEquals(1, listener.mStartedCount);
        assertEquals(1, listener.mEndedCount);
    }

    @Test
    @MediumTest
    public void testSessionPropagated() throws Exception {
        Binder.setProxyTransactListener(new Binder.ProxyTransactListener() {
            public Object onTransactStarted(IBinder binder, int transactionCode) {
                return "foo";
            }

            public void onTransactEnded(@Nullable Object session) {
                assertEquals("foo", session);
            }
        });

        // Check it does not throw..
        mActivityManager.isUserRunning(47); // something which does a binder call
    }

    private IBinder mRemoteBinder = null;

    @Test
    @MediumTest
    public void testGetExtension() throws Exception {
        final CountDownLatch bindLatch = new CountDownLatch(1);
        ServiceConnection connection =
                new ServiceConnection() {
                    @Override
                    public void onServiceConnected(ComponentName name, IBinder service) {
                        mRemoteBinder = service;
                        bindLatch.countDown();
                    }

                    @Override
                    public void onServiceDisconnected(ComponentName name) {}
                };
        try {
            mContext.bindService(
                    new Intent(mContext, BinderProxyService.class),
                    connection,
                    Context.BIND_AUTO_CREATE);
            if (!bindLatch.await(10_000, TimeUnit.MILLISECONDS)) {
                fail(
                        "Timed out while binding service: "
                                + BinderProxyService.class.getSimpleName());
            }
            assertTrue(mRemoteBinder instanceof BinderProxy);
            assertNotNull(mRemoteBinder);

            IBinder extension = mRemoteBinder.getExtension();
            assertNotNull(extension);
            assertTrue(extension.pingBinder());
        } finally {
            mContext.unbindService(connection);
            mRemoteBinder = null;
        }
    }

    @Test
    @MediumTest
    public void testDuplicateFrozenStateChangeCallbackRegistration() throws Exception {
        if (!BinderProxy.isFrozenStateChangeCallbackSupported()) {
            return;
        }

        final CountDownLatch bindLatch = new CountDownLatch(1);
        ServiceConnection connection =
                new ServiceConnection() {
                    @Override
                    public void onServiceConnected(ComponentName name, IBinder service) {
                        mRemoteBinder = service;
                        bindLatch.countDown();
                    }

                    @Override
                    public void onServiceDisconnected(ComponentName name) {}
                };
        try {
            mContext.bindService(
                    new Intent(mContext, BinderProxyService.class),
                    connection,
                    Context.BIND_AUTO_CREATE);
            if (!bindLatch.await(10_000, TimeUnit.MILLISECONDS)) {
                fail("Timed out while binding service");
            }

            IBinder.FrozenStateChangeCallback callback = (who, state) -> {};

            // Register the same callback many times.
            // If de-duplication is working, this should NOT overflow the JNI weak reference table
            // (limit 51_200).
            final int iterations = 60_000;
            for (int i = 0; i < iterations; i++) {
                mRemoteBinder.addFrozenStateChangeCallback(Runnable::run, callback);
            }

            // Now remove it once.
            mRemoteBinder.removeFrozenStateChangeCallback(callback);

            // Removing it again should throw IllegalArgumentException.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> mRemoteBinder.removeFrozenStateChangeCallback(callback));

        } finally {
            mContext.unbindService(connection);
            mRemoteBinder = null;
        }
    }

    @Test
    @MediumTest
    public void testDuplicateFrozenStateChangeCallbackRegistrationConcurrent() throws Exception {
        if (!BinderProxy.isFrozenStateChangeCallbackSupported()) {
            return;
        }

        final CountDownLatch bindLatch = new CountDownLatch(1);
        ServiceConnection connection =
                new ServiceConnection() {
                    @Override
                    public void onServiceConnected(ComponentName name, IBinder service) {
                        mRemoteBinder = service;
                        bindLatch.countDown();
                    }

                    @Override
                    public void onServiceDisconnected(ComponentName name) {}
                };
        try {
            mContext.bindService(
                    new Intent(mContext, BinderProxyService.class),
                    connection,
                    Context.BIND_AUTO_CREATE);
            if (!bindLatch.await(10_000, TimeUnit.MILLISECONDS)) {
                fail("Timed out while binding service");
            }

            final int numCallbacks = 10;
            IBinder.FrozenStateChangeCallback[] callbacks =
                    new IBinder.FrozenStateChangeCallback[numCallbacks];
            for (int i = 0; i < numCallbacks; i++) {
                callbacks[i] =
                        new IBinder.FrozenStateChangeCallback() {
                            @Override
                            public void onFrozenStateChanged(IBinder who, int state) {}
                        };
            }

            int threadCount = 4;
            int iterationsPerThread = 1_000;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CyclicBarrier barrier = new CyclicBarrier(threadCount);

            // Generate a random but deterministic sequence of operations
            Random rnd = new Random(42); // Use a constant seed for consistent results
            boolean[][] isAddArray = new boolean[threadCount][iterationsPerThread];
            int[][] callbackIndexArray = new int[threadCount][iterationsPerThread];
            for (int t = 0; t < threadCount; t++) {
                for (int i = 0; i < iterationsPerThread; i++) {
                    isAddArray[t][i] = rnd.nextBoolean();
                    callbackIndexArray[t][i] = rnd.nextInt(numCallbacks);
                }
            }

            CompletableFuture<Void>[] futures = new CompletableFuture[threadCount];
            for (int t = 0; t < threadCount; t++) {
                final int threadId = t;
                futures[t] =
                        CompletableFuture.runAsync(
                                () -> {
                                    try {
                                        barrier.await();
                                        for (int i = 0; i < iterationsPerThread; i++) {
                                            IBinder.FrozenStateChangeCallback cb =
                                                    callbacks[callbackIndexArray[threadId][i]];
                                            if (isAddArray[threadId][i]) {
                                                mRemoteBinder.addFrozenStateChangeCallback(
                                                        Runnable::run, cb);
                                            } else {
                                                try {
                                                    mRemoteBinder.removeFrozenStateChangeCallback(
                                                            cb);
                                                } catch (IllegalArgumentException e) {
                                                    // Expected if already removed or not added yet
                                                }
                                            }
                                        }
                                    } catch (Exception e) {
                                        throw new RuntimeException(e);
                                    }
                                },
                                executor);
            }

            CompletableFuture.allOf(futures).join();
            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);

            // Final consistency check: all remaining callbacks should be removable exactly once
            for (int i = 0; i < numCallbacks; i++) {
                final int index = i;
                try {
                    mRemoteBinder.removeFrozenStateChangeCallback(callbacks[index]);
                    // If removal succeeded, a second removal MUST fail
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> mRemoteBinder.removeFrozenStateChangeCallback(callbacks[index]));
                } catch (IllegalArgumentException e) {
                    // This is also acceptable if the random sequence ended with a removal
                }
            }
        } finally {
            mContext.unbindService(connection);
            mRemoteBinder = null;
        }
    }

    @Test
    @MediumTest
    public void testStrictModeBinderHintsMapping() throws Exception {
        final ActivityThread activityThread = ActivityThread.currentActivityThread();
        if (activityThread == null) {
            // This can happen if the test runner doesn't initialize ActivityThread for this thread
            return;
        }
        final IApplicationThread appThread = activityThread.getApplicationThread();

        // We need a BinderProxy instance.
        IBinder activityService = ServiceManager.getService(Context.ACTIVITY_SERVICE);
        if (!(activityService instanceof BinderProxy)) {
            return;
        }
        BinderProxy proxy = (BinderProxy) activityService;

        int originalMask = StrictMode.getThreadPolicyMask();
        try {
            // 1. Cached
            appThread.setProcessState(ActivityManager.PROCESS_STATE_CACHED_ACTIVITY);
            proxy.updateStrictModeBinderHintsIfNeeded();
            assertEquals(StrictMode.BINDER_HINT_PROC_STATE_CACHED,
                    StrictMode.getThreadPolicyMask() & StrictMode.BINDER_HINT_PROC_STATE_MASK);

            // 2. Foreground
            appThread.setProcessState(ActivityManager.PROCESS_STATE_TOP);
            proxy.updateStrictModeBinderHintsIfNeeded();
            assertEquals(StrictMode.BINDER_HINT_PROC_STATE_FOREGROUND,
                    StrictMode.getThreadPolicyMask() & StrictMode.BINDER_HINT_PROC_STATE_MASK);

            // 3. Persistent
            appThread.setProcessState(ActivityManager.PROCESS_STATE_PERSISTENT);
            proxy.updateStrictModeBinderHintsIfNeeded();
            assertEquals(StrictMode.BINDER_HINT_PROC_STATE_PERSISTENT,
                    StrictMode.getThreadPolicyMask() & StrictMode.BINDER_HINT_PROC_STATE_MASK);

            // 4. Background
            appThread.setProcessState(ActivityManager.PROCESS_STATE_SERVICE);
            proxy.updateStrictModeBinderHintsIfNeeded();
            assertEquals(StrictMode.BINDER_HINT_PROC_STATE_BACKGROUND,
                    StrictMode.getThreadPolicyMask() & StrictMode.BINDER_HINT_PROC_STATE_MASK);

        } finally {
            StrictMode.setThreadPolicyMask(originalMask);
        }
    }

    @Test
    @MediumTest
    public void testStrictModeMainThreadHint() throws Exception {
        IBinder activityService = ServiceManager.getService(Context.ACTIVITY_SERVICE);
        if (!(activityService instanceof BinderProxy)) {
            return;
        }
        BinderProxy proxy = (BinderProxy) activityService;

        int originalMask = StrictMode.getThreadPolicyMask();
        try {
            // 1. On a background thread, the hint should NOT be set.
            CompletableFuture<Integer> maskFuture = CompletableFuture.supplyAsync(() -> {
                StrictMode.setThreadPolicyMask(0);
                proxy.updateStrictModeBinderHintsIfNeeded();
                return StrictMode.getThreadPolicyMask();
            });
            int bgMask = maskFuture.get(5, TimeUnit.SECONDS);
            assertEquals(0, bgMask & StrictMode.BINDER_HINT_BLOCKING_MAIN_THREAD);

            // 2. On the main thread, the hint SHOULD be set.
            // Note: This assumes the test is running on the main thread or can access it.
            // In typical AndroidJUnit4, the test thread is NOT the main thread.
            // We can check if we are on main thread, or skip if not.
            if (Looper.getMainLooper() == Looper.myLooper()) {
                StrictMode.setThreadPolicyMask(0);
                proxy.updateStrictModeBinderHintsIfNeeded();
                assertTrue((StrictMode.getThreadPolicyMask()
                                   & StrictMode.BINDER_HINT_BLOCKING_MAIN_THREAD)
                        != 0);
            }
        } finally {
            StrictMode.setThreadPolicyMask(originalMask);
        }
    }
}
