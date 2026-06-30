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

import android.view.SurfaceView

/**
 * A subclass of [HardwareBufferVideoPlayerView] that directly passthrough HAGC metadata to the
 * HardwareBuffer. Depending on whether the system property "debug.sf.force_agtm_without_luts" is set, the
 * HAGC metadata will either be applied in a Skia shader or through a system-generated LUT.
 */
class HardwareBufferVideoPlayerViewWithDirectHagcPassthrough(
  surfaceView: SurfaceView,
  hagcMetadata: ByteArray,
) :
  HardwareBufferVideoPlayerView(
    surfaceView,
    hagcMetadata,
    displayLuts = null,
    "HardwareBufferVideoPlayerViewWithDirectHagcPassthrough",
  )
