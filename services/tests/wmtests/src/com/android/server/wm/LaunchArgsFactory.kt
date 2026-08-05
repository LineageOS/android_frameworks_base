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

package com.android.server.wm

import android.app.ActivityOptions

/**
 * Creates a [LaunchArgs] with named parameters and default values for tests.
 *
 * This simplifies the creation of [LaunchArgs] since it is a Java record and does not have
 * Kotlin's default argument support natively.
 *
 * @param reason a description of the calling reason for logging purposes.
 * @param task the [Task] currently being positioned.
 * @param startActivity the [ActivityRecord] currently being positioned.
 * @param source the [ActivityRecord] that initiated the activity launch.
 * @param options the [ActivityOptions] specified for the activity.
 * @param request the [ActivityStarter.Request] from the activity starter.
 * @return a new [LaunchArgs] instance.
 */
internal fun launchArgs(
    reason: String = "empty",
    task: Task? = null,
    startActivity: ActivityRecord? = null,
    source: ActivityRecord? = null,
    options: ActivityOptions? = null,
    request: ActivityStarter.Request? = null,
): LaunchArgs = LaunchArgs(
    reason,
    task,
    startActivity,
    source,
    options,
    request,
)
