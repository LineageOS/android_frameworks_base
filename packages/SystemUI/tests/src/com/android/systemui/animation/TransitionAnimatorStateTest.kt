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

package com.android.systemui.animation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class TransitionAnimatorStateTest : SysuiTestCase() {
    @Test
    fun createState_withValidValues() {
        val underTest =
            TransitionAnimator.State(
                left = 20,
                top = 30,
                right = 180,
                bottom = 150,
                topCornerRadius = 40f,
                bottomCornerRadius = 60f,
            )

        assertEquals(20, underTest.left)
        assertEquals(30, underTest.top)
        assertEquals(180, underTest.right)
        assertEquals(150, underTest.bottom)
        assertEquals(160, underTest.width)
        assertEquals(120, underTest.height)
        assertEquals(100f, underTest.centerX)
        assertEquals(90f, underTest.centerY)
        assertEquals(40f, underTest.topCornerRadius)
        assertEquals(60f, underTest.bottomCornerRadius)
        assertTrue(underTest.visible)
    }

    @Test
    fun createState_withZeroWidth() {
        val underTest = TransitionAnimator.State(left = 20, top = 30, right = 20, bottom = 150)

        assertEquals(0, underTest.width)
        assertEquals(20f, underTest.centerX)
    }

    @Test
    fun createState_withNegativeWidth() {
        val underTest = TransitionAnimator.State(left = 20, top = 30, right = 10, bottom = 150)

        assertEquals(-10, underTest.width)
        assertEquals(15f, underTest.centerX)
    }

    @Test
    fun createState_withZeroHeight() {
        val underTest = TransitionAnimator.State(left = 20, top = 30, right = 180, bottom = 30)

        assertEquals(0, underTest.height)
        assertEquals(30f, underTest.centerY)
    }

    @Test
    fun createState_withNegativeHeight() {
        val underTest = TransitionAnimator.State(left = 20, top = 30, right = 180, bottom = 10)

        assertEquals(-20, underTest.height)
        assertEquals(20f, underTest.centerY)
    }

    @Test
    fun createState_withNegativeRadii() {
        val underTest = TransitionAnimator.State(topCornerRadius = -10f, bottomCornerRadius = -20f)

        assertEquals(0f, underTest.topCornerRadius)
        assertEquals(0f, underTest.bottomCornerRadius)
    }

    @Test
    fun updateState_withValidValues() {
        val underTest =
            TransitionAnimator.State(
                left = 20,
                top = 30,
                right = 180,
                bottom = 150,
                topCornerRadius = 40f,
                bottomCornerRadius = 60f,
            )

        underTest.left = 40
        underTest.right = 100
        assertEquals(40, underTest.left)
        assertEquals(100, underTest.right)
        assertEquals(60, underTest.width)
        assertEquals(70f, underTest.centerX)

        underTest.top = 50
        underTest.bottom = 80
        assertEquals(50, underTest.top)
        assertEquals(20, underTest.topChange)
        assertEquals(80, underTest.bottom)
        assertEquals(30, underTest.height)
        assertEquals(65f, underTest.centerY)

        underTest.topCornerRadius = 10f
        underTest.bottomCornerRadius = 5f
        assertEquals(10f, underTest.topCornerRadius)
        assertEquals(5f, underTest.bottomCornerRadius)

        underTest.visible = false
        assertFalse(underTest.visible)
    }

    @Test
    fun updateState_withZeroDimensions() {
        val underTest =
            TransitionAnimator.State(
                left = 20,
                top = 30,
                right = 180,
                bottom = 150,
                topCornerRadius = 40f,
                bottomCornerRadius = 60f,
            )

        underTest.left = 50
        underTest.right = 50
        assertEquals(50, underTest.left)
        assertEquals(50, underTest.right)
        assertEquals(0, underTest.width)
        assertEquals(50f, underTest.centerX)

        underTest.top = 10
        underTest.bottom = 10
        assertEquals(10, underTest.top)
        assertEquals(-20, underTest.topChange)
        assertEquals(10, underTest.bottom)
        assertEquals(0, underTest.height)
        assertEquals(10f, underTest.centerY)

        underTest.topCornerRadius = 0f
        underTest.bottomCornerRadius = 0f
        assertEquals(0f, underTest.topCornerRadius)
        assertEquals(0f, underTest.bottomCornerRadius)
    }

    @Test
    fun updateState_withNegativeDimensions() {
        val underTest =
            TransitionAnimator.State(
                left = 20,
                top = 30,
                right = 180,
                bottom = 150,
                topCornerRadius = 40f,
                bottomCornerRadius = 60f,
            )

        underTest.right = 10
        assertEquals(20, underTest.left)
        assertEquals(10, underTest.right)
        assertEquals(-10, underTest.width)
        assertEquals(15f, underTest.centerX)

        underTest.bottom = 20
        assertEquals(30, underTest.top)
        assertEquals(0, underTest.topChange)
        assertEquals(20, underTest.bottom)
        assertEquals(-10, underTest.height)
        assertEquals(25f, underTest.centerY)

        underTest.topCornerRadius = -10f
        underTest.bottomCornerRadius = -4f
        assertEquals(0f, underTest.topCornerRadius)
        assertEquals(0f, underTest.bottomCornerRadius)
    }
}
