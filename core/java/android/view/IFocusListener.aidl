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

package android.view;

/**
 * Listener interface for receiving window focus change notifications.
 * Register this listener with IWindowManagerNative.
 * @hide
 */
oneway interface IFocusListener {
    /**
     * Called when the focus shifts to a new window on a given display.
     *
     * <p>Expected event sequences:
     * 1. Focus shifts from window A to window B on the same display:
     *    onFocusChanged(displayId, uidA, pidA)
     *    onFocusChanged(displayId, uidB, pidB)
     *
     * 2. Focus shifts from window A to null (focus lost):
     *    onFocusChanged(displayId, uidA, pidA)
     *    onFocusChanged(displayId, -1, -1)
     *
     * @param displayId The ID of the display where the focus change occurred.
     * @param focusedUid The UID of the process owning the focused window, or -1 if focus is lost.
     * @param focusedPid The PID of the process owning the focused window, or -1 if focus is lost.
     */
    void onFocusChanged(int displayId, int focusedUid, int focusedPid);

    /**
     * Called when the focused display changes.
     *
     * @param displayId The ID of the display that now has focus.
     */
    void onFocusedDisplayChanged(int displayId);
}
