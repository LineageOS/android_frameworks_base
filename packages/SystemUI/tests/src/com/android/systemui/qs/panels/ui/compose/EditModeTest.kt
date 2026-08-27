/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.platform.test.flag.junit.FlagsParameterization
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.nonInteractiveScrollbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.test.filters.SmallTest
import com.android.compose.theme.PlatformTheme
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.compose.modifiers.resIdToTestTag
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.ui.compose.infinitegrid.DefaultEditTileGrid
import com.android.systemui.qs.panels.ui.compose.infinitegrid.EditAction
import com.android.systemui.qs.panels.ui.compose.infinitegrid.editModeLayoutTab
import com.android.systemui.qs.panels.ui.compose.infinitegrid.editModeTabs
import com.android.systemui.qs.panels.ui.viewmodel.AvailableEditActions
import com.android.systemui.qs.panels.ui.viewmodel.EditTileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.editModeHapticsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.editModeLayoutTabViewModelFactory
import com.android.systemui.qs.panels.ui.viewmodel.infiniteGridSnapshotViewModelFactory
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@OptIn(ExperimentalTestApi::class)
@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class EditModeTest(flags: FlagsParameterization) : SysuiTestCase() {

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @get:Rule val composeRule = createComposeRule()

    private val kosmos = testKosmos()
    private val snapshotViewModelFactory = kosmos.infiniteGridSnapshotViewModelFactory

    @Composable
    private fun EditTileGridUnderTest(
        testTiles: List<EditTileViewModel> = TestEditTiles,
        initialLargeTiles: Set<TileSpec> = TestLargeTilesSpecs,
        useSingleLineTopBar: Boolean = false,
    ) {
        val allTiles = remember { testTiles.toMutableStateList() }
        val largeTiles = remember { initialLargeTiles.toMutableStateList() }
        val currentTiles = allTiles.filter { it.isCurrent }
        val listState = remember {
            EditTileListState(
                currentTiles,
                initialLargeTiles,
                columns = 4,
                largeTilesSpan = 2,
                kosmos.editModeHapticsViewModel,
            )
        }
        LaunchedEffect(currentTiles, largeTiles) {
            listState.updateTiles(currentTiles, largeTiles.toSet())
        }

        val snapshotViewModel = remember { snapshotViewModelFactory.create() }
        val layoutTabViewModel = remember { kosmos.editModeLayoutTabViewModelFactory.create(false) }

        val showDualShadeScrollbar =
            booleanResource(R.bool.config_enableScrollbarInDualShadeQSEditMode)
        val scrollbarModifierFactory: (@Composable (ScrollState) -> Modifier)? =
            if (showDualShadeScrollbar) {
                { scrollState ->
                    val scrollIndicatorState = scrollState.scrollIndicatorState
                    if (scrollIndicatorState != null) {
                        Modifier.nonInteractiveScrollbar(
                            state = scrollIndicatorState,
                            orientation = Orientation.Vertical,
                        )
                    } else {
                        Modifier
                    }
                }
            } else {
                null
            }
        val topBarModifier =
            if (showDualShadeScrollbar) {
                Modifier.padding(horizontal = 16.dp)
            } else {
                Modifier
            }

        PlatformTheme {
            DefaultEditTileGrid(
                listState = listState,
                allTiles = allTiles,
                modifier = Modifier.fillMaxSize(),
                snapshotViewModel = snapshotViewModel,
                topBarActions = remember { mutableStateListOf() },
                onStopEditing = {},
                useSingleLineTopBar = useSingleLineTopBar,
                layoutTabViewModel = layoutTabViewModel,
                layoutTabComposer = kosmos.editModeLayoutTab,
                editModeTabsComposer = kosmos.editModeTabs,
                scrollbarModifierFactory = scrollbarModifierFactory,
                topBarModifier = topBarModifier,
            ) { action ->
                snapshotViewModel.takeSnapshot(
                    currentTiles.map { it.tileSpec },
                    TestLargeTilesSpecs,
                )

                when (action) {
                    is EditAction.AddTile -> {
                        val index = allTiles.indexOfFirst { it.tileSpec == action.tileSpec }
                        allTiles[index] = allTiles[index].copy(isCurrent = true)
                    }
                    is EditAction.InsertTile -> {
                        val index = allTiles.indexOfFirst { it.tileSpec == action.tileSpec }
                        allTiles[index] = allTiles[index].copy(isCurrent = true)
                    }
                    is EditAction.RemoveTile -> {
                        val index = allTiles.indexOfFirst { it.tileSpec == action.tileSpec }
                        allTiles[index] = allTiles[index].copy(isCurrent = false)
                    }
                    is EditAction.ResizeTile -> {
                        if (action.toIcon) {
                            largeTiles.remove(action.tileSpec)
                        } else {
                            largeTiles.add(action.tileSpec)
                        }
                    }
                    else -> error("Not expecting action $action from test")
                }
            }
        }
    }

    @Test
    fun clickAvailableTile_shouldAdd() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        composeRule.scrollToAndClickSpec("tileF")

        composeRule.assertCurrentTilesGridContainsExactly(
            listOf("tileA", "tileB", "tileC", "tileD_large", "tileE", "tileF")
        )
        composeRule.assertAvailableTilesGridContainsExactly(TestEditTiles.map { it.tileSpec.spec })
    }

    @Test
    fun clickCurrentTile_shouldRemove() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Select tile and click on the remove button
        composeRule.onCurrentTile("tileA").performClick()
        composeRule.onNodeWithText("Remove").assertIsEnabled()
        composeRule.onNodeWithText("Remove").performClick()

        composeRule.assertCurrentTilesGridContainsExactly(
            listOf("tileB", "tileC", "tileD_large", "tileE")
        )
        composeRule.assertAvailableTilesGridContainsExactly(TestEditTiles.map { it.tileSpec.spec })
    }

    @Test
    fun placementMode_shouldRepositionTile() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Double tap first "tileA", i.e. the one in the current grid
        composeRule.onCurrentTile("tileA").performTouchInput { doubleClick() }

        // Tap on tileE to position tileA in its spot
        composeRule.onCurrentTile("tileE").performClick()

        // Assert tileA moved to tileE's position
        composeRule.assertCurrentTilesGridContainsExactly(
            listOf("tileB", "tileC", "tileD_large", "tileE", "tileA")
        )
    }

    @Test
    fun placementMode_withKeyboard_shouldRepositionTile() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Tab over to the first tile and enter placement mode
        composeRule.onRoot().performKeyInput { pressKey(Key.Tab) }
        composeRule.onCurrentTile("tileA").performKeyInput { pressKey(Key.M) }

        // Tab over to the next tile (tileB) and complete the move
        composeRule.onRoot().performKeyInput { pressKey(Key.Tab) }
        composeRule.onCurrentTile("tileB").performKeyInput { pressKey(Key.Enter) }

        // Assert tileA moved to tileE's position
        composeRule.assertCurrentTilesGridContainsExactly(
            listOf("tileB", "tileA", "tileC", "tileD_large", "tileE")
        )
    }

    @Test
    fun resizingAction_dependsOnPlacementMode() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Use the increase size action
        composeRule
            .onCurrentTile("tileE")
            .performCustomAccessibilityActionWithLabel(
                context.getString(R.string.accessibility_qs_edit_increase_tile_size_action, "tileE")
            )

        // Double tap "tileA" to enable placement mode
        composeRule.onCurrentTile("tileA").performTouchInput { doubleClick() }

        // Assert the increase size action is missing
        assertThrows(AssertionError::class.java) {
            composeRule
                .onCurrentTile("tileE")
                .performCustomAccessibilityActionWithLabel(
                    context.getString(
                        R.string.accessibility_qs_edit_increase_tile_size_action,
                        "tileE",
                    )
                )
        }
    }

    @Test
    fun placementAction_dependsOnPlacementMode() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Assert the missing actions
        composeRule
            .onCurrentTile("tileE")
            .assertIsMissingAllCustomAccessibilityActions(
                context.getString(R.string.accessibility_qs_edit_place_tile_action),
                context.getString(R.string.accessibility_qs_edit_disable_placement_mode),
            )

        // Assert on available actions
        composeRule
            .onCurrentTile("tileE")
            .assertHasCustomAccessibilityActions(
                context.getString(
                    R.string.accessibility_qs_edit_increase_tile_size_action,
                    "tileE",
                ),
                context.getString(R.string.accessibility_qs_edit_enable_placement_mode),
                context.getString(R.string.accessibility_qs_edit_select),
            )

        // Double tap "tileA" to enable placement mode
        composeRule
            .onCurrentTile("tileA")
            .performCustomAccessibilityActionWithLabel(
                context.getString(R.string.accessibility_qs_edit_enable_placement_mode)
            )

        // Assert tile A and E have the same actions
        composeRule
            .onCurrentTile("tileE")
            .assertHasCustomAccessibilityActions(
                context.getString(R.string.accessibility_qs_edit_place_tile_action),
                context.getString(R.string.accessibility_qs_edit_disable_placement_mode),
            )
        composeRule
            .onCurrentTile("tileA")
            .assertHasCustomAccessibilityActions(
                context.getString(R.string.accessibility_qs_edit_place_tile_action),
                context.getString(R.string.accessibility_qs_edit_disable_placement_mode),
            )
    }

    @Test
    fun performAction_undoAppears() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        composeRule.scrollToAndClickSpec("tileF")
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Undo").assertExists()

        composeRule.onNodeWithContentDescription("Undo").performClick() // Undo addition
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Undo").assertDoesNotExist()
    }

    @Test
    fun gridHeader_dependsOnPlacementMode() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Assert the idle string is showing
        composeRule
            .onNodeWithText(context.getString(R.string.select_to_rearrange_tiles))
            .assertExists()
        composeRule
            .onNodeWithText(context.getString(R.string.tap_to_position_tile))
            .assertDoesNotExist()

        // Double tap "tileA" to enable placement mode
        composeRule.onCurrentTile("tileA").performTouchInput { doubleClick() }

        // Assert the "Tap to position" string is showing
        composeRule
            .onNodeWithText(context.getString(R.string.select_to_rearrange_tiles))
            .assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.tap_to_position_tile)).assertExists()
    }

    @Test
    fun visibleAvailableTiles_dependsOnPlacementMode() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Assert the available tiles are visible
        composeRule.onNodeWithTag(AVAILABLE_TILES_GRID_TEST_TAG).assertExists()

        // Double tap "tileA" to enable placement mode
        composeRule.onCurrentTile("tileA").performTouchInput { doubleClick() }

        // Assert the available tiles are not visible
        composeRule.onNodeWithText("tileF").assertDoesNotExist()
    }

    @Test
    fun topBar_reactsToScroll() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Edit tiles").assertExists()
        composeRule
            .onNodeWithText(context.getString(R.string.select_to_rearrange_tiles))
            .assertExists()

        composeRule.onNodeWithTag(EDIT_MODE_ROOT_TEST_TAG).performTouchInput { swipeUp() }

        composeRule.onNodeWithText("Edit tiles").assertExists()
        composeRule
            .onNodeWithText(context.getString(R.string.select_to_rearrange_tiles))
            .assertDoesNotExist()
    }

    @Test
    fun editTiles_dualShade() {
        composeRule.setContent { EditTileGridUnderTest(useSingleLineTopBar = true) }
        composeRule.waitForIdle()

        // 1. Check subtitle is hidden
        composeRule
            .onNodeWithText(context.getString(R.string.select_to_rearrange_tiles))
            .assertDoesNotExist()

        // 2. Check spacer is absent
        composeRule.onNodeWithTag("EditTabSpacer").assertDoesNotExist()

        // 3. Check CenterAlignedTopAppBar is used
        composeRule.onNodeWithTag("CenterAlignedTopAppBar").assertExists()
    }

    @Test
    fun tile_unselectedSmall_hasCorrectCollectionItemInfo() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        composeRule
            .onCurrentTile("tileA")
            .assert(
                hasCollectionItemInfo(rowIndex = 1, rowSpan = 1, columnIndex = 0, columnSpan = 1)
            )
            .assert(hasStateDescription("small"))
    }

    @Test
    fun tile_unselectedLarge_hasCorrectCollectionItemInfo() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        composeRule
            .onCurrentTile("tileD_large")
            .assert(
                hasCollectionItemInfo(rowIndex = 1, rowSpan = 1, columnIndex = 4, columnSpan = 1)
            )
            .assert(hasStateDescription("large"))
    }

    @Test
    fun tile_selectedSmall_hasCorrectStates() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Double click tileA to enter placement mode (selecting tileA)
        composeRule.onCurrentTile("tileA").performTouchInput { doubleClick() }
        composeRule.waitForIdle()

        composeRule
            .onCurrentTile("tileA")
            .assertIsSelected()
            .assert(
                hasCollectionItemInfo(rowIndex = 1, rowSpan = 1, columnIndex = 0, columnSpan = 1)
            )
            .assert(hasStateDescription("small"))
    }

    @Test
    fun tile_selectedLarge_hasCorrectStates() {
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Double click tileD to enter placement mode (selecting tileD)
        composeRule.onCurrentTile("tileD_large").performTouchInput { doubleClick() }
        composeRule.waitForIdle()

        composeRule
            .onCurrentTile("tileD_large")
            .assertIsSelected()
            .assert(
                hasCollectionItemInfo(rowIndex = 1, rowSpan = 1, columnIndex = 4, columnSpan = 1)
            )
            .assert(hasStateDescription("large"))
    }

    @Test
    fun tile_hasCorrectContentDescription() {
        composeRule.setContent {
            EditTileGridUnderTest(
                testTiles =
                    listOf(
                        createEditTile("specA"),
                        createEditTile("specB", appName = "quicksettings"),
                    )
            )
        }
        composeRule.waitForIdle()

        // Assert the content description correctly contains the app name if provided
        composeRule.onAllNodesWithContentDescription("specA").onFirst().assertExists()
        composeRule
            .onAllNodesWithContentDescription("specB, quicksettings")
            .onFirst()
            .assertExists()
    }

    private fun hasCollectionItemInfo(
        rowIndex: Int,
        rowSpan: Int,
        columnIndex: Int,
        columnSpan: Int,
    ): SemanticsMatcher {
        return SemanticsMatcher(
            "has collection item info [row=$rowIndex, col=$columnIndex, span=$columnSpan]"
        ) { node ->
            val key = SemanticsProperties.CollectionItemInfo
            if (key in node.config) {
                val info = node.config[key]
                info.rowIndex == rowIndex &&
                    info.rowSpan == rowSpan &&
                    info.columnIndex == columnIndex &&
                    info.columnSpan == columnSpan
            } else {
                false
            }
        }
    }

    private fun hasStateDescription(stateDescription: String): SemanticsMatcher {
        return SemanticsMatcher("has state description $stateDescription") { node ->
            val key = SemanticsProperties.StateDescription
            key in node.config && node.config[key] == stateDescription
        }
    }

    @Test
    fun editTiles_showScrollbar() {
        overrideResource(R.bool.config_enableScrollbarInDualShadeQSEditMode, true)
        composeRule.setContent { EditTileGridUnderTest() }
        composeRule.waitForIdle()

        // Verify that it renders without crashing when scrollbar is enabled.
        // Direct verification of custom drawing is not supported by standard Compose rules.
        composeRule.onNodeWithTag(EDIT_MODE_ROOT_TEST_TAG).assertExists()
    }

    private fun ComposeContentTestRule.assertCurrentTilesGridContainsExactly(specs: List<String>) =
        assertGridContainsExactly(CURRENT_TILES_GRID_TEST_TAG, specs)

    private fun ComposeContentTestRule.assertAvailableTilesGridContainsExactly(
        specs: List<String>
    ) = assertGridContainsExactly(AVAILABLE_TILES_GRID_TEST_TAG, specs)

    private fun ComposeContentTestRule.scrollToAndClickSpec(spec: String) {
        onNodeWithTag(AVAILABLE_TILES_GRID_TEST_TAG)
            .performScrollToNode(hasContentDescription(spec))
            .performTouchInput {
                // Perform additional scroll to make sure the tile is above the nav bar
                swipeUp(startY = centerY, endY = top)
            }
        onAllNodesWithContentDescription(spec).onLast().performClick()
    }

    companion object {

        @Parameters(name = "{0}")
        @JvmStatic
        fun data() = FlagsParameterization.progressionOf(QsLayoutMode.FLAG_NAME)

        private val CURRENT_TILES_GRID_TEST_TAG = resIdToTestTag("CurrentTilesGrid")
        private val AVAILABLE_TILES_GRID_TEST_TAG = resIdToTestTag("AvailableTilesGrid")
        private val EDIT_MODE_ROOT_TEST_TAG = resIdToTestTag("EditModeRoot")

        private fun createEditTile(
            tileSpec: String,
            appName: String? = null,
            isCurrent: Boolean = true,
            isRemovable: Boolean = true,
        ): EditTileViewModel {
            return EditTileViewModel(
                tileSpec = TileSpec.create(tileSpec),
                icon =
                    Icon.Resource(android.R.drawable.star_on, ContentDescription.Loaded(tileSpec)),
                label = AnnotatedString(tileSpec),
                inlinedLabel = null,
                appName = appName?.let { AnnotatedString(appName) },
                isCurrent = isCurrent,
                isDualTarget = false,
                availableEditActions =
                    if (isRemovable) setOf(AvailableEditActions.REMOVE) else emptySet(),
                appIcon = null,
                category = TileCategory.UNKNOWN,
            )
        }

        private val TestEditTiles =
            listOf(
                createEditTile("tileA"),
                createEditTile("tileB"),
                createEditTile("tileC"),
                createEditTile("tileD_large"),
                createEditTile("tileE"),
                createEditTile("tileF", isCurrent = false),
                createEditTile("tileG_large", isCurrent = false),
            )
        private val TestLargeTilesSpecs =
            TestEditTiles.filter { it.tileSpec.spec.endsWith("large") }.map { it.tileSpec }.toSet()
    }
}
