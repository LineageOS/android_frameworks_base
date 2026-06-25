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

package com.android.systemui.qs.panels.ui.compose

import android.platform.test.annotations.EnableFlags
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.theme.PlatformTheme
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.desktop.domain.interactor.enableUsingDesktopStatusBar
import com.android.systemui.haptics.msdl.fakeMSDLPlayer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.qs.QSEditEvent
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.qs.panels.domain.interactor.qsShadeComponentsInteractor
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.qs.panels.ui.compose.infinitegrid.infiniteGridLayout
import com.android.systemui.qs.panels.ui.compose.infinitegrid.qsShadeComponentsToTestTag
import com.android.systemui.qs.panels.ui.metrics.QSLayoutEvent
import com.android.systemui.qs.panels.ui.model.EditModeTab
import com.android.systemui.qs.panels.ui.viewmodel.editModeViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.fakeShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.testKosmos
import com.google.android.msdl.data.model.MSDLToken
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith

@EnableFlags(QsLayoutMode.FLAG_NAME)
@SmallTest
@RunWith(AndroidJUnit4::class)
class EditModeLayoutTabTest : SysuiTestCase() {

    @get:Rule val composeRule = createComposeRule()

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    @Before
    fun setUp() {
        kosmos.apply {
            editModeViewModel.startEditing()
            usingMediaInComposeFragment = false
        }
    }

    private fun ComposeContentTestRule.setLayoutTabContent() {
        setContent { TestEditMode() }
        onNodeWithText(context.getString(EditModeTab.LayoutTab.titleResId)).performClick()
        waitForIdle()
    }

    @Composable
    private fun TestEditMode() {
        PlatformTheme {
            with(kosmos) {
                val tiles by editModeViewModel.tiles.collectAsState(emptyList())
                infiniteGridLayout.EditTileGrid(
                    tiles = tiles,
                    modifier = Modifier.fillMaxSize(),
                    onAddTile = editModeViewModel::addTile,
                    onRemoveTile = editModeViewModel::removeTile,
                    onSetTiles = editModeViewModel::setTiles,
                    onStopEditing = {},
                )
            }
        }
    }

    @Test
    fun doubleTapToMove_shouldMove() =
        kosmos.runTest {
            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, MEDIA, TILES_GRID))
            qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)

            composeRule.setLayoutTabContent()

            // Assert components are displayed in default order
            kosmos.assertShadeComponents(isDualShade = false, defaultOrdering)

            // Double tap Brightness
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performTouchInput {
                doubleClick()
            }

            // Tap Media
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(MEDIA)).performClick()

            // Assert ordering changed
            val expectedOrdering = QsShadeComponentOrdering(listOf(MEDIA, BRIGHTNESS, TILES_GRID))
            kosmos.assertShadeComponents(isDualShade = false, expectedOrdering)

            // Assert event was logged
            assertUiEventsLogs(BRIGHTNESS, 1)
        }

    @Test
    fun doubleTapToMove_cancelByTappingSame_shouldNotMove() =
        kosmos.runTest {
            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, MEDIA, TILES_GRID))
            qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)

            composeRule.setLayoutTabContent()

            // Double tap Brightness
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performTouchInput {
                doubleClick()
            }

            // Tap Brightness again
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performClick()

            // Assert ordering did not change
            kosmos.assertShadeComponents(isDualShade = false, defaultOrdering)

            // Assert event was not logged
            assertNoUiEventsLogs()
        }

    @Test
    fun draggedComponent_singleShade_shouldMove() =
        kosmos.runTest {
            dragBrightnessOneBelowAndAssert(
                isDualShade = false,
                defaultOrdering = QsShadeComponentOrdering(BRIGHTNESS, TILES_GRID, MEDIA),
                expectedOrdering = QsShadeComponentOrdering(TILES_GRID, BRIGHTNESS, MEDIA),
            )
        }

    @Test
    fun draggedComponent_dualShade_shouldMove() =
        kosmos.runTest {
            dragBrightnessOneBelowAndAssert(
                isDualShade = true,
                defaultOrdering = QsShadeComponentOrdering(MEDIA, BRIGHTNESS, TILES_GRID),
                expectedOrdering = QsShadeComponentOrdering(MEDIA, TILES_GRID, BRIGHTNESS),
            )
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun customA11yActions_dependOnPlacementMode() =
        kosmos.runTest {
            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, MEDIA, TILES_GRID))
            kosmos.qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)

            composeRule.setLayoutTabContent()

            val brightness = composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS))

            // Assert the missing actions
            brightness.assertIsMissingAllCustomAccessibilityActions(
                context.getString(R.string.tap_to_position_component),
                context.getString(R.string.accessibility_qs_edit_unselect),
            )

            // Perform the select action
            brightness.performCustomAccessibilityActionWithLabel(
                context.getString(R.string.accessibility_qs_edit_select)
            )

            // Assert the placement action is missing when trying to place on itself
            brightness.assertIsMissingAllCustomAccessibilityActions(
                context.getString(R.string.tap_to_position_component)
            )

            // Assert the unselect action is now available
            brightness.assertHasCustomAccessibilityActions(
                context.getString(R.string.accessibility_qs_edit_unselect)
            )

            // Use the placement action
            composeRule
                .onNodeWithTag(qsShadeComponentsToTestTag(MEDIA))
                .performCustomAccessibilityActionWithLabel(
                    context.getString(R.string.tap_to_position_component)
                )

            // Assert event was logged
            assertUiEventsLogs(BRIGHTNESS, 1)
        }

    @Test
    fun keyboard_mToMove_enterToPlace_shouldMove() =
        kosmos.runTest {
            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, MEDIA, TILES_GRID))
            qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)

            composeRule.setLayoutTabContent()

            // Focus Brightness
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).requestFocus()

            // Press 'M' to select for move
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performKeyInput {
                pressKey(Key.M)
            }

            // Focus Media
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(MEDIA)).requestFocus()

            // Press 'Enter' to place
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(MEDIA)).performKeyInput {
                pressKey(Key.Enter)
            }

            // Assert ordering changed
            val expectedOrdering = QsShadeComponentOrdering(listOf(MEDIA, BRIGHTNESS, TILES_GRID))
            kosmos.assertShadeComponents(isDualShade = false, expectedOrdering)

            // Assert event was logged
            assertUiEventsLogs(BRIGHTNESS, 1)
        }

    @Test
    fun keyboard_mToMove_cancelByPressingMAgain_shouldNotMove() =
        kosmos.runTest {
            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, MEDIA, TILES_GRID))
            qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)

            composeRule.setLayoutTabContent()

            // Focus Brightness
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).requestFocus()

            // Press 'M' to select for move
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performKeyInput {
                pressKey(Key.M)
            }

            // Press 'M' again on same to cancel
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performKeyInput {
                pressKey(Key.M)
            }

            // Focus Media
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(MEDIA)).requestFocus()

            // Press 'Enter' should do nothing because selection was cancelled
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(MEDIA)).performKeyInput {
                pressKey(Key.Enter)
            }

            // Assert ordering did not change
            kosmos.assertShadeComponents(isDualShade = false, defaultOrdering)

            // Assert event was not logged
            assertNoUiEventsLogs()
        }

    @Test
    fun mediaComponent_whenDesktopStatusBarEnabled_isHidden() =
        kosmos.runTest {
            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, MEDIA, TILES_GRID))
            qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)

            // Enable desktop status bar
            enableUsingDesktopStatusBar()

            composeRule.setLayoutTabContent()

            // Verify BRIGHTNESS and TILES_GRID are visible in UI
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).assertExists()
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(TILES_GRID)).assertExists()

            // Verify MEDIA is hidden from UI
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(MEDIA)).assertDoesNotExist()
        }

    @Test
    fun reorderComponents_whenDesktopStatusBarEnabled_preservesHiddenMedia() =
        kosmos.runTest {
            fakeShadeModeInteractor.shadeMode = ShadeMode.Single
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, MEDIA, TILES_GRID))
            qsShadeComponentsInteractor.setQsSingleShadeComponents(defaultOrdering)

            // Enable desktop status bar
            enableUsingDesktopStatusBar()

            composeRule.setLayoutTabContent()

            // Focus BRIGHTNESS and move it after TILES_GRID
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).requestFocus()
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performKeyInput {
                pressKey(Key.M)
            }
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(TILES_GRID)).requestFocus()
            composeRule.onNodeWithTag(qsShadeComponentsToTestTag(TILES_GRID)).performKeyInput {
                pressKey(Key.Enter)
            }

            // Verify that in the underlying preferences, BRIGHTNESS is moved after TILES_GRID,
            // but MEDIA is preserved at its original relative index (reconstructed is [TILES_GRID,
            // MEDIA, BRIGHTNESS])
            val expectedOrdering = QsShadeComponentOrdering(listOf(TILES_GRID, MEDIA, BRIGHTNESS))
            kosmos.assertShadeComponents(isDualShade = false, expectedOrdering)
        }

    private fun Kosmos.dragBrightnessOneBelowAndAssert(
        isDualShade: Boolean,
        defaultOrdering: QsShadeComponentOrdering,
        expectedOrdering: QsShadeComponentOrdering,
    ) {
        fakeShadeModeInteractor.shadeMode =
            if (isDualShade) {
                ShadeMode.Dual
            } else {
                ShadeMode.Single
            }
        composeRule.setLayoutTabContent()

        // Assert components are displayed in default order
        assertShadeComponents(isDualShade, defaultOrdering)

        val longPressDurationMillis = ViewConfiguration.getLongPressTimeout()
        val swipeDurationMillis = 500L
        composeRule.onNodeWithTag(qsShadeComponentsToTestTag(BRIGHTNESS)).performTouchInput {
            val start = center
            val end = center + Offset(0f, height.toFloat())
            swipe(
                curve = {
                    if (it <= longPressDurationMillis) {
                        // Simulate long press
                        start
                    } else {
                        // Drag down
                        lerp(start, end, (it - longPressDurationMillis).toFloat())
                    }
                },
                durationMillis = longPressDurationMillis + swipeDurationMillis,
                keyTimes = emptyList(),
            )
        }

        assertShadeComponents(isDualShade, expectedOrdering)

        // Assert event was logged
        val targetPosition = if (isDualShade) 2 else 1
        assertUiEventsLogs(BRIGHTNESS, targetPosition)

        // Assert haptics ran
        assertThat(fakeMSDLPlayer.tokensPlayed.size).isEqualTo(2)
        assertThat(fakeMSDLPlayer.tokensPlayed)
            .containsExactly(MSDLToken.LONG_PRESS, MSDLToken.DRAG_INDICATOR_DISCRETE)
            .inOrder()
    }

    private fun Kosmos.assertShadeComponents(
        isDualShade: Boolean,
        expected: QsShadeComponentOrdering,
    ) {
        val flow =
            if (isDualShade) {
                qsShadeComponentsInteractor.qsDualShadeComponents
            } else {
                qsShadeComponentsInteractor.qsSingleShadeComponents
            }
        val latest by testScope.collectLastValue(flow)
        assertThat(latest?.elements).containsExactlyElementsIn(expected.elements).inOrder()
    }

    private fun Kosmos.assertNoUiEventsLogs() {
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake[0].eventId).isEqualTo(QSEditEvent.QS_EDIT_OPEN.id)
    }

    private fun Kosmos.assertUiEventsLogs(source: QsShadeComponent, position: Int) {
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake[0].eventId).isEqualTo(QSEditEvent.QS_EDIT_OPEN.id)

        assertThat(uiEventLoggerFake[1].eventId)
            .isEqualTo(QSLayoutEvent.QS_LAYOUT_COMPONENT_MOVED.id)
        assertThat(uiEventLoggerFake[1].packageName).isEqualTo(source.name)
        assertThat(uiEventLoggerFake[1].position).isEqualTo(position)
    }
}
