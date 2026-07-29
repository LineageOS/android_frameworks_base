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
import android.view.MotionEvent;

import java.util.Objects;

/**
 * An event describing a button press or release originating from a virtual touchpad.
 */
@Hide
public final class VirtualTouchpadButtonEvent {

    @NonNull
    private final AidlVirtualTouchpadButtonEvent mAidlEvent;

    /**
     * Creates a new virtual touchpad button event.
     *
     * <p>Unlike a virtual mouse, a virtual touchpad only supports primary, secondary, and
     * tertiary buttons.
     *
     * @param action the action for this event. Must be either
     *     {@link MotionEvent#ACTION_BUTTON_PRESS} or {@link MotionEvent#ACTION_BUTTON_RELEASE}.
     * @param buttonCode the button code for this event. Must be
     *     {@link MotionEvent#BUTTON_PRIMARY}, {@link MotionEvent#BUTTON_SECONDARY}, or
     *     {@link MotionEvent#BUTTON_TERTIARY}.
     * @param eventTimeNanos the time when the event occurred, in nanoseconds. Must be non-negative.
     * @throws IllegalArgumentException if {@code action} or {@code buttonCode} is invalid, or if
     *     {@code eventTimeNanos} is negative.
     */
    public VirtualTouchpadButtonEvent(int action, int buttonCode, long eventTimeNanos) {
        mAidlEvent = new AidlVirtualTouchpadButtonEvent();
        mAidlEvent.action = action;
        mAidlEvent.buttonCode = buttonCode;
        mAidlEvent.eventTimeNanos = eventTimeNanos;
    }

    @Hide
    public VirtualTouchpadButtonEvent(@NonNull AidlVirtualTouchpadButtonEvent aidlEvent) {
        mAidlEvent = Objects.requireNonNull(aidlEvent, "aidlEvent cannot be null");
    }

    /**
     * Gets the underlying AIDL parcelable object.
     */
    @Hide
    @NonNull
    public AidlVirtualTouchpadButtonEvent getAidl() {
        return mAidlEvent;
    }

    @Override
    public String toString() {
        return "VirtualTouchpadButtonEvent("
                + " action=" + MotionEvent.actionToString(mAidlEvent.action)
                + " button=" + MotionEvent.buttonStateToString(mAidlEvent.buttonCode)
                + " eventTime(ns)=" + mAidlEvent.eventTimeNanos;
    }
}
