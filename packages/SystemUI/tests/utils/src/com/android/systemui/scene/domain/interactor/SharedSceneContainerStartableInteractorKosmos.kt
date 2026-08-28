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

package com.android.systemui.scene.domain.interactor

import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.bouncer.domain.interactor.alternateBouncerInteractor
import com.android.systemui.bouncer.domain.interactor.simBouncerInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceUnlockedInteractor
import com.android.systemui.deviceentry.domain.interactor.restrictedModeInteractor
import com.android.systemui.keyguard.data.windowManagerLockscreenVisibilityManager
import com.android.systemui.keyguard.dismissCallbackRegistry
import com.android.systemui.keyguard.domain.interactor.keyguardEnabledInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardOcclusionInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardShowWhileAwakeInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardWakeDirectlyToGoneInteractor
import com.android.systemui.keyguard.domain.interactor.trustInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.power.domain.interactor.powerInteractor

val Kosmos.sharedSceneContainerStartableInteractor by Fixture {
    SharedSceneContainerStartableInteractor(
        alternateBouncerInteractor = alternateBouncerInteractor,
        authenticationInteractor = { authenticationInteractor },
        bootInteractor = onBootTransitionInteractor,
        deviceEntryInteractor = deviceEntryInteractor,
        deviceUnlockedInteractor = deviceUnlockedInteractor,
        dismissCallbackRegistry = dismissCallbackRegistry,
        keyguardEnabledInteractor = keyguardEnabledInteractor,
        keyguardInteractor = keyguardInteractor,
        keyguardShowWhileAwakeInteractor = keyguardShowWhileAwakeInteractor,
        occlusionInteractor = keyguardOcclusionInteractor,
        powerInteractor = powerInteractor,
        restrictedModeInteractor = restrictedModeInteractor,
        sceneInteractor = sceneInteractor,
        sceneBackInteractor = sceneBackInteractor,
        trustInteractor = trustInteractor,
        wakeDirectlyToGoneInteractor = keyguardWakeDirectlyToGoneInteractor,
        windowManagerLockscreenVisibilityManager = windowManagerLockscreenVisibilityManager,
        simBouncerInteractor = simBouncerInteractor,
    )
}
