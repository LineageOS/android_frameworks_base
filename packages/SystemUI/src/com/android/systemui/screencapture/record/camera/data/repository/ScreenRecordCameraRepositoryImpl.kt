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

@file:OptIn(ExperimentalCoroutinesApi::class)

package com.android.systemui.screencapture.record.camera.data.repository

import android.graphics.Path
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraExtensionSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ExtensionSessionConfiguration
import android.hardware.camera2.params.OutputConfiguration
import android.util.Size
import android.util.Slog
import android.view.Display
import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.util.fastMaxBy
import com.android.systemui.coroutines.newTracingContext
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.systemui.display.naturalBounds
import com.android.systemui.kairos.internal.util.fastForEach
import com.android.systemui.screencapture.record.camera.data.model.StreamConfiguration
import com.android.systemui.screencapture.record.camera.shared.model.CameraState
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "ScreenRecordCameraRepositoryImpl"
private const val EXTENSION_TYPE: Int =
    CameraExtensionCharacteristics.EXTENSION_SUBJECT_SEGMENTATION

@SysUISingleton
class ScreenRecordCameraRepositoryImpl
@Inject
constructor(
    @param:Application private val coroutineScope: CoroutineScope,
    @param:Background private val backgroundDispatcher: CoroutineDispatcher,
    private val cameraManager: CameraManager,
    private val displayRepository: DisplayRepository,
) : ScreenRecordCameraRepository {
    private val bgExecutor: Executor = backgroundDispatcher.asExecutor()
    private val repositoryStateMutex = Mutex()
    private var repositoryState: CameraRepositoryState by
        mutableStateOf(CameraRepositoryState.Disconnected)
    private var subjectBounds: Path? by mutableStateOf(null)

    private val _errors = Channel<Int>()
    override val errors: Flow<Int> = _errors.receiveAsFlow()

    override val cameraSubjectBounds: StateFlow<Path?> =
        snapshotFlow { subjectBounds }
            .stateIn(coroutineScope, SharingStarted.WhileSubscribed(), subjectBounds)

    override val isConnected: StateFlow<Boolean> =
        snapshotFlow { repositoryState.isConnected }
            .stateIn(coroutineScope, SharingStarted.WhileSubscribed(), repositoryState.isConnected)

    override val state: StateFlow<CameraState> =
        snapshotFlow { repositoryState.cameraStates }
            .flatMapConcat { cameraStates -> cameraStates.asFlow() }
            .stateIn(coroutineScope, SharingStarted.WhileSubscribed(), CameraState.Stopped)

    override suspend fun connect(): Unit = repositoryStateMutex.withLock {
        if (repositoryState.isConnected) return@withLock
        updateState(CameraRepositoryState.Connected)
    }

    override suspend fun disconnect(): Unit = repositoryStateMutex.withLock {
        performStopStream(
            streamScope = (repositoryState as? CameraRepositoryState.Started)?.streamScope,
            reason = "disconnect",
        )
        updateState(CameraRepositoryState.Disconnected)
    }

    override suspend fun isCameraSupported(): Boolean =
        withContext(backgroundDispatcher) {
            val cameraId: String = cameraManager.getSelfieCameraId() ?: return@withContext false
            val extensionChars = cameraManager.getCameraExtensionCharacteristics(cameraId)
            return@withContext extensionChars.isExtensionSupported(EXTENSION_TYPE)
        }

    override suspend fun getStreamConfiguration(
        displayUniqueId: String?,
        @Surface.Rotation displayRotation: Int,
    ): StreamConfiguration? =
        withContext(backgroundDispatcher) {
            val id = cameraManager.getSelfieCameraId() ?: return@withContext null
            val extensionChars = cameraManager.getCameraExtensionCharacteristics(id)
            val supportedSizes =
                extensionChars.getExtensionSupportedSizes(
                    EXTENSION_TYPE,
                    SurfaceTexture::class.java,
                )
            if (supportedSizes.isEmpty()) {
                Slog.e(TAG, "No supported sizes for extension=$EXTENSION_TYPE")
                return@withContext null
            }

            val optimalSize: Size =
                supportedSizes.chooseSize(
                    displayUniqueId = displayUniqueId,
                    displayRotation = displayRotation,
                )
            Slog.d(
                TAG,
                "Selfie size:" +
                    " supportedSizes=$supportedSizes" +
                    " optimalSize=$optimalSize" +
                    " displayRotation=$displayRotation",
            )
            StreamConfiguration(
                cameraStreamSize = optimalSize,
                outputStreamSize =
                    optimalSize.run {
                        if (displayRotation.shouldRotate) {
                            Size(width, height)
                        } else {
                            Size(height, width)
                        }
                    },
            )
        }

    override suspend fun startStream(
        surface: Surface,
        size: Size,
        @Surface.Rotation displayRotation: Int,
    ): Unit = repositoryStateMutex.withLock {
        if (!repositoryState.isStartable) return@withLock
        val cameraId = cameraManager.getSelfieCameraId() ?: return@withLock
        val streamScope =
            CoroutineScope(
                coroutineScope.coroutineContext +
                    SupervisorJob() +
                    newTracingContext("ScreenRecordCameraScope")
            )
        Slog.d(TAG, "Started the stream size=$size")
        val camera =
            cameraManager.openCamera(id = cameraId, callbackExecutor = bgExecutor) {
                camera: CameraDevice? ->
                streamScope.launch {
                    repositoryStateMutex.withLock {
                        performStopStream(
                            streamScope = streamScope,
                            camera = camera,
                            reason = "camera cleared",
                        )
                    }
                }
            }
        if (camera == null) {
            performStopStream(streamScope = streamScope, reason = "no camera")
            return@withLock
        }
        val session =
            createExtensionSession(
                device = camera,
                surface = surface,
                rotation = displayRotation.toConfigurationRotation,
            ) {
                streamScope.launch {
                    repositoryStateMutex.withLock {
                        performStopStream(
                            streamScope = streamScope,
                            camera = camera,
                            reason = "session closed",
                        )
                    }
                }
            }
        if (session == null) {
            performStopStream(streamScope = streamScope, camera = camera, reason = "no session")
            return@withLock
        }

        if (startRepeating(device = camera, session = session, previewSurface = surface)) {
            updateState(
                CameraRepositoryState.Started(
                    streamScope = streamScope,
                    camera = camera,
                    session = session,
                )
            )
        } else {
            performStopStream(
                streamScope = streamScope,
                camera = camera,
                reason = "couldn't start repeating",
            )
        }
    }

    override suspend fun stopStream(): Unit = repositoryStateMutex.withLock {
        val startedState = repositoryState as? CameraRepositoryState.Started
        performStopStream(
            streamScope = startedState?.streamScope,
            camera = startedState?.camera,
            session = startedState?.session,
            reason = "stop requested",
        )
    }

    /**
     * Closes [camera] and [session] and stops the stream. This method should be called from a block
     * protected by the [repositoryStateMutex].
     */
    @GuardedBy("repositoryStateMutex")
    private suspend fun performStopStream(
        reason: String,
        streamScope: CoroutineScope?,
        camera: CameraDevice? = null,
        session: CameraExtensionSession? = null,
    ) {
        streamScope?.cancel()
        withContext(backgroundDispatcher) {
            if (session != null) {
                try {
                    session.stopRepeating()
                } catch (e: Exception) {
                    Slog.e(TAG, "Failed to stop repeating", e)
                }
                try {
                    session.close()
                } catch (e: Exception) {
                    Slog.e(TAG, "Failed to close the session", e)
                }
            }
            if (camera != null) {
                try {
                    camera.close()
                } catch (e: Exception) {
                    Slog.e(TAG, "Failed to close the camera", e)
                }
            }
            if (repositoryState is CameraRepositoryState.Started) {
                updateState(CameraRepositoryState.Stopped, reason)
            }
        }
    }

    @GuardedBy("repositoryStateMutex")
    private fun updateState(targetState: CameraRepositoryState, reason: String? = null) {
        Slog.d(
            TAG,
            if (reason == null) {
                "Updated state from $repositoryState to $targetState"
            } else {
                "Updated state from $repositoryState to $targetState because $reason"
            },
        )
        repositoryState = targetState
    }

    private suspend fun startRepeating(
        device: CameraDevice,
        session: CameraExtensionSession,
        previewSurface: Surface,
    ): Boolean {
        return withContext(backgroundDispatcher) {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(previewSurface)
            suspendCancellableCoroutine { continuation ->
                session.setRepeatingRequest(
                    builder.build(),
                    bgExecutor,
                    object : CameraExtensionSession.ExtensionCaptureCallback() {

                        override fun onCaptureProcessStarted(
                            session: CameraExtensionSession,
                            request: CaptureRequest,
                        ) {
                            if (continuation.isActive) continuation.resume(true)
                        }

                        override fun onCaptureFailed(
                            session: CameraExtensionSession,
                            request: CaptureRequest,
                            failure: Int,
                        ) {
                            if (continuation.isActive) continuation.resume(false)
                        }

                        override fun onCaptureResultAvailable(
                            session: CameraExtensionSession,
                            request: CaptureRequest,
                            result: TotalCaptureResult,
                        ) {
                            subjectBounds =
                                result.get(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH)
                        }
                    },
                )
            }
        }
    }

    private suspend fun CameraManager.openCamera(
        id: String,
        callbackExecutor: Executor,
        onCameraCleared: (camera: CameraDevice?) -> Unit,
    ): CameraDevice? =
        withContext(backgroundDispatcher) {
            suspendCancellableCoroutine { continuation ->
                val callback =
                    object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            continuation.resume(camera)
                        }

                        override fun onDisconnected(camera: CameraDevice) {
                            Slog.d(TAG, "Camera disconnected")
                            onCameraCleared(camera)
                        }

                        override fun onError(camera: CameraDevice, error: Int) {
                            if (continuation.isActive) {
                                continuation.resume(null)
                            } else {
                                onCameraCleared(camera)
                            }
                        }

                        override fun onClosed(camera: CameraDevice) {
                            onCameraCleared(null)
                        }
                    }
                try {
                    openCamera(id, callbackExecutor, callback)
                } catch (e: Exception) {
                    Slog.e(TAG, "Failed to open the camera", e)
                    continuation.resume(null)
                }
            }
        }

    private suspend fun createExtensionSession(
        device: CameraDevice,
        surface: Surface,
        rotation: Int,
        onClosed: () -> Unit,
    ): CameraExtensionSession? =
        withContext(backgroundDispatcher) {
            suspendCancellableCoroutine { continuation ->
                try {
                    val outputConfig = OutputConfiguration(surface, rotation)
                    val outputs = listOf(outputConfig)
                    val configuration =
                        ExtensionSessionConfiguration(
                            EXTENSION_TYPE,
                            outputs,
                            bgExecutor,
                            object : CameraExtensionSession.StateCallback() {
                                override fun onConfigured(session: CameraExtensionSession) {
                                    continuation.resume(session)
                                }

                                override fun onConfigureFailed(session: CameraExtensionSession) {
                                    Slog.e(TAG, "Camera extension session failed")
                                    continuation.resume(null)
                                }

                                override fun onClosed(session: CameraExtensionSession) {
                                    onClosed()
                                }
                            },
                        )
                    device.createExtensionSession(configuration)
                } catch (e: Exception) {
                    Slog.e(TAG, "Failed to create a camera extension session", e)
                    continuation.resume(null)
                }
            }
        }

    private suspend fun CameraManager.getSelfieCameraId(): String? =
        withContext(backgroundDispatcher) {
            cameraIdList.firstOrNull { id ->
                val characteristics = getCameraCharacteristics(id)
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    return@firstOrNull getCameraExtensionCharacteristics(id)
                        .isExtensionSupported(EXTENSION_TYPE)
                }
                false
            }
        }

    /**
     * @return the surface size for the selfie output. It takes into account:
     *     * distance to the ideal aspect ratio - the closer to the display ratio the better. So, if
     *       the device is portrait this will give 1080x1920 a better score than 1920x1080;
     *     * surface area - the larger, the better; Every scoring criteria is normalized and then
     *       proportionally taken into account
     */
    private fun List<Size>.chooseSize(
        displayUniqueId: String?,
        @Surface.Rotation displayRotation: Int,
    ): Size {
        require(isNotEmpty()) { "Sizes can't be empty" }
        val displayAspectRatio: Float =
            displayRepository.displays.value
                .find { it.uniqueId == displayUniqueId }
                ?.rotatedAspectRatio(displayRotation)
                ?: run {
                    Slog.d(TAG, "Couldn't find a display for $displayUniqueId")
                    1f
                }

        var maxDistance = 0f
        var maxArea = 0f
        fastForEach { size ->
            val sizeArea = size.area
            if (sizeArea > maxArea) maxArea = sizeArea.toFloat()

            val distanceFromIdealRatio: Float =
                abs(displayAspectRatio - size.aspectRatio(displayRotation))
            if (distanceFromIdealRatio > maxDistance) maxDistance = distanceFromIdealRatio
        }

        return fastMaxBy { size ->
            val normalizedAreaScore: Float = size.area / maxArea
            val normalizedDistanceScore: Float =
                if (maxDistance == 0f) {
                    1f
                } else {
                    1 - abs(displayAspectRatio - size.aspectRatio(displayRotation)) / maxDistance
                }

            normalizedAreaScore + normalizedDistanceScore
        }!!
    }

    private fun Display.rotatedAspectRatio(@Surface.Rotation displayRotation: Int): Float {
        return with(naturalBounds) {
            if (displayRotation.shouldRotate) {
                height().toFloat() / width()
            } else {
                width().toFloat() / height()
            }
        }
    }

    override val isBackgroundColorAvailable: StateFlow<Boolean> =
        MutableStateFlow(false).asStateFlow()

    override suspend fun isBackgroundColorSupported(): Boolean = false

    override suspend fun setBackgroundColor(color: Int) {
        /* unsupported */
    }

    override suspend fun isOnTapSupported(): Boolean = false

    override suspend fun onTap() {
        /* unsupported */
    }
}

/**
 * ```
 * ┌────────────┐    ┌────────────┐
 * │ Connected  │◄───┤   Started  │
 * └────────────┘    └─────┬──────┘
 *                         │▲
 *                         ▼│
 * ┌────────────┐    ┌──────┴─────┐
 * │Disconnected│◄───┤   Stopped  │
 * └────────────┘    └────────────┘
 * ```
 */
private sealed interface CameraRepositoryState {
    // [CameraState]s corresponding to the current [CameraRepositoryState]. These should be emitted
    // in order one by one
    val cameraStates: List<CameraState>

    data object Connected : CameraRepositoryState {
        override val cameraStates: List<CameraState> = listOf(CameraState.Stopped)
    }

    data class Started(
        val streamScope: CoroutineScope,
        val camera: CameraDevice? = null,
        val session: CameraExtensionSession? = null,
    ) : CameraRepositoryState {
        override val cameraStates: List<CameraState> = listOf(CameraState.Started)

        // Trim default toString to the properties we care about in logs
        override fun toString(): String =
            "Started(" +
                "camera=${camera?.id}, " +
                "${if (session == null) "no session" else "with session"})"
    }

    data object Stopped : CameraRepositoryState {
        override val cameraStates: List<CameraState> =
            listOf(CameraState.Stopping, CameraState.Stopped)
    }

    data object Disconnected : CameraRepositoryState {
        override val cameraStates: List<CameraState> = listOf(CameraState.Stopped)
    }
}

private val CameraRepositoryState.isStartable: Boolean
    get() = this is CameraRepositoryState.Stopped || this is CameraRepositoryState.Connected

private val CameraRepositoryState.isConnected: Boolean
    get() = this !is CameraRepositoryState.Disconnected

private val Size.area: Int
    get() = width * height

private fun Size.aspectRatio(@Surface.Rotation rotation: Int): Float {
    return if (rotation.shouldRotate) {
        height.toFloat() / width
    } else {
        width.toFloat() / height
    }
}

private val Int.shouldRotate: Boolean
    get() = this == Surface.ROTATION_90 || this == Surface.ROTATION_270

private val Int.toConfigurationRotation: Int
    get() =
        when (this) {
            Surface.ROTATION_0 -> OutputConfiguration.ROTATION_0
            Surface.ROTATION_90 -> OutputConfiguration.ROTATION_90
            Surface.ROTATION_180 -> OutputConfiguration.ROTATION_180
            Surface.ROTATION_270 -> OutputConfiguration.ROTATION_270
            else -> OutputConfiguration.ROTATION_0
        }
