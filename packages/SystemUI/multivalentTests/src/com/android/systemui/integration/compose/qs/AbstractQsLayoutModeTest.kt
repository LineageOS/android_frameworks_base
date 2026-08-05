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

package com.android.systemui.integration.compose.qs

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.onNodeWithText
import com.android.systemui.media.startLongPress
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test

abstract class AbstractQsLayoutModeTest : IntegrationTestBase() {

    abstract fun setupQsContent()

    abstract val currentOrdering: List<QsShadeComponent>

    open val qsPagerTag: String
        get() = QS_PAGER_TAG

    @Test
    fun tabVisibilityAndSwitching() = kosmos.runTest {
        setupQsContent()

        // Enter Edit mode.
        composeTestRule.onNodeWithTag(QS_EDIT_MODE_BUTTON_TAG).performClick()
        runCurrentAndIdle()

        // Verify "Edit" and "Layout" tabs are visible at the bottom.
        composeTestRule.onNodeWithText(R.string.qs_edit_edit_tab).assertIsDisplayed()
        composeTestRule.onNodeWithText(R.string.qs_edit_layout_tab).assertIsDisplayed()

        // Click "Layout" and verify the content switches to the layout reorganization view.
        composeTestRule.onNodeWithText(R.string.qs_edit_layout_tab).performClick()
        runCurrentAndIdle()

        // Verify layout tab content is visible
        composeTestRule.onNodeWithTag(QS_LAYOUT_EDIT_MODE_ROOT_TAG).assertIsDisplayed()
    }

    @Test
    fun dragAndDropReordering() = kosmos.runTest {
        setupQsContent()

        // Enter Edit mode.
        composeTestRule.onNodeWithTag(QS_EDIT_MODE_BUTTON_TAG).performClick()
        runCurrentAndIdle()

        // Go to Layout tab.
        composeTestRule.onNodeWithText(R.string.qs_edit_layout_tab).performClick()
        runCurrentAndIdle()

        // Long-press the TILES_GRID element and drag it to the top position.
        val tilesGridNode = composeTestRule.onNodeWithTag(COMPONENT_TILES_GRID_TAG)
        val brightnessNode = composeTestRule.onNodeWithTag(COMPONENT_BRIGHTNESS_TAG)

        val brightnessTop = brightnessNode.fetchSemanticsNode().boundsInRoot.top
        val tilesGridCenter = tilesGridNode.fetchSemanticsNode().boundsInRoot.center.y

        tilesGridNode.performTouchInput {
            startLongPress()
            // Drag to brightness position (which is at the top).
            val dy = brightnessTop - tilesGridCenter
            moveBy(Offset(0f, dy))
            advanceEventTime(SHORT_WAIT_TIME_MS)
            up()
        }
        runCurrentAndIdle()

        // Verify the new order.
        assertThat(currentOrdering.first()).isEqualTo(TILES_GRID)

        // Exit edit mode.
        val backButtonDescription =
            composeTestRule.activity.getString(
                com.android.internal.R.string.action_bar_up_description
            )
        composeTestRule.onNodeWithContentDescription(backButtonDescription).performClick()
        runCurrentAndIdle()

        // Verify new order in UI (QS view).
        val postTilesGridNode = composeTestRule.onNodeWithTag(qsPagerTag)
        val postBrightnessNode = composeTestRule.onNodeWithText(R.string.accessibility_brightness)

        val postTilesGridY = postTilesGridNode.fetchSemanticsNode().positionInRoot.y
        val postBrightnessY = postBrightnessNode.fetchSemanticsNode().positionInRoot.y

        // The order should be TILES_GRID, BRIGHTNESS, MEDIA.
        assertThat(postTilesGridY).isLessThan(postBrightnessY)
    }

    @Test
    fun doubleTapReordering() = kosmos.runTest {
        setupQsContent()

        // Enter Edit mode.
        composeTestRule.onNodeWithTag(QS_EDIT_MODE_BUTTON_TAG).performClick()
        runCurrentAndIdle()

        // Go to Layout tab.
        composeTestRule.onNodeWithText(R.string.qs_edit_layout_tab).performClick()
        runCurrentAndIdle()

        // Double-tap the 'Tiles Grid' component.
        composeTestRule.onNodeWithTag(COMPONENT_TILES_GRID_TAG).performTouchInput { doubleClick() }
        runCurrentAndIdle()

        // Click a target position (e.g., top, which is "component_BRIGHTNESS").
        composeTestRule.onNodeWithTag(COMPONENT_BRIGHTNESS_TAG).performClick()
        runCurrentAndIdle()

        // Verify the slider moves to the target location.
        assertThat(currentOrdering.first()).isEqualTo(TILES_GRID)

        // Exit edit mode.
        val backButtonDescription =
            composeTestRule.activity.getString(
                com.android.internal.R.string.action_bar_up_description
            )
        composeTestRule.onNodeWithContentDescription(backButtonDescription).performClick()
        runCurrentAndIdle()

        // Verify new order in QS view.
        val postTilesGridNode = composeTestRule.onNodeWithTag(qsPagerTag)
        val postBrightnessNode = composeTestRule.onNodeWithText(R.string.accessibility_brightness)

        val postBrightnessY = postBrightnessNode.fetchSemanticsNode().positionInRoot.y
        val postTilesGridY = postTilesGridNode.fetchSemanticsNode().positionInRoot.y

        // The order should be TILES_GRID, BRIGHTNESS, MEDIA.
        assertThat(postTilesGridY).isLessThan(postBrightnessY)
    }

    companion object {
        const val PREFIX_SMALL = "small_tile"
        const val PREFIX_LARGE = "large_tile"
        const val QS_EDIT_MODE_BUTTON_TAG = "com.android.systemui:id/qs_edit_mode_button"
        const val QS_LAYOUT_EDIT_MODE_ROOT_TAG = "com.android.systemui:id/EditModeLayoutTabRoot"
        const val COMPONENT_BRIGHTNESS_TAG = "component_BRIGHTNESS"
        const val COMPONENT_TILES_GRID_TAG = "component_TILES_GRID"
        const val QS_PAGER_TAG = "com.android.systemui:id/qs_pager"
        const val SHORT_WAIT_TIME_MS = 100L
    }
}
