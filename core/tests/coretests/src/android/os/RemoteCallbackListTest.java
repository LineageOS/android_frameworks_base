/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class RemoteCallbackListTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private RemoteCallbackList<IRemoteCallback> mList;
    private MyRemoteCallback mRed;
    private MyRemoteCallback mGreen;
    private MyRemoteCallback mBlue;
    private Object mCookie;

    public static class MyRemoteCallback {
        public final CountDownLatch mLatch = new CountDownLatch(1);
        public final RemoteCallback mCallback = new RemoteCallback((bundle) -> {
            mLatch.countDown();
        });
        public final IRemoteCallback mInterface = mCallback.getInterface();
    }

    @Before
    public void setUp() {
        mList = new RemoteCallbackList<>();
        mRed = new MyRemoteCallback();
        mGreen = new MyRemoteCallback();
        mBlue = new MyRemoteCallback();
        mCookie = new Object();
    }

    @Test
    public void testInspection() {
        assertEquals(0, mList.getRegisteredCallbackCount());

        mList.register(mRed.mInterface);
        mList.register(mGreen.mInterface, mCookie);
        assertEquals(2, mList.getRegisteredCallbackCount());

        final List<IRemoteCallback> list = new ArrayList<>();
        for (int i = 0; i < mList.getRegisteredCallbackCount(); i++) {
            list.add(mList.getRegisteredCallbackItem(i));
        }
        final int redIndex = list.indexOf(mRed.mInterface);
        final int greenIndex = list.indexOf(mGreen.mInterface);
        assertTrue(redIndex >= 0);
        assertTrue(greenIndex >= 0);
        assertEquals(null, mList.getRegisteredCallbackCookie(redIndex));
        assertEquals(mCookie, mList.getRegisteredCallbackCookie(greenIndex));

        mList.unregister(mRed.mInterface);
        assertEquals(1, mList.getRegisteredCallbackCount());
        assertEquals(mGreen.mInterface, mList.getRegisteredCallbackItem(0));
        assertEquals(mCookie, mList.getRegisteredCallbackCookie(0));
    }

    @Test
    public void testEmpty_Manual() {
        final int num = mList.beginBroadcast();
        assertEquals(0, num);
        mList.finishBroadcast();
    }

    @Test
    public void testEmpty_Functional() {
        final AtomicInteger count = new AtomicInteger();
        mList.broadcast((e) -> {
            count.incrementAndGet();
        });
        assertEquals(0, count.get());
    }

    @Test
    public void testSimple_Manual() throws Exception {
        mList.register(mRed.mInterface);
        mList.register(mGreen.mInterface);

        final int num = mList.beginBroadcast();
        for (int i = num - 1; i >= 0; i--) {
            mList.getBroadcastItem(i).sendResult(Bundle.EMPTY);
        }
        mList.finishBroadcast();

        assertEquals(0, mRed.mLatch.getCount());
        assertEquals(0, mGreen.mLatch.getCount());
        assertEquals(1, mBlue.mLatch.getCount());
    }

    @Test
    public void testSimple_Functional() throws Exception {
        mList.register(mRed.mInterface);
        mList.register(mGreen.mInterface);

        mList.broadcast((e) -> {
            try {
                e.sendResult(Bundle.EMPTY);
            } catch (RemoteException ignored) {
            }
        });

        assertEquals(0, mRed.mLatch.getCount());
        assertEquals(0, mGreen.mLatch.getCount());
        assertEquals(1, mBlue.mLatch.getCount());
    }

    private static class TestBinder extends Binder {
        private volatile IBinder.FrozenStateChangeCallback mCallback;
        private volatile Executor mExecutor;
        private volatile CompletableFuture<Void> mStateChangeChain =
                CompletableFuture.completedFuture(null);

        @Override
        public void addFrozenStateChangeCallback(Executor executor,
                IBinder.FrozenStateChangeCallback callback) {
            mCallback = callback;
            mExecutor = executor;
        }

        @Override
        public boolean removeFrozenStateChangeCallback(IBinder.FrozenStateChangeCallback callback) {
            mCallback = null;
            mExecutor = null;
            return true;
        }

        void triggerFrozenStateChange(int state) {
            final IBinder.FrozenStateChangeCallback callback = mCallback;
            final Executor executor = mExecutor;
            if (callback != null) {
                if (executor != null) {
                    mStateChangeChain = mStateChangeChain.thenRunAsync(
                            () -> callback.onFrozenStateChanged(this, state),
                            executor);
                } else {
                    callback.onFrozenStateChanged(this, state);
                }
            }
        }

        public void resetStateChangeChain() {
            mStateChangeChain = CompletableFuture.completedFuture(null);
        }

        public void waitForStateChanges() {
            try {
                mStateChangeChain.get(5, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static class TestInterface implements IInterface {
        private final TestBinder mBinder = new TestBinder();

        @Override
        public IBinder asBinder() {
            return mBinder;
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_REMOTE_CALLBACK_LIST_DEADLOCK_RESOLUTION)
    public void testDeadlockResolution() throws Exception {
        final Object testLock = new Object();
        final CountDownLatch callbackStartedLatch = new CountDownLatch(1);
        final CountDownLatch callbackFinishedLatch = new CountDownLatch(1);
        final AtomicInteger callbacksExecuted = new AtomicInteger(0);

        // Custom executor that runs on a background thread
        Executor bgExecutor = (runnable) -> new Thread(runnable).start();

        RemoteCallbackList<TestInterface> list = new RemoteCallbackList.Builder<TestInterface>(
                RemoteCallbackList.FROZEN_CALLEE_POLICY_ENQUEUE_ALL)
                .setExecutor(bgExecutor)
                .build();

        TestInterface client = new TestInterface();
        list.register(client);

        TestBinder binder = (TestBinder) client.asBinder();

        // 1. Transition to frozen state so callbacks are enqueued
        binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);

        // 2. Broadcast a callback. It should be enqueued.
        list.broadcast((c) -> {
            callbackStartedLatch.countDown();
            // Try to acquire testLock. The test thread holds testLock, so this will block Thread A.
            synchronized (testLock) {
                callbacksExecuted.incrementAndGet();
                callbackFinishedLatch.countDown();
            }
        });

        // 3. Test thread (Thread B) acquires testLock
        synchronized (testLock) {
            // 4. Transition to unfrozen. This will trigger onFrozenStateChanged,
            // which runs on Thread A.
            binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);

            // Wait for Thread A to enter the callback and block on testLock
            assertTrue(callbackStartedLatch.await(5, java.util.concurrent.TimeUnit.SECONDS));

            // 5. While Thread A is blocked inside the callback, Thread B (which holds testLock)
            // calls list.broadcast. This calls Interface.addCallback, which requires
            // the Interface lock. If the deadlock fix works, Thread A does NOT hold
            // the Interface lock, so list.broadcast will succeed immediately without deadlocking.
            list.broadcast((c) -> {
                // This callback is executed immediately or enqueued depending on state,
                // but list.broadcast() must return.
            });
        } // Thread B releases testLock

        // Let Thread A finish executing the callback
        assertTrue(callbackFinishedLatch.await(5, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(1, callbacksExecuted.get());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK)
    public void testCallbackUnfrozen() throws Exception {
        verifyCallbackUnfrozen(Runnable::run);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK)
    public void testCallbackUnfrozen_Asynchronous() throws Exception {
        verifyCallbackUnfrozen((runnable) -> new Thread(runnable).start());
    }

    private void verifyCallbackUnfrozen(Executor executor) throws Exception {
        final List<TestInterface> unfrozenCallbacks = new ArrayList<>();
        final List<Object> unfrozenCookies = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(1);

        RemoteCallbackList<TestInterface> list = new RemoteCallbackList.Builder<TestInterface>(
                RemoteCallbackList.FROZEN_CALLEE_POLICY_DROP)
                .setInterfaceUnfrozenCallback(
                        (remoteList, callback, cookie) -> {
                            unfrozenCallbacks.add(callback);
                            unfrozenCookies.add(cookie);
                            latch.countDown();
                        })
                .setExecutor(executor)
                .build();

        TestInterface client = new TestInterface();
        Object cookie = new Object();
        list.register(client, cookie);

        TestBinder binder = (TestBinder) client.asBinder();

        // Transition to frozen
        binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
        assertEquals(0, unfrozenCallbacks.size());

        // Transition back to unfrozen
        binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);

        // Wait for the callback execution to complete
        assertTrue(latch.await(5, TimeUnit.SECONDS));

        assertThat(unfrozenCallbacks).containsExactly(client);
        assertThat(unfrozenCookies).containsExactly(cookie);
    }

    @Test
    @RequiresFlagsEnabled({
            Flags.FLAG_REMOTE_CALLBACK_LIST_DEADLOCK_RESOLUTION,
            Flags.FLAG_REMOTE_CALLBACK_LIST_UNFROZEN_CALLBACK
    })
    public void testCallbackUnfrozen_Concurrency() throws Exception {
        final CountDownLatch callbackStartedLatch = new CountDownLatch(1);
        final CountDownLatch callbackBlockLatch = new CountDownLatch(1);
        final CountDownLatch notificationLatch = new CountDownLatch(1);
        final AtomicInteger unfrozenNotificationCount = new AtomicInteger(0);

        ExecutorService executor = Executors.newCachedThreadPool();
        try {
            RemoteCallbackList<TestInterface> list =
                    new RemoteCallbackList.Builder<TestInterface>(
                            RemoteCallbackList.FROZEN_CALLEE_POLICY_ENQUEUE_ALL)
                            .setInterfaceUnfrozenCallback(
                                    (remoteList, callback, cookie) -> {
                                        unfrozenNotificationCount.incrementAndGet();
                                        notificationLatch.countDown();
                                    })
                            .setExecutor(executor)
                            .build();

            TestInterface client = new TestInterface();
            list.register(client);
            TestBinder binder = (TestBinder) client.asBinder();

            // 1. Transition to frozen state so that broadcasted callbacks are enqueued.
            binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
            binder.waitForStateChanges();

            // 2. Broadcast a callback. Since it is frozen, it gets enqueued.
            final CountDownLatch broadcastCompletedLatch = new CountDownLatch(1);
            executor.execute(() -> {
                list.broadcast((c) -> {
                    callbackStartedLatch.countDown();
                    try {
                        // 4. Block Thread 1 inside the callback to simulate slow delivery.
                        // At this point, Thread 1's shouldNotifyUnfrozen is true, but
                        // mCurrentState is still STATE_FROZEN.
                        callbackBlockLatch.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                broadcastCompletedLatch.countDown();
            });
            assertTrue(broadcastCompletedLatch.await(5, TimeUnit.SECONDS));

            // 3. Transition to unfrozen state. This starts Thread 1 executing callbacks
            // outside the lock.
            binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);

            // Wait until Thread 1 starts executing the callback
            assertTrue(callbackStartedLatch.await(5, TimeUnit.SECONDS));

            // Reset the serialization chain to simulate a new binder thread execution path
            binder.resetStateChangeChain();

            // 5. Trigger FREEZE (Thread 2) and UNFREEZE (Thread 3) state changes concurrently.
            // Thread 2 will set mCurrentState = STATE_FROZEN.
            // Thread 3 will see mCurrentState is frozen, set shouldNotifyUnfrozen = true,
            // and notify.
            binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);
            binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);

            // Wait for the unfrozen notification to be triggered by Thread 3.
            // This ensures Thread 2 and Thread 3 have completed execution while
            // Thread 1 is still blocked.
            assertTrue(notificationLatch.await(5, TimeUnit.SECONDS));

            // 6. Release Thread 1's block.
            // Thread 1 will resume, see the generation mismatch (gen 1 vs gen 3) at
            // top of loop, and abort.
            callbackBlockLatch.countDown();

            // 7. Verify we received exactly 1 unfrozen notification (triggered by Thread 3,
            // despite Thread 1 aborting, and Thread 1 did not trigger a duplicate notification).
            assertThat(unfrozenNotificationCount.get()).isEqualTo(1);
        } finally {
            callbackBlockLatch.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    public void testBiConsumerBroadcast_enqueuesCallbackWhenFrozen() throws Exception {
        final CountDownLatch callbackLatch = new CountDownLatch(1);
        final List<Object> receivedCookies = new ArrayList<>();

        RemoteCallbackList<TestInterface> list = new RemoteCallbackList.Builder<TestInterface>(
                RemoteCallbackList.FROZEN_CALLEE_POLICY_ENQUEUE_ALL)
                .setExecutor(Runnable::run)
                .build();

        TestInterface client = new TestInterface();
        Object cookie = new Object();
        list.register(client, cookie);

        TestBinder binder = (TestBinder) client.asBinder();

        // 1. Transition to frozen state
        binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_FROZEN);

        // 2. Broadcast with BiConsumer. It should be enqueued, not executed immediately.
        list.broadcast((TestInterface listener, Object ck) -> {
            receivedCookies.add(ck);
            callbackLatch.countDown();
        });

        assertThat(callbackLatch.getCount()).isEqualTo(1);
        assertThat(receivedCookies).isEmpty();

        // 3. Transition to unfrozen state. The enqueued callback should now execute.
        binder.triggerFrozenStateChange(IBinder.FrozenStateChangeCallback.STATE_UNFROZEN);

        assertThat(callbackLatch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(receivedCookies).containsExactly(cookie);
    }

    private static class SecurityExceptionBinder extends TestBinder {
        @Override
        public void addFrozenStateChangeCallback(Executor executor,
                IBinder.FrozenStateChangeCallback callback) {
            throw new SecurityException("Mock Permission Denied");
        }

        @Override
        public boolean removeFrozenStateChangeCallback(IBinder.FrozenStateChangeCallback callback) {
            throw new SecurityException("Mock Permission Denied");
        }
    }

    private static class SecurityExceptionInterface extends TestInterface {
        private final SecurityExceptionBinder mBinder = new SecurityExceptionBinder();
        @Override
        public IBinder asBinder() {
            return mBinder;
        }
    }

    @Test
    public void testFrozenCallback_SecurityExceptionThrown() throws Exception {
        RemoteCallbackList<TestInterface> list = new RemoteCallbackList.Builder<TestInterface>(
                RemoteCallbackList.FROZEN_CALLEE_POLICY_DROP)
                .setExecutor(Runnable::run)
                .build();

        SecurityExceptionInterface client = new SecurityExceptionInterface();
        SecurityException exception = assertThrows(SecurityException.class,
                () -> list.register(client));
        assertThat(exception).isNotNull();
    }
}

