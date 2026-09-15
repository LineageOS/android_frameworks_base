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

package com.android.systemui.agenticon.shared.model

import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.SceneKey

object AgentIconStl {
    object Scenes {
        val Icon = SceneKey("Icon")
        val ShortWhisper = SceneKey("ShortWhisper")
        val Gone = SceneKey("Gone")
    }

    object Elements {
        val Icon = ElementKey("Icon")
        val ShortWhisper = ElementKey("ShortWhisper")
        val ShortWhisperContent = ElementKey("ShortWhisperContent")
    }

    object CujTags {
        const val FROM_GONE = "FROM_GONE"
        const val FROM_ICON = "FROM_ICON"
        const val TO_GONE = "TO_GONE"
        const val TO_ICON = "TO_ICON"
    }
}
