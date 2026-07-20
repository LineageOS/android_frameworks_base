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

package com.android.systemui.scene.ui.viewmodel

import androidx.compose.runtime.Stable
import com.android.systemui.bouncer.domain.interactor.BouncerInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@Stable
class ToBouncerTransitionViewModel
@AssistedInject
constructor(private val bouncerInteractor: BouncerInteractor) {
    /**
     * Call this method to determine if Bouncer contents should delay showing on initial transition
     * to the bouncer. We have this delay to give an opportunity for passive authentication methods
     * (such as face auth and watch unlock) to succeed first before showing the bouncer contents UI
     * to avoid a flicker of the UI. However, we do not want to delay the entire Bouncer scene (with
     * the bouncer background) because we still want to give the user a visual indication that their
     * request for the bouncer is being processed.
     *
     * Returns `true` if a passive authentication method (such as face authentication or watch
     * unlock) may authenticate the device before the user has the opportunity to enter their
     * pin/pattern/password, or if a user switch is in progress. Else, `false`.
     */
    fun shouldDelayBouncerContent(): Boolean {
        return bouncerInteractor.passiveAuthMaySucceedBeforeFullyShowingBouncer() ||
            bouncerInteractor.isUserSwitching.value
    }

    /**
     * Returns `true` if the Bouncer container background should be delayed together with the
     * Bouncer content. The container should not animate together with the content for flows where
     * the user transitions from one surface with a container to another surface with a container.
     */
    fun shouldDelayBouncerContainerWithContent(): Boolean {
        return !bouncerInteractor.isUserSwitching.value
    }

    /**
     * Delay to be introduced when transitioning to bouncer when passive auth (face/active unlock)
     * can run.
     */
    val delayForPassiveAuth = 500.milliseconds

    /**
     * Suspends until the Bouncer contents are safe to be shown. It will wait for user switches and
     * adds a delay for passive auth. Otherwise, it returns immediately.
     */
    suspend fun awaitShowBouncerContents() {
        if (bouncerInteractor.isUserSwitching.value) {
            // Suspends until isUserSwitching changes its state to false.
            bouncerInteractor.isUserSwitching.first { !it }
        } else if (bouncerInteractor.passiveAuthMaySucceedBeforeFullyShowingBouncer()) {
            delay(delayForPassiveAuth)
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(): ToBouncerTransitionViewModel
    }
}
