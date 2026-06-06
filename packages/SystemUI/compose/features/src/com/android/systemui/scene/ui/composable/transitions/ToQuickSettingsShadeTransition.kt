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
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.shade.ui.composable.OverlayScrim
import kotlin.time.Duration.Companion.milliseconds

fun TransitionBuilder.toQuickSettingsShadeTransition(
    durationScale: Double = 1.0,
    shadeExpansionMotion: VerticalExpandContainerSpec,
    revealHaptics: ContainerRevealHaptics,
) {
    spec = tween(durationMillis = (DefaultDuration * durationScale).inWholeMilliseconds.toInt())

    verticalContainerReveal(
        container = QuickSettingsShade.Elements.Panel,
        motionSpec = shadeExpansionMotion,
        haptics = revealHaptics,
        useMechanics = true,
    )

    fractionRange(end = .5f) { fade(OverlayScrim.Elements.Scrim) }
    fractionRange(start = .1f, end = 0.2f) { fade(QuickSettingsShade.Elements.StatusBar) }
    fractionRange(start = .15f, end = 0.25f) { fade(QuickSettingsShade.Elements.Header) }
    fractionRange(start = .2f, end = 0.33f) { fade(QuickSettingsShade.Elements.Toolbar) }
}

private val DefaultDuration = 300.milliseconds

fun TransitionBuilder.toQuickSettingsShadeTransition(durationScale: Double = 1.0) {
    spec = tween(durationMillis = (DefaultFadeDuration * durationScale).inWholeMilliseconds.toInt())
    fade(QuickSettingsShade.Elements.Panel)
    fade(QuickSettingsShade.Elements.StatusBar)
    fade(QuickSettingsShade.Elements.Header)
    fade(QuickSettingsShade.Elements.Toolbar)
}

private val DefaultFadeDuration = 100.milliseconds
