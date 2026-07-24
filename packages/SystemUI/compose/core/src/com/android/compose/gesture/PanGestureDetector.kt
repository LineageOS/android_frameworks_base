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

package com.android.compose.gesture

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.util.fastForEach

/**
 * Reads events until the first `PanStart` is received in the given [pass]. If [requireUnconsumed]
 * is `true` and the `PanStart` is already consumed in the pass, that gesture is ignored.
 */
internal suspend fun AwaitPointerEventScope.awaitPanStart(
    requireUnconsumed: Boolean = true,
    pass: PointerEventPass = PointerEventPass.Main,
): PointerInputChange {
    while (true) {
        val event = awaitPointerEvent(pass)

        if (event.type != PointerEventType.PanStart) {
            continue
        }

        val change = event.changes.firstOrNull() ?: continue

        if (requireUnconsumed && change.isConsumed) {
            continue
        }

        return change
    }
}

/**
 * Waits for non-zero pan motion to be seen in the passed [orientation]. If the pan gesture ends
 * before that happens, `null` is returned.
 *
 * [onPanDragDetected] is called after a non-zero pan motion in [orientation] is detected.
 * [onPanDragDetected] should consume the pan change if it accepts the motion. If it does, then the
 * method returns that [PointerInputChange]. If not, pan motion detection will continue.
 *
 * @return The [PointerInputChange] that was consumed in [onPanDragDetected] or `null` if the pan
 *   gesture ended or the pan motion was consumed by another gesture detector.
 */
internal suspend inline fun AwaitPointerEventScope.awaitPanDragOrCancellation(
    orientation: Orientation,
    onPanDragDetected: (PointerInputChange) -> Unit,
    onPanEnd: () -> Unit,
): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent()

        if (event.type == PointerEventType.PanEnd) {
            onPanEnd()
            return null
        }

        if (event.type != PointerEventType.PanMove) {
            continue
        }

        val change = event.changes.firstOrNull() ?: continue
        if (change.isConsumed) {
            return null
        }

        val delta = change.totalPanOffset()
        val deltaForOrientation = if (orientation == Orientation.Horizontal) delta.x else delta.y
        if (deltaForOrientation != 0f) {
            onPanDragDetected(change)
            if (change.isConsumed) {
                return change
            }
        }

        // verify that nothing else consumed the pan gesture
        awaitPointerEvent(PointerEventPass.Final)
        if (change.isConsumed) {
            return null
        }
    }

    return null
}

/**
 * Reads pan events and calls [onPanDrag] for every pan event.
 *
 * @return `true` if the pan completed normally or `false` if the pan gesture was canceled by
 *   another gesture detector consuming position change events.
 */
internal suspend inline fun AwaitPointerEventScope.panDrag(
    onPanDrag: (PointerInputChange) -> Unit
): Boolean {
    while (true) {
        val event = awaitPointerEvent()
        if (event.type != PointerEventType.PanMove && event.type != PointerEventType.PanEnd) {
            continue
        }

        val change = event.changes.firstOrNull() ?: continue
        if (change.isConsumed) {
            return false
        }

        onPanDrag(change)

        if (event.type == PointerEventType.PanEnd) {
            return true
        }
    }
}

private fun PointerInputChange.totalPanOffset(): Offset {
    var panOffsetSum: Offset = Offset.Zero

    historical.fastForEach { historicalChange -> panOffsetSum += historicalChange.panOffset }

    panOffsetSum += panOffset
    return panOffsetSum
}
