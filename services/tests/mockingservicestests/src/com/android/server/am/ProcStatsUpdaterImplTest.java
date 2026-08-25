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

import static android.testing.DexmakerShareClassLoaderRule.runWithDexmakerShareClassLoader;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.app.procstats.AssociationState;
import com.android.server.testutils.TestHandler;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Unit tests for {@link ProcStatsUpdaterImpl}.
 *
 * Build/Install/Run:
 * atest FrameworksMockingServicesTests:ProcStatsUpdaterImplTest
 */
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ProcStatsUpdaterImplTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private ProcessStatsService mProcessStats;
    @Mock
    private ActivityManagerService mAms;
    @Mock
    private ActivityManagerService.MainHandler mAmsHandler;

    private TestHandler mTestHandler;
    private ProcStatsUpdaterImpl mUpdater;

    @Before
    public void setUp() {
        runWithDexmakerShareClassLoader(() -> {
            MockitoAnnotations.initMocks(this);

            setFieldValue(ActivityManagerService.class, mAms, "mHandler", mAmsHandler);
            setFieldValue(ProcessStatsService.class, mProcessStats, "mLock", new Object());
            setFieldValue(ProcessStatsService.class, mProcessStats, "mAm", mAms);

            mTestHandler = new TestHandler(msg -> mUpdater.handleMessage(msg));
            mUpdater = new ProcStatsUpdaterImpl(mProcessStats, mTestHandler);
        });
    }

    @Test
    @DisableFlags(Flags.FLAG_OFFLOAD_ASSOCIATION_STATE_TRACKING)
    public void testTrackProcState_flagDisabled_executesSynchronously() {
        ConnectionRecord conn = mock(ConnectionRecord.class);
        AssociationState.SourceState source = mock(AssociationState.SourceState.class);
        conn.association = source;

        final int procState = ActivityManager.PROCESS_STATE_TOP;
        final int adjSeq = 10;
        final long now = 1000L;

        mUpdater.trackProcState(conn, procState, adjSeq, now);

        // Should execute immediately on caller thread
        verify(source).trackProcState(eq(procState), eq(adjSeq), eq(now));

        mUpdater.completeUpdate(adjSeq, now);
        synchronized (mProcessStats.mLock) {
            verify(mProcessStats).updateTrackingAssociationsLocked(eq(adjSeq), eq(now));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_OFFLOAD_ASSOCIATION_STATE_TRACKING)
    public void testTrackProcState_unassociatedConnection_fastPathReturnsImmediately() {
        ConnectionRecord conn = mock(ConnectionRecord.class);
        conn.association = null; // No association state

        final int procState = ActivityManager.PROCESS_STATE_SERVICE;
        final int adjSeq = 20;
        final long now = 2000L;

        mUpdater.trackProcState(conn, procState, adjSeq, now);
        mUpdater.completeUpdate(adjSeq, now);
        mTestHandler.flush();

        // Verify no association updates were called
        synchronized (mProcessStats.mLock) {
            verify(mProcessStats).updateTrackingAssociationsLocked(eq(adjSeq), eq(now));
        }
        verify(conn, never()).toShortString();
    }

    @Test
    @EnableFlags(Flags.FLAG_OFFLOAD_ASSOCIATION_STATE_TRACKING)
    public void testTrackProcState_flagEnabled_batchesUpdatesAndExecutesOnHandler() {
        ConnectionRecord conn1 = mock(ConnectionRecord.class);
        AssociationState.SourceState source1 = mock(AssociationState.SourceState.class);
        conn1.association = source1;

        ConnectionRecord conn2 = mock(ConnectionRecord.class);
        AssociationState.SourceState source2 = mock(AssociationState.SourceState.class);
        conn2.association = source2;

        final int procState1 = ActivityManager.PROCESS_STATE_TOP;
        final int procState2 = ActivityManager.PROCESS_STATE_SERVICE;
        final int adjSeq = 30;
        final long now = 3000L;

        mUpdater.trackProcState(conn1, procState1, adjSeq, now);
        mUpdater.trackProcState(conn2, procState2, adjSeq, now);

        // At this point, neither source should have been updated yet before handler flush
        verifyNoInteractions(source1, source2);

        mUpdater.completeUpdate(adjSeq, now);
        mTestHandler.flush();

        verify(source1).trackProcState(eq(procState1), eq(adjSeq), eq(now));
        verify(source2).trackProcState(eq(procState2), eq(adjSeq), eq(now));
        synchronized (mProcessStats.mLock) {
            verify(mProcessStats).updateTrackingAssociationsLocked(eq(adjSeq), eq(now));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_OFFLOAD_ASSOCIATION_STATE_TRACKING)
    public void testCompleteUpdate_emptyBatch_updatesTrackingAssociations() {
        final int adjSeq = 40;
        final long now = 4000L;

        // Call completeUpdate without any trackProcState invocations
        mUpdater.completeUpdate(adjSeq, now);
        mTestHandler.flush();

        synchronized (mProcessStats.mLock) {
            verify(mProcessStats).updateTrackingAssociationsLocked(eq(adjSeq), eq(now));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_OFFLOAD_ASSOCIATION_STATE_TRACKING)
    public void testCompleteUpdate_shouldWriteNow_triggersAsyncDiskWrite() {
        synchronized (mProcessStats.mLock) {
            when(mProcessStats.shouldWriteNowLocked(anyLong())).thenReturn(true);
        }

        final int adjSeq = 50;
        final long now = 5000L;

        mUpdater.completeUpdate(adjSeq, now);
        mTestHandler.flush();

        synchronized (mProcessStats.mLock) {
            verify(mProcessStats).updateTrackingAssociationsLocked(eq(adjSeq), eq(now));
        }
        verify(mAmsHandler).post(any(Runnable.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_OFFLOAD_ASSOCIATION_STATE_TRACKING)
    public void testConstructor_defaultHandler_createsThreadWhenFlagEnabled() {
        ProcStatsUpdaterImpl updater = new ProcStatsUpdaterImpl(mProcessStats);
        try {
            updater.completeUpdate(1, 1000L);
        } finally {
            updater.shutdown();
        }
    }

    private static <T> void setFieldValue(Class<?> clazz, Object obj, String fieldName, T val) {
        try {
            Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            Field mfield = Field.class.getDeclaredField("accessFlags");
            mfield.setAccessible(true);
            mfield.setInt(field, mfield.getInt(field) & ~(Modifier.FINAL | Modifier.PRIVATE));
            field.set(obj, val);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new RuntimeException("Failed to set field " + fieldName, e);
        }
    }
}
