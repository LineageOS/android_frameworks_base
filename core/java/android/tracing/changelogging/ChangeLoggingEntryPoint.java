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

package android.tracing.changelogging;

import android.annotation.Hide;

/**
 * Interface providing entry point methods for a class hierarchy tracked via the changelogging tool
 * (go/wm-change-logging). This interface allows client code to depend on the default fallback
 * methods and compile also when the changelogging tool is disabled and the actual entry point
 * methods are not code-generated/injected into the tracked class hierarchy.
 */
@Hide
public interface ChangeLoggingEntryPoint {
    /**
     * Executes the **full** logging logic to serialize the entire state of a tracked object.
     * This method is generally invoked when an object is logged for the first time and a capture
     * of the full initial state is required.
     *
     * @param writer the {@link ChangeLoggingWriter} instance to serialize the data.
     */
    default void changeLoggingLogAll(ChangeLoggingWriter writer) {}

    /**
     * Executes the **incremental** logging logic to only log fields that have been modified since
     * the last check.
     * This method is invoked to produce incremental tracing patches.
     *
     * @param writer the {@link ChangeLoggingWriter} instance to serialize the data.
     */
    default void changeLoggingLogChanges(ChangeLoggingWriter writer) {}
}
