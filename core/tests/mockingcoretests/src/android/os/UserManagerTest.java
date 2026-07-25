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

import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_LOCKED;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNKNOWN;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNLOCKED;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNLOCKING;
import static android.os.UserManager.userLockLoggingStatusToString;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.annotation.UserIdInt;
import android.content.Context;
import android.content.res.Resources;
import android.os.UserManager.UserLockLoggingStatus;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UserManagerTest {

    private static final String TAG = UserManagerTest.class.getSimpleName();

    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    @Rule
    public final ExtendedMockitoRule extendedMockito = new ExtendedMockitoRule.Builder(this)
            .spyStatic(UserManager.class)
            .build();

    private final Context mContext = getInstrumentation().getTargetContext();
    private final @UserIdInt int mMyUserId = mContext.getUserId();

    @Mock
    private IUserManager mMockService;
    @Mock
    private Context mMockContext;
    @Mock
    private Resources mMockResources;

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
        AtomicBoolean calledFromBgThread = new AtomicBoolean(false);
        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            boolean isMain = Looper.getMainLooper().isCurrentThread();
            Log.d(TAG, "Called from " + Thread.currentThread().getName() + "; isMain=" + isMain);
            calledFromBgThread.set(!isMain);
            latch.countDown();
            return null;
        }).when(mMockService).logContextIssue(4, 8, 15, "16", "23");

        getInstrumentation()
                .runOnMainSync(() -> mUserManager.logContextIssue(4, 8, 15, "16", "23"));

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

        expectUserLockLoggingStatus(USER_LOCK_LOGGING_STATUS_UNLOCKED,
                mSpyUserManager.getUserLockLoggingStatus());
    }

    @Test
    public void testGetUserLockLoggingStatus_unlocking() {
        mockIsUserUnlockingOrUnlocked(true);

        expectUserLockLoggingStatus(USER_LOCK_LOGGING_STATUS_UNLOCKING,
                mSpyUserManager.getUserLockLoggingStatus());
    }

    @Test
    public void testGetUserLockLoggingStatus_locked() {
        expectUserLockLoggingStatus(USER_LOCK_LOGGING_STATUS_LOCKED,
                mSpyUserManager.getUserLockLoggingStatus());
    }

    @Test
    public void testGetUserLockLoggingStatus_exception() {
        mockIsUserUnlockedThrows(new RuntimeException("D'OH!"));

        expectUserLockLoggingStatus(USER_LOCK_LOGGING_STATUS_UNKNOWN,
                mSpyUserManager.getUserLockLoggingStatus());
    }

    @Test
    @DisableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_flagDisabled() {
        assertThrows(UnsupportedOperationException.class,
                () -> mUserManager.isHeadlessSystemUserLoginScreen());
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_hsuAsLoginTrue_hsuTrue() {
        mockIsHeadlessSystemUserMode(true);
        mockHsuAsLoginScreen(true);
        UserManager userManager = new UserManager(mMockContext, mMockService);

        boolean result = userManager.isHeadlessSystemUserLoginScreen();

        expect.that(result).isTrue();
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_hsuAsLoginTrue_hsuFalse() {
        mockIsHeadlessSystemUserMode(false);
        mockHsuAsLoginScreen(true);
        UserManager userManager = new UserManager(mMockContext, mMockService);

        boolean result = userManager.isHeadlessSystemUserLoginScreen();

        expect.that(result).isFalse();
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_hsuAsLoginFalse_hsuTrue() {
        mockIsHeadlessSystemUserMode(true);
        mockHsuAsLoginScreen(false);
        UserManager userManager = new UserManager(mMockContext, mMockService);

        boolean result = userManager.isHeadlessSystemUserLoginScreen();

        expect.that(result).isFalse();
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_hsuAsLoginFalse_hsuFalse() {
        mockIsHeadlessSystemUserMode(false);
        mockHsuAsLoginScreen(false);
        UserManager userManager = new UserManager(mMockContext, mMockService);

        boolean result = userManager.isHeadlessSystemUserLoginScreen();

        expect.that(result).isFalse();
    }

    private void mockIsUserUnlocked(boolean value) {
        when(mSpyUserManager.isUserUnlocked()).thenReturn(value);
    }

    private void mockIsUserUnlockedThrows(Exception e) {
        when(mSpyUserManager.isUserUnlocked()).thenThrow(e);
    }

    private void mockIsUserUnlockingOrUnlocked(@UserIdInt int userId, boolean value) {
        when(mSpyUserManager.isUserUnlockingOrUnlocked(userId)).thenReturn(value);
    }

    private void mockIsUserUnlockingOrUnlocked(boolean value) {
        mockIsUserUnlockingOrUnlocked(mMyUserId, value);
    }

    private void expectUserLockLoggingStatus(@UserLockLoggingStatus int expected,
            @UserLockLoggingStatus int actual) {
        expect.withMessage("getUserLockLoggingStatus(), where %s=%s and %s=%s)",
                expected, userLockLoggingStatusToString(expected),
                actual, userLockLoggingStatusToString(actual)).that(actual).isEqualTo(expected);
    }

    private void mockHsuAsLoginScreen(boolean value) {
        when(mMockContext.getResources()).thenReturn(mMockResources);
        when(mMockResources.getBoolean(com.android.internal.R.bool.config_hsuAsLoginScreen))
                .thenReturn(value);
    }

    private void mockIsHeadlessSystemUserMode(boolean enabled) {
        doReturn(enabled).when(UserManager::isHeadlessSystemUserMode);
    }
}
