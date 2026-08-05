/*
 * Copyright (C) 2023 The Android Open Source Project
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

import com.android.systemui.auth.biometrics.fingerprint.udfps.interactor.deviceEntryUdfpsInteractor
import com.android.systemui.biometrics.data.repository.facePropertyRepository
import com.android.systemui.biometrics.domain.interactor.peripheralFpsInteractor
import com.android.systemui.biometrics.domain.interactor.sideFpsSensorInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testScope

val Kosmos.authRippleInteractor by Kosmos.Fixture {
    AuthRippleInteractor(
        deviceEntrySourceInteractor = deviceEntrySourceInteractor,
        deviceEntryUdfpsInteractor = deviceEntryUdfpsInteractor,
        keyguardInteractor = keyguardInteractor,
        sideFpsSensorInteractor = sideFpsSensorInteractor,
        facePropertyRepository = facePropertyRepository,
        peripheralFpsInteractor = peripheralFpsInteractor,
        backgroundScope = testScope.backgroundScope,
    )
}
