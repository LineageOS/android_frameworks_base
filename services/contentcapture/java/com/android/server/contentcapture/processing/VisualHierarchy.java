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
import java.util.Collection;

/** Read-only interface for a tree hierarchy of visual nodes. */
public interface VisualHierarchy {
    /** Obtains the root nodes currently in the hierarchy. */
    @NonNull
    Collection<VisualNode> getRootNodes();

    /** Obtains all nodes currently in the hierarchy. */
    @NonNull
    Collection<VisualNode> getAllNodes();

    /** Obtains the node with the provided id, if one currently exists in the hierarchy. */
    @Nullable
    VisualNode getNode(@NonNull AutofillId id);
}
