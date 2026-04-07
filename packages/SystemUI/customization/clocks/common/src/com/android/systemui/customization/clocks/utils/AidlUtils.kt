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

package com.android.systemui.customization.clocks.utils

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import com.android.systemui.plugins.keyguard.VRectF
import com.android.systemui.plugins.keyguard.ui.clocks.AtlasConfig
import com.android.systemui.plugins.keyguard.ui.clocks.AtlasImageType
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAssets
import com.android.systemui.plugins.keyguard.ui.clocks.GlyphMetrics
import com.google.android.apps.ai.icons.clockwalk.aidl.data.AtlasData
import kotlin.math.roundToInt

object AidlUtils {
    private const val GLYPH_SPACING = 8f

    fun List<AtlasData>.toAssets(contentResolver: ContentResolver): ClockAssets {
        return ClockAssets(
            this.map { src ->
                AtlasConfig(
                    atlas =
                        // TODO(b/499746481): This load should move to ClockManagerService
                        contentResolver.openInputStream(Uri.parse(src.imageUri))?.use {
                            BitmapFactory.decodeStream(it)
                        } ?: throw Exception("Failed to deserialize ${src.imageUri}"),
                    fontSize =
                        src.metrics.map { metrics -> metrics.bounds.height() }.max().roundToInt(),
                    type =
                        if (src.type == AtlasData.AtlasType.Lockscreen) AtlasImageType.Lockscreen
                        else AtlasImageType.AOD,
                    glyphs =
                        src.metrics.associate { metrics ->
                            metrics.glyph to
                                GlyphMetrics(
                                    bounds = VRectF(metrics.bounds),
                                    advance = metrics.bounds.width() + GLYPH_SPACING,
                                    kernings =
                                        src.kernings
                                            .filter { it.firstGlyph == metrics.glyph }
                                            .associate { it.secondGlyph to it.distance },
                                )
                        },
                )
            }
        )
    }
}
