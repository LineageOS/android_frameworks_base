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

package android.animation;

import android.annotation.Hide;
import android.os.PerfettoCategories;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.Trace;
import android.ravenwood.annotation.RavenwoodIgnore;
import android.ravenwood.annotation.RavenwoodKeepPartialClass;
import android.util.ArrayMap;
import android.util.Log;
import android.view.flags.Flags;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;

import java.util.function.LongSupplier;

/**
 * Helper class for detecting animation leaks and tracing long-running frame callbacks.
 *
 * <p>A callback that keeps requesting frames for longer than {@link #LEAK_THRESHOLD_MS} is
 * considered a potential leak. Once that threshold is crossed, its frame dispatches are wrapped in
 * a {@code [leak?]} trace section, and (the first time) an instant trace event is emitted so it can
 * be spotted in a Perfetto trace.
 */
@Hide
@RavenwoodKeepPartialClass(comment = "leak detector is disabled for now", bug = 539663939)
public class AnimationLeakDetector {
    private static final String TAG = "AnimationLeakDetector";

    /** Default running-time threshold above which a callback is considered a potential leak. */
    private static final long LEAK_THRESHOLD_MS = 60 * 60 * 1000; // 1 hour

    /**
     * System property key to override {@link #LEAK_THRESHOLD_MS} (in milliseconds). Useful for
     * local debugging so a leak can be triggered without waiting an hour, e.g.:
     * {@code adb shell setprop persist.debug.animation_leaks.threshold_ms 10000}
     */
    private static final String DEBUG_LEAKS_THRESHOLD_MS_KEY =
            "persist.debug.animation_leaks.threshold_ms";

    /**
     * System property key to force-enable leak detection, bypassing the
     * {@link Flags#animationLeakDetection()} aconfig flag. Intended for developers who want to run
     * detection regardless of the flag state:
     * {@code adb shell setprop persist.debug.animation_leaks.force_enable true}
     */
    private static final String DEBUG_LEAKS_FORCE_ENABLE_KEY =
            "persist.debug.animation_leaks.force_enable";

    /**
     * System property key used to enable capturing the callstack of where each animator is started.
     *
     * <p>How it works: when enabled, the start callstack is captured and cached for every animator
     * as soon as it is added (see {@link #captureStartStackIfNeeded}). It is then emitted into the
     * trace only once the animator is flagged as a potential leak. Caching the callstack up front
     * means it is available even if tracing was not running when the animator started.
     *
     * <p><b>WARNING:</b> capturing a callstack on every animator start is EXTREMELY expensive and
     * must only be enabled for local debugging. To enable, run:
     * {@code adb shell setprop persist.debug.animation_leaks.callstacks true}
     */
    private static final String DEBUG_LEAKS_CALLSTACKS_KEY =
            "persist.debug.animation_leaks.callstacks";

    private static volatile boolean sCallstacksResolved = false;
    private static volatile boolean sEnableLeaksCallstacks = false;

    /** Per-callback leak tracking state. */
    private final ArrayMap<AnimationHandler.AnimationFrameCallback, LeakState> mTracked =
            new ArrayMap<>();

    /** Sentinel meaning "no animation frame has been observed yet". */
    private static final long NO_FRAME_TIME = Long.MIN_VALUE;

    /** Frame time of the most recent frame observed across all callbacks. */
    private long mLatestFrameTime = NO_FRAME_TIME;

    /** Frame time of the frame immediately preceding {@link #mLatestFrameTime}. */
    private long mPreviousFrameTime = NO_FRAME_TIME;

    /** Clock used to measure running time; injectable for testing. */
    private final LongSupplier mClock;

    /** Running-time threshold (ms) above which a callback is reported as a potential leak. */
    private final long mThresholdMs;

    AnimationLeakDetector() {
        this(SystemClock::uptimeMillis);
    }

    /** Test-only constructor allowing a custom clock. */
    @VisibleForTesting
    public AnimationLeakDetector(LongSupplier clock) {
        mClock = clock;
        mThresholdMs = SystemProperties.getLong(DEBUG_LEAKS_THRESHOLD_MS_KEY, LEAK_THRESHOLD_MS);
    }

    /**
     * Whether leak detection should run. Normally gated by the
     * {@link Flags#animationLeakDetection()} aconfig flag, but can be force-enabled (bypassing the
     * flag) for local debugging via {@link #DEBUG_LEAKS_FORCE_ENABLE_KEY}.
     */
    @RavenwoodIgnore(comment = "leak detector is disabled for now", bug = 539663939)
    static boolean isEnabled() {
        return Flags.animationLeakDetection()
                || SystemProperties.getBoolean(DEBUG_LEAKS_FORCE_ENABLE_KEY, false);
    }

    private static boolean isCallstackCaptureEnabled() {
        if (!sCallstacksResolved) {
            sEnableLeaksCallstacks = SystemProperties.getBoolean(DEBUG_LEAKS_CALLSTACKS_KEY, false);
            sCallstacksResolved = true;
        }
        return sEnableLeaksCallstacks;
    }

    private static String getTraceEventName(AnimationHandler.AnimationFrameCallback callback) {
        return callback.getNameForTrace() + "@" + System.identityHashCode(callback);
    }

    /**
     * Caches the callstack of where the animator is started, so it can be emitted into the trace
     * later if the animator turns out to be a leak. Only does anything when
     * {@link #DEBUG_LEAKS_CALLSTACKS_KEY} is set, as it is EXTREMELY expensive.
     */
    void captureStartStackIfNeeded(AnimationHandler.AnimationFrameCallback callback) {
        if (isCallstackCaptureEnabled()) {
            getOrCreateState(callback).startStack = Thread.currentThread().getStackTrace();
        }
    }

    /** Removes the callback from all leak tracking state. */
    public void removeCallback(AnimationHandler.AnimationFrameCallback callback) {
        mTracked.remove(callback);
    }

    private LeakState getOrCreateState(AnimationHandler.AnimationFrameCallback callback) {
        LeakState state = mTracked.get(callback);
        if (state == null) {
            state = new LeakState(mClock.getAsLong());
            mTracked.put(callback, state);
        }
        return state;
    }

    /**
     * Detects whether {@code callback} has been running for longer than {@link #LEAK_THRESHOLD_MS}
     * and, if so, reports it once and wraps its frame dispatch in a {@code [leak?]} trace section.
     * The callback's start time is recorded on its first frame so leaks can be detected even when
     * tracing is off.
     *
     * <p>A leaked animation requests a frame on <em>every</em> frame. If this callback was not
     * dispatched on the immediately preceding frame, it is not continuously animating (e.g. it went
     * idle and is now being reused), so its running-time window is reset and it becomes eligible to
     * be reported again.
     */
    @VisibleForTesting
    public void detectLeaks(AnimationHandler.AnimationFrameCallback callback, long frameTime) {
        // Advance the frame bookkeeping once per frame (on the first callback dispatched in it).
        if (frameTime != mLatestFrameTime) {
            mPreviousFrameTime = mLatestFrameTime;
            mLatestFrameTime = frameTime;
        }

        final long currentTime = mClock.getAsLong();
        final LeakState state = getOrCreateState(callback);

        // Reset the window if the callback skipped at least one frame since it last ran.
        if (state.lastFrameTime != mPreviousFrameTime) {
            state.startTimeMs = currentTime;
            state.reported = false;
        }
        state.lastFrameTime = frameTime;

        final long runningTimeMs = currentTime - state.startTimeMs;
        final boolean isLeaking = runningTimeMs > mThresholdMs;

        if (isLeaking) {
            reportLeakOnce(callback, state, runningTimeMs);
        }

        // Wrap the dispatch in a trace section only when this callback looks like a
        // leak and tracing is active (building the section name is not free).
        final boolean traceLeak = isLeaking && Trace.isEnabled();
        if (traceLeak) {
            Trace.beginSection("[leak?]AnimationFrameCallback:" + getTraceEventName(callback)
                    + " running for " + (runningTimeMs / 60_000) + " min");
        }
        try {
            callback.doAnimationFrame(frameTime);
        } finally {
            if (traceLeak) {
                Trace.endSection();
            }
        }
    }

    /**
     * Reports the leak at most once per callback. Always logs a {@link Log#wtf} so leaks surface
     * even when tracing is off. When tracing is active, also emits an instant event and (if the
     * local debugging option is enabled) the cached start callstack.
     */
    private void reportLeakOnce(AnimationHandler.AnimationFrameCallback callback, LeakState state,
            long runningTimeMs) {
        if (state.reported) {
            return;
        }
        state.reported = true;
        final String message = "[LEAK?] " + callback.getNameForTrace()
                + " running for " + (runningTimeMs / 60_000) + " min";
        Log.wtf(TAG, message);

        if (!Trace.isEnabled()) {
            return;
        }
        Trace.instant(Trace.TRACE_TAG_VIEW, message);

        // Very expensive, and emitted only once (here, the first time the leak is detected), so it
        // is only captured if a trace was already recording at that moment.
        final StackTraceElement[] startStack = state.startStack;
        if (startStack != null && PerfettoCategories.ANIMATION_LEAKS.isEnabled()) {
            PerfettoTrace.expensiveDebugCallStack(
                    PerfettoCategories.ANIMATION_LEAKS,
                    "AnimatorStart:" + getTraceEventName(callback),
                    startStack).emit();
        }
    }

    /** Mutable per-callback leak tracking state. One instance is allocated per tracked callback. */
    private static final class LeakState {
        /** Time (from {@link #mClock}) at which the callback's current run started. */
        long startTimeMs;

        /** Frame time at which this callback was last dispatched. */
        long lastFrameTime = NO_FRAME_TIME;

        /** Whether this callback has already been reported as a potential leak. */
        boolean reported;

        /** Start callstack, only captured when {@link #DEBUG_LEAKS_CALLSTACKS_KEY} is set. */
        StackTraceElement[] startStack;

        LeakState(long startTimeMs) {
            this.startTimeMs = startTimeMs;
        }
    }
}
