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

package com.android.systemui.statusbar.notification.row.shared

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters
import androidx.core.graphics.createBitmap

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class MonochromeBitmapUtilTest(private val testCase: TestCase) : SysuiTestCase() {

    data class TestCase(
        val testName: String,
        val bitmapBuilder: () -> Bitmap,
        val expectedMonochrome: Boolean,
    ) {
        override fun toString() = testName
    }

    @Test
    fun evaluateBitmapMonochrome() {
        val bitmap = testCase.bitmapBuilder()
        assertThat(MonochromeBitmapUtil.isMonochrome(bitmap)).isEqualTo(testCase.expectedMonochrome)
    }

    companion object {
        @Parameters(name = "{0}")
        @JvmStatic
        fun getTestCases(): List<TestCase> = listOf(
            TestCase(
                testName = "Solid Red Bitmap -> True",
                bitmapBuilder = { createMonochromeIconBitmap(Color.RED) },
                expectedMonochrome = true,
            ),
            TestCase(
                testName = "Solid White Bitmap -> True",
                bitmapBuilder = { createMonochromeIconBitmap(Color.WHITE) },
                expectedMonochrome = true,
            ),
            TestCase(
                testName = "Anti-aliased Green Circle -> True (Edge Alpha Recovery)",
                bitmapBuilder = {
                    createBitmap(64, 64).also {
                        val canvas = Canvas(it)
                        val paint = Paint().apply { color = Color.GREEN }
                        canvas.drawRect(12f, 12f, 52f, 52f, paint)
                    }
                },
                expectedMonochrome = true,
            ),
            TestCase(
                testName = "Multi-tone Grayscale -> False (Proves Grayscale Bug Mitigation)",
                bitmapBuilder = {
                    createBitmap(100, 100).also {
                        val canvas = Canvas(it)
                        val paint = Paint()
                        paint.color = Color.DKGRAY
                        canvas.drawRect(20f, 20f, 80f, 50f, paint)
                        paint.color = Color.LTGRAY
                        canvas.drawRect(20f, 50f, 80f, 80f, paint)
                    }
                },
                expectedMonochrome = false,
            ),
            TestCase(
                testName = "Multi-color Bitmap -> False",
                bitmapBuilder = {
                    createBitmap(100, 100).also {
                        val canvas = Canvas(it)
                        val paint = Paint()
                        paint.color = Color.RED
                        canvas.drawRect(20f, 20f, 80f, 50f, paint)
                        paint.color = Color.BLUE
                        canvas.drawRect(20f, 50f, 80f, 80f, paint)
                    }
                },
                expectedMonochrome = false,
            ),
            TestCase(
                testName = "Completely Transparent -> False",
                bitmapBuilder = { createMonochromeIconBitmap(Color.TRANSPARENT) },
                expectedMonochrome = false,
            ),
            TestCase(
                testName = "Chromatic Delta 19 -> True (Within Tolerance)",
                bitmapBuilder = {
                    createBitmap(64, 64).also {
                        val canvas = Canvas(it)
                        val paint = Paint()
                        paint.color = Color.rgb(255, 0, 0)
                        canvas.drawRect(12f, 12f, 52f, 32f, paint)
                        paint.color = Color.rgb(236, 0, 0) // Delta = 19 < 20
                        canvas.drawRect(12f, 32f, 52f, 52f, paint)
                    }
                },
                expectedMonochrome = true,
            ),
            TestCase(
                testName = "Chromatic Delta 21 -> False (Exceeds Tolerance)",
                bitmapBuilder = {
                    createBitmap(100, 100).also {
                        val canvas = Canvas(it)
                        val paint = Paint()
                        paint.color = Color.rgb(255, 0, 0)
                        canvas.drawRect(20f, 20f, 80f, 50f, paint)
                        paint.color = Color.rgb(234, 0, 0) // Delta = 21 >= 20
                        canvas.drawRect(20f, 50f, 80f, 80f, paint)
                    }
                },
                expectedMonochrome = false,
            ),
            TestCase(
                testName = "100% Solid Opaque Full-Bleed -> False (Enforces 1%-99% Transparent Pixel Ratio Check)",
                bitmapBuilder = {
                    createBitmap(100, 100).apply {
                        eraseColor(Color.RED)
                    }
                },
                expectedMonochrome = false,
            ),
            TestCase(
                testName = "Red Image with Alpha Gradient -> True (Tests No Duplicate Unpremultiplication)",
                bitmapBuilder = {
                    createBitmap(64, 64).also {
                        val canvas = Canvas(it)
                        val paint = Paint()
                        // 25% transparent pixels (alpha 20 < 50)
                        paint.color = Color.argb(20, 150, 0, 0)
                        canvas.drawRect(0f, 0f, 16f, 64f, paint)
                        // Opaque pixels with varying alphas to test color consistency
                        paint.color = Color.argb(100, 150, 0, 0)
                        canvas.drawRect(16f, 0f, 32f, 64f, paint)
                        paint.color = Color.argb(180, 150, 0, 0)
                        canvas.drawRect(32f, 0f, 48f, 64f, paint)
                        paint.color = Color.argb(255, 150, 0, 0)
                        canvas.drawRect(48f, 0f, 64f, 64f, paint)
                    }
                },
                expectedMonochrome = true,
            ),
            TestCase(
                testName = "Tiny 8x8 Solid Opaque -> False (Enforces min 1% transparency ratio)",
                bitmapBuilder = {
                    createBitmap(8, 8).apply {
                        eraseColor(Color.RED)
                    }
                },
                expectedMonochrome = false,
            ),
            TestCase(
                testName = "Tiny 8x8 Completely Transparent -> False",
                bitmapBuilder = {
                    createBitmap(8, 8).apply {
                        eraseColor(Color.TRANSPARENT)
                    }
                },
                expectedMonochrome = false,
            ),
        )

        internal fun createMonochromeIconBitmap(color: Int): Bitmap {
            return createBitmap(64, 64).also {
                if (color != Color.TRANSPARENT) {
                    val canvas = Canvas(it)
                    val paint = Paint().apply { this.color = color }
                    canvas.drawRect(12f, 12f, 52f, 52f, paint)
                }
            }
        }
    }
}