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

import android.content.Context
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.util.Log
import androidx.annotation.CallSuper
import androidx.media3.common.Format
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** A custom [MediaCodecVideoRenderer] for development purposes. */
class HagcMediaCodecVideoRenderer(
  context: Context,
  mediaCodecSelector: MediaCodecSelector,
  allowedVideoJoiningTimeMs: Long,
  enableDecoderFallback: Boolean,
  eventHandler: Handler,
  eventListener: VideoRendererEventListener,
  maxDroppedFramesToNotify: Int,
  private val hagcMetadataProvider: HagcMetadataProvider,
  private val rendererListener: HagcMediaCodecRendererListener? = null,
) :
  MediaCodecVideoRenderer(
    context,
    mediaCodecSelector,
    allowedVideoJoiningTimeMs,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    maxDroppedFramesToNotify,
  ) {

  override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
    // Override HAGC metadata on the MediaCodec.
    // This is a debug code path only meant for development and testing with hardcoded metadata.
    if (
      Build.VERSION.SDK_INT >= 37 &&
        hagcMetadataProvider.getHagcMetadataOverride() != null &&
        hagcMetadataProvider.enableHagc()
    ) {
      val hagcData = hagcMetadataProvider.getHagcMetadataOverride() ?: return
      val hdrSt209450InfoBytes = hagcData
      val codecParameters = Bundle()
      codecParameters.putByteArray(MediaFormat.KEY_HDR_ST2094_50_INFO, hdrSt209450InfoBytes)

      val hexString = hdrSt209450InfoBytes.joinToString(" ") { byte -> "%02X".format(byte) }
      Log.v(TAG, "onQueueInputBuffer metadata bytes: $hexString")

      try {
        Log.d(TAG, "onQueueInputBuffer: Overriding HAGC metadata on MediaCodec")
        getCodec()?.setParameters(codecParameters)
      } catch (e: IllegalStateException) {
        Log.e(TAG, "onQueueInputBuffer: Failed to override HAGC metadata on MediaCodec", e)
      }
    }
    super.onQueueInputBuffer(buffer)
  }

  @CallSuper
  override fun handleInputBufferSupplementalData(buffer: DecoderInputBuffer) {
    if (Build.VERSION.SDK_INT >= 37) {

      // Intercept the embedded HAGC metadata and pass it to the MainActivity so we can log it.
      // This is a debug code path only meant for testing.

      val data = buffer.supplementalData
      if (data != null) {
        val originalPosition = data.position()
        data.position(0)
        if (data.remaining() >= 5) {
          val countryCode = data.get()
          val providerCode = data.getShort()
          val providerOrientedCode = data.getShort()

          // Identifies HAGC metadata using magic bytes 0xB5 0x00 0x90 0x00 0x01.
          if (
            countryCode == 0xB5.toByte() &&
              providerCode == 0x0090.toShort() &&
              providerOrientedCode == 0x0001.toShort()
          ) {
            Log.d(TAG, "handleInputBufferSupplementalData: Found HAGC metadata")
            // Intentionally skipping the first 5 bytes.
            val hagcData = ByteArray(data.remaining())
            data.get(hagcData)

            val hexString = hagcData.joinToString(" ") { byte -> "%02X".format(byte) }
            Log.v(
              TAG,
              "handleInputBufferSupplementalData: Setting KEY_HDR_ST2094_50_INFO: $hexString",
            )
            try {
              rendererListener?.onEmbeddedHagcMetadataFound(buffer.timeUs, hagcData)
            } catch (e: IllegalStateException) {
              Log.e(
                TAG,
                "handleInputBufferSupplementalData: Failed to set HAGC metadata to codec",
                e,
              )
            }
          }
        }
        data.position(originalPosition)
      }
    }

    super.handleInputBufferSupplementalData(buffer)
  }

  override fun getMediaFormat(
    format: Format,
    codecMimeType: String,
    codecMaxValues: CodecMaxValues,
    codecOperatingRate: Float,
    deviceNeedsNoPostProcessWorkaround: Boolean,
    tunnelingAudioSessionId: Int,
  ): MediaFormat {
    val mediaFormat =
      super.getMediaFormat(
        format,
        codecMimeType,
        codecMaxValues,
        codecOperatingRate,
        deviceNeedsNoPostProcessWorkaround,
        tunnelingAudioSessionId,
      )
    // Demonstrates how to request platform SDR tonemapping.
    if (Build.VERSION.SDK_INT >= 31 && hagcMetadataProvider.enablePlatformSdrTonemap()) {
      Log.d(TAG, "Requesting MediaCodec's native SDR tonemap")
      mediaFormat.setInteger(
        MediaFormat.KEY_COLOR_TRANSFER_REQUEST,
        MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
      )
    }
    return mediaFormat
  }

  companion object {
    private const val TAG = "HagcMediaCodecRenderer"
  }
}
