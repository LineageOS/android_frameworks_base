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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.internal.perfetto.protos.TracePacketOuterClass.TracePacket;
import android.os.SystemClock;
import android.platform.test.annotations.Presubmit;
import android.testing.DexmakerShareClassLoaderRule;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.FrameworksBaseCommonLite;
import com.android.internal.FrameworksBaseCommonLite.ProcessGroup;
import com.android.internal.FrameworksBaseTracePacketLite.AndroidFreezerStateSnapshot;
import com.android.internal.FrameworksBaseTracePacketLite.AndroidProcessStateSnapshot;
import com.android.internal.FrameworksBaseTracePacketOuterClass.FrameworksBaseTracePacket;
import com.android.server.am.psc.Constants;
import com.android.server.am.psc.OomAdjuster;
import com.android.server.am.psc.ProcessStateController;
import com.android.server.wm.ActivityTaskManagerService;

import com.google.common.truth.Truth;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Method;

/**
 * Unit tests for {@link ProcessStateDataSource}.
 *
 * Build/Run: atest FrameworksServicesTests:ProcessStateDataSourceTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ProcessStateDataSourceTest {

    @Rule
    public final DexmakerShareClassLoaderRule mDexmakerShareClassLoaderRule =
            new DexmakerShareClassLoaderRule();

    private ActivityManagerService mAms;
    private ProcessStateDataSource mDataSource;

    @Before
    public void setUp() {
        // Mocking required for constructor of ProcessRecord
        mAms = mock(ActivityManagerService.class);
        final MemoryLimiter.Limiter limiter = mock(MemoryLimiter.Limiter.class);
        doReturn(limiter).when(mAms).newMemoryLimiter(anyInt(), any(), any());

        ActivityManagerProcLock procLock = new ActivityManagerProcLock();
        setFieldValue(ActivityManagerService.class, mAms, "mProcLock", procLock);

        final AppProfiler profiler = mock(AppProfiler.class);
        setFieldValue(AppProfiler.class, profiler, "mProfilerLock", new Object());
        setFieldValue(ActivityManagerService.class, mAms, "mAppProfiler", profiler);

        final ProcessStateController psc = mock(ProcessStateController.class);
        when(psc.getOomConstants()).thenReturn(new OomAdjuster.Constants());
        setFieldValue(ActivityManagerService.class, mAms, "mProcessStateController", psc);

        final ActivityTaskManagerService atm = mock(ActivityTaskManagerService.class);
        stubPackagePrivate(atm, ActivityTaskManagerService.class,
                "getSysUiServiceComponentLocked",
                new ComponentName("com.android.systemui", "SystemService"));
        setFieldValue(ActivityManagerService.class, mAms, "mActivityTaskManager", atm);

        mDataSource = new ProcessStateDataSource(mAms);
    }

    @Test
    public void testWritePacketToTrace_writesBothSnapshotsAndTimestamp() throws Exception {
        ProtoOutputStream os = new ProtoOutputStream();
        byte[] procStateBytes = new byte[] { 1, 2, 3 };
        byte[] freezerStateBytes = new byte[] { 4, 5, 6 };

        ProcessStateDataSource.writePacketToTrace(os, procStateBytes, freezerStateBytes);

        ProtoInputStream is = new ProtoInputStream(os.getBytes());
        boolean hasTimestamp = false;
        byte[] readProcState = null;
        byte[] readFreezerState = null;

        while (is.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (is.getFieldNumber()) {
                case (int) (TracePacket.TIMESTAMP & 0xFFFFFFFFL) -> {
                    is.readLong(TracePacket.TIMESTAMP);
                    hasTimestamp = true;
                }
                case (int) (FrameworksBaseTracePacket.ANDROID_PROCESS_STATE & 0xFFFFFFFFL) ->
                    readProcState = is.readBytes(
                            FrameworksBaseTracePacket.ANDROID_PROCESS_STATE);
                case (int) (FrameworksBaseTracePacket.ANDROID_FREEZER_STATE & 0xFFFFFFFFL) ->
                    readFreezerState = is.readBytes(
                            FrameworksBaseTracePacket.ANDROID_FREEZER_STATE);
                default -> {
                }
            }
        }

        Truth.assertThat(hasTimestamp).isTrue();
        Truth.assertThat(readProcState).isEqualTo(procStateBytes);
        Truth.assertThat(readFreezerState).isEqualTo(freezerStateBytes);
    }

    @Test
    public void testWriteProcessStateSnapshotToTrace_writesCorrectProto() throws Exception {
        ProcessRecord app = createProcessRecord("test.package", 10001, 1234,
                ActivityManager.PROCESS_STATE_TOP, 0, 1, Constants.SCHED_GROUP_TOP_APP,
                9876L, 54321L);

        final ProtoOutputStream os;
        synchronized (mAms.mProcLock) {
            os = mDataSource.serializeProcessStateSnapshot(java.util.List.of(app));
        }

        AndroidProcessStateSnapshot snapshot =
                AndroidProcessStateSnapshot.parseFrom(os.getBytes());
        Truth.assertThat(snapshot.getRecordCount()).isEqualTo(1);

        AndroidProcessStateSnapshot.Record record = snapshot.getRecord(0);
        Truth.assertThat(record.getPid()).isEqualTo(1234);
        Truth.assertThat(record.getUid()).isEqualTo(10001);
        Truth.assertThat(record.getProcState())
                .isEqualTo(ActivityManager.processStateAmToProto(
                        ActivityManager.PROCESS_STATE_TOP));
        Truth.assertThat(record.getOomScore()).isEqualTo(0);
        Truth.assertThat(record.getCapabilityFlags()).isEqualTo(1);
        Truth.assertThat(record.getProcessName()).isEqualTo("test.package");
        Truth.assertThat(record.getStartSeqId()).isEqualTo(9876L);
        Truth.assertThat(record.getStartTimeMs()).isEqualTo(54321L);
        Truth.assertThat(record.getProcessGroup()).isEqualTo(ProcessGroup.PROCESS_GROUP_TOP_APP);
    }

    @Test
    public void testWriteFreezerStateSnapshotToTrace_writesCorrectProto() throws Exception {
        ProcessRecord frozenApp = createFreezerProcessRecord("frozen.package", 10002, 5678,
                /* isFrozen= */ true, /* durationMs= */ 2000,
                CachedAppOptimizer.UNFREEZE_REASON_NONE);
        ProcessRecord unfrozenApp = createFreezerProcessRecord("unfrozen.package", 10003, 5679,
                /* isFrozen= */ false, /* durationMs= */ 1500,
                CachedAppOptimizer.UNFREEZE_REASON_ACTIVITY);

        final ProtoOutputStream os;
        synchronized (mAms.mProcLock) {
            os = mDataSource.serializeFreezerStateSnapshot(
                    java.util.List.of(frozenApp, unfrozenApp));
        }

        AndroidFreezerStateSnapshot snapshot =
                AndroidFreezerStateSnapshot.parseFrom(os.getBytes());
        Truth.assertThat(snapshot.getRecordCount()).isEqualTo(2);

        AndroidFreezerStateSnapshot.Record frozenRecord = snapshot.getRecord(0);
        Truth.assertThat(frozenRecord.getPid()).isEqualTo(5678);
        Truth.assertThat(frozenRecord.getUid()).isEqualTo(10002);
        Truth.assertThat(frozenRecord.getFrozenDurMs()).isAtLeast(2000L);
        Truth.assertThat(frozenRecord.getUnfreezeReason())
                .isEqualTo(FrameworksBaseCommonLite.UnfreezeReason.UFR_NONE);

        AndroidFreezerStateSnapshot.Record unfrozenRecord = snapshot.getRecord(1);
        Truth.assertThat(unfrozenRecord.getPid()).isEqualTo(5679);
        Truth.assertThat(unfrozenRecord.getUid()).isEqualTo(10003);
        Truth.assertThat(unfrozenRecord.getUnfrozenDurMs()).isAtLeast(1500L);
        Truth.assertThat(unfrozenRecord.getUnfreezeReason())
                .isEqualTo(FrameworksBaseCommonLite.UnfreezeReason.UFR_ACTIVITY);
    }

    @Test
    public void testWriteProcessStateSnapshotToTrace_handlesNullAndEmpty() throws Exception {
        final ProtoOutputStream osNull;
        final ProtoOutputStream osEmpty;
        synchronized (mAms.mProcLock) {
            // 1. null list returns empty output
            osNull = mDataSource.serializeProcessStateSnapshot(null);

            // 2. empty list returns snapshot with 0 records
            osEmpty = mDataSource.serializeProcessStateSnapshot(
                    java.util.Collections.emptyList());
        }
        Truth.assertThat(osNull.getBytes()).isEmpty();

        AndroidProcessStateSnapshot snapshotEmpty =
                AndroidProcessStateSnapshot.parseFrom(osEmpty.getBytes());
        Truth.assertThat(snapshotEmpty.getRecordCount()).isEqualTo(0);

        // 3. list containing null element and a valid element skips null element
        ProcessRecord app = createProcessRecord("test.package", 10001, 1234,
                ActivityManager.PROCESS_STATE_TOP, 0, 1);
        java.util.List<ProcessRecord> listWithNull = new java.util.ArrayList<>();
        listWithNull.add(null);
        listWithNull.add(app);

        final ProtoOutputStream osWithNull;
        synchronized (mAms.mProcLock) {
            osWithNull = mDataSource.serializeProcessStateSnapshot(listWithNull);
        }
        AndroidProcessStateSnapshot snapshotWithNull =
                AndroidProcessStateSnapshot.parseFrom(osWithNull.getBytes());
        Truth.assertThat(snapshotWithNull.getRecordCount()).isEqualTo(1);
        Truth.assertThat(snapshotWithNull.getRecord(0).getPid()).isEqualTo(1234);
    }

    @Test
    public void testWriteFreezerStateSnapshotToTrace_handlesEdgeCases() throws Exception {
        final ProtoOutputStream osNull;
        final ProtoOutputStream osEmpty;
        synchronized (mAms.mProcLock) {
            // 1. null list returns empty output
            osNull = mDataSource.serializeFreezerStateSnapshot(null);

            // 2. empty list returns snapshot with 0 records
            osEmpty = mDataSource.serializeFreezerStateSnapshot(
                    java.util.Collections.emptyList());
        }
        Truth.assertThat(osNull.getBytes()).isEmpty();

        AndroidFreezerStateSnapshot snapshotEmpty =
                AndroidFreezerStateSnapshot.parseFrom(osEmpty.getBytes());
        Truth.assertThat(snapshotEmpty.getRecordCount()).isEqualTo(0);

        // 3. list containing null app, app with null mOptRecord, and app with freezeTime = 0
        ProcessRecord appNeverFrozen = createProcessRecord("never.frozen", 10004, 5680,
                ActivityManager.PROCESS_STATE_TOP, 0, 1);
        synchronized (mAms.mProcLock) {
            appNeverFrozen.mOptRecord.setFreezeUnfreezeTime(0);
        }

        ProcessRecord appNullOptRecord = createProcessRecord("null.opt", 10005, 5681,
                ActivityManager.PROCESS_STATE_TOP, 0, 1);
        setFieldValue(ProcessRecord.class, appNullOptRecord, "mOptRecord", null);

        ProcessRecord frozenApp = createFreezerProcessRecord("frozen.package", 10002, 5678,
                /* isFrozen= */ true, /* durationMs= */ 2000,
                CachedAppOptimizer.UNFREEZE_REASON_NONE);

        java.util.List<ProcessRecord> list = new java.util.ArrayList<>();
        list.add(null);
        list.add(appNullOptRecord);
        list.add(appNeverFrozen);
        list.add(frozenApp);

        final ProtoOutputStream os;
        synchronized (mAms.mProcLock) {
            os = mDataSource.serializeFreezerStateSnapshot(list);
        }
        AndroidFreezerStateSnapshot snapshot =
                AndroidFreezerStateSnapshot.parseFrom(os.getBytes());
        // appNeverFrozen, Null, and null mOptRecord are skipped.
        Truth.assertThat(snapshot.getRecordCount()).isEqualTo(1);

        AndroidFreezerStateSnapshot.Record recordFrozen = snapshot.getRecord(0);
        Truth.assertThat(recordFrozen.getPid()).isEqualTo(5678);
        Truth.assertThat(recordFrozen.getUid()).isEqualTo(10002);
        Truth.assertThat(recordFrozen.hasFrozenDurMs()).isTrue();
        Truth.assertThat(recordFrozen.getFrozenDurMs()).isAtLeast(2000L);
    }

    @Test
    public void testWritePacketToTrace_handlesEmptyPayloads() throws Exception {
        // 1. Both empty
        ProtoOutputStream osEmpty = new ProtoOutputStream();
        ProcessStateDataSource.writePacketToTrace(osEmpty, new byte[0], new byte[0]);

        ProtoInputStream is1 = new ProtoInputStream(osEmpty.getBytes());
        boolean hasTimestamp = false;
        boolean hasProcState = false;
        boolean hasFreezerState = false;
        while (is1.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (is1.getFieldNumber()) {
                case (int) (TracePacket.TIMESTAMP & 0xFFFFFFFFL) -> hasTimestamp = true;
                case (int) (FrameworksBaseTracePacket.ANDROID_PROCESS_STATE & 0xFFFFFFFFL) ->
                    hasProcState = true;
                case (int) (FrameworksBaseTracePacket.ANDROID_FREEZER_STATE & 0xFFFFFFFFL) ->
                    hasFreezerState = true;
                default -> {
                }
            }
        }
        Truth.assertThat(hasTimestamp).isTrue();
        Truth.assertThat(hasProcState).isFalse();
        Truth.assertThat(hasFreezerState).isFalse();

        // 2. Only procStateBytes present
        ProtoOutputStream osProcOnly = new ProtoOutputStream();
        ProcessStateDataSource.writePacketToTrace(osProcOnly, new byte[] { 1 }, new byte[0]);
        ProtoInputStream is2 = new ProtoInputStream(osProcOnly.getBytes());
        hasProcState = false;
        hasFreezerState = false;
        while (is2.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (is2.getFieldNumber()) {
                case (int) (FrameworksBaseTracePacket.ANDROID_PROCESS_STATE & 0xFFFFFFFFL) ->
                    hasProcState = true;
                case (int) (FrameworksBaseTracePacket.ANDROID_FREEZER_STATE & 0xFFFFFFFFL) ->
                    hasFreezerState = true;
                default -> {
                }
            }
        }
        Truth.assertThat(hasProcState).isTrue();
        Truth.assertThat(hasFreezerState).isFalse();

        // 3. Only freezerStateBytes present
        ProtoOutputStream osFreezerOnly = new ProtoOutputStream();
        ProcessStateDataSource.writePacketToTrace(osFreezerOnly, new byte[0], new byte[] { 2 });
        ProtoInputStream is3 = new ProtoInputStream(osFreezerOnly.getBytes());
        hasProcState = false;
        hasFreezerState = false;
        while (is3.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (is3.getFieldNumber()) {
                case (int) (FrameworksBaseTracePacket.ANDROID_PROCESS_STATE & 0xFFFFFFFFL) ->
                    hasProcState = true;
                case (int) (FrameworksBaseTracePacket.ANDROID_FREEZER_STATE & 0xFFFFFFFFL) ->
                    hasFreezerState = true;
                default -> {
                }
            }
        }
        Truth.assertThat(hasProcState).isFalse();
        Truth.assertThat(hasFreezerState).isTrue();
    }

    private ProcessRecord createProcessRecord(String pkgName, int uid, int pid,
            int procState, int oomAdj, int capability) {
        return createProcessRecord(pkgName, uid, pid, procState, oomAdj, capability,
                Constants.SCHED_GROUP_DEFAULT, 0L, 0L);
    }

    private ProcessRecord createProcessRecord(String pkgName, int uid, int pid,
            int procState, int oomAdj, int capability, int schedGroup) {
        return createProcessRecord(pkgName, uid, pid, procState, oomAdj, capability,
                schedGroup, 0L, 0L);
    }

    private ProcessRecord createProcessRecord(String pkgName, int uid, int pid,
            int procState, int oomAdj, int capability, long startSeq) {
        return createProcessRecord(pkgName, uid, pid, procState, oomAdj, capability,
                Constants.SCHED_GROUP_DEFAULT, startSeq, 0L);
    }

    private ProcessRecord createProcessRecord(String pkgName, int uid, int pid,
            int procState, int oomAdj, int capability, int schedGroup,
            long startSeq, long startElapsedTime) {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = pkgName;
        appInfo.uid = uid;

        ProcessRecord app = new ProcessRecord(mAms, appInfo, pkgName, uid);
        synchronized (mAms.mProcLock) {
            app.setPid(pid);
            app.setStartSeq(startSeq);
            setFieldValue(ProcessRecord.class, app, "mStartElapsedTime", startElapsedTime);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mCurProcState", procState);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mSetProcState", procState);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mCurAdj", oomAdj);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mSetAdj", oomAdj);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mCurCapability", capability);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mSetCapability", capability);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mCurSchedGroup", schedGroup);
            setFieldValue(ProcessRecord.class.getSuperclass(), app, "mSetSchedGroup", schedGroup);
        }
        return app;
    }

    private ProcessRecord createFreezerProcessRecord(String pkgName, int uid, int pid,
            boolean isFrozen, long durationMs, int unfreezeReason) {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = pkgName;
        appInfo.uid = uid;

        ProcessRecord app = new ProcessRecord(mAms, appInfo, pkgName, uid);
        synchronized (mAms.mProcLock) {
            app.setPid(pid);
            app.mOptRecord.setFrozen(isFrozen);
            app.mOptRecord.setFreezeUnfreezeTime(SystemClock.uptimeMillis() - durationMs);
            app.mOptRecord.setUnfreezeReason(unfreezeReason);
        }
        return app;
    }

    private static void setFieldValue(Class<?> clazz, Object obj, String fieldName, Object val) {
        try {
            java.lang.reflect.Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(obj, val);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void stubPackagePrivate(
            Object mock, Class<?> clazz, String methodName, Object returnVal) {
        try {
            Method method = clazz.getDeclaredMethod(methodName);
            method.setAccessible(true);
            method.invoke(doReturn(returnVal).when(mock));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
