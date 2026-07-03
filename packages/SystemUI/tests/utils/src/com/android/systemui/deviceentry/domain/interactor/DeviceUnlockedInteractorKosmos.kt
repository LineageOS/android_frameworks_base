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

package com.android.systemui.deviceentry.domain.interactor

import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.deviceentry.data.repository.deviceEntryRepository
import com.android.systemui.flags.fakeSystemPropertiesHelper
import com.android.systemui.keyguard.domain.interactor.biometricUnlockInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardEnabledInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardSoundInteractor
import com.android.systemui.keyguard.domain.interactor.lockAfterDelayInteractor
import com.android.systemui.keyguard.domain.interactor.trustInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.securelockdevice.domain.interactor.secureLockDeviceInteractor
import com.android.systemui.user.data.repository.userSwitcherRepository
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.util.settings.data.repository.userAwareSecureSettingsRepository

val Kosmos.deviceUnlockedInteractor by Fixture {
    DeviceUnlockedInteractor(
            authenticationInteractor = authenticationInteractor,
            repository = deviceEntryRepository,
            trustInteractor = trustInteractor,
            faceAuthInteractor = deviceEntryFaceAuthInteractor,
            fingerprintAuthInteractor = deviceEntryFingerprintAuthInteractor,
            powerInteractor = powerInteractor,
            biometricSettingsInteractor = deviceEntryBiometricSettingsInteractor,
            secureLockDeviceInteractor = { secureLockDeviceInteractor },
            systemPropertiesHelper = fakeSystemPropertiesHelper,
            secureSettingsRepository = userAwareSecureSettingsRepository,
            keyguardInteractor = keyguardInteractor,
            selectedUserInteractor = selectedUserInteractor,
            tableLogBuffer = logcatTableLogBuffer(this, "sceneFrameworkTableLogBuffer"),
            biometricUnlockInteractor = biometricUnlockInteractor,
            keyguardEnabledInteractor = keyguardEnabledInteractor,
            lockAfterDelayInteractor = lockAfterDelayInteractor,
            userSwitcherRepository = userSwitcherRepository,
            keyguardSoundInteractor = { keyguardSoundInteractor },
        )
        .apply {
            if (SceneContainerFlag.isEnabled) {
                activateIn(testScope)
            }
        }
}
