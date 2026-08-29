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

import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_NONEXISTENT;
import static android.app.ActivityManager.PROCESS_STATE_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;

import static com.android.server.am.ActivityManagerService.CLEANUP_EXITED_PROCESS_STATE_MSG;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import android.os.Handler;
import android.os.SystemClock;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.am.ProcessStateInfoMap.ProcessStateInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Tests to verify {@link ProcessStateInfoMap} functionality.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ProcessStateInfoMapTest {
    private ProcessStateInfoMap mMap;

    @Before
    public void setUp() {
        mMap = new ProcessStateInfoMap();
    }

    @Test
    public void testPopulatedOnPut() {
        final int pid = 1234;
        final int uid = 10001;
        final int adj = 100;
        final int procState = 2;
        final boolean hasFgs = true;
        final long changeTime = 2000L;

        final ProcessStateInfo info =
                new ProcessStateInfo(uid, adj, procState, hasFgs, changeTime);
        mMap.put(pid, info);

        final ProcessStateInfo result = new ProcessStateInfo();
        final boolean found = mMap.get(pid, result);
        assertThat(found).isTrue();
        assertThat(result.getUid()).isEqualTo(uid);
        assertThat(result.getOomAdj()).isEqualTo(adj);
        assertThat(result.getProcState()).isEqualTo(procState);
        assertThat(result.hasForegroundServices()).isEqualTo(hasFgs);
        assertThat(result.getLastProcStateChangeTime()).isEqualTo(changeTime);
        assertThat(result.isExited()).isFalse();
        assertThat(result.getExpiryElapsedRealtime()).isEqualTo(0L);
    }

    @Test
    public void testDepopulatedOnRemove() {
        final int pid = 1234;
        final int uid = 10001;
        final ProcessStateInfo info = new ProcessStateInfo(uid, /* oomAdj= */ 100,
                /* procState= */ 2, /* hasForegroundServices= */ true,
                /* lastProcStateChangeTime= */ 2000L);
        mMap.put(pid, info);

        mMap.remove(pid);

        final ProcessStateInfo result = new ProcessStateInfo();
        assertThat(mMap.get(pid, result)).isFalse();
    }

    @Test
    public void testGet_nullOutInfo_returnsFalse() {
        final int pid = 1001;
        final ProcessStateInfo activeInfo =
                new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 100, PROCESS_STATE_TOP,
                        /* hasForegroundServices= */ true, /* lastProcStateChangeTime= */ 1000L);
        mMap.put(pid, activeInfo);

        assertFalse(mMap.get(pid, null));
    }

    @Test
    public void testGet_nonExistentPid_returnsFalse() {
        final ProcessStateInfo outInfo = new ProcessStateInfo();
        assertFalse(mMap.get(/* pid= */ 9999, outInfo));
    }

    @Test
    public void testGet_exitedProcess_returnsFalse() {
        final int pid = 1002;
        final ProcessStateInfo exitedInfo =
                new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 200, PROCESS_STATE_SERVICE,
                        /* hasForegroundServices= */ false, /* lastProcStateChangeTime= */ 2000L);
        mMap.put(pid, exitedInfo);
        mMap.remove(pid);

        final ProcessStateInfo outInfo = new ProcessStateInfo();
        assertFalse(mMap.get(pid, outInfo));
    }

    @Test
    public void testGet_activeProcess_returnsTrueAndPopulatesOutInfo() {
        final int pid = 1001;
        final int uid = 10001;
        final ProcessStateInfo activeInfo =
                new ProcessStateInfo(uid, /* oomAdj= */ 100, PROCESS_STATE_TOP,
                        /* hasForegroundServices= */ true, /* lastProcStateChangeTime= */ 1000L);
        mMap.put(pid, activeInfo);

        final ProcessStateInfo outInfo = new ProcessStateInfo();
        assertTrue(mMap.get(pid, outInfo));
        assertThat(outInfo.getUid()).isEqualTo(uid);
        assertThat(outInfo.getOomAdj()).isEqualTo(100);
        assertThat(outInfo.getProcState()).isEqualTo(PROCESS_STATE_TOP);
        assertThat(outInfo.hasForegroundServices()).isTrue();
        assertThat(outInfo.getLastProcStateChangeTime()).isEqualTo(1000L);
        assertThat(outInfo.isExited()).isFalse();
    }

    @Test
    public void testPut_newPid_doesNotDecrementExitedCount() {
        final int pid = 1234;
        final int uid = 10001;
        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));

        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);
    }

    @Test
    public void testPut_overwriteActiveProcess_doesNotDecrementExitedCount() {
        final int pid = 1234;
        final int uid = 10001;
        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 100, PROCESS_STATE_SERVICE,
                /* hasForegroundServices= */ true, SystemClock.uptimeMillis()));

        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);
    }

    @Test
    public void testPut_pidReuseOnExitedProcess_decrementsExitedCount() {
        final int pid = 1234;
        final int uid = 10001;
        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        mMap.remove(pid);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(1);

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 200,
                PROCESS_STATE_IMPORTANT_FOREGROUND, /* hasForegroundServices= */ false,
                SystemClock.uptimeMillis()));

        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);
    }

    @Test
    public void testRemove_nullSafetyOnNonExistentPid() {
        final Handler mockHandler = mock(Handler.class);
        mMap.setHandler(mockHandler);
        final int nonExistentPid = 99999;

        mMap.remove(nonExistentPid);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);
        verify(mockHandler, never()).sendEmptyMessageDelayed(anyInt(), anyLong());
    }

    @Test
    public void testRemove_alreadyExitedPid_doesNotMarkExitedAgainOrIncrementCount() {
        final Handler mockHandler = mock(Handler.class);
        mMap.setHandler(mockHandler);
        final int pid = 1234;
        final int uid = 10001;

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));

        // First remove marks exited and increments count
        mMap.remove(pid);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(1);
        verify(mockHandler).sendEmptyMessageDelayed(
                eq(CLEANUP_EXITED_PROCESS_STATE_MSG), eq(mMap.mExpiredCacheMillis));

        // Reset mock to check subsequent call
        reset(mockHandler);

        // Second remove should return early on !info.markExited() without incrementing
        mMap.remove(pid);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(1);
        verify(mockHandler, never()).sendEmptyMessageDelayed(anyInt(), anyLong());
    }

    @Test
    public void testUpdatedOnProcStateChange() {
        final int pid = 1234;
        final int uid = 10001;
        final int oldAdj = 100;
        final int oldProcState = 2;
        final long oldChangeTime = 1000L;
        final int newAdj = 200;
        final int newProcState = 4;
        final long newChangeTime = 2000L;

        final ProcessStateInfo initialInfo =
                new ProcessStateInfo(uid, oldAdj, oldProcState,
                        /* hasForegroundServices= */ false, oldChangeTime);
        mMap.put(pid, initialInfo);

        mMap.updateProcState(pid, newAdj, newProcState, newChangeTime);

        final ProcessStateInfo updatedInfo = new ProcessStateInfo();
        final boolean found = mMap.get(pid, updatedInfo);
        assertThat(found).isTrue();
        assertThat(updatedInfo.getUid()).isEqualTo(uid);
        assertThat(updatedInfo.getOomAdj()).isEqualTo(newAdj);
        assertThat(updatedInfo.getProcState()).isEqualTo(newProcState);
        assertThat(updatedInfo.getLastProcStateChangeTime()).isEqualTo(newChangeTime);
        assertThat(updatedInfo.hasForegroundServices()).isFalse();
        assertThat(updatedInfo.isExited()).isFalse();
        assertThat(updatedInfo.getExpiryElapsedRealtime()).isEqualTo(0L);
    }

    @Test
    public void testUpdateProcState_nonExistentPid_isIgnored() {
        final int nonExistentPid = 99999;
        mMap.updateProcState(
                nonExistentPid,
                /* oomAdj= */ 100,
                PROCESS_STATE_TOP,
                /* lastProcStateChangeTime= */ 1000L);
        assertThat(mMap.containsKeyForTest(nonExistentPid)).isFalse();
    }

    @Test
    public void testUpdateProcState_onExitedProcessIsIgnored() {
        final int pid = 1234;
        final int uid = 10001;
        mMap.put(pid,
                new ProcessStateInfo(uid, /* oomAdj= */ 100, PROCESS_STATE_TOP,
                        /* hasForegroundServices= */ false, /* lastProcStateChangeTime= */ 1000L));
        mMap.remove(pid);

        final ProcessStateInfo exitedBefore = mMap.getForTest(pid);
        assertThat(exitedBefore.isExited()).isTrue();

        mMap.updateProcState(
                pid,
                /* oomAdj= */ 900,
                PROCESS_STATE_SERVICE,
                /* lastProcStateChangeTime= */ 5000L);

        final ProcessStateInfo exitedAfter = mMap.getForTest(pid);
        assertThat(exitedAfter.getProcState()).isEqualTo(PROCESS_STATE_TOP);
        assertThat(exitedAfter.getOomAdj()).isEqualTo(100);
        assertThat(exitedAfter.getLastProcStateChangeTime()).isEqualTo(1000L);
    }

    @Test
    public void testUpdatedOnFgsChange() {
        final int pid = 1234;
        final int uid = 10001;
        final int adj = 100;
        final int procState = 2;
        final long changeTime = 1000L;
        final boolean newFgs = true;

        final ProcessStateInfo initialInfo =
                new ProcessStateInfo(uid, adj, procState, /* hasForegroundServices= */ false,
                        changeTime);
        mMap.put(pid, initialInfo);

        mMap.updateForegroundService(pid, newFgs);

        final ProcessStateInfo updatedInfo = new ProcessStateInfo();
        final boolean found = mMap.get(pid, updatedInfo);
        assertThat(found).isTrue();
        assertThat(updatedInfo.getUid()).isEqualTo(uid);
        assertThat(updatedInfo.getOomAdj()).isEqualTo(adj);
        assertThat(updatedInfo.getProcState()).isEqualTo(procState);
        assertThat(updatedInfo.getLastProcStateChangeTime()).isEqualTo(changeTime);
        assertThat(updatedInfo.hasForegroundServices()).isEqualTo(newFgs);
        assertThat(updatedInfo.isExited()).isFalse();
        assertThat(updatedInfo.getExpiryElapsedRealtime()).isEqualTo(0L);
    }

    @Test
    public void testUpdateForegroundService_nonExistentPid_isIgnored() {
        final int nonExistentPid = 99999;
        mMap.updateForegroundService(
                nonExistentPid,
                /* hasForegroundServices= */ true);
        assertThat(mMap.containsKeyForTest(nonExistentPid)).isFalse();
    }

    @Test
    public void testUpdateForegroundService_onExitedProcessIsIgnored() {
        final int pid = 1234;
        final int uid = 10001;
        mMap.put(pid,
                new ProcessStateInfo(uid, /* oomAdj= */ 100, PROCESS_STATE_TOP,
                        /* hasForegroundServices= */ false, /* lastProcStateChangeTime= */ 1000L));
        mMap.remove(pid);

        final ProcessStateInfo exitedBefore = mMap.getForTest(pid);
        assertThat(exitedBefore.isExited()).isTrue();

        mMap.updateForegroundService(pid, /* hasForegroundServices= */ true);

        final ProcessStateInfo exitedAfter = mMap.getForTest(pid);
        assertThat(exitedAfter.hasForegroundServices()).isFalse();
    }

    @Test
    public void testExitedProcessStateInfo() {
        final int pid = 1234;
        final int uid = 10001;
        final int adj = 100;
        final int procState = 2;
        final boolean hasFgs = true;
        final long changeTime = 2000L;

        final ProcessStateInfo activeInfo =
                new ProcessStateInfo(uid, adj, procState, hasFgs, changeTime);
        mMap.put(pid, activeInfo);

        final long beforeRemoveTime = SystemClock.elapsedRealtime();
        mMap.remove(pid);
        final long afterRemoveTime = SystemClock.elapsedRealtime();

        final ProcessStateInfo exitedInfo = mMap.getForTest(pid);
        assertThat(exitedInfo).isNotNull();
        assertThat(exitedInfo.getUid()).isEqualTo(uid);
        assertThat(exitedInfo.getOomAdj()).isEqualTo(adj);
        assertThat(exitedInfo.getProcState()).isEqualTo(procState);
        assertThat(exitedInfo.hasForegroundServices()).isEqualTo(hasFgs);
        assertThat(exitedInfo.getLastProcStateChangeTime()).isEqualTo(changeTime);
        assertThat(exitedInfo.isExited()).isTrue();

        final long cacheDuration = mMap.mExpiredCacheMillis;
        final long expectedMinExpiry = beforeRemoveTime + cacheDuration - 30000L;
        final long expectedMaxExpiry = afterRemoveTime + cacheDuration + 30000L;
        assertThat(exitedInfo.getExpiryElapsedRealtime()).isAtLeast(expectedMinExpiry);
        assertThat(exitedInfo.getExpiryElapsedRealtime()).isAtMost(expectedMaxExpiry);
    }

    @Test
    public void testRemove_AlreadyExitedDoesNotIncrementExitedCount() {
        final int pid = 1234;
        final int uid = 10001;

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        mMap.remove(pid);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(1);

        // Repeated remove on already exited process should be a no-op for exited count
        mMap.remove(pid);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(1);
    }

    @Test
    public void testRemoveExpiredEntries_whenExitedCountIsZero_returnsEarly() {
        final Handler mockHandler = mock(Handler.class);
        mMap.setHandler(mockHandler);

        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);

        // Should return early and not schedule any handler messages
        mMap.removeExpiredEntries();
        verify(mockHandler, never()).sendEmptyMessageDelayed(anyInt(), anyLong());
    }

    @Test
    public void
            testRemoveExpiredEntries_whenAllEntriesExpired_removesAllAndExitedCountBecomesZero() {
        final Handler mockHandler = mock(Handler.class);
        mMap.setHandler(mockHandler);
        mMap.setExpiredCacheMillisForTest(50L);

        final int pid1 = 1001;
        final int pid2 = 1002;
        mMap.put(pid1, new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 0,
                PROCESS_STATE_TOP, /* hasForegroundServices= */ false,
                SystemClock.uptimeMillis()));
        mMap.put(pid2, new ProcessStateInfo(/* uid= */ 10002, /* oomAdj= */ 0,
                PROCESS_STATE_SERVICE, /* hasForegroundServices= */ false,
                SystemClock.uptimeMillis()));
        mMap.remove(pid1);
        mMap.remove(pid2);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(2);

        SystemClock.sleep(100L);
        reset(mockHandler);

        mMap.removeExpiredEntries();

        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);
        assertThat(mMap.containsKeyForTest(pid1)).isFalse();
        assertThat(mMap.containsKeyForTest(pid2)).isFalse();
        // Since no unexpired entries remain and exitedCount == 0, no cleanup rescheduled
        verify(mockHandler, never()).sendEmptyMessageDelayed(anyInt(), anyLong());
    }

    @Test
    public void testAutomaticExpiredEntryCleanup() {
        final int pid = 1234;
        final int uid = 10001;
        final int procState = PROCESS_STATE_TOP;

        // Set a short cache TTL for testing (50ms)
        mMap.setExpiredCacheMillisForTest(50L);

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, procState,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));

        // Process exits
        mMap.remove(pid);

        // Verify the exited entry is cached in memory immediately after removal
        assertThat(mMap.containsKeyForTest(pid)).isTrue();

        // Wait past the short expiry duration
        SystemClock.sleep(100L);

        // Remove expired entries
        mMap.removeExpiredEntries();

        // Verify the expired entry is physically deleted from mMap
        assertThat(mMap.containsKeyForTest(pid)).isFalse();

        // Verify getProcessStateForActiveOrRecentlyExitedProcess returns NONEXISTENT
        assertThat(mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                pid,
                uid)).isEqualTo(PROCESS_STATE_NONEXISTENT);
    }

    @Test
    public void testReturnsActiveProcessState() {
        final int pid = 1234;
        final int uid = 10001;
        final int procState = PROCESS_STATE_TOP;

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, procState,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));

        assertEquals(procState,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        pid,
                        uid));
        assertEquals(PROCESS_STATE_NONEXISTENT,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        pid,
                        /* uid= */ 99999));
        assertEquals(PROCESS_STATE_NONEXISTENT,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        /* pid= */ 99999,
                        uid));
    }

    @Test
    public void testReturnsExitedProcessState() {
        final int pid = 1234;
        final int uid = 10001;
        final int procState = PROCESS_STATE_IMPORTANT_FOREGROUND;

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, procState,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        mMap.remove(pid);

        assertEquals(procState,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        pid,
                        uid));
        assertEquals(PROCESS_STATE_NONEXISTENT,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        pid,
                        /* uid= */ 99999));
    }

    @Test
    public void testExitedProcessState_ExpiredOnDemandReturnsNonExistent() {
        final int pid = 1234;
        final int uid = 10001;
        final int procState = PROCESS_STATE_TOP;

        // Set a short cache TTL for testing (50ms)
        mMap.setExpiredCacheMillisForTest(50L);

        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, procState,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        mMap.remove(pid);

        // Wait past the short expiry duration
        SystemClock.sleep(100L);

        // On-demand lookup should detect expiry, remove the entry, and return NONEXISTENT
        assertEquals(PROCESS_STATE_NONEXISTENT,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        pid,
                        uid));
        assertThat(mMap.containsKeyForTest(pid)).isFalse();
    }

    @Test
    public void testPidReuseClearsExitedState() {
        final int pid = 1234;
        final int uid1 = 10001;
        final int uid2 = 10002;
        final int procState1 = PROCESS_STATE_TOP;
        final int procState2 = PROCESS_STATE_SERVICE;

        // Process 1 runs and exits
        mMap.put(pid, new ProcessStateInfo(uid1, /* oomAdj= */ 0, procState1,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        mMap.remove(pid);

        // Process 2 reuses the same PID
        mMap.put(pid, new ProcessStateInfo(uid2, /* oomAdj= */ 0, procState2,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));

        // Old process exit state is invalidated
        assertEquals(PROCESS_STATE_NONEXISTENT,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        pid,
                        uid1));
        // New process state is returned
        assertEquals(procState2,
                mMap.getProcessStateForActiveOrRecentlyExitedProcess(
                        pid,
                        uid2));
    }

    @Test
    public void testMaxExitedEntriesCap_andTrimOldestExitedEntry() {
        mMap.setMaxExitedEntriesForTest(3);

        for (int i = 1; i <= 5; i++) {
            mMap.put(i, new ProcessStateInfo(10000 + i, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                    /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
            SystemClock.sleep(5L);
            mMap.remove(i);
        }

        // Cap of 3 must be strictly enforced
        assertThat(mMap.getExitedCountForTest()).isEqualTo(3);
        // Oldest exited PIDs (1 and 2) were evicted
        assertThat(mMap.containsKeyForTest(/* pid= */ 1)).isFalse();
        assertThat(mMap.containsKeyForTest(/* pid= */ 2)).isFalse();
        // Newest exited PIDs (3, 4, 5) remain cached
        assertThat(mMap.containsKeyForTest(/* pid= */ 3)).isTrue();
        assertThat(mMap.containsKeyForTest(/* pid= */ 4)).isTrue();
        assertThat(mMap.containsKeyForTest(/* pid= */ 5)).isTrue();
    }

    @Test
    public void testTrimOldestExitedEntry_activeProcessesAreNotTrimmed() {
        mMap.setMaxExitedEntriesForTest(1);

        // Add multiple active processes
        for (int i = 1; i <= 5; i++) {
            mMap.put(i, new ProcessStateInfo(10000 + i, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                    /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        }

        // Active processes should never increase exited count or trigger trim
        assertThat(mMap.getExitedCountForTest()).isEqualTo(0);
        for (int i = 1; i <= 5; i++) {
            assertThat(mMap.containsKeyForTest(i)).isTrue();
        }

        // Exit process 1
        mMap.remove(/* pid= */ 1);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(1);

        // Exit process 2: exceeds cap of 1, should trim process 1
        SystemClock.sleep(5L);
        mMap.remove(/* pid= */ 2);
        assertThat(mMap.getExitedCountForTest()).isEqualTo(1);
        assertThat(mMap.containsKeyForTest(/* pid= */ 1)).isFalse();
        assertThat(mMap.containsKeyForTest(/* pid= */ 2)).isTrue();

        // Active processes 3, 4, 5 remain untouched
        assertThat(mMap.containsKeyForTest(/* pid= */ 3)).isTrue();
        assertThat(mMap.containsKeyForTest(/* pid= */ 4)).isTrue();
        assertThat(mMap.containsKeyForTest(/* pid= */ 5)).isTrue();
    }

    @Test
    public void testScheduleCleanupIfNeeded() {
        final Handler mockHandler = mock(Handler.class);
        mMap.setHandler(mockHandler);

        final int pid = 1234;
        final int uid = 10001;
        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));

        mMap.remove(pid);

        verify(mockHandler).sendEmptyMessageDelayed(
                eq(CLEANUP_EXITED_PROCESS_STATE_MSG), eq(mMap.mExpiredCacheMillis));
    }

    @Test
    public void testRemoveExpiredEntries_reschedulesWhenExitedCountGreaterThanZero() {
        final Handler mockHandler = mock(Handler.class);
        mMap.setHandler(mockHandler);

        final int pid = 1234;
        final int uid = 10001;
        mMap.put(pid, new ProcessStateInfo(uid, /* oomAdj= */ 0, PROCESS_STATE_TOP,
                /* hasForegroundServices= */ false, SystemClock.uptimeMillis()));
        mMap.remove(pid);

        // Clear mock invocations from initial remove
        reset(mockHandler);

        // Run removeExpiredEntries before expiry
        mMap.removeExpiredEntries();

        // Since entry has not expired and mExitedCount > 0, cleanup must be rescheduled
        verify(mockHandler).sendEmptyMessageDelayed(
                eq(CLEANUP_EXITED_PROCESS_STATE_MSG), anyLong());
    }

    @Test
    public void testDump() {
        final int activePid = 1001;
        final int exitedPid = 1002;

        mMap.put(activePid, new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 100,
                PROCESS_STATE_TOP, /* hasForegroundServices= */ false,
                SystemClock.uptimeMillis()));
        mMap.put(exitedPid, new ProcessStateInfo(/* uid= */ 10002, /* oomAdj= */ 200,
                PROCESS_STATE_SERVICE, /* hasForegroundServices= */ true,
                SystemClock.uptimeMillis()));
        mMap.remove(exitedPid);

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mMap.dump(pw, "  ");
        pw.flush();

        String dumpOutput = sw.toString();
        assertThat(dumpOutput).contains("ProcessStateInfoMap:");
        assertThat(dumpOutput).contains("PID #" + activePid);
        assertThat(dumpOutput).contains("[ACTIVE]");
        assertThat(dumpOutput).contains("PID #" + exitedPid);
        assertThat(dumpOutput).contains("[EXITED, expires in");
        assertThat(dumpOutput).contains("1 active, 1 recently exited");
    }

    @Test
    public void testDump_emptyMap() {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mMap.dump(pw, "");
        pw.flush();

        String dumpOutput = sw.toString();
        assertThat(dumpOutput).contains("ProcessStateInfoMap:");
        assertThat(dumpOutput).contains("Total: 0 active, 0 recently exited");
    }

    @Test
    public void testProcessStateInfo_clone_nullDestination_returnsFalse() {
        final ProcessStateInfo info = new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 100,
                /* procState= */ 2, /* hasForegroundServices= */ true,
                /* lastProcStateChangeTime= */ 2000L);
        assertFalse(info.clone(null));
    }

    @Test
    public void testProcessStateInfo_clone_whenExited_returnsFalse() {
        final ProcessStateInfo info = new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 100,
                /* procState= */ 2, /* hasForegroundServices= */ true,
                /* lastProcStateChangeTime= */ 2000L);
        info.markExited(SystemClock.elapsedRealtime() + 5000L);

        final ProcessStateInfo out = new ProcessStateInfo();
        assertFalse(info.clone(out));
    }

    @Test
    public void testProcessStateInfo_clone_copiesAllFieldsAccurately() {
        final ProcessStateInfo source =
                new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 150, PROCESS_STATE_TOP,
                        /* hasForegroundServices= */ true, /* lastProcStateChangeTime= */ 5000L);
        final ProcessStateInfo destination = new ProcessStateInfo();

        final boolean success = source.clone(destination);
        assertTrue(success);
        assertThat(destination.getUid()).isEqualTo(10001);
        assertThat(destination.getOomAdj()).isEqualTo(150);
        assertThat(destination.getProcState()).isEqualTo(PROCESS_STATE_TOP);
        assertThat(destination.hasForegroundServices()).isTrue();
        assertThat(destination.getLastProcStateChangeTime()).isEqualTo(5000L);
        assertThat(destination.isExited()).isFalse();
        assertThat(destination.getExpiryElapsedRealtime()).isEqualTo(0L);
    }

    @Test
    public void testProcessStateInfo_markExited_idempotencyAndExpiry() {
        final ProcessStateInfo info =
                new ProcessStateInfo(/* uid= */ 10001, /* oomAdj= */ 100, PROCESS_STATE_TOP,
                        /* hasForegroundServices= */ false, /* lastProcStateChangeTime= */ 1000L);
        assertThat(info.isExited()).isFalse();
        assertThat(info.getExpiryElapsedRealtime()).isEqualTo(0L);

        final long expiryTime = SystemClock.elapsedRealtime() + 5000L;

        // First call transitions from active to exited and sets expiry
        assertTrue(info.markExited(expiryTime));
        assertThat(info.isExited()).isTrue();
        assertThat(info.getExpiryElapsedRealtime()).isEqualTo(expiryTime);

        // Second call should return false and preserve expiry
        assertFalse(info.markExited(expiryTime + 10000L));
        assertThat(info.isExited()).isTrue();
        assertThat(info.getExpiryElapsedRealtime()).isEqualTo(expiryTime);
    }

    @Test
    public void testProcessStateInfo_defaultConstructorAndGetters() {
        final ProcessStateInfo defaultInfo = new ProcessStateInfo();
        assertThat(defaultInfo.getUid()).isEqualTo(0);
        assertThat(defaultInfo.getOomAdj()).isEqualTo(0);
        assertThat(defaultInfo.getProcState()).isEqualTo(0);
        assertThat(defaultInfo.hasForegroundServices()).isFalse();
        assertThat(defaultInfo.getLastProcStateChangeTime()).isEqualTo(0L);
        assertThat(defaultInfo.isExited()).isFalse();
        assertThat(defaultInfo.getExpiryElapsedRealtime()).isEqualTo(0L);
    }
}
