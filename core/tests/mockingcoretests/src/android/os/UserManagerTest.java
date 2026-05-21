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
package android.os;

import static android.os.UserManager.userLockLoggingStatusToString;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_LOCKED;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNKNOWN;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNLOCKED;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNLOCKING;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.annotation.UserIdInt;
import android.content.Context;
import android.util.Log;

import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UserManagerTest {

    private static final String TAG = UserManagerTest.class.getSimpleName();

    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final MockitoRule mocks = MockitoJUnit.rule();

    private final Context mContext = getInstrumentation().getTargetContext();
    private final @UserIdInt int mMyUserId = mContext.getUserId();

    @Mock
    private IUserManager mMockService;

    private UserManager mUserManager;

    // Used for testing static methods that require a UserManager instance
    private UserManager mSpyUserManager;

    @Before
    public void setFixtures() {
        mUserManager = new UserManager(mContext, mMockService);
        mSpyUserManager = spy(mUserManager);
    }

    @Test
    public void testLogContextIssue_calledOnBgThread() throws Exception {
        String caller = "Stevie Wonder";
        AtomicBoolean calledFromBgThread = new AtomicBoolean(false);
        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            boolean isMain = Looper.getMainLooper().isCurrentThread();
            Log.d(TAG, "Called from " + Thread.currentThread().getName() + "; isMain=" + isMain);
            calledFromBgThread.set(!isMain);
            latch.countDown();
            return null;
        }).when(mMockService).logUserlessContextCallFromSystemProcess(mContext.getPackageName(),
                caller);

        getInstrumentation()
                .runOnMainSync(() -> mUserManager.logUserlessContextCallFromSystemProcess(caller));

        assertWithMessage("service called ")
                .that(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("called from background thread")
                .that(calledFromBgThread.get()).isTrue();
    }

    @Test
    public void testUserLockLoggingStatusToString() {
        expect.that(userLockLoggingStatusToString(USER_LOCK_LOGGING_STATUS_UNKNOWN))
                .isEqualTo("UNKNOWN");
        expect.that(userLockLoggingStatusToString(USER_LOCK_LOGGING_STATUS_LOCKED))
                .isEqualTo("LOCKED");
        expect.that(userLockLoggingStatusToString(USER_LOCK_LOGGING_STATUS_UNLOCKING))
                .isEqualTo("UNLOCKING");
        expect.that(userLockLoggingStatusToString(USER_LOCK_LOGGING_STATUS_UNLOCKED))
                .isEqualTo("UNLOCKED");
        expect.that(userLockLoggingStatusToString(666))
                .isEqualTo("USER_LOCK_LOGGING_STATUS_666");
    }

    @Test
    public void testGetUserLockLoggingStatus_unlocked() {
        mockIsUserUnlocked(true);

        expect.that(mSpyUserManager.getUserLockLoggingStatus())
                .isEqualTo(USER_LOCK_LOGGING_STATUS_UNLOCKED);
    }

    @Test
    public void testGetUserLockLoggingStatus_unlocking() {
        mockIsUserUnlocked(false);
        mockIsUserUnlockingOrUnlocked(mMyUserId, true);

        expect.that(mSpyUserManager.getUserLockLoggingStatus())
                .isEqualTo(USER_LOCK_LOGGING_STATUS_UNLOCKING);
    }

    @Test
    public void testGetUserLockLoggingStatus_locked() {
        mockIsUserUnlocked(false);
        mockIsUserUnlockingOrUnlocked(mMyUserId, false);

        expect.that(mSpyUserManager.getUserLockLoggingStatus())
                .isEqualTo(USER_LOCK_LOGGING_STATUS_LOCKED);
    }

    @Test
    public void testGetUserLockLoggingStatus_exception() {
        when(mSpyUserManager.isUserUnlocked()).thenThrow(new RuntimeException("D'OH!"));

        expect.that(mSpyUserManager.getUserLockLoggingStatus())
                .isEqualTo(USER_LOCK_LOGGING_STATUS_UNKNOWN);
    }

    private void mockIsUserUnlocked(boolean value) {
        when(mSpyUserManager.isUserUnlocked()).thenReturn(value);
    }

    private void mockIsUserUnlockingOrUnlocked(@UserIdInt int userId, boolean value) {
        when(mSpyUserManager.isUserUnlockingOrUnlocked(userId)).thenReturn(value);
    }
}
