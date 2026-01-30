/**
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

package android.view;

import android.view.WindowRelayoutResult;
import android.view.InputChannel;

/**
 * Stores the result of adding a window to a session.
 * @hide
 */
parcelable AddWindowResult {
    WindowRelayoutResult relayoutResult;
    InputChannel inputChannel;
    /**
     * The code encoding whether this call succeeded.
     *
     * A positive value or zero indicates success.
     * When successful, this value is also ORd with additional return properties indicating
     * whether the window is in touch mode, app is visible, etc.
     * See constants in frameworks/base/core/java/android/view/WindowManagerGlobal.java
     * for reference.
     *
     * A negative value indicates failure. When the return code is negative, the other fields
     * in this struct may be null.
     * A caller receiving this struct must first check the returnCode for success / failure
     * before accessing the other fields.
     */
    int returnCode;
}
