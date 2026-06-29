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

import android.view.Surface
import android.view.SurfaceView

/**
 * Default implementation where the player renders directly to the [SurfaceView]'s surface.
 */
class DefaultVideoPlayerView(private val surfaceView: SurfaceView) : VideoPlayerView {
  override fun getSurface(): Surface? = surfaceView.holder.surface

  override fun setDesiredHdrHeadroom(desiredHdrHeadroomLinear: Float) {
    surfaceView.post { surfaceView.setDesiredHdrHeadroom(desiredHdrHeadroomLinear) }
  }
}
