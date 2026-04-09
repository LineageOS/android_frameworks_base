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

package com.google.android.apps.ai.icons.clockwalk.aidl.assets;

import com.google.android.apps.ai.icons.clockwalk.aidl.data.AtlasData;

/** AI Clock asset management for external sources */
interface IAssetManager {
  /**
   * Returns the assets required to render the current clock.
   *
   * If assetId is unspecified, then the "current" assets are returned.
   */
  void fetchAssets(in @nullable String assetId);

  /**
   * Stores the assets for use by the ai clock.
   *
   * Does **not** refresh the current clock. That must be triggered separately
   * by updating the relevant system setting.
   */
  void storeAssets(in @nullable String assetId, in List<AtlasData> request);
}
