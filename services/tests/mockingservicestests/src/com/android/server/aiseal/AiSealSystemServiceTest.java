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

package com.android.server.aiseal;

import static org.mockito.Mockito.*;

import android.content.Context;
import android.os.IBinder;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.aiseal.IAiSealInternalService;
import com.android.server.SystemService.TargetUser;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class AiSealSystemServiceTest {
    private static final int MOCK_USER_ID = 10;

    @Mock private Context mContext;
    @Mock private IAiSealInternalService mAiSealInternalService;
    @Mock private TargetUser mMockUser;

    private TestAiSealSystemService mService;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mAiSealInternalService.asBinder()).thenReturn(mock(IBinder.class));
        mService = new TestAiSealSystemService(mContext);
        mService.registerAiSealInternalService(mAiSealInternalService);
        when(mMockUser.getUserIdentifier()).thenReturn(MOCK_USER_ID);
    }

    @Test
    public void testNotifyUserUnlockingLocked() throws Exception {
        int userId = 10;

        synchronized (AiSealSystemService.sLock) {
            mService.onStart();
            mService.onUserUnlocking(mMockUser);
        }

        verify(mAiSealInternalService).onUserUnlocking(eq(userId), anyString());
    }

    @Test
    public void testNotifyUserUnlockingLocked_SuccessOn2ndAttempt() throws Exception {
        int userId = 10;

        // Fail on first attempt, succeed on second
        doThrow(new RuntimeException("Fail 1"))
                .doNothing()
                .when(mAiSealInternalService)
                .onUserUnlocking(eq(userId), anyString());

        synchronized (AiSealSystemService.sLock) {
            mService.onStart();
            mService.onUserUnlocking(mMockUser);
        }

        verify(mAiSealInternalService, times(2)).onUserUnlocking(eq(userId), anyString());
    }

    @Test
    public void testNotifyUserUnlockingLocked_SuccessOn5thAttempt_DeletesData() throws Exception {
        int userId = 10;

        // Fail on first 4 attempts (handling Phase 1 failure), succeed on 5th (1st attempt of Phase
        // 2)
        doThrow(new RuntimeException("Fail 1"))
                .doThrow(new RuntimeException("Fail 2"))
                .doThrow(new RuntimeException("Fail 3"))
                .doThrow(new RuntimeException("Fail 4"))
                .doNothing()
                .when(mAiSealInternalService)
                .onUserUnlocking(eq(userId), anyString());

        synchronized (AiSealSystemService.sLock) {
            mService.onStart();
            mService.onUserUnlocking(mMockUser);
        }

        // Verify 5 attempts happened
        verify(mAiSealInternalService, times(5)).onUserUnlocking(eq(userId), anyString());
        // Verify onUserRemoved was called due to Phase 1 failure
        verify(mAiSealInternalService).onUserRemoved(eq(userId));
    }

    @Test
    public void testNotifyUserUnlockingLocked_AlwaysFails_GivesUp() throws Exception {
        int userId = 10;

        // Always fail
        doThrow(new RuntimeException("Fail"))
                .when(mAiSealInternalService)
                .onUserUnlocking(eq(userId), anyString());

        synchronized (AiSealSystemService.sLock) {
            mService.onStart();
            mService.onUserUnlocking(mMockUser);
        }

        // Verify 8 attempts happened (4 in Phase 1, 4 in Phase 2)
        verify(mAiSealInternalService, times(8)).onUserUnlocking(eq(userId), anyString());
        // Verify onUserRemoved was called due to Phase 1 failure
        verify(mAiSealInternalService).onUserRemoved(eq(userId));
    }

    @Test
    public void testUserUnlockingBeforeRegistration_NotifiesOnRegistration() throws Exception {
        TestAiSealSystemService service = new TestAiSealSystemService(mContext);
        synchronized (AiSealSystemService.sLock) {
            service.onUserUnlocking(mMockUser);
            verify(mAiSealInternalService, never()).onUserUnlocking(eq(MOCK_USER_ID), anyString());
            service.registerAiSealInternalService(mAiSealInternalService);
        }
        verify(mAiSealInternalService).onUserUnlocking(eq(MOCK_USER_ID), anyString());
    }

    // Test subclass to inject mocks
    private class TestAiSealSystemService extends AiSealSystemService {
        TestAiSealSystemService(Context context) {
            super(context);
        }

        @Override
        protected void publishService(String name, IBinder service) {
            // Don't call real ServiceManager from tests
        }

        @Override
        protected void postDelayed(Runnable r, long delayMillis) {
            r.run(); // Immediate execution to bypass thread delays in tests
        }
    }
}
