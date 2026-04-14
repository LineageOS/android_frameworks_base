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

package com.android.settingslib.widget;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

import android.app.Application;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.preference.PreferenceViewHolder;
import androidx.test.core.app.ApplicationProvider;

import com.android.settingslib.widget.preference.selector.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import java.util.Locale;
import java.util.function.Consumer;

@RunWith(RobolectricTestRunner.class)
public class SelectorWithWidgetPreferenceTest {

    private Application mContext;
    private SelectorWithWidgetPreference mPreference;

    private View mExtraWidgetContainer;
    private View mExtraWidget;

    private boolean mIsClickListenerCalled;
    private View.OnClickListener mClickListener = new View.OnClickListener() {
        @Override
        public void onClick(View v) {
            mIsClickListenerCalled = true;
        }
    };

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mPreference = new SelectorWithWidgetPreference(mContext);

        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);
        mPreference.onBindViewHolder(preferenceViewHolder);

        mExtraWidgetContainer = view.findViewById(R.id.selector_extra_widget_container);
        mExtraWidget = view.findViewById(R.id.selector_extra_widget);
    }

    @Test
    public void shouldHaveRadioPreferenceLayout() {
        assertThat(mPreference.getLayoutResource()).isEqualTo(
                R.layout.settingslib_preference_selector_with_widget);
    }

    @Test
    public void shouldHaveRadioButtonWidgetLayoutByDefault() {
        assertThat(mPreference.getWidgetLayoutResource())
                .isEqualTo(R.layout.settingslib_preference_widget_radiobutton);
    }

    @Test
    public void shouldHaveCheckBoxWidgetLayoutIfSet() {
        mPreference = new SelectorWithWidgetPreference(mContext, true);
        assertThat(mPreference.getWidgetLayoutResource())
                .isEqualTo(R.layout.settingslib_preference_widget_checkbox);
    }

    @Test
    public void iconSpaceReservedShouldBeFalse() {
        assertThat(mPreference.isIconSpaceReserved()).isFalse();
    }

    @Test
    public void onBindViewHolder_withSummary_containerShouldBeVisible() {
        mPreference.setSummary("some summary");
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        mPreference.onBindViewHolder(preferenceViewHolder);

        View summaryContainer = view.findViewById(R.id.summary_container);
        assertEquals(View.VISIBLE, summaryContainer.getVisibility());
    }

    @Test
    public void onBindViewHolder_emptySummary_containerShouldBeGone() {
        mPreference.setSummary("");
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        mPreference.onBindViewHolder(preferenceViewHolder);

        View summaryContainer = view.findViewById(R.id.summary_container);
        assertEquals(View.GONE, summaryContainer.getVisibility());
    }

    @Test
    public void onBindViewHolder_noTitleMaxLinesSet_titleMaxLinesMatchesDefault() {
        AttributeSet attributeSet = Robolectric.buildAttributeSet().build();
        mPreference = new SelectorWithWidgetPreference(mContext, attributeSet);
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        mPreference.onBindViewHolder(preferenceViewHolder);

        TextView title = (TextView) preferenceViewHolder.findViewById(android.R.id.title);
        assertThat(title.getMaxLines()).isEqualTo(SelectorWithWidgetPreference.DEFAULT_MAX_LINES);
    }

    @Test
    public void onBindViewHolder_titleMaxLinesSet_titleMaxLinesUpdated() {
        final int titleMaxLines = 5;
        AttributeSet attributeSet = Robolectric.buildAttributeSet()
                .addAttribute(R.attr.titleMaxLines, String.valueOf(titleMaxLines))
                .build();
        mPreference = new SelectorWithWidgetPreference(mContext, attributeSet);
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        mPreference.onBindViewHolder(preferenceViewHolder);

        TextView title = (TextView) preferenceViewHolder.findViewById(android.R.id.title);
        assertThat(title.getMaxLines()).isEqualTo(titleMaxLines);
    }

    @Test
    public void setTitleMaxLines_updatesTitleViewMaxLines() {
        final int newMaxLines = 5;
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);
        TextView title = (TextView) preferenceViewHolder.findViewById(android.R.id.title);

        // Bind to set the initial state and verify it's the default.
        mPreference.onBindViewHolder(preferenceViewHolder);
        assertThat(title.getMaxLines()).isEqualTo(SelectorWithWidgetPreference.DEFAULT_MAX_LINES);

        // Set a new max lines value programmatically.
        mPreference.setTitleMaxLines(newMaxLines);

        // Re-bind the view holder to apply the change.
        mPreference.onBindViewHolder(preferenceViewHolder);

        // Assert that the TextView's max lines property is updated.
        assertThat(title.getMaxLines()).isEqualTo(newMaxLines);
    }

    @Test
    public void onBindViewHolder_appliesWidgetContentDescription() {
        mPreference = new SelectorWithWidgetPreference(mContext);
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), /* root= */ null);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        mPreference.setExtraWidgetContentDescription("this is clearer");
        mPreference.onBindViewHolder(preferenceViewHolder);

        View widget = preferenceViewHolder.findViewById(R.id.selector_extra_widget);
        assertThat(widget.getContentDescription().toString()).isEqualTo("this is clearer");

        mPreference.setExtraWidgetContentDescription(null);
        mPreference.onBindViewHolder(preferenceViewHolder);

        assertThat(widget.getContentDescription().toString()).isEqualTo("Settings");
    }

    @Test
    public void nullSummary_containerShouldBeGone() {
        mPreference.setSummary(null);
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        mPreference.onBindViewHolder(preferenceViewHolder);

        View summaryContainer = view.findViewById(R.id.summary_container);
        assertEquals(View.GONE, summaryContainer.getVisibility());
    }

    @Test
    public void setAppendixVisibility_setGone_shouldBeGone() {
        mPreference.setAppendixVisibility(View.GONE);
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder holder =
                PreferenceViewHolder.createInstanceForTests(view);

        mPreference.onBindViewHolder(holder);

        assertThat(holder.findViewById(R.id.appendix).getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    public void setExtraWidgetConsumer_getsCalled() {
        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder holder =
                PreferenceViewHolder.createInstanceForTests(view);
        Consumer<ImageView> consumer = (Consumer<ImageView>) Mockito.mock(Consumer.class);
        mPreference.setExtraWidgetOnBindConsumer(consumer);

        mPreference.onBindViewHolder(holder);

        verify(consumer).accept(any(ImageView.class));
    }

    @Test
    public void setExtraWidgetListener_setNull_extraWidgetShouldInvisible() {
        mPreference.setExtraWidgetOnClickListener(null);

        assertEquals(View.GONE, mExtraWidgetContainer.getVisibility());
    }

    @Test
    public void setExtraWidgetListener_extraWidgetShouldVisible() {
        mPreference.setExtraWidgetOnClickListener(mClickListener);

        assertEquals(View.VISIBLE, mExtraWidgetContainer.getVisibility());
    }

    @Test
    public void onClickListener_setExtraWidgetOnClickListener_ShouldCalled() {
        mPreference.setExtraWidgetOnClickListener(mClickListener);

        assertThat(mIsClickListenerCalled).isFalse();
        mExtraWidget.callOnClick();
        assertThat(mIsClickListenerCalled).isTrue();
    }

    @Test
    public void onBindViewHolder_withLocale_shouldSetTextLocaleToTitleAndSummary() {
        // Set title, summary, and a specific locale
        mPreference.setTitle("some title");
        mPreference.setSummary("some summary");
        mPreference.setTextLocale(Locale.CANADA_FRENCH);

        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        // Bind the view holder
        mPreference.onBindViewHolder(preferenceViewHolder);

        TextView title = (TextView) preferenceViewHolder.findViewById(android.R.id.title);
        TextView summary = (TextView) preferenceViewHolder.findViewById(android.R.id.summary);

        // Verify that the locale is applied to both title and summary TextViews
        assertThat(title.getTextLocale()).isEqualTo(Locale.CANADA_FRENCH);
        assertThat(summary.getTextLocale()).isEqualTo(Locale.CANADA_FRENCH);
    }

    @Test
    public void onBindViewHolder_emptyTitleAndSummary_shouldNotSetTextLocale() {
        // Set empty title and summary, and a specific locale
        mPreference.setTitle("");
        mPreference.setSummary("");
        mPreference.setTextLocale(Locale.CANADA_FRENCH);

        View view = LayoutInflater.from(mContext)
                .inflate(mPreference.getLayoutResource(), null /* root */);
        PreferenceViewHolder preferenceViewHolder =
                PreferenceViewHolder.createInstanceForTests(view);

        TextView title = (TextView) preferenceViewHolder.findViewById(android.R.id.title);
        TextView summary = (TextView) preferenceViewHolder.findViewById(android.R.id.summary);
        Locale defaultLocale = title.getTextLocale();

        // Bind the view holder
        mPreference.onBindViewHolder(preferenceViewHolder);

        // Verify that the locale is NOT applied because title and summary are empty
        assertThat(title.getTextLocale()).isEqualTo(defaultLocale);
        assertThat(summary.getTextLocale()).isEqualTo(defaultLocale);
    }
}
