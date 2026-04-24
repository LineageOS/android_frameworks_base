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

package com.android.systemui.dreams.shared.model

enum class OcclusionReason(val description: String) {
    NON_DREAM_SCENE("non_dream_scene"),
    ALTERNATE_BOUNCER("alt_bouncer"),
    OVERLAY_OVER_DREAM("overlay"),
    BIOMETRIC_PROMPT("biometric_prompt"),
    DREAM_SWITCHER_DIALOG("dream_switcher_dialog"),
}

fun Set<OcclusionReason>.toLogString(): String {
    return if (isEmpty()) {
        "none"
    } else {
        joinToString(",") { it.description }
    }
}
