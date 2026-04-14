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

package com.android.systemui.dreams.ui.metrics

import com.android.internal.logging.UiEvent
import com.android.internal.logging.UiEventLogger

enum class DreamSwitcherUiEvent(private val id: Int) : UiEventLogger.UiEventEnum {
    @UiEvent(
        doc = "User swiped left from right edge on the ambient surface to switch the active dream."
    )
    DREAM_SWITCHER_SWIPE_FROM_RIGHT_EDGE(2717),
    @UiEvent(
        doc = "User swiped right from left edge on the ambient surface to switch the active dream."
    )
    DREAM_SWITCHER_SWIPE_FROM_LEFT_EDGE(2718),
    @UiEvent(
        doc = "User long-pressed on the ambient surface to open the dream switcher selector dialog."
    )
    DREAM_SWITCHER_LONG_PRESS(2719);

    override fun getId() = id
}
