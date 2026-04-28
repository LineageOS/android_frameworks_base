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

package com.android.systemui.scene.shared.model

/** Constants for Perfetto tracing in the scene framework. */
object SceneTracing {

    const val GROUP_NAME = "scene framework"

    object Tracks {
        const val MEMORY = "memory"
        const val PROGRESS = "progress"
        const val TRANSITIONS = "transitions"
        const val VISIBILITY = "visibility"
    }

    object Events {
        const val TRIM_MEMORY = "trimMemory"
    }
}
