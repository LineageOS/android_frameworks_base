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
import android.view.autofill.AutofillId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Mutable implementation of {@link VisualNode} that allows adding/removing children and updating
 * text.
 */
public final class MutableVisualNode implements VisualNode {
    @NonNull private final AutofillId mId;
    @Nullable private final AutofillId mParentId;
    @NonNull private final VisualPropertySet mProperties;
    @NonNull private final List<AutofillId> mChildren = new ArrayList<>();
    @Nullable private String mText;
    private long mLastUpdateTimestampMillis;

    public MutableVisualNode(
            @NonNull AutofillId id,
            @Nullable AutofillId parentId,
            @NonNull VisualPropertySet properties) {
        mId = id;
        mParentId = parentId;
        mProperties = properties;
        mLastUpdateTimestampMillis = properties.getLastUpdateTimestampMillis();
    }

    @Override
    @NonNull
    public AutofillId getAutofillId() {
        return mId;
    }

    @Override
    @Nullable
    public AutofillId getParentAutofillId() {
        return mParentId;
    }

    @Override
    @NonNull
    public List<AutofillId> getChildrenAutofillIds() {
        return Collections.unmodifiableList(mChildren);
    }

    @Override
    @NonNull
    public VisualPropertySet getVisualPropertySet() {
        return mProperties;
    }

    @Override
    @Nullable
    public String getText() {
        return mText;
    }

    @Override
    public long getLastUpdateTimestampMillis() {
        return mLastUpdateTimestampMillis;
    }

    @Override
    public boolean isTopLevel() {
        return mParentId == null;
    }

    public void setText(@Nullable String text, long timestamp) {
        mText = text;
        mLastUpdateTimestampMillis = timestamp;
    }

    public void addChild(@NonNull AutofillId childId) {
        mChildren.add(childId);
    }

    public void addChildAtIndex(@NonNull AutofillId childId, int index) {
        int addIndex = index < 0 ? 0 : index;
        if (addIndex >= mChildren.size()) {
            mChildren.add(childId);
        } else {
            mChildren.add(addIndex, childId);
        }
    }

    public void removeChild(@NonNull AutofillId childId) {
        mChildren.remove(childId);
    }
}
