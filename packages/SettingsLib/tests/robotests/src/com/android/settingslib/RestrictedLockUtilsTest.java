/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.settingslib;

import static android.app.admin.DevicePolicyManager.EXTRA_RESTRICTION;
import static android.app.admin.DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_NONE;
import static android.app.admin.DevicePolicyManager.KEYGUARD_DISABLE_FINGERPRINT;
import static android.app.admin.DevicePolicyManager.KEYGUARD_DISABLE_REMOTE_INPUT;
import static android.app.admin.DevicePolicyManager.KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS;
import static android.app.admin.DpcAuthority.DPC_AUTHORITY;
import static android.security.advancedprotection.AdvancedProtectionManager.ADVANCED_PROTECTION_SYSTEM_ENTITY;

import static com.android.settingslib.RestrictedLockUtils.EnforcedAdmin;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.Authority;
import android.app.admin.DeviceAdminAuthority;
import android.app.admin.DevicePolicyIdentifiers;
import android.app.admin.DevicePolicyManager;
import android.app.admin.EnforcingAdmin;
import android.app.admin.PolicyEnforcementInfo;
import android.app.admin.PolicyIdentifier;
import android.app.admin.RoleAuthority;
import android.app.admin.SystemAuthority;
import android.app.admin.UnknownAuthority;
import android.app.admin.flags.Flags;
import android.app.admin.policy.DeviceConnectivityManagement;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.net.wifi.SoftApConfiguration;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class RestrictedLockUtilsTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Mock
    private Context mContext;
    @Mock
    private DevicePolicyManager mDevicePolicyManager;
    @Mock
    private UserManager mUserManager;
    @Mock
    private PackageManager mPackageManager;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private RestrictedLockUtilsInternal.Proxy mProxy;

    private final int mUserId = 194;
    private final int mProfileId = 160;
    private final String mPackage = "test.pkg";
    private final ComponentName mAdmin1 = new ComponentName("admin1", "admin1class");
    private final ComponentName mAdmin2 = new ComponentName("admin2", "admin2class");

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        when(mContext.getSystemService(Context.DEVICE_POLICY_SERVICE))
                .thenReturn(mDevicePolicyManager);
        when(mContext.getSystemService(DevicePolicyManager.class))
                .thenReturn(mDevicePolicyManager);
        when(mContext.getSystemService(Context.USER_SERVICE))
                .thenReturn(mUserManager);
        when(mContext.getSystemService(UserManager.class)).thenReturn(mUserManager);
        when(mContext.getPackageManager())
                .thenReturn(mPackageManager);

        RestrictedLockUtilsInternal.sProxy = mProxy;
    }

    @RequiresFlagsDisabled(android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkIfRestrictionEnforced_getEnforcingAdminExists() {
        UserManager.EnforcingUser enforcingUser = new UserManager.EnforcingUser(mUserId,
                UserManager.RESTRICTION_SOURCE_PROFILE_OWNER);
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;
        final EnforcingAdmin enforcingAdmin = new EnforcingAdmin(mPackage,
                UnknownAuthority.UNKNOWN_AUTHORITY, UserHandle.of(mUserId), mAdmin1);

        when(mUserManager.getUserRestrictionSources(userRestriction,
                UserHandle.of(mUserId)))
                .thenReturn(Collections.singletonList(enforcingUser));
        when(mDevicePolicyManager.getEnforcingAdmin(mUserId, userRestriction))
                .thenReturn(enforcingAdmin);

        EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal.checkIfRestrictionEnforced(
                mContext, userRestriction, mUserId);

        assertThat(enforcedAdmin).isNotNull();
        assertThat(enforcedAdmin.enforcedRestriction).isEqualTo(userRestriction);
        assertThat(enforcedAdmin.component).isEqualTo(enforcingAdmin.getComponentName());
        assertThat(enforcedAdmin.user).isEqualTo(enforcingAdmin.getUserHandle());
    }

    @RequiresFlagsDisabled(android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkIfRestrictionEnforced_getEnforcingAdminReturnsNull_deviceOwner()
            throws PackageManager.NameNotFoundException {
        UserManager.EnforcingUser enforcingUser = new UserManager.EnforcingUser(mUserId,
                UserManager.RESTRICTION_SOURCE_DEVICE_OWNER);
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        when(mUserManager.getUserRestrictionSources(userRestriction,
                UserHandle.of(mUserId)))
                .thenReturn(Collections.singletonList(enforcingUser));
        when(mDevicePolicyManager.getEnforcingAdmin(mUserId, userRestriction))
                .thenReturn(null);
        when(mContext.createPackageContextAsUser(any(), eq(0),
                eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);

        setUpDeviceOwner(mAdmin1, mUserId);

        EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfRestrictionEnforced(mContext, userRestriction, mUserId);

        assertThat(enforcedAdmin).isNotNull();
        assertThat(enforcedAdmin.enforcedRestriction).isEqualTo(userRestriction);
        assertThat(enforcedAdmin.component).isEqualTo(mAdmin1);
    }

    @RequiresFlagsDisabled(android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkIfRestrictionEnforced_getEnforcingAdminReturnsNull_profileOwner()
            throws PackageManager.NameNotFoundException {
        UserManager.EnforcingUser enforcingUser = new UserManager.EnforcingUser(mUserId,
                UserManager.RESTRICTION_SOURCE_PROFILE_OWNER);
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        when(mUserManager.getUserRestrictionSources(userRestriction,
                UserHandle.of(mUserId)))
                .thenReturn(Collections.singletonList(enforcingUser));
        when(mDevicePolicyManager.getEnforcingAdmin(mUserId, userRestriction))
                .thenReturn(null);
        when(mContext.createPackageContextAsUser(any(), eq(0),
                eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);

        setUpProfileOwner(mAdmin1);

        EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfRestrictionEnforced(mContext, userRestriction, mUserId);

        assertThat(enforcedAdmin).isNotNull();
        assertThat(enforcedAdmin.enforcedRestriction).isEqualTo(userRestriction);
        assertThat(enforcedAdmin.component).isEqualTo(mAdmin1);
    }

    @RequiresFlagsEnabled(android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkIfRestrictionEnforced_onlyEnforcedBySystem_returnsNull() {
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(userRestriction),
                mUserId)).thenReturn(new PolicyEnforcementInfo(
                List.of(new EnforcingAdmin("package", new SystemAuthority("android"),
                        UserHandle.of(mUserId)))));

        EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfRestrictionEnforced(mContext, userRestriction, mUserId);

        assertThat(enforcedAdmin).isNull();
    }

    @RequiresFlagsEnabled(android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkIfRestrictionEnforced_enforcedByAdmin_returnsAdmin() {
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;
        final EnforcingAdmin admin = new EnforcingAdmin(mAdmin1.getPackageName(), DPC_AUTHORITY,
                UserHandle.of(mUserId), mAdmin1);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(userRestriction),
                mUserId)).thenReturn(new PolicyEnforcementInfo(
                List.of(admin)));

        EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfRestrictionEnforced(mContext, userRestriction, mUserId);

        assertThat(enforcedAdmin).isNotNull();
        assertThat(enforcedAdmin.enforcedRestriction).isEqualTo(userRestriction);
        assertThat(enforcedAdmin.component).isEqualTo(mAdmin1);
    }

    @RequiresFlagsDisabled(Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    @Test
    public void checkIfPolicyEnforced_flagDisabled_returnsNull() {
        PolicyIdentifier<String> policyIdentifier = new PolicyIdentifier<>("policy_id");

        EnforcingAdmin enforcingAdmin = RestrictedLockUtilsInternal
                .checkIfPolicyEnforced(mContext, policyIdentifier, mUserId);

        assertThat(enforcingAdmin).isNull();
    }

    @RequiresFlagsEnabled(Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    @Test
    public void checkIfPolicyEnforced_shouldNotShowAdminDetails_returnsNull() {
        PolicyIdentifier<String> policyIdentifier = new PolicyIdentifier<>("policy_id");
        PolicyEnforcementInfo info = new PolicyEnforcementInfo(Collections.emptyList());
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(policyIdentifier, mUserId, false))
                .thenReturn(info);

        EnforcingAdmin enforcingAdmin = RestrictedLockUtilsInternal
                .checkIfPolicyEnforced(mContext, policyIdentifier, mUserId);

        assertThat(enforcingAdmin).isNull();
    }

    @RequiresFlagsEnabled(Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    @Test
    public void checkIfPolicyEnforced_shouldShowAdminDetails_returnsAdmin() {
        PolicyIdentifier<String> policyIdentifier = new PolicyIdentifier<>("policy_id");
        final EnforcingAdmin admin = new EnforcingAdmin(mAdmin1.getPackageName(), DPC_AUTHORITY,
                UserHandle.of(mUserId), mAdmin1);
        PolicyEnforcementInfo info = new PolicyEnforcementInfo(List.of(admin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(policyIdentifier, mUserId, false))
                .thenReturn(info);

        EnforcingAdmin enforcingAdmin = RestrictedLockUtilsInternal
                .checkIfPolicyEnforced(mContext, policyIdentifier, mUserId);

        assertThat(enforcingAdmin).isNotNull();
        assertThat(enforcingAdmin.getComponentName()).isEqualTo(mAdmin1);
        assertThat(enforcingAdmin.getUserHandle()).isEqualTo(UserHandle.of(mUserId));
    }

    @Test
    public void isPolicyEnforcedByAdvancedProtection_notEnforced_returnsFalse() {
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;
        final Authority[] allNonAdvancedProtectionAuthorities = new Authority[] {
                UnknownAuthority.UNKNOWN_AUTHORITY,
                DeviceAdminAuthority.DEVICE_ADMIN_AUTHORITY,
                DPC_AUTHORITY,
                new RoleAuthority(Collections.singleton("some-role"))
        };

        for (Authority authority : allNonAdvancedProtectionAuthorities) {
            final EnforcingAdmin enforcingAdmin = new EnforcingAdmin(mPackage, authority,
                    UserHandle.of(mUserId), mAdmin1);

            when(mDevicePolicyManager.getEnforcingAdmin(mUserId, userRestriction))
                    .thenReturn(enforcingAdmin);

            assertWithMessage(authority + " is not an advanced protection authority")
                    .that(RestrictedLockUtilsInternal.isPolicyEnforcedByAdvancedProtection(
                            mContext, userRestriction, mUserId))
                    .isFalse();
        }
    }

    @Test
    public void isPolicyEnforcedByAdvancedProtection_enforced_returnsTrue() {
        final Authority advancedProtectionAuthority = new SystemAuthority(
                ADVANCED_PROTECTION_SYSTEM_ENTITY);
        final EnforcingAdmin advancedProtectionEnforcingAdmin = new EnforcingAdmin(mPackage,
                advancedProtectionAuthority, UserHandle.of(mUserId), mAdmin1);
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        when(mDevicePolicyManager.getEnforcingAdmin(mUserId, userRestriction))
                .thenReturn(advancedProtectionEnforcingAdmin);

        assertThat(RestrictedLockUtilsInternal.isPolicyEnforcedByAdvancedProtection(mContext,
                userRestriction, mUserId)).isTrue();
    }

    @Test
    public void checkIfDevicePolicyServiceDisabled_noEnforceAdminForManagedProfile() {
        when(mContext.getSystemService(Context.DEVICE_POLICY_SERVICE)).thenReturn(null);
        final EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfAccountManagementDisabled(mContext, "account_type", mUserId);

        assertThat(enforcedAdmin).isEqualTo(null);
    }

    @Test
    public void checkIfDeviceAdminFeatureDisabled_noEnforceAdminForManagedProfile() {
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_DEVICE_ADMIN))
                .thenReturn(false);
        final EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfAccountManagementDisabled(mContext, "account_type", mUserId);

        assertThat(enforcedAdmin).isEqualTo(null);
    }

    @Test
    public void checkIfKeyguardFeaturesDisabled_noEnforcedAdminForManagedProfile() {
        setUpManagedProfile(mUserId, new ComponentName[] {mAdmin1, mAdmin2});

        final EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfKeyguardFeaturesDisabled(mContext, KEYGUARD_DISABLE_FINGERPRINT, mUserId);

        assertThat(enforcedAdmin).isEqualTo(null);
    }

    @Test
    public void checkIfKeyguardFeaturesDisabled_oneEnforcedAdminForManagedProfile() {
        setUpManagedProfile(mUserId, new ComponentName[] {mAdmin1, mAdmin2});

        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin1, mUserId))
                .thenReturn(KEYGUARD_DISABLE_FINGERPRINT);

        final EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfKeyguardFeaturesDisabled(mContext, KEYGUARD_DISABLE_FINGERPRINT, mUserId);

        assertThat(enforcedAdmin).isEqualTo(new EnforcedAdmin(mAdmin1, UserHandle.of(mUserId)));
    }

    @Test
    public void checkIfKeyguardFeaturesDisabled_multipleEnforcedAdminForManagedProfile() {
        setUpManagedProfile(mUserId, new ComponentName[] {mAdmin1, mAdmin2});

        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin1, mUserId))
                .thenReturn(KEYGUARD_DISABLE_REMOTE_INPUT);
        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin2, mUserId))
                .thenReturn(KEYGUARD_DISABLE_REMOTE_INPUT);

        final EnforcedAdmin enforcedAdmin = RestrictedLockUtilsInternal
                .checkIfKeyguardFeaturesDisabled(mContext, KEYGUARD_DISABLE_REMOTE_INPUT, mUserId);

        assertThat(enforcedAdmin).isEqualTo(EnforcedAdmin.MULTIPLE_ENFORCED_ADMIN);
    }

    @Test
    public void checkIfKeyguardFeaturesAreDisabled_doesMatchAllowedFeature_unifiedManagedProfile() {
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        UserInfo profileInfo = setUpManagedProfile(mProfileId, new ComponentName[] {mAdmin2});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Arrays.asList(userInfo, profileInfo));

        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin1, mUserId))
                .thenReturn(KEYGUARD_DISABLE_FEATURES_NONE);
        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin2, mProfileId))
                .thenReturn(KEYGUARD_DISABLE_FINGERPRINT);

        // Querying the parent should return the policy, since it affects the parent.
        EnforcedAdmin parent = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_FINGERPRINT, mUserId);
        assertThat(parent).isEqualTo(new EnforcedAdmin(mAdmin2, UserHandle.of(mProfileId)));

        // Querying the child should return that too.
        EnforcedAdmin profile = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_FINGERPRINT, mProfileId);
        assertThat(profile).isEqualTo(new EnforcedAdmin(mAdmin2, UserHandle.of(mProfileId)));

        // Querying for some unrelated feature should return nothing. Nothing!
        assertThat(RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_REMOTE_INPUT, mUserId)).isNull();
        assertThat(RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_REMOTE_INPUT, mProfileId)).isNull();
    }

    @Test
    public void checkIfKeyguardFeaturesAreDisabled_notMatchOtherFeatures_unifiedManagedProfile() {
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        UserInfo profileInfo = setUpManagedProfile(mProfileId, new ComponentName[] {mAdmin2});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Arrays.asList(userInfo, profileInfo));

        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin1, mUserId))
                .thenReturn(KEYGUARD_DISABLE_FEATURES_NONE);
        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin2, mProfileId))
                .thenReturn(KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS);

        // Querying the parent should not return the policy, because it's not a policy that should
        // affect parents even when the lock screen is unified.
        EnforcedAdmin primary = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS, mUserId);
        assertThat(primary).isNull();

        // Querying the child should still return the policy.
        EnforcedAdmin profile = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS, mProfileId);
        assertThat(profile).isEqualTo(new EnforcedAdmin(mAdmin2, UserHandle.of(mProfileId)));
    }

    @Test
    public void checkIfKeyguardFeaturesAreDisabled_onlyMatchesProfile_separateManagedProfile() {
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        UserInfo profileInfo = setUpManagedProfile(mProfileId, new ComponentName[] {mAdmin2});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Arrays.asList(userInfo, profileInfo));

        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin1, mUserId))
                .thenReturn(KEYGUARD_DISABLE_FEATURES_NONE);
        when(mDevicePolicyManager.getKeyguardDisabledFeatures(mAdmin2, mProfileId))
                .thenReturn(KEYGUARD_DISABLE_FINGERPRINT);

        // Crucially for this test, isSeparateWorkChallengeEnabled => true.
        doReturn(true).when(mProxy).isSeparateProfileChallengeEnabled(any(), eq(mProfileId));

        // Querying the parent should not return the policy, even though it's shared by default,
        // because the parent doesn't share a lock screen with the profile any more.
        EnforcedAdmin parent = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_FINGERPRINT, mUserId);
        assertThat(parent).isNull();

        // Querying the child should still return the policy.
        EnforcedAdmin profile = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_FINGERPRINT, mProfileId);
        assertThat(profile).isEqualTo(new EnforcedAdmin(mAdmin2, UserHandle.of(mProfileId)));
    }

    /**
     * This test works great. The real world implementation is sketchy though.
     * <p>
     * DevicePolicyManager.getParentProfileInstance(UserInfo) does not do what it looks like it does
     * (which would be to get an instance for the parent of the user that's passed in to it.)
     * <p>
     * Instead it just always returns a parent instance for the current user.
     * <p>
     * Still, the test works.
     */
    @Test
    public void checkIfKeyguardFeaturesAreDisabled_onlyMatchesParent_profileParentPolicy() {
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        UserInfo profileInfo = setUpManagedProfile(mProfileId, new ComponentName[] {mAdmin2});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Arrays.asList(userInfo, profileInfo));

        when(mProxy.getParentProfileInstance(any(DevicePolicyManager.class), any())
                .getKeyguardDisabledFeatures(mAdmin2, mProfileId))
                .thenReturn(KEYGUARD_DISABLE_FINGERPRINT);

        // Parent should get the policy.
        EnforcedAdmin parent = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_FINGERPRINT, mUserId);
        assertThat(parent).isEqualTo(new EnforcedAdmin(mAdmin2, UserHandle.of(mProfileId)));

        // Profile should not get the policy.
        EnforcedAdmin profile = RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                mContext, KEYGUARD_DISABLE_FINGERPRINT, mProfileId);
        assertThat(profile).isNull();
    }

    @Test
    public void sendShowAdminSupportDetailsIntent_extraRestrictionProvided() {
        EnforcedAdmin enforcedAdmin = new EnforcedAdmin();
        enforcedAdmin.enforcedRestriction = "Fake";
        RestrictedLockUtils.sendShowAdminSupportDetailsIntent(mContext, enforcedAdmin);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).startActivityAsUser(intentCaptor.capture(), any());
        assertThat(intentCaptor.getValue().getExtra(EXTRA_RESTRICTION)).isEqualTo("Fake");
    }

    @Test
    public void sendShowAdminSupportDetailsIntent_noExtraRestriction() {
        RestrictedLockUtils.sendShowAdminSupportDetailsIntent(mContext, null);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).startActivityAsUser(intentCaptor.capture(), any());
        assertThat(intentCaptor.getValue().getExtra(EXTRA_RESTRICTION)).isNull();
    }

    @Test
    public void sendShowAdminSupportDetailsIntent_withEnforcingAdmin_extraRestrictionProvided() {
        when(mUserManager.getUserProfiles()).thenReturn(
                Collections.singletonList(UserHandle.of(mUserId)));
        EnforcingAdmin enforcingAdmin = new EnforcingAdmin(mPackage,
                UnknownAuthority.UNKNOWN_AUTHORITY, UserHandle.of(mUserId), mAdmin1);
        final String restriction = "fake";

        RestrictedLockUtils.sendShowAdminSupportDetailsIntent(mContext, enforcingAdmin,
                restriction);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).startActivityAsUser(intentCaptor.capture(), any());
        assertThat(intentCaptor.getValue().getExtra(EXTRA_RESTRICTION)).isEqualTo(restriction);
    }

    @Test
    public void sendShowAdminSupportDetailsIntent_withEnforcingAdmin_noExtraRestriction() {
        RestrictedLockUtils.sendShowAdminSupportDetailsIntent(mContext, null, null);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).startActivityAsUser(intentCaptor.capture(), any());
        assertThat(intentCaptor.getValue().getExtra(EXTRA_RESTRICTION)).isNull();
    }

    /** See b/386971405. Ensure that the code does not crash when the user is not found. */
    @Test
    public void checkIfKeyguardFeaturesDisabled_returnsNull_whenUserDoesNotExist() {
        when(mUserManager.getUserInfo(mUserId)).thenReturn(null);
        assertThat(
                        RestrictedLockUtilsInternal.checkIfKeyguardFeaturesDisabled(
                                mContext, KEYGUARD_DISABLE_FINGERPRINT, mUserId))
                .isNull();
    }

    private static final ComponentName ENFORCING_ADMIN_COMPONENT =
            new ComponentName("test.pkg", "test.class");
    private static final UserHandle ENFORCING_ADMIN_USER_HANDLE = UserHandle.of(10);
    private static final EnforcingAdmin ENFORCING_ADMIN = new EnforcingAdmin(
            ENFORCING_ADMIN_COMPONENT.getPackageName(),
            UnknownAuthority.UNKNOWN_AUTHORITY,
            ENFORCING_ADMIN_USER_HANDLE,
            ENFORCING_ADMIN_COMPONENT);
    private static final EnforcingAdmin ENFORCING_ADMIN_NO_COMPONENT = new EnforcingAdmin(
            ENFORCING_ADMIN_COMPONENT.getPackageName(),
            UnknownAuthority.UNKNOWN_AUTHORITY,
            ENFORCING_ADMIN_USER_HANDLE,
            /* componentName= */ null);

    @Test
    public void getShowAdminSupportDetailsIntent_withEnforcingAdmin_nullAdmin() {
        // Call the method with a null admin
        Intent intent = RestrictedLockUtils.getShowAdminSupportDetailsIntent((EnforcingAdmin) null);

        // Verify the intent action is correct
        assertThat(intent.getAction()).isEqualTo(Settings.ACTION_SHOW_ADMIN_SUPPORT_DETAILS);
        // Verify no extras are added
        assertThat(intent.getExtras()).isNull();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENFORCING_ADMIN_EXTRA_ENABLED)
    public void getShowAdminSupportDetailsIntent_withEnforcingAdmin_extraFlagEnabled() {
        // Call the method
        Intent intent = RestrictedLockUtils.getShowAdminSupportDetailsIntent(ENFORCING_ADMIN);

        // Verify the intent contains the EXTRA_ENFORCING_ADMIN extra
        assertThat(intent.getParcelableExtra(DevicePolicyManager.EXTRA_ENFORCING_ADMIN,
                EnforcingAdmin.class)).isEqualTo(ENFORCING_ADMIN);
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENFORCING_ADMIN_EXTRA_ENABLED)
    public void getShowAdminSupportDetailsIntent_withEnforcingAdmin_extraFlagDisabled() {
        // Call the method
        Intent intent = RestrictedLockUtils.getShowAdminSupportDetailsIntent(ENFORCING_ADMIN);

        // Verify the intent does not contain the EXTRA_ENFORCING_ADMIN extra
        assertThat(intent.hasExtra(DevicePolicyManager.EXTRA_ENFORCING_ADMIN)).isFalse();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENFORCING_ADMIN_GET_COMPONENT_NAME_ENABLED)
    public void getShowAdminSupportDetailsIntent_withEnforcingAdmin_componentNameFlagEnabled() {
        // Call the method
        Intent intent = RestrictedLockUtils.getShowAdminSupportDetailsIntent(ENFORCING_ADMIN);

        // Verify the intent contains the EXTRA_DEVICE_ADMIN extra
        assertThat(intent.getParcelableExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                ComponentName.class)).isEqualTo(ENFORCING_ADMIN_COMPONENT);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENFORCING_ADMIN_GET_COMPONENT_NAME_ENABLED)
    public void getShowAdminSupportDetailsIntent_withEnforcingAdmin_componentNameNull_flagEnabled() {
        // Call the method with an admin that has no component name
        Intent intent = RestrictedLockUtils.getShowAdminSupportDetailsIntent(
                ENFORCING_ADMIN_NO_COMPONENT);

        // Verify the intent does not contain the EXTRA_DEVICE_ADMIN extra
        assertThat(intent.hasExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN)).isFalse();
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENFORCING_ADMIN_GET_COMPONENT_NAME_ENABLED)
    public void getShowAdminSupportDetailsIntent_withEnforcingAdmin_componentNameFlagDisabled() {
        // Call the method
        Intent intent = RestrictedLockUtils.getShowAdminSupportDetailsIntent(ENFORCING_ADMIN);

        // Verify the intent does not contain the EXTRA_DEVICE_ADMIN extra
        assertThat(intent.hasExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN)).isFalse();
    }

    @Test
    public void getShowAdminSupportDetailsIntent_withEnforcingAdmin_alwaysHasUserExtra() {
        // Call the method
        Intent intent = RestrictedLockUtils.getShowAdminSupportDetailsIntent(ENFORCING_ADMIN);

        // Verify the intent always contains the user handle extra
        assertThat(intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class))
                .isEqualTo(ENFORCING_ADMIN_USER_HANDLE);
    }

    @Test
    public void
            checkIfAppCanBeCredManProvider_policyInfo_mumUc_returnsProfileOwner()
                    throws PackageManager.NameNotFoundException {
        // Setup MUM UC user (UserId = mUserId, e.g. 194)
        when(mContext.getUserId()).thenReturn(mUserId);

        // Mock the PackagePolicy to block our test package
        android.app.admin.PackagePolicy packagePolicy =
                new android.app.admin.PackagePolicy(
                        android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST,
                        new java.util.HashSet<>(Collections.singletonList(mPackage)));
        when(mDevicePolicyManager.getCredentialManagerPolicy()).thenReturn(packagePolicy);

        // Mock getProfiles to return only the MUM UC user (no managed profiles)
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Collections.singletonList(userInfo));

        // Mock context and DPM for getProfileOrDeviceOwner
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);
        when(mDevicePolicyManager.getProfileOwner()).thenReturn(mAdmin1);
        when(mDevicePolicyManager.getProfileOwnerAsUser(UserHandle.of(mUserId)))
                .thenReturn(mAdmin1);

        android.app.admin.PolicyEnforcementInfo info =
                RestrictedLockUtilsInternal.checkIfApplicationCanBeCredentialManagerProvider(
                        mContext, mPackage, mUserId);

        assertThat(info).isNotNull();
        android.app.admin.EnforcingAdmin admin = info.getMostImportantEnforcingAdmin();
        assertThat(admin).isNotNull();
        assertThat(admin.getComponentName()).isEqualTo(mAdmin1);
        assertThat(admin.getUserHandle()).isEqualTo(UserHandle.of(mUserId));
    }

    @Test
    public void
            checkIfAppCanBeCredManProvider_policyInfo_managed_returnsWorkProfileOwner()
                    throws PackageManager.NameNotFoundException {
        // Setup Personal user (UserId = mUserId, e.g. 194)
        when(mContext.getUserId()).thenReturn(mUserId);

        // Mock the PackagePolicy to block our test package
        android.app.admin.PackagePolicy packagePolicy =
                new android.app.admin.PackagePolicy(
                        android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST,
                        new java.util.HashSet<>(Collections.singletonList(mPackage)));
        when(mDevicePolicyManager.getCredentialManagerPolicy()).thenReturn(packagePolicy);

        // Mock getProfiles to return both Personal user and Managed profile (UserId = mProfileId,
        // e.g. 160)
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        UserInfo profileInfo = setUpManagedProfile(mProfileId, new ComponentName[] {mAdmin2});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Arrays.asList(userInfo, profileInfo));

        // Mock context and DPM for getProfileOrDeviceOwner for the managed profile
        Context workContext = org.mockito.Mockito.mock(Context.class);
        DevicePolicyManager workDpm = org.mockito.Mockito.mock(DevicePolicyManager.class);
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mProfileId))))
                .thenReturn(workContext);
        when(workContext.getSystemService(DevicePolicyManager.class)).thenReturn(workDpm);
        when(workDpm.getProfileOwner()).thenReturn(mAdmin2);
        when(workDpm.getProfileOwnerAsUser(mProfileId)).thenReturn(mAdmin2);
        when(workDpm.getProfileOwnerAsUser(UserHandle.of(mProfileId))).thenReturn(mAdmin2);
        when(mDevicePolicyManager.getProfileOwnerAsUser(mProfileId)).thenReturn(mAdmin2);
        when(mDevicePolicyManager.getProfileOwnerAsUser(UserHandle.of(mProfileId)))
                .thenReturn(mAdmin2);

        android.app.admin.PolicyEnforcementInfo info =
                RestrictedLockUtilsInternal.checkIfApplicationCanBeCredentialManagerProvider(
                        mContext, mPackage, mUserId);

        assertThat(info).isNotNull();
        android.app.admin.EnforcingAdmin admin = info.getMostImportantEnforcingAdmin();
        assertThat(admin).isNotNull();
        assertThat(admin.getComponentName()).isEqualTo(mAdmin2);
        assertThat(admin.getUserHandle()).isEqualTo(UserHandle.of(mProfileId));
    }

    @Test
    public void
            checkIfAppCanBeCredManProvider_legacy_mumUc_returnsProfileOwner()
                    throws PackageManager.NameNotFoundException {
        // Setup MUM UC user (UserId = mUserId, e.g. 194)
        when(mContext.getUserId()).thenReturn(mUserId);

        // Mock the PackagePolicy to block our test package
        android.app.admin.PackagePolicy packagePolicy =
                new android.app.admin.PackagePolicy(
                        android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST,
                        new java.util.HashSet<>(Collections.singletonList(mPackage)));
        when(mDevicePolicyManager.getCredentialManagerPolicy()).thenReturn(packagePolicy);

        // Mock getProfiles to return only the MUM UC user (no managed profiles)
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Collections.singletonList(userInfo));

        // Mock context and DPM for getProfileOrDeviceOwner
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);
        when(mDevicePolicyManager.getProfileOwner()).thenReturn(mAdmin1);
        when(mDevicePolicyManager.getProfileOwnerAsUser(UserHandle.of(mUserId)))
                .thenReturn(mAdmin1);

        RestrictedLockUtils.EnforcedAdmin admin =
                RestrictedLockUtilsInternal.checkIfApplicationCanBeCredentialManagerProvider(
                        mContext, mPackage);

        assertThat(admin).isNotNull();
        assertThat(admin.component).isEqualTo(mAdmin1);
        assertThat(admin.user).isEqualTo(UserHandle.of(mUserId));
    }

    @Test
    public void
            checkIfAppCanBeCredManProvider_legacy_managed_returnsWorkProfileOwner()
                    throws PackageManager.NameNotFoundException {
        // Setup Personal user (UserId = mUserId, e.g. 194)
        when(mContext.getUserId()).thenReturn(mUserId);

        // Mock the PackagePolicy to block our test package
        android.app.admin.PackagePolicy packagePolicy =
                new android.app.admin.PackagePolicy(
                        android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST,
                        new java.util.HashSet<>(Collections.singletonList(mPackage)));
        when(mDevicePolicyManager.getCredentialManagerPolicy()).thenReturn(packagePolicy);

        // Mock getProfiles to return both Personal user and Managed profile (UserId = mProfileId,
        // e.g. 160)
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {mAdmin1});
        UserInfo profileInfo = setUpManagedProfile(mProfileId, new ComponentName[] {mAdmin2});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Arrays.asList(userInfo, profileInfo));

        // Mock context and DPM for getProfileOrDeviceOwner for the managed profile
        Context workContext = org.mockito.Mockito.mock(Context.class);
        DevicePolicyManager workDpm = org.mockito.Mockito.mock(DevicePolicyManager.class);
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mProfileId))))
                .thenReturn(workContext);
        when(workContext.getSystemService(DevicePolicyManager.class)).thenReturn(workDpm);
        when(workDpm.getProfileOwner()).thenReturn(mAdmin2);
        when(workDpm.getProfileOwnerAsUser(mProfileId)).thenReturn(mAdmin2);
        when(workDpm.getProfileOwnerAsUser(UserHandle.of(mProfileId))).thenReturn(mAdmin2);
        when(mDevicePolicyManager.getProfileOwnerAsUser(mProfileId)).thenReturn(mAdmin2);
        when(mDevicePolicyManager.getProfileOwnerAsUser(UserHandle.of(mProfileId)))
                .thenReturn(mAdmin2);

        RestrictedLockUtils.EnforcedAdmin admin =
                RestrictedLockUtilsInternal.checkIfApplicationCanBeCredentialManagerProvider(
                        mContext, mPackage);

        assertThat(admin).isNotNull();
        assertThat(admin.component).isEqualTo(mAdmin2);
        assertThat(admin.user).isEqualTo(UserHandle.of(mProfileId));
    }

    @Test
    public void
            checkIfAppCanBeCredManProvider_legacy_noOwner_returnsNull()
                    throws PackageManager.NameNotFoundException {
        // Setup user (UserId = mUserId)
        when(mContext.getUserId()).thenReturn(mUserId);

        // Mock the PackagePolicy to block our test package
        android.app.admin.PackagePolicy packagePolicy =
                new android.app.admin.PackagePolicy(
                        android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST,
                        new java.util.HashSet<>(Collections.singletonList(mPackage)));
        when(mDevicePolicyManager.getCredentialManagerPolicy()).thenReturn(packagePolicy);

        // Mock getProfiles to return only the user (no managed profiles)
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {}); // No admins
        when(mUserManager.getProfiles(mUserId)).thenReturn(Collections.singletonList(userInfo));

        // Mock context and DPM for getProfileOrDeviceOwner to return null
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);
        when(mDevicePolicyManager.getProfileOwnerAsUser(UserHandle.of(mUserId)))
                .thenReturn(null);
        when(mDevicePolicyManager.getDeviceOwnerComponentOnAnyUser()).thenReturn(null);

        RestrictedLockUtils.EnforcedAdmin admin =
                RestrictedLockUtilsInternal.checkIfApplicationCanBeCredentialManagerProvider(
                        mContext, mPackage);

        assertThat(admin).isNull();
    }

    @Test
    public void
            checkIfAppCanBeCredManProvider_policyInfo_noOwner_returnsEmpty()
                    throws PackageManager.NameNotFoundException {
        // Setup user (UserId = mUserId)
        when(mContext.getUserId()).thenReturn(mUserId);

        // Mock the PackagePolicy to block our test package
        android.app.admin.PackagePolicy packagePolicy =
                new android.app.admin.PackagePolicy(
                        android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST,
                        new java.util.HashSet<>(Collections.singletonList(mPackage)));
        when(mDevicePolicyManager.getCredentialManagerPolicy()).thenReturn(packagePolicy);

        // Mock getProfiles to return only the user (no managed profiles)
        UserInfo userInfo = setUpUser(mUserId, new ComponentName[] {});
        when(mUserManager.getProfiles(mUserId)).thenReturn(Collections.singletonList(userInfo));

        // Mock context and DPM for getProfileOrDeviceOwner to return null
        when(mContext.createPackageContextAsUser(any(), eq(0), eq(UserHandle.of(mUserId))))
                .thenReturn(mContext);
        when(mDevicePolicyManager.getProfileOwnerAsUser(UserHandle.of(mUserId)))
                .thenReturn(null);
        when(mDevicePolicyManager.getDeviceOwnerComponentOnAnyUser()).thenReturn(null);

        android.app.admin.PolicyEnforcementInfo info =
                RestrictedLockUtilsInternal.checkIfApplicationCanBeCredentialManagerProvider(
                        mContext, mPackage, mUserId);

        assertThat(info).isNotNull();
        assertThat(info.getAllAdmins()).isEmpty();
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING,
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL
    })
    public void checkIfWifiTetheringSecurityLevelIsRestricted_noRestriction_returnsNull() {
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                        DeviceConnectivityManagement.Wifi.WIFI_TETHERING_MINIMUM_SECURITY_LEVEL))
                .thenReturn(DeviceConnectivityManagement.Wifi.WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY);

        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_OPEN))
                .isNull();
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING,
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL
    })
    public void checkIfWifiTetheringSecurityLevelIsRestricted_wpa3Personal()
            throws PackageManager.NameNotFoundException {
        when(mContext.createPackageContextAsUser(any(), eq(0), any())).thenReturn(mContext);
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                        DeviceConnectivityManagement.Wifi.WIFI_TETHERING_MINIMUM_SECURITY_LEVEL))
                .thenReturn(
                        DeviceConnectivityManagement.Wifi
                                .WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL);

        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_OPEN))
                .isNotNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA2_PSK))
                .isNotNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION))
                .isNotNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA3_SAE))
                .isNull();
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING,
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL
    })
    public void checkIfWifiTetheringSecurityLevelIsRestricted_wpa2Wpa3Personal()
            throws PackageManager.NameNotFoundException {
        when(mContext.createPackageContextAsUser(any(), eq(0), any())).thenReturn(mContext);
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                        DeviceConnectivityManagement.Wifi.WIFI_TETHERING_MINIMUM_SECURITY_LEVEL))
                .thenReturn(
                        DeviceConnectivityManagement.Wifi
                                .WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_WPA3_PERSONAL);

        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_OPEN))
                .isNotNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA2_PSK))
                .isNotNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION))
                .isNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA3_SAE))
                .isNull();
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING,
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL
    })
    public void checkIfWifiTetheringSecurityLevelIsRestricted_wpa2Personal()
            throws PackageManager.NameNotFoundException {
        when(mContext.createPackageContextAsUser(any(), eq(0), any())).thenReturn(mContext);
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                        DeviceConnectivityManagement.Wifi.WIFI_TETHERING_MINIMUM_SECURITY_LEVEL))
                .thenReturn(
                        DeviceConnectivityManagement.Wifi
                                .WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_PERSONAL);

        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_OPEN))
                .isNotNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA2_PSK))
                .isNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION))
                .isNull();
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_WPA3_SAE))
                .isNull();
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING,
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL
    })
    public void checkIfWifiTetheringSecurityLevelIsRestricted_dpmIsNull() {
        when(mContext.getSystemService(DevicePolicyManager.class)).thenReturn(null);

        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_OPEN))
                .isNull();
    }

    @Test
    @RequiresFlagsDisabled(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING)
    public void checkIfWifiTetheringSecurityLevelIsRestricted_flagsDisabled() {
        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_OPEN))
                .isNull();
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING,
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL
    })
    public void checkIfWifiTetheringSecurityLevelIsRestricted_policyNull() {
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                        DeviceConnectivityManagement.Wifi.WIFI_TETHERING_MINIMUM_SECURITY_LEVEL))
                .thenReturn(null);

        assertThat(
                        RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                                mContext, SoftApConfiguration.SECURITY_TYPE_OPEN))
                .isNull();
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING,
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL
    })
    public void checkIfWifiTetheringSecurityLevelIsRestricted_adminIsNotNull()
            throws PackageManager.NameNotFoundException {
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                        DeviceConnectivityManagement.Wifi.WIFI_TETHERING_MINIMUM_SECURITY_LEVEL))
                .thenReturn(
                        DeviceConnectivityManagement.Wifi
                                .WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL);

        when(mContext.createPackageContextAsUser(
                        any(), eq(0), eq(UserHandle.of(UserHandle.myUserId()))))
                .thenReturn(mContext);
        setUpDeviceOwner(mAdmin1, UserHandle.myUserId());

        EnforcedAdmin enforcedAdmin =
                RestrictedLockUtilsInternal.checkIfWifiTetheringSecurityLevelIsRestricted(
                        mContext, SoftApConfiguration.SECURITY_TYPE_OPEN);

        assertThat(enforcedAdmin).isNotNull();
        assertThat(enforcedAdmin.component).isEqualTo(mAdmin1);
    }

    private UserInfo setUpUser(int userId, ComponentName[] admins) {
        UserInfo userInfo = new UserInfo(userId, "primary", 0);
        when(mUserManager.getUserInfo(userId)).thenReturn(userInfo);
        setUpActiveAdmins(userId, admins);
        return userInfo;
    }

    private UserInfo setUpManagedProfile(int userId, ComponentName[] admins) {
        UserInfo userInfo = new UserInfo(userId, "profile", UserInfo.FLAG_MANAGED_PROFILE);
        when(mUserManager.getUserInfo(userId)).thenReturn(userInfo);
        setUpActiveAdmins(userId, admins);
        return userInfo;
    }

    private void setUpActiveAdmins(int userId, ComponentName[] activeAdmins) {
        when(mDevicePolicyManager.getActiveAdminsAsUser(userId))
                .thenReturn(Arrays.asList(activeAdmins));
    }

    private void setUpDeviceOwner(ComponentName admin, int userId) {
        when(mDevicePolicyManager.getDeviceOwnerComponentOnAnyUser()).thenReturn(admin);
        when(mDevicePolicyManager.getDeviceOwnerUser()).thenReturn(UserHandle.of(userId));
    }

    private void setUpProfileOwner(ComponentName admin) {
        when(mDevicePolicyManager.getProfileOwner()).thenReturn(admin);
    }
}
