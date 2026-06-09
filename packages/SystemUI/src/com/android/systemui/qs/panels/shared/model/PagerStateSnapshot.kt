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

package com.android.systemui.qs.panels.shared.model

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.log.table.Diffable
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.TableRowLogger
import com.android.systemui.log.table.logDiffsForTable
import kotlinx.coroutines.flow.collect

/** Snapshot of the pager state for logging. */
data class PagerStateSnapshot(
    val page: Int,
    val offset: Float,
    val canForward: Boolean,
    val canBackward: Boolean,
    val inProgress: Boolean,
    val beforePadding: Int,
    val afterPadding: Int,
    val spacing: Int,
) : Diffable<PagerStateSnapshot> {
    override fun logDiffs(prevVal: PagerStateSnapshot, row: TableRowLogger) {
        if (page != prevVal.page) row.logChange("page", page)
        if (offset != prevVal.offset) row.logChange("offset", offset)
        if (canForward != prevVal.canForward) row.logChange("canForward", canForward)
        if (canBackward != prevVal.canBackward) row.logChange("canBackward", canBackward)
        if (inProgress != prevVal.inProgress) row.logChange("inProgress", inProgress)
        if (beforePadding != prevVal.beforePadding) row.logChange("beforePadding", beforePadding)
        if (afterPadding != prevVal.afterPadding) row.logChange("afterPadding", afterPadding)
        if (spacing != prevVal.spacing) row.logChange("spacing", spacing)
    }

    override fun logFull(row: TableRowLogger) {
        row.logChange("page", page)
        row.logChange("offset", offset)
        row.logChange("canForward", canForward)
        row.logChange("canBackward", canBackward)
        row.logChange("inProgress", inProgress)
        row.logChange("beforePadding", beforePadding)
        row.logChange("afterPadding", afterPadding)
        row.logChange("spacing", spacing)
    }
}

@Composable
fun LogPagerState(pagerState: PagerState, tableLogBuffer: TableLogBuffer) {
    LaunchedEffect(pagerState) {
        val initialInfo = pagerState.layoutInfo
        val initialSnapshot =
            PagerStateSnapshot(
                page = pagerState.currentPage,
                offset = pagerState.currentPageOffsetFraction,
                canForward = pagerState.canScrollForward,
                canBackward = pagerState.canScrollBackward,
                inProgress = pagerState.isScrollInProgress,
                beforePadding = initialInfo.beforeContentPadding,
                afterPadding = initialInfo.afterContentPadding,
                spacing = initialInfo.pageSpacing,
            )

        snapshotFlow {
                val info = pagerState.layoutInfo
                PagerStateSnapshot(
                    page = pagerState.currentPage,
                    offset = pagerState.currentPageOffsetFraction,
                    canForward = pagerState.canScrollForward,
                    canBackward = pagerState.canScrollBackward,
                    inProgress = pagerState.isScrollInProgress,
                    beforePadding = info.beforeContentPadding,
                    afterPadding = info.afterContentPadding,
                    spacing = info.pageSpacing,
                )
            }
            .logDiffsForTable(tableLogBuffer = tableLogBuffer, initialValue = initialSnapshot)
            .collect()
    }
}
