/*
 * Copyright (C) 2023 The Android Open Source Project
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

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.res.Resources
import android.graphics.Insets
import android.graphics.PointF
import android.graphics.Rect
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.Flags.FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS
import com.android.wm.shell.R
import com.android.wm.shell.bubbles.BubblePositioner.LARGE_SCREEN_ASPECT_RATIO
import com.android.wm.shell.bubbles.BubblePositioner.LARGE_SCREEN_LANDSCAPE_HEIGHT_RATIO
import com.android.wm.shell.bubbles.BubblePositioner.MAX_HEIGHT
import com.android.wm.shell.shared.bubbles.BubbleBarLocation
import com.android.wm.shell.shared.bubbles.DeviceConfig
import com.android.wm.shell.shared.bubbles.FakeBubbleFeatureConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests operations and the resulting state managed by [BubblePositioner]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class BubblePositionerTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private lateinit var positioner: BubblePositioner
    private val bubbleFeatureConfig = FakeBubbleFeatureConfig()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resources: Resources
        get() = context.resources

    private val expandedViewPadding: Int
        get() = resources.getDimensionPixelSize(R.dimen.bubble_expanded_view_padding)

    private val defaultDeviceConfig =
        DeviceConfig(
            windowBounds = Rect(0, 0, 1000, 2000),
            isLargeScreen = false,
            isSmallTablet = false,
            isLandscape = false,
            isRtl = false,
            insets = Insets.of(0, 0, 0, 0),
        )

    @Before
    fun setUp() {
        ProtoLog.REQUIRE_PROTOLOGTOOL = false
        val windowManager = context.getSystemService(WindowManager::class.java)
        positioner = BubblePositioner(context, windowManager, bubbleFeatureConfig)
    }

    @Test
    fun testUpdate() {
        val insets = Insets.of(10, 20, 5, 15)
        val screenBounds = Rect(0, 0, 1000, 1200)
        val availableRect = Rect(screenBounds)
        availableRect.inset(insets)
        positioner.update(defaultDeviceConfig.copy(insets = insets, windowBounds = screenBounds))
        assertThat(positioner.availableRect).isEqualTo(availableRect)
        assertThat(positioner.isLandscape).isFalse()
        assertThat(positioner.isLargeScreen).isFalse()
        assertThat(positioner.insets).isEqualTo(insets)
    }

    @Test
    fun testShowBubblesVertically_phonePortrait() {
        positioner.update(defaultDeviceConfig)
        assertThat(positioner.showBubblesVertically()).isFalse()
    }

    @Test
    fun testShowBubblesVertically_phoneLandscape() {
        positioner.update(defaultDeviceConfig.copy(isLandscape = true))
        assertThat(positioner.isLandscape).isTrue()
        assertThat(positioner.showBubblesVertically()).isTrue()
    }

    @Test
    fun testShowBubblesVertically_tablet() {
        positioner.update(defaultDeviceConfig.copy(isLargeScreen = true))
        assertThat(positioner.showBubblesVertically()).isTrue()
    }

    /** If a resting position hasn't been set, calling it will return the default position. */
    @Test
    fun testGetRestingPosition_returnsDefaultPosition() {
        positioner.update(defaultDeviceConfig)
        val restingPosition = positioner.getRestingPosition()
        val defaultPosition = positioner.defaultStartPosition
        assertThat(restingPosition).isEqualTo(defaultPosition)
    }

    /** If a resting position has been set, it'll return that instead of the default position. */
    @Test
    fun testGetRestingPosition_returnsRestingPosition() {
        positioner.update(defaultDeviceConfig)
        val restingPosition = PointF(100f, 100f)
        positioner.restingPosition = restingPosition
        assertThat(positioner.getRestingPosition()).isEqualTo(restingPosition)
    }

    /** Test that the default resting position on phone is in upper left. */
    @Test
    fun testGetRestingPosition_bubble_onPhone() {
        positioner.update(defaultDeviceConfig)
        val allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        val restingPosition = positioner.getRestingPosition()
        assertThat(restingPosition.x).isEqualTo(allowableStackRegion.left)
        assertThat(restingPosition.y).isEqualTo(defaultYPosition)
    }

    @Test
    fun testGetRestingPosition_bubble_onPhone_RTL() {
        positioner.update(defaultDeviceConfig.copy(isRtl = true))
        val allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        val restingPosition = positioner.getRestingPosition()
        assertThat(restingPosition.x).isEqualTo(allowableStackRegion.right)
        assertThat(restingPosition.y).isEqualTo(defaultYPosition)
    }

    /** Test that the default resting position on tablet is middle left. */
    @Test
    fun testGetRestingPosition_chatBubble_onTablet() {
        positioner.update(defaultDeviceConfig.copy(isLargeScreen = true))
        val allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        val restingPosition = positioner.getRestingPosition()
        assertThat(restingPosition.x).isEqualTo(allowableStackRegion.left)
        assertThat(restingPosition.y).isEqualTo(defaultYPosition)
    }

    @Test
    fun testGetRestingPosition_chatBubble_onTablet_RTL() {
        positioner.update(defaultDeviceConfig.copy(isLargeScreen = true, isRtl = true))
        val allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        val restingPosition = positioner.getRestingPosition()
        assertThat(restingPosition.x).isEqualTo(allowableStackRegion.right)
        assertThat(restingPosition.y).isEqualTo(defaultYPosition)
    }

    /** Test that the default resting position on tablet is middle right. */
    @Test
    fun testGetDefaultPosition_noteBubble_onTablet() {
        positioner.update(defaultDeviceConfig.copy(isLargeScreen = true))
        val allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        val startPosition = positioner.getDefaultStartPosition(true /* isNoteBubble */)
        assertThat(startPosition.x).isEqualTo(allowableStackRegion.right)
        assertThat(startPosition.y).isEqualTo(defaultYPosition)
    }

    @Test
    fun testGetRestingPosition_noteBubble_onTablet_RTL() {
        positioner.update(defaultDeviceConfig.copy(isLargeScreen = true, isRtl = true))
        val allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        val startPosition = positioner.getDefaultStartPosition(true /* isNoteBubble */)
        assertThat(startPosition.x).isEqualTo(allowableStackRegion.left)
        assertThat(startPosition.y).isEqualTo(defaultYPosition)
    }

    @Test
    fun testGetRestingPosition_afterBoundsChange() {
        positioner.update(
            defaultDeviceConfig.copy(isLargeScreen = true, windowBounds = Rect(0, 0, 2000, 1600))
        )

        // Set the resting position to the right side
        var allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        val restingPosition = PointF(allowableStackRegion.right, allowableStackRegion.centerY())
        positioner.restingPosition = restingPosition

        // Now make the device smaller
        positioner.update(
            defaultDeviceConfig.copy(isLargeScreen = false, windowBounds = Rect(0, 0, 1000, 1600))
        )

        // Check the resting position is on the correct side
        allowableStackRegion = positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
        assertThat(positioner.restingPosition.x).isEqualTo(allowableStackRegion.right)
    }

    @Test
    fun testHasUserModifiedDefaultPosition_false() {
        positioner.update(defaultDeviceConfig.copy(isLargeScreen = true, isRtl = true))
        assertThat(positioner.hasUserModifiedDefaultPosition()).isFalse()
        positioner.restingPosition = positioner.defaultStartPosition
        assertThat(positioner.hasUserModifiedDefaultPosition()).isFalse()
    }

    @Test
    fun testHasUserModifiedDefaultPosition_true() {
        positioner.update(defaultDeviceConfig.copy(isLargeScreen = true, isRtl = true))
        assertThat(positioner.hasUserModifiedDefaultPosition()).isFalse()
        positioner.restingPosition = PointF(0f, 100f)
        assertThat(positioner.hasUserModifiedDefaultPosition()).isTrue()
    }

    @Test
    @DisableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_portraitFoldable() {
        val screenWidth = dpToPx(600f)
        val screenHeight = dpToPx(800f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = false,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)

        verifyBubbleBarExpandedWidthAndHeight_maxHeightDisabled(
            deviceConfig,
            screenWidth,
            bubbleBarHeight,
        )
    }

    @Test
    @DisableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_landscapeFoldable() {
        val screenWidth = dpToPx(800f)
        val screenHeight = dpToPx(600f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)

        verifyBubbleBarExpandedWidthAndHeight_maxHeightDisabled(
            deviceConfig,
            screenHeight,
            bubbleBarHeight,
        )
    }

    @Test
    @DisableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_portraitLargeScreen() {
        val screenWidth = dpToPx(1800f)
        val screenHeight = dpToPx(2600f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = false,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)

        verifyBubbleBarExpandedWidthAndHeight_maxHeightDisabled(
            deviceConfig,
            screenWidth,
            bubbleBarHeight,
        )
    }

    @Test
    @DisableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_landscapeLargeScreen() {
        val screenWidth = dpToPx(2600f)
        val screenHeight = dpToPx(1800f)
        val bubbleBarHeight = 100
        val topInset = 20
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                isLargeScreen = true,
                insets = Insets.of(10, topInset, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)

        verifyBubbleBarExpandedWidthAndHeight_maxHeightDisabled(
            deviceConfig,
            screenHeight,
            bubbleBarHeight,
        )
    }

    @Test
    @DisableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_screenWidthTooSmall_handheld() {
        val screenWidth = 300
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                // portrait orientation
                isLandscape = false,
                isLargeScreen = false,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, 2600),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)

        val spaceBetweenTopInsetAndBubbleBarInLandscape = 180
        val expectedHeight = spaceBetweenTopInsetAndBubbleBarInLandscape - 2 * expandedViewPadding
        val expectedWidth = screenWidth - 15 /* horizontal insets */ - 2 * expandedViewPadding
        assertThat(positioner.getExpandedViewWidthForBubbleBar(false)).isEqualTo(expectedWidth)
        assertThat(positioner.getExpandedViewHeightForBubbleBar(false)).isEqualTo(expectedHeight)
    }

    @Test
    @EnableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_maxHeightEnabled_largeScreen() {
        // Setup landscape width to be well above the threshold, and height large enough for regular
        // scenario
        val screenWidth = dpToPx(1600f)
        val screenHeight = dpToPx(1000f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)
        verifyBubbleBarExpandedView_maxHeightEnabled_largeScreenScenario(screenHeight)
    }

    @Test
    @EnableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_maxHeightEnabled_largeTablet_minWidth_landscape() {
        val screenWidth = dpToPx(1280f)
        val screenHeight = dpToPx(800f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)
        verifyBubbleBarExpandedView_maxHeightEnabled_minWidthScenario(screenHeight)
    }

    @Test
    @EnableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_maxHeightEnabled_largeTablet_minWidth_portrait() {
        val screenWidth = dpToPx(800f)
        val screenHeight = dpToPx(1280f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = false,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)
        verifyBubbleBarExpandedView_maxHeightEnabled_minWidthScenario(screenWidth)
    }

    @Test
    @EnableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_maxHeightEnabled_largeScreen_heightFallback() {
        // Setup width above threshold, but height is very small (600px)
        val screenWidth = dpToPx(1280f)
        val screenHeight = dpToPx(600f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                isLargeScreen = true,
                // Large vertical insets to force height fallback
                insets = Insets.of(10, dpToPx(100f), 5, dpToPx(150f)),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)
        verifyBubbleBarExpandedView_maxHeightEnabled_heightFallbackScenario(
            deviceConfig,
            screenHeight,
            bubbleBarHeight,
        )
    }

    @Test
    @EnableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_maxHeightEnabled_largeScreen_widthFallback() {
        val screenWidth = dpToPx(1280f)
        val screenHeight = dpToPx(1000f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                isLargeScreen = true,
                // Large horizontal insets to force width fallback
                insets = Insets.of(dpToPx(450f), 20, dpToPx(450f), 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)
        verifyBubbleBarExpandedView_maxHeightEnabled_widthFallbackScenario(
            deviceConfig,
            screenHeight,
        )
    }

    @Test
    @EnableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_maxHeightEnabled_underThreshold_landscape() {
        // Setup landscape width to be just below the threshold
        val screenWidth = dpToPx(860f)
        val screenHeight = dpToPx(620f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)
        verifyBubbleBarExpandedView_maxHeightEnabled_underThreshold(
            deviceConfig,
            screenHeight,
            bubbleBarHeight,
        )
    }

    @Test
    @EnableFlags(FLAG_SET_MAX_HEIGHT_FOR_BUBBLES_ON_LARGE_SCREENS)
    fun testBubbleBarExpandedViewHeightAndWidth_maxHeightEnabled_underThreshold_portrait() {
        // Setup portrait height to be just below the threshold
        val screenWidth = dpToPx(760f)
        val screenHeight = dpToPx(860f)
        val bubbleBarHeight = 100
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = false,
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, screenWidth, screenHeight),
            )
        setupPositioner(deviceConfig, bubbleBarHeight)
        verifyBubbleBarExpandedView_maxHeightEnabled_underThreshold(
            deviceConfig,
            screenWidth,
            bubbleBarHeight,
        )
    }

    @Test
    fun testGetExpandedViewHeight_max() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)
        val intent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
        val bubble = Bubble.createAppBubble(intent, UserHandle(1), null)

        assertThat(positioner.getExpandedViewHeight(bubble)).isEqualTo(MAX_HEIGHT)
    }

    @Test
    fun testGetExpandedViewHeight_customHeight_valid() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)
        val minHeight =
            context.resources.getDimensionPixelSize(R.dimen.bubble_expanded_default_height)
        val bubble =
            Bubble(
                "key",
                ShortcutInfo.Builder(context, "id").build(),
                minHeight + 100 /* desiredHeight */,
                0 /* desiredHeightResId */,
                "title",
                0 /* taskId */,
                null /* locus */,
                true, /* isDismissable */
            ) {}

        // Ensure the height is the same as the desired value
        assertThat(positioner.getExpandedViewHeight(bubble))
            .isEqualTo(bubble.getDesiredHeight(context))
    }

    @Test
    fun testGetExpandedViewHeight_customHeight_tooSmall() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val bubble =
            Bubble(
                "key",
                ShortcutInfo.Builder(context, "id").build(),
                10 /* desiredHeight */,
                0 /* desiredHeightResId */,
                "title",
                0 /* taskId */,
                null /* locus */,
                true, /* isDismissable */
            ) {}

        val minHeight =
            context.resources.getDimensionPixelSize(R.dimen.bubble_expanded_default_height)
        assertThat(positioner.getExpandedViewHeight(bubble)).isEqualTo(minHeight)
    }

    @Test
    fun testGetMaxExpandedViewHeight_onLargeTablet() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val manageButtonHeight =
            context.resources.getDimensionPixelSize(R.dimen.bubble_manage_button_height)
        val pointerWidth = context.resources.getDimensionPixelSize(R.dimen.bubble_pointer_width)
        val expandedViewPadding =
            context.resources.getDimensionPixelSize(R.dimen.bubble_expanded_view_padding)
        val expectedHeight =
            1800 - 2 * 20 - manageButtonHeight - pointerWidth - expandedViewPadding * 2
        assertThat(positioner.getMaxExpandedViewHeight(false /* isOverflow */))
            .isEqualTo(expectedHeight)
    }

    @Test
    fun testAreBubblesBottomAligned_largeScreen_true() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        assertThat(positioner.areBubblesBottomAligned()).isTrue()
    }

    @Test
    fun testAreBubblesBottomAligned_largeScreen_landscape_false() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                isLandscape = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        assertThat(positioner.areBubblesBottomAligned()).isFalse()
    }

    @Test
    fun testAreBubblesBottomAligned_smallTablet_false() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                isSmallTablet = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        assertThat(positioner.areBubblesBottomAligned()).isFalse()
    }

    @Test
    fun testAreBubblesBottomAligned_phone_false() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        assertThat(positioner.areBubblesBottomAligned()).isFalse()
    }

    @Test
    fun testExpandedViewY_phoneLandscape() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLandscape = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val intent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
        val bubble = Bubble.createAppBubble(intent, UserHandle(1), null)

        // This bubble will have max height so it'll always be top aligned
        assertThat(positioner.getExpandedViewY(bubble, 0f /* bubblePosition */))
            .isEqualTo(positioner.getExpandedViewYTopAligned())
    }

    @Test
    fun testExpandedViewY_phonePortrait() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val intent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
        val bubble = Bubble.createAppBubble(intent, UserHandle(1), null)

        // Always top aligned in phone portrait
        assertThat(positioner.getExpandedViewY(bubble, 0f /* bubblePosition */))
            .isEqualTo(positioner.getExpandedViewYTopAligned())
    }

    @Test
    fun testExpandedViewY_smallTabletLandscape() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isSmallTablet = true,
                isLandscape = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val intent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
        val bubble = Bubble.createAppBubble(intent, UserHandle(1), null)

        // This bubble will have max height which is always top aligned on small tablets
        assertThat(positioner.getExpandedViewY(bubble, 0f /* bubblePosition */))
            .isEqualTo(positioner.getExpandedViewYTopAligned())
    }

    @Test
    fun testExpandedViewY_smallTabletPortrait() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isSmallTablet = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val intent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
        val bubble = Bubble.createAppBubble(intent, UserHandle(1), null)

        // This bubble will have max height which is always top aligned on small tablets
        assertThat(positioner.getExpandedViewY(bubble, 0f /* bubblePosition */))
            .isEqualTo(positioner.getExpandedViewYTopAligned())
    }

    @Test
    fun testExpandedViewY_largeScreenLandscape() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                isLandscape = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val intent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
        val bubble = Bubble.createAppBubble(intent, UserHandle(1), null)

        // This bubble will have max height which is always top aligned on landscape, large tablet
        assertThat(positioner.getExpandedViewY(bubble, 0f /* bubblePosition */))
            .isEqualTo(positioner.getExpandedViewYTopAligned())
    }

    @Test
    fun testExpandedViewY_largeScreenPortrait() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val intent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
        val bubble = Bubble.createAppBubble(intent, UserHandle(1), null)

        val manageButtonHeight =
            context.resources.getDimensionPixelSize(R.dimen.bubble_manage_button_height)
        val manageButtonPlusMargin =
            manageButtonHeight +
                2 * context.resources.getDimensionPixelSize(R.dimen.bubble_manage_button_margin)
        val pointerWidth = context.resources.getDimensionPixelSize(R.dimen.bubble_pointer_width)

        val expectedExpandedViewY =
            positioner.availableRect.bottom -
                manageButtonPlusMargin -
                positioner.getExpandedViewHeightForLargeScreen() -
                pointerWidth

        // Bubbles are bottom aligned on portrait, large tablet
        assertThat(positioner.getExpandedViewY(bubble, 0f /* bubblePosition */))
            .isEqualTo(expectedExpandedViewY)
    }

    @Test
    fun testGetTaskViewContentWidth_onLeft() {
        positioner.update(defaultDeviceConfig.copy(insets = Insets.of(100, 0, 200, 0)))
        val taskViewWidth = positioner.getTaskViewContentWidth(true /* onLeft */)
        val paddings =
            positioner.getExpandedViewContainerPadding(true /* onLeft */, false /* isOverflow */)
        assertThat(taskViewWidth)
            .isEqualTo(positioner.screenRect.width() - paddings[0] - paddings[2])
    }

    @Test
    fun testGetTaskViewContentWidth_onRight() {
        positioner.update(defaultDeviceConfig.copy(insets = Insets.of(100, 0, 200, 0)))
        val taskViewWidth = positioner.getTaskViewContentWidth(false /* onLeft */)
        val paddings =
            positioner.getExpandedViewContainerPadding(false /* onLeft */, false /* isOverflow */)
        assertThat(taskViewWidth)
            .isEqualTo(positioner.screenRect.width() - paddings[0] - paddings[2])
    }

    @Test
    fun testIsBubbleBarOnLeft_defaultsToRight() {
        positioner.bubbleBarLocation = BubbleBarLocation.DEFAULT
        assertThat(positioner.isBubbleBarOnLeft).isFalse()

        // Check that left and right return expected position
        positioner.bubbleBarLocation = BubbleBarLocation.LEFT
        assertThat(positioner.isBubbleBarOnLeft).isTrue()
        positioner.bubbleBarLocation = BubbleBarLocation.RIGHT
        assertThat(positioner.isBubbleBarOnLeft).isFalse()
    }

    @Test
    fun testIsBubbleBarOnLeft_rtlEnabled_defaultsToLeft() {
        positioner.update(defaultDeviceConfig.copy(isRtl = true))

        positioner.bubbleBarLocation = BubbleBarLocation.DEFAULT
        assertThat(positioner.isBubbleBarOnLeft).isTrue()

        // Check that left and right return expected position
        positioner.bubbleBarLocation = BubbleBarLocation.LEFT
        assertThat(positioner.isBubbleBarOnLeft).isTrue()
        positioner.bubbleBarLocation = BubbleBarLocation.RIGHT
        assertThat(positioner.isBubbleBarOnLeft).isFalse()
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_onLeft() {
        verifyGetBubbleBarExpandedViewBounds(onLeft = true, isOverflow = false)
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_onRight() {
        verifyGetBubbleBarExpandedViewBounds(onLeft = false, isOverflow = false)
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_isOverflow_onLeft() {
        verifyGetBubbleBarExpandedViewBounds(onLeft = true, isOverflow = true)
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_isOverflow_onRight() {
        verifyGetBubbleBarExpandedViewBounds(onLeft = false, isOverflow = true)
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_onLeft_focusOutlineEnabled() {
        bubbleFeatureConfig.isFocusOutlineEnabled = true
        verifyGetBubbleBarExpandedViewBounds(onLeft = true, isOverflow = false)
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_onRight_focusOutlineEnabled() {
        bubbleFeatureConfig.isFocusOutlineEnabled = true
        verifyGetBubbleBarExpandedViewBounds(onLeft = false, isOverflow = false)
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_isOverflow_onLeft_focusOutlineEnabled() {
        bubbleFeatureConfig.isFocusOutlineEnabled = true
        verifyGetBubbleBarExpandedViewBounds(onLeft = true, isOverflow = true)
    }

    @Test
    fun testGetBubbleBarExpandedViewBounds_isOverflow_onRight_focusOutlineEnabled() {
        bubbleFeatureConfig.isFocusOutlineEnabled = true
        verifyGetBubbleBarExpandedViewBounds(onLeft = false, isOverflow = true)
    }

    @Test
    fun testGetTaskViewRestBounds_phone() {
        val deviceConfig =
            defaultDeviceConfig.copy(
                insets = Insets.of(10, 20, 5, 15),
                windowBounds = Rect(0, 0, 1800, 2600),
            )
        positioner.update(deviceConfig)

        val padding = context.resources.getDimensionPixelSize(R.dimen.bubble_expanded_view_padding)
        val top = positioner.expandedViewYTopAligned
        val left = positioner.insets.left + padding
        val right = positioner.screenRect.right - positioner.insets.right - padding
        val bottom = top + positioner.getMaxExpandedViewHeight(false)

        val rect = Rect()
        positioner.getTaskViewRestBounds(rect)
        assertThat(rect).isEqualTo(Rect(left, top, right, bottom))
    }

    @Test
    fun getExpandedViewContainerPadding_largeScreen_fitsMaxViewWidth() {
        val expandedViewWidth =
            context.resources.getDimensionPixelSize(R.dimen.bubble_expanded_view_largescreen_width)
        // set the screen size so that it is wide enough to fit the maximum width size
        val screenWidth = expandedViewWidth * 2
        positioner.update(
            defaultDeviceConfig.copy(
                windowBounds = Rect(0, 0, screenWidth, 2000),
                isLargeScreen = true,
                isLandscape = false,
            )
        )
        val paddings =
            positioner.getExpandedViewContainerPadding(/* onLeft= */ true, /* isOverflow= */ false)

        val padding =
            context.resources.getDimensionPixelSize(
                R.dimen.bubble_expanded_view_largescreen_landscape_padding
            )
        val right = screenWidth - expandedViewWidth - padding
        assertThat(paddings).isEqualTo(intArrayOf(padding - positioner.pointerSize, 0, right, 0))
    }

    @Test
    fun getExpandedViewContainerPadding_largeScreen_doesNotFitMaxViewWidth() {
        positioner.update(
            defaultDeviceConfig.copy(
                windowBounds = Rect(0, 0, 600, 2000),
                isLargeScreen = true,
                isLandscape = false,
            )
        )
        val paddings =
            positioner.getExpandedViewContainerPadding(/* onLeft= */ true, /* isOverflow= */ false)

        val padding =
            context.resources.getDimensionPixelSize(
                R.dimen.bubble_expanded_view_largescreen_landscape_padding
            )
        // the screen is not wide enough to fit the maximum width size, so the view fills the screen
        // minus left and right padding
        assertThat(paddings).isEqualTo(intArrayOf(padding - positioner.pointerSize, 0, padding, 0))
    }

    @Test
    fun getExpandedViewContainerPadding_smallTablet() {
        val screenWidth = 500
        positioner.update(
            defaultDeviceConfig.copy(
                windowBounds = Rect(0, 0, screenWidth, 2000),
                isLargeScreen = true,
                isSmallTablet = true,
                isLandscape = false,
            )
        )
        val paddings =
            positioner.getExpandedViewContainerPadding(/* onLeft= */ true, /* isOverflow= */ false)

        // for small tablets, the view width is set to be 0.72 * screen width
        val viewWidth = (screenWidth * 0.72).toInt()
        val padding = (screenWidth - viewWidth) / 2
        assertThat(paddings).isEqualTo(intArrayOf(padding - positioner.pointerSize, 0, padding, 0))
    }

    @Test
    fun update_showingAsFloating_shouldNotBePendingBubbleBarTopOnScreen() {
        positioner.isShowingInBubbleBar = false
        positioner.update(defaultDeviceConfig)

        assertThat(positioner.isPendingBubbleBarTopOnScreenUpdate).isFalse()
    }

    @Test
    fun update_showingAsBubbleBar_shouldBePendingBubbleBarTopOnScreen() {
        positioner.isShowingInBubbleBar = true
        positioner.update(defaultDeviceConfig)

        assertThat(positioner.isPendingBubbleBarTopOnScreenUpdate).isTrue()
    }

    @Test
    fun updateBubbleBarTopOnScreen_shouldResetPendingSignal() {
        positioner.isShowingInBubbleBar = true
        positioner.update(defaultDeviceConfig)
        positioner.updateBubbleBarTopOnScreen(200)

        assertThat(positioner.isPendingBubbleBarTopOnScreenUpdate).isFalse()
    }

    @Test
    fun update_showingAsBubbleBar_switchToFloating_shouldNotBePendingBubbleBarTopOnScreen() {
        positioner.isShowingInBubbleBar = true
        positioner.update(defaultDeviceConfig)

        assertThat(positioner.isPendingBubbleBarTopOnScreenUpdate).isTrue()

        positioner.isShowingInBubbleBar = false
        assertThat(positioner.isPendingBubbleBarTopOnScreenUpdate).isFalse()
    }

    @Test
    fun updateInBubbleBar_thenUpdateInFloating_shouldNotBePendingBubbleBarTopOnScreen() {
        positioner.isShowingInBubbleBar = true
        positioner.update(defaultDeviceConfig)

        assertThat(positioner.isPendingBubbleBarTopOnScreenUpdate).isTrue()

        positioner.isShowingInBubbleBar = false
        positioner.update(defaultDeviceConfig)

        assertThat(positioner.isPendingBubbleBarTopOnScreenUpdate).isFalse()
    }

    @Test
    fun largestAvailableRectOffset() {
        positioner.update(defaultDeviceConfig.copy(insets = Insets.of(100, 200, 300, 250)))
        assertThat(positioner.largestAvailableRectOffset).isEqualTo(300)
    }

    @Test
    fun bubbleBarExpandedViewBottomDistance_afterRotation_shouldBeSame() {
        positioner.isShowingInBubbleBar = true
        val tabletLandscape =
            defaultDeviceConfig.copy(
                windowBounds = Rect(0, 0, 2000, 1000),
                isLandscape = true,
                isLargeScreen = true,
            )
        positioner.update(tabletLandscape)
        positioner.updateBubbleBarTopOnScreen(100)

        val bbevBottom = positioner.expandedViewBottomForBubbleBar
        val bottomDistance = positioner.screenRect.bottom - bbevBottom

        val tabletPortrait =
            tabletLandscape.copy(windowBounds = Rect(0, 0, 1000, 2000), isLandscape = false)
        positioner.update(tabletPortrait)
        val bottomDistanceAfterRotation =
            positioner.screenRect.bottom - positioner.expandedViewBottomForBubbleBar

        assertThat(bottomDistanceAfterRotation).isEqualTo(bottomDistance)
    }

    private fun verifyBubbleBarExpandedWidthAndHeight_maxHeightDisabled(
        deviceConfig: DeviceConfig,
        landscapeScreenHeight: Int,
        bubbleBarHeight: Int,
    ) {
        val expectedHeight =
            landscapeScreenHeight -
                bubbleBarHeight -
                deviceConfig.insets.top -
                2 * expandedViewPadding
        val expectedWidth = resources.getDimensionPixelSize(R.dimen.bubble_bar_expanded_view_width)

        assertExpandedViewDimensionsForBubbleBar(expectedHeight, expectedWidth)
    }

    private fun verifyBubbleBarExpandedView_maxHeightEnabled_largeScreenScenario(
        landscapeScreenHeight: Int
    ) {
        val expectedHeight = (landscapeScreenHeight * LARGE_SCREEN_LANDSCAPE_HEIGHT_RATIO).toInt()
        val expectedWidth = (expectedHeight * LARGE_SCREEN_ASPECT_RATIO).toInt()

        assertExpandedViewDimensionsForBubbleBar(expectedHeight, expectedWidth)
    }

    private fun verifyBubbleBarExpandedView_maxHeightEnabled_minWidthScenario(
        landscapeScreenHeight: Int
    ) {
        val expectedHeight = (landscapeScreenHeight * LARGE_SCREEN_LANDSCAPE_HEIGHT_RATIO).toInt()
        val expectedWidth =
            resources.getDimensionPixelSize(R.dimen.bubble_bar_expanded_view_min_width)

        assertExpandedViewDimensionsForBubbleBar(expectedHeight, expectedWidth)
    }

    private fun verifyBubbleBarExpandedView_maxHeightEnabled_heightFallbackScenario(
        deviceConfig: DeviceConfig,
        landscapeScreenHeight: Int,
        bubbleBarHeight: Int,
    ) {
        val expectedHeight =
            landscapeScreenHeight -
                bubbleBarHeight -
                deviceConfig.insets.top -
                2 * expandedViewPadding
        // Expect min width in this scenario, since the bubble height was insufficient for the
        // required padding (so the bubble would have been too narrow if we used the aspect ratio
        // for the bubble).
        val expectedWidth =
            resources.getDimensionPixelSize(R.dimen.bubble_bar_expanded_view_min_width)

        assertExpandedViewDimensionsForBubbleBar(expectedHeight, expectedWidth)
    }

    private fun verifyBubbleBarExpandedView_maxHeightEnabled_widthFallbackScenario(
        deviceConfig: DeviceConfig,
        screenHeight: Int,
    ) {
        val expectedHeight = (screenHeight * LARGE_SCREEN_LANDSCAPE_HEIGHT_RATIO).toInt()
        val expectedWidth =
            deviceConfig.windowBounds.width() -
                deviceConfig.insets.left -
                deviceConfig.insets.right -
                2 * expandedViewPadding

        assertExpandedViewDimensionsForBubbleBar(expectedHeight, expectedWidth)
    }

    private fun verifyBubbleBarExpandedView_maxHeightEnabled_underThreshold(
        deviceConfig: DeviceConfig,
        landscapeScreenHeight: Int,
        bubbleBarHeight: Int,
    ) {
        val maxWidth = resources.getDimensionPixelSize(R.dimen.bubble_bar_expanded_view_width)

        val expectedHeight =
            landscapeScreenHeight -
                bubbleBarHeight -
                deviceConfig.insets.top -
                2 * expandedViewPadding
        val horizontalPadding =
            deviceConfig.insets.left + deviceConfig.insets.right + 2 * expandedViewPadding
        val expectedWidth =
            Math.min(maxWidth, deviceConfig.windowBounds.width() - horizontalPadding)

        assertExpandedViewDimensionsForBubbleBar(expectedHeight, expectedWidth)
    }

    private fun setupPositioner(deviceConfig: DeviceConfig, bubbleBarHeight: Int) {
        positioner.isShowingInBubbleBar = true
        positioner.update(deviceConfig)
        positioner.updateBubbleBarTopOnScreen(bubbleBarHeight)
    }

    private fun assertExpandedViewDimensionsForBubbleBar(expectedHeight: Int, expectedWidth: Int) {
        assertThat(positioner.getExpandedViewHeightForBubbleBar(false)).isEqualTo(expectedHeight)
        assertThat(positioner.getExpandedViewWidthForBubbleBar(false)).isEqualTo(expectedWidth)
    }

    private fun verifyGetBubbleBarExpandedViewBounds(onLeft: Boolean, isOverflow: Boolean) {
        positioner.isShowingInBubbleBar = true
        positioner.bubbleBarLocation =
            if (onLeft) {
                BubbleBarLocation.LEFT
            } else {
                BubbleBarLocation.RIGHT
            }
        val windowBounds = Rect(0, 0, 2000, 2600)
        val insets = Insets.of(10, 20, 5, 15)
        val deviceConfig =
            defaultDeviceConfig.copy(
                isLargeScreen = true,
                isLandscape = true,
                insets = insets,
                windowBounds = windowBounds,
            )
        positioner.update(deviceConfig)

        val bubbleBarHeight = 100
        positioner.updateBubbleBarTopOnScreen(bubbleBarHeight)

        val left: Int
        val right: Int
        if (onLeft) {
            // Pin to the left, calculate right
            left = deviceConfig.insets.left + expandedViewPadding
            right = left + positioner.getExpandedViewWidthForBubbleBar(isOverflow)
        } else {
            // Pin to the right, calculate left
            right =
                deviceConfig.windowBounds.right - deviceConfig.insets.right - expandedViewPadding
            left = right - positioner.getExpandedViewWidthForBubbleBar(isOverflow)
        }
        // Above the bubble bar
        val bottom = positioner.bubbleBarTopOnScreen - expandedViewPadding
        // Calculate right and top based on size
        val top = bottom - positioner.getExpandedViewHeightForBubbleBar(isOverflow)
        val expectedBounds = Rect(left, top, right, bottom)
        if (bubbleFeatureConfig.isFocusOutlineEnabled) {
            val borderWidth =
                resources.getDimensionPixelSize(R.dimen.bubble_bar_expanded_view_border_width)
            expectedBounds.inset(-borderWidth, -borderWidth)
        }

        val bounds = Rect()
        positioner.getBubbleBarExpandedViewBounds(onLeft, isOverflow, bounds)
        assertThat(bounds).isEqualTo(expectedBounds)

        if (!isOverflow) {
            val bounds2 = Rect()
            // In bubble bar mode this should return the same bounds
            positioner.getTaskViewRestBounds(bounds2)
            assertThat(bounds2).isEqualTo(expectedBounds)
        }
    }

    private fun dpToPx(dp: Float): Int = (dp * resources.displayMetrics.density).toInt()

    private val defaultYPosition: Float
        /**
         * Calculates the Y position bubbles should be placed based on the config. Based on the
         * calculations in [BubblePositioner.getDefaultStartPosition] and
         * [BubbleStackView.RelativeStackPosition].
         */
        get() {
            val isTablet = positioner.isLargeScreen

            // On tablet the position is centered, on phone it is an offset from the top.
            val desiredY =
                if (isTablet) {
                    positioner.screenRect.height() / 2f - positioner.bubbleSize / 2f
                } else {
                    context.resources
                        .getDimensionPixelOffset(R.dimen.bubble_stack_starting_offset_y)
                        .toFloat()
                }
            // Since we're visually centering the bubbles on tablet, use total screen height rather
            // than the available height.
            val height =
                if (isTablet) {
                    positioner.screenRect.height()
                } else {
                    positioner.availableRect.height()
                }
            val offsetPercent = (desiredY / height).coerceIn(0f, 1f)
            val allowableStackRegion =
                positioner.getAllowableStackPositionRegion(1 /* bubbleCount */)
            return allowableStackRegion.top + allowableStackRegion.height() * offsetPercent
        }
}
