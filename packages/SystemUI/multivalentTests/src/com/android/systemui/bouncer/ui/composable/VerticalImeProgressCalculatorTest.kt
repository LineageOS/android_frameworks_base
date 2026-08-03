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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class VerticalImeProgressCalculatorTest : SysuiTestCase() {

    @Test
    fun calculateProgress_unspecifiedCurrentOffset_returnsZero() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset.Unspecified,
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(0f)
    }

    @Test
    fun calculateProgress_unspecifiedTargetOffset_returnsZero() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 50f),
                targetOffset = Offset.Unspecified,
            )

        assertThat(progress).isEqualTo(0f)
    }

    @Test
    fun calculateProgress_bothOffsetsUnspecified_returnsZero() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset.Unspecified,
                targetOffset = Offset.Unspecified,
            )

        assertThat(progress).isEqualTo(0f)
    }

    @Test
    fun calculateProgress_zeroInitialTranslation_returnsOne() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 0f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 50f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(1f)
    }

    @Test
    fun calculateProgress_negativeInitialTranslation_returnsOne() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = -10f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 50f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(1f)
    }

    @Test
    fun calculateProgress_nanInitialTranslation_returnsOne() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = Float.NaN)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 50f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(1f)
    }

    @Test
    fun calculateProgress_infiniteInitialTranslation_returnsOne() {
        val calculator =
            VerticalImeProgressCalculator(initialTranslationPx = Float.POSITIVE_INFINITY)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 50f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(1f)
    }

    @Test
    fun calculateProgress_atStartOfTransition_returnsZero() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 100f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(0f)
    }

    @Test
    fun calculateProgress_atEndOfTransition_returnsOne() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 0f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(1f)
    }

    @Test
    fun calculateProgress_halfwayTransition_returnsHalf() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 50f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isWithin(0.001f).of(0.5f)
    }

    @Test
    fun calculateProgress_overshotDisplacement_clampsToZero() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 150f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(0f)
    }

    @Test
    fun calculateProgress_overshotPastTarget_clampsToOne() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        // When currentOffset.y < targetOffset.y (overshot upwards past target), progress stays 1f
        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, -50f),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(1f)
    }

    @Test
    fun calculateProgress_nanCurrentOffsetCoordinate_returnsZero() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, Float.NaN),
                targetOffset = Offset(0f, 0f),
            )

        assertThat(progress).isEqualTo(0f)
    }

    @Test
    fun calculateProgress_nanTargetOffsetCoordinate_returnsZero() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 50f),
                targetOffset = Offset(0f, Float.NaN),
            )

        assertThat(progress).isEqualTo(0f)
    }

    @Test
    fun calculateProgress_horizontalDisplacement_isIgnored() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        // X displacement differs, but Y displacement is 50f -> progress is 0.5f
        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(300f, 50f),
                targetOffset = Offset(50f, 0f),
            )

        assertThat(progress).isWithin(0.001f).of(0.5f)
    }

    @Test
    fun calculateProgress_nonZeroTargetY_calculatesRelativeDisplacement() {
        val calculator = VerticalImeProgressCalculator(initialTranslationPx = 100f)

        val progress =
            calculator.calculateProgress(
                currentOffset = Offset(0f, 250f),
                targetOffset = Offset(0f, 200f),
            )

        assertThat(progress).isWithin(0.001f).of(0.5f)
    }
}
