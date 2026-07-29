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

package com.android.systemui.screencapture.domain.interactor

import android.util.Log
import android.view.Display
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.data.repository.MultiDisplayCursorPositionRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.systemui.display.data.repository.FocusedDisplayRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn

private const val TAG = "ScreenCaptureTargetDisplayInteractor"

private data class TargetDisplaySignals(
    val cursorPosition: CursorPosition? = null,
    val focusedDisplayId: Int? = null,
    val targetDisplayId: Int? = null,
)

/** Interactor for screen capture display. */
@SysUISingleton
class ScreenCaptureTargetDisplayInteractor
@Inject
constructor(
    private val cursorPositionRepository: MultiDisplayCursorPositionRepository,
    private val focusedDisplayRepository: FocusedDisplayRepository,
    private val displayRepository: DisplayRepository,
    @Background private val backgroundScope: CoroutineScope,
) {
    // Use combine + scan instead of merge to ensure we deterministically resolve
    // targetDisplayId.
    // When plugging in an external display or on startup, focusedDisplayId and cursorPositions
    // can arrive in a non-deterministic order; using merge can cause targetDisplayId to rapidly
    // emit an incorrect value before the correct one. Using combine + scan with
    // TargetDisplaySignals synchronously takes a snapshot of both signals together and executes
    // explicit precedence rules so there is no jump of targetDisplayId on startup.
    private val targetDisplayId: Flow<Int> =
        combine(
                cursorPositionRepository.cursorPositions,
                focusedDisplayRepository.focusedDisplayId,
                ::Pair,
            )
            .scan(TargetDisplaySignals()) { prev, (cursor, focusedId) ->
                val targetId =
                    when {
                        cursor != null && cursor != prev.cursorPosition -> cursor.displayId
                        prev.focusedDisplayId != null && focusedId != prev.focusedDisplayId ->
                            focusedId
                        else -> prev.targetDisplayId ?: cursor?.displayId ?: focusedId
                    }
                TargetDisplaySignals(cursor, focusedId, targetId)
            }
            .mapNotNull { it.targetDisplayId }
            .distinctUntilChanged()

    /**
     * A reactive stream that identifies the target [Display] where screen capture UI should be
     * presented.
     *
     * This flow determines the "active" display by monitoring two primary signals:
     * 1. The current cursor position.
     * 2. The ID of the currently focused display.
     *
     * It merges these signals so that the UI can dynamically "follow" the user's attention. For
     * example, if a user moves their mouse to a secondary monitor, this flow will emit that monitor
     * as the new target.
     */
    val targetDisplay: StateFlow<Display?> =
        combine(targetDisplayId, displayRepository.displays) { id, displays ->
                displays.firstOrNull { it.displayId == id }
                    ?: run {
                        Log.w(
                            TAG,
                            "Couldn't find display for id=$id. Falling back to default display.",
                        )
                        displays.firstOrNull { it.displayId == Display.DEFAULT_DISPLAY }
                            ?: displays.firstOrNull()
                    }
            }
            .distinctUntilChanged()
            .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), null)
}
