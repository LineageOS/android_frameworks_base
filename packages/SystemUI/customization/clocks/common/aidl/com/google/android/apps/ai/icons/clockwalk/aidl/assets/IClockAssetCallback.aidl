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
import com.google.android.apps.ai.icons.clockwalk.aidl.assets.AssetError;

/** Callbacks for IAssetManager */
oneway interface IClockAssetCallback {
  /** Called when assets have been successfully stored */
  void onStoreComplete(in @nullable String assetId);

  /** Called when assets are ready to be read */
  void onFetchComplete(in @nullable String assetId, in List<AtlasData> result);

  /** Called when an error with an asset management request occurs */
  void onError(in AssetError error);
}
