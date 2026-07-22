/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static com.android.internal.util.FrameworkStatsLog.PROCESS_START_TIME__HOSTING_ZYGOTE_VARIANT__HOSTING_ZYGOTE_VARIANT_LEGACY;
import static com.android.internal.util.FrameworkStatsLog.PROCESS_START_TIME__HOSTING_ZYGOTE_VARIANT__HOSTING_ZYGOTE_VARIANT_NATIVE;
import static com.android.server.am.Flags.FLAG_GET_PACKAGE_NAMES_FOR_PID_API;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.ProcessMemoryState;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.os.Process;
import android.os.SystemClock;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.LocalServices;
import com.android.server.am.psc.PlatformCompatCache;
import com.android.server.am.psc.ProcessStateController;
import com.android.server.compat.PlatformCompat;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Arrays;
import java.util.List;

/**
 * Test class for {@link ActivityManagerInternal}.
 *
 * Build/Install/Run:
 *  atest FrameworksMockingServicesTests:ActivityManagerInternalTest
 */
@Presubmit
@SmallTest
public class ActivityManagerInternalTest {
    private static final int TEST_UID1 = 111;
    private static final int TEST_UID2 = 112;

    private static final long TEST_PROC_STATE_SEQ1 = 1111;
    private static final long TEST_PROC_STATE_SEQ2 = 1112;

    private static final int TEST_PID = 1234;
    private static final String TEST_PKG1 = "com.test.app1";
    private static final String TEST_PKG2 = "com.test.app2";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule(
            SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    @Rule public final ApplicationExitInfoTest.ServiceThreadRule
            mServiceThreadRule = new ApplicationExitInfoTest.ServiceThreadRule();

    @Mock private ActivityManagerService.Injector mMockInjector;

    @Mock
    private ProcessRecord mProc;

    @Mock
    private ProcessStateController mPscMock;

    private ActivityManagerService mAms;
    private ActivityManagerService.LocalService mAmi;

    @Before
    public void setUp() {
        PlatformCompatCache.resetForTesting();
        MockitoAnnotations.initMocks(this);

        doReturn(InstrumentationRegistry.getInstrumentation().getContext()).when(mMockInjector)
                .getContext();
        doReturn(mServiceThreadRule.getThread().getThreadHandler()).when(mMockInjector)
                .getUiHandler(any());
        final ProcessList dummyList = new ProcessList();
        doReturn(dummyList).when(mMockInjector).getProcessList(any());
        doReturn(mock(PlatformCompat.class)).when(mMockInjector).getPlatformCompat();
        mAms = new ActivityManagerService(mMockInjector, mServiceThreadRule.getThread());
        mAms.mProcessStateController = mPscMock;
        mAmi = mAms.new LocalService();

        // Mock PackageManagerInternal and register it in LocalServices
        PackageManagerInternal pm = mock(PackageManagerInternal.class);
        doReturn(new android.content.ComponentName("android", "android"))
                .when(pm).getSystemUiServiceComponent();
        LocalServices.addService(PackageManagerInternal.class, pm);

        // Mock ActivityTaskManagerService to delegate relevant methods to real implementation
        // so they can look up PackageManagerInternal from LocalServices
        ActivityTaskManagerService atm = mock(ActivityTaskManagerService.class, invocation -> {
            String methodName = invocation.getMethod().getName();
            if (methodName.equals("getSysUiServiceComponentLocked")
                    || methodName.equals("getPackageManagerInternalLocked")) {
                return invocation.callRealMethod();
            }
            return org.mockito.Answers.RETURNS_DEFAULTS.answer(invocation);
        });
        mAms.mActivityTaskManager = atm;
    }

    @After
    public void tearDown() {
        PlatformCompatCache.resetForTesting();
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
    }

    @Test
    public void testNotifyNetworkPolicyRulesUpdated() throws Exception {
        // Check there is no crash when there are no active uid records.
        mAmi.notifyNetworkPolicyRulesUpdated(TEST_UID1, TEST_PROC_STATE_SEQ1);

        // Notify that network policy rules are updated for TEST_UID1 and verify that
        // UidRecord.lastNetworkUpdateProcStateSeq is updated and any blocked threads are notified.
        verifyNetworkUpdatedProcStateSeq(
                TEST_PROC_STATE_SEQ2, // curProcStateSeq
                TEST_PROC_STATE_SEQ1, // lastNetworkUpdateProcStateSeq
                TEST_PROC_STATE_SEQ2, // procStateSeq to notify
                true); // expectNotify

        // Notify that network policy rules are updated for TEST_UID1 with already handled
        // procStateSeq and verify that there is no notify call.
        verifyNetworkUpdatedProcStateSeq(
                TEST_PROC_STATE_SEQ1, // curProcStateSeq
                TEST_PROC_STATE_SEQ1, // lastNetworkUpdateProcStateSeq
                TEST_PROC_STATE_SEQ1, // procStateSeq to notify
                false); // expectNotify
    }

    @Test
    @EnableFlags(FLAG_GET_PACKAGE_NAMES_FOR_PID_API)
    public void testGetPackageNamesForPid() {
        String[] expected = new String[]{TEST_PKG1, TEST_PKG2};
        doReturn(expected).when(mProc).getProcessPackageNames();
        mAms.mPidsSelfLocked.doAddInternal(TEST_PID, mProc);

        String[] resultFound = mAmi.getPackageNamesForPid(TEST_PID, mProc.uid);
        Arrays.sort(resultFound);
        assertArrayEquals("Should return correct package names", expected, resultFound);

        mAms.mPidsSelfLocked.doRemoveInternal(TEST_PID, mProc);

        String[] resultAfterRemove = mAmi.getPackageNamesForPid(TEST_PID, mProc.uid);
        assertEquals("Should return empty array after removal", 0, resultAfterRemove.length);
    }

    @Test
    @EnableFlags(FLAG_GET_PACKAGE_NAMES_FOR_PID_API)
    public void testGetPackageNamesForPid_differentUid_returnsEmptyArray() {
        String[] expected = new String[]{TEST_PKG1, TEST_PKG2};
        doReturn(expected).when(mProc).getProcessPackageNames();
        mAms.mPidsSelfLocked.doAddInternal(TEST_PID, mProc);

        String[] resultFound = mAmi.getPackageNamesForPid(TEST_PID, 1234);
        assertEquals(0, resultFound.length);
    }

    @Test
    public void testIsDeviceDpc_validUid() {
        final int deviceOwnerUid = 10001;
        final int otherUid = 10003;
        mAmi.setDeviceDpcUid(deviceOwnerUid);

        assertTrue("Device owner should be recognized as device DPC",
                mAmi.isDeviceDpc(deviceOwnerUid));
        assertFalse("Other UID should not be recognized as device DPC",
                mAmi.isDeviceDpc(otherUid));
    }

    @Test
    public void testIsDeviceDpc_invalidUid() {
        mAmi.setDeviceDpcUid(Process.INVALID_UID);

        assertFalse("INVALID_UID should not be recognized as device DPC",
                mAmi.isDeviceDpc(Process.INVALID_UID));
    }

    @Test
    public void testIsDeviceDpc_noUidSetReturnsFalse() {
        final int otherUid = 10003;

        assertFalse("INVALID_UID should not be recognized as device DPC",
                mAmi.isDeviceDpc(Process.INVALID_UID));
        assertFalse("Other UID should not be recognized as device DPC",
                mAmi.isDeviceDpc(otherUid));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void setIsToastActive_active() {
        mAms.mPidsSelfLocked.doAddInternal(TEST_PID, mProc);
        mAmi.setIsToastActive(TEST_PID, true);
        verify(mPscMock).setIsToastActive(mProc, true);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void setIsToastActive_inactive() {
        mAms.mPidsSelfLocked.doAddInternal(TEST_PID, mProc);
        mAmi.setIsToastActive(TEST_PID, false);
        verify(mPscMock).setIsToastActive(mProc, false);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void setIsToastActive_unknownPid() {
        // mPidsSelfLocked should not contain TEST_PID by default.
        mAmi.setIsToastActive(TEST_PID, true);
        mAmi.setIsToastActive(TEST_PID, false);
        verify(mPscMock, never()).setIsToastActive(any(), anyBoolean());
    }

    private void verifyNetworkUpdatedProcStateSeq(long curProcStateSeq,
            long lastNetworkUpdatedProcStateSeq, long expectedProcStateSeq, boolean expectNotify)
            throws Exception {
        final UidRecord record1 = addActiveUidRecord(TEST_UID1, curProcStateSeq,
                lastNetworkUpdatedProcStateSeq);
        final UidRecord record2 = addActiveUidRecord(TEST_UID2, curProcStateSeq,
                lastNetworkUpdatedProcStateSeq);

        final CustomThread thread1 = new CustomThread(record1.networkStateLock);
        thread1.startAndWait("Unexpected state for " + record1);
        final CustomThread thread2 = new CustomThread(record2.networkStateLock);
        thread2.startAndWait("Unexpected state for " + record2);

        mAmi.notifyNetworkPolicyRulesUpdated(TEST_UID1, expectedProcStateSeq);
        assertEquals(record1 + " should be updated",
                expectedProcStateSeq, record1.lastNetworkUpdatedProcStateSeq);
        assertEquals(record2 + " should not be updated",
                lastNetworkUpdatedProcStateSeq, record2.lastNetworkUpdatedProcStateSeq);

        if (expectNotify) {
            thread1.assertTerminated("Unexpected state for " + record1);
            assertTrue("Threads waiting for network should be notified: " + record1,
                    thread1.mNotified);
        } else {
            thread1.assertWaiting("Unexpected state for " + record1);
            thread1.interrupt();
        }
        thread2.assertWaiting("Unexpected state for " + record2);
        thread2.interrupt();

        clearActiveUids();
    }

    private UidRecord addActiveUidRecord(int uid, long curProcStateSeq,
            long lastNetworkUpdatedProcStateSeq) {
        final UidRecord record = new UidRecord(uid, mAms);
        record.lastNetworkUpdatedProcStateSeq = lastNetworkUpdatedProcStateSeq;
        mAms.mProcessStateController.setUidCurProcStateSeq(record, curProcStateSeq);
        record.procStateSeqWaitingForNetwork = 1;
        addActiveUidRecord(uid, record);
        return record;
    }

    @SuppressWarnings("GuardedBy")
    private void addActiveUidRecord(int uid, UidRecord record) {
        mAms.mProcessList.mActiveUids.put(uid, record);
    }

    @SuppressWarnings("GuardedBy")
    private void clearActiveUids() {
        mAms.mProcessList.mActiveUids.clear();
    }

    static class CustomThread extends Thread {
        private static final long WAIT_TIMEOUT_MS = 1000;
        private static final long WAIT_INTERVAL_MS = 100;

        private final Object mLock;
        private Runnable mRunnable;
        public boolean mNotified;

        CustomThread(Object lock) {
            mLock = lock;
        }

        CustomThread(Object lock, Runnable runnable) {
            super(runnable);
            mLock = lock;
            mRunnable = runnable;
        }

        @SuppressWarnings("WaitNotInLoop")
        @Override
        public void run() {
            if (mRunnable != null) {
                mRunnable.run();
            } else {
                synchronized (mLock) {
                    try {
                        mLock.wait();
                    } catch (InterruptedException e) {
                        Thread.interrupted();
                    }
                }
            }
            mNotified = !Thread.interrupted();
        }

        public void startAndWait(String errMsg) throws Exception {
            startAndWait(errMsg, false);
        }

        public void startAndWait(String errMsg, boolean timedWaiting) throws Exception {
            start();
            final long endTime = SystemClock.elapsedRealtime() + WAIT_TIMEOUT_MS;
            final Thread.State stateToReach = timedWaiting
                    ? Thread.State.TIMED_WAITING : Thread.State.WAITING;
            while (getState() != stateToReach
                    && SystemClock.elapsedRealtime() < endTime) {
                Thread.sleep(WAIT_INTERVAL_MS);
            }
            if (timedWaiting) {
                assertTimedWaiting(errMsg);
            } else {
                assertWaiting(errMsg);
            }
        }

        public void assertWaiting(String errMsg) {
            assertEquals(errMsg, Thread.State.WAITING, getState());
        }

        public void assertTimedWaiting(String errMsg) {
            assertEquals(errMsg, Thread.State.TIMED_WAITING, getState());
        }

        public void assertTerminated(String errMsg) throws Exception {
            final long endTime = SystemClock.elapsedRealtime() + WAIT_TIMEOUT_MS;
            while (getState() != Thread.State.TERMINATED
                    && SystemClock.elapsedRealtime() < endTime) {
                Thread.sleep(WAIT_INTERVAL_MS);
            }
            assertEquals(errMsg, Thread.State.TERMINATED, getState());
        }
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testGetMemoryStateForProcesses() throws Exception {
        int uid = 10001;
        int pid = 9999;
        String processName = "com.test.process";

        ApplicationInfo info = new ApplicationInfo();
        info.packageName = processName;
        info.uid = uid;

        ProcessRecord app = new ProcessRecord(mAms, info, processName, uid);
        app.mPid = pid;

        long startTime = SystemClock.uptimeMillis() - 5000;
        long stateChangeTime = SystemClock.uptimeMillis() - 2000;

        app.setStartParams(uid, null, null, startTime, 0);
        app.setLastProcStateChangeTime(stateChangeTime);

        // Add the process to mPidsSelfLocked and mProcessStateInfoMap
        mAms.mPidsSelfLocked.doAddInternal(pid, app);
        mAms.mProcessStateInfoMap.put(pid,
                new ActivityManagerService.ProcessStateInfo(app.getSetAdj(), app.getSetProcState(),
                        app.mServices.hasForegroundServices(), stateChangeTime));

        // Call the method under test via mAmi
        long now = SystemClock.uptimeMillis();
        List<ProcessMemoryState> states = mAmi.getMemoryStateForProcesses();
        long postCallNow = SystemClock.uptimeMillis();

        // Verify the results
        assertTrue(states != null);

        ProcessMemoryState targetState = null;
        for (ProcessMemoryState state : states) {
            if (state.pid == pid) {
                targetState = state;
                break;
            }
        }

        assertTrue("Target process state should be found in the returned list",
                targetState != null);
        assertEquals(uid, targetState.uid);
        assertEquals(processName, targetState.processName);

        // Verify calculated times
        long minExpectedTimeInState = now - stateChangeTime;
        long maxExpectedTimeInState = postCallNow - stateChangeTime + 50;

        long minExpectedDuration = now - startTime;
        long maxExpectedDuration = postCallNow - startTime + 50;

        assertTrue(targetState.currentTimeInStateMs >= minExpectedTimeInState);
        assertTrue(targetState.currentTimeInStateMs <= maxExpectedTimeInState);

        assertTrue(targetState.totalProcessDurationMs >= minExpectedDuration);
        assertTrue(targetState.totalProcessDurationMs <= maxExpectedDuration);
    }

    @SuppressWarnings("GuardedBy")
    private ProcessRecord createProcessRecord(int pid, int uid, String name) {
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = name;

        ProcessRecord app = new ProcessRecord(mAms, ai, name, uid);
        app.setPid(pid);

        return app;
    }

    @Test
    public void testGetMemoryStateForProcessesReturnsCorrectData() throws Exception {
        final int pid = 1234;
        final int uid = 10001;
        final String processName = "com.test.app";
        final int adj = 100;
        final int procState = 2;
        final boolean hasFgs = true;
        final long startTime = SystemClock.uptimeMillis() - 5000;
        final long stateChangeTime = SystemClock.uptimeMillis() - 2000;

        ProcessRecord app = createProcessRecord(pid, uid, processName);
        HostingRecord legacyHostingRecord = HostingRecord.byAppZygote(
                "service", new ComponentName("pkg", "cls"), "pkg", uid, processName,
                false /* isNativeService */, uid, "caller"
        );
        app.setStartParams(uid, legacyHostingRecord, null, startTime, 0);
        app.setLastProcStateChangeTime(stateChangeTime);

        mAms.mPidsSelfLocked.doAddInternal(pid, app);
        mAms.mProcessStateInfoMap.put(pid, new ActivityManagerService.ProcessStateInfo(
                adj, procState, hasFgs, stateChangeTime));

        long now = SystemClock.uptimeMillis();
        List<ProcessMemoryState> states = mAmi.getMemoryStateForProcesses();
        long postCallNow = SystemClock.uptimeMillis();

        assertThat(states).isNotNull();
        assertThat(states).hasSize(1);
        ProcessMemoryState state = states.get(0);
        assertThat(state.pid).isEqualTo(pid);
        assertThat(state.uid).isEqualTo(uid);
        assertThat(state.processName).isEqualTo(processName);
        assertThat(state.oomScore).isEqualTo(adj);
        assertThat(state.procState).isEqualTo(procState);
        assertThat(state.hasForegroundServices).isEqualTo(hasFgs);
        assertThat(state.hostingZygoteVariant).isEqualTo(
                PROCESS_START_TIME__HOSTING_ZYGOTE_VARIANT__HOSTING_ZYGOTE_VARIANT_LEGACY);

        long minExpectedTimeInState = now - stateChangeTime;
        long maxExpectedTimeInState = postCallNow - stateChangeTime + 50;
        assertThat(state.currentTimeInStateMs).isAtLeast(minExpectedTimeInState);
        assertThat(state.currentTimeInStateMs).isAtMost(maxExpectedTimeInState);

        long minExpectedDuration = now - startTime;
        long maxExpectedDuration = postCallNow - startTime + 50;
        assertThat(state.totalProcessDurationMs).isAtLeast(minExpectedDuration);
        assertThat(state.totalProcessDurationMs).isAtMost(maxExpectedDuration);

        // Clean up mAms internal structures
        mAms.mPidsSelfLocked.doRemoveInternal(pid, app);
        mAms.mProcessStateInfoMap.remove(pid);
    }

    @Test
    public void testGetMemoryStateForProcessesReturnsCorrectData_nativeZygote() throws Exception {
        final int pid = 1234;
        final int uid = 10001;
        final String processName = "com.test.app";
        final int adj = 100;
        final int procState = 2;
        final boolean hasFgs = true;
        final long startTime = SystemClock.uptimeMillis() - 5000;
        final long stateChangeTime = SystemClock.uptimeMillis() - 2000;

        ProcessRecord app = createProcessRecord(pid, uid, processName);
        HostingRecord nativeHostingRecord = HostingRecord.byAppZygote(
                "service", new ComponentName("pkg", "cls"), "pkg", uid, processName,
                true /* isNativeService */, uid, "caller"
        );
        app.setStartParams(uid, nativeHostingRecord, null, startTime, 0);
        app.setLastProcStateChangeTime(stateChangeTime);

        mAms.mPidsSelfLocked.doAddInternal(pid, app);
        mAms.mProcessStateInfoMap.put(pid, new ActivityManagerService.ProcessStateInfo(
                adj, procState, hasFgs, stateChangeTime));

        List<ProcessMemoryState> states = mAmi.getMemoryStateForProcesses();

        assertThat(states).isNotNull();
        assertThat(states).hasSize(1);
        ProcessMemoryState state = states.get(0);
        assertThat(state.hostingZygoteVariant).isEqualTo(
                PROCESS_START_TIME__HOSTING_ZYGOTE_VARIANT__HOSTING_ZYGOTE_VARIANT_NATIVE);

        // Clean up mAms internal structures
        mAms.mPidsSelfLocked.doRemoveInternal(pid, app);
        mAms.mProcessStateInfoMap.remove(pid);
    }

    @Test
    public void testGetMemoryStateForProcessesFallbackWhenMapEntryMissing() throws Exception {
        final int pid = 1234;
        final int uid = 10001;
        final String processName = "com.test.app";
        final long startTime = SystemClock.uptimeMillis() - 5000;
        final long stateChangeTime = SystemClock.uptimeMillis() - 2000;

        ProcessRecord app = createProcessRecord(pid, uid, processName);
        app.setStartParams(uid, null, null, startTime, 0);
        app.setLastProcStateChangeTime(stateChangeTime);

        mAms.mPidsSelfLocked.doAddInternal(pid, app);

        List<ProcessMemoryState> states = mAmi.getMemoryStateForProcesses();

        assertThat(states).isNotNull();
        assertThat(states).hasSize(1);
        ProcessMemoryState state = states.get(0);
        assertThat(state.pid).isEqualTo(pid);
        assertThat(state.uid).isEqualTo(uid);
        assertThat(state.processName).isEqualTo(processName);

        assertThat(state.oomScore).isEqualTo(com.android.server.am.psc.Constants.INVALID_ADJ);
        assertThat(state.procState).isEqualTo(ActivityManager.PROCESS_STATE_NONEXISTENT);
        assertThat(state.hasForegroundServices).isFalse();
        assertThat(state.currentTimeInStateMs).isEqualTo(0);

        // Clean up mAms internal structures
        mAms.mPidsSelfLocked.doRemoveInternal(pid, app);
    }

    private static <T> void setFieldValue(Class<?> clazz, Object obj, String fieldName, T val) {
        try {
            java.lang.reflect.Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(obj, val);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    // TODO: [b/302724778] Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }
}
