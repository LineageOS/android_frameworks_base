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
import android.text.TextUtils;
import android.view.View;
import android.view.contentcapture.ViewNode;
import android.view.autofill.AutofillValue;

/** Wrapper around ViewNode which provides VisualPropertySet */
public class VisualPropertySetWrapper implements VisualPropertySet {
    private final ViewNode mNode;
    private final long mLastUpdateTimestampMillis;
    private @Nullable String mResourceId;

    public VisualPropertySetWrapper(@NonNull ViewNode node, long lastUpdateTimestampMillis) {
        mNode = node;
        mLastUpdateTimestampMillis = lastUpdateTimestampMillis;
    }

    @Override
    public long getLastUpdateTimestampMillis() {
        return mLastUpdateTimestampMillis;
    }

    @Override
    public int getLeft() {
        return mNode.getLeft();
    }

    @Override
    public int getTop() {
        return mNode.getTop();
    }

    @Override
    public int getWidth() {
        return mNode.getWidth();
    }

    @Override
    public int getHeight() {
        return mNode.getHeight();
    }

    @Override
    public @Nullable String getClassName() {
        return mNode.getClassName();
    }

    @Override
    public boolean isVisible() {
        return mNode.getVisibility() == View.VISIBLE;
    }

    @Override
    public @Nullable String getResourceId() {
        if (mResourceId != null) {
            return mResourceId;
        }
        StringBuilder resourceIdBuilder = new StringBuilder();
        if (mNode.getId() != View.NO_ID) {
            if (!TextUtils.isEmpty(mNode.getIdPackage())
                    || !TextUtils.isEmpty(mNode.getIdType())
                    || !TextUtils.isEmpty(mNode.getIdEntry())) {
                resourceIdBuilder.append(replaceNullString(mNode.getIdPackage()));
                resourceIdBuilder.append('/');
                resourceIdBuilder.append(replaceNullString(mNode.getIdType()));
                resourceIdBuilder.append(':');
                resourceIdBuilder.append(replaceNullString(mNode.getIdEntry()));
            } else {
                resourceIdBuilder.append('{');
                resourceIdBuilder.append(mNode.getId());
                resourceIdBuilder.append('}');
            }
        }
        mResourceId = resourceIdBuilder.toString();
        return mResourceId;
    }

    @Override
    public int getScrollX() {
        return mNode.getScrollX();
    }

    @Override
    public int getScrollY() {
        return mNode.getScrollY();
    }

    @Override
    public boolean isAssistBlocked() {
        return mNode.isAssistBlocked();
    }

    @Override
    public boolean isEnabled() {
        return mNode.isEnabled();
    }

    @Override
    public boolean isClickable() {
        return mNode.isClickable();
    }

    @Override
    public boolean isLongClickable() {
        return mNode.isLongClickable();
    }

    @Override
    public boolean isContextClickable() {
        return mNode.isContextClickable();
    }

    @Override
    public boolean isFocusable() {
        return mNode.isFocusable();
    }

    @Override
    public boolean isFocused() {
        return mNode.isFocused();
    }

    @Override
    public boolean isAccessibilityFocused() {
        return mNode.isAccessibilityFocused();
    }

    @Override
    public boolean isCheckable() {
        return mNode.isCheckable();
    }

    @Override
    public boolean isChecked() {
        return mNode.isChecked();
    }

    @Override
    public boolean isSelected() {
        return mNode.isSelected();
    }

    @Override
    public boolean isActivated() {
        return mNode.isActivated();
    }

    @Override
    public boolean isOpaque() {
        return mNode.isOpaque();
    }

    @Override
    public @Nullable CharSequence getContentDescription() {
        return mNode.getContentDescription();
    }

    @Override
    public @Nullable String getHint() {
        return mNode.getHint();
    }

    @Override
    public int getTextSelectionStart() {
        return mNode.getTextSelectionStart();
    }

    @Override
    public int getTextSelectionEnd() {
        return mNode.getTextSelectionEnd();
    }

    @Override
    public int getTextColor() {
        return mNode.getTextColor();
    }

    @Override
    public int getTextBackgroundColor() {
        return mNode.getTextBackgroundColor();
    }

    @Override
    public float getTextSize() {
        return mNode.getTextSize();
    }

    @Override
    public int getTextStyle() {
        return mNode.getTextStyle();
    }

    @Override
    @NonNull
    public int[] getTextLineCharOffsets() {
        int[] offsets = mNode.getTextLineCharOffsets();
        return offsets == null ? new int[0] : offsets;
    }

    @Override
    @NonNull
    public int[] getTextLineBaseLines() {
        int[] baselines = mNode.getTextLineBaselines();
        return baselines == null ? new int[0] : baselines;
    }

    @Override
    public int getInputType() {
        return mNode.getInputType();
    }

    @Override
    public int getMinTextEms() {
        return mNode.getMinTextEms();
    }

    @Override
    public int getMaxTextEms() {
        return mNode.getMaxTextEms();
    }

    @Override
    public int getMaxTextLength() {
        return mNode.getMaxTextLength();
    }

    @Override
    public @Nullable String getTextIdEntry() {
        return mNode.getTextIdEntry();
    }

    @Override
    public int getAutofillType() {
        return mNode.getAutofillType();
    }

    @Override
    @NonNull
    public String[] getAutofillHints() {
        String[] hints = mNode.getAutofillHints();
        return hints == null ? new String[0] : hints;
    }

    @Override
    public @Nullable String getAutofillValue() {
        return convertAutofillValue(mNode.getAutofillValue(), mNode.getAutofillType());
    }

    @Override
    @NonNull
    public CharSequence[] getAutofillOptions() {
        CharSequence[] options = mNode.getAutofillOptions();
        return options == null ? new CharSequence[0] : options;
    }

    @Override
    @NonNull
    public String[] getReceiveContentMimeTypes() {
        String[] mimeTypes = mNode.getReceiveContentMimeTypes();
        return mimeTypes == null ? new String[0] : mimeTypes;
    }

    @Override
    public @Nullable LocaleList getLocaleList() {
        return mNode.getLocaleList();
    }

    @Override
    public @Nullable Bundle getExtras() {
        return mNode.getExtras();
    }

    private static String replaceNullString(String s) {
        return ((s == null) ? "" : s);
    }

    private String convertAutofillValue(@Nullable AutofillValue value, int type) {
        if (value == null) {
            return null;
        }
        if (value.isText()) {
            return value.getTextValue().toString();
        } else if (value.isList()) {
            return String.valueOf(value.getListValue());
        } else if (value.isToggle()) {
            return String.valueOf(value.getToggleValue());
        } else if (value.isDate()) {
            return String.valueOf(value.getDateValue());
        }
        return value.toString();
    }
}
