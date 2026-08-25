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

package com.android.server.am.psc;

import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_ACTIVITY;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_NONE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_START_SERVICE;
import static android.content.Context.BIND_AUTO_CREATE;
import static android.content.Context.BIND_IMPORTANT;
import static android.content.Context.BIND_WAIVE_PRIORITY;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assume.assumeNotNull;
import static org.mockito.Mockito.mock;

import android.annotation.NonNull;
import android.content.ComponentName;
import android.platform.test.annotations.Presubmit;
import android.util.MutableInt;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.util.ArrayList;
import java.util.List;

/**
 * Unit tests for {@link ServiceStateUpdate}.
 * Build/Install/Run:
 * atest FrameworksServicesTests:ServiceStateUpdateTest
 * atest FrameworksServicesTestsRavenwood_ProcessStateController:ServiceStateUpdateTest
 */
@Presubmit
@RunWith(ParameterizedAndroidJunit4.class)
public class ServiceStateUpdateTest {

    private static final String TEST_PACKAGE_NAME = "com.test.app";
    private static final String TEST_CLASS_NAME = "testClass";
    private static final String TEST_PROCESS_NAME = "testProcess";

    /**
     * While {@link com.android.server.am.Flags#pscBatchServiceUpdates()} rolls out
     * {@link ServiceStateUpdate} must support a null {@link SyncBatchSession}.
     */
    private enum BatchSessionType {
        NONE,
        SYNC_BATCH
    }

    private final Object mServiceLock = new Object();
    private final Object mProcLock = new Object();
    private final BatchSessionType mSessionType;

    private SyncBatchSession mSession;
    final MutableInt mPartialUpdateReason = new MutableInt(OOM_ADJ_REASON_NONE);

    @Parameters(name = "sessionType={0}")
    public static List<BatchSessionType> getParams() {
        return List.of(BatchSessionType.NONE, BatchSessionType.SYNC_BATCH);
    }

    public ServiceStateUpdateTest(BatchSessionType sessionType) {
        mSessionType = sessionType;
    }

    @Before
    public void setUp() {
        mSession = switch(mSessionType) {
            case NONE -> null;
            case SYNC_BATCH -> new SyncBatchSession(
                    enqueuedProcess -> {},
                    fullUpdateReason -> {},
                    partialUpdateReason -> mPartialUpdateReason.value = partialUpdateReason);
        };
    }

    @Test
    public void addRunningService() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestServiceRecord service = createTestServiceRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.addRunningService(app.getServices(), service);
        }

        assertThat(app.getServices().mServices).contains(service);
    }

    @Test
    public void removeRunningService() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestServiceRecord service = createTestServiceRecord();
        app.getServices().addRunningService(service);
        assertThat(app.getServices().mServices).isNotEmpty();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.removeRunningService(app.getServices(), service);
        }

        assertThat(app.getServices().mServices).isEmpty();
    }

    @Test
    public void stopAllServices() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestServiceRecord service = createTestServiceRecord();
        app.getServices().addRunningService(service);
        assertThat(app.getServices().mServices).isNotEmpty();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.stopAllServices(app.getServices());
        }

        assertThat(app.getServices().mServices).isEmpty();
    }

    @Test
    public void startExecutingService() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestServiceRecord service = createTestServiceRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.startExecutingService(app.getServices(), service);
        }

        assertThat(app.getServices().numberOfExecutingServices()).isEqualTo(1);
    }

    @Test
    public void stopExecutingService() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestServiceRecord service = createTestServiceRecord();
        app.getServices().startExecutingService(service);
        assertThat(app.getServices().numberOfExecutingServices()).isEqualTo(1);

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.stopExecutingService(app.getServices(), service);
        }

        assertThat(app.getServices().numberOfExecutingServices()).isEqualTo(0);
    }

    @Test
    public void stopAllExecutingServices() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestServiceRecord service = createTestServiceRecord();
        app.getServices().startExecutingService(service);
        assertThat(app.getServices().numberOfExecutingServices()).isEqualTo(1);

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.stopAllExecutingServices(app.getServices());
        }

        assertThat(app.getServices().numberOfExecutingServices()).isEqualTo(0);
    }

    @Test
    public void addConnection() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.addConnection(app.getServices(), mock(ConnectionRecordInternal.class));
        }

        assertThat(app.getServices().numberOfConnections()).isEqualTo(1);
    }

    @Test
    public void removeConnection() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestConnectionRecord conn = new TestConnectionRecord(0);
        app.getServices().addConnection(conn);
        assertThat(app.getServices().numberOfConnections()).isEqualTo(1);

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.removeConnection(app.getServices(), conn);
        }

        assertThat(app.getServices().numberOfConnections()).isEqualTo(0);
    }

    @Test
    public void removeAllConnections() {
        final TestProcessRecord app = createTestProcessRecord();
        final TestConnectionRecord conn = new TestConnectionRecord(0);
        app.getServices().addConnection(conn);
        assertThat(app.getServices().numberOfConnections()).isEqualTo(1);

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.removeAllConnections(app.getServices());
        }

        assertThat(app.getServices().numberOfConnections()).isEqualTo(0);
    }

    @Test
    public void setConnectionGroup() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setConnectionGroup(app.getServices(), 123);
        }

        assertThat(app.getServices().getConnectionGroup()).isEqualTo(123);
    }

    @Test
    public void setConnectionImportance() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setConnectionImportance(app.getServices(), 456);
        }

        assertThat(app.getServices().getConnectionImportance()).isEqualTo(456);
    }

    @Test
    public void updateConnectionFlags() {
        final TestConnectionRecord conn = new TestConnectionRecord(
                BIND_AUTO_CREATE | BIND_WAIVE_PRIORITY);
        assertThat(conn.getFlags()).isEqualTo((long) BIND_AUTO_CREATE | BIND_WAIVE_PRIORITY);

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.updateConnectionFlags(conn, BIND_AUTO_CREATE | BIND_IMPORTANT);
        }

        assertThat(conn.getFlags()).isEqualTo((long) BIND_AUTO_CREATE | BIND_IMPORTANT);
    }

    @Test
    public void setBackgroundRestricted() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setBackgroundRestricted(app, true);
        }

        assertThat(app.isBackgroundRestricted()).isTrue();
    }

    @Test
    public void setExecServicesFg() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setExecServicesFg(app.getServices(), true);
        }

        assertThat(app.getServices().isExecServicesFg()).isTrue();
    }

    @Test
    public void setHasClientActivities() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setHasClientActivities(app.getServices(), true);
        }

        assertThat(app.getServices().hasClientActivities()).isTrue();
    }

    @Test
    public void setTreatLikeActivity() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setTreatLikeActivity(app.getServices(), true);
        }

        assertThat(app.getServices().isTreatLikeActivity()).isTrue();
    }

    @Test
    public void setForegroundServiceType() {
        final TestServiceRecord service = createTestServiceRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setForegroundServiceType(service, FOREGROUND_SERVICE_TYPE_CAMERA);
        }

        assertThat(service.getForegroundServiceType()).isEqualTo(FOREGROUND_SERVICE_TYPE_CAMERA);
    }

    @Test
    public void setServiceLastActivityTime() {
        final TestServiceRecord service = createTestServiceRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setServiceLastActivityTime(service, 999L);
        }

        assertThat(service.getLastActivity()).isEqualTo(999L);
    }

    @Test
    public void setStartRequested() {
        final TestServiceRecord service = createTestServiceRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setStartRequested(service, true);
        }

        assertThat(service.isStartRequested()).isTrue();
    }

    @Test
    public void setLastTopAlmostPerceptibleBindRequest() {
        final TestServiceRecord service = createTestServiceRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setLastTopAlmostPerceptibleBindRequestUptimeMs(service, 888L);
        }

        assertThat(service.getLastTopAlmostPerceptibleBindRequestUptimeMs()).isEqualTo(888L);
    }

    @Test
    public void updateHasTopStartedAlmostPerceptibleServices() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.updateHasTopStartedAlmostPerceptibleServices(app.getServices());
        }

        assertThat(app.getServices().getHasTopStartedAlmostPerceptibleServices()).isFalse();
    }

    @Test
    public void setHasTopStartedAlmostPerceptibleServices() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setHasTopStartedAlmostPerceptibleServices(app.getServices(), true);
        }

        assertThat(app.getServices().getHasTopStartedAlmostPerceptibleServices()).isTrue();
    }

    @Test
    public void setLastTopStartedAlmostPerceptibleBindRequestUptimeMs() {
        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.setLastTopStartedAlmostPerceptibleBindRequestUptimeMs(app.getServices(), 777L);
        }

        assertThat(app.getServices().getLastTopStartedAlmostPerceptibleBindRequestUptimeMs())
                .isEqualTo(777L);
    }

    @Test
    public void skipProcDueToServiceBindPolicy() {
        // Only run this test if the SyncBatchSession object exists.
        assumeNotNull(mSession);

        final TestProcessRecord app = createTestProcessRecord();

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            update.skipProcDueToServiceBindPolicy(app);

            assertThat(mSession.getCurrentSkippedProcList()).contains(app);
        }
    }

    @Test
    public void triggerUpdate() {
        // Only run this test if the SyncBatchSession object exists.
        assumeNotNull(mSession);

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession,
                OOM_ADJ_REASON_START_SERVICE)) {
            mSession.maybeEnqueueProcess(createTestProcessRecord());
            update.triggerUpdate(OOM_ADJ_REASON_ACTIVITY);

            assertThat(mPartialUpdateReason.value).isEqualTo(OOM_ADJ_REASON_ACTIVITY);
        }
    }

    @Test
    public void activeBatchSession() {
        // Only run this test if the SyncBatchSession object exists.
        assumeNotNull(mSession);

        try (ServiceStateUpdate update = new ServiceStateUpdate(mSession, OOM_ADJ_REASON_NONE)) {
            assertThat(mSession.isActive()).isTrue();
        }
        assertThat(mSession.isActive()).isFalse();
    }

    private TestProcessRecord createTestProcessRecord() {
        return new TestProcessRecord(TEST_PROCESS_NAME, 5678, mServiceLock, mProcLock);
    }

    private TestServiceRecord createTestServiceRecord() {
        final ComponentName component = new ComponentName(TEST_PACKAGE_NAME, TEST_CLASS_NAME);
        return new TestServiceRecord(component, false, new OomAdjuster.Constants(), 0,
                mServiceLock);
    }

    static final class TestProcessRecord extends ProcessRecordInternal {
        private final ProcessServiceRecordInternal mServices;

        TestProcessRecord(String processName, int uid, @NonNull Object serviceLock,
                @NonNull Object procLock) {
            super(processName, uid, serviceLock, procLock);
            mServices = new ProcessServiceRecordInternal(new OomAdjuster.Constants(),
                    mock(ProcessServiceRecordInternal.Observer.class), serviceLock);
        }

        @Override
        public long getLastPss() {
            return 0;
        }

        @Override
        public long getFreezerDebounceTimeout() {
            return 0;
        }

        @Override
        public long getEarliestFreezableTime() {
            return 0;
        }

        @Override
        public long getLastRss() {
            return 0;
        }

        @Override
        public void setPendingUiClean(boolean pendingUiClean) {
        }

        @Override
        public int getApplicationUid() {
            return uid;
        }

        @Override
        public String getPackageName() {
            return TEST_PACKAGE_NAME;
        }

        @Override
        public boolean hasPackage(String packageName) {
            return TEST_PACKAGE_NAME.equals(packageName);
        }

        @Override
        public boolean isInstantApp() {
            return false;
        }

        @Override
        public UidRecordInternal getUidRecord() {
            return null;
        }

        @Override
        public ProcessServiceRecordInternal getServices() {
            return mServices;
        }

        @Override
        public ProcessProviderRecordInternal getProviders() {
            return null;
        }

        @Override
        public ProcessReceiverRecordInternal getReceivers() {
            return null;
        }

        @Override
        public int getPid() {
            return 0;
        }

        @Override
        public boolean isProcessRunning() {
            return true;
        }

        @Override
        public long getLastStateTime() {
            return 0;
        }

        @Override
        public void setProcessStateToThread(int state) {
        }

        @Override
        public boolean useFifoUiScheduling() {
            return false;
        }

        @Override
        public void notifyTopProcChanged() {
        }

        @Override
        public boolean shouldKeepWarm() {
            return false;
        }

        @Override
        public long getNextPssTime() {
            return 0;
        }

        @Override
        public void addHostingComponentType(int type) {
        }

        @Override
        public void clearHostingComponentType(int type) {
        }

        @Override
        public void killLocked(String reason, String description, int reasonCode,
                int subReason, android.app.ApplicationExitInfo.AnrInfo anrInfo, boolean noisy,
                boolean asyncKPG) {
        }
    }

    static final class TestServiceRecord extends ServiceRecordInternal {
        TestServiceRecord(ComponentName instanceName, boolean isSdkSandbox,
                OomAdjuster.Constants oomConstants, long lastActivity,
                @NonNull Object serviceLock) {
            super(instanceName, isSdkSandbox, oomConstants, lastActivity, serviceLock);
        }

        @Override
        public void updateKeepWarmLocked() {
        }

        @Override
        public boolean isFgsAllowedWiu_forCapabilities() {
            return false;
        }

        @Override
        public int getConnectionsSize() {
            return 0;
        }

        @Override
        public ArrayList<? extends ConnectionRecordInternal> getConnectionAt(int index) {
            return null;
        }

        @Override
        public ProcessRecordInternal getIsolationHostProcess() {
            return null;
        }
    }

    static final class TestConnectionRecord extends ConnectionRecordInternal {
        TestConnectionRecord(long flags) {
            super(flags);
        }

        @Override
        public boolean isClientActivityVisible() {
            return false;
        }

        @Override
        public Object getActivityAdjSource() {
            return null;
        }

        @Override
        public ServiceRecordInternal getService() {
            return null;
        }

        @Override
        public ProcessRecordInternal getClient() {
            return null;
        }

        @Override
        public ProcessRecordInternal getAttributedClient() {
            return null;
        }

        @Override
        public void trackProcState(int procState, int seq) {
        }

        @Override
        public String toShortString() {
            return "";
        }
    }
}
