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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.RemoteException;

import java.io.Closeable;
import java.util.Objects;

/**
 * A virtual touchpad representing a touch-based input mechanism on a remote device.
 *
 * <p>This registers an InputDevice that is interpreted like a physically-connected device and
 * dispatches received events to it.
 *
 * <p>Unlike {@link VirtualTouchscreen}, the events from a virtual touchpad are not interpreted as
 * touches directly on a screen. Instead, they represent movements on a separate trackpad surface,
 * driving an on-screen pointer or triggering multi-touch gestures like scrolling and zooming.
 *
 * <p>Unlike {@link VirtualNavigationTouchpad}, events from this device are interpreted as
 * fluid pointer movements and do not inherently perform directional focus navigation (like D-pad
 * clicks).
 */
@Hide
public class VirtualTouchpad implements Closeable {
    private static final String TAG = "VirtualTouchpad";

    @NonNull
    private final IVirtualTouchpad mVirtualTouchpad;
    @NonNull
    private final VirtualTouchpadConfig mConfig;

    @Hide
    public VirtualTouchpad(@NonNull VirtualTouchpadConfig config,
            @NonNull IVirtualTouchpad virtualTouchpad) {
        mConfig = Objects.requireNonNull(config);
        mVirtualTouchpad = Objects.requireNonNull(virtualTouchpad);
    }

    /**
     * Sends a batch of simultaneous touch events to the system.
     *
     * <p>All events in a single batch must share the same timestamp because they are processed
     * together as a single synchronized frame of movement (e.g. both fingers in a pinch
     * gesture moving at the exact same moment).
     *
     * @param events the events to send
     * @throws IllegalArgumentException if {@code events} is empty, contains null elements, or if
     *                                  the events do not all have the same timestamp.
     * @throws IllegalStateException if the touch events could not be sent to the virtual touchpad.
     */
    public void sendTouchEvents(@NonNull VirtualTouchEvent[] events) {
        Objects.requireNonNull(events, "events cannot be null");
        try {
            if (!mVirtualTouchpad.sendTouchEvents(events)) {
                throw new IllegalStateException("Failed to send " + events.length
                        + " touch events to virtual touchpad " + mConfig.name);
            }
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sends a button event to the system.
     *
     * @param event the button event to send
     */
    public void sendButtonEvent(@NonNull VirtualTouchpadButtonEvent event) {
        Objects.requireNonNull(event, "event cannot be null");
        try {
            if (!mVirtualTouchpad.sendButtonEvent(event.getAidl())) {
                throw new IllegalStateException(
                        "Failed to send button event to virtual touchpad " + mConfig.name);
            }
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Override
    public void close() {
        try {
            mVirtualTouchpad.close();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Override
    public String toString() {
        return mConfig.toString();
    }
}
