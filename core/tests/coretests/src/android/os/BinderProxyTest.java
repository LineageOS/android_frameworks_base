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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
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
            if (!bindLatch.await(1000, TimeUnit.MILLISECONDS)) {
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
            if (!bindLatch.await(1000, TimeUnit.MILLISECONDS)) {
                fail(
                        "Timed out while binding service: "
                                + BinderProxyService.class.getSimpleName());
            }
            assertTrue(mRemoteBinder instanceof BinderProxy);
            assertNotNull(mRemoteBinder);

            IBinder.FrozenStateChangeCallback callback = (who, state) -> {};

            // Register the same callback many times.
            // If de-duplication is working, this should NOT overflow the JNI weak reference table
            // (limit 51200).
            int iterations = 60000;
            for (int i = 0; i < iterations; i++) {
                mRemoteBinder.addFrozenStateChangeCallback(Runnable::run, callback);
            }

            // Now remove it once.
            mRemoteBinder.removeFrozenStateChangeCallback(callback);

            // Try removing again, it should throw IllegalArgumentException as per current
            // BinderProxy implementation
            assertThrows(IllegalArgumentException.class,
                    () -> mRemoteBinder.removeFrozenStateChangeCallback(callback));
        } finally {
            mContext.unbindService(connection);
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

        int threadCount = 10;
        int iterationsPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            mContext.bindService(
                    new Intent(mContext, BinderProxyService.class),
                    connection,
                    Context.BIND_AUTO_CREATE);
            if (!bindLatch.await(1000, TimeUnit.MILLISECONDS)) {
                fail(
                        "Timed out while binding service: "
                                + BinderProxyService.class.getSimpleName());
            }

            IBinder.FrozenStateChangeCallback callback = (who, state) -> {
            };

            CountDownLatch startLatch = new CountDownLatch(1);
            CompletableFuture<?>[] futures = new CompletableFuture<?>[threadCount];

            for (int i = 0; i < threadCount; i++) {
                futures[i] = CompletableFuture.runAsync(() -> {
                    try {
                        startLatch.await();
                        for (int j = 0; j < iterationsPerThread; j++) {
                            mRemoteBinder.addFrozenStateChangeCallback(Runnable::run, callback);
                        }
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, executor);
            }

            startLatch.countDown();
            CompletableFuture.allOf(futures).get(30, TimeUnit.SECONDS);

            // Unregister once, should succeed
            assertTrue(mRemoteBinder.removeFrozenStateChangeCallback(callback));

            // Unregister again, should fail
            assertThrows(IllegalArgumentException.class,
                    () -> mRemoteBinder.removeFrozenStateChangeCallback(callback));
        } finally {
            executor.shutdown();
            mContext.unbindService(connection);
            mRemoteBinder = null;
        }
    }
}
