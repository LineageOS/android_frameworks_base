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

package com.android.systemui.scene.domain.startable

import android.service.dream.dreamManager
import com.android.systemui.animation.activityTransitionAnimator
import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.bouncer.domain.interactor.alternateBouncerInteractor
import com.android.systemui.bouncer.domain.interactor.bouncerInteractor
import com.android.systemui.classifier.falsingCollector
import com.android.systemui.classifier.falsingManager
import com.android.systemui.deviceentry.domain.interactor.deviceEntryFaceAuthInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceEntryHapticsInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceUnlockedInteractor
import com.android.systemui.deviceentry.domain.interactor.restrictedModeInteractor
import com.android.systemui.haptics.msdl.msdlPlayer
import com.android.systemui.haptics.vibratorHelper
import com.android.systemui.keyguard.data.windowManagerLockscreenVisibilityManager
import com.android.systemui.keyguard.dismissCallbackRegistry
import com.android.systemui.keyguard.domain.interactor.keyguardEnabledInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardOcclusionInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardShowWhileAwakeInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardSurfaceBehindInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardWakeDirectlyToGoneInteractor
import com.android.systemui.keyguard.domain.interactor.trustInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.model.sysuiStateInteractor
import com.android.systemui.plugins.statusbar.statusBarStateController
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.domain.interactor.disabledContentInteractor
import com.android.systemui.scene.domain.interactor.onBootTransitionInteractor
import com.android.systemui.scene.domain.interactor.sceneBackInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.session.shared.shadeSessionStorage
import com.android.systemui.scene.shared.logger.sceneLogger
import com.android.systemui.shade.domain.interactor.shadeDisplaysInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.notificationLockscreenUserManager
import com.android.systemui.statusbar.notificationShadeWindowController
import com.android.systemui.statusbar.phone.centralSurfacesOptional
import com.android.systemui.statusbar.policy.domain.interactor.deviceProvisioningInteractor

val Kosmos.sceneContainerStartable by Fixture {
    SceneContainerStartable(
        // go/keep-sorted start
        activityTransitionAnimator = activityTransitionAnimator,
        alternateBouncerInteractor = alternateBouncerInteractor,
        applicationScope = testScope.backgroundScope,
        authenticationInteractor = { authenticationInteractor },
        backgroundDispatcher = testDispatcher,
        bootInteractor = onBootTransitionInteractor,
        bouncerInteractor = bouncerInteractor,
        centralSurfacesOptLazy = { centralSurfacesOptional },
        deviceEntryHapticsInteractor = deviceEntryHapticsInteractor,
        deviceEntryInteractor = deviceEntryInteractor,
        deviceProvisioningInteractor = deviceProvisioningInteractor,
        deviceUnlockedInteractor = deviceUnlockedInteractor,
        disabledContentInteractor = disabledContentInteractor,
        dismissCallbackRegistry = dismissCallbackRegistry,
        dreamManager = dreamManager,
        faceUnlockInteractor = deviceEntryFaceAuthInteractor,
        falsingCollector = falsingCollector,
        falsingManager = falsingManager,
        headsUpInteractor = headsUpNotificationInteractor,
        keyguardEnabledInteractor = keyguardEnabledInteractor,
        keyguardInteractor = keyguardInteractor,
        keyguardShowWhileAwakeInteractor = keyguardShowWhileAwakeInteractor,
        lockscreenUserManager = notificationLockscreenUserManager,
        msdlPlayer = msdlPlayer,
        occlusionInteractor = keyguardOcclusionInteractor,
        powerInteractor = powerInteractor,
        restrictedModeInteractor = restrictedModeInteractor,
        sceneBackInteractor = sceneBackInteractor,
        sceneInteractor = sceneInteractor,
        sceneLogger = sceneLogger,
        shadeDisplaysInteractor = { shadeDisplaysInteractor },
        shadeInteractor = shadeInteractor,
        shadeModeInteractor = shadeModeInteractor,
        shadeSessionStorage = shadeSessionStorage,
        statusBarStateController = statusBarStateController,
        surfaceBehindInteractor = keyguardSurfaceBehindInteractor,
        sysuiStateInteractor = sysuiStateInteractor,
        tableLogBuffer = logcatTableLogBuffer(this, "sceneFrameworkTableLogBuffer"),
        trustInteractor = trustInteractor,
        vibratorHelper = vibratorHelper,
        wakeDirectlyToGoneInteractor = keyguardWakeDirectlyToGoneInteractor,
        windowController = notificationShadeWindowController,
        windowManagerLockscreenVisibilityManager = windowManagerLockscreenVisibilityManager,
        // go/keep-sorted end
    )
}
