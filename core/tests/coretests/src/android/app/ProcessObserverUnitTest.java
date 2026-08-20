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

package android.app;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ProcessObserverUnitTest {

    private static final int PID = 1;
    private static final int UID = 1000;
    private static final int PACKAGE_UID = 1000;
    private static final String PACKAGE_NAME = "pkg";
    private static final String PROCESS_NAME = "proc";

    @Test
    public void defaultMethodsShouldNotThrow() {
        ProcessObserver observer = new ProcessObserver() {};
        // Verify default no-op behavior without exception
        observer.onProcessStarted(PID, UID, PACKAGE_UID, PACKAGE_NAME, PROCESS_NAME);
        observer.onForegroundActivitiesChanged(PID, UID, true);
        observer.onForegroundServicesChanged(PID, UID, 0);
        observer.onProcessDied(PID, UID);
    }

    @Test
    public void selectiveOverridesShouldWork() {
        final boolean[] callbacksCalled = new boolean[4];
        ProcessObserver observer = new ProcessObserver() {
            @Override
            public void onProcessStarted(int pid, int processUid, int packageUid,
                    String packageName, String processName) {
                callbacksCalled[0] = true;
            }

            @Override
            public void onForegroundActivitiesChanged(int pid, int uid, boolean fg) {
                callbacksCalled[1] = true;
            }

            @Override
            public void onForegroundServicesChanged(int pid, int uid, int serviceTypes) {
                callbacksCalled[2] = true;
            }

            @Override
            public void onProcessDied(int pid, int uid) {
                callbacksCalled[3] = true;
            }
        };

        // Invoke each callback and verify that ONLY the corresponding override flag is set
        observer.onProcessStarted(PID, UID, PACKAGE_UID, PACKAGE_NAME, PROCESS_NAME);
        assertThat(callbacksCalled).isEqualTo(new boolean[] {true, false, false, false});
        Arrays.fill(callbacksCalled, false);

        observer.onForegroundActivitiesChanged(PID, UID, true);
        assertThat(callbacksCalled).isEqualTo(new boolean[] {false, true, false, false});
        Arrays.fill(callbacksCalled, false);

        observer.onForegroundServicesChanged(PID, UID, 0);
        assertThat(callbacksCalled).isEqualTo(new boolean[] {false, false, true, false});
        Arrays.fill(callbacksCalled, false);

        observer.onProcessDied(PID, UID);
        assertThat(callbacksCalled).isEqualTo(new boolean[] {false, false, false, true});
    }
}
