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

package com.android.systemui.agenticon.shared.model

/**
 * Reasons describing why a whisper was dismissed. [shouldLog] indicates whether the dismissal of a
 * whisper with this reason should be logged as a UI event.
 *
 * Note: This enum must maintain parity with `WhisperDismissReason.aidl`
 * (`android.app.personalcontext.builtin.WhisperDismissReason`), as dismiss reasons are bridged
 * across IPC between system server and SystemUI via `ScreenWhisperBridgeService`. Any unmapped
 * types should be mapped to the [UNKNOWN] reason.
 */
enum class WhisperDismissReason(val shouldLog: Boolean) {
    /** Unknown or unhandled dismiss reason. */
    UNKNOWN(false),

    /** User clicked on the whisper, causing it to be automatically dismissed. */
    USER_CLICK(false),

    /** User swiped the whisper away. */
    USER_SWIPE(true),

    /** Whisper was dismissed via accessibility action. */
    ACCESSIBILITY(true),

    /** The IME became visible, so the contextual whisper was dismissed. */
    IME_VISIBLE(false),

    /** The current task changed, so the contextual whisper was dismissed. */
    TASK_CHANGE(false),

    /** The user exited the conversation context of an autofill whisper, so it was dismissed. */
    CONVERSATION_EXIT(false),

    /** An activity movement occurred within the task, so the whisper was dismissed. */
    ACTIVITY_MOVEMENT(false),
}
