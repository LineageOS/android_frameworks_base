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

package android.hardware.input;

import android.hardware.input.AidlVirtualTouchpadButtonEvent;
import android.hardware.input.VirtualTouchEvent;

/**
 * Interface for a virtual touchpad. Provides APIs for the caller to inject touch input events to
 * the device, by calling the system server.
 *
 * @hide
 */
interface IVirtualTouchpad {

    /**
     * Injects touch events for all fingers simultaneously.
     *
     * <p>The order of events in the array does not matter, provided all events share the
     * same timestamp to form a single, atomic multi-touch frame.
     * The {@link VirtualTouchEvent#getPointerId()} within each event tracks individual fingers
     * across frames.
     */
    @RequiresNoPermission
    boolean sendTouchEvents(in VirtualTouchEvent[] events);

    /**
     * Injects a button event (e.g. primary or secondary button press/release).
     *
     * @return {@code true} if the event was successfully injected, {@code false} otherwise.
     */
    @RequiresNoPermission
    boolean sendButtonEvent(in AidlVirtualTouchpadButtonEvent event);

    /**
     * Remove the input device from the system.
     */
    @RequiresNoPermission
    void close();
}
