/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.record.camera.domain.interactor

import android.content.res.Resources
import android.graphics.Color
import android.graphics.Path
import android.util.Size
import android.view.Surface
import androidx.core.content.res.use
import com.android.app.tracing.coroutines.flow.stateInTraced
import com.android.systemui.content.res.map
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ScreenCapture
import com.android.systemui.screencapture.common.ScreenCaptureScope
import com.android.systemui.screencapture.common.ScreenCaptureStartable
import com.android.systemui.screencapture.record.camera.data.model.StreamConfiguration
import com.android.systemui.screencapture.record.camera.data.model.isValid
import com.android.systemui.screencapture.record.camera.data.repository.ScreenRecordCameraRepository
import com.android.systemui.screencapture.record.camera.domain.model.CameraBackground
import com.android.systemui.screencapture.record.camera.shared.model.CameraState
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.screencapture.record.shared.ScreenRecordingLogger
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

@ScreenCaptureScope
class ScreenRecordCameraInteractor
@Inject
constructor(
    @Main resources: Resources,
    @param:ScreenCapture private val coroutineScope: CoroutineScope,
    private val repository: ScreenRecordCameraRepository,
    screenRecordingServiceInteractor: ScreenRecordingServiceInteractor,
    screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
    private val logger: ScreenRecordingLogger,
) : ScreenCaptureStartable {

    val cameraBackgrounds: List<CameraBackground> =
        if (screenCaptureRecordFeaturesInteractor.isScreenReactionsEduEnabled) {
            listOf(CameraBackground.Disabled) + resources.getCameraBackgrounds()
        } else {
            resources.getCameraBackgrounds()
        }

    val errors: Flow<Int> = repository.errors
    val state: StateFlow<CameraState> = repository.state
    val isConnected: Flow<Boolean> = repository.isConnected
    val cameraSubjectBounds: StateFlow<Path?> = repository.cameraSubjectBounds

    private val _cameraBackground = MutableStateFlow<CameraBackground>(CameraBackground.Disabled)
    val cameraBackground: StateFlow<CameraBackground> = _cameraBackground

    private val surfaceParameters = MutableStateFlow<CameraSurfaceParameters?>(null)
    private val displayParameters = MutableStateFlow<CameraDisplayParameters?>(null)

    val isCameraSupported: Flow<Boolean> =
        repository.isConnected
            .map { isConnected ->
                val isCameraSupported = repository.isCameraSupported()
                logger.cameraConnectedChanged(
                    isConnected = isConnected,
                    isSupported = isCameraSupported,
                )
                isConnected && isCameraSupported
            }
            .stateInTraced(
                "ScreenRecordCameraInteractor#isCameraSupported",
                coroutineScope,
                SharingStarted.Eagerly,
                null,
            )
            .filterNotNull()
    val canTap: StateFlow<Boolean> =
        combine(isCameraSupported, screenRecordingServiceInteractor.status) {
                isCameraSupported,
                recordingStatus ->
                !recordingStatus.isRecording && isCameraSupported && repository.isOnTapSupported()
            }
            .stateInTraced(
                "ScreenRecordCameraInteractor#isOnTapSupported",
                coroutineScope,
                SharingStarted.Eagerly,
                false,
            )
    val canChangeBackgroundColor: StateFlow<Boolean> =
        isCameraSupported
            .flatMapLatest { if (it) repository.isBackgroundColorAvailable else flowOf(false) }
            .map { isAvailable -> isAvailable && repository.isBackgroundColorSupported() }
            .stateInTraced(
                "ScreenRecordCameraInteractor#isBackgroundColorSupported",
                coroutineScope,
                SharingStarted.Eagerly,
                false,
            )
    private val statelessStreamConfiguration: Flow<StreamConfigurationWithRotation?> =
        combine(repository.isConnected.filter { it }, displayParameters.filterNotNull()) {
                _,
                displayParameters ->
                repository
                    .getStreamConfiguration(
                        displayUniqueId = displayParameters.uniqueId,
                        displayRotation = displayParameters.rotation,
                    )
                    .let { config ->
                        logger.prepareCameraStream(
                            displayUniqueId = displayParameters.uniqueId,
                            displayRotation = displayParameters.rotation,
                            resultConfiguration = config,
                        )
                        if (config == null) {
                            null
                        } else {
                            StreamConfigurationWithRotation(
                                config = config,
                                rotation = displayParameters.rotation,
                            )
                        }
                    }
            }
            .filter {
                // null is a valid value here indicating that something went wrong
                it == null || it.config.isValid()
            }

    val streamConfiguration: StateFlow<StreamConfiguration?> =
        statelessStreamConfiguration
            .map { it?.config }
            .stateInTraced(
                "ScreenRecordCameraInteractor#optimalCameraStreamSize",
                coroutineScope,
                SharingStarted.Eagerly,
                null,
            )

    override suspend fun start() {
        // Keep the service connected throughout the recording for faster camera on/off
        coroutineScope.launch { connect() }

        // Populate current background color when camera is connected
        cameraBackground
            .filter { repository.isBackgroundColorSupported() }
            .onEach { background ->
                repository.setBackgroundColor(background.color)
                logger.cameraBackgroundChanged(background.color)
            }
            .launchIn(coroutineScope)

        repository.isConnected
            .onEach {
                if (it) {
                    if (repository.isBackgroundColorSupported()) {
                        repository.setBackgroundColor(cameraBackground.value.color)
                        logger.cameraBackgroundChanged(cameraBackground.value.color)
                    }
                }
            }
            .launchIn(coroutineScope)

        state.onEach { logger.cameraStateChanged(it) }.launchIn(coroutineScope)

        combine(
                surfaceParameters.filterNotNull(),
                // Observe stateless configuration here to startStream after any prepareStream call
                statelessStreamConfiguration.filterNotNull(),
            ) { params, optimalCameraStreamSize ->
                if (
                    params.surface == null ||
                        params.size != optimalCameraStreamSize.config.cameraStreamSize
                ) {
                    return@combine
                }
                if (state.value == CameraState.Started || state.value == CameraState.Starting) {
                    stopStream()
                }
                repository.startStream(
                    surface = params.surface,
                    size = optimalCameraStreamSize.config.cameraStreamSize,
                    displayRotation = optimalCameraStreamSize.rotation,
                )
                logger.startCameraStream(
                    surfaceHash = params.surface.hashCode(),
                    surfaceSize = optimalCameraStreamSize.config.cameraStreamSize,
                )
            }
            .launchIn(coroutineScope)
    }

    private suspend fun connect(): Nothing {
        try {
            repository.connect()
            awaitCancellation()
        } finally {
            repository.disconnect()
        }
    }

    fun onSurfaceReady(surface: Surface, size: Size) {
        logger.cameraSurfaceReady(surface.hashCode(), size)
        surfaceParameters.value = CameraSurfaceParameters(surface = surface, size = size)
    }

    fun onDisplayReady(uniqueId: String?, @Surface.Rotation rotation: Int) {
        displayParameters.value = CameraDisplayParameters(uniqueId = uniqueId, rotation = rotation)
    }

    suspend fun stopStream() {
        repository.stopStream()
        logger.stopCameraStream()
    }

    fun setBackground(background: CameraBackground) {
        require(background in cameraBackgrounds || background is CameraBackground.Disabled) {
            "Only backgrounds from cameraBackgrounds or CameraBackground.Disabled are permitted"
        }
        _cameraBackground.value = background
    }

    suspend fun onTap() {
        if (canTap.value) {
            repository.onTap()
        }
        logger.cameraTapped(canTap.value)
    }
}

private data class CameraDisplayParameters(
    val uniqueId: String?,
    @param:Surface.Rotation @field:Surface.Rotation val rotation: Int,
)

private data class CameraSurfaceParameters(val surface: Surface?, val size: Size?)

private data class StreamConfigurationWithRotation(
    val config: StreamConfiguration,
    @param:Surface.Rotation @field:Surface.Rotation val rotation: Int,
)

private fun Resources.getCameraBackgrounds(): List<CameraBackground> {
    return obtainTypedArray(R.array.screen_record_color_palette)
        .use { array -> array.map { index -> getColor(index, Color.TRANSPARENT) } }
        .mapNotNull { color ->
            color.takeIf { it != Color.TRANSPARENT }?.let(CameraBackground::Enabled)
        }
}
