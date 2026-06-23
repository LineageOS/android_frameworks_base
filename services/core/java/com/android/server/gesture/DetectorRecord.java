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
import android.annotation.Nullable;
import android.view.gesture.GestureIntentSupport;
import android.view.gesture.IGestureIntentDetector;

import com.android.internal.annotations.GuardedBy;

import java.util.Objects;

/**
 * Encapsulates a registered {@link IGestureIntentDetector} hardware detector and its capabilities.
 */
final class DetectorRecord {
    private final IGestureIntentDetector mDetector;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private GestureIntentSupport mSupport = null;

    DetectorRecord(@NonNull IGestureIntentDetector detector) {
        mDetector = Objects.requireNonNull(detector, "detector cannot be null");
    }

    /** Returns the underlying binder interface for this detector. */
    @NonNull
    IGestureIntentDetector getDetector() {
        return mDetector;
    }

    /** Updates the gesture intent support and returns {@code true} if it changed. */
    boolean updateSupport(@NonNull GestureIntentSupport support) {
        synchronized (mLock) {
            if (Objects.equals(mSupport, support)) {
                return false;
            }
            mSupport = support;
            return true;
        }
    }

    /** Returns the current gesture intent support for this detector. */
    @Nullable
    GestureIntentSupport getSupport() {
        synchronized (mLock) {
            return mSupport;
        }
    }
}
