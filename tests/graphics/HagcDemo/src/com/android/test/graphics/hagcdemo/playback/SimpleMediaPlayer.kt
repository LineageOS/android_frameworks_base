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
import android.net.Uri
import android.os.Handler
import android.util.Log
import android.view.Surface
import android.view.SurfaceView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** A simple media player that wraps ExoPlayer to play local media files on a SurfaceView. */
class SimpleMediaPlayer(
  context: Context,
  hagcMetadataProvider: HagcMetadataProvider,
  rendererListener: HagcMediaCodecRendererListener? = null,
  preferSoftwareDecoder: Boolean = false,
) {

  private val renderersFactory =
    object : DefaultRenderersFactory(context) {
      override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
      ) {
        out.add(
          HagcMediaCodecVideoRenderer(
            context,
            mediaCodecSelector,
            allowedVideoJoiningTimeMs,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            50, /* MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY */
            hagcMetadataProvider,
            rendererListener,
          )
        )
      }
    }

  private val mediaSourceFactory =
    DefaultMediaSourceFactory(context).apply {
      // TODO(b/521762316): Uncomment this once the Media3 1.11.0-alpha01 prebuilts are merged.
      // setExperimentalEnableHagcPlayback(hagcMetadataProvider.enableHagc())
    }

  private val exoPlayer: ExoPlayer =
    ExoPlayer.Builder(context)
      .setRenderersFactory(
        renderersFactory.setMediaCodecSelector(
          if (preferSoftwareDecoder) MediaCodecSelector.PREFER_SOFTWARE
          else MediaCodecSelector.DEFAULT
        )
      )
      .setMediaSourceFactory(mediaSourceFactory)
      .build()
  private var videoFrameMetadataListener: VideoFrameMetadataListener? = null
  private var videoSizeListener: ((width: Int, height: Int) -> Unit)? = null

  init {
    exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
    exoPlayer.addListener(
      object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
          Log.e(TAG, "Player error", error)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
          val stateString =
            when (playbackState) {
              Player.STATE_IDLE -> "IDLE"
              Player.STATE_BUFFERING -> "BUFFERING"
              Player.STATE_READY -> "READY"
              Player.STATE_ENDED -> "ENDED"
              else -> "UNKNOWN"
            }
          Log.d(TAG, "Playback state changed to $stateString")
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
          Log.d(TAG, "Video size changed to ${videoSize.width}x${videoSize.height}")
          videoSizeListener?.invoke(videoSize.width, videoSize.height)
        }
      }
    )
  }

  /** Sets the [SurfaceView] to render video content on. */
  fun setSurfaceView(surfaceView: SurfaceView?) {
    exoPlayer.setVideoSurfaceView(surfaceView)
  }

  /** Sets the [Surface] to render video content on. */
  fun setSurface(surface: Surface?) {
    exoPlayer.setVideoSurface(surface)
  }

  /** Loads and plays the media content from the given [Uri]. */
  fun play(uri: Uri) {
    exoPlayer.setMediaItem(MediaItem.fromUri(uri))
    exoPlayer.prepare()
    exoPlayer.playWhenReady = true
  }

  /** Sets whether the player should play or pause. */
  fun setIsPlaying(isPlaying: Boolean) {
    exoPlayer.playWhenReady = isPlaying
  }

  /** Releases the player resources. This should be called when the player is no longer needed. */
  fun release() {
    Log.d(TAG, "Releasing player $exoPlayer")
    videoFrameMetadataListener?.let { exoPlayer.clearVideoFrameMetadataListener(it) }
    videoSizeListener = null
    exoPlayer.clearVideoSurface()
    exoPlayer.release()
  }

  fun setVideoFrameMetadataListener(listener: VideoFrameMetadataListener) {
    this.videoFrameMetadataListener = listener
    exoPlayer.setVideoFrameMetadataListener(listener)
  }

  fun setVideoSizeListener(listener: (width: Int, height: Int) -> Unit) {
    this.videoSizeListener = listener
  }

  fun clearVideoFrameMetadataListener() {
    videoFrameMetadataListener?.let { exoPlayer.clearVideoFrameMetadataListener(it) }
    this.videoFrameMetadataListener = null
  }

  companion object {
    private const val TAG = "SimpleMediaPlayer"
  }
}
