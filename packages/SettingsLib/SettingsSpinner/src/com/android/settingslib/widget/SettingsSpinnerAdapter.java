/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static android.os.Build.VERSION.SDK_INT;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.android.settingslib.widget.SettingsSpinnerPreference.Style;
import com.android.settingslib.widget.spinner.R;

/**
 * An ArrayAdapter which was used by Spinner with settings style.
 *
 * @param <T> the data type to be loaded.
 */
public class SettingsSpinnerAdapter<T> extends ArrayAdapter<T> {

    private static final int DEFAULT_RESOURCE = R.layout.settings_spinner_view;
    private static final int DEFAULT_DROPDOWN_RESOURCE = R.layout.settings_spinner_dropdown_view;
    private static final int DEFAULT_EXPRESSIVE_RESOURCE =
            R.layout.settings_expressive_spinner_view;
    private static final int DEFAULT_EXPRESSIVE_DROPDOWN_RESOURCE =
            R.layout.settings_expressive_spinner_dropdown_view;
    private final LayoutInflater mDefaultInflater;
    private int mSelectedPosition = -1;
    private static final int DEFAULT_DROPDOWN_COLOR =
            com.android.settingslib.widget.theme.R.color.settingslib_materialColorOnSurface;
    private static final int DEFAULT_DROPDOWN_SELECTED_COLOR =
            com.android.settingslib.widget.theme.R.color.settingslib_materialColorOnPrimaryContainer;
    private ColorStateList mDropdownColor;
    private ColorStateList mDropdownSelectedColor;

    /**
     * Constructs a new SettingsSpinnerAdapter with the given context.
     * And it customizes title bar with a settings style.
     *
     * @param context The Context the view is running in, through which it can
     *                access the current theme, resources, etc.
     */
    public SettingsSpinnerAdapter(Context context) {
        super(context, getDefaultResource(context, Style.NORMAL));

        setDropDownViewResource(getDropdownResource(context));
        mDefaultInflater = LayoutInflater.from(context);

        if (SettingsThemeHelper.isExpressiveTheme(context)) {
            try {
                mDropdownColor = context.getColorStateList(DEFAULT_DROPDOWN_COLOR);
                mDropdownSelectedColor = context.getColorStateList(DEFAULT_DROPDOWN_SELECTED_COLOR);
            } catch (Resources.NotFoundException e) {
                // fallback for testing
                mDropdownColor = context.getColorStateList(android.R.color.black);
                mDropdownSelectedColor = context.getColorStateList(android.R.color.darker_gray);
            }
        }
    }

    public SettingsSpinnerAdapter(Context context, SettingsSpinnerPreference.Style style) {
        super(context, getDefaultResource(context, style));

        setDropDownViewResource(getDropdownResource(context));
        mDefaultInflater = LayoutInflater.from(context);

        if (SettingsThemeHelper.isExpressiveTheme(context)) {
            mDropdownColor = context.getColorStateList(DEFAULT_DROPDOWN_COLOR);
            mDropdownSelectedColor = context.getColorStateList(DEFAULT_DROPDOWN_SELECTED_COLOR);
        }
    }

    @Override
    public View getDropDownView(
            int position, @Nullable View convertView, @NonNull ViewGroup parent) {
        View view;
        if (convertView == null) {
            view = mDefaultInflater.inflate(getDropdownResource(getContext()), parent,
                    false /* attachToRoot */);
        } else {
            view = convertView;
        }
        TextView textView = view.findViewById(android.R.id.text1);
        ImageView iconView = view.findViewById(android.R.id.icon);
        boolean isSelected = position == mSelectedPosition;

        T item = getItem(position);
        textView.setText(item == null ? "" : item.toString());
        if (SettingsThemeHelper.isExpressiveTheme(getContext())) {
            textView.setTextColor((isSelected) ? mDropdownSelectedColor : mDropdownColor);
        }
        if (iconView != null) {
            iconView.setVisibility(isSelected ? View.VISIBLE : View.GONE);
        }

        ViewCompat.setAccessibilityDelegate(view, new AccessibilityDelegateCompat() {
            @Override
            public void onInitializeAccessibilityNodeInfo(
                    @NonNull View host,
                    @NonNull AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCollectionItemInfo(
                        AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
                            /* rowIndex= */ position,
                            /* rowSpan= */ 0,
                            /* columnIndex= */ 0,
                            /* columnSpan= */ 1,
                            /* heading= */ false,
                            /* selected= */ false));
                info.setStateDescription(getContext().getString(isSelected
                        ? com.android.settingslib.widget.theme.R.string
                                .settingslib_spinner_item_selected
                        : com.android.settingslib.widget.theme.R.string
                                .settingslib_spinner_item_not_selected));
                info.setClickable(true);
                info.addAction(
                        new AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                                AccessibilityNodeInfoCompat.ACTION_CLICK, null));
            }

            @Override
            public boolean performAccessibilityAction(
                    @NonNull View host,
                    int action,
                    @Nullable Bundle args) {
                if (action == AccessibilityNodeInfoCompat.ACTION_CLICK) {
                    // Trigger the selection on the parent AdapterView.
                    if (parent instanceof AdapterView) {
                        return ((AdapterView<?>) parent)
                                .performItemClick(host, position, getItemId(position));
                    }
                }
                return super.performAccessibilityAction(host, action, args);
            }
        });

        return view;
    }

    public void setSelectedPosition(int pos) {
        mSelectedPosition = pos;
    }

    private static int getDefaultResourceWithStyle(Style style) {
        switch (style) {
            case NORMAL -> {
                return DEFAULT_EXPRESSIVE_RESOURCE;
            }
            case LARGE -> {
                return R.layout.settings_expressive_spinner_view_large;
            }
            case FULL_WIDTH -> {
                return R.layout.settings_expressive_spinner_view_full;
            }
            case OUTLINED -> {
                return R.layout.settings_expressive_spinner_view_outlined;
            }
            case LARGE_OUTLINED -> {
                return R.layout.settings_expressive_spinner_view_large_outlined;
            }
            case FULL_OUTLINED -> {
                return R.layout.settings_expressive_spinner_view_full_outlined;
            }
            default -> {
                return DEFAULT_RESOURCE;
            }
        }
    }

    /**
     * In overridded {@link #getView(int, View, ViewGroup)}, use this method to get default view.
     */
    public View getDefaultView(ViewGroup parent) {
        return mDefaultInflater.inflate(
                getDefaultResource(getContext(), Style.NORMAL), parent, false /* attachToRoot */);
    }

    /**
     * In overridded {@link #getDropDownView(int, View, ViewGroup)}, use this method to get default
     * drop down view.
     */
    public View getDefaultDropDownView(ViewGroup parent) {
        return mDefaultInflater.inflate(
                getDropdownResource(getContext()), parent, false /* attachToRoot */);
    }

    private static int getDefaultResource(Context context, Style style) {
        int resId = SettingsThemeHelper.isExpressiveTheme(context)
                ? getDefaultResourceWithStyle(style) : DEFAULT_DROPDOWN_RESOURCE;
        return (SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                ? resId : android.R.layout.simple_spinner_dropdown_item;
    }

    private static int getDropdownResource(Context context) {
        int resId = SettingsThemeHelper.isExpressiveTheme(context)
                ? DEFAULT_EXPRESSIVE_DROPDOWN_RESOURCE : DEFAULT_DROPDOWN_RESOURCE;
        return (SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                ? resId : android.R.layout.simple_spinner_dropdown_item;
    }
}
