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

package com.android.wm.shell.pip2.phone

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import androidx.test.filters.SmallTest
import com.android.internal.graphics.ColorUtils
import com.android.wm.shell.ShellTestCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mock
import org.mockito.Mockito.any
import org.mockito.Mockito.anyFloat
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.junit.MockitoJUnit

/** Unit test against [SquigglyProgress]. */
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner::class)
class SquigglyProgressTest : ShellTestCase() {

    private val DISABLED_ALPHA = 77
    private val strokeWidth = 5f
    private val alpha = 128
    private val tint = Color.GREEN

    private lateinit var squigglyProgress: SquigglyProgress

    @Mock private lateinit var canvas: Canvas

    @Captor private lateinit var paintCaptor: ArgumentCaptor<Paint>

    @JvmField @Rule val mockitoRule = MockitoJUnit.rule()

    @Before
    fun setup() {
        squigglyProgress = SquigglyProgress()
        squigglyProgress.waveLength = 30f
        squigglyProgress.lineAmplitude = 10f
        squigglyProgress.phaseSpeed = 8f
        squigglyProgress.strokeWidth = strokeWidth
        squigglyProgress.bounds = Rect(0, 0, 300, 30)
    }

    @Test
    fun testDrawPathAndLine() {
        squigglyProgress.draw(canvas)

        // Verify that one path is drawn for the active part
        verify(canvas, times(1)).drawPath(any(), paintCaptor.capture())
        // Verify that one line is drawn for the inactive part
        verify(canvas, times(1))
            .drawLine(anyFloat(), anyFloat(), anyFloat(), anyFloat(), paintCaptor.capture())
    }

    @Test
    fun testOnLevelChanged() {
        // level changes should invalidate when animating or just return true as per implementation
        assertTrue(squigglyProgress.setLevel(5))
        squigglyProgress.animate = true
        assertTrue(squigglyProgress.setLevel(4))
    }

    @Test
    fun testStrokeWidth() {
        squigglyProgress.draw(canvas)

        verify(canvas, times(1)).drawPath(any(), paintCaptor.capture())
        verify(canvas, times(1))
            .drawLine(anyFloat(), anyFloat(), anyFloat(), anyFloat(), paintCaptor.capture())

        val (wavePaint, linePaint) = paintCaptor.allValues

        assertEquals(strokeWidth, wavePaint.strokeWidth, 0.01f)
        assertEquals(strokeWidth, linePaint.strokeWidth, 0.01f)
    }

    @Test
    fun testAlpha() {
        squigglyProgress.alpha = alpha
        squigglyProgress.draw(canvas)

        verify(canvas, times(1)).drawPath(any(), paintCaptor.capture())
        verify(canvas, times(1))
            .drawLine(anyFloat(), anyFloat(), anyFloat(), anyFloat(), paintCaptor.capture())

        val (wavePaint, linePaint) = paintCaptor.allValues

        assertEquals(alpha, squigglyProgress.alpha)
        assertEquals(alpha, wavePaint.alpha)
        assertEquals((alpha / 255f * DISABLED_ALPHA).toInt(), linePaint.alpha)
    }

    @Test
    fun testTint() {
        squigglyProgress.setTint(tint)
        squigglyProgress.draw(canvas)

        verify(canvas, times(1)).drawPath(any(), paintCaptor.capture())
        verify(canvas, times(1))
            .drawLine(anyFloat(), anyFloat(), anyFloat(), anyFloat(), paintCaptor.capture())

        val (wavePaint, linePaint) = paintCaptor.allValues

        assertEquals(tint, wavePaint.color)
        assertEquals(ColorUtils.setAlphaComponent(tint, DISABLED_ALPHA), linePaint.color)
    }
}
