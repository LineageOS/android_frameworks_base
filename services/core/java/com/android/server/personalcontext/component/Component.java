/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.personalcontext.component;

import android.annotation.Hide;
import android.annotation.NonNull;

import java.io.PrintWriter;
import java.util.UUID;

/**
 * Interface for all component implementations (triggers, refiners, understanders, transformers, and
 * renderers).
 */
@Hide
public interface Component {
    /** Returns the identifier for this component. */
    UUID getComponentId();

    /** Releases this component and guarantees it will never be used again. */
    default void release() {
        // By default do nothing.
    }

    /**
     * Dumps detailed component state with the given indentation prefix.
     *
     * @param fout PrintWriter to write to
     * @param prefix String prefix for line indentation
     */
    default void dump(@NonNull PrintWriter fout, @NonNull String prefix) {
        // By default do nothing.
    }
}
