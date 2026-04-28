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

package com.android.compose.gesture.effect

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlin.math.atanh
import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.math.tanh
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TanhOverscrollDistanceConverterTest {

    private val maxVisualDistancePx = 100f
    private val tilt = 2f
    private val converter = TanhOverscrollDistanceConverter(maxVisualDistancePx, tilt)

    @Test
    fun toVisual_zero_returnsZero() {
        val raw = RawDistance(0f)
        val visual = with(converter) { raw.toVisual }
        assertThat(visual.value).isEqualTo(0f)
    }

    @Test
    fun toVisual_positiveValue_returnsCorrectValue() {
        val raw = RawDistance(200f)
        val visual = with(converter) { raw.toVisual }
        val expected = 100f * tanh(200f / 200f)
        assertThat(visual.value).isEqualTo(expected)
    }

    @Test
    fun toVisual_negativeValue_returnsCorrectValue() {
        val raw = RawDistance(-200f)
        val visual = with(converter) { raw.toVisual }
        val expected = 100f * tanh(-200f / 200f)
        assertThat(visual.value).isEqualTo(expected)
    }

    @Test
    fun toRaw_zero_returnsZero() {
        val visual = VisualDistance(0f)
        val raw = with(converter) { visual.toRaw }
        assertThat(raw.value).isEqualTo(0f)
    }

    @Test
    fun toRaw_positiveValue_returnsCorrectValue() {
        val visual = VisualDistance(50f)
        val raw = with(converter) { visual.toRaw }
        val expected = 200f * atanh(50f / 100f)
        assertThat(raw.value).isEqualTo(expected)
    }

    @Test
    fun toRaw_negativeValue_returnsCorrectValue() {
        val visual = VisualDistance(-50f)
        val raw = with(converter) { visual.toRaw }
        val expected = 200f * atanh(-50f / 100f)
        assertThat(raw.value).isEqualTo(expected)
    }

    @Test
    fun toRaw_clampedToMax_returnsFiniteValue() {
        val visual = VisualDistance(100f)
        val raw = with(converter) { visual.toRaw }
        val expected = 200f * atanh(1f.nextDown())
        assertThat(raw.value).isEqualTo(expected)
    }

    @Test
    fun toRaw_clampedToMin_returnsFiniteValue() {
        val visual = VisualDistance(-100f)
        val raw = with(converter) { visual.toRaw }
        val expected = 200f * atanh((-1f).nextUp())
        assertThat(raw.value).isEqualTo(expected)
    }

    @Test
    fun toRaw_exceedingMax_returnsClampedValue() {
        val visual = VisualDistance(150f)
        val raw = with(converter) { visual.toRaw }
        val expected = 200f * atanh(1f.nextDown())
        assertThat(raw.value).isEqualTo(expected)
    }

    @Test
    fun toVisualVelocity_zero_returnsZero() {
        val raw = RawDistance(0f)
        val velocity = with(converter) { raw.toVisualVelocity(100f) }
        assertThat(velocity).isEqualTo(100f * (1f / tilt))
    }

    @Test
    fun toVisualVelocity_nonZero_returnsCorrectValue() {
        val raw = RawDistance(200f)
        val velocity = with(converter) { raw.toVisualVelocity(100f) }
        val x = 200f / 200f
        val expected = 100f * (1f / tilt) * (1 - tanh(x) * tanh(x))
        assertThat(velocity).isEqualTo(expected)
    }
}
