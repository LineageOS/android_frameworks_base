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

package com.android.systemui.screencapture.sharescreen.shared.model

import com.android.internal.logging.UiEvent
import com.android.internal.logging.UiEventLogger.UiEventEnum

/** Enum of available share screen events. */
enum class ShareScreenEvent(private val id: Int) : UiEventEnum {
    @UiEvent(doc = "Selected tab sharing in the share screen UI")
    LARGE_SCREEN_SHARING_APP_CONTENT_SELECTED(2727),
    @UiEvent(doc = "Selected app sharing in the share screen UI")
    LARGE_SCREEN_SHARING_APP_SELECTED(2728),
    @UiEvent(doc = "Selected entire screen sharing in the share screen UI")
    LARGE_SCREEN_SHARING_DISPLAY_SELECTED(2729),
    @UiEvent(doc = "Shared a Tab with audio enabled")
    LARGE_SCREEN_SHARING_APP_CONTENT_SHARING_APPROVED_WITH_AUDIO(2716),
    @UiEvent(doc = "Shared a Tab with audio disabled")
    LARGE_SCREEN_SHARING_APP_CONTENT_SHARING_APPROVED_WITHOUT_AUDIO(2734),
    @UiEvent(doc = "Shared an App") LARGE_SCREEN_SHARING_APP_SHARING_APPROVED(2735),
    @UiEvent(doc = "Shared Entire Screen") LARGE_SCREEN_SHARING_DISPLAY_SHARING_APPROVED(2736),
    @UiEvent(doc = "Clicked Stop sharing button in the privacy indicator")
    LARGE_SCREEN_SHARING_SESSION_ENDED_VIA_PRIVACY_INDICATOR(2772),
    @UiEvent(doc = "Closed the share screen UI by clicking the close button")
    LARGE_SCREEN_SHARING_CANCEL_BY_CLOSE_BUTTON(2773),
    @UiEvent(doc = "Closed the share screen UI by performing a back gesture")
    LARGE_SCREEN_SHARING_CANCEL_BY_BACK_NAVIGATION(2770),
    @UiEvent(doc = "Closed the share screen UI when the activity is finishing")
    LARGE_SCREEN_SHARING_CANCEL_BY_ACTIVITY_FINISH(2771),
    @UiEvent(doc = "Closed the share screen UI due to a new session starting")
    LARGE_SCREEN_SHARING_CANCEL_BY_NEW_SESSION_START(2811);

    override fun getId(): Int = id
}
