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

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.CheckBox;
import android.widget.RadioButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.preference.CheckBoxPreference;
import androidx.preference.PreferenceViewHolder;
import androidx.core.view.ViewCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import android.view.accessibility.AccessibilityNodeInfo;

import com.android.settingslib.widget.preference.selector.R;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Selector preference (checkbox or radio button) with an optional additional widget.
 *
 * Functionally speaking, it's a CheckBoxPreference. When styled like a radio button,
 * it only "looks like" a RadioButtonPreference.
 *
 * In other words, there's no "RadioButtonPreferenceGroup" in this
 * implementation. When you check one preference, if you want to
 * uncheck all the other preferences, you should do that by code yourself.
 *
 * SelectorWithWidgetPreference can assign a extraWidgetListener to show a gear icon
 * on the right side that can open another page.
 */
public class SelectorWithWidgetPreference extends CheckBoxPreference {
    @VisibleForTesting
    static final int DEFAULT_MAX_LINES = 2;

    /**
     * Interface definition for a callback to be invoked when the preference is clicked.
     */
    public interface OnClickListener {
        /**
         * Called when a preference has been clicked.
         *
         * @param emiter The clicked preference
         */
        void onRadioButtonClicked(SelectorWithWidgetPreference emiter);
    }

    private OnClickListener mListener = null;
    private View mAppendix;
    private int mAppendixVisibility = -1;

    private View mExtraWidgetContainer;
    private ImageView mExtraWidget;
    @Nullable private String mExtraWidgetContentDescription;
    private boolean mIsCheckBox = false;  // whether to display this button as a checkbox

    private View.OnClickListener mExtraWidgetOnClickListener;
    private Consumer<ImageView> mExtraWidgetOnBindConsumer;
    private int mTitleMaxLines;
    private Locale mLocale;


    /**
     * Perform inflation from XML and apply a class-specific base style.
     *
     * @param context  The {@link Context} this is associated with, through which it can
     *                 access the current theme, resources, {@link SharedPreferences}, etc.
     * @param attrs    The attributes of the XML tag that is inflating the preference
     * @param defStyle An attribute in the current theme that contains a reference to a style
     *                 resource that supplies default values for the view. Can be 0 to not
     *                 look for defaults.
     */
    public SelectorWithWidgetPreference(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyle) {
        super(applyExpressivePreferenceThemeOverlay(context), attrs, defStyle);
        init(context, attrs, defStyle, /* defStyleRes= */ 0);
    }

    /**
     * Perform inflation from XML and apply a class-specific base style.
     *
     * @param context The {@link Context} this is associated with, through which it can
     *                access the current theme, resources, {@link SharedPreferences}, etc.
     * @param attrs   The attributes of the XML tag that is inflating the preference
     */
    public SelectorWithWidgetPreference(Context context, AttributeSet attrs) {
        super(applyExpressivePreferenceThemeOverlay(context), attrs);
        init(context, attrs, /* defStyleAttr= */ 0, /* defStyleRes= */ 0);
    }

    /**
     * Constructor to create a preference, which will display with a checkbox style.
     *
     * @param context    The {@link Context} this is associated with.
     * @param isCheckbox Whether this preference should display as a checkbox.
     */
    public SelectorWithWidgetPreference(Context context, boolean isCheckbox) {
        super(applyExpressivePreferenceThemeOverlay(context), null);
        mIsCheckBox = isCheckbox;
        init(context, /* attrs= */ null, /* defStyleAttr= */ 0, /* defStyleRes= */ 0);
    }

    /**
     * Constructor to create a preference.
     *
     * @param context The Context this is associated with.
     */
    public SelectorWithWidgetPreference(Context context) {
        this(context, null);
    }

    /**
     * Sets the callback to be invoked when this preference is clicked by the user.
     *
     * @param listener The callback to be invoked
     */
    public void setOnClickListener(OnClickListener listener) {
        mListener = listener;
    }

    /**
     * Processes a click on the preference.
     */
    @Override
    public void onClick() {
        if (mListener != null) {
            mListener.onRadioButtonClicked(this);
        }
    }

    /**
     * Binds the created View to the data for this preference.
     *
     * <p>This is a good place to grab references to custom Views in the layout and set
     * properties on them.
     *
     * <p>Make sure to call through to the superclass's implementation.
     *
     * @param holder The ViewHolder that provides references to the views to fill in. These views
     *               will be recycled, so you should not hold a reference to them after this method
     *               returns.
     */
    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);

        View summaryContainer = holder.findViewById(R.id.summary_container);
        if (summaryContainer != null) {
            summaryContainer.setVisibility(
                    TextUtils.isEmpty(getSummary()) ? View.GONE : View.VISIBLE);
            mAppendix = holder.findViewById(R.id.appendix);
            if (mAppendix != null && mAppendixVisibility != -1) {
                mAppendix.setVisibility(mAppendixVisibility);
            }
        }

        mExtraWidget = (ImageView) holder.findViewById(R.id.selector_extra_widget);
        mExtraWidgetContainer = holder.findViewById(R.id.selector_extra_widget_container);

        setExtraWidgetOnClickListener(mExtraWidgetOnClickListener);

        if (mExtraWidget != null) {
            mExtraWidget.setContentDescription(mExtraWidgetContentDescription != null
                    ? mExtraWidgetContentDescription
                    : getContext().getString(R.string.settings_label));
            if (mExtraWidgetOnBindConsumer != null) {
                mExtraWidgetOnBindConsumer.accept(mExtraWidget);
            }
        }

        TextView title = (TextView) holder.findViewById(android.R.id.title);
        title.setMaxLines(mTitleMaxLines);
        if (mLocale != null) {
            if (title != null && !TextUtils.isEmpty(getTitle())) {
                title.setTextLocale(mLocale);
            }
            TextView summary = (TextView) holder.findViewById(android.R.id.summary);
            if (summary != null && !TextUtils.isEmpty(getSummary())) {
                summary.setTextLocale(mLocale);
            }
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfoCompat info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (mIsCheckBox) {
            info.setClassName(CheckBox.class.getName());
        } else {
            info.setClassName(RadioButton.class.getName());
        }
        info.setCheckable(true);
        if (isChecked()) {
            info.setChecked(AccessibilityNodeInfo.CHECKED_STATE_TRUE);
        } else {
            info.setChecked(AccessibilityNodeInfo.CHECKED_STATE_FALSE);
        }
    }

    /**
     * Set the visibility state of appendix view.
     *
     * @param visibility One of {@link View#VISIBLE}, {@link View#INVISIBLE}, or {@link View#GONE}.
     */
    public void setAppendixVisibility(int visibility) {
        if (mAppendix != null) {
            mAppendix.setVisibility(visibility);
        }
        mAppendixVisibility = visibility;
    }

    /**
     * Sets the callback to be invoked when extra widget is clicked by the user.
     *
     * @param listener The callback to be invoked
     */
    public void setExtraWidgetOnClickListener(View.OnClickListener listener) {
        mExtraWidgetOnClickListener = listener;

        if (mExtraWidget == null || mExtraWidgetContainer == null) {
            return;
        }

        mExtraWidget.setOnClickListener(mExtraWidgetOnClickListener);

        mExtraWidgetContainer.setVisibility((mExtraWidgetOnClickListener != null)
                ? View.VISIBLE : View.GONE);
    }

    /**
     * Sets the content description of the extra widget. If {@code null}, a default content
     * description will be used ("Settings").
     */
    public void setExtraWidgetContentDescription(@Nullable String contentDescription) {
        if (!TextUtils.equals(mExtraWidgetContentDescription, contentDescription)) {
            mExtraWidgetContentDescription = contentDescription;
            notifyChanged();
        }
    }

    /**
     * Sets a consumer which will receive a callback when the extra widget is bound.
     * The callback will include a reference to the widget.
     * This allows extra setup to be performed after binding.
     */
    public void setExtraWidgetOnBindConsumer(
            Consumer<ImageView> consumer) {
        if (!consumer.equals(mExtraWidgetOnBindConsumer)) {
            mExtraWidgetOnBindConsumer = consumer;
        }
    }

    /**
     * Returns whether this preference is a checkbox.
     */
    public boolean isCheckBox() {
        return mIsCheckBox;
    }

    private void init(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        if (mIsCheckBox) {
            setWidgetLayoutResource(R.layout.settingslib_preference_widget_checkbox);
        } else {
            setWidgetLayoutResource(R.layout.settingslib_preference_widget_radiobutton);
        }
        setLayoutResource(R.layout.settingslib_preference_selector_with_widget);
        setIconSpaceReserved(false);

        final TypedArray a =
                context.obtainStyledAttributes(
                        attrs, R.styleable.SelectorWithWidgetPreference, defStyleAttr, defStyleRes);
        mTitleMaxLines =
                a.getInt(R.styleable.SelectorWithWidgetPreference_titleMaxLines, DEFAULT_MAX_LINES);
        a.recycle();
    }

    @NonNull
    private static Context applyExpressivePreferenceThemeOverlay(@NonNull Context context) {
        TypedArray typedArray = context.obtainStyledAttributes(new int[] {
                com.android.settingslib.widget.theme.R.attr
                        .expressiveSelectorWithWidgetPreferenceTheme});
        // Since the context is shared, only try to apply the theme if it 's not resolved.
        if (typedArray.getResourceId(0, Resources.ID_NULL) == Resources.ID_NULL) {
            context.getTheme().applyStyle(
                    R.style.ThemeOverlay_ExpressiveSelectorWithWidgetPreference, false);
        }
        typedArray.recycle();
        return context;
    }

    /**
     * Returns the extra widget for the preference.
     * @return The extra widget.
     */
    public View getExtraWidget() {
        return mExtraWidget;
    }


    /**
     * Sets the maximum number of lines for the title.
     *
     * @param titleMaxLines The maximum number of lines for the title.
     */
    public void setTitleMaxLines(int titleMaxLines) {
        if (titleMaxLines != mTitleMaxLines) {
            mTitleMaxLines = titleMaxLines;
            notifyChanged();
        }
    }

    /**
     * Set the default {@link Locale} of the text in this TextView.
     *
     * @param locale the {@link Locale} for drawing text, must not be null.
     */
    public void setTextLocale(Locale locale) {
        if (locale != null && !locale.equals(mLocale)) {
            mLocale = locale;
            notifyChanged();
        }
    }
}
