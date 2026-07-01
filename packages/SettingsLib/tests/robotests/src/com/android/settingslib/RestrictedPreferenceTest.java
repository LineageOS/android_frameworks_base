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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyResourcesManager;
import android.app.supervision.SupervisionManager;
import android.app.supervision.flags.Flags;
import android.content.Context;
import android.os.UserManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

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

    @Before
    public void setUp() {
        mMockCloseable = MockitoAnnotations.openMocks(this);
        mContext = spy(ApplicationProvider.getApplicationContext());
        mPreference = new RestrictedPreference(mContext);
        mRootView = View.inflate(mContext, R.layout.preference_two_target, null /* parent */);
        mViewHolder = PreferenceViewHolder.createInstanceForTests(mRootView);
        doReturn(mDevicePolicyResourcesManager).when(mDevicePolicyManager).getResources();
        doReturn(mDevicePolicyManager).when(mContext).getSystemService(DevicePolicyManager.class);
    }

    @After
    public void tearDown() throws Exception {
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
}

