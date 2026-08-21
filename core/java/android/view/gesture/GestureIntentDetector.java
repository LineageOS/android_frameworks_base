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
import android.annotation.NonNull;

import java.util.function.Consumer;

/** Interface for a detector of {@link GestureIntent}s. */
@Hide
public interface GestureIntentDetector {
    /** Returns the gesture intents supported by this detector. */
    @NonNull
    GestureIntentSupport getGestureIntentSupport();

    /** Subscribes a listener for gesture intents. */
    void addGestureIntentListener(
            @NonNull Consumer<GestureIntent> listener,
            @NonNull GestureIntentSubscriptionParams params);

    /** Unsubscribes a listener. */
    void removeGestureIntentListener(@NonNull Consumer<GestureIntent> listener);
}
