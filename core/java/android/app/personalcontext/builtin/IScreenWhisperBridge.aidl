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

import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback;
import android.app.personalcontext.builtin.WhisperDismissReason;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.view.autofill.AutofillId;

/** @hide */
oneway interface IScreenWhisperBridge {
    /** Called to show remote autofill suggestions on Screen Whisper. */
    @RequiresNoPermission
    void showRemoteAutofill(
        in ContextInsightWrapper insight,
        in AutofillId autofillId,
        in IBinder activityToken,
        in int taskId,
        in IScreenWhisperBridgeCallback callback);

    /** Called to show a whisper on Screen Whisper. */
    @RequiresNoPermission
    void showWhisper(
        in ContextInsightWrapper insight,
        in int taskId,
        in IScreenWhisperBridgeCallback callback);

    /** Called to dismiss an active whisper. */
    @RequiresNoPermission
    void dismissWhisper(in WhisperDismissReason reason);
}
