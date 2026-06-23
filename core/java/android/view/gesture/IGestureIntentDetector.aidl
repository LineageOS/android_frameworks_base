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

/**
 * The interface for detecting gesture intents.
 *
 * @hide
 */
oneway interface IGestureIntentDetector {
    /**
     * Adds a gesture intent listener with given subscription params.
     *
     * <p>If the provided listener was already added, the subscription is updated with the new
     * params.
     */
    void addGestureIntentListener(
            in IGestureIntentListener listener,
            in AidlGestureIntentSubscriptionParams params);

    /**
     * Removes a gesture intent listener.
     *
     * <p>If the provided listener was never added, this method is a no-op.
     */
    void removeGestureIntentListener(in IGestureIntentListener listener);
}
