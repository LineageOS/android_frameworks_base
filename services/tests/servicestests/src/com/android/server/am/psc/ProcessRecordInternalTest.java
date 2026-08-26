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

import static android.platform.test.flag.junit.SetFlagsRule.DefaultInitValueType.NULL_DEFAULT;

import static com.google.common.truth.Truth.assertThat;

import android.app.ApplicationExitInfo;
import android.os.Process;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.annotation.Nullable;

import com.android.server.am.Flags;

import org.junit.Rule;
import org.junit.Test;

public class ProcessRecordInternalTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule(NULL_DEFAULT);

    private static final String TEST_PROCESS_NAME = "test.process";
    private static final String TEST_PACKAGE_NAME = "test.package";

    private final Object mServiceLock = new Object();
    private final Object mProcLock = new Object();

    ProcessRecordInternal createDefaultProcessRecordInternal() {
        return new TestProcessRecordInternal(TEST_PROCESS_NAME, Process.myUid(), mServiceLock,
                mProcLock);
    }

    private static class TestProcessRecordInternal extends ProcessRecordInternal {
        private long mFreezerDebounceTimeout = 0;
        private long mEarliestFreezableTime = 0;

        TestProcessRecordInternal(String processName, int uid, Object serviceLock,
                Object procLock) {
            super(processName, uid, serviceLock, procLock);
        }

        void setEarliestFreezableTime(long earliestFreezableTime) {
            mEarliestFreezableTime = earliestFreezableTime;
        }

        @Override
        public long getFreezerDebounceTimeout() {
            return mFreezerDebounceTimeout;
        }

        @Override
        public long getEarliestFreezableTime() {
            return mEarliestFreezableTime;
        }

        @Override
        public long getLastPss() {
            return 0;
        }

        @Override
        public long getLastRss() {
            return 0;
        }

        @Override
        public void setPendingUiClean(boolean pendingUiClean) {}

        @Override
        public int getApplicationUid() {
            return 0;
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
            return null;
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
            return Process.myPid();
        }

        @Override
        public void setProcessStateToThread(int state) {}

        @Override
        public boolean useFifoUiScheduling() {
            return false;
        }

        @Override
        public void notifyTopProcChanged() {}

        @Override
        public boolean shouldKeepWarm() {
            return false;
        }

        @Override
        public long getNextPssTime() {
            return 0;
        }

        @Override
        public void addHostingComponentType(int componentType) {}

        @Override
        public void clearHostingComponentType(int componentType) {}

        @Override
        public void killLocked(String reason, String description, int reasonCode, int subReason,
                @Nullable ApplicationExitInfo.AnrInfo anrInfo, boolean async,
                boolean silent) {}

        @Override
        public long getLastStateTime() {
            return 0;
        }
    }

    @Test
    public void isToastActive_Default() {
        ProcessRecordInternal pr = createDefaultProcessRecordInternal();
        assertThat(pr.isToastActive()).isFalse();
    }

    @Test
    public void setToastActive() {
        ProcessRecordInternal pr = createDefaultProcessRecordInternal();
        pr.setToastActive(true);
        assertThat(pr.isToastActive()).isTrue();
    }

    @Test
    public void setToastInactive() {
        ProcessRecordInternal pr = createDefaultProcessRecordInternal();

        // Ensure it is set to true, since the default state will be false.
        pr.setToastActive(true);
        assertThat(pr.isToastActive()).isTrue();

        pr.setToastActive(false);
        assertThat(pr.isToastActive()).isFalse();
    }

    @Test
    public void setHasActivities_notifiesObserver() {
        ProcessRecordInternal pr = createDefaultProcessRecordInternal();
        final boolean[] callbackCalled = {false};
        final boolean[] callbackValue = {false};

        ProcessRecordInternal.ComponentStateObserver observer =
                new ProcessRecordInternal.ComponentStateObserver() {
                    @Override
                    public void onHasStartedServicesChanged(boolean hasStartedServices) {
                    }

                    @Override
                    public void onHasActivitiesChanged(boolean hasActivities) {
                        callbackCalled[0] = true;
                        callbackValue[0] = hasActivities;
                    }
                };

        pr.init(null, observer);

        synchronized (mServiceLock) {
            pr.setHasActivities(true);
        }
        assertThat(callbackCalled[0]).isTrue();
        assertThat(callbackValue[0]).isTrue();

        callbackCalled[0] = false;
        synchronized (mServiceLock) {
            pr.setHasActivities(false);
        }
        assertThat(callbackCalled[0]).isTrue();
        assertThat(callbackValue[0]).isFalse();
    }

    @Test
    @EnableFlags({Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION,
            Flags.FLAG_ENABLE_CAPABILITY_CONTROLLER_COMPUTATION})
    public void isFreezeDebouncing_beforeDeadline_returnsTrue() {
        TestProcessRecordInternal pr = new TestProcessRecordInternal(TEST_PROCESS_NAME,
                Process.myUid(), mServiceLock, mProcLock);
        synchronized (mServiceLock) {
            pr.setFrozenStartTimeMillis(1000L);
        }
        assertThat(pr.isFreezeDebouncing(500L)).isTrue();
    }

    @Test
    @DisableFlags(Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION)
    @EnableFlags(Flags.FLAG_ENABLE_CAPABILITY_CONTROLLER_COMPUTATION)
    public void isFreezeDebouncing_flagDisabled_returnsFalse() {
        TestProcessRecordInternal pr = new TestProcessRecordInternal(TEST_PROCESS_NAME,
                Process.myUid(), mServiceLock, mProcLock);
        synchronized (mServiceLock) {
            pr.setFrozenStartTimeMillis(1000L);
        }
        assertThat(pr.isFreezeDebouncing(500L)).isFalse();
    }

    @Test
    @EnableFlags({Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION,
            Flags.FLAG_ENABLE_CAPABILITY_CONTROLLER_COMPUTATION})
    public void isFreezeDebouncing_pastDeadline_returnsFalse() {
        TestProcessRecordInternal pr = new TestProcessRecordInternal(TEST_PROCESS_NAME,
                Process.myUid(), mServiceLock, mProcLock);
        synchronized (mServiceLock) {
            pr.setFrozenStartTimeMillis(1000L);
        }
        assertThat(pr.isFreezeDebouncing(1500L)).isFalse();
    }

    @Test
    @EnableFlags({Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION,
            Flags.FLAG_ENABLE_CAPABILITY_CONTROLLER_COMPUTATION})
    public void isFreezeDebouncing_activeProcess_returnsFalse() {
        TestProcessRecordInternal pr = new TestProcessRecordInternal(TEST_PROCESS_NAME,
                Process.myUid(), mServiceLock, mProcLock);
        synchronized (mServiceLock) {
            pr.setFrozenStartTimeMillis(0L);
        }
        assertThat(pr.isFreezeDebouncing(500L)).isFalse();
    }

    @Test
    public void setWaitingToKill_updatesReasons() {
        ProcessRecordInternal pr = createDefaultProcessRecordInternal();
        synchronized (mServiceLock) {
            pr.setWaitingToKill("test-reason", ApplicationExitInfo.REASON_OTHER,
                    ApplicationExitInfo.SUBREASON_REMOVE_TASK);
            assertThat(pr.getWaitingToKill()).isEqualTo("test-reason");
            assertThat(pr.getWaitingToKillReasonCode()).isEqualTo(ApplicationExitInfo.REASON_OTHER);
            assertThat(pr.getWaitingToKillSubReasonCode()).isEqualTo(
                    ApplicationExitInfo.SUBREASON_REMOVE_TASK);
        }
    }
}
