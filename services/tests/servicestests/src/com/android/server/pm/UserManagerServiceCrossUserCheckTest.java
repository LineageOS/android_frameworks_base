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

package com.android.server.pm;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.PropertyInvalidatedCache;
import android.content.pm.UserInfo;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link UserManagerService} cross-user permission check engine and
 * {@link UserManagerInternal#CrossUserAccessMode} / {@link UserManagerInternal#CrossUserCheckFlags}.
 */
@Presubmit
@RunWith(AndroidJUnit4.class)
public class UserManagerServiceCrossUserCheckTest {

    private UserManagerService mUserManagerService;
    private UserManagerInternal mUserManagerInternal;
    private ActivityManagerInternal mActivityManagerInternal;

    private static final int CALLING_PID = 1234;
    // Use an unallocated 3rd-party UID that is guaranteed to lack platform cross-user permissions
    private static final int UNPRIVILEGED_APP_ID = 34567;
    private static final int USER_0_UID = UserHandle.getUid(0, UNPRIVILEGED_APP_ID);
    private static final int TARGET_USER_ID = 10;
    private static final String CALLER_PKG = "com.android.test.unprivileged.app";

    @Before
    public void setup() throws Exception {
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        PropertyInvalidatedCache.disableForTestMode();

        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        mActivityManagerInternal = mock(ActivityManagerInternal.class);
        when(mActivityManagerInternal.getCurrentUserId())
                .thenReturn(ActivityManager.getCurrentUser());
        LocalServices.addService(ActivityManagerInternal.class, mActivityManagerInternal);

        LocalServices.removeServiceForTest(UserManagerInternal.class);
        mUserManagerService = new UserManagerService(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        mUserManagerService.putUserInfo(
                new UserInfo(ActivityManager.getCurrentUser(), "Current User", 0));
        mUserManagerService.putUserInfo(
                new UserInfo(TARGET_USER_ID, "Target User", 0));

        mUserManagerInternal = LocalServices.getService(UserManagerInternal.class);
    }

    @After
    public void teardown() throws Exception {
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
    }

    @Test
    public void testSameUser_withoutFlag_isAuthorized() {
        boolean authorized = mUserManagerInternal.isValidCrossUserCall(
                CALLING_PID,
                USER_0_UID,
                0 /* targetUserId */,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_NONE,
                CALLER_PKG);
        assertThat(authorized).isTrue();
    }

    @Test
    public void testRootAndSystemUid_isAuthorized() {
        boolean rootAuthorized = mUserManagerInternal.isValidCrossUserCall(
                CALLING_PID,
                Process.ROOT_UID,
                TARGET_USER_ID,
                UserManagerInternal.ACCESS_MODE_IAU_FULL_ONLY,
                UserManagerInternal.FLAG_NONE,
                CALLER_PKG);
        assertThat(rootAuthorized).isTrue();

        boolean systemAuthorized = mUserManagerInternal.isValidCrossUserCall(
                CALLING_PID,
                Process.SYSTEM_UID,
                TARGET_USER_ID,
                UserManagerInternal.ACCESS_MODE_IAU_FULL_ONLY,
                UserManagerInternal.FLAG_NONE,
                CALLER_PKG);
        assertThat(systemAuthorized).isTrue();
    }

    @Test
    public void testSpecialUser_withoutAllowAll_isDenied() {
        boolean authorized = mUserManagerInternal.isValidCrossUserCall(
                CALLING_PID,
                USER_0_UID,
                UserHandle.USER_ALL /* -1 */,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_NONE,
                CALLER_PKG);
        assertThat(authorized).isFalse();
    }

    @Test
    public void testSpecialUser_withAllowAll_forRoot_isAuthorized() {
        boolean authorized = mUserManagerInternal.isValidCrossUserCall(
                CALLING_PID,
                Process.ROOT_UID,
                UserHandle.USER_ALL /* -1 */,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_ALLOW_ALL,
                CALLER_PKG);
        assertThat(authorized).isTrue();
    }

    @Test
    public void testEnforce_specialUser_unauthorized_throwsSecurityException() {
        SecurityException thrown = assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.enforceCrossUserCallPermission(
                    CALLING_PID,
                    USER_0_UID,
                    UserHandle.USER_ALL,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_NONE,
                    "testOperation",
                    CALLER_PKG);
        });
        assertThat(thrown).hasMessageThat().contains("Permission Denial: testOperation");
    }

    @Test
    public void testEnforce_crossUserUnauthorized_throwsSecurityExceptionWithDiagnostic() {
        SecurityException thrown = assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.enforceCrossUserCallPermission(
                    CALLING_PID,
                    USER_0_UID,
                    TARGET_USER_ID,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_NONE,
                    "getAccounts",
                    CALLER_PKG);
        });

        assertThat(thrown).hasMessageThat().contains("Permission Denial: getAccounts");
        assertThat(thrown).hasMessageThat().contains("from " + CALLER_PKG);
        assertThat(thrown).hasMessageThat().contains("asks to run as user 10");
        assertThat(thrown).hasMessageThat().contains("; this requires ");
        assertThat(thrown).hasMessageThat().contains("INTERACT_ACROSS_USERS");
    }

    @Test
    public void testEnforce_fullOnlyMode_throwsSecurityExceptionIndicatingFullRequired() {
        SecurityException thrown = assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.enforceCrossUserCallPermission(
                    CALLING_PID,
                    USER_0_UID,
                    TARGET_USER_ID,
                    UserManagerInternal.ACCESS_MODE_IAU_FULL_ONLY,
                    UserManagerInternal.FLAG_NONE,
                    "removeUser",
                    CALLER_PKG);
        });

        assertThat(thrown).hasMessageThat().contains(
                "; this requires android.permission.INTERACT_ACROSS_USERS_FULL");
    }

    @Test
    public void testEnforce_shellDebuggingRestricted_throwsSecurityExceptionWithCallers() {
        mUserManagerService.setUserRestriction(
                UserManager.DISALLOW_DEBUGGING_FEATURES, true, TARGET_USER_ID);

        SecurityException thrown = assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.enforceCrossUserCallPermission(
                    CALLING_PID,
                    Process.SHELL_UID,
                    TARGET_USER_ID,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_NONE,
                    "shellCommand",
                    null);
        });

        assertThat(thrown).hasMessageThat().contains(
                "Shell does not have permission to access user 10");
    }

    @Test
    public void testEnforce_shellDebuggingRestricted_withBypassFlag_isAuthorized() {
        mUserManagerService.setUserRestriction(
                UserManager.DISALLOW_DEBUGGING_FEATURES, true, TARGET_USER_ID);

        boolean authorized = mUserManagerInternal.isValidCrossUserCall(
                CALLING_PID,
                Process.SHELL_UID,
                TARGET_USER_ID,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_BYPASS_SHELL_DEBUGGING_RESTRICTIONS,
                null);
        assertThat(authorized).isTrue();
    }

    @Test
    public void testSameUser_withRequirePermissionFlag_isDeniedWhenLackingPermission() {
        boolean authorized = mUserManagerInternal.isValidCrossUserCall(
                CALLING_PID,
                USER_0_UID,
                0 /* targetUserId == callingUserId */,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_REQUIRE_PERMISSION_EVEN_SAME_USER,
                CALLER_PKG);
        assertThat(authorized).isFalse();
    }

    @Test
    public void testEnforce_fullOrSingletonMode_throwsSecurityExceptionIndicatingFullOrSingleton() {
        SecurityException thrown = assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.enforceCrossUserCallPermission(
                    CALLING_PID,
                    USER_0_UID,
                    TARGET_USER_ID,
                    UserManagerInternal.ACCESS_MODE_IAU_FULL_OR_SINGLETON,
                    UserManagerInternal.FLAG_NONE,
                    "elevatedOperation",
                    CALLER_PKG);
        });

        assertThat(thrown).hasMessageThat().contains(
                "; this requires android.permission.INTERACT_ACROSS_USERS_FULL");
        if (android.multiuser.Flags.singletonProcessPermissionFeature()) {
            assertThat(thrown).hasMessageThat().contains(
                    "or android.permission.INTERACT_ACROSS_USERS_SINGLETON");
        }
    }

    @Test
    public void testEnforce_unauthorizedWithInvalidAccessMode_throwsSecurityException() {
        SecurityException thrown = assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.enforceCrossUserCallPermission(
                    CALLING_PID,
                    USER_0_UID,
                    TARGET_USER_ID,
                    99 /* invalid accessMode */,
                    UserManagerInternal.FLAG_NONE,
                    "testOp",
                    CALLER_PKG);
        });
        assertThat(thrown).hasMessageThat().contains("Permission Denial: testOp");
    }

    @Test
    public void testResolveIncomingUser_sameUser_returnsCallingUser() {
        int resolvedUser = mUserManagerInternal.resolveIncomingUser(
                CALLING_PID,
                USER_0_UID,
                0 /* targetUserId == callingUserId */,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_NONE,
                "testOp",
                CALLER_PKG);
        assertThat(resolvedUser).isEqualTo(0);
    }

    @Test
    public void testResolveIncomingUser_userCurrent_forRoot_resolvesToCurrentUser() {
        int resolvedUser = mUserManagerInternal.resolveIncomingUser(
                CALLING_PID,
                Process.ROOT_UID,
                UserHandle.USER_CURRENT,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_NONE,
                "testOp",
                CALLER_PKG);
        assertThat(resolvedUser).isEqualTo(ActivityManager.getCurrentUser());
    }

    @Test
    public void testResolveIncomingUser_userCurrent_unauthorized_throwsSecurityException() {
        // Use a caller UID from a non-current user so USER_CURRENT is guaranteed to be a
        // cross-user call (e.g. caller User 10 -> USER_CURRENT User 0) on any test user.
        final int currentUserId = ActivityManager.getCurrentUser();
        final int nonCurrentUserId = currentUserId == 0 ? TARGET_USER_ID : 0;
        final int nonCurrentUid = UserHandle.getUid(nonCurrentUserId, UNPRIVILEGED_APP_ID);

        assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.resolveIncomingUser(
                    CALLING_PID,
                    nonCurrentUid,
                    UserHandle.USER_CURRENT,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_NONE,
                    "testOp",
                    CALLER_PKG);
        });
    }

    @Test
    public void testResolveIncomingUser_userCurrentOrSelf_unauthorized_fallsBackToSelf() {
        // Use a caller UID from a non-current user so access to USER_CURRENT is unauthorized and
        // exercises the fallback path returning the caller's own user ID.
        final int currentUserId = ActivityManager.getCurrentUser();
        final int nonCurrentUserId = currentUserId == 0 ? TARGET_USER_ID : 0;
        final int nonCurrentUid = UserHandle.getUid(nonCurrentUserId, UNPRIVILEGED_APP_ID);

        int resolvedUser = mUserManagerInternal.resolveIncomingUser(
                CALLING_PID,
                nonCurrentUid,
                UserHandle.USER_CURRENT_OR_SELF,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_NONE,
                "testOp",
                CALLER_PKG);
        assertThat(resolvedUser).isEqualTo(nonCurrentUserId);
    }

    @Test
    public void testResolveIncomingUser_userCurrentOrSelf_forRoot_resolvesToCurrentUser() {
        int resolvedUser = mUserManagerInternal.resolveIncomingUser(
                CALLING_PID,
                Process.ROOT_UID,
                UserHandle.USER_CURRENT_OR_SELF,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_NONE,
                "testOp",
                CALLER_PKG);
        assertThat(resolvedUser).isEqualTo(ActivityManager.getCurrentUser());
    }

    @Test
    public void testResolveIncomingUser_userAll_withAllowAll_forRoot_returnsUserAll() {
        int resolvedUser = mUserManagerInternal.resolveIncomingUser(
                CALLING_PID,
                Process.ROOT_UID,
                UserHandle.USER_ALL,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_ALLOW_ALL,
                "testOp",
                CALLER_PKG);
        assertThat(resolvedUser).isEqualTo(UserHandle.USER_ALL);
    }

    @Test
    public void testResolveIncomingUser_userAll_withoutAllowAll_throwsIllegalArgumentException() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> {
            mUserManagerInternal.resolveIncomingUser(
                    CALLING_PID,
                    Process.ROOT_UID,
                    UserHandle.USER_ALL,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_NONE,
                    "testOp",
                    CALLER_PKG);
        });
        assertThat(thrown).hasMessageThat().contains("Call does not support special user #-1");
    }

    @Test
    public void testResolveIncomingUser_userNull_withAllowAll_forRoot_returnsUserNull() {
        int resolvedUser = mUserManagerInternal.resolveIncomingUser(
                CALLING_PID,
                Process.ROOT_UID,
                UserHandle.USER_NULL,
                UserManagerInternal.ACCESS_MODE_IAU_ANY,
                UserManagerInternal.FLAG_ALLOW_ALL,
                "testOp",
                CALLER_PKG);
        assertThat(resolvedUser).isEqualTo(UserHandle.USER_NULL);
    }

    @Test
    public void testResolveIncomingUser_userNull_withoutAllowAll_throwsIllegalArgumentException() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> {
            mUserManagerInternal.resolveIncomingUser(
                    CALLING_PID,
                    Process.ROOT_UID,
                    UserHandle.USER_NULL,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_NONE,
                    "testOp",
                    CALLER_PKG);
        });
        assertThat(thrown).hasMessageThat().contains("Call does not support special user #-10000");
    }

    @Test
    public void testResolveIncomingUser_userAll_unauthorized_throwsSecurityException() {
        assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.resolveIncomingUser(
                    CALLING_PID,
                    USER_0_UID,
                    UserHandle.USER_ALL,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_NONE,
                    "testOp",
                    CALLER_PKG);
        });

        assertThrows(SecurityException.class, () -> {
            mUserManagerInternal.resolveIncomingUser(
                    CALLING_PID,
                    USER_0_UID,
                    UserHandle.USER_ALL,
                    UserManagerInternal.ACCESS_MODE_IAU_ANY,
                    UserManagerInternal.FLAG_ALLOW_ALL,
                    "testOp",
                    CALLER_PKG);
        });
    }
}
