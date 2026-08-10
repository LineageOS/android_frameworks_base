/*
 * Copyright 2026 The Android Open Source Project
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

package android.view.gesture;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.UptimeMillisLong;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Object used to report a peripheral gesture intent.
 *
 * <p>A gesture intent refers to a generic gesture intent that is not tied to a specific input
 * device or motion by the user. Instead, it is tied to a conceptual action that the user is
 * attempting to perform (e.g. confirm, dismiss). Thus, it is purposed to primarily represent the
 * user's intent in doing a gesture, and not the physical gesture itself.
 */
@Hide
public final class GestureIntent {

    /**
     * The primary gesture action.
     *
     * <p>The action should be used to perform the primary action in the context of the user
     * experience. Some examples include taking a picture in a Camera app, or starting a recording
     * in a Voice Recorder app.
     *
     * <p>The specific application of this action should be decided by the client of the API, in a
     * way that its users can easily get accustomed to.
     */
    public static final int ACTION_PRIMARY = 1;

    /**
     * The dismiss gesture action.
     *
     * <p>The action should be used to perform the dismiss action in context of the user experience.
     * Some examples include closing a dialog or dismissing an alarm.
     *
     * <p>The specific application of this action should be decided by the client of the API, in a
     * way that its users can easily get accustomed to.
     */
    public static final int ACTION_DISMISS = 2;

    @Hide
    public static final int ACTION_MAX = ACTION_DISMISS;

    @IntDef(
            prefix = {"ACTION_"},
            value = {ACTION_PRIMARY, ACTION_DISMISS})
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface GestureAction {}

    private final AidlGestureIntent mAidlGestureIntent;

    /**
     * Creates a new GestureIntent.
     *
     * @param action the gesture action
     * @param eventTime the time the event occurred
     */
    public GestureIntent(@GestureAction int action, @UptimeMillisLong long eventTime) {
        mAidlGestureIntent = new AidlGestureIntent();
        mAidlGestureIntent.action = action;
        mAidlGestureIntent.eventTime = eventTime;
    }

    @Hide
    public GestureIntent(@NonNull AidlGestureIntent aidlGestureIntent) {
        mAidlGestureIntent = Objects.requireNonNull(aidlGestureIntent);
    }

    @Hide
    public AidlGestureIntent getAidlObject() {
        return mAidlGestureIntent;
    }

    /** Returns the action for this event. */
    @GestureAction
    public int getAction() {
        return mAidlGestureIntent.action;
    }

    /** Returns the time this event occurred in the {@link SystemClock#uptimeMillis()} time base. */
    @UptimeMillisLong
    public long getEventTime() {
        return mAidlGestureIntent.eventTime;
    }
}
