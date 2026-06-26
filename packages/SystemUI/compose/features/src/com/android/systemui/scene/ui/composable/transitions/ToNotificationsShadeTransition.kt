/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.scene.ui.composable.transitions

import androidx.compose.animation.core.tween
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.reveal.ContainerRevealHaptics
import com.android.compose.animation.scene.reveal.verticalContainerReveal
import com.android.mechanics.behavior.VerticalExpandContainerSpec
import com.android.systemui.media.remedia.ui.compose.Media
import com.android.systemui.notifications.ui.composable.Notifications
import com.android.systemui.notifications.ui.composable.NotificationsShade
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys
import com.android.systemui.shade.ui.composable.OverlayScrim
import kotlin.time.Duration.Companion.milliseconds

fun TransitionBuilder.toNotificationsShadeTransition(
    durationScale: Double = 1.0,
    enableSharedElements: Boolean,
    shadeExpansionMotion: VerticalExpandContainerSpec,
    revealHaptics: ContainerRevealHaptics,
) {
    spec = tween(durationMillis = (DefaultDuration * durationScale).inWholeMilliseconds.toInt())

    sharedElement(LockscreenElementKeys.Clock.Small, enabled = enableSharedElements)
    sharedElement(LockscreenElementKeys.MediaCarousel, enabled = enableSharedElements)
    sharedElement(Notifications.Elements.StackPlaceholder, enabled = enableSharedElements)
    sharedElement(Notifications.Elements.HeadsUpPlaceholder, enabled = enableSharedElements)

    verticalContainerReveal(NotificationsShade.Elements.Panel, shadeExpansionMotion, revealHaptics)

    fractionRange(start = .1f, end = 0.2f) { fade(NotificationsShade.Elements.StatusBar) }
    fractionRange(start = .25f, end = 0.33f) { fade(LockscreenElementKeys.Clock.Small) }
    fractionRange(start = .33f, end = 0.5f) {
        fade(Notifications.Elements.StackPlaceholder)
        fade(Notifications.Elements.EmptyShadeContent)
    }
    fractionRange(end = .5f) { fade(OverlayScrim.Elements.Scrim) }
}

private val DefaultDuration = 300.milliseconds

fun TransitionBuilder.toNotificationsShadeTransition(durationScale: Double = 1.0) {
    spec = tween(durationMillis = (DefaultFadeDuration * durationScale).inWholeMilliseconds.toInt())
    sharedElement(Notifications.Elements.StackPlaceholder, enabled = false)
    fade(NotificationsShade.Elements.Panel)
    fade(NotificationsShade.Elements.StatusBar)
    fade(LockscreenElementKeys.Clock.Small)
    fade(Notifications.Elements.StackPlaceholder)
    fade(Notifications.Elements.EmptyShadeContent)
    fade(Media.Elements.MediaCarousel)
}

private val DefaultFadeDuration = 100.milliseconds
