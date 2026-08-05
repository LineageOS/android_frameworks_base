/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.systemui.statusbar.phone;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.testing.TestableLooper;
import android.view.LayoutInflater;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.systemui.SysuiTestCase;
import com.android.systemui.headline.shared.StatusBarHeadline;
import com.android.systemui.res.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
@TestableLooper.RunWithLooper
public class KeyguardStatusBarViewTest extends SysuiTestCase {

    private KeyguardStatusBarView mKeyguardStatusBarView;

    @Before
    public void setup() throws Exception {
        allowTestableLooperAsMainThread();
        mContext.getOrCreateTestableResources().addOverride(R.dimen.status_bar_padding_top, 20);
        mContext.getOrCreateTestableResources()
                .addOverride(R.dimen.status_bar_icons_padding_top, 10);
        TestableLooper.get(this).runWithLooper(() -> {
            mKeyguardStatusBarView =
                    (KeyguardStatusBarView) LayoutInflater.from(mContext)
                            .inflate(R.layout.keyguard_status_bar, null);
        });
    }

    @Test
    public void userSwitcherChip_defaultVisibilityIsGone() {
        assertThat(mKeyguardStatusBarView.findViewById(
                R.id.user_switcher_container).getVisibility()).isEqualTo(
                View.GONE);
    }

    @Test
    public void setTopClipping_clippingUpdated() {
        int topClipping = 40;

        mKeyguardStatusBarView.setTopClipping(topClipping);

        assertThat(mKeyguardStatusBarView.getClipBounds().top).isEqualTo(topClipping);
    }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    public void updateSubviewsPadding_headlineEnabled_topPaddingIsZero() {
        View statusIconArea = mKeyguardStatusBarView.findViewById(R.id.status_icon_area);
        View carrierLabel = mKeyguardStatusBarView.findViewById(R.id.keyguard_carrier_text);

        mKeyguardStatusBarView.onConfigurationChanged(mContext.getResources().getConfiguration());

        assertThat(statusIconArea.getPaddingTop()).isEqualTo(0);
        assertThat(carrierLabel.getPaddingTop()).isEqualTo(0);
    }

    @Test
    @DisableFlags(StatusBarHeadline.FLAG_NAME)
    public void updateSubviewsPadding_headlineDisabled_usesResourcePaddingTop() {
        View statusIconArea = mKeyguardStatusBarView.findViewById(R.id.status_icon_area);
        View carrierLabel = mKeyguardStatusBarView.findViewById(R.id.keyguard_carrier_text);

        mKeyguardStatusBarView.onConfigurationChanged(mContext.getResources().getConfiguration());

        assertThat(statusIconArea.getPaddingTop()).isEqualTo(20);
        assertThat(carrierLabel.getPaddingTop()).isEqualTo(20);
    }
}
