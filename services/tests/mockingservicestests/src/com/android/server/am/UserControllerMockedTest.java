/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static android.Manifest.permission.INTERACT_ACROSS_PROFILES;
import static android.Manifest.permission.INTERACT_ACROSS_USERS;
import static android.Manifest.permission.INTERACT_ACROSS_USERS_FULL;
import static android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON;
import static android.app.ActivityManagerInternal.ALLOW_FULL_ONLY;
import static android.app.ActivityManagerInternal.ALLOW_NON_FULL;
import static android.app.ActivityManagerInternal.ALLOW_NON_FULL_IN_PROFILE;
import static android.app.ActivityManagerInternal.ALLOW_PROFILES_OR_NON_FULL;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.UserIdInt;
import android.app.ActivityManagerInternal;
import android.app.PropertyInvalidatedCache;
import android.content.Context;
import android.content.PermissionChecker;
import android.content.pm.UserInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.UserManagerService;
import com.android.server.pm.UserManagerServiceTestHelper;
import com.android.server.wm.ActivityTaskManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;

public final class UserControllerMockedTest {
    private static final int TEST_USER_1 = 11;
    private static final int TEST_USER_2 = 12;

    private static final int USER_1A = 111;
    private static final int USER_1B = 112;
    private static final int USER_2 = 113;
    private static final int PROFILE_GROUP_1 = 5;
    private static final int PROFILE_GROUP_2 = 6;

    @Mock private Handler mHandler;
    @Mock private Handler mUiHandler;
    @Mock private ActivityManagerService mActivityManagerService;
    @Mock private Context mContext;
    @Mock private ActivityManagerInternal mActivityManagerInternal;
    @Mock private ActivityTaskManagerInternal mActivityTaskManagerInternal;

    private UserManagerService mUserManagerService;
    private UserManagerInternal mUserManagerInternal;
    private UserController mUserController;
    private UserController mSpiedUserController;
    private UserController.Injector mUserControllerInjector;
    private UserController.Injector mSpiedUserControllerInjector;

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .mockStatic(ActivityManagerService.class)
                    .mockStatic(PermissionChecker.class)
                    .build();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static void removeLocalServices() {
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
    }

    @Before
    public void setUp() throws Exception {
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        PropertyInvalidatedCache.disableForTestMode();

        final Context targetContext = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();

        removeLocalServices();

        mUserManagerService = spy(
                UserManagerServiceTestHelper.createUserManagerService(targetContext));
        mUserManagerInternal = UserManagerServiceTestHelper.getInternal(mUserManagerService);

        LocalServices.addService(ActivityManagerInternal.class, mActivityManagerInternal);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);

        final UserInfo user1a = new UserInfo(USER_1A, "user1a", 0);
        final UserInfo user1b = new UserInfo(USER_1B, "user1b", 0);
        final UserInfo user2 = new UserInfo(USER_2, "user2", 0);
        user1a.profileGroupId = PROFILE_GROUP_1;
        user1b.profileGroupId = PROFILE_GROUP_1;
        user2.profileGroupId = PROFILE_GROUP_2;
        UserManagerServiceTestHelper.putUserInfo(mUserManagerService, user1a);
        UserManagerServiceTestHelper.putUserInfo(mUserManagerService, user1b);
        UserManagerServiceTestHelper.putUserInfo(mUserManagerService, user2);

        mUserControllerInjector = new UserController.Injector(mActivityManagerService);
        mSpiedUserControllerInjector = spy(mUserControllerInjector);

        org.mockito.Mockito.doReturn(mUserManagerService).when(mSpiedUserControllerInjector)
                .getUserManager();
        org.mockito.Mockito.doReturn(mUserManagerInternal).when(mSpiedUserControllerInjector)
                .getUserManagerInternal();
        org.mockito.Mockito.doReturn(mHandler).when(mSpiedUserControllerInjector).getHandler(any());
        org.mockito.Mockito.doReturn(mUiHandler).when(mSpiedUserControllerInjector)
                .getUiHandler(any());
        doNothing().when(mSpiedUserControllerInjector)
                .setLastUserUnlockingUptime(any(long.class));
        org.mockito.Mockito.doReturn(0L).when(mSpiedUserControllerInjector)
                .getLastUserUnlockingUptime();
        when(mSpiedUserControllerInjector.getContext()).thenReturn(mContext);

        mUserController = new UserController(mSpiedUserControllerInjector);
        mSpiedUserController = spy(mUserController);
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController).switchUser(anyInt());
        org.mockito.Mockito.doReturn(false)
                .when(mSpiedUserControllerInjector).isCallerRecents(anyInt());
        when(mActivityTaskManagerInternal.isCallerRecents(anyInt())).thenReturn(false);
    }

    @After
    public void tearDown() {
        removeLocalServices();
    }

    /** Tests that current user can logout in HSUM mode when switching to system user. */
    @Test
    public void testLogoutUser_HsumAndInteractiveUser0_CanLogoutCurrentUser() {
        mockSystemUserHeadlessMode(true);
        mockCanSwitchToHeadlessSystemUser(true);
        mockCurrentUser(TEST_USER_1);

        boolean result = mSpiedUserController.logoutUser(TEST_USER_1);

        assertThat(result).isTrue();
        verify(mSpiedUserController).switchUser(UserHandle.USER_SYSTEM);
        verify(mSpiedUserController).stopUser(TEST_USER_1, false, null, null);
    }

    /** Tests that current user can logout in non-HSUM mode. */
    @Test
    public void testLogoutUser_NonHsum_CanLogoutCurrentUser() {
        mockSystemUserHeadlessMode(false);
        mockCurrentUser(TEST_USER_1);

        boolean result = mSpiedUserController.logoutUser(TEST_USER_1);

        assertThat(result).isTrue();
        verify(mSpiedUserController).switchUser(UserHandle.USER_SYSTEM);
        verify(mSpiedUserController).stopUser(TEST_USER_1, false, null, null);
    }

    /** Tests that logging out a non-current user in HSUM mode stops user without switch. */
    @Test
    public void testLogoutUser_LogoutNonCurrentUser_HsumAndInteractiveUser0_NoSwitchUser() {
        mockSystemUserHeadlessMode(true);
        mockCanSwitchToHeadlessSystemUser(true);
        mockCurrentUser(TEST_USER_1);

        boolean result = mSpiedUserController.logoutUser(TEST_USER_2);

        assertThat(result).isTrue();
        // Logout of non-current user does not need switch user, but only stop user.
        verify(mSpiedUserController, never()).switchUser(anyInt());
        verify(mSpiedUserController).stopUser(TEST_USER_2, false, null, null);
    }

    /** Tests that logging out a non-current user in non-HSUM mode stops user without switch. */
    @Test
    public void testLogoutUser_LogoutNonCurrentUser_NonHsum_NoSwitchUser() {
        mockSystemUserHeadlessMode(false);
        mockCurrentUser(TEST_USER_1);

        boolean result = mSpiedUserController.logoutUser(TEST_USER_2);

        assertThat(result).isTrue();
        // Logout of non-current user does not need switch user, but only stop user.
        verify(mSpiedUserController, never()).switchUser(anyInt());
        verify(mSpiedUserController).stopUser(TEST_USER_2, false, null, null);
    }

    /** Tests that system user cannot be logged out in HSUM mode. */
    @Test
    public void testLogoutUser_CannotLogoutSystemUser_HsumAndInteractiveUser0() {
        mockSystemUserHeadlessMode(true);
        mockCanSwitchToHeadlessSystemUser(true);
        mockCurrentUser(UserHandle.USER_SYSTEM);

        boolean result = mSpiedUserController.logoutUser(UserHandle.USER_SYSTEM);

        assertThat(result).isFalse();
        // No switch user should have happened.
        verify(mSpiedUserController, never()).switchUser(anyInt());
        verify(mSpiedUserController, never()).stopUser(anyInt(), anyBoolean(), any(), any());
    }

    /** Tests that system user cannot be logged out in non-HSUM mode. */
    @Test
    public void testLogoutUser_CannotLogoutSystemUser_NonHsum() {
        mockSystemUserHeadlessMode(false);
        mockCurrentUser(UserHandle.USER_SYSTEM);

        boolean result = mSpiedUserController.logoutUser(UserHandle.USER_SYSTEM);

        assertThat(result).isFalse();
        // No switch user should have happened.
        verify(mSpiedUserController, never()).switchUser(anyInt());
        verify(mSpiedUserController, never()).stopUser(anyInt(), anyBoolean(), any(), any());
    }

    /* ----------------------------------------------------------------------------------
     * handleIncomingUser Tests with Static ExtendedMockito Mocking
     * ---------------------------------------------------------------------------------- */

    /** Verifies that callingUserId == targetUserId returns targetUserId immediately. */
    @Test
    public void testHandleIncomingUser_sameUser_returnsUserIdImmediately() {
        final int userId = 111;
        final int callingUid = userId * UserHandle.PER_USER_RANGE + 1234;
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, userId, false,
                ALLOW_FULL_ONLY, "test_same_user", "com.example.app");

        assertThat(result).isEqualTo(userId);
    }

    /** Verifies that calls from SYSTEM_UID bypass cross-user permission checks. */
    @Test
    public void testHandleIncomingUser_systemUid_allowed() {
        final int callingUid = android.os.Process.SYSTEM_UID;
        final int targetUserId = 112;
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_FULL_ONLY, "test_system_uid", "com.example.app");

        assertThat(result).isEqualTo(targetUserId);
    }

    /** Verifies that calls from ROOT UID (0) bypass cross-user permission checks. */
    @Test
    public void testHandleIncomingUser_rootUid_allowed() {
        final int callingUid = 0;
        final int targetUserId = 112;
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_FULL_ONLY, "test_root_uid", "com.example.app");

        assertThat(result).isEqualTo(targetUserId);
    }

    /** Verifies Recents app accessing a profile in its profile group is allowed. */
    @Test
    public void testHandleIncomingUser_isCallerRecents_sameProfileGroup_allowed() {
        final int callingUserId = 111;
        final int targetUserId = 112;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        org.mockito.Mockito.doReturn(true).when(mSpiedUserControllerInjector)
                .isCallerRecents(callingUid);
        when(mActivityTaskManagerInternal.isCallerRecents(callingUid)).thenReturn(true);
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_FULL_ONLY, "test_recents", "com.example.app");

        assertThat(result).isEqualTo(targetUserId);
    }

    /** Verifies Recents app accessing a user in a different profile group is denied. */
    @Test
    public void testHandleIncomingUser_isCallerRecents_differentProfileGroup_denied() {
        final int callingUserId = 111;
        final int targetUserId = 113;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(false).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        org.mockito.Mockito.doReturn(true).when(mSpiedUserControllerInjector)
                .isCallerRecents(callingUid);
        when(mActivityTaskManagerInternal.isCallerRecents(callingUid)).thenReturn(true);
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_FULL_ONLY, "test_recents_diff_group",
                "com.example.app"));
    }

    /** Verifies INTERACT_ACROSS_USERS_SINGLETON is denied when flag is disabled. */
    @Test
    public void testHandleIncomingUser_singletonProcessPermission_flagDisabled_denied() {
        mSetFlagsRule.disableFlags(
                android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE);

        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        final int targetUserId = 112;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_FULL_ONLY,
                "test_singleton_flag_disabled", "com.example.app"));
    }

    /** Verifies INTERACT_ACROSS_USERS_SINGLETON is allowed when flag is enabled. */
    @Test
    public void testHandleIncomingUser_singletonProcessPermission_flagEnabled_allowed() {
        mSetFlagsRule.enableFlags(
                android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE);

        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        final int targetUserId = 112;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_FULL_ONLY, "test_singleton_flag_enabled", "com.example.app");

        assertThat(result).isEqualTo(targetUserId);
    }

    /** Verifies ALLOW_FULL_ONLY mode denies callers holding only INTERACT_ACROSS_USERS. */
    @Test
    public void testHandleIncomingUser_allowFullOnly_withNonFullPermission_denied() {
        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        final int targetUserId = 112;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_FULL_ONLY, "test_allow_full_only",
                "com.example.app"));
    }

    /** Verifies INTERACT_ACROSS_PROFILES allows cross-profile access for same group. */
    @Test
    public void testHandleIncomingUser_interactAcrossProfiles_preflightPermissionCheck() {
        final int callingUserId = 111;
        final int targetUserId = 112;
        final int diffGroupUserId = 113;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        org.mockito.Mockito.doReturn(false).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, diffGroupUserId);

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PermissionChecker.PERMISSION_GRANTED)
                .when(() -> PermissionChecker.checkPermissionForPreflight(
                        any(), eq(INTERACT_ACROSS_PROFILES), anyInt(), anyInt(), any()));

        // Same profile group + ALLOW_PROFILES_OR_NON_FULL + INTERACT_ACROSS_PROFILES -> allowed
        int res = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_PROFILES_OR_NON_FULL, "test_profiles", "com.example.app");
        assertThat(res).isEqualTo(targetUserId);

        // Different profile group + ALLOW_PROFILES_OR_NON_FULL -> denied
        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, diffGroupUserId, false, ALLOW_PROFILES_OR_NON_FULL, "test_profiles",
                "com.example.app"));

        // Same profile group + ALLOW_NON_FULL -> denied
        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_NON_FULL, "test_profiles",
                "com.example.app"));
    }

    /** Verifies ALLOW_NON_FULL_IN_PROFILE allows same group but denies diff group. */
    @Test
    public void testHandleIncomingUser_allowNonFullInProfile_sameVsDifferentProfileGroup() {
        final int callingUserId = 111;
        final int targetUserId = 112;
        final int diffGroupUserId = 113;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        org.mockito.Mockito.doReturn(false).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, diffGroupUserId);

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        // Same profile group -> allowed for ALLOW_NON_FULL_IN_PROFILE
        int res = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_NON_FULL_IN_PROFILE, "test_in_profile", "com.example.app");
        assertThat(res).isEqualTo(targetUserId);

        // Different profile group -> denied for ALLOW_NON_FULL_IN_PROFILE
        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, diffGroupUserId, false, ALLOW_NON_FULL_IN_PROFILE, "test_in_profile",
                "com.example.app"));
    }

    /** Verifies an unknown allowMode throws IllegalArgumentException. */
    @Test
    public void testHandleIncomingUser_unknownAllowMode_throwsIllegalArgumentException() {
        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        final int targetUserId = 112;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        var e = assertThrows(IllegalArgumentException.class,
                () -> mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                        999, "test_unknown_mode", "com.example.app"));
        assertThat(e).hasMessageThat().contains("999");
    }

    /** Verifies USER_CURRENT_OR_SELF falls back to callingUserId when denied. */
    @Test
    public void testHandleIncomingUser_userCurrentOrSelf_fallbackWhenDenied() {
        final int callingUserId = 111;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid,
                UserHandle.USER_CURRENT_OR_SELF, false, ALLOW_FULL_ONLY, "test_fallback",
                "com.example.app");

        assertThat(result).isEqualTo(callingUserId);
    }

    private static String formatUid(int uid) {
        StringBuilder sb = new StringBuilder();
        UserHandle.formatUid(sb, uid);
        return sb.toString();
    }

    /** Verifies formatted SecurityException message strings for various allowModes. */
    @Test
    public void testHandleIncomingUser_securityExceptionMessage_formatting() {
        mSetFlagsRule.disableFlags(
                android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE);

        final int callingUserId = 111;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        final int targetUserId = 113;
        final String uidStr = formatUid(callingUid);

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        // Case 1: callerPackage provided, ALLOW_FULL_ONLY
        var e1 = assertThrows(SecurityException.class,
                () -> mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                        ALLOW_FULL_ONLY, "my_operation", "com.test.package"));
        assertThat(e1).hasMessageThat().isEqualTo(
                "Permission Denial: my_operation from com.test.package asks to run as user 113 "
                        + "but is calling from uid " + uidStr
                        + "; this requires android.permission.INTERACT_ACROSS_USERS_FULL");

        // Case 2: callerPackage null, ALLOW_NON_FULL
        var e2 = assertThrows(SecurityException.class,
                () -> mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                        ALLOW_NON_FULL, "my_operation", null));
        assertThat(e2).hasMessageThat().isEqualTo(
                "Permission Denial: my_operation asks to run as user 113 but is calling from uid "
                        + uidStr + "; this requires android.permission.INTERACT_ACROSS_USERS_FULL"
                        + " or android.permission.INTERACT_ACROSS_USERS");

        // Case 3: Same profile group, ALLOW_PROFILES_OR_NON_FULL
        final int sameGroupUserId = 112;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, sameGroupUserId);
        ExtendedMockito.doReturn(PermissionChecker.PERMISSION_HARD_DENIED)
                .when(() -> PermissionChecker.checkPermissionForPreflight(
                        any(), eq(INTERACT_ACROSS_PROFILES), anyInt(), anyInt(), any()));

        var e3 = assertThrows(SecurityException.class,
                () -> mSpiedUserController.handleIncomingUser(100, callingUid, sameGroupUserId,
                        false, ALLOW_PROFILES_OR_NON_FULL, "my_operation", "com.test.package"));
        assertThat(e3).hasMessageThat().isEqualTo(
                "Permission Denial: my_operation from com.test.package asks to run as user 112 "
                        + "but is calling from uid " + formatUid(callingUid)
                        + "; this requires android.permission.INTERACT_ACROSS_USERS_FULL"
                        + " or android.permission.INTERACT_ACROSS_USERS"
                        + " or android.permission.INTERACT_ACROSS_PROFILES");
    }

    /** Verifies special user IDs (e.g. USER_ALL) are denied when allowAll is false. */
    @Test
    public void testHandleIncomingUser_specialUser_ensureNotSpecialUser() {
        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        var e = assertThrows(IllegalArgumentException.class,
                () -> mSpiedUserController.handleIncomingUser(100, callingUid, UserHandle.USER_ALL,
                        false, ALLOW_FULL_ONLY, "test_special", "com.example.app"));
        assertThat(e).hasMessageThat().contains("Call does not support special user #-1");

        int result = mSpiedUserController.handleIncomingUser(100, callingUid,
                UserHandle.USER_ALL, true, ALLOW_FULL_ONLY, "test_special", "com.example.app");
        assertThat(result).isEqualTo(UserHandle.USER_ALL);
    }

    /** Verifies USER_CURRENT converts to currentUserId when permission is granted. */
    @Test
    public void testHandleIncomingUser_userCurrent_convertsToCurrentUserId() {
        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        int currentUserId = mUserController.getCurrentUserId();

        int result = mSpiedUserController.handleIncomingUser(100, callingUid,
                UserHandle.USER_CURRENT, false, ALLOW_FULL_ONLY, "test_current",
                "com.example.app");

        assertThat(result).isEqualTo(currentUserId);
    }

    /** Verifies SHELL_UID is blocked when target user has DISALLOW_DEBUGGING_FEATURES. */
    @Test
    public void testHandleIncomingUser_shellUid_debuggingRestrictions() {
        final int shellUid = android.os.Process.SHELL_UID;
        final int targetUserId = 111;

        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        // Case 1: DISALLOW_DEBUGGING_FEATURES is set for targetUserId
        when(mUserManagerService.hasUserRestriction(
                eq(UserManager.DISALLOW_DEBUGGING_FEATURES), eq(targetUserId))).thenReturn(true);
        mUserManagerInternal.setUserRestriction(
                targetUserId, UserManager.DISALLOW_DEBUGGING_FEATURES, true);

        var e = assertThrows(SecurityException.class,
                () -> mSpiedUserController.handleIncomingUser(100, shellUid, targetUserId, false,
                        ALLOW_FULL_ONLY, "test_shell", "com.example.app"));
        assertThat(e).hasMessageThat().contains(
                "Shell does not have permission to access user " + targetUserId);

        // Case 2: DISALLOW_DEBUGGING_FEATURES is NOT set for targetUserId
        when(mUserManagerService.hasUserRestriction(
                eq(UserManager.DISALLOW_DEBUGGING_FEATURES), eq(targetUserId))).thenReturn(false);
        mUserManagerInternal.setUserRestriction(
                targetUserId, UserManager.DISALLOW_DEBUGGING_FEATURES, false);

        int result = mSpiedUserController.handleIncomingUser(100, shellUid, targetUserId, false,
                ALLOW_FULL_ONLY, "test_shell", "com.example.app");
        assertThat(result).isEqualTo(targetUserId);

        // Case 3: Non-shell UID with DISALLOW_DEBUGGING_FEATURES set -> allowed
        final int normalAppUid = 10001;
        when(mUserManagerService.hasUserRestriction(
                eq(UserManager.DISALLOW_DEBUGGING_FEATURES), eq(targetUserId))).thenReturn(true);
        mUserManagerInternal.setUserRestriction(
                targetUserId, UserManager.DISALLOW_DEBUGGING_FEATURES, true);

        int normalResult = mSpiedUserController.handleIncomingUser(100, normalAppUid, targetUserId,
                false, ALLOW_FULL_ONLY, "test_non_shell", "com.example.app");
        assertThat(normalResult).isEqualTo(targetUserId);
    }

    /** Verifies non-Recents caller in same group is denied if permissions are missing. */
    @Test
    public void testHandleIncomingUser_isCallerRecents_false_sameGroup_denied() {
        final int callingUserId = 111;
        final int targetUserId = 112;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        org.mockito.Mockito.doReturn(false).when(mSpiedUserControllerInjector)
                .isCallerRecents(callingUid);
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_FULL_ONLY, "test_recents_false",
                "com.example.app"));
    }

    /** Verifies INTERACT_ACROSS_PROFILES fails when mode is not PROFILES_OR_NON_FULL. */
    @Test
    public void testHandleIncomingUser_canInteractAcrossProfiles_wrongMode_returnsFalse() {
        final int callingUserId = 111;
        final int targetUserId = 112;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PermissionChecker.PERMISSION_GRANTED)
                .when(() -> PermissionChecker.checkPermissionForPreflight(
                        any(), eq(INTERACT_ACROSS_PROFILES), anyInt(), anyInt(), any()));

        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_NON_FULL, "test_mode_mismatch",
                "com.example.app"));
    }

    /** Verifies INTERACT_ACROSS_PROFILES fails when target is in a diff profile group. */
    @Test
    public void testHandleIncomingUser_canInteractAcrossProfiles_diffGroup_returnsFalse() {
        final int callingUserId = 111;
        final int targetUserId = 113;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(false).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PermissionChecker.PERMISSION_GRANTED)
                .when(() -> PermissionChecker.checkPermissionForPreflight(
                        any(), eq(INTERACT_ACROSS_PROFILES), anyInt(), anyInt(), any()));

        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_PROFILES_OR_NON_FULL,
                "test_diff_profile_group", "com.example.app"));
    }

    /** Verifies INTERACT_ACROSS_PROFILES fails when preflight check returns false. */
    @Test
    public void testHandleIncomingUser_canInteractAcrossProfiles_preflightFalse_returnsFalse() {
        final int callingUserId = 111;
        final int targetUserId = 112;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PermissionChecker.PERMISSION_HARD_DENIED)
                .when(() -> PermissionChecker.checkPermissionForPreflight(
                        any(), eq(INTERACT_ACROSS_PROFILES), anyInt(), anyInt(), any()));

        assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(100,
                callingUid, targetUserId, false, ALLOW_PROFILES_OR_NON_FULL, "test_preflight_false",
                "com.example.app"));
    }

    /** Verifies SecurityException for ALLOW_NON_FULL_IN_PROFILE across diff groups. */
    @Test
    public void testHandleIncomingUser_exceptionMsg_allowNonFullInProfile_diffGroup() {
        final int callingUserId = 111;
        final int targetUserId = 113;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(false).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        var e = assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(
                100, callingUid, targetUserId, false, ALLOW_NON_FULL_IN_PROFILE, "op", "com.pkg"));
        assertThat(e).hasMessageThat().isEqualTo(
                "Permission Denial: op from com.pkg asks to run as user 113 "
                        + "but is calling from uid " + formatUid(callingUid)
                        + "; this requires android.permission.INTERACT_ACROSS_USERS_FULL");
    }

    /** Verifies SecurityException message for ALLOW_NON_FULL_IN_PROFILE in same group. */
    @Test
    public void testHandleIncomingUser_exceptionMsg_allowNonFullInProfile_sameGroup_denied() {
        final int callingUserId = 111;
        final int targetUserId = 112;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(true).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        var e = assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(
                100, callingUid, targetUserId, false, ALLOW_NON_FULL_IN_PROFILE, "op", "com.pkg"));
        assertThat(e).hasMessageThat().isEqualTo(
                "Permission Denial: op from com.pkg asks to run as user 112 "
                        + "but is calling from uid " + formatUid(callingUid)
                        + "; this requires android.permission.INTERACT_ACROSS_USERS_FULL"
                        + " or android.permission.INTERACT_ACROSS_USERS");
    }

    /** Verifies SecurityException for ALLOW_PROFILES_OR_NON_FULL across diff groups. */
    @Test
    public void testHandleIncomingUser_exceptionMsg_allowProfilesOrNonFull_diffGroup() {
        final int callingUserId = 111;
        final int targetUserId = 113;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(false).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        var e = assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(
                100, callingUid, targetUserId, false, ALLOW_PROFILES_OR_NON_FULL, "op", "com.pkg"));
        assertThat(e).hasMessageThat().isEqualTo(
                "Permission Denial: op from com.pkg asks to run as user 113 "
                        + "but is calling from uid " + formatUid(callingUid)
                        + "; this requires android.permission.INTERACT_ACROSS_USERS_FULL"
                        + " or android.permission.INTERACT_ACROSS_USERS");
    }

    /** Verifies SHELL_UID with targetUserId < 0 bypasses debugging restriction check. */
    @Test
    public void testHandleIncomingUser_shellUid_targetUserBelowSystem_bypassDebugRestrictions() {
        final int shellUid = android.os.Process.SHELL_UID;
        final int targetUserId = -1;

        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        when(mUserManagerService.hasUserRestriction(
                eq(UserManager.DISALLOW_DEBUGGING_FEATURES), anyInt())).thenReturn(true);

        int result = mSpiedUserController.handleIncomingUser(100, shellUid, targetUserId, true,
                ALLOW_FULL_ONLY, "test_shell_negative", "com.example.app");

        assertThat(result).isEqualTo(targetUserId);
    }

    /** Verifies special user ID USER_NULL (-10000) throws IllegalArgumentException. */
    @Test
    public void testHandleIncomingUser_ensureNotSpecialUser_negativeUserIdOtherThanUserAll() {
        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        final int specialUserId = UserHandle.USER_NULL;

        var e = assertThrows(IllegalArgumentException.class,
                () -> mSpiedUserController.handleIncomingUser(100, callingUid, specialUserId, false,
                        ALLOW_FULL_ONLY, "test_special_null", "com.example.app"));
        assertThat(e).hasMessageThat().contains("Call does not support special user #-10000");
    }

    /** Verifies USER_CURRENT_OR_SELF fallback returns callingUserId when denied. */
    @Test
    public void testHandleIncomingUser_userCurrentOrSelf_denied_convertsToCallingUser() {
        final int callingUserId = 111;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid,
                UserHandle.USER_CURRENT_OR_SELF, false, ALLOW_FULL_ONLY,
                "test_fallback_special", "com.example.app");

        assertThat(result).isEqualTo(callingUserId);
    }

    /** Verifies USER_CURRENT resolves to system user ID when current user is system. */
    @Test
    public void testHandleIncomingUser_userCurrent_whenCurrentUserIdIsSystemUser() {
        final int callingUserId = 111;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;

        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid,
                UserHandle.USER_CURRENT, false, ALLOW_FULL_ONLY, "test_current_system",
                "com.example.app");

        assertThat(result).isEqualTo(mUserController.getCurrentUserId());
    }

    /** Direct unit testing of unsafeConvertIncomingUser symbolic conversion. */
    @Test
    public void testUnsafeConvertIncomingUser() {
        assertThat(mUserController.unsafeConvertIncomingUser(UserHandle.USER_CURRENT))
                .isEqualTo(mUserController.getCurrentUserId());
        assertThat(mUserController.unsafeConvertIncomingUser(UserHandle.USER_CURRENT_OR_SELF))
                .isEqualTo(mUserController.getCurrentUserId());
        assertThat(mUserController.unsafeConvertIncomingUser(100)).isEqualTo(100);
        assertThat(mUserController.unsafeConvertIncomingUser(UserHandle.USER_ALL))
                .isEqualTo(UserHandle.USER_ALL);
    }

    /** Direct unit testing of ensureNotSpecialUser validation. */
    @Test
    public void testEnsureNotSpecialUser() {
        // Non-negative user IDs should pass without exception
        mUserController.ensureNotSpecialUser(0);
        mUserController.ensureNotSpecialUser(10);

        // Special user IDs (< 0) should throw IllegalArgumentException
        var e1 = assertThrows(IllegalArgumentException.class,
                () -> mUserController.ensureNotSpecialUser(UserHandle.USER_ALL));
        assertThat(e1).hasMessageThat().contains("Call does not support special user #-1");

        var e2 = assertThrows(IllegalArgumentException.class,
                () -> mUserController.ensureNotSpecialUser(UserHandle.USER_NULL));
        assertThat(e2).hasMessageThat().contains("Call does not support special user #-10000");
    }

    /** Verifies USER_CURRENT throws SecurityException when permission is denied. */
    @Test
    public void testHandleIncomingUser_userCurrent_permissionDenied_throwsSecurityException() {
        final int callingUserId = 111;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        var e = assertThrows(SecurityException.class, () -> mSpiedUserController.handleIncomingUser(
                100, callingUid, UserHandle.USER_CURRENT, false, ALLOW_FULL_ONLY,
                "test_current_denied", "com.example.app"));

        assertThat(e).hasMessageThat().contains(
                "Permission Denial: test_current_denied from com.example.app asks to run as user ");
    }

    /** Verifies ROOT UID with USER_ALL is allowed when allowAll is true. */
    @Test
    public void testHandleIncomingUser_rootUid_specialUserAllowedWhenAllowAll() {
        final int callingUid = 0;

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, UserHandle.USER_ALL,
                true, ALLOW_FULL_ONLY, "test_root_user_all", "com.example.app");

        assertThat(result).isEqualTo(UserHandle.USER_ALL);
    }

    /** Verifies converted target matching calling user is allowed without permissions. */
    @Test
    public void testHandleIncomingUser_convertedTargetEqualsCallingUser_allowed() {
        final int currentUserId = mUserController.getCurrentUserId();
        final int callingUid = currentUserId * UserHandle.PER_USER_RANGE + 1234;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        anyString(), anyInt(), anyInt(), anyInt(), anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid,
                UserHandle.USER_CURRENT_OR_SELF, false, ALLOW_FULL_ONLY,
                "test_converted_equal", "com.example.app");

        assertThat(result).isEqualTo(currentUserId);
    }

    /** Verifies SYSTEM_UID with USER_ALL is denied when allowAll is false. */
    @Test
    public void testHandleIncomingUser_systemUid_specialUserDeniedWhenAllowAllFalse() {
        final int callingUid = android.os.Process.SYSTEM_UID;

        var e = assertThrows(IllegalArgumentException.class,
                () -> mSpiedUserController.handleIncomingUser(100, callingUid, UserHandle.USER_ALL,
                        false, ALLOW_FULL_ONLY, "test_system_special", "com.example.app"));

        assertThat(e).hasMessageThat().contains("Call does not support special user #-1");
    }

    /** Verifies vanilla INTERACT_ACROSS_USERS is allowed for ALLOW_NON_FULL mode. */
    @Test
    public void testHandleIncomingUser_vanillaInteractAcrossUsers_allowNonFull_allowed() {
        final int callingUid = 111 * UserHandle.PER_USER_RANGE + 1234;
        final int targetUserId = 112;

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_NON_FULL, "test_vanilla_non_full", "com.example.app");

        assertThat(result).isEqualTo(targetUserId);
    }

    /** Verifies vanilla INTERACT_ACROSS_USERS is allowed for PROFILES_OR_NON_FULL mode. */
    @Test
    public void testHandleIncomingUser_vanillaInteractAcrossUsers_allowProfilesOrNonFull_allowed() {
        final int callingUserId = 111;
        final int targetUserId = 113;
        final int callingUid = callingUserId * UserHandle.PER_USER_RANGE + 1234;
        org.mockito.Mockito.doReturn(false).when(mSpiedUserController)
                .isSameProfileGroup(callingUserId, targetUserId);

        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_FULL), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_DENIED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS_SINGLETON), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));
        ExtendedMockito.doReturn(PERMISSION_GRANTED)
                .when(() -> ActivityManagerService.checkComponentPermission(
                        eq(INTERACT_ACROSS_USERS), anyInt(), anyInt(), anyInt(),
                        anyBoolean()));

        int result = mSpiedUserController.handleIncomingUser(100, callingUid, targetUserId, false,
                ALLOW_PROFILES_OR_NON_FULL, "test_vanilla_profiles_non_full", "com.example.app");

        assertThat(result).isEqualTo(targetUserId);
    }

    private void mockCurrentUser(@UserIdInt int userId) {
        when(mSpiedUserController.getCurrentUserId()).thenReturn(userId);
    }

    private void mockCanSwitchToHeadlessSystemUser(boolean canSwitch) {
        org.mockito.Mockito.doReturn(canSwitch).when(mUserManagerService)
                .canSwitchToHeadlessSystemUser();
    }

    private void mockSystemUserHeadlessMode(boolean headless) {
        when(mSpiedUserControllerInjector.isHeadlessSystemUserMode()).thenReturn(headless);
        org.mockito.Mockito.doReturn(headless).when(mUserManagerService)
                .isHeadlessSystemUserMode();
        UserInfo sysInfo = new UserInfo(UserHandle.USER_SYSTEM,
                "User" + UserHandle.USER_SYSTEM, /* iconPath= */ null,
                headless ? UserInfo.FLAG_SYSTEM : UserInfo.FLAG_FULL | UserInfo.FLAG_SYSTEM,
                headless
                    ? UserManager.USER_TYPE_SYSTEM_HEADLESS : UserManager.USER_TYPE_FULL_SYSTEM);
        when(mUserManagerService.getUserInfo(eq(UserHandle.USER_SYSTEM))).thenReturn(sysInfo);
    }
}
