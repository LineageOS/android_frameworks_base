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

import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags
import com.android.systemui.desktop.domain.interactor.disableDesktopStatusBar
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.onNodeWithText
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.media.startLongPress
import com.android.systemui.plugins.activityStarter
import com.android.systemui.qs.panels.domain.interactor.qsShadeComponentsInteractor
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.qs.pipeline.domain.interactor.currentTilesInteractor
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.ui.composable.quickSettingsScene
import com.android.systemui.res.R
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.fakeShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.whenever
import platform.test.motion.compose.values.EnableMotionTestValueCollection

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@EnableSceneContainer
@EnableFlags(Flags.FLAG_QS_LAYOUT_MODE)
@SystemUiIntegrationTest
class QsLayoutModeTest : IntegrationTestBase() {
    @Before
    fun setup() {
        val tiles =
            listOf(
                    "$PREFIX_SMALL:1",
                    "$PREFIX_SMALL:2",
                    "$PREFIX_LARGE:3",
                    "$PREFIX_SMALL:4",
                    "$PREFIX_LARGE:5",
                    "$PREFIX_LARGE:6",
                    "$PREFIX_SMALL:7",
                    "$PREFIX_SMALL:8",
                    "$PREFIX_LARGE:9",
                )
                .map(TileSpec::create)

        kosmos.apply {
            disableDesktopStatusBar()
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))
            whenever(activityStarter.postQSRunnableDismissingKeyguard(any())).doAnswer {
                (it.getArgument(0) as Runnable).run()
            }

            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            currentTilesInteractor.setTiles(tiles)

            // Force initial ordering: BRIGHTNESS, TILES_GRID, MEDIA
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, TILES_GRID, MEDIA))
            qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)
            runCurrent()
        }
    }

    @Test
    fun tabVisibilityAndSwitching() =
        kosmos.runTest {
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
    fun dragAndDropReordering() =
        kosmos.runTest {
            setupQsContent()

            // Enter Edit mode.
            composeTestRule.onNodeWithTag(QS_EDIT_MODE_BUTTON_TAG).performClick()
            runCurrentAndIdle()

            // Go to Layout tab.
            composeTestRule.onNodeWithText(R.string.qs_edit_layout_tab).performClick()
            runCurrentAndIdle()

            // Long-press the UMO element and drag it to the top position.
            val mediaNode = composeTestRule.onNodeWithTag(COMPONENT_MEDIA_TAG)
            val brightnessNode = composeTestRule.onNodeWithTag(COMPONENT_BRIGHTNESS_TAG)

            val brightnessPosition = brightnessNode.fetchSemanticsNode().positionInRoot
            val mediaPosition = mediaNode.fetchSemanticsNode().positionInRoot

            mediaNode.performTouchInput {
                startLongPress()
                // Drag to brightness position (which is at the top).
                val dy = brightnessPosition.y - mediaPosition.y
                moveBy(Offset(0f, dy))
                advanceEventTime(SHORT_WAIT_TIME_MS)
                up()
            }
            runCurrentAndIdle()

            // Verify the new order.
            val newOrdering = qsShadeComponentsInteractor.qsSingleShadeComponents.value.elements
            assertThat(newOrdering.first()).isEqualTo(MEDIA)

            // Exit edit mode.
            val backButtonDescription =
                composeTestRule.activity.getString(
                    com.android.internal.R.string.action_bar_up_description
                )
            composeTestRule.onNodeWithContentDescription(backButtonDescription).performClick()
            runCurrentAndIdle()

            // Verify new order in UI (QS view).
            val postMediaNode = composeTestRule.onNodeWithTag(QS_MEDIA_CONTROLS_TAG)
            val postBrightnessNode =
                composeTestRule.onNodeWithText(R.string.accessibility_brightness)

            val postMediaY = postMediaNode.fetchSemanticsNode().positionInRoot.y
            val postBrightnessY = postBrightnessNode.fetchSemanticsNode().positionInRoot.y

            // The order should be MEDIA, BRIGHTNESS, TILES_GRID.
            assertThat(postMediaY).isLessThan(postBrightnessY)
        }

    @Test
    fun doubleTapReordering() =
        kosmos.runTest {
            setupQsContent()

            // Enter Edit mode.
            composeTestRule.onNodeWithTag(QS_EDIT_MODE_BUTTON_TAG).performClick()
            runCurrentAndIdle()

            // Go to Layout tab.
            composeTestRule.onNodeWithText(R.string.qs_edit_layout_tab).performClick()
            runCurrentAndIdle()

            // Double-tap the 'Brightness Slider' component.
            composeTestRule.onNodeWithTag(COMPONENT_BRIGHTNESS_TAG).performTouchInput {
                doubleClick()
            }
            runCurrentAndIdle()

            // Click a target position (e.g., bottom, which is "component_MEDIA").
            composeTestRule.onNodeWithTag(COMPONENT_MEDIA_TAG).performClick()
            runCurrentAndIdle()

            // Verify the slider moves to the target location.
            val newOrdering = qsShadeComponentsInteractor.qsSingleShadeComponents.value.elements
            assertThat(newOrdering.first()).isEqualTo(TILES_GRID)

            // Exit edit mode.
            val backButtonDescription =
                composeTestRule.activity.getString(
                    com.android.internal.R.string.action_bar_up_description
                )
            composeTestRule.onNodeWithContentDescription(backButtonDescription).performClick()
            runCurrentAndIdle()

            // Verify new order in QS view.
            val postTilesGridNode = composeTestRule.onNodeWithTag(QS_PAGER_TAG)
            val postMediaNode = composeTestRule.onNodeWithTag(QS_MEDIA_CONTROLS_TAG)
            val postBrightnessNode =
                composeTestRule.onNodeWithText(R.string.accessibility_brightness)

            val postBrightnessY = postBrightnessNode.fetchSemanticsNode().positionInRoot.y
            val postTilesGridY = postTilesGridNode.fetchSemanticsNode().positionInRoot.y
            val postMediaY = postMediaNode.fetchSemanticsNode().positionInRoot.y

            // The order should be TILES_GRID, MEDIA, BRIGHTNESS.
            assertThat(postTilesGridY).isLessThan(postMediaY)
            assertThat(postMediaY).isLessThan(postBrightnessY)
        }

    private fun setupQsContent() {
        composeTestRule.setContent {
            PlatformTheme {
                EnableMotionTestValueCollection {
                    WithStatusIconContext(kosmos.tintedIconManagerFactory) {
                        TestContentScope(currentScene = Scenes.QuickSettings) {
                            with(kosmos.quickSettingsScene) { Content(Modifier) }
                        }
                    }
                }
            }
        }
        runCurrentAndIdle()
    }

    private companion object {
        const val PREFIX_SMALL = "small_tile"
        const val PREFIX_LARGE = "large_tile"
        const val QS_EDIT_MODE_BUTTON_TAG = "com.android.systemui:id/qs_edit_mode_button"
        const val QS_LAYOUT_EDIT_MODE_ROOT_TAG = "com.android.systemui:id/EditModeLayoutTabRoot"
        const val COMPONENT_MEDIA_TAG = "component_MEDIA"
        const val COMPONENT_BRIGHTNESS_TAG = "component_BRIGHTNESS"
        const val QS_MEDIA_CONTROLS_TAG = "com.android.systemui:id/qs_media_controls"
        const val QS_PAGER_TAG = "com.android.systemui:id/qs_pager"
        const val SHORT_WAIT_TIME_MS = 100L
    }
}
