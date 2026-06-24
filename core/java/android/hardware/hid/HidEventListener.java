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

package android.hardware.hid;

import static com.android.hardware.input.Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;

/**
 * Listener for receiving events from a {@link HidDevice}.
 */

@FlaggedApi(FLAG_ENABLE_HID_API_INPUT_REPORTS)
public interface HidEventListener {
    /** Called when an input report is received from the HID device. */
    void onInputReport(@NonNull Report report);

    /**
     * Called when the HID device has been closed or disconnected.
     *
     * <p>This is the definitive signal that the device session has ended. All registered
     * listeners (including this instance) are automatically unregistered, and the device
     * is no longer usable.
     */
    void onDisconnected();

    /**
     * Called when an error occurs during HID input report processing.
     *
     * <p>This callback is purely informative and <strong>never</strong> unregisters listeners.
     * On non-fatal errors, report processing continues. On fatal errors, this callback is
     * immediately followed by an explicit {@link #onDisconnected()} invocation.
     *
     * @param cause The exception describing the error.
     */
    void onError(@NonNull Exception cause);
}
