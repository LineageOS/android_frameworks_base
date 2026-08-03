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

package com.android.systemui.auth.biometrics.fingerprint.udfps.dagger.interactor

import com.android.systemui.auth.biometrics.fingerprint.udfps.interactor.DeviceEntryUdfpsInteractor
import com.android.systemui.shared.customization.data.SensorLocation
import dagger.Reusable
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Empty stub implementation of [DeviceEntryUdfpsInteractor] */
@Reusable
public class DeviceEntryUdfpsInteractorStub @Inject constructor() : DeviceEntryUdfpsInteractor {
    private val disabledFlow = MutableStateFlow(false).asStateFlow()

    override val isUdfpsSupported: StateFlow<Boolean> = disabledFlow

    override val isUdfpsEnrolledAndEnabled: Flow<Boolean> = disabledFlow

    override val isListeningForUdfps: Flow<Boolean> = disabledFlow

    override val udfpsLocation: Flow<SensorLocation?> =
        MutableStateFlow<SensorLocation?>(null).asStateFlow()

    override val scaleFactor: Float = 1f
}
