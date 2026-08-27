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

package com.android.systemui.agenticon.ui.composable

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.FixedDistance
import com.android.compose.animation.scene.SceneTransitions
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.transitions
import com.android.internal.jank.Cuj
import com.android.systemui.agenticon.shared.model.AgentIconStl
import kotlin.math.max

internal val SwipeStartDismissKey = TransitionKey("SwipeLeftDismiss")
internal val SwipeEndDismissKey = TransitionKey("SwipeRightDismiss")

internal fun agentIconTransitions(isRtl: Boolean): SceneTransitions {

    val translateX = 150.dp
    val pivotX = if (isRtl) 1f else 0f
    val swipeStartTranslateX = if (isRtl) translateX else -translateX
    val swipeEndTranslateX = if (isRtl) -translateX else translateX

    return transitions {
        from(
            AgentIconStl.Scenes.Icon,
            to = AgentIconStl.Scenes.ShortWhisper,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_ENTER,
            cujTag = AgentIconStl.CujTags.FROM_ICON,
        ) {
            shortWhisperWiggleTransition(isRtl)
        }

        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Icon,
            key = SwipeStartDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_ICON,
        ) {
            dismissWhisper(swipeStartTranslateX)
        }

        // TODO: b/539987198 - Improve UX of Whisper-to-Icon Transition.
        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Icon,
            key = SwipeEndDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_ICON,
        ) {
            dismissWhisper(swipeEndTranslateX)
        }

        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Gone,
            key = SwipeStartDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_GONE,
        ) {
            dismissWhisper(swipeStartTranslateX)
        }

        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Gone,
            key = SwipeEndDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_GONE,
        ) {
            dismissWhisper(swipeEndTranslateX)
        }

        from(
            AgentIconStl.Scenes.Gone,
            to = AgentIconStl.Scenes.ShortWhisper,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_ENTER,
            cujTag = AgentIconStl.CujTags.FROM_GONE,
        ) {
            spec = tween(durationMillis = 500)

            scaleDraw(
                matcher = AgentIconStl.Elements.ShortWhisper,
                scaleX = 0f,
                scaleY = 0f,
                pivot = Offset(pivotX, 0.5f),
            )
            fade(AgentIconStl.Elements.ShortWhisper)
        }

        from(AgentIconStl.Scenes.Gone, to = AgentIconStl.Scenes.Icon) {
            spec = tween(durationMillis = 500)

            fade(AgentIconStl.Elements.Icon)
        }
    }
}

fun TransitionBuilder.dismissWhisper(swipeTranslateX: Dp) {
    val dismissDistance = 150.dp
    distance = FixedDistance(dismissDistance)
    spec = tween(durationMillis = 300)

    translate(AgentIconStl.Elements.ShortWhisper, x = swipeTranslateX)
    timestampRange(startMillis = 30, endMillis = 150) { fade(AgentIconStl.Elements.ShortWhisper) }
}

private fun TransitionBuilder.shortWhisperWiggleTransition(isRtl: Boolean) {
    spec = tween(durationMillis = 500)

    val turningPoint = 0.2f
    val wiggleEasing = Easing { fraction ->
        if (fraction <= turningPoint) {
            val progressInSegment = fraction / turningPoint
            -0.25f * progressInSegment
        } else {
            val progressInSegment = (fraction - turningPoint) / (1f - turningPoint)
            -0.25f + 1.25f * progressInSegment
        }
    }
    val wiggleTranslationX = if (isRtl) (-60).dp else 60.dp
    val pivotX = if (isRtl) 1f else 0f

    fractionRange(easing = wiggleEasing) {
        translate(AgentIconStl.Elements.Icon, x = wiggleTranslationX)
    }

    fractionRange(start = turningPoint) {
        scaleDraw(
            matcher = AgentIconStl.Elements.ShortWhisper,
            scaleX = 0f,
            scaleY = 0f,
            pivot = Offset(pivotX, 0.5f),
        )
        fade(AgentIconStl.Elements.ShortWhisper)
    }

    fractionRange(start = turningPoint + 0.1f, end = max(1f, turningPoint + 0.5f)) {
        fade(AgentIconStl.Elements.Icon)
    }
}
