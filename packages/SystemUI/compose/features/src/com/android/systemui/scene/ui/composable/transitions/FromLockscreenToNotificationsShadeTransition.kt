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

package com.android.systemui.scene.ui.composable.transitions

import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.reveal.ContainerRevealHaptics
import com.android.mechanics.behavior.VerticalExpandContainerSpec
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys

fun TransitionBuilder.lockscreenToNotificationsShadeTransition(
    durationScale: Double = 1.0,
    useSharedElementTransitions: Boolean,
    shadeExpansionMotion: VerticalExpandContainerSpec,
    revealHaptics: ContainerRevealHaptics,
    hideLockscreenContents: Boolean,
) {
    if (hideLockscreenContents) {
        lockscreenFadeOutTransition(durationScale = durationScale)
    } else {
        fractionRange(end = 0.05f) { fade(LockscreenElementKeys.StatusBar) }
    }
    toNotificationsShadeTransition(
        durationScale = durationScale,
        enableSharedElements = useSharedElementTransitions,
        shadeExpansionMotion = shadeExpansionMotion,
        revealHaptics = revealHaptics,
    )
}
