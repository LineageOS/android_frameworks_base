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

package com.android.server.gesture;

import android.annotation.NonNull;
import android.view.gesture.GestureIntentSupport;
import android.view.gesture.IGestureIntentDetector;

import java.util.Objects;

/** Manages registered {@link IGestureIntentDetector}s. */
final class DetectorRegistry extends RemoteCallbackMap<IGestureIntentDetector, DetectorRecord> {

    @Override
    @NonNull
    DetectorRecord createWrapper(@NonNull IGestureIntentDetector detector) {
        return new DetectorRecord(detector);
    }

    /**
     * Registers a new detector or updates its support.
     *
     * @return {@code true} if support changed or newly registered.
     */
    boolean registerOrUpdate(
            @NonNull IGestureIntentDetector detector, @NonNull GestureIntentSupport support) {
        Objects.requireNonNull(detector, "detector cannot be null");
        Objects.requireNonNull(support, "support cannot be null");

        DetectorRecord detectorRecord = getOrRegister(detector);
        return detectorRecord != null && detectorRecord.updateSupport(support);
    }
}
