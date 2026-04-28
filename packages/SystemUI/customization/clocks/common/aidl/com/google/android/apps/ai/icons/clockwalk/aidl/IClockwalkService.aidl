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

package com.google.android.apps.ai.icons.clockwalk.aidl;

import android.net.Uri;

import com.google.android.apps.ai.icons.clockwalk.aidl.generator.IClockGenerationCallback;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.IClockGenerator;
import com.google.android.apps.ai.icons.clockwalk.aidl.assets.IAssetManager;
import com.google.android.apps.ai.icons.clockwalk.aidl.assets.IClockAssetCallback;
import com.google.android.apps.ai.icons.clockwalk.aidl.generator.IClockwalkAuthenticationCallback;

interface IClockwalkService {
  /** Initializes the generation and authentication pipeline for a client */
  IClockGenerator initializeGenerator(in IClockGenerationCallback callback, in IClockwalkAuthenticationCallback authCallback);

  /** Initializes asset manager */
  IAssetManager initializeAssets(in IClockAssetCallback callback);
}
