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

import static com.google.common.truth.Truth.assertThat;

import android.app.ApplicationExitInfo;
import android.os.Process;

import androidx.annotation.Nullable;

import org.junit.Test;

public class ProcessRecordInternalTest {

    private static final String TEST_PROCESS_NAME = "test.process";
    private static final String TEST_PACKAGE_NAME = "test.package";

    private final Object mServiceLock = new Object();
    private final Object mProcLock = new Object();

    ProcessRecordInternal createDefaultProcessRecordInternal() {
        return new ProcessRecordInternal(TEST_PROCESS_NAME, Process.myUid(), mServiceLock,
                mProcLock) {
            @Override
            public long getLastPss() {
                return 0;
            }

            @Override
            public long getLastRss() {
                return 0;
            }

            @Override
            public boolean hasCompatChange(int cachedCompatChangeId) {
                return false;
            }

            @Override
            public void setPendingUiClean(boolean pendingUiClean) {
                // Not needed.
            }

            @Override
            public int getApplicationUid() {
                return 0;
            }

            @Override
            public String getPackageName() {
                return TEST_PACKAGE_NAME;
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
            public void setProcessStateToThread(int state) {
                // Not needed.
            }

            @Override
            public boolean useFifoUiScheduling() {
                return false;
            }

            @Override
            public void notifyTopProcChanged() {
                // Not needed.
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
                // Not needed.
            }

            @Override
            public void clearHostingComponentType(int type) {
                // Not needed.
            }

            @Override
            public void killLocked(String reason, String description, int reasonCode, int subReason,
                    @Nullable ApplicationExitInfo.AnrInfo anrInfo, boolean noisy,
                    boolean asyncKPG) {
                // Not needed.
            }

            @Override
            public long getLastStateTime() {
                return 0;
            }
        };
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
}
