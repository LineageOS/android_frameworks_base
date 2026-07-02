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
import java.util.List;

/** Read-only interface for a visual node in a view hierarchy. */
public interface VisualNode {
    /** Gets the autofill id of this node. */
    @NonNull
    AutofillId getAutofillId();

    /** Gets the autofill id of the parent node, or null if it's a root node. */
    @Nullable
    AutofillId getParentAutofillId();

    /** Gets the list of autofill ids of the children of this node. */
    @NonNull
    List<AutofillId> getChildrenAutofillIds();

    /** Gets the properties of this visual node. */
    @NonNull
    VisualPropertySet getVisualPropertySet();

    /** Gets the text content associated with this node. */
    @Nullable
    String getText();

    /** Gets the timestamp of the last update to this node. */
    long getLastUpdateTimestampMillis();

    /** Returns true if the node is a top-level node with no parents. */
    boolean isTopLevel();
}
