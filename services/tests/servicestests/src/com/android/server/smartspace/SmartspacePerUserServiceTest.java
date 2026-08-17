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

package com.android.server.smartspace;

import static com.google.common.truth.Truth.assertThat;

import android.app.smartspace.SmartspaceConfig;
import android.app.smartspace.SmartspaceSessionId;
import android.content.Context;
import android.os.Binder;
import android.os.UserHandle;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import com.android.internal.annotations.GuardedBy;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;

/**
 * Unit tests for {@link SmartspacePerUserService}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class SmartspacePerUserServiceTest {

    private SmartspaceManagerService mMaster;
    private final Object mLock = new Object();
    private Context mContext;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mMaster = new SmartspaceManagerService(mContext);
    }

    @Test
    public void testOnPackageUpdated_withNullRemoteServiceAndNoSessions_doesNotRebind() {
        TestSmartspacePerUserService service = new TestSmartspacePerUserService(
                mMaster, mLock, 0);

        assertThat(service.mGetRemoteServiceCalled).isFalse();

        // Call onPackageUpdatedLocked when mRemoteService is null and zero sessions exist
        synchronized (service.mLock) {
            service.onPackageUpdatedLocked();
        }

        // Verify that destroyAndRebindRemoteService() early returns on null mRemoteService
        // when no active sessions exist
        assertThat(service.mGetRemoteServiceCalled).isFalse();
    }

    @Test
    public void testOnPackageUpdated_withNullRemoteServiceAndActiveSession_rebindsRemoteService() {
        TestSmartspacePerUserService service = new TestSmartspacePerUserService(
                mMaster, mLock, 0, Mockito.mock(RemoteSmartspaceService.class));

        SmartspaceSessionId sessionId = new SmartspaceSessionId("test_session",
                new UserHandle(0));
        SmartspaceConfig config = new SmartspaceConfig.Builder(mContext, "test").build();

        synchronized (service.mLock) {
            // 1. Create a session via public API so mSessionInfos is not empty
            service.onCreateSmartspaceSessionLocked(config, sessionId, new Binder());
            assertThat(service.mGetRemoteServiceCalled).isTrue();

            // 2. Simulate remote service death setting mRemoteService to null
            service.mRemoteServiceForTest = null;
            service.onServiceDied(null);
            service.mGetRemoteServiceCalled = false;

            // 3. Call onPackageUpdatedLocked
            service.onPackageUpdatedLocked();
        }

        // Verify that destroyAndRebindRemoteService() does not early return on null mRemoteService
        // when active sessions exist
        assertThat(service.mGetRemoteServiceCalled).isTrue();
    }

    private static class TestSmartspacePerUserService extends SmartspacePerUserService {
        boolean mGetRemoteServiceCalled = false;
        RemoteSmartspaceService mRemoteServiceForTest = null;

        TestSmartspacePerUserService(SmartspaceManagerService master, Object lock,
                int userId) {
            super(master, lock, userId);
        }

        TestSmartspacePerUserService(SmartspaceManagerService master, Object lock,
                int userId, RemoteSmartspaceService remoteService) {
            super(master, lock, userId);
            mRemoteServiceForTest = remoteService;
        }

        @Override
        @GuardedBy("mLock")
        RemoteSmartspaceService getRemoteServiceLocked() {
            mGetRemoteServiceCalled = true;
            return mRemoteServiceForTest;
        }
    }
}
