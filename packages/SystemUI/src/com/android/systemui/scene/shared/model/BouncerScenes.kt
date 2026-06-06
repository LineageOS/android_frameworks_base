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

import com.android.compose.animation.scene.SceneKey

/**
 * Scene keys used by [com.android.systemui.bouncer.ui.composable.BouncerSceneContainer], which is a
 * workaround to allow bouncer to show over the notifications, which are rendered as a floating view
 * over the primary SceneContainer.
 *
 * The BouncerSceneContainer largely only cares about whether Overlays.Bouncer is showing or not.
 * However, to render the correct animation when bouncer is hiding (vs. when the user authenticates
 * and bouncer dismisses), we do need to know whether we're hiding bouncer and returning to the
 * locked scene we were previously on (Lockscreen, locked Shade, Occluded, etc.), or if we're
 * unlocked and dismissing.
 *
 * The connection between primary STL scenes and Bouncer scenes is managed by
 * [com.android.systemui.scene.ui.view.BouncerSceneTransitionCoordinator].
 */
object BouncerScenes {

    /**
     * User authenticated and bouncer is dismissing.
     *
     * This does not necessarily mean primary STL is going to Scenes.Gone, we could be on unlocked
     * Shade/QS.
     */
    public val BouncerDismissed = SceneKey("bouncer_dismissed")

    /**
     * Device is locked, bouncer is not showing but will show if the user attempts to unlock.
     *
     * This does not necessarily mean primary STL is in Scenes.Lockscreen, we could be on locked
     * Shade/QS or Occluded.
     */
    public val BouncerNotShowing = SceneKey("bouncer_not_showing")
}
