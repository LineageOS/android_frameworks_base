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

/**
 * Interface for views that provide a [Surface] for video playback and handle rendering based on
 * different strategies.
 *
 * Implementations of this interface are expected to accept a [android.view.SurfaceView] for
 * rendering the final output.
 */
interface VideoPlayerView {
  /** Returns the [Surface] that the media player should render video frames into. */
  fun getSurface(): Surface?

  /** Sets the desired HDR headroom for the video player view. */
  fun setDesiredHdrHeadroom(desiredHdrHeadroomLinear: Float)
}
