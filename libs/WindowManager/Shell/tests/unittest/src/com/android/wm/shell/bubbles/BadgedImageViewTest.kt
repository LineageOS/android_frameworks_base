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

package com.android.wm.shell.bubbles

import android.animation.AnimatorTestRule
import android.graphics.Bitmap
import android.graphics.Color
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.View
import androidx.test.filters.SmallTest
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.IconShape
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.bubbles.model.BubbleIcon
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class BadgedImageViewTest : ShellTestCase() {
    @get:Rule val animatorTestRule = AnimatorTestRule(this)

    private lateinit var badgedImageView: BadgedImageView

    private val positioner = mock<BubblePositioner>()
    private val bubble = mock<Bubble>()

    private lateinit var bubbleBitmap: Bitmap
    private lateinit var badgeBitmap: Bitmap
    private lateinit var badgeInfo: BitmapInfo

    @Before
    fun setUp() {
        whenever(positioner.getBubbleSize()).thenReturn(60)

        bubbleBitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        badgeBitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        badgeInfo = BitmapInfo.of(badgeBitmap, Color.BLUE, IconShape.EMPTY)

        whenever(bubble.getBubbleIcon()).thenReturn(BubbleIcon.Custom(bubbleBitmap))
        whenever(bubble.getAppBadge()).thenReturn(badgeInfo)
        whenever(bubble.showAppBadge()).thenReturn(true)
        whenever(bubble.showDot()).thenReturn(true)
        whenever(bubble.getDotColor()).thenReturn(Color.RED)
        whenever(bubble.getKey()).thenReturn("bubble_key")

        badgedImageView = BadgedImageView(context)
        badgedImageView.initialize(positioner)
    }

    @Test
    fun testInitialState() {
        badgedImageView.setRenderedBubble(bubble)

        // By default, the flyout is visible, so no dot
        assertThat(badgedImageView.getSuppressionFlags())
            .containsExactly(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)

        // Badge should be visible
        assertThat(badgedImageView.findViewById<View>(R.id.app_icon_view).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun testRemoveDotSuppressionFlag() {
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)

        // No flags suppressing, so no dot
        assertThat(badgedImageView.getSuppressionFlags()).isEmpty()
        assertThat(badgedImageView.getDotScale()).isEqualTo(1f)
    }

    @Test
    fun testAddDotSuppressionFlag() {
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)
        assertThat(badgedImageView.getDotScale()).isEqualTo(1f)

        badgedImageView.addDotSuppressionFlag(BadgedImageView.SuppressionFlag.BEHIND_STACK)
        animatorTestRule.advanceTimeBy(250)

        assertThat(badgedImageView.getSuppressionFlags())
            .containsExactly(BadgedImageView.SuppressionFlag.BEHIND_STACK)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)
    }

    @Test
    fun testHideDotAndBadge() {
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)
        assertThat(badgedImageView.getDotScale()).isEqualTo(1f)

        badgedImageView.hideDotAndBadge(/* onLeft= */ true)
        animatorTestRule.advanceTimeBy(250)

        assertThat(badgedImageView.getSuppressionFlags())
            .containsExactly(BadgedImageView.SuppressionFlag.BEHIND_STACK)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)

        assertThat(badgedImageView.findViewById<View>(R.id.app_icon_view).visibility)
            .isEqualTo(View.GONE)
        assertThat(badgedImageView.getDotOnLeft()).isTrue()
    }

    @Test
    fun testShowDotAndBadge() {
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.hideDotAndBadge(/* onLeft= */ true)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)
        assertThat(badgedImageView.getDotOnLeft()).isTrue()

        badgedImageView.showDotAndBadge(/* onLeft= */ false)
        assertThat(badgedImageView.getSuppressionFlags()).isEmpty()

        // First animation moves the dot
        animatorTestRule.advanceTimeBy(250)
        assertThat(badgedImageView.getDotOnLeft()).isFalse()
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)

        // Second animation fades it in
        animatorTestRule.advanceTimeBy(250)

        assertThat(badgedImageView.getDotScale()).isEqualTo(1f)
        assertThat(badgedImageView.findViewById<View>(R.id.app_icon_view).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun testSetDotBadgeOnLeft() {
        badgedImageView.setRenderedBubble(bubble)

        badgedImageView.setDotBadgeOnLeft(true)
        assertThat(badgedImageView.getDotOnLeft()).isTrue()

        badgedImageView.setDotBadgeOnLeft(false)
        assertThat(badgedImageView.getDotOnLeft()).isFalse()
    }

    @Test
    fun testAnimateDotScale_noRestartIfAnimatingToSame() {
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)

        badgedImageView.animateDotScale(0f, null)
        animatorTestRule.advanceTimeBy(100)
        val midScale = badgedImageView.getDotScale()
        assertThat(midScale).isLessThan(1f)
        assertThat(midScale).isGreaterThan(0f)

        // Request same value
        badgedImageView.animateDotScale(0f, null)

        // Verify animation continues
        assertThat(badgedImageView.getDotScale()).isEqualTo(midScale)
        animatorTestRule.advanceTimeBy(100)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)
    }

    @Test
    fun testAnimateDotScale_restartsIfTargetChangesDuringAnimation() {
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)

        badgedImageView.animateDotScale(0f, null)
        animatorTestRule.advanceTimeBy(100)

        badgedImageView.animateDotScale(1.0f, null)

        // Verify finishes at recent value
        animatorTestRule.advanceTimeBy(200)
        assertThat(badgedImageView.getDotScale()).isEqualTo(1.0f)
    }

    @Test
    fun testUpdateDotVisibility_cancelsAnimation() {
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)
        badgedImageView.animateDotScale(0f, null)

        badgedImageView.animateDotScale(1f, null)
        animatorTestRule.advanceTimeBy(100)

        whenever(bubble.showDot()).thenReturn(false)
        badgedImageView.updateDotVisibility(/* animate= */ false)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)

        // Verify no animation changed it
        animatorTestRule.advanceTimeBy(200)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)
    }

    @Test
    fun testUpdateDotVisibility_shouldShowDot() {
        whenever(bubble.showDot()).thenReturn(false)
        badgedImageView.setRenderedBubble(bubble)
        badgedImageView.removeDotSuppressionFlag(BadgedImageView.SuppressionFlag.FLYOUT_VISIBLE)

        badgedImageView.updateDotVisibility(/* animate= */ false)
        assertThat(badgedImageView.getDotScale()).isEqualTo(0f)

        whenever(bubble.showDot()).thenReturn(true)
        badgedImageView.updateDotVisibility(/* animate= */ false)
        assertThat(badgedImageView.getDotScale()).isEqualTo(1f)
    }
}
