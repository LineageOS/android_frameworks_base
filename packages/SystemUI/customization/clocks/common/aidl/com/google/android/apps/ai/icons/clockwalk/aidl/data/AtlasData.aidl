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

package com.google.android.apps.ai.icons.clockwalk.aidl.data;

import com.google.android.apps.ai.icons.clockwalk.aidl.data.GlyphMetrics;
import com.google.android.apps.ai.icons.clockwalk.aidl.data.GlyphKerning;

/** Atlas and metadata information needed to render the clock */
parcelable AtlasData {
  /** Types of atlas images that are supported by the service */
  enum AtlasType { Lockscreen, AOD }

  /** Uri to a file containing the atlas image */
  String imageUri;

  /** Type of the atlas image */
  AtlasType type;

  /** Metrics for each glyph */
  List<GlyphMetrics> metrics;

  /** Kerning distances for glyph-pairs */
  List<GlyphKerning> kernings;
}
