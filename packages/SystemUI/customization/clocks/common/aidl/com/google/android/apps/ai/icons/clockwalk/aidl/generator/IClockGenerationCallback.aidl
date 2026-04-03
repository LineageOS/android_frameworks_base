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

import com.google.android.apps.ai.icons.clockwalk.aidl.generator.SuggestedClock;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.PreviewAssets;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.ClockAssets;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.ApplyClockResult;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.GenerationError;

/** Calls made by the generation pipeline back to the client */
oneway interface IClockGenerationCallback {
  /**
   * Called immediately after the generator is initialized if the suggested
   * clocks are cached locally, or whenever they become available.
   */
  void onSuggestedClocksAvailable(in List<SuggestedClock> suggestedClocks);

  /** Called when a generation request is ready for previewing */
  void onPreviewAssetsReady(in PreviewAssets previewAssets);

  /**
    * Called when all design assets have finished post-processing and 
    * have been persisted to long-term storage. The design is now ready.
    */
  void onClockApplied(in ApplyClockResult applyResult);

  /** Called with the completed post-processed assets */
  void onClockAssetsReady(in ClockAssets assets); 

  /** Called when a generation error occurs */
  void onError(in GenerationError error);
}
