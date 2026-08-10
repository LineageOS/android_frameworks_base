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

package com.android.server.wm;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityOptions;

/**
 * Arguments for a launch request used in {@link LaunchParamsControllerV2}.
 *
 * @param reason        a description of the calling reason for logging purposes. This helps
 *                      identify why the launch parameters are being calculated.
 * @param task          the {@link Task} currently being positioned. It is {@code null} unless
 *                      explicitly provided via {@link ActivityStarter#setInTask(Task)} during
 *                      the launch process (e.g. starting an activity from Recents).
 * @param startActivity the {@link ActivityRecord} currently being positioned. It is {@code null}
 *                      during the early launch stage in {@link ActivityStarter#executeRequest},
 *                      before the interceptor and {@link ActivityRecord.Builder} run; otherwise
 *                      it is non-null.
 * @param source        the {@link ActivityRecord} that initiated the activity launch, i.e. the
 *                      activity from which the new one was started, resolved from the caller's
 *                      {@code resultTo} token. It is {@code null} if the launch was not initiated
 *                      by an activity (e.g. from a background service or broadcast).
 * @param options       the {@link ActivityOptions} specified for the activity, carrying
 *                      caller-provided preferences for the launch such as launch bounds,
 *                      windowing mode, or display ID. It is {@code null} if no special options
 *                      were specified.
 * @param request       the {@link ActivityStarter.Request} from the activity starter. It is
 *                      {@code null} when recalculating bounds for an existing task to update its
 *                      layout; otherwise, it is non-null.
 */
record LaunchArgs(
        @NonNull String reason,
        @Nullable Task task,
        @Nullable ActivityRecord startActivity,
        @Nullable ActivityRecord source,
        @Nullable ActivityOptions options,
        @Nullable ActivityStarter.Request request) {
}
