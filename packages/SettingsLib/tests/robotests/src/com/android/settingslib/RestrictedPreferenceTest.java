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

package com.android.settingslib;

import static android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.app.admin.DevicePolicyIdentifiers;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyResourcesManager;
import android.app.admin.EnforcingAdmin;
import android.app.admin.PolicyEnforcementInfo;
import android.app.admin.SystemAuthority;
import android.app.supervision.SupervisionManager;
import android.app.supervision.flags.Flags;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.View;
import android.view.ViewGroup;

import androidx.preference.PreferenceViewHolder;
import androidx.test.core.app.ApplicationProvider;

import com.android.settingslib.widget.preference.twotarget.R;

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

import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class RestrictedPreferenceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private AutoCloseable mMockCloseable;
    private RestrictedPreference mPreference;
    private Context mContext;
    private PreferenceViewHolder mViewHolder;
    private View mRootView;
    @Mock
    private DevicePolicyManager mDevicePolicyManager;
    @Mock
    private DevicePolicyResourcesManager mDevicePolicyResourcesManager;
    @Mock
    private UserManager mUserManager;

    private final ComponentName mAdmin = new ComponentName("admin", "adminclass");
    private final EnforcingAdmin mSupervisionAdmin = new EnforcingAdmin("package.test",
            new SystemAuthority(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
            UserHandle.of(UserHandle.myUserId()), mAdmin);

    @Before
    public void setUp() {
        mMockCloseable = MockitoAnnotations.openMocks(this);
        mContext = spy(ApplicationProvider.getApplicationContext());
        mPreference = new RestrictedPreference(mContext);
        mRootView = View.inflate(mContext, R.layout.preference_two_target, null /* parent */);
        mViewHolder = PreferenceViewHolder.createInstanceForTests(mRootView);
        doReturn(mDevicePolicyResourcesManager).when(mDevicePolicyManager).getResources();
        doReturn(mDevicePolicyManager).when(mContext).getSystemService(DevicePolicyManager.class);
        doReturn(mUserManager).when(mContext).getSystemService(Context.USER_SERVICE);
        when(mUserManager.hasBaseUserRestriction(anyString(), any())).thenReturn(false);
    }

    @After
    public void tearDown() throws Exception {
        if (mPreference != null) {
            mPreference.onDetached();
        }
        mMockCloseable.close();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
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
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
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
            FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
            Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES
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
            FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
            Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES
    })
    public void broadcastUserRestrictionRefresh_updatesIcon() {
        mPreference.onAttached();

        final String restriction = UserManager.DISALLOW_FACTORY_RESET;
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(mSupervisionAdmin));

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

        // Mock DPM state change
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);

        when(mUserManager.hasUserRestriction(restriction)).thenReturn(true);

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
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void setEnabled_true_whenDisabledByAdmin_clearsAdminDisabledState() {
        mPreference.setDisabledByAdmin(mSupervisionAdmin);
        assertThat(mPreference.isDisabledByAdmin()).isTrue();

        mPreference.setEnabled(true);

        assertThat(mPreference.isDisabledByAdmin()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    public void checkRestrictionAndSetDisabled_restrictionEnforced_disablesPreference() {
        final String restriction = UserManager.DISALLOW_FACTORY_RESET;
        final PolicyEnforcementInfo policyEnforcementInfo = new PolicyEnforcementInfo(
                List.of(mSupervisionAdmin));

        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(
                DevicePolicyIdentifiers.getIdentifierForUserRestriction(restriction),
                UserHandle.myUserId())).thenReturn(policyEnforcementInfo);

        mPreference.checkRestrictionAndSetDisabled(restriction);
        assertThat(mPreference.isDisabledByAdmin()).isTrue();
    }

    @Test
    @EnableFlags({
        FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
        Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES
    })
    public void setSupervisionOverridable_updatesDisableState() {
        SupervisionManager mockSupervisionManager = mock(SupervisionManager.class);
        doReturn(mockSupervisionManager).when(mContext).getSystemService(SupervisionManager.class);
        when(mockSupervisionManager.isSupervisionEnabled()).thenReturn(true);

        PolicyEnforcementInfo mockInfo = mock(PolicyEnforcementInfo.class);
        when(mockInfo.isOnlyEnforcedBySupervisionSystemEntity()).thenReturn(true);
        when(mockInfo.isOnlyEnforcedBySupervision()).thenReturn(true);
        when(mDevicePolicyManager.getEnforcingAdminsForPolicy(anyString(), anyInt()))
                .thenReturn(mockInfo);

        mPreference.setSupervisionOverridable(false);
        mPreference.setUserRestriction("restriction");
        mPreference.setDisabledByAdmin(mSupervisionAdmin);
        assertThat(mPreference.isDisabledByAdmin()).isTrue();

        mPreference.setSupervisionOverridable(true);
        assertThat(mPreference.isDisabledByAdmin()).isFalse();

        mPreference.setSupervisionOverridable(false);
        assertThat(mPreference.isDisabledByAdmin()).isTrue();
    }
}

