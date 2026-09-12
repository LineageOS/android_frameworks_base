/*
 * Copyright (c) 2026, The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.personalcontext.builtin;

/**
 * Reasons describing why a whisper was dismissed.
 * @hide
 */
@Backing(type="int")
enum WhisperDismissReason {
    UNKNOWN = 0,
    USER_CLICK = 1,
    USER_SWIPE = 2,
    ACCESSIBILITY = 3,
    IME_VISIBLE = 4,
    TASK_CHANGE = 5,
    CONVERSATION_EXIT = 6,
    ACTIVITY_MOVEMENT = 7,
}
