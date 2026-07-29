/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static com.android.settingslib.RestrictedLockUtils.EnforcedAdmin.createDefaultEnforcedAdminWithRestriction;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.app.admin.Authority;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyResourcesManager;
import android.app.admin.DpcAuthority;
import android.app.admin.EnforcingAdmin;
import android.app.admin.PolicyEnforcementInfo;
import android.app.admin.SystemAuthority;
import android.app.admin.flags.Flags;
import android.app.ecm.EnhancedConfirmationManager;
import android.app.supervision.SupervisionManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.ImageView;

import androidx.preference.PreferenceViewHolder;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowApplication;

@RunWith(RobolectricTestRunner.class)
public class RestrictedSwitchPreferenceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final int SIZE = 50;
    private final Authority mAdvancedProtectionAuthority = new SystemAuthority(
            ADVANCED_PROTECTION_SYSTEM_ENTITY);

    private AutoCloseable mMockCloseable;
    private RestrictedSwitchPreference mPreference;
    private Context mContext;
    private PreferenceViewHolder mViewHolder;
    private View mRootView;
    private ImageView mImageView;
    @Mock
    private DevicePolicyManager mDevicePolicyManager;
    @Mock
    private DevicePolicyResourcesManager mDevicePolicyResourcesManager;
    @Mock
    private AccessibilityManager mAccessibilityManager;
    @Mock
    private EnhancedConfirmationManager mEcManager;

    @Before
    public void setUp() {
        mMockCloseable = MockitoAnnotations.openMocks(this);
        mContext = spy(ApplicationProvider.getApplicationContext());
        mPreference = new RestrictedSwitchPreference(mContext);
        mRootView = View.inflate(mContext, R.layout.restricted_switch_preference,
                null /* parent */);
        mViewHolder = PreferenceViewHolder.createInstanceForTests(mRootView);
        mImageView = (ImageView) mViewHolder.findViewById(android.R.id.icon);
        doReturn(mDevicePolicyResourcesManager).when(mDevicePolicyManager).getResources();
        doReturn(mDevicePolicyManager).when(mContext).getSystemService(DevicePolicyManager.class);
        doReturn(mAccessibilityManager).when(mContext)
                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        doReturn(mEcManager).when(mContext)
                .getSystemService(Context.ECM_ENHANCED_CONFIRMATION_SERVICE);
    }

    @After
    public void tearDown() throws Exception {
        if (mPreference != null) {
            mPreference.onDetached();
        }
        mMockCloseable.close();
    }

    @Test
    public void onBindViewHolder_setIconSize_shouldHaveCorrectLayoutParam() {
        mPreference.setIconSize(SIZE);

        mPreference.onBindViewHolder(mViewHolder);

        assertThat(mImageView.getLayoutParams().height).isEqualTo(SIZE);
        assertThat(mImageView.getLayoutParams().width).isEqualTo(SIZE);
    }

    @Test
    public void onBindViewHolder_notSetIconSize_shouldHaveCorrectLayoutParam() {
        mPreference.onBindViewHolder(mViewHolder);

        assertThat(mImageView.getLayoutParams().height).isEqualTo(
                ViewGroup.LayoutParams.WRAP_CONTENT);
        assertThat(mImageView.getLayoutParams().width).isEqualTo(
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Test
    public void performClick_withAccessibility_notDisabled_keepsDefaultSummary() {
        mPreference.setSummary("default summary");

        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        assertThat(mPreference.getSummary().toString()).isEqualTo("default summary");

        mPreference.performClick();

        assertThat(mPreference.getSummary().toString()).isEqualTo("default summary");
    }

    @Test
    public void performClick_withAccessibility_disabledByAdmin_keepsDisabledSummary() {
        when(mDevicePolicyResourcesManager.getString(any(), any())).thenReturn("test");
        when(mContext.getString(
                com.android.settingslib.widget.restricted.R.string.disabled_by_admin))
                    .thenReturn("test");
        doNothing().when(mContext).startActivityAsUser(any(), any());
        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        mPreference.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin());

        assertThat(mPreference.getSummary().toString()).isEqualTo("test");

        mPreference.performClick();

        assertThat(mPreference.getSummary().toString()).isEqualTo("test");
    }

    @Test
    public void performClick_withAccessibility_disabledByAdvancedProtection_keepsDefaultSummary() {
        mPreference.setSummary("default summary");

        when(mDevicePolicyManager.getEnforcingAdmin(anyInt(), any())).thenReturn(
                new EnforcingAdmin("pkg.test", mAdvancedProtectionAuthority, UserHandle.of(
                        UserHandle.myUserId()), new ComponentName("admin", "adminclass")));
        doNothing().when(mContext).startActivityAsUser(any(), any());
        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        mPreference.setDisabledByAdmin(createDefaultEnforcedAdminWithRestriction("identifier"));

        assertThat(mPreference.getSummary().toString()).isEqualTo("default summary");

        mPreference.performClick();

        assertThat(mPreference.getSummary().toString()).isEqualTo("default summary");
    }

    @Test
    public void performClick_withAccessibility_disabledByEcm_keepsDisabledSummary()
            throws PackageManager.NameNotFoundException {
        when(mEcManager.isRestricted(any(), any())).thenReturn(true);
        when(mEcManager.createRestrictedSettingDialogIntent(any(), any()))
                .thenReturn(mock(Intent.class));
        when(mContext.getString(R.string.disabled_by_app_ops_text)).thenReturn("test");
        doNothing().when(mContext).startActivity(any());
        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        mPreference.checkEcmRestrictionAndSetDisabled("setting", "pkg.test",
                /* settingEnabled */ false);

        assertThat(mPreference.getSummary().toString()).isEqualTo("test");

        mPreference.performClick();

        assertThat(mPreference.getSummary().toString()).isEqualTo("test");
    }

    @EnableFlags(Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    @Test
    public void setDisabledByAdmin_withAccessibility_keepsDisabledSummary() {
        when(mDevicePolicyResourcesManager.getString(any(), any())).thenReturn("test");
        when(mContext.getString(
                com.android.settingslib.widget.restricted.R.string.disabled_by_admin))
                .thenReturn("test");
        doNothing().when(mContext).startActivityAsUser(any(), any());
        when(mAccessibilityManager.isEnabled()).thenReturn(true);
        EnforcingAdmin enforcingAdmin = new EnforcingAdmin("pkg.test", DpcAuthority.DPC_AUTHORITY,
                UserHandle.of(UserHandle.myUserId()), new ComponentName("admin", "adminclass"));

        mPreference.setDisabledByAdmin(enforcingAdmin);

        assertThat(mPreference.getSummary().toString()).isEqualTo("test");

        mPreference.performClick();

        assertThat(mPreference.getSummary().toString()).isEqualTo("test");
    }

    @Test
    public void setUserRestriction_notEnforced_preferenceRemainsEnabled() {
        // Set a user restriction that is not currently enforced
        mPreference.setUserRestriction("test_restriction");

        // Verify the observable state reflects that the preference is still enabled
        assertThat(mPreference.isEnabled()).isTrue();
        assertThat(mPreference.isDisabledByAdmin()).isFalse();
    }

    @Test
    public void checkRestrictionAndSetDisabled_notEnforced_preferenceRemainsEnabled() {
        // Check a user restriction that is not currently enforced
        mPreference.checkRestrictionAndSetDisabled("test_restriction");

        // Verify the observable state reflects that the preference is still enabled
        assertThat(mPreference.isEnabled()).isTrue();
        assertThat(mPreference.isDisabledByAdmin()).isFalse();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void onBindViewHolder_supervisionEnabled_addsSupervisionIcon() {
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager).when(mContext).getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(true);

        mPreference.setUserRestriction(UserManager.DISALLOW_FACTORY_RESET);
        mPreference.onBindViewHolder(mViewHolder);

        ViewGroup widgetFrame = (ViewGroup) mViewHolder.findViewById(android.R.id.widget_frame);
        assertThat(widgetFrame.getVisibility()).isEqualTo(View.VISIBLE);

        View supervisionIcon = widgetFrame.findViewWithTag(
                RestrictedPreferenceHelper.TAG_TRAILING_ICON);
        assertThat(supervisionIcon).isNotNull();
        assertThat(supervisionIcon.getVisibility()).isEqualTo(View.VISIBLE);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void onBindViewHolder_supervisionDisabled_removesSupervisionIcon() {
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager).when(mContext).getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(false);

        mPreference.setUserRestriction(UserManager.DISALLOW_FACTORY_RESET);
        mPreference.onBindViewHolder(mViewHolder);

        ViewGroup widgetFrame = (ViewGroup) mViewHolder.findViewById(android.R.id.widget_frame);
        View supervisionIcon = widgetFrame.findViewWithTag(
                RestrictedPreferenceHelper.TAG_TRAILING_ICON);
        assertThat(supervisionIcon).isNull();
    }

    @Test
    @EnableFlags({
            Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
            FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES
    })
    public void userRestrictionUpdateRegistryLifecycle() {
        Intent intent = new Intent(UserManager.ACTION_USER_RESTRICTIONS_CHANGED);
        ShadowApplication shadowApplication =
                Shadows.shadowOf((Application) mContext.getApplicationContext());

        // 1. Verify initially no receiver is registered
        assertThat(shadowApplication.getReceiversForIntent(intent)).isEmpty();

        // 2. Attach preference -> Verify receiver gets registered
        mPreference.onAttached();
        assertThat(shadowApplication.getReceiversForIntent(intent)).isNotEmpty();

        // 3. Detach preference -> Verify receiver gets unregistered
        mPreference.onDetached();
        assertThat(shadowApplication.getReceiversForIntent(intent)).isEmpty();
    }

    @Test
    @EnableFlags({
            Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
            FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES
    })
    public void broadcastUserRestrictionRefresh_updatesIcon() {
        mPreference.onAttached();

        final String restriction = UserManager.DISALLOW_FACTORY_RESET;
        mPreference.setUserRestriction(restriction);

        // Bind initially - icon should not be present
        mPreference.onBindViewHolder(mViewHolder);
        ViewGroup widgetFrame = (ViewGroup) mViewHolder.findViewById(android.R.id.widget_frame);
        View initialIcon = widgetFrame.findViewWithTag(
                RestrictedPreferenceHelper.TAG_TRAILING_ICON);
        assertThat(initialIcon).isNull();

        // Mock SupervisionManager
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager).when(mContext)
                .getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(true);

        UserManager userManager = mContext.getSystemService(UserManager.class);
        Shadows.shadowOf(userManager).setUserRestriction(
                UserHandle.of(UserHandle.myUserId()), restriction, true);

        // Send broadcast and idle looper
        mContext.sendBroadcast(new Intent(UserManager.ACTION_USER_RESTRICTIONS_CHANGED));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        // Bind again and verify the supervision icon is added and visible
        mPreference.onBindViewHolder(mViewHolder);
        View supervisionIcon = widgetFrame.findViewWithTag(
                RestrictedPreferenceHelper.TAG_TRAILING_ICON);
        assertThat(supervisionIcon).isNotNull();
        assertThat(supervisionIcon.getVisibility()).isEqualTo(View.VISIBLE);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
        FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES
    })
    public void setSupervisionOverridable_updatesDisableState() {
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager).when(mContext).getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(true);

        EnforcingAdmin supervisionAdmin =
                new EnforcingAdmin(
                        "pkg.test",
                        new SystemAuthority(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                        UserHandle.of(UserHandle.myUserId()),
                        new ComponentName("admin", "adminclass"));
        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(any(), anyInt()))
                .thenReturn(mockInfo);

        mPreference.setSupervisionOverridable(false);
        mPreference.checkRestrictionAndSetDisabled(
                UserManager.DISALLOW_ADD_USER, UserHandle.myUserId());
        mPreference.setDisabledByAdmin(supervisionAdmin);
        assertThat(mPreference.isDisabledByAdmin()).isTrue();

        mPreference.setSupervisionOverridable(true);
        assertThat(mPreference.isDisabledByAdmin()).isFalse();

        mPreference.setSupervisionOverridable(false);
        assertThat(mPreference.isDisabledByAdmin()).isTrue();
    }
}


