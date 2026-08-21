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

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.settingslib.widget.SettingsThemeHelper;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Tests for {@link CollapsingToolbarBaseActivity}. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {CollapsingToolbarBaseActivityTest.ShadowSettingsThemeHelper.class})
public class CollapsingToolbarBaseActivityTest {

    @After
    public void tearDown() {
        ShadowSettingsThemeHelper.setExpressiveTheme(false);
    }

    @Test
    public void onCreate_nonExpressiveTheme_initializesThemeAndActivityCleanly() {
        ShadowSettingsThemeHelper.setExpressiveTheme(false);
        TestActivity activity = Robolectric.buildActivity(TestActivity.class).setup().get();

        assertThat(activity).isNotNull();
        assertThat(activity.getTheme()).isNotNull();
    }

    @Test
    public void onCreate_expressiveTheme_setsWindowBackgroundToColorBackground() {
        ShadowSettingsThemeHelper.setExpressiveTheme(true);
        TestActivity activity = Robolectric.buildActivity(TestActivity.class).setup().get();

        assertThat(activity).isNotNull();
        TypedValue value = new TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.colorBackground, value, true);

        assertThat(activity.getWindow().getDecorView().getBackground())
                .isInstanceOf(ColorDrawable.class);
        ColorDrawable background =
                (ColorDrawable) activity.getWindow().getDecorView().getBackground();
        assertThat(background.getColor()).isEqualTo(value.data);
    }

    @Test
    public void onCreate_expressiveTheme_noColorBackground_fallsBackToSurfaceContainer() {
        ShadowSettingsThemeHelper.setExpressiveTheme(true);
        TestActivityWithoutBg activity =
                Robolectric.buildActivity(TestActivityWithoutBg.class).setup().get();

        assertThat(activity).isNotNull();
        int fallbackColor = activity.getColor(
                com.android.settingslib.widget.theme.R.color
                        .settingslib_materialColorSurfaceContainer);

        assertThat(activity.getWindow().getDecorView().getBackground())
                .isInstanceOf(ColorDrawable.class);
        ColorDrawable background =
                (ColorDrawable) activity.getWindow().getDecorView().getBackground();
        assertThat(background.getColor()).isEqualTo(fallbackColor);
    }

    /** Test activity subclassing {@link CollapsingToolbarBaseActivity}. */
    public static class TestActivity extends CollapsingToolbarBaseActivity {
        @Override
        protected void onCreate(@Nullable Bundle savedInstanceState) {
            setTheme(com.android.settingslib.widget.theme.R.style.Theme_SubSettingsBase);
            super.onCreate(savedInstanceState);
        }
    }

    /** Test activity without pre-defined colorBackground. */
    public static class TestActivityWithoutBg extends CollapsingToolbarBaseActivity {
        @Override
        protected void onCreate(@Nullable Bundle savedInstanceState) {
            setTheme(android.R.style.Theme_NoTitleBar);
            super.onCreate(savedInstanceState);
        }
    }

    /** Shadow for {@link SettingsThemeHelper}. */
    @Implements(SettingsThemeHelper.class)
    public static class ShadowSettingsThemeHelper {
        private static boolean sIsExpressiveTheme;

        /** Returns whether expressive theme is enabled. */
        @Implementation
        public static boolean isExpressiveTheme(@NonNull Context context) {
            return sIsExpressiveTheme;
        }

        /** Sets whether expressive theme is enabled for testing. */
        public static void setExpressiveTheme(boolean isExpressiveTheme) {
            sIsExpressiveTheme = isExpressiveTheme;
        }
    }
}
