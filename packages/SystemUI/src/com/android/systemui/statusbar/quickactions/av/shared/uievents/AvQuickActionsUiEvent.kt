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

package com.android.systemui.statusbar.quickactions.av.shared.uievents

import com.android.internal.logging.UiEvent
import com.android.internal.logging.UiEventLogger

/** UI events for AV Quick Actions. */
enum class AvQuickActionsUiEvent(val metricId: Int) : UiEventLogger.UiEventEnum {
    @UiEvent(doc = "The directional audio isolation button in AV quick actions is shown")
    AV_QUICK_ACTIONS_DIRECTIONAL_AUDIO_ISOLATION_SHOWN(2834),
    @UiEvent(doc = "The directional audio isolation button in AV quick actions is gone")
    AV_QUICK_ACTIONS_DIRECTIONAL_AUDIO_ISOLATION_GONE(2835),
    @UiEvent(doc = "The directional audio isolation button in AV quick actions is clicked")
    AV_QUICK_ACTIONS_DIRECTIONAL_AUDIO_ISOLATION_CLICKED(2836),
    @UiEvent(doc = "The studio quality mic button in AV quick actions is shown")
    AV_QUICK_ACTIONS_STUDIO_QUALITY_MIC_SHOWN(2837),
    @UiEvent(doc = "The studio quality mic button in AV quick actions is gone")
    AV_QUICK_ACTIONS_STUDIO_QUALITY_MIC_GONE(2838),
    @UiEvent(doc = "The studio quality mic button in AV quick actions is clicked")
    AV_QUICK_ACTIONS_STUDIO_QUALITY_MIC_CLICKED(2839),
    @UiEvent(doc = "The noise cancellation button in AV quick actions is shown")
    AV_QUICK_ACTIONS_NOISE_CANCELLATION_SHOWN(2840),
    @UiEvent(doc = "The noise cancellation button in AV quick actions is gone")
    AV_QUICK_ACTIONS_NOISE_CANCELLATION_GONE(2841),
    @UiEvent(doc = "The noise cancellation button in AV quick actions is clicked")
    AV_QUICK_ACTIONS_NOISE_CANCELLATION_CLICKED(2842);

    override fun getId() = metricId

    companion object {
        const val BUTTON_DISABLED = 0
        const val BUTTON_ENABLED = 1
    }
}
