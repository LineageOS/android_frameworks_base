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

import android.view.gesture.AidlGestureIntentSupport;
import android.view.gesture.AidlGestureIntentSubscriptionParams;
import android.view.gesture.IGestureIntentListener;
import android.view.gesture.IGestureIntentDetector;

/**
 * The service interface for managing gesture intents.
 *
 * @hide
 */
interface IGestureIntentManager {
    /**
     * Adds a gesture intent listener with given subscription params.
     *
     * <p>If the provided listener was already added, the subscription is updated with the new
     * params.
     */
    @RequiresNoPermission
    oneway void addGestureIntentListener(
            in IGestureIntentListener listener, in AidlGestureIntentSubscriptionParams params);

    /**
     * Removes a gesture intent listener.
     *
     * <p>If the provided listener was never added, this method is a no-op.
     */
    @RequiresNoPermission
    oneway void removeGestureIntentListener(in IGestureIntentListener listener);

    /**
     * Adds a gesture intent detector.
     *
     * <p>If the provided detector was already added, this method is a no-op.
     */
    @EnforcePermission("android.Manifest.permission.INJECT_GESTURE_INTENTS")
    oneway void addGestureIntentDetector(
            in IGestureIntentDetector detector, in AidlGestureIntentSupport support);

    /**
     * Removes a gesture intent detector.
     *
     * <p>If the provided detector was never added, this method is a no-op.
     */
    @EnforcePermission("android.Manifest.permission.INJECT_GESTURE_INTENTS")
    oneway void removeGestureIntentDetector(in IGestureIntentDetector detector);

    /** Returns the gesture intent support. */
    @RequiresNoPermission
    AidlGestureIntentSupport getGestureIntentSupport();
}
