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

package com.android.internal.infra;

import static com.google.common.truth.Truth.assertThat;

import android.annotation.Nullable;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.os.SystemClock;
import android.os.UserHandle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class AbstractRemoteServiceTest {

    private TestContext mTestContext;
    private ComponentName mPccComponentName;
    private ComponentName mNonPccComponentName;
    private Handler mHandler;
    private TestRemoteService mService;

    @Before
    public void setup() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        mTestContext = new TestContext(context);
        mPccComponentName =
                new ComponentName(context.getPackageName(), TestPccService.class.getName());
        mNonPccComponentName =
                new ComponentName(context.getPackageName(), TestNonPccService.class.getName());
        mHandler = new Handler(context.getMainLooper());
    }

    @After
    public void tearDown() throws Exception {
        if (mService != null) {
            mService.destroy();
            mService = null;
        }
        AbstractRemoteService.clearLastCrashTime(mPccComponentName, UserHandle.myUserId());
        AbstractRemoteService.clearLastCrashTime(mNonPccComponentName, UserHandle.myUserId());
    }

    @Test
    public void testServiceWithBackoff_crashed_refusesToBind() throws Exception {
        mService = new TestRemoteService(mTestContext, mPccComponentName, mHandler);

        // First connection succeeds
        mService.scheduleBindAndWait();
        assertThat(mTestContext.mBindServiceCount).isEqualTo(1);
        assertThat(mService.isBound()).isTrue();

        // Simulate crash
        mService.binderDied();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertThat(mService.isBound()).isFalse();

        // Simulate manager creating a NEW instance to handle a new request
        if (mService != null) {
            mService.destroy();
        }
        mService = new TestRemoteService(mTestContext, mPccComponentName, mHandler);

        // Try to bind again immediately via a pending request (should be blocked by cooldown)
        mTestContext.resetCounts();
        TestPendingRequest request = new TestPendingRequest(mService);
        mService.runRequest(request);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Should NOT call bindService and the request should fail
        assertThat(mTestContext.mBindServiceCount).isEqualTo(0);
        assertThat(request.mFailed).isTrue();
    }

    @Test
    public void testServiceWithoutBackoff_crashed_bindsNormally() throws Exception {
        mService = new TestRemoteService(mTestContext, mNonPccComponentName, mHandler);

        // First connection succeeds
        mService.scheduleBindAndWait();
        assertThat(mTestContext.mBindServiceCount).isEqualTo(1);

        // Simulate crash
        mService.binderDied();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Simulate manager creating a NEW instance to handle a new request
        if (mService != null) {
            mService.destroy();
        }
        mService = new TestRemoteService(mTestContext, mNonPccComponentName, mHandler);

        // Try to bind again immediately
        mTestContext.resetCounts();
        TestPendingRequest request = new TestPendingRequest(mService);
        mService.runRequestAndWait(request);

        // Should bind normally since backoff is disabled for this service
        assertThat(mTestContext.mBindServiceCount).isEqualTo(1);
        assertThat(request.mFailed).isFalse();
    }

    @Test
    public void testServiceWithBackoff_cooldownExpired_bindsNormally() throws Exception {
        mService = new TestRemoteService(mTestContext, mPccComponentName, mHandler);

        // First connection succeeds
        mService.scheduleBindAndWait();

        // Simulate crash
        mService.binderDied();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        mTestContext.resetCounts();

        long pastCrashTime = SystemClock.elapsedRealtime()
                - (AbstractRemoteService.STABILITY_COOLDOWN_MS + 10000L);
        AbstractRemoteService.setLastCrashTime(mPccComponentName, UserHandle.myUserId(),
                pastCrashTime);

        // Simulate manager creating a NEW instance to handle a new request
        if (mService != null) {
            mService.destroy();
        }
        mService = new TestRemoteService(mTestContext, mPccComponentName, mHandler);

        // Try to bind again (should succeed since cooldown expired)
        TestPendingRequest request = new TestPendingRequest(mService);
        mService.runRequestAndWait(request);

        assertThat(mTestContext.mBindServiceCount).isEqualTo(1);
        assertThat(request.mFailed).isFalse();
    }

    @Test
    public void testPermanentService_onBindingDied_unbindsAndAllowsRebind() throws Exception {
        mService = new TestRemoteService(mTestContext, mNonPccComponentName, mHandler);

        // First connection succeeds
        mService.scheduleBindAndWait();
        assertThat(mTestContext.mBindServiceCount).isEqualTo(1);
        assertThat(mService.isBound()).isTrue();
        assertThat(mTestContext.mLastConnection).isNotNull();

        // Simulate onBindingDied
        mTestContext.resetCounts();
        mTestContext.mLastConnection.onBindingDied(mNonPccComponentName);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Should trigger unbindService to clear dead AMS connection record
        assertThat(mTestContext.mUnbindServiceCalled).isTrue();

        // Subsequent request should be able to cleanly trigger bindService
        mTestContext.resetCounts();
        TestPendingRequest request = new TestPendingRequest(mService);
        mService.runRequestAndWait(request);

        assertThat(mTestContext.mBindServiceCount).isEqualTo(1);
        assertThat(request.mFailed).isFalse();
    }

    @Test
    public void testPermanentService_binderDied_allowsAutomaticReconnect() throws Exception {
        mService = new TestRemoteService(mTestContext, mNonPccComponentName, mHandler,
                service -> {});

        // First connection succeeds
        mService.scheduleBindAndWait();
        assertThat(mService.isBound()).isTrue();
        assertThat(mTestContext.mLastConnection).isNotNull();

        // Simulate process crash (binderDied) without unbind
        mService.binderDied();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Service should remain bound (waiting for AMS auto-restart)
        assertThat(mService.isBound()).isFalse(); // mService is null

        // Simulate AMS delivering onServiceConnected for the restarted process
        mTestContext.mLastConnection.onServiceConnected(
                mNonPccComponentName, new Binder());
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Should successfully accept the connection (isBound is true)
        assertThat(mService.isBound()).isTrue();
    }

    @Test
    public void testPermanentService_staleOnConnectedAfterUnbind_clearsConnecting()
            throws Exception {
        mService = new TestRemoteService(mTestContext, mNonPccComponentName, mHandler);

        // First connection succeeds
        mService.scheduleBindAndWait();
        ServiceConnection firstConnection = mTestContext.mLastConnection;
        assertThat(firstConnection).isNotNull();

        // Simulate onBindingDied which triggers unbindService
        mTestContext.resetCounts();
        firstConnection.onBindingDied(mNonPccComponentName);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertThat(mTestContext.mUnbindServiceCalled).isTrue();

        // Simulate stale onServiceConnected arriving on the old connection after unbind
        firstConnection.onServiceConnected(mNonPccComponentName, new Binder());
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // mConnecting must be false so subsequent client requests can cleanly bind
        mTestContext.resetCounts();
        TestPendingRequest request = new TestPendingRequest(mService);
        mService.runRequestAndWait(request);

        assertThat(mTestContext.mBindServiceCount).isEqualTo(1);
        assertThat(request.mFailed).isFalse();
    }

    @Test
    public void testPermanentService_destroyWhenBoundWithoutService_unbindsServiceConnection()
            throws Exception {
        mService = new TestRemoteService(mTestContext, mNonPccComponentName, mHandler);

        // Bind initially
        mService.scheduleBindAndWait();
        assertThat(mTestContext.mLastConnection).isNotNull();

        // Simulate binder died (mService becomes null, but mBound remains true)
        mTestContext.resetCounts();
        mService.binderDied();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertThat(mService.isBound()).isFalse();

        // Destroy the service while mBound is true and mService is null
        mService.destroy();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Verify unbindService was called to purge connection from AMS
        assertThat(mTestContext.mUnbindServiceCalled).isTrue();
    }

    private static class TestContext extends ContextWrapper {
        private int mBindServiceCount = 0;
        private boolean mUnbindServiceCalled = false;
        private ServiceConnection mLastConnection;

        TestContext(Context base) {
            super(base);
        }

        void resetCounts() {
            mBindServiceCount = 0;
            mUnbindServiceCalled = false;
        }

        @Override
        public boolean bindServiceAsUser(Intent service, ServiceConnection conn, int flags,
                Handler handler, UserHandle user) {
            mBindServiceCount++;
            mLastConnection = conn;
            return super.bindServiceAsUser(service, conn, flags, handler, user);
        }

        @Override
        public void unbindService(ServiceConnection conn) {
            mUnbindServiceCalled = true;
            super.unbindService(conn);
        }
    }

    private static class TestRemoteService extends
            AbstractMultiplePendingRequestsRemoteService<TestRemoteService, IInterface> {

        private CountDownLatch mConnectedLatch =
                new CountDownLatch(1);

        TestRemoteService(Context context, ComponentName componentName, Handler handler) {
            this(context, componentName, handler, service -> {
                service.destroy();
            });
        }

        TestRemoteService(Context context, ComponentName componentName, Handler handler,
                AbstractRemoteService.VultureCallback<TestRemoteService> vultureCallback) {
            super(context, "android.intent.action.BIND_TEST_SERVICE", componentName,
                    UserHandle.myUserId(), vultureCallback, handler,
                    /* bindingFlags= */ 0, /* verbose= */ true, /* initialCapacity= */ 1);
        }

        void scheduleBindAndWait() throws InterruptedException {
            mConnectedLatch = new CountDownLatch(1);
            scheduleBind();
            mConnectedLatch.await(5, TimeUnit.SECONDS);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        }

        void runRequest(TestPendingRequest request) {
            scheduleRequest(request);
        }

        void runRequestAndWait(TestPendingRequest request) throws InterruptedException {
            mConnectedLatch = new CountDownLatch(1);
            scheduleRequest(request);
            mConnectedLatch.await(5, TimeUnit.SECONDS);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        }

        boolean isBound() {
            return getServiceInterface() != null;
        }

        @Override
        protected IInterface getServiceInterface(IBinder service) {
            mConnectedLatch.countDown();
            return new IInterface() {
                @Override
                public IBinder asBinder() {
                    return service;
                }
            };
        }

        @Override
        protected boolean shouldBackoffOnCrash() {
            return mComponentName.getClassName().contains("TestPccService");
        }

        @Override
        protected long getTimeoutIdleBindMillis() {
            return PERMANENT_BOUND_TIMEOUT_MS;
        }
    }

    private static class TestPendingRequest extends
            AbstractRemoteService.BasePendingRequest<TestRemoteService, IInterface> {
        boolean mFailed = false;

        TestPendingRequest(TestRemoteService service) {
            super(service);
        }

        @Override
        public void run() {
            // Success (should not be called if bind fails)
        }

        @Override
        protected void onFailed() {
            mFailed = true;
        }
    }

    public static final class TestPccService extends Service {
        @Nullable
        @Override
        public IBinder onBind(@Nullable Intent intent) {
            return new BinderInterface().asBinder();
        }
    }

    public static final class TestNonPccService extends Service {
        @Nullable
        @Override
        public IBinder onBind(@Nullable Intent intent) {
            return new BinderInterface().asBinder();
        }
    }

    private static class BinderInterface extends android.os.Binder implements IInterface {
        @Override
        public IBinder asBinder() {
            return this;
        }
    }
}
