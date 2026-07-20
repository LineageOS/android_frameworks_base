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

import android.view.Choreographer;

/**
 * Default implementation of {@link ContentCaptureFrameScheduler} that delegates to
 * the Main UI Thread's {@link Choreographer}.
 */
class ChoreographerFrameScheduler implements ContentCaptureFrameScheduler {

    @Override
    public void postCallbackDelayed(Runnable action, long delayMillis) {
        Choreographer choreographer = Choreographer.getMainThreadInstance();
        if (choreographer != null) {
            choreographer.postCallbackDelayed(
                    Choreographer.CALLBACK_COMMIT, action, null, delayMillis);
        }
    }

    @Override
    public void removeCallbacks(Runnable action) {
        Choreographer choreographer = Choreographer.getMainThreadInstance();
        if (choreographer != null) {
            choreographer.removeCallbacks(Choreographer.CALLBACK_COMMIT, action, null);
        }
    }

    @Override
    public long getFrameTime() {
        Choreographer choreographer = Choreographer.getMainThreadInstance();
        if (choreographer != null) {
            try {
                return choreographer.getFrameTime();
            } catch (IllegalStateException ignored) {
                // Not in an active frame callback
            }
        }
        return -1;
    }

    @Override
    public long getLastFrameTimeNanos() {
        Choreographer choreographer = Choreographer.getMainThreadInstance();
        return choreographer != null ? choreographer.getLastFrameTimeNanos() : -1;
    }
}
