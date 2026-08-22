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

package com.android.systemui.common.ui.compose.gestures

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed

/**
 * Intercepts all mouse clicks. Primary clicks will trigger [onPrimaryClick]. Secondary clicks will
 * trigger [onSecondaryClick] (if provided). The events are consumed in the Main pass so that nested
 * child components can handle and consume events first.
 */
suspend fun PointerInputScope.handleMouseClick(
    onPrimaryClick: () -> Unit,
    onSecondaryClick: (() -> Unit)? = null,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
        if (down.type == PointerType.Mouse) {
            val event = currentEvent
            // Check for BUTTON_SECONDARY, BUTTON_BACK, or any non-primary mouse button.
            val isSecondary =
                event.buttons.isSecondaryPressed ||
                    event.buttons.isBackPressed ||
                    !event.buttons.isPrimaryPressed

            if (isSecondary) {
                down.consume()
                onSecondaryClick?.invoke()
                val up = waitForUpOrCancellation(pass = PointerEventPass.Main)
                up?.consume()
            } else if (event.buttons.isPrimaryPressed) {
                down.consume()
                val up = waitForUpOrCancellation(pass = PointerEventPass.Main)
                if (up != null) {
                    up.consume()
                    val isWithinBounds =
                        up.position.x in 0f..size.width.toFloat() &&
                            up.position.y in 0f..size.height.toFloat()
                    if (isWithinBounds) {
                        onPrimaryClick()
                    }
                }
            }
        }
    }
}
