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

package com.android.systemui.bouncer.ui.composable

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import com.android.systemui.scene.ui.composable.ImeSyncEngine.ProgressCalculator

/**
 * Calculates normalized progress [0f, 1f] for an element moving towards a target offset along the
 * vertical (Y) axis relative to [initialTranslationPx].
 *
 * @param initialTranslationPx Total expected initial displacement in pixels.
 */
data class VerticalImeProgressCalculator(private val initialTranslationPx: Float) :
    ProgressCalculator {

    override fun calculateProgress(currentOffset: Offset, targetOffset: Offset): Float {
        if (!currentOffset.isSpecified || !targetOffset.isSpecified) {
            return 0f
        }
        if (initialTranslationPx <= 0f || !initialTranslationPx.isFinite()) {
            return 1f
        }
        val translationY = (currentOffset.y - targetOffset.y).coerceAtLeast(0f)
        if (translationY.isNaN()) {
            return 0f
        }
        return (1f - (translationY / initialTranslationPx)).coerceIn(0f, 1f)
    }
}
