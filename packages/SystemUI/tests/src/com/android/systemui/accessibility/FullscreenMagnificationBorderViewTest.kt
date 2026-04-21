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

package com.android.systemui.accessibility

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.DisplayShape
import android.view.RoundedCorner
import android.view.WindowInsets
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner::class)
class FullscreenMagnificationBorderViewTest : SysuiTestCase() {

    @Mock private lateinit var canvas: Canvas
    @Mock private lateinit var windowInsets: WindowInsets
    @Mock private lateinit var displayShape: DisplayShape
    @Mock private lateinit var roundedCorner: RoundedCorner

    private lateinit var borderView: FullscreenMagnificationBorderView

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        borderView = FullscreenMagnificationBorderView(context)
    }

    @Test
    fun setBorderSpec_withValidDisplayShape_drawsDisplayShapePath() {
        val windowBounds = Rect(0, 0, 100, 200)
        val realPath = Path()
        realPath.addRect(0f, 0f, 100f, 200f, Path.Direction.CW)
        `when`(displayShape.path).thenReturn(realPath)
        `when`(windowInsets.displayShape).thenReturn(displayShape)

        borderView.setBorderSpec(
            windowBounds,
            windowInsets,
            /* strokeWidth= */ 5,
            /* color= */ Color.RED,
        )

        borderView.draw(canvas)

        val pathCaptor = ArgumentCaptor.forClass(Path::class.java)
        val paintCaptor = ArgumentCaptor.forClass(Paint::class.java)
        verify(canvas).drawPath(pathCaptor.capture(), paintCaptor.capture())

        // The path should be equal to the real DisplayShape path
        assertWithMessage("pathCaptor=$pathCaptor realPath=$realPath")
            .that(pathsAreEqual(pathCaptor.value, realPath))
            .isTrue()

        val paint = paintCaptor.value
        assertThat(paint.color).isEqualTo(Color.RED)
        assertThat(paint.strokeWidth).isEqualTo(5f)
        assertThat(paint.style).isEqualTo(Paint.Style.STROKE)
    }

    @Test
    fun setBorderSpec_withoutValidDisplayShape_drawsRoundedCornerPath() {
        val windowBounds = Rect(0, 0, 100, 200)

        `when`(windowInsets.displayShape).thenReturn(null)
        `when`(roundedCorner.radius).thenReturn(10)
        `when`(windowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT))
            .thenReturn(roundedCorner)

        borderView.setBorderSpec(
            windowBounds,
            windowInsets,
            /* strokeWidth= */ 5,
            /* color= */ Color.BLUE,
        )

        borderView.draw(canvas)

        val pathCaptor = ArgumentCaptor.forClass(Path::class.java)
        val paintCaptor = ArgumentCaptor.forClass(Paint::class.java)
        verify(canvas).drawPath(pathCaptor.capture(), paintCaptor.capture())

        // The path should be some valid non-empty path built from the RoundedCorner
        assertWithMessage("pathCaptor=$pathCaptor").that(pathCaptor.value.isEmpty).isFalse()

        val paint = paintCaptor.value
        assertThat(paint.color).isEqualTo(Color.BLUE)
        assertThat(paint.strokeWidth).isEqualTo(5f)
        assertThat(paint.style).isEqualTo(Paint.Style.STROKE)
    }

    @Test
    fun setBorderSpec_withInvalidDisplayShapeBounds_drawsRoundedCornerPath() {
        val windowBounds = Rect(0, 0, 100, 200)
        val invalidPath = Path()
        // Path with bounds different from windowBounds
        invalidPath.addRect(0f, 0f, 50f, 50f, Path.Direction.CW)

        `when`(displayShape.path).thenReturn(invalidPath)
        `when`(windowInsets.displayShape).thenReturn(displayShape)
        `when`(roundedCorner.radius).thenReturn(10)
        `when`(windowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT))
            .thenReturn(roundedCorner)

        borderView.setBorderSpec(
            windowBounds,
            windowInsets,
            /* strokeWidth= */ 5,
            /* color= */ Color.GREEN,
        )

        borderView.draw(canvas)

        val pathCaptor = ArgumentCaptor.forClass(Path::class.java)
        val paintCaptor = ArgumentCaptor.forClass(Paint::class.java)
        verify(canvas).drawPath(pathCaptor.capture(), paintCaptor.capture())

        // The path should be some valid non-empty path built from the RoundedCorner
        assertWithMessage("pathCaptor=$pathCaptor").that(pathCaptor.value.isEmpty).isFalse()
        // which is NOT the invalid DisplayShape path
        assertWithMessage("pathCaptor=$pathCaptor invalidPath=$invalidPath")
            .that(pathsAreEqual(pathCaptor.value, invalidPath))
            .isFalse()

        val paint = paintCaptor.value
        assertThat(paint.color).isEqualTo(Color.GREEN)
        assertThat(paint.strokeWidth).isEqualTo(5f)
        assertThat(paint.style).isEqualTo(Paint.Style.STROKE)
    }

    private fun pathsAreEqual(first: Path, second: Path): Boolean {
        val difference = Path(first)
        difference.op(second, Path.Op.XOR)
        return difference.isEmpty
    }
}
