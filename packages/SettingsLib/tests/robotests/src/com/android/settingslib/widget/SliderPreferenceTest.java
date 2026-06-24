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

package com.android.settingslib.widget;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.view.View;

import androidx.preference.PreferenceViewHolder;

import com.android.settingslib.widget.preference.slider.R;

import com.google.android.material.slider.Slider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class SliderPreferenceTest {

    private Context mContext;
    private SliderPreference mPreference;
    private PreferenceViewHolder mViewHolder;
    private View mRootView;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.application;
        mPreference = new SliderPreference(mContext, null);
        mRootView = View.inflate(
                mContext, R.layout.settingslib_expressive_preference_slider, null /* parent */);
        mViewHolder = PreferenceViewHolder.createInstanceForTests(mRootView);
    }

    @Test
    public void onBindViewHolder_maxEqualMin_disablesSliderAndDoesNotThrow() {
        mPreference.setMin(0);
        mPreference.setMax(0);
        mPreference.setEnabled(true);

        mPreference.onBindViewHolder(mViewHolder);

        Slider slider = (Slider) mViewHolder.findViewById(R.id.slider);
        assertThat(slider.isEnabled()).isFalse();
    }

    @Test
    public void onBindViewHolder_maxGreaterThanMin_enablesSlider() {
        mPreference.setMin(0);
        mPreference.setMax(100);
        mPreference.setEnabled(true);

        mPreference.onBindViewHolder(mViewHolder);

        Slider slider = (Slider) mViewHolder.findViewById(R.id.slider);
        assertThat(slider.isEnabled()).isTrue();
    }
}
