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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.theme.PlatformTheme
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.qs.flags.QsLayoutMode
import com.android.systemui.qs.panels.ui.compose.infinitegrid.infiniteGridLayout
import com.android.systemui.qs.panels.ui.compose.infinitegrid.qsShadeComponentsToTestTag
import com.android.systemui.qs.panels.ui.model.EditModeTab
import com.android.systemui.qs.panels.ui.model.QsShadeComponent
import com.android.systemui.qs.panels.ui.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.ui.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.ui.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.ui.viewmodel.editModeViewModel
import com.android.systemui.testKosmos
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

    private val kosmos = testKosmos()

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

    // TODO(b/493588479): Implement and test double-tap to place
    // TODO(b/495738750): Implement and test that ordering changes are saved
    @Test
    fun draggedComponent_shouldMove() =
        kosmos.runTest {
            composeRule.setLayoutTabContent()

            // Assert components are displayed in default order
            composeRule.assertComponentsOrdering(listOf(BRIGHTNESS, TILES_GRID, MEDIA))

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

            // Assert components have moved
            composeRule.assertComponentsOrdering(listOf(TILES_GRID, BRIGHTNESS, MEDIA))
        }

    private fun ComposeContentTestRule.assertComponentsOrdering(expected: List<QsShadeComponent>) {
        val nodes = onAllNodes(isComponent()).fetchSemanticsNodes()
        assertThat(nodes.map { it.config[SemanticsProperties.TestTag] })
            .containsExactlyElementsIn(expected.map { qsShadeComponentsToTestTag(it) })
            .inOrder()
    }

    fun isComponent(): SemanticsMatcher {
        return SemanticsMatcher(description = "") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(COMPONENT_TAG_PREFIX)
                ?: false
        }
    }

    private companion object {
        const val COMPONENT_TAG_PREFIX = "component_"
    }
}
