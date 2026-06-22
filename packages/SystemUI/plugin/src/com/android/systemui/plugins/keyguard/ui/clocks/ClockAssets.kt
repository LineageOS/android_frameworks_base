/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package com.android.systemui.plugins.keyguard.ui.clocks

import android.graphics.Bitmap
import com.android.systemui.plugins.keyguard.VRectF

/** Assets bundle for clock rendering */
data class ClockAssets(
    /** Atlas image configurations for bitmap glyph rendering */
    val atlasConfigs: List<AtlasConfig>,

    /** Decoded thumbnail image for the clock */
    val thumbnail: Bitmap? = null,

    /** User-specified name of the clock */
    val name: String? = null,

    /** A description of the clock */
    val description: String? = null,

    /** Optional Uri to a reference image for the clock */
    val referenceImageUri: String? = null,

    /** The prompt used to generate this clock, if applicable */
    val prompt: String? = null,
)

/** Supported atlas image types */
enum class AtlasImageType {
    Lockscreen,
    AOD,
    AOD_LLM;

    // Declared to provide static extension point
    companion object
}

/** Configuration for rendering glyphs from a specific bitmap */
data class AtlasConfig(
    /** Atlas image source containing all digits */
    val atlas: Bitmap,

    /** Font size of digits in the atlas image */
    val fontSize: Int,

    /** Type dictates when we render using this atlas image */
    val type: AtlasImageType,

    /** Metrics for glyphs supported by this atlas image */
    val glyphs: Map<Char, GlyphMetrics>,
)

/** Metrics for a single atlas glyph */
data class GlyphMetrics(
    /** Source bounds of the glyph within the atlas bitmap. */
    val bounds: VRectF,

    /**
     * Advance width for the character. This is the standard distance between the left side of this
     * character, and the left side of the next character.
     */
    val advance: Float,

    /**
     * Kerning distances are the adjustment of the advance with when the current character is
     * followed by character included in the keys of this map. This value may be negative, or
     * produce a total advance smaller than the bounds width.
     */
    val kernings: Map<Char, Float>,
)
