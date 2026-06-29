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

/**
 * Provider for HAGC hardcoded metadata and any settings to be injected into the
 * video renderer.
 */
interface HagcMetadataProvider {
  /**
   * Returns the HAGC metadata to be overridden directly on the MediaCodec by calling
   * MediaCodec.setParameters(), or null if an override is not desired.
   */
  fun getHagcMetadataOverride(): ByteArray?

  /** Returns true if the player should request the platform's existing SDR tonemap. */
  fun enablePlatformSdrTonemap(): Boolean

  /** Returns true if HAGC metadata extraction and rendering should be enabled. */
  fun enableHagc(): Boolean = true
}
