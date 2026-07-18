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

package com.android.systemui.bouncer.domain.interactor

import com.android.compose.animation.scene.ObservableTransitionState
import com.android.internal.logging.uiEventLogger
import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.bouncer.data.repository.bouncerRepository
import com.android.systemui.classifier.domain.interactor.falsingInteractor
import com.android.systemui.common.ui.domain.interactor.configurationInteractor
import com.android.systemui.deviceentry.domain.interactor.activeUnlockInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceEntryFaceAuthInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceEntryHapticsInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.sessionTracker
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.domain.interactor.largeScreenSpecificBehaviorInteractor
import com.android.systemui.scene.domain.interactor.sceneBackInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.policy.domain.interactor.deviceProvisioningInteractor
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.user.domain.interactor.userLockedInteractor
import com.android.systemui.user.domain.interactor.userLogoutInteractor
import kotlinx.coroutines.flow.flowOf

val Kosmos.bouncerInteractor by Fixture {
    BouncerInteractor(
        applicationScope = testScope.backgroundScope,
        repository = bouncerRepository,
        authenticationInteractor = authenticationInteractor,
        deviceEntryFaceAuthInteractor = deviceEntryFaceAuthInteractor,
        falsingInteractor = falsingInteractor,
        powerInteractor = powerInteractor,
        largeScreenSpecificBehaviorInteractor = largeScreenSpecificBehaviorInteractor,
        uiEventLogger = uiEventLogger,
        sessionTracker = sessionTracker,
        sceneInteractor = sceneInteractor,
        sceneBackInteractor = sceneBackInteractor,
        configurationInteractor = configurationInteractor,
        activeUnlockInteractor = activeUnlockInteractor,
        userLogoutInteractor = userLogoutInteractor,
        userLockedInteractor = userLockedInteractor,
        deviceProvisioningInteractor = deviceProvisioningInteractor,
        selectedUserInteractor = selectedUserInteractor,
        deviceEntryHapticsInteractor = deviceEntryHapticsInteractor,
    )
}

/** Helper method for setting the scene interactor state to show bouncer */
fun Kosmos.bouncerIsShowing() {
    sceneInteractor.snapToScene(Scenes.Lockscreen, "lockscreen for tests")
    sceneInteractor.instantlyShowOverlay(Overlays.Bouncer, "bouncer for tests")
    sceneInteractor.setTransitionState(
        flowOf(
            ObservableTransitionState.Idle(
                sceneInteractor.currentScene.value,
                setOf(Overlays.Bouncer),
            )
        )
    )
    runCurrent()
}

/** Helper method for setting the scene interactor state to hide bouncer */
fun Kosmos.bouncerIsNotShowing() {
    sceneInteractor.instantlyHideOverlay(Overlays.Bouncer, "hiding bouncer for tests")
    sceneInteractor.setTransitionState(
        flowOf(ObservableTransitionState.Idle(sceneInteractor.currentScene.value))
    )
    runCurrent()
}
