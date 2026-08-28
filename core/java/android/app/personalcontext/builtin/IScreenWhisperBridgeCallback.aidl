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

/** @hide */
oneway interface IScreenWhisperBridgeCallback {
    /** Called when the user clicks on a Screen Whisper insight in SystemUI. */
    @RequiresNoPermission
    void onWhisperClicked();

    /** Called when the user long-clicks on a Screen Whisper insight in SystemUI. */
    @RequiresNoPermission
    void onWhisperLongClicked();

    /** Called when the Screen Whisper is dismissed or completed in SystemUI. */
    @RequiresNoPermission
    void onWhisperDismissed();
}
