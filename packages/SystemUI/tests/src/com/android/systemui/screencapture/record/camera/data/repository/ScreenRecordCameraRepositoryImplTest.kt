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
import android.hardware.camera2.impl.CameraMetadataNative
import android.hardware.camera2.params.ExtensionSessionConfiguration
import android.util.Size
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.screencapture.record.camera.shared.model.CameraState
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenRecordCameraRepositoryImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val cameraManager: CameraManager = mock {}
    private val cameraCharacteristics: CameraCharacteristics = mock {}
    private val extensionCharacteristics: CameraExtensionCharacteristics = mock {}
    private val cameraDevice: CameraDevice = mock {}
    private val cameraExtensionSession: CameraExtensionSession = mock {}
    private val surfaceTexture = SurfaceTexture(1)
    private val surface: Surface = Surface(surfaceTexture)

    private lateinit var underTest: ScreenRecordCameraRepositoryImpl
    private lateinit var captureRequestBuilder: CaptureRequest.Builder

    private val extensionType = CameraExtensionCharacteristics.EXTENSION_SUBJECT_SEGMENTATION
    private val cameraId = "0"
    private val previewSize = Size(640, 480)

    @Before
    fun setUp() {
        underTest =
            ScreenRecordCameraRepositoryImpl(
                coroutineScope = kosmos.backgroundScope,
                backgroundDispatcher = kosmos.testDispatcher,
                cameraManager = cameraManager,
                displayRepository = kosmos.displayRepository,
            )

        captureRequestBuilder =
            CaptureRequest.Builder(
                /* template = */ CameraMetadataNative(),
                /* reprocess = */ false,
                /* reprocessableSessionId = */ -1,
                /* logicalCameraId = */ cameraId,
                /* physicalCameraIdSet = */ emptySet(),
            )

        // Setup default selfie camera characteristics & extension support
        whenever(cameraManager.cameraIdList).thenReturn(arrayOf(cameraId))
        whenever(cameraManager.getCameraCharacteristics(cameraId)).thenReturn(cameraCharacteristics)
        whenever(cameraCharacteristics.get(CameraCharacteristics.LENS_FACING))
            .thenReturn(CameraCharacteristics.LENS_FACING_FRONT)
        whenever(cameraManager.getCameraExtensionCharacteristics(cameraId))
            .thenReturn(extensionCharacteristics)
        whenever(extensionCharacteristics.isExtensionSupported(extensionType)).thenReturn(true)
        whenever(
                extensionCharacteristics.getExtensionSupportedSizes(
                    extensionType,
                    SurfaceTexture::class.java,
                )
            )
            .thenReturn(listOf(previewSize))

        // Setup mock camera opening
        doAnswer { invocation ->
                val callback = invocation.getArgument<CameraDevice.StateCallback>(2)
                val executor = invocation.getArgument<Executor>(1)
                executor.execute { callback.onOpened(cameraDevice) }
                null
            }
            .whenever(cameraManager)
            .openCamera(eq(cameraId), any(), any<CameraDevice.StateCallback>())

        // Setup mock extension session creation
        doAnswer { invocation ->
                val config = invocation.getArgument<ExtensionSessionConfiguration>(0)
                val callback = config.stateCallback
                val executor = config.executor
                executor.execute { callback.onConfigured(cameraExtensionSession) }
                null
            }
            .whenever(cameraDevice)
            .createExtensionSession(any())

        // Setup mock extension session repeating request
        doAnswer { invocation ->
                val callback =
                    invocation.getArgument<CameraExtensionSession.ExtensionCaptureCallback>(2)
                val executor = invocation.getArgument<Executor>(1)
                val request = invocation.getArgument<CaptureRequest>(0)
                executor.execute {
                    callback.onCaptureProcessStarted(cameraExtensionSession, request)
                }
                0
            }
            .whenever(cameraExtensionSession)
            .setRepeatingRequest(any(), any(), any())

        // Setup mock capture requests
        whenever(cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW))
            .thenReturn(captureRequestBuilder)
    }

    @After
    fun tearDown() {
        surface.release()
        surfaceTexture.release()
    }

    @Test
    fun isConnected_initiallyFalse() = kosmos.runTest {
        val isConnected by collectLastValue(underTest.isConnected)
        assertThat(isConnected).isFalse()
    }

    @Test
    fun isConnected_trueAfterConnect() = kosmos.runTest {
        val isConnected by collectLastValue(underTest.isConnected)
        underTest.connect()
        assertThat(isConnected).isTrue()
    }

    @Test
    fun isConnected_falseAfterDisconnect() = kosmos.runTest {
        val isConnected by collectLastValue(underTest.isConnected)
        underTest.connect()
        underTest.disconnect()
        assertThat(isConnected).isFalse()
    }

    @Test
    fun isCameraSupported_returnsTrueIfSubjectSegmentationSupported() = kosmos.runTest {
        val supported = underTest.isCameraSupported()
        assertThat(supported).isTrue()
    }

    @Test
    fun isCameraSupported_returnsFalseIfNoSelfieCamera() = kosmos.runTest {
        whenever(cameraManager.cameraIdList).thenReturn(emptyArray())
        val supported = underTest.isCameraSupported()
        assertThat(supported).isFalse()
    }

    @Test
    fun isCameraSupported_returnsFalseIfSelfieCameraDoesNotSupportSegmentation() = kosmos.runTest {
        whenever(extensionCharacteristics.isExtensionSupported(extensionType)).thenReturn(false)
        val supported = underTest.isCameraSupported()
        assertThat(supported).isFalse()
    }

    @Test
    fun getStreamConfiguration_returnsOptimalSize() = kosmos.runTest {
        val config = underTest.getStreamConfiguration("display-id", Surface.ROTATION_0)
        assertThat(config).isNotNull()
        assertThat(config?.cameraStreamSize).isEqualTo(previewSize)
        assertThat(config?.outputStreamSize).isEqualTo(Size(previewSize.height, previewSize.width))
    }

    @Test
    fun getStreamConfiguration_whenRotated_returnsOptimalSizeWithoutSwappedDimensions() =
        kosmos.runTest {
            val config = underTest.getStreamConfiguration("display-id", Surface.ROTATION_90)
            assertThat(config).isNotNull()
            assertThat(config?.cameraStreamSize).isEqualTo(previewSize)
            assertThat(config?.outputStreamSize).isEqualTo(previewSize)
        }

    @Test
    fun getStreamConfiguration_returnsNullIfNoSelfieCamera() = kosmos.runTest {
        whenever(cameraManager.cameraIdList).thenReturn(emptyArray())
        val config = underTest.getStreamConfiguration("display-id", Surface.ROTATION_0)
        assertThat(config).isNull()
    }

    @Test
    fun getStreamConfiguration_returnsNullIfNoSupportedSizes() = kosmos.runTest {
        whenever(
                extensionCharacteristics.getExtensionSupportedSizes(
                    extensionType,
                    SurfaceTexture::class.java,
                )
            )
            .thenReturn(emptyList())
        val config = underTest.getStreamConfiguration("display-id", Surface.ROTATION_0)
        assertThat(config).isNull()
    }

    @Test
    fun startStream_transitionsToStarted() = kosmos.runTest {
        val cameraState by collectLastValue(underTest.state)

        underTest.connect()
        underTest.startStream(surface, previewSize, 0)

        assertThat(cameraState).isEqualTo(CameraState.Started)
    }

    @Test
    fun startStream_doesNotStartIfNotConnected() = kosmos.runTest {
        val cameraState by collectLastValue(underTest.state)

        underTest.startStream(surface, previewSize, 0)

        assertThat(cameraState).isEqualTo(CameraState.Stopped)
        verify(cameraManager, never()).openCamera(any(), any(), any<CameraDevice.StateCallback>())
    }

    @Test
    fun stopStream_transitionsToStopped() = kosmos.runTest {
        val cameraState by collectLastValue(underTest.state)

        underTest.connect()
        underTest.startStream(surface, previewSize, 0)
        assertThat(cameraState).isEqualTo(CameraState.Started)

        underTest.stopStream()
        assertThat(cameraState).isEqualTo(CameraState.Stopped)
        verify(cameraDevice).close()
        verify(cameraExtensionSession).close()
    }

    @Test
    fun subjectBounds_updatesWhenCallbackTriggered() = kosmos.runTest {
        val bounds by collectLastValue(underTest.cameraSubjectBounds)
        assertThat(bounds).isNull()

        val captureCallbackCaptor =
            ArgumentCaptor.forClass(CameraExtensionSession.ExtensionCaptureCallback::class.java)

        underTest.connect()
        underTest.startStream(surface, previewSize, 0)

        verify(cameraExtensionSession)
            .setRepeatingRequest(any(), any(), captureCallbackCaptor.capture())

        val mockPath = mock<Path>()
        val totalCaptureResult = mock<TotalCaptureResult>()
        whenever(totalCaptureResult.get(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH))
            .thenReturn(mockPath)

        captureCallbackCaptor.value.onCaptureResultAvailable(
            cameraExtensionSession,
            captureRequestBuilder.build(),
            totalCaptureResult,
        )

        assertThat(bounds).isEqualTo(mockPath)
    }
}
