/*
 * Copyright (C) 2020 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerSaveState;
import android.os.Process;
import android.os.ResultReceiver;
import android.os.health.HealthStatsParceler;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.app.IBatteryStats;
import com.android.server.power.stats.BatteryStatsImpl;

import org.junit.After;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@RunWith(AndroidJUnit4.class)
public final class BatteryStatsServiceTest {

    private BatteryStatsService mBatteryStatsService;
    private HandlerThread mBgThread;

    @Before
    public void setUp() {
        final Context context = InstrumentationRegistry.getContext();
        mBgThread = new HandlerThread("bg thread");
        mBgThread.start();
        File systemDir = context.getCacheDir();
        Handler handler = new Handler(mBgThread.getLooper());
        mBatteryStatsService = new BatteryStatsService(context, systemDir);
        mBatteryStatsService.setRailsStatsCollectionEnabled(false);
        mBatteryStatsService.systemServicesReady();
    }

    @After
    public void tearDown() {
        mBatteryStatsService.shutdown();
        mBgThread.quitSafely();
    }

    @Test
    @Ignore("b/180015146")
    public void testAwaitCompletion() throws Exception {
        final CountDownLatch readyLatch = new CountDownLatch(2);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch testLatch = new CountDownLatch(1);
        final AtomicBoolean quiting = new AtomicBoolean(false);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final int uid = Process.myUid();
        final Thread noteThread = new Thread(() -> {
            final int maxIterations = 1000;
            final int eventCode = 12345;
            final String eventName = "placeholder";
            final BatteryStatsImpl stats = mBatteryStatsService.getActiveStatistics();

            readyLatch.countDown();
            try {
                startLatch.await();
            } catch (InterruptedException e) {
            }

            for (int i = 0; i < maxIterations && !quiting.get(); i++) {
                synchronized (stats) {
                    mBatteryStatsService.noteEvent(eventCode, eventName, uid);
                }
            }
            finished.set(true);
        });
        final Thread waitThread = new Thread(() -> {
            readyLatch.countDown();
            try {
                startLatch.await();
            } catch (InterruptedException e) {
            }

            do {
                mBatteryStatsService.takeUidSnapshot(uid);
            } while (!finished.get() && !quiting.get());

            if (!quiting.get()) {
                // do one more to ensure we've cleared the queue
                mBatteryStatsService.takeUidSnapshot(uid);
            }

            testLatch.countDown();
        });
        noteThread.start();
        waitThread.start();
        readyLatch.await();
        startLatch.countDown();

        try {
            assertTrue("Timed out in waiting for the completion of battery event handling",
                    testLatch.await(10 * 1000, TimeUnit.MILLISECONDS));
        } finally {
            quiting.set(true);
            noteThread.interrupt();
            noteThread.join(1000);
            waitThread.interrupt();
            waitThread.join(1000);
        }
    }

    @Test
    public void testSavingStatsdAtomPullTimestamp() {
        mBatteryStatsService.setLastBatteryUsageStatsBeforeResetAtomPullTimestamp(1234);
        assertThat(mBatteryStatsService.getLastBatteryUsageStatsBeforeResetAtomPullTimestamp())
                .isEqualTo(1234);
        mBatteryStatsService.setLastBatteryUsageStatsBeforeResetAtomPullTimestamp(5478);
        assertThat(mBatteryStatsService.getLastBatteryUsageStatsBeforeResetAtomPullTimestamp())
                .isEqualTo(5478);
    }

    private static class TestResultReceiver extends ResultReceiver {
        int mResultCode = -1;
        Bundle mResultData = null;
        private final CountDownLatch mLatch = new CountDownLatch(1);

        TestResultReceiver() {
            super(null);
        }

        @Override
        protected void onReceiveResult(int resultCode, Bundle resultData) {
            mResultCode = resultCode;
            mResultData = resultData;
            mLatch.countDown();
        }

        public boolean await(long timeoutMs) throws InterruptedException {
            return mLatch.await(timeoutMs, TimeUnit.MILLISECONDS);
        }
    }

    private static class PermissionTestContext extends ContextWrapper {
        private boolean mThrowSecurityException = false;
        private String mEnforcedPermission = null;

        PermissionTestContext(Context base) {
            super(base);
        }

        public void setThrowSecurityException(boolean throwSec) {
            mThrowSecurityException = throwSec;
        }

        public String getEnforcedPermission() {
            return mEnforcedPermission;
        }

        @Override
        public void enforceCallingPermission(String permission, String message) {
            mEnforcedPermission = permission;
            if (mThrowSecurityException) {
                throw new SecurityException("Lacking " + permission + " permission");
            }
        }
    }

    @Test
    public void testTakeUidSnapshot_callerUid_succeeds() {
        int myUid = Process.myUid();
        HealthStatsParceler parceler = mBatteryStatsService.takeUidSnapshot(myUid);
        assertNotNull(parceler);
    }

    @Test
    public void testTakeUidSnapshot_otherUid_withPermission_succeeds() {
        PermissionTestContext context = new PermissionTestContext(
                InstrumentationRegistry.getContext());
        context.setThrowSecurityException(false);

        File systemDir = InstrumentationRegistry.getContext().getCacheDir();
        BatteryStatsService service = new BatteryStatsService(context, systemDir);
        service.setRailsStatsCollectionEnabled(false);
        service.systemServicesReady();
        try {
            int otherUid = Process.myUid() + 1;
            HealthStatsParceler parceler = service.takeUidSnapshot(otherUid);
            assertNotNull(parceler);
            assertThat(context.getEnforcedPermission())
                    .isEqualTo(android.Manifest.permission.BATTERY_STATS);
        } finally {
            service.shutdown();
        }
    }

    @Test
    public void testTakeUidSnapshot_otherUid_withoutPermission_throwsSecurityException() {
        PermissionTestContext context = new PermissionTestContext(
                InstrumentationRegistry.getContext());
        context.setThrowSecurityException(true);

        File systemDir = InstrumentationRegistry.getContext().getCacheDir();
        BatteryStatsService service = new BatteryStatsService(context, systemDir);
        service.setRailsStatsCollectionEnabled(false);
        service.systemServicesReady();
        try {
            int otherUid = Process.myUid() + 1;
            service.takeUidSnapshot(otherUid);
            fail("Expected SecurityException");
        } catch (SecurityException e) {
            // expected
        } finally {
            service.shutdown();
        }
    }

    @Test
    public void testTakeUidSnapshots_nullUids_throwsIllegalArgumentException() {
        try {
            mBatteryStatsService.takeUidSnapshots(null);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertThat(e.getMessage()).contains("requestUids cannot be null");
        }
    }

    @Test
    public void testTakeUidSnapshots_onlyCallerUid_succeeds() {
        int myUid = Process.myUid();
        HealthStatsParceler[] parcelers = mBatteryStatsService.takeUidSnapshots(new int[]{myUid});
        assertNotNull(parcelers);
        assertThat(parcelers.length).isEqualTo(1);
        assertNotNull(parcelers[0]);
    }

    @Test
    public void testTakeUidSnapshots_otherUid_withPermission_succeeds() {
        PermissionTestContext context = new PermissionTestContext(
                InstrumentationRegistry.getContext());
        context.setThrowSecurityException(false);

        File systemDir = InstrumentationRegistry.getContext().getCacheDir();
        BatteryStatsService service = new BatteryStatsService(context, systemDir);
        service.setRailsStatsCollectionEnabled(false);
        service.systemServicesReady();
        try {
            int otherUid = Process.myUid() + 1;
            HealthStatsParceler[] parcelers = service.takeUidSnapshots(new int[]{otherUid});
            assertNotNull(parcelers);
            assertThat(parcelers.length).isEqualTo(1);
            assertNotNull(parcelers[0]);
            assertThat(context.getEnforcedPermission())
                    .isEqualTo(android.Manifest.permission.BATTERY_STATS);
        } finally {
            service.shutdown();
        }
    }

    @Test
    public void testTakeUidSnapshots_otherUid_withoutPermission_throwsSecurityException() {
        PermissionTestContext context = new PermissionTestContext(
                InstrumentationRegistry.getContext());
        context.setThrowSecurityException(true);

        File systemDir = InstrumentationRegistry.getContext().getCacheDir();
        BatteryStatsService service = new BatteryStatsService(context, systemDir);
        service.setRailsStatsCollectionEnabled(false);
        service.systemServicesReady();
        try {
            int otherUid = Process.myUid() + 1;
            service.takeUidSnapshots(new int[]{otherUid});
            fail("Expected SecurityException");
        } catch (SecurityException e) {
            // expected
        } finally {
            service.shutdown();
        }
    }

    @Test
    public void testTakeUidSnapshotsAsync_nullReceiver_returnsImmediately() {
        mBatteryStatsService.takeUidSnapshotsAsync(new int[]{Process.myUid()}, null);
    }

    @Test
    public void testTakeUidSnapshotsAsync_nullUids_sendsRuntimeException() throws Exception {
        TestResultReceiver receiver = new TestResultReceiver();
        mBatteryStatsService.takeUidSnapshotsAsync(null, receiver);
        receiver.await(1000);
        assertThat(receiver.mResultCode).isEqualTo(IBatteryStats.RESULT_RUNTIME_EXCEPTION);
        assertNotNull(receiver.mResultData);
        assertThat(receiver.mResultData.getString(IBatteryStats.KEY_EXCEPTION_MESSAGE))
                .contains("requestUids cannot be null");
    }

    @Test
    public void testTakeUidSnapshotsAsync_onlyCallerUid_succeeds() throws Exception {
        TestResultReceiver receiver = new TestResultReceiver();
        mBatteryStatsService.takeUidSnapshotsAsync(new int[]{Process.myUid()}, receiver);
        assertTrue(receiver.await(5000));
        assertThat(receiver.mResultCode).isEqualTo(IBatteryStats.RESULT_OK);
        assertNotNull(receiver.mResultData);
        HealthStatsParceler[] parcelers = receiver.mResultData.getParcelableArray(
                IBatteryStats.KEY_UID_SNAPSHOTS, HealthStatsParceler.class);
        assertNotNull(parcelers);
        assertThat(parcelers.length).isEqualTo(1);
        assertNotNull(parcelers[0]);
    }

    @Test
    public void testTakeUidSnapshotsAsync_otherUid_withPermission_succeeds() throws Exception {
        PermissionTestContext context = new PermissionTestContext(
                InstrumentationRegistry.getContext());
        context.setThrowSecurityException(false);

        File systemDir = InstrumentationRegistry.getContext().getCacheDir();
        BatteryStatsService service = new BatteryStatsService(context, systemDir);
        service.setRailsStatsCollectionEnabled(false);
        service.systemServicesReady();
        try {
            TestResultReceiver receiver = new TestResultReceiver();
            int otherUid = Process.myUid() + 1;
            service.takeUidSnapshotsAsync(new int[]{otherUid}, receiver);
            assertTrue(receiver.await(5000));
            assertThat(receiver.mResultCode).isEqualTo(IBatteryStats.RESULT_OK);
            assertNotNull(receiver.mResultData);
            HealthStatsParceler[] parcelers = receiver.mResultData.getParcelableArray(
                    IBatteryStats.KEY_UID_SNAPSHOTS, HealthStatsParceler.class);
            assertNotNull(parcelers);
            assertThat(parcelers.length).isEqualTo(1);
            assertNotNull(parcelers[0]);
            assertThat(context.getEnforcedPermission())
                    .isEqualTo(android.Manifest.permission.BATTERY_STATS);
        } finally {
            service.shutdown();
        }
    }

    @Test
    public void testTakeUidSnapshotsAsync_otherUid_withoutPermission_sendsSecurityException()
            throws Exception {
        PermissionTestContext context = new PermissionTestContext(
                InstrumentationRegistry.getContext());
        context.setThrowSecurityException(true);

        File systemDir = InstrumentationRegistry.getContext().getCacheDir();
        BatteryStatsService service = new BatteryStatsService(context, systemDir);
        service.setRailsStatsCollectionEnabled(false);
        service.systemServicesReady();
        try {
            TestResultReceiver receiver = new TestResultReceiver();
            int otherUid = Process.myUid() + 1;
            service.takeUidSnapshotsAsync(new int[]{otherUid}, receiver);
            assertTrue(receiver.await(5000));
            assertThat(receiver.mResultCode).isEqualTo(IBatteryStats.RESULT_SECURITY_EXCEPTION);
            assertNotNull(receiver.mResultData);
            assertThat(receiver.mResultData.getString(IBatteryStats.KEY_EXCEPTION_MESSAGE))
                    .contains("Lacking android.permission.BATTERY_STATS permission");
        } finally {
            service.shutdown();
        }
    }

    @Test
    public void testProxy_onLowPowerModeChanged() {
        BatteryStatsService.BatteryStatsServiceProxy mockProxy =
                mock(BatteryStatsService.BatteryStatsServiceProxy.class);
        mBatteryStatsService.mProxy = mockProxy;

        PowerSaveState state = new PowerSaveState.Builder().setBatterySaverEnabled(true).build();
        mBatteryStatsService.onLowPowerModeChanged(state);

        verify(mockProxy).onLowPowerModeChanged(state);
    }

    @Test
    public void testProxy_scheduleWriteToDisk() {
        BatteryStatsService.BatteryStatsServiceProxy mockProxy =
                mock(BatteryStatsService.BatteryStatsServiceProxy.class);
        mBatteryStatsService.mProxy = mockProxy;

        mBatteryStatsService.scheduleWriteToDisk();

        verify(mockProxy).scheduleWriteToDisk();
    }

    @Test
    public void testProxy_removeUid() {
        BatteryStatsService.BatteryStatsServiceProxy mockProxy =
                mock(BatteryStatsService.BatteryStatsServiceProxy.class);
        mBatteryStatsService.mProxy = mockProxy;

        mBatteryStatsService.removeUid(12345);

        verify(mockProxy).removeUid(12345);
    }

    @Test
    public void testProxy_onCleanupUser() {
        BatteryStatsService.BatteryStatsServiceProxy mockProxy =
                mock(BatteryStatsService.BatteryStatsServiceProxy.class);
        mBatteryStatsService.mProxy = mockProxy;

        mBatteryStatsService.onCleanupUser(10);

        verify(mockProxy).onCleanupUser(10);
    }

    @Test
    public void testProxy_onUserRemoved() {
        BatteryStatsService.BatteryStatsServiceProxy mockProxy =
                mock(BatteryStatsService.BatteryStatsServiceProxy.class);
        mBatteryStatsService.mProxy = mockProxy;

        mBatteryStatsService.onUserRemoved(10);

        verify(mockProxy).onUserRemoved(10);
    }

    @Test
    public void testProxy_updateBatteryStatsOnActivityUsage() {
        BatteryStatsService.BatteryStatsServiceProxy mockProxy =
                mock(BatteryStatsService.BatteryStatsServiceProxy.class);
        mBatteryStatsService.mProxy = mockProxy;

        mBatteryStatsService.updateBatteryStatsOnActivityUsage(
                "com.example.app", "MainActivity", 12345, 0, true);

        verify(mockProxy).updateBatteryStatsOnActivityUsage(12345, true);
    }
}
