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

package com.android.settingslib.collapsingtoolbar;

import static com.google.common.truth.Truth.assertThat;

import android.os.Bundle;

import androidx.annotation.Nullable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

/** Tests for {@link CollapsingToolbarBaseActivity}. */
@RunWith(RobolectricTestRunner.class)
public class CollapsingToolbarBaseActivityTest {

    @Test
    public void onCreate_initializesThemeAndActivityCleanly() {
        TestActivity activity = Robolectric.buildActivity(TestActivity.class).setup().get();

        assertThat(activity).isNotNull();
        assertThat(activity.getTheme()).isNotNull();
    }

    public static class TestActivity extends CollapsingToolbarBaseActivity {
        @Override
        protected void onCreate(@Nullable Bundle savedInstanceState) {
            setTheme(com.android.settingslib.widget.theme.R.style.Theme_SubSettingsBase);
            super.onCreate(savedInstanceState);
        }
    }
}
