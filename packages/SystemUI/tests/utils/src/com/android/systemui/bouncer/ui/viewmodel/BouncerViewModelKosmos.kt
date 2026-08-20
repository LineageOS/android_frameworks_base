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

package com.android.systemui.bouncer.ui.viewmodel

import android.app.admin.devicePolicyManager
import android.content.applicationContext
import com.android.keyguard.domain.interactor.keyguardKeyboardInteractor
import com.android.systemui.accessibility.domain.interactor.accessibilityInteractor
import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.biometrics.domain.interactor.facePropertyInteractor
import com.android.systemui.bouncer.domain.interactor.bouncerActionButtonInteractor
import com.android.systemui.bouncer.domain.interactor.bouncerInteractor
import com.android.systemui.bouncer.domain.interactor.simBouncerInteractor
import com.android.systemui.bouncer.ui.helper.BouncerHapticPlayer
import com.android.systemui.deviceentry.domain.interactor.deviceEntryFaceAuthInteractor
import com.android.systemui.fold.ui.viewmodel.foldPostureViewModelFactory
import com.android.systemui.haptics.msdl.bouncerHapticPlayer
import com.android.systemui.inputdevice.domain.interactor.pointerDeviceInteractor
import com.android.systemui.inputmethod.domain.interactor.inputMethodInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardDismissActionInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardMediaKeyInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.log.BouncerLogger
import com.android.systemui.log.logcatLogBuffer
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.securelockdevice.domain.interactor.secureLockDeviceInteractor
import com.android.systemui.securelockdevice.ui.viewmodel.secureLockDeviceBiometricAuthContentViewModelFactory
import com.android.systemui.statusbar.policy.domain.interactor.deviceProvisioningInteractor
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.user.domain.interactor.userLockedInteractor
import com.android.systemui.user.domain.interactor.userLogoutInteractor
import com.android.systemui.user.ui.viewmodel.userSwitcherViewModel
import com.android.systemui.window.domain.interactor.windowRootViewBlurInteractor

val Kosmos.bouncerUserActionsViewModel by Fixture {
    BouncerUserActionsViewModel(bouncerInteractor = bouncerInteractor)
}

val Kosmos.bouncerUserActionsViewModelFactory by Fixture {
    object : BouncerUserActionsViewModel.Factory {
        override fun create(): BouncerUserActionsViewModel {
            return bouncerUserActionsViewModel
        }
    }
}

val Kosmos.bouncerOverlayContentViewModel by Fixture {
    BouncerOverlayContentViewModel(
        applicationContext = applicationContext,
        bouncerInteractor = bouncerInteractor,
        authenticationInteractor = authenticationInteractor,
        devicePolicyManager = devicePolicyManager,
        bouncerMessageViewModelFactory = bouncerMessageViewModelFactory,
        userSwitcher = userSwitcherViewModel,
        pinViewModelFactory = pinBouncerViewModelFactory,
        patternViewModelFactory = patternBouncerViewModelFactory,
        passwordViewModelFactory = passwordBouncerViewModelFactory,
        bouncerHapticPlayer = bouncerHapticPlayer,
        keyguardMediaKeyInteractor = keyguardMediaKeyInteractor,
        bouncerActionButtonInteractor = bouncerActionButtonInteractor,
        keyguardDismissActionInteractor = keyguardDismissActionInteractor,
        sceneInteractor = sceneInteractor,
        windowRootViewBlurInteractor = windowRootViewBlurInteractor,
        faceAuthInteractor = deviceEntryFaceAuthInteractor,
        userLockedInteractor = userLockedInteractor,
        userLogoutInteractor = userLogoutInteractor,
        backgroundDispatcher = testDispatcher,
        secureLockDeviceInteractor = { secureLockDeviceInteractor },
        secureLockDeviceViewModelFactory = secureLockDeviceBiometricAuthContentViewModelFactory,
        foldPostureViewModelFactory = foldPostureViewModelFactory,
        deviceProvisioningInteractor = deviceProvisioningInteractor,
        pointerDeviceInteractor = pointerDeviceInteractor,
        facePropertyInteractor = facePropertyInteractor,
    )
}

val Kosmos.bouncerOverlayContentViewModelFactory by Fixture {
    object : BouncerOverlayContentViewModel.Factory {
        override fun create(): BouncerOverlayContentViewModel {
            return bouncerOverlayContentViewModel
        }
    }
}

val Kosmos.pinBouncerViewModelFactory by Fixture {
    object : PinBouncerViewModel.Factory {
        override fun create(
            isInputEnabled: () -> Boolean,
            onIntentionalUserInput: () -> Unit,
            authenticationMethod: AuthenticationMethodModel,
            bouncerHapticPlayer: BouncerHapticPlayer,
        ): PinBouncerViewModel {
            return PinBouncerViewModel(
                applicationContext = applicationContext,
                interactor = bouncerInteractor,
                simBouncerInteractor = simBouncerInteractor,
                keyguardKeyboardInteractor = keyguardKeyboardInteractor,
                a11yInteractor = accessibilityInteractor,
                isInputEnabled = isInputEnabled,
                onIntentionalUserInput = onIntentionalUserInput,
                authenticationMethod = authenticationMethod,
                bouncerHapticPlayer = bouncerHapticPlayer,
            )
        }
    }
}

val Kosmos.patternBouncerViewModelFactory by Fixture {
    object : PatternBouncerViewModel.Factory {
        override fun create(
            bouncerHapticPlayer: BouncerHapticPlayer,
            isInputEnabled: () -> Boolean,
            onIntentionalUserInput: () -> Unit,
        ): PatternBouncerViewModel {
            return PatternBouncerViewModel(
                applicationContext = applicationContext,
                interactor = bouncerInteractor,
                isInputEnabled = isInputEnabled,
                onIntentionalUserInput = onIntentionalUserInput,
                bouncerHapticPlayer = bouncerHapticPlayer,
                a11yInteractor = accessibilityInteractor,
            )
        }
    }
}

val Kosmos.bouncerLogger by Fixture { BouncerLogger(logcatLogBuffer("BouncerLog")) }

val Kosmos.passwordBouncerViewModelFactory by Fixture {
    object : PasswordBouncerViewModel.Factory {
        override fun create(
            isInputEnabled: () -> Boolean,
            onIntentionalUserInput: () -> Unit,
            bouncerHapticPlayer: BouncerHapticPlayer,
        ): PasswordBouncerViewModel {
            return PasswordBouncerViewModel(
                interactor = bouncerInteractor,
                inputMethodInteractor = inputMethodInteractor,
                selectedUserInteractor = selectedUserInteractor,
                bouncerLogger = bouncerLogger,
                accessibilityInteractor = accessibilityInteractor,
                isInputEnabled = isInputEnabled,
                onIntentionalUserInput = onIntentionalUserInput,
                bouncerHapticPlayer = bouncerHapticPlayer,
            )
        }
    }
}

val Kosmos.faceAuthRetryButtonViewModel by Fixture {
    FaceAuthRetryButtonViewModel(faceAuthInteractor = deviceEntryFaceAuthInteractor)
}

val Kosmos.faceAuthRetryButtonViewModelFactory by Fixture {
    object : FaceAuthRetryButtonViewModel.Factory {
        override fun create(): FaceAuthRetryButtonViewModel {
            return faceAuthRetryButtonViewModel
        }
    }
}
