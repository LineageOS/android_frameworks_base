/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES;
import static android.security.advancedprotection.AdvancedProtectionManager.ADVANCED_PROTECTION_SYSTEM_ENTITY;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.app.admin.Authority;
import android.app.admin.DeviceAdminAuthority;
import android.app.admin.DevicePolicyIdentifiers;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyResourcesManager;
import android.app.admin.DpcAuthority;
import android.app.admin.EnforcingAdmin;
import android.app.admin.PolicyEnforcementInfo;
import android.app.admin.RoleAuthority;
import android.app.admin.SystemAuthority;
import android.app.admin.UnknownAuthority;
import android.app.admin.flags.Flags;
import android.app.supervision.SupervisionManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.TypedArray;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowApplication;

import java.util.Collections;
import java.util.List;

@RunWith(ParameterizedRobolectricTestRunner.class)
public class RestrictedPreferenceHelperTest {
    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return FlagsParameterization.allCombinationsOf(
                Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED);
    }

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    @Mock
    private Preference mPreference;
    @Mock
    private DevicePolicyManager mDevicePolicyManager;
    @Mock
    private DevicePolicyResourcesManager mDevicePolicyResourcesManager;
    @Mock
    private RestrictedTopLevelPreference mRestrictedTopLevelPreference;
    @Mock
    private UserManager mUserManager;

    private final String mPackage = "test.pkg";
    private final ComponentName mAdmin = new ComponentName("admin", "adminclass");
    private final Authority mAdvancedProtectionAuthority = new SystemAuthority(
            ADVANCED_PROTECTION_SYSTEM_ENTITY);
    private final EnforcingAdmin mAdvancedProtectionEnforcingAdmin = new EnforcingAdmin(
            mPackage, mAdvancedProtectionAuthority, UserHandle.of(UserHandle.myUserId()), mAdmin);

    private final EnforcingAdmin mSupervisionAdmin = new EnforcingAdmin("package.test",
            new SystemAuthority(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
            UserHandle.of(UserHandle.myUserId()), mAdmin);

    private PreferenceViewHolder mViewHolder;
    private RestrictedPreferenceHelper mHelper;

    public RestrictedPreferenceHelperTest(FlagsParameterization flagsParameterization) {
        mSetFlagsRule.setFlagsParameterization(flagsParameterization);
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mContext = spy(RuntimeEnvironment.application);
        doReturn(mDevicePolicyResourcesManager).when(mDevicePolicyManager)
                .getResources();
        doReturn(mDevicePolicyManager).when(mContext)
                .getSystemService(DevicePolicyManager.class);
        doReturn(mUserManager).when(mContext).getSystemService(Context.USER_SERVICE);
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager).when(mContext).getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(true);
        when(mUserManager.hasBaseUserRestriction(anyString(), any())).thenReturn(false);

        mViewHolder = PreferenceViewHolder.createInstanceForTests(mock(View.class));
        mHelper = new RestrictedPreferenceHelper(mContext, mPreference, null);
    }

    @Test
    public void bindPreference_disabledByEcm_shouldDisplayDisabledSummary() {
        final TextView summaryView = mock(TextView.class, RETURNS_DEEP_STUBS);
        when(mViewHolder.itemView.findViewById(android.R.id.summary))
                .thenReturn(summaryView);

        mHelper.setDisabledByEcm(mock(Intent.class));
        mHelper.onBindViewHolder(mViewHolder);

        verify(mPreference).setSummary(R.string.disabled_by_app_ops_text);
        verify(summaryView, never()).setVisibility(View.GONE);
    }

    @Test
    public void bindPreference_disabled_byAdvancedProtection_shouldKeepExistingSummary() {
        final TextView summaryView = mock(TextView.class, RETURNS_DEEP_STUBS);
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;
        final RestrictedLockUtils.EnforcedAdmin enforcedAdmin = new RestrictedLockUtils
                .EnforcedAdmin(/* component */ null, userRestriction, UserHandle.of(
                        UserHandle.myUserId()));
        when(mViewHolder.itemView.findViewById(android.R.id.summary))
                .thenReturn(summaryView);
        when(mDevicePolicyManager.getEnforcingAdmin(UserHandle.myUserId(), userRestriction))
                .thenReturn(mAdvancedProtectionEnforcingAdmin);

        summaryView.setText("existing summary");
        mHelper.useAdminDisabledSummary(true);
        mHelper.setDisabledByAdmin(enforcedAdmin);
        mHelper.onBindViewHolder(mViewHolder);

        verify(summaryView, atMostOnce()).setText(any()); // To set it to existing summary
        verify(summaryView, never()).setVisibility(View.VISIBLE);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void bindPreference_disabled_bySupervision_shouldKeepExistingSummary() {
        final TextView summaryView = mock(TextView.class, RETURNS_DEEP_STUBS);
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        when(mViewHolder.itemView.findViewById(android.R.id.summary))
                .thenReturn(summaryView);

        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        summaryView.setText("existing summary");
        mHelper.useAdminDisabledSummary(true);
        mHelper.setUserRestriction(userRestriction);
        mHelper.setDisabledByEnforcingAdmin(mSupervisionAdmin);
        mHelper.onBindViewHolder(mViewHolder);

        verify(summaryView, atMostOnce()).setText(any()); // To set it to existing summary
        verify(summaryView, never()).setVisibility(View.VISIBLE);
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void bindPreference_disabled_bySupervision_flagDisabled_shouldDisplayDisabledSummary() {
        final TextView summaryView = mock(TextView.class, RETURNS_DEEP_STUBS);
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        when(mViewHolder.itemView.findViewById(android.R.id.summary))
                .thenReturn(summaryView);
        when(mContext.getString(R.string.disabled_by_admin_summary_text))
                .thenReturn("test");
        when(mDevicePolicyResourcesManager.getString(any(), any())).thenReturn("test");

        summaryView.setText("existing summary");
        mHelper.useAdminDisabledSummary(true);
        mHelper.setUserRestriction(userRestriction);
        mHelper.setDisabledByEnforcingAdmin(mSupervisionAdmin);
        mHelper.onBindViewHolder(mViewHolder);

        verify(summaryView).setText("test");
        verify(summaryView, never()).setVisibility(View.GONE);
    }

    @Test
    public void bindPreference_disabled_byAdmin_shouldDisplayDisabledSummary() {
        final TextView summaryView = mock(TextView.class, RETURNS_DEEP_STUBS);
        final EnforcingAdmin nonAdvancedProtectionEnforcingAdmin = new EnforcingAdmin(mPackage,
                UnknownAuthority.UNKNOWN_AUTHORITY, UserHandle.of(UserHandle.myUserId()), mAdmin);
        final String userRestriction = UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY;

        when(mViewHolder.itemView.findViewById(android.R.id.summary))
                .thenReturn(summaryView);
        when(mDevicePolicyManager.getEnforcingAdmin(UserHandle.myUserId(), userRestriction))
                .thenReturn(nonAdvancedProtectionEnforcingAdmin);
        when(mContext.getString(R.string.disabled_by_admin_summary_text))
                .thenReturn("test");
        when(mDevicePolicyResourcesManager.getString(any(), any())).thenReturn("test");

        mHelper.useAdminDisabledSummary(true);
        mHelper.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin());
        mHelper.onBindViewHolder(mViewHolder);

        verify(summaryView).setText("test");
        verify(summaryView, never()).setVisibility(View.GONE);
    }

    @Test
    public void bindPreference_notDisabled_shouldNotHideSummary() {
        final TextView summaryView = mock(TextView.class, RETURNS_DEEP_STUBS);
        when(mViewHolder.itemView.findViewById(android.R.id.summary))
                .thenReturn(summaryView);
        when(summaryView.getContext().getText(R.string.disabled_by_admin_summary_text))
                .thenReturn("test");
        when(mDevicePolicyResourcesManager.getString(any(), any())).thenReturn("test");
        when(summaryView.getText()).thenReturn("test");

        mHelper.useAdminDisabledSummary(true);
        mHelper.setDisabledByAdmin(null);
        mHelper.onBindViewHolder(mViewHolder);

        verify(summaryView).setText(null);
        verify(summaryView, never()).setVisibility(View.GONE);
    }

    @Test
    public void setDisabledByAdmin_RestrictedPreference_shouldDisablePreference() {
        mHelper.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin());

        verify(mPreference).setEnabled(false);
    }

    @Test
    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    public void setDisabledByAdmin_nullRestriction_restrictionNotUpdated() {
        mHelper.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin());

        assertThat(mHelper.mRestriction).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    public void setDisabledByAdmin_updatesRestriction() {
        final String restriction = "some_restriction";
        RestrictedLockUtils.EnforcedAdmin enforcedAdmin =
                new RestrictedLockUtils.EnforcedAdmin(/* component */ null, restriction,
                        /* userHandle */ null);
        mHelper.setDisabledByAdmin(enforcedAdmin);

        assertThat(mHelper.mRestriction.isUserRestriction()).isTrue();
        assertThat(mHelper.mRestriction.getRestriction()).isEqualTo(restriction);
    }

    @Test
    public void setDisabledByAdmin_TopLevelRestrictedPreference_shouldNotDisablePreference() {
        mHelper = new RestrictedPreferenceHelper(mContext,
                mRestrictedTopLevelPreference, /* attrs= */ null);

        mHelper.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin());

        verify(mRestrictedTopLevelPreference, never()).setEnabled(false);
    }

    /**
     * Tests if the instance of {@link RestrictedLockUtils.EnforcedAdmin} is received by
     * {@link RestrictedPreferenceHelper#setDisabledByAdmin(RestrictedLockUtils.EnforcedAdmin)} as a
     * copy or as a reference.
     */
    @DisableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void setDisabledByAdmin_disablePreference_receivedEnforcedAdminIsNotAReference() {
        RestrictedLockUtils.EnforcedAdmin enforcedAdmin =
                new RestrictedLockUtils.EnforcedAdmin(/* component */ null,
                        /* enforcedRestriction */ "some_restriction",
                        /* userHandle */ null);

        mHelper.setDisabledByAdmin(enforcedAdmin);

        // If `setDisabledByAdmin` stored `enforcedAdmin` as a reference, then the following
        // assignment would be propagated.
        enforcedAdmin.enforcedRestriction = null;
        assertThat(mHelper.mEnforcedAdmin.enforcedRestriction).isEqualTo("some_restriction");
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @Test
    public void setDisabledByAdmin_previousAndCurrentAdminsAreTheSame_returnsFalse() {
        RestrictedLockUtils.EnforcedAdmin enforcedAdmin =
                new RestrictedLockUtils.EnforcedAdmin(/* component */ null,
                        /* enforcedRestriction */ "some_restriction", /* userHandle */ null);

        mHelper.setDisabledByAdmin(enforcedAdmin);

        assertThat(mHelper.setDisabledByAdmin(enforcedAdmin)).isFalse();
    }

    @Test
    public void setDisabledByAdmin_previousAndCurrentAdminsAreDifferent_returnsTrue() {
        RestrictedLockUtils.EnforcedAdmin enforcedAdmin1 =
                new RestrictedLockUtils.EnforcedAdmin(/* component */ null,
                        /* enforcedRestriction */ "some_restriction", /* userHandle */ null);
        RestrictedLockUtils.EnforcedAdmin enforcedAdmin2 =
                new RestrictedLockUtils.EnforcedAdmin(new ComponentName("pkg", "cls"),
                        /* enforcedRestriction */ "some_restriction", /* userHandle */ null);

        mHelper.setDisabledByAdmin(enforcedAdmin1);

        assertThat(mHelper.setDisabledByAdmin(enforcedAdmin2)).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void setDisabledByEnforcingAdmin_disablePreference() {
        EnforcingAdmin enforcingAdmin = new EnforcingAdmin("package.name",
                DpcAuthority.DPC_AUTHORITY, UserHandle.of(UserHandle.myUserId()), mAdmin);

        mHelper.setDisabledByEnforcingAdmin(enforcingAdmin);

        verify(mPreference).setEnabled(false);
    }

    @Test
    public void isRestrictionEnforcedByAdvancedProtection_notEnforced_returnsFalse() {
        final Authority[] allNonAdvancedProtectionAuthorities = new Authority[] {
                UnknownAuthority.UNKNOWN_AUTHORITY,
                DeviceAdminAuthority.DEVICE_ADMIN_AUTHORITY,
                DpcAuthority.DPC_AUTHORITY,
                new RoleAuthority(Collections.singleton("some-role"))
        };
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        for (Authority authority : allNonAdvancedProtectionAuthorities) {
            final EnforcingAdmin enforcingAdmin = new EnforcingAdmin(mPackage, authority,
                    UserHandle.of(UserHandle.myUserId()), mAdmin);

            when(mDevicePolicyManager.getEnforcingAdmin(UserHandle.myUserId(), userRestriction))
                    .thenReturn(enforcingAdmin);

            mHelper.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin(/* component */ null,
                    userRestriction, UserHandle.of(UserHandle.myUserId())));

            assertWithMessage(authority + " is not an advanced protection authority")
                    .that(mHelper.isRestrictionEnforcedByAdvancedProtection())
                    .isFalse();
        }
    }

    @DisableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void isRestrictionEnforcedByAdvancedProtection_flagDisabled_enforced_returnsTrue() {
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        when(mDevicePolicyManager.getEnforcingAdmin(UserHandle.myUserId(), userRestriction))
                .thenReturn(mAdvancedProtectionEnforcingAdmin);

        mHelper.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin(/* component */ null,
                userRestriction, UserHandle.of(UserHandle.myUserId())));

        assertThat(mHelper.isRestrictionEnforcedByAdvancedProtection()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void isRestrictionEnforcedByAdvancedProtection_flagEnabled_enforced_returnsTrue() {
        final String userRestriction = UserManager.DISALLOW_UNINSTALL_APPS;

        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(mAdvancedProtectionEnforcingAdmin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(userRestriction),
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);

        mHelper.setUserRestriction(userRestriction);

        assertThat(mHelper.isRestrictionEnforcedByAdvancedProtection()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void isRestrictionEnforcedByAdvancedProtection_policyIdentifier_returnsTrue() {
        final String policyIdentifier = "wifiNetworkSelection";
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(mAdvancedProtectionEnforcingAdmin));

        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                policyIdentifier, UserHandle.myUserId()))
                .thenReturn(policyEnforcementInfo);

        mHelper.setAdminPolicyRestriction(policyIdentifier);

        assertThat(mHelper.isRestrictionEnforcedByAdvancedProtection()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void
            isRestrictionEnforcedByAdvancedProtection_policyIdentifier_notEnforced_returnsFalse() {
        final String policyIdentifier = "wifiNetworkSelection";
        final EnforcingAdmin otherEnforcingAdmin = new EnforcingAdmin(mPackage,
                DpcAuthority.DPC_AUTHORITY, UserHandle.of(UserHandle.myUserId()), mAdmin);
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(otherEnforcingAdmin));

        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                policyIdentifier, UserHandle.myUserId()))
                .thenReturn(policyEnforcementInfo);

        mHelper.setAdminPolicyRestriction(policyIdentifier);

        assertThat(mHelper.isRestrictionEnforcedByAdvancedProtection()).isFalse();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkRestrictionAndSetDisabled_policyTransparencyRefactorEnabled_disabledByAdmin() {
        final String restriction = "restriction";
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                        UserHandle.SYSTEM)));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(
                policyEnforcementInfo);

        mHelper.checkRestrictionAndSetDisabled(restriction, UserHandle.myUserId());

        assertThat(mHelper.isDisabledByAdmin()).isTrue();
        assertThat(mHelper.mRestriction).isNotNull();
        assertThat(mHelper.mRestriction.isUserRestriction()).isTrue();
        assertThat(mHelper.mRestriction.getRestriction()).isEqualTo(restriction);
    }


    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkAdminRestrictionEnforced_userRestriction_disabledByAdmin() {
        final String restriction = "restriction";
        final EnforcingAdmin admin = new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                UserHandle.SYSTEM);
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(admin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(
                policyEnforcementInfo);
        mHelper.setUserRestriction(restriction);

        assertThat(mHelper.checkAdminRestrictionEnforced()).isEqualTo(admin);
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkAdminRestrictionEnforced_adminPolicy_disabledByAdmin() {
        final String restriction = "restriction";
        final EnforcingAdmin admin = new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                UserHandle.SYSTEM);
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(admin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(restriction,
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);
        mHelper.setAdminPolicyRestriction(restriction);

        assertThat(mHelper.checkAdminRestrictionEnforced()).isEqualTo(admin);
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkAdminRestrictionEnforced_userRestriction_disabledBySupervision() {
        final String restriction = "restriction";
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(mSupervisionAdmin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(restriction,
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);
        mHelper.setAdminPolicyRestriction(restriction);

        assertThat(mHelper.checkAdminRestrictionEnforced()).isEqualTo(mSupervisionAdmin);
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkRestrictionEnforced_userRestriction_disabledByAdmin() {
        final String restriction = "restriction";
        final EnforcingAdmin admin = new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                UserHandle.SYSTEM, mAdmin);
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(admin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(
                policyEnforcementInfo);

        mHelper.setUserRestriction(restriction);
        RestrictedLockUtils.EnforcedAdmin expectedAdmin = new RestrictedLockUtils.EnforcedAdmin(
                mAdmin, restriction, UserHandle.of(UserHandle.myUserId()));
        assertThat(mHelper.checkRestrictionEnforced()).isEqualTo(expectedAdmin);
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkRestrictionEnforced_adminPolicy_disabledByAdmin() {
        final String restriction = "restriction";
        final EnforcingAdmin admin = new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                UserHandle.SYSTEM, mAdmin);
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(admin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                restriction,
                UserHandle.myUserId())).thenReturn(
                policyEnforcementInfo);

        mHelper.setAdminPolicyRestriction(restriction);
        RestrictedLockUtils.EnforcedAdmin expectedAdmin = new RestrictedLockUtils.EnforcedAdmin(
                mAdmin, restriction, UserHandle.of(UserHandle.myUserId()));
        assertThat(mHelper.checkRestrictionEnforced()).isEqualTo(expectedAdmin);
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkPolicyAndSetDisabled_disabledByAdmin() {
        final String restriction = "restriction";
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                        UserHandle.SYSTEM)));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(restriction,
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);

        mHelper.checkPolicyAndSetDisabled(restriction, UserHandle.myUserId());

        assertThat(mHelper.isDisabledByAdmin()).isTrue();
        assertThat(mHelper.mRestriction).isNotNull();
        assertThat(mHelper.mRestriction.isUserRestriction()).isFalse();
        assertThat(mHelper.mRestriction.getRestriction()).isEqualTo(restriction);
    }

    @Test
    @DisableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void setDisabledByAdmin_bySupervision_prefEnabled_beforeRefactor() {
        ComponentName supervisionComponent = new ComponentName(
                "com.google.android.gms.supervision",
                "com.google.android.gms.kids.account.receiver.ProfileOwnerReceiver");
        final RestrictedLockUtils.EnforcedAdmin enforcedAdmin =
                new RestrictedLockUtils.EnforcedAdmin(
                        supervisionComponent, "restriction", UserHandle.of(UserHandle.myUserId()));

        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        mHelper.setUserRestriction("restriction");
        mHelper.setDisabledByAdmin(enforcedAdmin);

        verify(mPreference).setEnabled(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void setDisabledByAdmin_bySupervision_prefEnabled_afterRefactor() {
        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        mHelper.setUserRestriction("restriction");
        mHelper.setDisabledByEnforcingAdmin(mSupervisionAdmin);

        verify(mPreference).setEnabled(true);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void performClick_isOverridableBySupervision_startsActivity() {
        Activity mockActivity = mock(Activity.class);
        when(mockActivity.canStartActivityForResult()).thenReturn(true);
        doReturn(mDevicePolicyManager)
                .when(mockActivity)
                .getSystemService(DevicePolicyManager.class);
        doReturn(mUserManager).when(mockActivity).getSystemService(Context.USER_SERVICE);
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager)
                .when(mockActivity)
                .getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled())
                .thenReturn(true);

        RestrictedPreferenceHelper localHelper =
                new RestrictedPreferenceHelper(mockActivity, mPreference, null);

        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        when(mPreference.getKey()).thenReturn("test_key");
        localHelper.setUserRestriction("restriction");

        boolean result = localHelper.performClick();

        assertThat(result).isTrue();
        org.mockito.ArgumentCaptor<Intent> intentCaptor =
                org.mockito.ArgumentCaptor.forClass(Intent.class);
        verify(mockActivity)
                .startActivityForResult(
                        (String) org.mockito.ArgumentMatchers.isNull(),
                        intentCaptor.capture(),
                        eq(RestrictedPreferenceHelper.REQUEST_BYPASS_SUPERVISION_RESTRICTION),
                        (android.os.Bundle) org.mockito.ArgumentMatchers.isNull());
        Intent intent = intentCaptor.getValue();
        assertThat(intent.getAction()).isEqualTo(Settings.ACTION_BYPASS_SUPERVISION_RESTRICTION);
        assertThat(intent.getStringExtra(Settings.EXTRA_SUPERVISION_RESTRICTION))
                .isEqualTo("restriction");
        assertThat(intent.getStringExtra(Settings.EXTRA_SUPERVISION_PREFERENCE_KEY))
                .isEqualTo("test_key");
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void performClick_isOverridableBySupervision_enforcedOnOtherUser_showsAdminDialog() {
        Activity mockActivity = mock(Activity.class);
        when(mockActivity.canStartActivityForResult()).thenReturn(true);
        doReturn(mDevicePolicyManager)
                .when(mockActivity)
                .getSystemService(DevicePolicyManager.class);
        doReturn(mUserManager).when(mockActivity).getSystemService(Context.USER_SERVICE);
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager)
                .when(mockActivity)
                .getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(false);

        RestrictedPreferenceHelper localHelper =
                new RestrictedPreferenceHelper(mockActivity, mPreference, null);

        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        when(mPreference.getKey()).thenReturn("test_key");
        localHelper.setUserRestriction("restriction");

        boolean result = localHelper.performClick();

        assertThat(result).isFalse();
        verify(mockActivity, never())
                .startActivityForResult(
                        (String) any(),
                        any(),
                        anyInt(),
                        (android.os.Bundle) any());
        verify(mockActivity, never()).startActivity(any(Intent.class));
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @DisableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    @Test
    public void constructor_hasBaseUserRestriction_isOnlyEnforcedBySystem_doesNotSetRestriction() {
        final String restriction = "restriction";
        final TypedArray typedArray = mock(TypedArray.class);
        final TypedValue typedValue = new TypedValue();
        typedValue.type = TypedValue.TYPE_STRING;
        typedValue.string = restriction;
        when(typedArray.peekValue(R.styleable.RestrictedPreference_userRestriction))
                .thenReturn(typedValue);
        doReturn(typedArray).when(mContext).obtainStyledAttributes(any(), any());

        // Provide a PolicyEnforcementInfo that is only enforced by the system
        final EnforcingAdmin admin = new EnforcingAdmin(
                "android",
                new SystemAuthority("android"),
                UserHandle.SYSTEM,
                /* componentName= */ null);
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(List.of(admin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);

        // When helper is instantiated, it checks the restriction via AttributeSet
        mHelper = new RestrictedPreferenceHelper(mContext, mPreference, mock(AttributeSet.class));

        // Because it's only enforced by the system, the restriction isn't tracked or enforced.
        assertThat(mHelper.checkAdminRestrictionEnforced()).isNull();
        assertThat(mHelper.isDisabledByAdmin()).isFalse();
        assertThat(mHelper.mRestriction).isNull();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void constructor_hasBaseUserRestriction_notOnlyEnforcedBySystem_setsRestriction() {
        final String restriction = "restriction";
        final TypedArray typedArray = mock(TypedArray.class);
        final TypedValue typedValue = new TypedValue();
        typedValue.type = TypedValue.TYPE_STRING;
        typedValue.string = restriction;
        when(typedArray.peekValue(R.styleable.RestrictedPreference_userRestriction))
                .thenReturn(typedValue);
        doReturn(typedArray).when(mContext).obtainStyledAttributes(any(), any());

        // Provide a PolicyEnforcementInfo that is enforced by a DPC
        final EnforcingAdmin admin = new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                UserHandle.SYSTEM);
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(List.of(admin));
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);

        // When helper is instantiated, it checks the restriction via AttributeSet
        mHelper = new RestrictedPreferenceHelper(mContext, mPreference, mock(AttributeSet.class));

        // Because it's enforced by a DPC, the restriction is tracked and enforced.
        assertThat(mHelper.checkAdminRestrictionEnforced()).isEqualTo(admin);
        assertThat(mHelper.mRestriction).isNotNull();
        assertThat(mHelper.mRestriction.isUserRestriction()).isTrue();
        assertThat(mHelper.mRestriction.getRestriction()).isEqualTo(restriction);
    }

    @DisableFlags({
            Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
            FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES
    })
    @Test
    public void constructor_flagDisabled_hasBaseUserRestriction_doesNotSetRestriction() {
        final String restriction = "restriction";
        final TypedArray typedArray = mock(TypedArray.class);
        final TypedValue typedValue = new TypedValue();
        typedValue.type = TypedValue.TYPE_STRING;
        typedValue.string = restriction;
        when(typedArray.peekValue(R.styleable.RestrictedPreference_userRestriction))
                .thenReturn(typedValue);
        doReturn(typedArray).when(mContext).obtainStyledAttributes(any(), any());

        when(mUserManager.hasBaseUserRestriction(eq(restriction), any())).thenReturn(true);

        mHelper = new RestrictedPreferenceHelper(mContext, mPreference, mock(AttributeSet.class));

        assertThat(mHelper.mRestriction).isNull();
    }

    @DisableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void constructor_flagDisabled_noBaseUserRestriction_setsRestriction() {
        final String restriction = "restriction";
        final TypedArray typedArray = mock(TypedArray.class);
        final TypedValue typedValue = new TypedValue();
        typedValue.type = TypedValue.TYPE_STRING;
        typedValue.string = restriction;
        when(typedArray.peekValue(R.styleable.RestrictedPreference_userRestriction))
                .thenReturn(typedValue);
        doReturn(typedArray).when(mContext).obtainStyledAttributes(any(), any());

        when(mUserManager.hasBaseUserRestriction(eq(restriction), any())).thenReturn(false);

        mHelper = new RestrictedPreferenceHelper(mContext, mPreference, mock(AttributeSet.class));

        assertThat(mHelper.mRestriction).isNotNull();
        assertThat(mHelper.mRestriction.isUserRestriction()).isTrue();
        assertThat(mHelper.mRestriction.getRestriction()).isEqualTo(restriction);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void hasTrailingIcon_supervisionEnabled_returnsTrue() {
        mHelper.setUserRestriction(UserManager.DISALLOW_FACTORY_RESET);

        assertThat(mHelper.hasTrailingIcon()).isTrue();
        assertThat(mHelper.getTrailingIcon()).isNotNull();
        assertThat(mHelper.getTrailingIconResourceId())
                .isEqualTo(com.android.internal.R.drawable.ic_account_child_invert);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void hasTrailingIcon_supervisionDisabled_returnsFalse() {
        SupervisionManager mockSupervisionManager =
                mContext.getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(false);

        mHelper.setUserRestriction(UserManager.DISALLOW_FACTORY_RESET);

        assertThat(mHelper.hasTrailingIcon()).isFalse();
        assertThat(mHelper.getTrailingIcon()).isNull();
        assertThat(mHelper.getTrailingIconResourceId()).isEqualTo(0);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void hasTrailingIcon_restrictionNotInDefaultSupervisionSet_returnsFalse() {
        mHelper.setUserRestriction(UserManager.DISALLOW_CONFIG_BLUETOOTH);

        assertThat(mHelper.hasTrailingIcon()).isFalse();
        assertThat(mHelper.getTrailingIcon()).isNull();
        assertThat(mHelper.getTrailingIconResourceId()).isEqualTo(0);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void hasTrailingIcon_disabledBySupervision_returnsTrue() {
        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        mHelper.setUserRestriction("restriction");

        assertThat(mHelper.hasTrailingIcon()).isTrue();
        assertThat(mHelper.getTrailingIcon()).isNotNull();
        assertThat(mHelper.getTrailingIconResourceId())
                .isEqualTo(com.android.internal.R.drawable.ic_account_child_invert);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void isDisabledBySupervisionOverridable_returnsTrue() {
        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        mHelper.setUserRestriction("restriction");

        assertThat(mHelper.isDisabledBySupervisionOverridable()).isTrue();
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void hasTrailingIcon_flagDisabled_returnsFalse() {
        mHelper.setUserRestriction(UserManager.DISALLOW_FACTORY_RESET);

        assertThat(mHelper.hasTrailingIcon()).isFalse();
        assertThat(mHelper.getTrailingIcon()).isNull();
        assertThat(mHelper.getTrailingIconResourceId()).isEqualTo(0);
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void onAttachedToHierarchy_usesStoredUserId() {
        final String restriction = "restriction";
        final int targetUserId = UserHandle.myUserId() + 10;
        final EnforcingAdmin admin = new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                UserHandle.of(targetUserId));
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(admin));

        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                targetUserId)).thenReturn(policyEnforcementInfo);

        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(null);

        mHelper.checkRestrictionAndSetDisabled(restriction, targetUserId);
        assertThat(mHelper.isDisabledByAdmin()).isTrue();

        mHelper.onAttachedToHierarchy();
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void checkAdminRestrictionEnforced_usesStoredUserId() {
        final String restriction = "restriction";
        final int targetUserId = UserHandle.myUserId() + 10;
        final EnforcingAdmin admin = new EnforcingAdmin(mPackage, DpcAuthority.DPC_AUTHORITY,
                UserHandle.of(targetUserId));
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(admin));

        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                targetUserId)).thenReturn(policyEnforcementInfo);

        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(null);

        mHelper.checkRestrictionAndSetDisabled(restriction, targetUserId);

        assertThat(mHelper.checkAdminRestrictionEnforced()).isEqualTo(admin);
    }

    @Test
    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void setSupervisionOverridable_updatesDisableState() {
        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        assertThat(mHelper.setSupervisionOverridable(false)).isFalse();
        mHelper.setUserRestriction("restriction");
        mHelper.setDisabledByEnforcingAdmin(mSupervisionAdmin);
        assertThat(mHelper.isDisabledByAdmin()).isTrue();

        assertThat(mHelper.setSupervisionOverridable(true)).isTrue();
        assertThat(mHelper.isDisabledByAdmin()).isFalse();

        assertThat(mHelper.setSupervisionOverridable(false)).isTrue();
        assertThat(mHelper.isDisabledByAdmin()).isTrue();
    }

    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    @Test
    public void constructor_supervisionSettingsSessionUpdatesEnabled_setsRestriction() {
        final String restriction = "restriction";
        final TypedArray typedArray = mock(TypedArray.class);
        final TypedValue typedValue = new TypedValue();
        typedValue.type = TypedValue.TYPE_STRING;
        typedValue.string = restriction;
        when(typedArray.peekValue(R.styleable.RestrictedPreference_userRestriction))
                .thenReturn(typedValue);
        doReturn(typedArray).when(mContext).obtainStyledAttributes(any(), any());

        mHelper = new RestrictedPreferenceHelper(mContext, mPreference, mock(AttributeSet.class));

        assertThat(mHelper.mRestriction).isNotNull();
        assertThat(mHelper.mRestriction.isUserRestriction()).isTrue();
        assertThat(mHelper.mRestriction.getRestriction()).isEqualTo(restriction);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void testRegistryLifecycle() {
        Intent intent = new Intent(UserManager.ACTION_USER_RESTRICTIONS_CHANGED);
        ShadowApplication shadowApplication = Shadows.shadowOf(RuntimeEnvironment.application);

        // 1. Verify initially no receiver is registered
        assertThat(shadowApplication.getReceiversForIntent(intent)).isEmpty();

        // 2. Attach helper -> Verify receiver gets registered
        mHelper.onAttached();
        assertThat(shadowApplication.getReceiversForIntent(intent)).isNotEmpty();

        // 3. Detach helper -> Verify receiver gets unregistered
        mHelper.onDetached();
        assertThat(shadowApplication.getReceiversForIntent(intent)).isEmpty();
    }
}


