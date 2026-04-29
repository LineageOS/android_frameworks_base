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

package com.android.systemui.headline.ui.composable

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.ui.compose.windowinsets.CutoutLocation
import com.android.systemui.common.ui.compose.windowinsets.DisplayCutout
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class AlignWithCutoutTest : SysuiTestCase() {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun headline_alignsWithCenteredCutout_horizontally() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 300,
                bottom = 50,
                location = CutoutLocation.CENTER,
            )

        val density = setContentAndGetDensity(mockCutout)

        val bounds = composeTestRule.onNodeWithTag(TARGET_TAG).getUnclippedBoundsInRoot()
        val centerX = (bounds.left + bounds.right) / 2

        val cutoutCenterX = (mockCutout.left + mockCutout.right) / 2f
        val expectedCenterXInDp = (cutoutCenterX / density).dp

        assertThat(centerX.value).isWithin(DP_TOLERANCE).of(expectedCenterXInDp.value)
    }

    @Test
    fun headline_alignsWithCenteredCutout_horizontally_rtl() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 300,
                bottom = 50,
                location = CutoutLocation.CENTER,
            )

        val density = setContentAndGetDensity(mockCutout, LayoutDirection.Rtl)

        val bounds = composeTestRule.onNodeWithTag(TARGET_TAG).getUnclippedBoundsInRoot()
        val centerX = (bounds.left + bounds.right) / 2

        val cutoutCenterX = (mockCutout.left + mockCutout.right) / 2f
        val expectedCenterXInDp = (cutoutCenterX / density).dp

        assertThat(centerX.value).isWithin(DP_TOLERANCE).of(expectedCenterXInDp.value)
    }

    @Test
    fun headline_alignsWithCenteredCutout_vertically() {
        val mockCutout =
            DisplayCutout(
                left = 400,
                top = 20,
                right = 600,
                bottom = 80,
                location = CutoutLocation.CENTER,
            )

        val density = setContentAndGetDensity(mockCutout)

        val bounds = composeTestRule.onNodeWithTag(TARGET_TAG).getUnclippedBoundsInRoot()
        val centerY = (bounds.top + bounds.bottom) / 2

        val cutoutCenterY = (mockCutout.top + mockCutout.bottom) / 2f
        val expectedCenterYInDp = (cutoutCenterY / density).dp

        assertThat(centerY.value).isWithin(DP_TOLERANCE).of(expectedCenterYInDp.value)
    }

    @Test
    fun headline_centersInParent_whenCutoutIsNotCentered() {
        val mockCutout =
            DisplayCutout(
                left = 0,
                top = 0,
                right = 100,
                bottom = 50,
                location = CutoutLocation.LEFT,
            )

        setContentAndGetDensity(mockCutout)

        val parentBounds = composeTestRule.onNodeWithTag(PARENT_TAG).getUnclippedBoundsInRoot()
        val bounds = composeTestRule.onNodeWithTag(TARGET_TAG).getUnclippedBoundsInRoot()

        val expectedCenterX = (parentBounds.left + parentBounds.right) / 2
        val expectedCenterY = (parentBounds.top + parentBounds.bottom) / 2

        val centerX = (bounds.left + bounds.right) / 2
        val centerY = (bounds.top + bounds.bottom) / 2

        assertThat(centerX.value).isWithin(DP_TOLERANCE).of(expectedCenterX.value)
        assertThat(centerY.value).isWithin(DP_TOLERANCE).of(expectedCenterY.value)
    }

    @Test
    fun headline_alignsWithCenteredCutout_usingPathBounds() {
        val top = 20f
        val bottom = 80f
        val mockPath = mock(android.graphics.Path::class.java)
        whenever(mockPath.computeBounds(any(), any())).thenAnswer { invocation ->
            val rect = invocation.arguments[0] as android.graphics.RectF
            rect.set(400f, top, 600f, bottom)
            null
        }

        val mockViewCutout = mock(android.view.DisplayCutout::class.java)
        whenever(mockViewCutout.cutoutPath).thenReturn(mockPath)

        val mockCutout =
            DisplayCutout(
                left = 0,
                top = 0,
                right = 0,
                bottom = 0,
                location = CutoutLocation.CENTER,
                viewDisplayCutoutKeyguardStatusBarView = mockViewCutout,
            )

        val density = setContentAndGetDensity(mockCutout)

        val bounds = composeTestRule.onNodeWithTag(TARGET_TAG).getUnclippedBoundsInRoot()
        val centerY = (bounds.top + bounds.bottom) / 2

        val expectedCenterYInDp = ((top + bottom) / 2 / density).dp

        assertThat(centerY.value).isWithin(DP_TOLERANCE).of(expectedCenterYInDp.value)
    }

    private fun setContentAndGetDensity(
        mockCutout: DisplayCutout,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): Float {
        var density = 1f
        composeTestRule.setContent {
            density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides layoutDirection,
            ) {
                Box(Modifier.fillMaxSize().testTag(PARENT_TAG)) {
                    Box(Modifier.alignWithCutout({ mockCutout })) {
                        Box(Modifier.size(50.dp).testTag(TARGET_TAG))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        return density
    }

    private companion object {
        const val TARGET_TAG = "Target"
        const val PARENT_TAG = "Parent"
        const val DP_TOLERANCE = .5f
    }
}
