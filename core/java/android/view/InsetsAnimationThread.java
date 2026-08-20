/*
 * Copyright (C) 2020 The Android Open Source Project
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

package android.view;

import android.annotation.Hide;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.os.Trace;

/**
 * Thread to be used for inset animations to be running off the main thread.
 */
@Hide
public class InsetsAnimationThread extends HandlerThread {

    private static final Runnable RELEASE_SAFELY = InsetsAnimationThread::releaseSafely;

    private static InsetsAnimationThread sInstance;
    private static Handler sHandler;
    private static long sKeepAliveUntilMs;
    private static boolean sReleasing;

    private InsetsAnimationThread() {
        // TODO: Should this use higher priority?
        super("InsetsAnimations");
    }

    private static void ensureThreadLocked() {
        if (sInstance == null) {
            sInstance = new InsetsAnimationThread();
            sInstance.start();
            sInstance.getLooper().setTraceTag(Trace.TRACE_TAG_VIEW);
            sHandler = new Handler(sInstance.getLooper());
        }
    }

    private static void releaseSafely() {
        synchronized (InsetsAnimationThread.class) {
            if (sInstance == null) {
                return;
            }
            sInstance.getLooper().quitSafely();
            sInstance = null;
            sHandler = null;
            sReleasing = false;
            sKeepAliveUntilMs = 0;
        }
    }

    /**
     * Stops the thread and frees any resources occupied by the instance of this class. The process
     * might be delayed to fulfill what keepAlive specifies.
     */
    public static void release() {
        synchronized (InsetsAnimationThread.class) {
            if (sInstance == null) {
                return;
            }
            sHandler.postDelayed(
                    RELEASE_SAFELY,
                    Math.max(sKeepAliveUntilMs - SystemClock.uptimeMillis(), 0));
            sReleasing = true;
        }
    }

    /**
     * Specifies how long this thread should remain alive in milliseconds.
     *
     * @param durationMs the duration in milliseconds.
     */
    public static void keepAlive(long durationMs) {
        synchronized (InsetsAnimationThread.class) {
            final long now = SystemClock.uptimeMillis();
            sKeepAliveUntilMs = Math.max(now + durationMs, sKeepAliveUntilMs);
            if (sReleasing) {
                sHandler.removeCallbacks(RELEASE_SAFELY);
                sHandler.postDelayed(
                        RELEASE_SAFELY,
                        Math.max(sKeepAliveUntilMs - now, 0));
            }
        }
    }

    public static InsetsAnimationThread get() {
        synchronized (InsetsAnimationThread.class) {
            ensureThreadLocked();
            return sInstance;
        }
    }

    public static Handler getHandler() {
        synchronized (InsetsAnimationThread.class) {
            ensureThreadLocked();
            return sHandler;
        }
    }
}
