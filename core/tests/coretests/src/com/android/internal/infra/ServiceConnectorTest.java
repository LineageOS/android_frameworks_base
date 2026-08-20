/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static java.util.Objects.requireNonNull;

import android.annotation.Nullable;
import android.app.Service;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.UserHandle;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.frameworks.coretests.aidl.ITestServiceConnectorService;
import com.android.internal.infra.ServiceConnectorTest.CapturingServiceLifecycleCallbacks.ServiceLifeCycleEvent;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Unit tests for {@link ServiceConnector}
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class ServiceConnectorTest {

    private static final int TIMEOUT_SECONDS = 5;

    // The default initial restart delay applied by ActivityManagerService (ActiveServices.java)
    // when a bound service crashes. Calculated from
    // ActivityManagerConstants.SERVICE_RESTART_DURATION.
    private static final long AMS_INITIAL_RESTART_DELAY_MS = 1000;

    // Minimum time we expect the auto-reconnect to take when backoff is enabled.
    // We allow a small margin (200ms) below the 1s AMS_INITIAL_RESTART_DELAY_MS for timing
    // fluctuations.
    private static final long MIN_RECONNECT_TIME_WITH_BACKOFF_MS = 800;

    // Test-specific bound service crash restart duration (overriding the 30m default to 2s).
    private static final long TEST_BOUND_SERVICE_CRASH_RESTART_DURATION_MS = 2000;

    // Minimum time we expect the 2nd auto-reconnect to take when 2nd backoff is enabled (2s).
    // We allow a small margin (200ms) below 2s for timing fluctuations.
    private static final long MIN_RECONNECT_TIME_WITH_2ND_BACKOFF_MS = 1800;

    private final CapturingServiceLifecycleCallbacks mCapturingServiceLifecycleCallbacks =
            new CapturingServiceLifecycleCallbacks();
    private ServiceConnector<ITestServiceConnectorService> mServiceConnector;

    @Before
    public void setup() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        Intent testServiceConnectorServiceIntent = new Intent(TestService.ACTION_TEST_SERVICE);
        testServiceConnectorServiceIntent.setPackage(context.getPackageName());

        ServiceConnector.Impl<ITestServiceConnectorService> serviceConnector =
                new ServiceConnector.Impl<ITestServiceConnectorService>(
                        context,
                        testServiceConnectorServiceIntent,
                        /* bindingFlags= */ 0,
                        UserHandle.myUserId(),
                        ITestServiceConnectorService.Stub::asInterface);
        serviceConnector.setServiceLifecycleCallbacks(mCapturingServiceLifecycleCallbacks);
        mServiceConnector = serviceConnector;

        setCrashRestartDuration(TEST_BOUND_SERVICE_CRASH_RESTART_DURATION_MS);
    }

    @After
    public void tearDown() throws Exception {
        resetCrashRestartDuration();
    }

    private void setCrashRestartDuration(long durationMs) throws Exception {
        executeShellCommand("device_config put activity_manager service_crash_restart_duration "
                + durationMs);
    }

    private void resetCrashRestartDuration() throws Exception {
        executeShellCommand("device_config delete activity_manager service_crash_restart_duration");
    }

    private void executeShellCommand(String cmd) throws Exception {
        ParcelFileDescriptor pfd = InstrumentationRegistry.getInstrumentation()
                .getUiAutomation().executeShellCommand(cmd);
        try (FileInputStream fis = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            byte[] buf = new byte[1024];
            while (fis.read(buf) != -1) {
                // do nothing
            }
        }
    }

    @Test
    public void connect_invokesLifecycleCallbacks() throws Exception {
        connectAndWaitForDone();

        assertThat(mCapturingServiceLifecycleCallbacks.getCapturedLifecycleEvents())
                .containsExactly(ServiceLifeCycleEvent.ON_CONNECTED)
                .inOrder();
    }

    @Test
    public void connect_alreadyConnected_invokesLifecycleCallbacksOnce() throws Exception {
        connectAndWaitForDone();
        connectAndWaitForDone();

        assertThat(mCapturingServiceLifecycleCallbacks.getCapturedLifecycleEvents())
                .containsExactly(ServiceLifeCycleEvent.ON_CONNECTED)
                .inOrder();
    }

    @Test
    public void unbind_neverConnected_noLifecycleCallbacks() {
        unbindAndWaitForDone();

        assertThat(mCapturingServiceLifecycleCallbacks.getCapturedLifecycleEvents())
                .isEmpty();
    }

    @Test
    public void unbind_whileConnected_invokesLifecycleCallbacks() throws Exception {
        connectAndWaitForDone();
        unbindAndWaitForDone();

        assertThat(mCapturingServiceLifecycleCallbacks.getCapturedLifecycleEvents())
                .containsExactly(
                        ServiceLifeCycleEvent.ON_CONNECTED,
                        ServiceLifeCycleEvent.ON_DISCONNECTED)
                .inOrder();
    }


    @Test
    public void unbind_alreadyUnbound_invokesLifecycleCallbacks() throws Exception {
        connectAndWaitForDone();
        unbindAndWaitForDone();
        unbindAndWaitForDone();

        assertThat(mCapturingServiceLifecycleCallbacks.getCapturedLifecycleEvents())
                .containsExactly(
                        ServiceLifeCycleEvent.ON_CONNECTED,
                        ServiceLifeCycleEvent.ON_DISCONNECTED)
                .inOrder();
    }

    @Test
    public void binds_connectsAndUnbindsMultipleTimes_invokesLifecycleCallbacks() throws Exception {
        connectAndWaitForDone();
        unbindAndWaitForDone();
        connectAndWaitForDone();
        unbindAndWaitForDone();
        connectAndWaitForDone();

        assertThat(mCapturingServiceLifecycleCallbacks.getCapturedLifecycleEvents())
                .containsExactly(
                        ServiceLifeCycleEvent.ON_CONNECTED,
                        ServiceLifeCycleEvent.ON_DISCONNECTED,
                        ServiceLifeCycleEvent.ON_CONNECTED,
                        ServiceLifeCycleEvent.ON_DISCONNECTED,
                        ServiceLifeCycleEvent.ON_CONNECTED)
                .inOrder();
    }

    @Test
    public void processCrashes_whileConnected_invokesLifecycleCallbacks() throws Exception {
        connectAndWaitForDone();
        waitForDone(mServiceConnector.post(service -> service.crashProcess()));

        // Wait for binder death callback
        assertThat(mCapturingServiceLifecycleCallbacks.waitForBinderDied(TIMEOUT_SECONDS,
                TimeUnit.SECONDS)).isTrue();

        assertThat(mCapturingServiceLifecycleCallbacks.getCapturedLifecycleEvents())
                .containsExactly(
                        ServiceLifeCycleEvent.ON_CONNECTED,
                        ServiceLifeCycleEvent.ON_BINDER_DIED)
                .inOrder();
    }

    private ServiceConnector.Impl<ITestServiceConnectorService> createTestServiceConnector(
            Context context, Intent intent, boolean deferUnbind) {
        return new ServiceConnector.Impl<ITestServiceConnectorService>(
                context, intent, /* bindingFlags= */ 0, UserHandle.myUserId(),
                ITestServiceConnectorService.Stub::asInterface) {
            @Override
            protected boolean shouldDeferUnbindOnCrash() {
                return deferUnbind;
            }
        };
    }

    @Test
    public void processCrashes_deferUnbindEnabled_doesNotUnbind() throws Exception {
        Context baseContext = InstrumentationRegistry.getInstrumentation().getContext();
        TestContext testContext = new TestContext(baseContext);

        Intent testServiceConnectorServiceIntent = new Intent(TestService.ACTION_TEST_SERVICE);
        testServiceConnectorServiceIntent.setPackage(baseContext.getPackageName());

        ServiceConnector.Impl<ITestServiceConnectorService> serviceConnector =
                createTestServiceConnector(testContext, testServiceConnectorServiceIntent, true);

        ReconnectTrackingCallbacks callbacks = new ReconnectTrackingCallbacks(1);
        serviceConnector.setServiceLifecycleCallbacks(callbacks);

        waitForDone(serviceConnector.connect());
        try {
            waitForDone(serviceConnector.post(service -> service.crashProcess()));
        } catch (Exception e) {
            // expected
        }

        // Wait for binder death processing
        assertThat(callbacks.waitForBinderDied(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        // Sync main thread looper to ensure unbindJobThread (if any) has run
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        assertThat(testContext.mUnbindServiceCalled).isFalse();
    }

    @Test
    public void processCrashes_deferUnbindDisabled_unbinds() throws Exception {
        Context baseContext = InstrumentationRegistry.getInstrumentation().getContext();
        TestContext testContext = new TestContext(baseContext);

        Intent testServiceConnectorServiceIntent = new Intent(TestService.ACTION_TEST_SERVICE);
        testServiceConnectorServiceIntent.setPackage(baseContext.getPackageName());

        ServiceConnector.Impl<ITestServiceConnectorService> serviceConnector =
                createTestServiceConnector(testContext, testServiceConnectorServiceIntent, false);

        ReconnectTrackingCallbacks callbacks = new ReconnectTrackingCallbacks(1);
        serviceConnector.setServiceLifecycleCallbacks(callbacks);

        waitForDone(serviceConnector.connect());
        try {
            waitForDone(serviceConnector.post(service -> service.crashProcess()));
        } catch (Exception e) {
            // expected
        }

        // Wait for binder death processing
        assertThat(callbacks.waitForBinderDied(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        // Sync main thread looper
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        assertThat(testContext.mUnbindServiceCalled).isTrue();
    }

    @Test
    public void processCrashes_deferUnbindDisabled_reconnectsImmediately() throws Exception {
        Context baseContext = InstrumentationRegistry.getInstrumentation().getContext();
        TestContext testContext = new TestContext(baseContext);

        Intent testServiceConnectorServiceIntent = new Intent(TestService.ACTION_TEST_SERVICE);
        testServiceConnectorServiceIntent.setPackage(baseContext.getPackageName());

        ServiceConnector.Impl<ITestServiceConnectorService> serviceConnector =
                createTestServiceConnector(testContext, testServiceConnectorServiceIntent, false);

        ReconnectTrackingCallbacks callbacks = new ReconnectTrackingCallbacks(1);
        serviceConnector.setServiceLifecycleCallbacks(callbacks);

        // Connect first time
        serviceConnector.connect();
        assertThat(callbacks.waitForConnect(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

        // Crash the service
        callbacks.reset(1);
        try {
            waitForDone(serviceConnector.post(service -> service.crashProcess()));
        } catch (Exception e) {
            // expected
        }

        // Wait for binder died to ensure unbind has occurred
        assertThat(callbacks.waitForBinderDied(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        // Sync main thread looper to ensure unbind is completed
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Reconnect immediately
        serviceConnector.connect();

        assertThat(callbacks.waitForConnect(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

        // Verify bindService was called twice (once for first connect, once for reconnect)
        assertThat(testContext.mBindServiceCount).isEqualTo(2);
    }

    @Test
    public void processCrashes_deferUnbindEnabled_reconnectsWithDelay() throws Exception {
        Context baseContext = InstrumentationRegistry.getInstrumentation().getContext();
        TestContext testContext = new TestContext(baseContext);

        Intent testServiceConnectorServiceIntent = new Intent(TestService.ACTION_TEST_SERVICE);
        testServiceConnectorServiceIntent.setPackage(baseContext.getPackageName());

        ServiceConnector.Impl<ITestServiceConnectorService> serviceConnector =
                createTestServiceConnector(testContext, testServiceConnectorServiceIntent, true);

        ReconnectTrackingCallbacks callbacks = new ReconnectTrackingCallbacks(1);
        serviceConnector.setServiceLifecycleCallbacks(callbacks);

        // Connect first time
        serviceConnector.connect();
        assertThat(callbacks.waitForConnect(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

        // 1st Crash
        callbacks.reset(1);
        try {
            waitForDone(serviceConnector.post(service -> service.crashProcess()));
        } catch (Exception e) {
            // expected
        }

        // Wait for 1st auto-reconnect (should take at least 1s due to AMS backoff)
        long startTime = System.currentTimeMillis();
        assertThat(callbacks.waitForConnect(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        long elapsedTime = System.currentTimeMillis() - startTime;

        // Verify 1st reconnect took at least 800ms
        assertThat(elapsedTime).isAtLeast(MIN_RECONNECT_TIME_WITH_BACKOFF_MS);

        // 2nd Crash (immediately after 1st reconnect)
        callbacks.reset(1);
        try {
            waitForDone(serviceConnector.post(service -> service.crashProcess()));
        } catch (Exception e) {
            // expected
        }

        // Wait for 2nd auto-reconnect (should take at least 2s due to 2nd crash backoff)
        startTime = System.currentTimeMillis();
        // Use 8 seconds timeout as 2s backoff + spawn can be up to 4.5s
        assertThat(callbacks.waitForConnect(8, TimeUnit.SECONDS)).isTrue();
        elapsedTime = System.currentTimeMillis() - startTime;

        // Verify 2nd reconnect took at least 1800ms
        assertThat(elapsedTime).isAtLeast(MIN_RECONNECT_TIME_WITH_2ND_BACKOFF_MS);

        // Verify bindService was only called ONCE throughout
        assertThat(testContext.mBindServiceCount).isEqualTo(1);
    }

    private static class TestContext extends ContextWrapper {
        private final TestContext mParent;
        private boolean mUnbindServiceCalled = false;
        private int mBindServiceCount = 0;

        TestContext(Context base) {
            super(base);
            mParent = null;
        }

        TestContext(Context base, TestContext parent) {
            super(base);
            mParent = parent;
        }

        @Override
        public Context createContextAsUser(UserHandle user, int flags) {
            return new TestContext(super.createContextAsUser(user, flags), this);
        }

        @Override
        public boolean bindService(Intent service, int flags, Executor executor,
                ServiceConnection conn) {
            recordBind();
            return super.bindService(service, flags, executor, conn);
        }

        @Override
        public void unbindService(ServiceConnection conn) {
            recordUnbind();
            super.unbindService(conn);
        }

        private void recordBind() {
            mBindServiceCount++;
            if (mParent != null) {
                mParent.recordBind();
            }
        }

        private void recordUnbind() {
            mUnbindServiceCalled = true;
            if (mParent != null) {
                mParent.recordUnbind();
            }
        }
    }

    private void connectAndWaitForDone() {
        waitForDone(mServiceConnector.connect());
    }

    private void unbindAndWaitForDone() {
        mServiceConnector.unbind();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private static void waitForDone(AndroidFuture<?> androidFuture) {
        if (androidFuture.isDone()) {
            return;
        }

        try {
            androidFuture.get(10, TimeUnit.SECONDS);
        } catch (InterruptedException | TimeoutException ex) {
            throw new RuntimeException(ex);
        } catch (ExecutionException | CancellationException ex) {
            // Failed and canceled futures are completed
            return;
        }
    }

    public static final class CapturingServiceLifecycleCallbacks implements
            ServiceConnector.ServiceLifecycleCallbacks<ITestServiceConnectorService> {
        public enum ServiceLifeCycleEvent {
            ON_CONNECTED,
            ON_DISCONNECTED,
            ON_BINDER_DIED,
        }

        private final ArrayList<ServiceLifeCycleEvent> mCapturedLifecycleEventServices =
                new ArrayList<>();
        private final CountDownLatch mBinderDiedLatch = new CountDownLatch(1);

        public ArrayList<ServiceLifeCycleEvent> getCapturedLifecycleEvents() {
            return mCapturedLifecycleEventServices;
        }

        @Override
        public void onConnected(@NonNull ITestServiceConnectorService service) {
            requireNonNull(service);
            mCapturedLifecycleEventServices.add(ServiceLifeCycleEvent.ON_CONNECTED);
        }

        @Override
        public void onDisconnected(@NonNull ITestServiceConnectorService service) {
            requireNonNull(service);
            mCapturedLifecycleEventServices.add(ServiceLifeCycleEvent.ON_DISCONNECTED);
        }

        @Override
        public void onBinderDied() {
            mCapturedLifecycleEventServices.add(ServiceLifeCycleEvent.ON_BINDER_DIED);
            mBinderDiedLatch.countDown();
        }

        /** Wait for the binder to die */
        public boolean waitForBinderDied(long timeout, TimeUnit unit) throws InterruptedException {
            return mBinderDiedLatch.await(timeout, unit);
        }
    }

    /**
     * A test implementation of {@link ServiceConnector.ServiceLifecycleCallbacks} that tracks
     * connection and binder death lifecycle events using {@link CountDownLatch}es.
     *
     * <p>This helper class is designed to allow test methods to block and synchronize their
     * execution with asynchronous service lifecycle state changes (e.g., waiting for the service
     * to connect, disconnect, or for the binder to die).
     */
    private static class ReconnectTrackingCallbacks
            implements ServiceConnector.ServiceLifecycleCallbacks<ITestServiceConnectorService> {
        private CountDownLatch mConnectedLatch;
        private CountDownLatch mBinderDiedLatch;

        ReconnectTrackingCallbacks(int count) {
            mConnectedLatch = new CountDownLatch(count);
            mBinderDiedLatch = new CountDownLatch(1);
        }

        void reset(int count) {
            mConnectedLatch = new CountDownLatch(count);
            mBinderDiedLatch = new CountDownLatch(1);
        }

        @Override
        public void onConnected(@NonNull ITestServiceConnectorService service) {
            mConnectedLatch.countDown();
        }

        @Override
        public void onDisconnected(@NonNull ITestServiceConnectorService service) {}

        @Override
        public void onBinderDied() {
            mBinderDiedLatch.countDown();
        }

        public boolean waitForConnect(long timeout, TimeUnit unit) throws InterruptedException {
            return mConnectedLatch.await(timeout, unit);
        }

        public boolean waitForBinderDied(long timeout, TimeUnit unit) throws InterruptedException {
            return mBinderDiedLatch.await(timeout, unit);
        }
    }

    public static final class TestService extends Service {

        public static String ACTION_TEST_SERVICE = "android.intent.action.BIND_TEST_SERVICE";

        @Nullable
        @Override
        public IBinder onBind(@Nullable Intent intent) {
            if (intent == null) {
                return null;
            }

            if (!intent.getAction().equals(ACTION_TEST_SERVICE)) {
                return null;
            }

            return new TestServiceConnectorService().asBinder();
        }
    }

    private static final class TestServiceConnectorService extends
            ITestServiceConnectorService.Stub {
        @Override
        public void crashProcess() {
            Process.killProcess(Process.myPid());
        }
    }
}

