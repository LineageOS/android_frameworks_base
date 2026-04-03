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

package com.google.android.apps.ai.icons.clockwalk.aidl.generator;

import android.net.Uri;

import com.google.android.apps.ai.icons.clockwalk.aidl.generator.GeneratePreviewRequest;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.ApplyClockRequest;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.GenerateClockRequest;

/** Interface for controlling the generation pipeline */
interface IClockGenerator {
  /** Generates the atlas images needed to render the requested clock */
  void generatePreview(in GeneratePreviewRequest request);

  /** Completes final post-processing and stores the expected design  */
  void applyClock(in ApplyClockRequest request);

  /** Completes final post-processing and returns the design */
  void generateClock(in GenerateClockRequest request);

  /** Terminates the generator and cleans up unused artifacts */
  void dispose();
}
