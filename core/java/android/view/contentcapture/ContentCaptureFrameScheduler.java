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

package android.view.contentcapture;

import android.annotation.Hide;
import android.view.Choreographer;

/**
 * Abstraction over {@link Choreographer} to allow mocking/faking in tests.
 */
@Hide
public interface ContentCaptureFrameScheduler {
    /**
     * Posts a callback to be run after a delay. If no frame scheduler or main-thread
     * Choreographer is available, this is a no-op.
     *
     * @param action The callback to run.
     * @param delayMillis The delay in milliseconds.
     */
    void postCallbackDelayed(Runnable action, long delayMillis);

    /**
     * Removes a pending callback. If no frame scheduler or main-thread
     * Choreographer is available, this is a no-op.
     *
     * @param action The callback to remove.
     */
    void removeCallbacks(Runnable action);

    /**
     * Returns the time in milliseconds when the current frame started.
     *
     * @return The frame time in milliseconds, or {@code -1} if no frame callback is in progress
     *         or no frame scheduler is available.
     */
    long getFrameTime();

    /**
     * Returns the time in nanoseconds when the last frame started.
     *
     * @return The last frame time in nanoseconds, or {@code -1} if no frame scheduler is
     *         available.
     */
    long getLastFrameTimeNanos();
}
