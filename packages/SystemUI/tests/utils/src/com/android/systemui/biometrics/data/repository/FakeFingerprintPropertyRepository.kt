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

package com.android.systemui.biometrics.data.repository

import android.hardware.biometrics.SensorLocationInternal
import com.android.systemui.biometrics.shared.model.FingerprintSensorType
import com.android.systemui.biometrics.shared.model.PeripheralFingerprintSensorLocation
import com.android.systemui.biometrics.shared.model.SensorStrength
import com.android.systemui.dagger.SysUISingleton
import dagger.Binds
import dagger.Module
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@SysUISingleton
class FakeFingerprintPropertyRepository @Inject constructor() : FingerprintPropertyRepository {
    override val propertiesInitialized: MutableStateFlow<Boolean> = MutableStateFlow(false)

    private val _sensorId: MutableStateFlow<Int> = MutableStateFlow(-1)
    override val sensorId = _sensorId.asStateFlow()

    private val _strength: MutableStateFlow<SensorStrength> =
        MutableStateFlow(SensorStrength.CONVENIENCE)
    override val strength = _strength.asStateFlow()

    private val _sensorType: MutableStateFlow<FingerprintSensorType> =
        MutableStateFlow(FingerprintSensorType.UNKNOWN)
    override val sensorType = _sensorType.asStateFlow()

    private val _sensorLocations: MutableStateFlow<Map<String, SensorLocationInternal>> =
        MutableStateFlow(mapOf("" to SensorLocationInternal.DEFAULT))
    override val sensorLocations = _sensorLocations.asStateFlow()

    private val _peripheralSensorLocation: MutableStateFlow<PeripheralFingerprintSensorLocation> =
        MutableStateFlow(PeripheralFingerprintSensorLocation.UNKNOWN)
    override val peripheralSensorLocation = _peripheralSensorLocation.asStateFlow()

    fun setProperties(
        sensorId: Int,
        strength: SensorStrength,
        sensorType: FingerprintSensorType,
        sensorLocations: Map<String, SensorLocationInternal>,
        peripheralSensorLocation: PeripheralFingerprintSensorLocation =
            PeripheralFingerprintSensorLocation.UNKNOWN,
    ) {
        _sensorId.value = sensorId
        _strength.value = strength
        _sensorType.value = sensorType
        _sensorLocations.value = sensorLocations
        _peripheralSensorLocation.value = peripheralSensorLocation
        propertiesInitialized.value = true
    }

    /** setProperties as if the device supports UDFPS_OPTICAL. */
    fun supportsUdfps(
        sensorStrength: SensorStrength = SensorStrength.STRONG,
        displayId: String? = "screen0",
    ) {
        setProperties(
            sensorId = 0,
            strength = sensorStrength,
            sensorType = FingerprintSensorType.UDFPS_OPTICAL,
            sensorLocations =
                if (displayId != null) {
                    mapOf(Pair(displayId, SensorLocationInternal(displayId, 500, 1700, 100)))
                } else {
                    emptyMap()
                },
        )
    }

    /** setProperties as if the device supports POWER_BUTTON fingerprint sensor. */
    fun supportsSideFps(sensorStrength: SensorStrength = SensorStrength.STRONG) {
        setProperties(
            sensorId = 0,
            strength = sensorStrength,
            sensorType = FingerprintSensorType.POWER_BUTTON,
            sensorLocations = emptyMap(),
        )
    }

    /** setProperties as if the device supports the rear fingerprint sensor. */
    fun supportsRearFps(sensorStrength: SensorStrength = SensorStrength.STRONG) {
        setProperties(
            sensorId = 0,
            strength = sensorStrength,
            sensorType = FingerprintSensorType.REAR,
            sensorLocations = emptyMap(),
        )
    }

    /** setProperties as if the device supports the standalone fingerprint sensor. */
    fun supportsStandaloneFps(
        sensorStrength: SensorStrength = SensorStrength.STRONG,
        peripheralSensorLocation: PeripheralFingerprintSensorLocation =
            PeripheralFingerprintSensorLocation.KEYBOARD_BOTTOM_LEFT,
    ) {
        setProperties(
            sensorId = 0,
            strength = sensorStrength,
            sensorType = FingerprintSensorType.STANDALONE,
            sensorLocations = emptyMap(),
            peripheralSensorLocation = peripheralSensorLocation,
        )
    }
}

@Module
interface FakeFingerprintPropertyRepositoryModule {
    @Binds fun bindFake(fake: FakeFingerprintPropertyRepository): FingerprintPropertyRepository
}
