/*
 * Copyright (C) 2024 The Android Open Source Project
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

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.integerResource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.padding
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.development.ui.compose.BuildNumber
import com.android.systemui.development.ui.viewmodel.BuildNumberViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.qs.panels.dagger.PaginatedBaseLayoutType
import com.android.systemui.qs.panels.shared.model.LogPagerState
import com.android.systemui.qs.panels.shared.model.QSPagerLog
import com.android.systemui.qs.panels.shared.model.QSPagerTableLog
import com.android.systemui.qs.panels.ui.compose.Dimensions.FooterHeight
import com.android.systemui.qs.panels.ui.compose.Dimensions.InterPageSpacing
import com.android.systemui.qs.panels.ui.compose.toolbar.EditModeButton
import com.android.systemui.qs.panels.ui.viewmodel.PaginatedGridViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.EditModeButtonViewModel
import com.android.systemui.qs.ui.composable.TileRevealFlag
import com.android.systemui.res.R
import javax.inject.Inject
import kotlinx.coroutines.flow.collect

class PaginatedGridLayout
@Inject
constructor(
    private val viewModelFactory: PaginatedGridViewModel.Factory,
    @PaginatedBaseLayoutType private val delegateGridLayout: PaginatableGridLayout,
    @QSPagerLog private val logBuffer: LogBuffer,
    @QSPagerTableLog private val tableLogBuffer: TableLogBuffer,
) : GridLayout by delegateGridLayout {
    @Composable
    override fun ContentScope.TileGrid(
        tiles: List<TileViewModel>,
        modifier: Modifier,
        listening: () -> Boolean,
        enableRevealEffect: Boolean,
    ) {
        val viewModel =
            rememberViewModel(traceName = "PaginatedGridLayout-TileGrid") {
                viewModelFactory.create()
            }
        val delegateGridViewModel =
            rememberViewModel(traceName = "PaginatedGridLayout-TileGrid") {
                delegateGridLayout.viewModelFactory.create()
            }

        val rows = integerResource(R.integer.quick_settings_paginated_grid_num_rows)
        val pages =
            remember(tiles, rows, *delegateGridViewModel.pageKeys) {
                delegateGridViewModel.splitIntoPages(tiles, rows)
            }

        val pagerState = rememberPagerState(0) { pages.size }
        LogPagerState(pagerState, tableLogBuffer)

        LaunchedEffect(listening, pagerState) {
            snapshotFlow { listening() }
                .collect {
                    // Whenever we go from not listening to listening, we should be in the first
                    // page. If we did this when going from listening to not listening, opening
                    // edit mode in second page will cause it to go to first page during the
                    // transition.
                    if (listening()) {
                        pagerState.scrollToPage(0)
                    }
                }
        }

        // Used to track if this is currently in the first page or not, for animations
        LaunchedEffect(key1 = pagerState) {
            snapshotFlow { pagerState.currentPage == 0 }.collect { viewModel.inFirstPage = it }
        }

        Column(modifier.logNestedScroll(logBuffer)) {
            val contentPaddingValue =
                if (pages.size > 1) {
                    InterPageSpacing
                } else {
                    0.dp
                }
            val contentPadding = PaddingValues(horizontal = contentPaddingValue)
            val nestedScrollConnection =
                remember(viewModel) {
                    object : NestedScrollConnection {
                        override suspend fun onPreFling(available: Velocity): Velocity {
                            viewModel.registerSideSwipeGesture()
                            return Velocity.Zero
                        }
                    }
                }

            /* Use negative padding equal with value equal to content padding. That way, each page
             * layout extends to the sides, but the content is as if there was no padding. That
             * way, the clipping bounds of the HorizontalPager extend beyond the tiles in each page.
             */
            HorizontalPager(
                state = pagerState,
                modifier =
                    Modifier.sysuiResTag("qs_pager")
                        .padding(horizontal = { -contentPaddingValue.roundToPx() })
                        .logPointerInput(logBuffer)
                        .nestedScroll(nestedScrollConnection),
                contentPadding = contentPadding,
                // Disable user scroll when the content is not visible to release any active
                // MutatorMutex locks (e.g. if a gesture is interrupted by lock/transition).
                // This prevents the pager from getting stuck in a scrolling state (b/506608442).
                userScrollEnabled = isAlwaysComposedContentVisible(),
                pageSpacing = if (pages.size > 1) InterPageSpacing else 0.dp,
                beyondViewportPageCount = 1,
                verticalAlignment = Alignment.Top,
            ) { pageIndex ->
                val page = pages[pageIndex]

                with(delegateGridLayout) {
                    TileGrid(
                        tiles = page,
                        modifier = Modifier,
                        listening = listening,
                        enableRevealEffect =
                            if (TileRevealFlag.isEnabledInSingleShade && pageIndex == 0) {
                                enableRevealEffect
                            } else {
                                false
                            },
                    )
                }
            }
            FooterBar(
                buildNumberViewModelFactory = viewModel.buildNumberViewModelFactory,
                pagerState = pagerState,
                showArrowsInPager = viewModel.showArrowsInPagerDots,
                editButtonViewModelFactory = viewModel.editModeButtonViewModelFactory,
                isVisible = { listening() && layoutState.isIdle() },
            )
        }
    }
}

private object Dimensions {
    val FooterHeight = 48.dp
    val InterPageSpacing = 16.dp
}

@Composable
private fun ContentScope.FooterBar(
    buildNumberViewModelFactory: BuildNumberViewModel.Factory,
    pagerState: PagerState,
    showArrowsInPager: Boolean,
    editButtonViewModelFactory: EditModeButtonViewModel.Factory,
    isVisible: () -> Boolean = { true },
) {
    val editButtonViewModel =
        rememberViewModel(traceName = "PaginatedGridLayout-editButtonViewModel") {
            editButtonViewModelFactory.create()
        }

    // Use requiredHeight so it won't be squished if the view doesn't quite fit. As this is
    // expected to be inside a scrollable container, this should not be an issue.
    // Also, we construct the layout this way to do the following:
    // * PagerDots is centered in the row, taking as much space as it needs.
    // * On the start side, we place the BuildNumber, taking as much space as it needs, but
    //   constrained by the available space left over after PagerDots.
    // * On the end side, we place the edit mode button, with the same constraints as for
    //   BuildNumber (but it will usually fit, as it's just a square button).
    Row(
        modifier = Modifier.requiredHeight(FooterHeight).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = spacedBy(8.dp),
    ) {
        Row(Modifier.weight(1f)) {
            BuildNumber(viewModelFactory = buildNumberViewModelFactory)
            Spacer(modifier = Modifier.weight(1f))
        }
        PagerDots(
            pagerState = pagerState,
            activeColor = MaterialTheme.colorScheme.onSurfaceVariant,
            nonActiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f),
            modifier = Modifier.wrapContentWidth(),
            showArrows = showArrowsInPager,
            clickToCyclePages = !showArrowsInPager,
        )
        Row(Modifier.weight(1f)) {
            Spacer(modifier = Modifier.weight(1f))
            EditModeButton(viewModel = editButtonViewModel, isVisible = isVisible())
        }
    }
}

@Composable
private fun Modifier.logNestedScroll(logBuffer: LogBuffer): Modifier {
    val connection =
        remember(logBuffer) {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    logBuffer.log(
                        PAGER_SCROLL_LOG_TAG,
                        LogLevel.VERBOSE,
                        {
                            int1 = consumed.x.toInt()
                            int2 = consumed.y.toInt()
                            int3 = available.x.toInt()
                            long1 = available.y.toLong()
                            str1 =
                                if (source == NestedScrollSource.UserInput) "UserInput"
                                else "SideEffect"
                        },
                        {
                            "onPostScroll: consumed=(x=$int1, y=$int2), " +
                                "available=(x=$int3, y=$long1), source=$str1"
                        },
                    )
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    logBuffer.log(
                        PAGER_SCROLL_LOG_TAG,
                        LogLevel.DEBUG,
                        {
                            int1 = available.x.toInt()
                            int2 = available.y.toInt()
                        },
                        { "onPreFling: available=(x=$int1, y=$int2)" },
                    )
                    return Velocity.Zero
                }
            }
        }
    return this.nestedScroll(connection)
}

private fun Modifier.logPointerInput(logBuffer: LogBuffer): Modifier =
    this.pointerInput(logBuffer) {
        awaitPointerEventScope {
            while (true) {
                val initialEvent = awaitPointerEvent(PointerEventPass.Initial)
                val initialConsumed = initialEvent.changes.any { it.isConsumed }
                val initialDown = initialEvent.changes.any { it.pressed }

                logBuffer.log(
                    PAGER_POINTER_INPUT_LOG_TAG,
                    LogLevel.VERBOSE,
                    {
                        int1 = initialEvent.changes.size
                        bool1 = initialConsumed
                        bool2 = initialDown
                    },
                    { "Pointer Initial: changes=$int1, consumed=$bool1, down=$bool2" },
                )

                val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                val finalConsumed = finalEvent.changes.any { it.isConsumed }
                val finalDown = finalEvent.changes.any { it.pressed }

                logBuffer.log(
                    PAGER_POINTER_INPUT_LOG_TAG,
                    LogLevel.VERBOSE,
                    {
                        int1 = finalEvent.changes.size
                        bool1 = finalConsumed
                        bool2 = finalDown
                    },
                    { "Pointer Final: changes=$int1, consumed=$bool1, down=$bool2" },
                )
            }
        }
    }

const val PAGER_SCROLL_LOG_TAG = "QSComposePagerScroll"
const val PAGER_POINTER_INPUT_LOG_TAG = "QSComposePagerPointerInput"
