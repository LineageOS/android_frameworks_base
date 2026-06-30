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

package com.android.test.graphics.hagcdemo.playback

import android.graphics.ImageFormat
import android.hardware.DataSpace
import android.hardware.DisplayLuts
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Trace
import android.util.Log
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import java.util.concurrent.ConcurrentHashMap

/** Implementation for HAGC rendering using HardwareBuffers. */
open class HardwareBufferVideoPlayerView(
  private val surfaceView: SurfaceView,
  private val hagcMetadata: ByteArray? = null,
  displayLuts: DisplayLuts? = null,
  private val name: String = "HardwareBufferVideoPlayerView",
) :
  VideoPlayerView, ImageReader.OnImageAvailableListener, VideoFrameMetadataListener, AutoCloseable {
  private val imageReader: ImageReader
  private val surfaceControl: SurfaceControl
  private var width = 1
  private var height = 1
  private var desiredHdrHeadroomLinear = 1.0f
  private val timestampToDataSpaceMap = ConcurrentHashMap<Long, Int>()
  private val timestampToBufferTransformMap = ConcurrentHashMap<Long, Int>()
  private var videoSizeListener: ((width: Int, height: Int) -> Unit)? = null
  private val backgroundThread =
    HandlerThread("HardwareBufferVideoPlayerViewThread").apply { start() }
  private val backgroundHandler = Handler(backgroundThread.looper)

  @Volatile protected var currentDisplayLuts: DisplayLuts? = displayLuts

  init {
    if (hagcMetadata != null) {
      printHagcMetadata(hagcMetadata)
    }
    Log.d(name, "Initializing $name")
    imageReader =
      ImageReader.newInstance(
        /* width= */ 1,
        /* height= */ 1,
        ImageFormat.PRIVATE,
        /* maxImages= */ 10,
        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
          HardwareBuffer.USAGE_COMPOSER_OVERLAY or
          HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
      )
    imageReader.setOnImageAvailableListener(this, backgroundHandler)
    surfaceControl =
      SurfaceControl.Builder()
        .setName(name)
        .setParent(surfaceView.surfaceControl)
        .setHidden(false)
        .setOpaque(true)
        .build()
  }

  override fun getSurface(): Surface = imageReader.surface

  override fun onImageAvailable(reader: ImageReader) {
    // Note: This may crash if the queue fills up and all the buffers are being used by the
    // display, i.e., backpressure
    val image = reader.acquireLatestImage() ?: return

    val hardwareBuffer = image.hardwareBuffer ?: return
    val traceCookie = System.identityHashCode(hardwareBuffer)
    Trace.beginAsyncSection("PlaybackDemoHardwareBufferUsage", traceCookie)
    val dataSpace = timestampToDataSpaceMap.remove(image.timestamp) ?: DataSpace.DATASPACE_UNKNOWN
    SurfaceControl.Transaction().use { transaction ->
      if (width != hardwareBuffer.width || height != hardwareBuffer.height) {
        width = hardwareBuffer.width
        height = hardwareBuffer.height
        val imageOrientation =
          timestampToBufferTransformMap.getOrDefault(
            image.timestamp,
            SurfaceControl.BUFFER_TRANSFORM_IDENTITY,
          )
        if (
          imageOrientation == SurfaceControl.BUFFER_TRANSFORM_IDENTITY ||
            imageOrientation == SurfaceControl.BUFFER_TRANSFORM_ROTATE_180
        ) {
          surfaceView.post {
            surfaceView.holder.setFixedSize(width, height)
            this.videoSizeListener?.invoke(width, height)
          }
        } else {
          surfaceView.post {
            surfaceView.holder.setFixedSize(height, width)
            this.videoSizeListener?.invoke(height, width)
          }
        }
      }
      hagcMetadata?.let { metadata ->
        try {
          hardwareBuffer.setSmpte2094_50(metadata, 0, metadata.size)
        } catch (e: Exception) {
          Log.e(name, "Failed to set HAGC metadata", e)
        }
      }
      var unused =
        transaction
          .reparent(surfaceControl, surfaceView.surfaceControl)
          .setBuffer(
            surfaceControl,
            hardwareBuffer,
            image.fence,
            { syncFence ->
              syncFence.awaitForever()
              hardwareBuffer.close()
              image.close()
              Trace.endAsyncSection("PlaybackDemoHardwareBufferUsage", traceCookie)
            },
          )
          .setBufferSize(surfaceControl, hardwareBuffer.width, hardwareBuffer.height)
          .setDesiredPresentTimeNanos(image.timestamp)
          .setDataSpace(surfaceControl, dataSpace)
          .setVisibility(surfaceControl, true)
          .setBufferTransform(
            surfaceControl,
            timestampToBufferTransformMap.remove(image.timestamp)
              ?: SurfaceControl.BUFFER_TRANSFORM_IDENTITY,
          )
          .setDesiredHdrHeadroom(surfaceControl, desiredHdrHeadroomLinear)
      currentDisplayLuts
        ?.also { Log.v(name, "Setting DisplayLuts on SurfaceControl $it") }
        ?.let { unused = transaction.setLuts(surfaceControl, it) }
      transaction.apply()
    }
  }

  override fun onVideoFrameAboutToBeRendered(
    presentationTimeUs: Long,
    releaseTimeNs: Long,
    format: Format,
    mediaFormat: android.media.MediaFormat?,
  ) {
    format.colorInfo?.let { timestampToDataSpaceMap[releaseTimeNs] = toDataSpace(it) }
    format.rotationDegrees.let {
      timestampToBufferTransformMap[releaseTimeNs] = getBufferTransformFromRotationDegrees(it)
    }
  }

  private fun getBufferTransformFromRotationDegrees(rotationDegrees: Int): Int {
    return when (rotationDegrees) {
      0 -> SurfaceControl.BUFFER_TRANSFORM_IDENTITY
      90 -> SurfaceControl.BUFFER_TRANSFORM_ROTATE_90
      180 -> SurfaceControl.BUFFER_TRANSFORM_ROTATE_180
      270 -> SurfaceControl.BUFFER_TRANSFORM_ROTATE_270
      else -> SurfaceControl.BUFFER_TRANSFORM_IDENTITY
    }
  }

  private fun toDataSpace(colorInfo: ColorInfo): Int {
    val standard =
      when (colorInfo.colorSpace) {
        C.COLOR_SPACE_BT709 -> DataSpace.STANDARD_BT709
        C.COLOR_SPACE_BT601 -> DataSpace.STANDARD_BT601_625
        C.COLOR_SPACE_BT2020 -> DataSpace.STANDARD_BT2020
        else -> DataSpace.STANDARD_UNSPECIFIED
      }
    val range =
      when (colorInfo.colorRange) {
        C.COLOR_RANGE_LIMITED -> DataSpace.RANGE_LIMITED
        C.COLOR_RANGE_FULL -> DataSpace.RANGE_FULL
        else -> DataSpace.RANGE_UNSPECIFIED
      }
    val transfer =
      when (colorInfo.colorTransfer) {
        C.COLOR_TRANSFER_SDR -> DataSpace.TRANSFER_SRGB
        C.COLOR_TRANSFER_ST2084 -> DataSpace.TRANSFER_ST2084
        C.COLOR_TRANSFER_HLG -> DataSpace.TRANSFER_HLG
        C.COLOR_TRANSFER_SRGB -> DataSpace.TRANSFER_SRGB
        else -> DataSpace.TRANSFER_UNSPECIFIED
      }

    if (
      standard == DataSpace.STANDARD_UNSPECIFIED ||
        range == DataSpace.RANGE_UNSPECIFIED ||
        transfer == DataSpace.TRANSFER_UNSPECIFIED
    ) {
      return DataSpace.DATASPACE_UNKNOWN
    }
    return DataSpace.pack(standard, transfer, range)
  }

  fun setVideoSizeListener(listener: (width: Int, height: Int) -> Unit) {
    videoSizeListener = listener
  }

  override fun close() {
    backgroundThread.quitSafely()
    // This releases the underlying surface
    imageReader.close()
  }

  override fun setDesiredHdrHeadroom(desiredHdrHeadroomLinear: Float) {
    this.desiredHdrHeadroomLinear = desiredHdrHeadroomLinear
    surfaceView.post { surfaceView.setDesiredHdrHeadroom(desiredHdrHeadroomLinear) }
  }

  fun setDisplayLuts(displayLuts: DisplayLuts?) {
    this.currentDisplayLuts = displayLuts
  }

  private fun printHagcMetadata(bytes: ByteArray) {
    val hexString = bytes.joinToString(separator = ", ") { "0x%02X".format(it.toInt() and 0xFF) }
    Log.d(name, "HAGC Metadata: [$hexString]")
  }
}
