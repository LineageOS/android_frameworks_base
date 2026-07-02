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
package com.android.server.contentcapture.processing;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Bundle;
import android.os.LocaleList;
import android.view.autofill.AutofillValue;
import android.view.View;
import java.util.List;

/**
 * Describes properties for a visual node. The properties on this object correspond to the
 * properties in the android.app.assist.AssistStructure.ViewNode class from the Android Framework.
 * It provides a read-only view of the properties that can be shared with consumers safely.
 */
public interface VisualPropertySet {
    VisualPropertySet UNKNOWN_PROPERTIES =
            new VisualPropertySet() {
                @Override
                public long getLastUpdateTimestampMillis() {
                    return -1;
                }

                @Override
                public int getLeft() {
                    return 0;
                }

                @Override
                public int getTop() {
                    return 0;
                }

                @Override
                public int getWidth() {
                    return 0;
                }

                @Override
                public int getHeight() {
                    return 0;
                }

                @Override
                public String getClassName() {
                    return null;
                }

                @Override
                public boolean isVisible() {
                    return false;
                }

                @Override
                public String getResourceId() {
                    return null;
                }

                @Override
                public int getScrollX() {
                    return 0;
                }

                @Override
                public int getScrollY() {
                    return 0;
                }

                @Override
                public boolean isAssistBlocked() {
                    return false;
                }

                @Override
                public boolean isEnabled() {
                    return false;
                }

                @Override
                public boolean isClickable() {
                    return false;
                }

                @Override
                public boolean isLongClickable() {
                    return false;
                }

                @Override
                public boolean isContextClickable() {
                    return false;
                }

                @Override
                public boolean isFocusable() {
                    return false;
                }

                @Override
                public boolean isFocused() {
                    return false;
                }

                @Override
                public boolean isAccessibilityFocused() {
                    return false;
                }

                @Override
                public boolean isCheckable() {
                    return false;
                }

                @Override
                public boolean isChecked() {
                    return false;
                }

                @Override
                public boolean isSelected() {
                    return false;
                }

                @Override
                public boolean isActivated() {
                    return false;
                }

                @Override
                public boolean isOpaque() {
                    return false;
                }

                @Override
                public CharSequence getContentDescription() {
                    return null;
                }

                @Override
                public String getHint() {
                    return null;
                }

                @Override
                public int getTextSelectionStart() {
                    return 0;
                }

                @Override
                public int getTextSelectionEnd() {
                    return 0;
                }

                @Override
                public int getTextColor() {
                    return 0;
                }

                @Override
                public int getTextBackgroundColor() {
                    return 0;
                }

                @Override
                public float getTextSize() {
                    return 0;
                }

                @Override
                public int getTextStyle() {
                    return 0;
                }

                @Override
                public int[] getTextLineCharOffsets() {
                    return new int[0];
                }

                @Override
                public int[] getTextLineBaseLines() {
                    return new int[0];
                }

                @Override
                public int getInputType() {
                    return 0;
                }

                @Override
                public int getMinTextEms() {
                    return 0;
                }

                @Override
                public int getMaxTextEms() {
                    return 0;
                }

                @Override
                public int getMaxTextLength() {
                    return 0;
                }

                @Override
                public String getTextIdEntry() {
                    return null;
                }

                @Override
                public int getAutofillType() {
                    return View.AUTOFILL_TYPE_NONE;
                }

                @Override
                public String[] getAutofillHints() {
                    return new String[0];
                }

                @Override
                public String getAutofillValue() {
                    return null;
                }

                @Override
                public CharSequence[] getAutofillOptions() {
                    return new CharSequence[0];
                }

                @Override
                public String[] getReceiveContentMimeTypes() {
                    return new String[0];
                }

                @Override
                public LocaleList getLocaleList() {
                    return null;
                }

                @Override
                public Bundle getExtras() {
                    return null;
                }
            };

    long getLastUpdateTimestampMillis();

    int getLeft();

    int getTop();

    int getWidth();

    int getHeight();

    @Nullable
    String getClassName();

    boolean isVisible();

    @Nullable
    String getResourceId();

    int getScrollX();

    int getScrollY();

    boolean isAssistBlocked();

    boolean isEnabled();

    boolean isClickable();

    boolean isLongClickable();

    boolean isContextClickable();

    boolean isFocusable();

    boolean isFocused();

    boolean isAccessibilityFocused();

    boolean isCheckable();

    boolean isChecked();

    boolean isSelected();

    boolean isActivated();

    boolean isOpaque();

    @Nullable
    CharSequence getContentDescription();

    @Nullable
    String getHint();

    int getTextSelectionStart();

    int getTextSelectionEnd();

    int getTextColor();

    int getTextBackgroundColor();

    float getTextSize();

    int getTextStyle();

    @NonNull
    int[] getTextLineCharOffsets();

    @NonNull
    int[] getTextLineBaseLines();

    int getInputType();

    int getMinTextEms();

    int getMaxTextEms();

    int getMaxTextLength();

    @Nullable
    String getTextIdEntry();

    int getAutofillType();

    @NonNull
    String[] getAutofillHints();

    @Nullable
    String getAutofillValue();

    @NonNull
    CharSequence[] getAutofillOptions();

    @NonNull
    String[] getReceiveContentMimeTypes();

    @Nullable
    LocaleList getLocaleList();

    @Nullable
    Bundle getExtras();
}
