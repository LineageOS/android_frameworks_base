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
package com.android.server.wm;


import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

import static com.android.server.wm.ActivityRecord.INVALID_PID;
import static com.android.server.wm.ActivityTaskManagerService.getInputDispatchingTimeoutMillisLocked;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;
import static com.android.input.flags.Flags.enableAnrWarningCallbackInputDispatcher;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AnrTypes;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.os.Trace;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.SparseArray;
import android.view.InputApplicationHandle;

import com.android.internal.os.TimeoutRecord;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.FgThread;
import com.android.server.am.StackTracesDumpHelper;
import com.android.server.criticalevents.CriticalEventLog;
import com.android.server.utils.LongMethodTracer;
import com.android.window.flags.Flags;

import java.io.File;
import java.util.ArrayList;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Translates input channel tokens and app tokens to ProcessRecords and PIDs that AMS can use to
 * blame unresponsive apps. This class also handles dumping WMS state when an app becomes
 * unresponsive.
 */
class AnrController {
    /** Prevent spamming the traces because pre-dump cannot aware duplicated ANR. */
    private static final long PRE_DUMP_MIN_INTERVAL_MS = TimeUnit.SECONDS.toMillis(20);
    /** The timeout to detect if a monitor is held for a while. */
    private static final long PRE_DUMP_MONITOR_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(1);
    /** The last time pre-dump was executed. */
    private volatile long mLastPreDumpTimeMs;
    /**  The duration which a process should have its long method tracing turned on . */
    private static final int LONG_METHOD_TRACING_DURATION_MS = (int) TimeUnit.SECONDS.toMillis(3);
    /** The buffer duration for long method tracing, this should be longer than the ANR prelude. */
    private static final int LONG_METHOD_TRACING_BUFFER_MS = 300;

    private final SparseArray<ActivityRecord> mUnresponsiveAppByDisplay = new SparseArray<>();

    private final WindowManagerService mService;
    AnrController(WindowManagerService service) {
        mService = service;
    }

    void notifyAppUnresponsive(InputApplicationHandle applicationHandle,
            TimeoutRecord timeoutRecord) {
        try {
            timeoutRecord.mLatencyTracker.notifyAppUnresponsiveStarted();
            timeoutRecord.mLatencyTracker.preDumpIfLockTooSlowStarted();
            preDumpIfLockTooSlow(timeoutRecord);
            timeoutRecord.mLatencyTracker.preDumpIfLockTooSlowEnded();
            final ActivityRecord activity;
            timeoutRecord.mLatencyTracker.waitingOnGlobalLockStarted();
            IBinder focusToken = null;
            WindowState targetWindowState = null;
            InputTarget focusTarget = null;
            synchronized (mService.mGlobalLock) {
                timeoutRecord.mLatencyTracker.waitingOnGlobalLockEnded();
                activity = ActivityRecord.forTokenLocked(applicationHandle.token);
                if (activity == null) {
                    Slog.e(TAG_WM, "Unknown app appToken:" + applicationHandle.name
                            + ". Dropping notifyNoFocusedWindowAnr request");
                    return;
                } else if (activity.mAppStopped) {
                    Slog.d(TAG_WM, "App is in stopped state:" + applicationHandle.name
                            + ". Dropping notifyNoFocusedWindowAnr request");
                    return;
                }

                // App is unresponsive, but we are actively trying to give focus to a window.
                // Blame the window if possible since the window may not belong to the app.
                DisplayContent display = mService.mRoot.getDisplayContent(activity.getDisplayId());
                if (display != null) {
                    focusToken = display.getInputMonitor().mInputFocus;
                }

                focusTarget = calculateInputFocusBlameTargetLocked(activity);

                // Is the focus target not to be blamed? then blame the activity
                if (focusTarget == null) {
                    Slog.i(TAG_WM, "ANR in " + activity.getName() + ".  Reason: "
                            + timeoutRecord.mReason);
                    mUnresponsiveAppByDisplay.put(activity.getDisplayId(), activity);
                } else {
                    targetWindowState = focusTarget.getWindowState();
                }
            }

            if (focusTarget != null && notifyWindowUnresponsive(focusToken, timeoutRecord)) {
                Slog.i(TAG_WM, "Blamed " + targetWindowState.getName()
                        + " using pending focus request. Focused activity: "
                        + activity.getName());
            } else {
                activity.inputDispatchingTimedOut(timeoutRecord, INVALID_PID);
            }

            if (focusTarget == null) {
                dumpAnrStateAsync(activity, null /* windowState */, timeoutRecord.mReason);
            }

        } finally {
            timeoutRecord.mLatencyTracker.notifyAppUnresponsiveEnded();
        }
    }

    /**
     * Notify about a potential ANR before the ANR timeout fires.
     *
     * @param inputToken The token of the window that is potentially unresponsive.
     * @param pid The pid of the window that is potentially unresponsive.
     * @param eventId The ID of the input event that is being slow to process.
     * @param elapsedDurationMs The time in milliseconds that has elapsed since the input event was
     *     first sent.
     * @param timeoutDurationMs The total time in milliseconds after which an ANR would be declared.
     */
    void notifyPreWindowUnresponsive(@NonNull IBinder inputToken, @NonNull OptionalInt pid,
            int eventId, long elapsedDurationMs, long timeoutDurationMs) {

        if (!Flags.enableInputDispatcherLongMethodTracing()
                && !enableAnrWarningCallbackInputDispatcher()) {
            return;
        }

        final int targetPid;
        int uid = Process.INVALID_UID;
        final long remainingTimeMs = timeoutDurationMs - elapsedDurationMs;
        synchronized (mService.mGlobalLock) {
            // Try to resolve the real window:
            InputTarget target = mService.getInputTargetFromToken(inputToken);
            if (target != null) {
                targetPid = target.getPid();
                WindowState windowState = target.getWindowState();
                if (windowState != null && windowState.mActivityRecord != null) {
                    uid = windowState.mActivityRecord.getUid();
                }
            } else if (pid.isPresent()) {
                targetPid = pid.getAsInt();
            } else {
                Slog.w(TAG_WM, "failed to notify pre window unresponsive for unknown token=["
                        + inputToken + "] eventId=[" + eventId
                        + "]: no fallback PID provided, cannot enable long method tracing.");
                return;
            }
        }

        FrameworkStatsLog.write(FrameworkStatsLog.HALF_ANR_OCCURRED, targetPid,
                uid, remainingTimeMs);

        if (Flags.enableInputDispatcherLongMethodTracing()) {
            LongMethodTracer.trigger(targetPid, (int) Math.max(LONG_METHOD_TRACING_DURATION_MS,
                    remainingTimeMs + LONG_METHOD_TRACING_BUFFER_MS));
        }

        if (enableAnrWarningCallbackInputDispatcher() && uid != Process.INVALID_UID) {
            mService.mAmInternal.inputDispatchingTimedOutWarning(
                    uid,
                    eventId,
                    AnrTypes.ANR_TYPE_INPUT_DISPATCH,
                    elapsedDurationMs,
                    timeoutDurationMs
            );
        }
    }


    /**
     * Notify about a potential "No Focused Window" ANR before the ANR timeout fires.
     *
     * @param applicationHandle The handle of the application that is potentially unresponsive.
     * @param eventId The ID of the input event that is being slow to process.
     * @param elapsedDurationMs The time in milliseconds that has elapsed since the input event was
     *     first sent.
     * @param timeoutDurationMs The total time in milliseconds after which an ANR would be declared.
     */
    void notifyPreAppUnresponsive(@NonNull InputApplicationHandle applicationHandle, int eventId,
            long elapsedDurationMs, long timeoutDurationMs) {
        Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "notifyPreAppUnresponsive()");

        final ActivityRecord activity;
        final InputTarget focusTargetToBlame;
        synchronized (mService.mGlobalLock) {
            activity = ActivityRecord.forTokenLocked(applicationHandle.token);
            if (activity == null || activity.mAppStopped) {
                Slog.d(TAG_WM,
                        "Dropping notifyPreAppUnresponsive for app=" + applicationHandle.name);
                return;
            }
            focusTargetToBlame = Flags.enableInputDispatcherLongMethodTracing()
                    ? calculateInputFocusBlameTargetLocked(activity)
                    : null;
        }
        if (Flags.enableInputDispatcherLongMethodTracing()) {
            final long remainingTimeMs = timeoutDurationMs - elapsedDurationMs;
            triggerTracingForActivity(activity, applicationHandle.name,
                    focusTargetToBlame, remainingTimeMs);
        }
        if (enableAnrWarningCallbackInputDispatcher() && activity.hasProcess()) {
            mService.mAmInternal.inputDispatchingTimedOutWarning(
                    activity.getUid(),
                    eventId,
                    AnrTypes.ANR_TYPE_INPUT_DISPATCH_NO_FOCUSED_WINDOW,
                    elapsedDurationMs,
                    timeoutDurationMs);
        }
        Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
    }

    /**
     * Maybe trigger tracing for activity.
     * @param activity The activity to trigger tracing for.
     * @param name The name of the activity.
     * @param focusTargetToBlame The input target to blame, or null if no target should be blamed.
     */
    void triggerTracingForActivity(ActivityRecord activity, String name,
            @Nullable InputTarget focusTargetToBlame, long remainingTimeMs) {
        int pid = Process.INVALID_PID;
        if (focusTargetToBlame != null) {
            pid = focusTargetToBlame.getPid();
        } else if (activity.hasProcess()) {
            pid = activity.app.getPid();
        }
        if (pid != Process.INVALID_PID) {
            Slog.i(TAG_WM, "Triggering tracing for pid " + pid);
            FrameworkStatsLog.write(FrameworkStatsLog.HALF_ANR_OCCURRED,
                    pid, activity.getUid(), remainingTimeMs);
            // Call the signalling code.
            LongMethodTracer.trigger(pid, LONG_METHOD_TRACING_DURATION_MS);
        } else {
            // Can't blame any pids , log and return.
            Slog.e(TAG_WM, "Can't trigger tracing for appToken:" + name
                    + ": Unknown application");
        }
    }

    /**
     * Calculates the input target to blame for an ANR. If the current focus holder has held focus
     * for longer than the dispatching timeout, it is likely blocking the focus transition to the
     * unresponsive app. In that case, we blame the focus holder rather than the unresponsive app
     * itself.
     *
     * @param activity The activity being checked for unresponsiveness.
     * @return The input target to blame, or null if no target should be blamed.
     */
    private @Nullable InputTarget calculateInputFocusBlameTargetLocked(
            ActivityRecord activity) {
        final DisplayContent display = mService.mRoot.getDisplayContent(activity.getDisplayId());
        if (display == null) return null;

        final IBinder focusToken = display.getInputMonitor().mInputFocus;
        final InputTarget focusTarget = mService.getInputTargetFromToken(focusToken);
        if (focusTarget == null) return null;

        final WindowState targetWindowState = focusTarget.getWindowState();
        if (targetWindowState == null) return null;

        // Check if we have a recent focus request, newer than the dispatch timeout,
        // then ignore the focus request.
        final long focusRequestAge = SystemClock.uptimeMillis()
                - display.getInputMonitor().mInputFocusRequestTimeMillis;
        final long timeout = getInputDispatchingTimeoutMillisLocked(
                targetWindowState.getActivityRecord());

        if (focusRequestAge >= timeout) {
            return focusTarget;
        }
        return null;
    }

    /**
     * Notify a window was unresponsive.
     *
     * @param token         - the input token of the window
     * @param pid           - the pid of the window, if known
     * @param timeoutRecord - details for the timeout
     */
    void notifyWindowUnresponsive(@NonNull IBinder token, @NonNull OptionalInt pid,
            @NonNull TimeoutRecord timeoutRecord) {
        try {
            timeoutRecord.mLatencyTracker.notifyWindowUnresponsiveStarted();
            if (notifyWindowUnresponsive(token, timeoutRecord)) {
                return;
            }
            if (!pid.isPresent()) {
                Slog.w(TAG_WM, "Failed to notify that window token=" + token
                        + " was unresponsive.");
                return;
            }
            notifyWindowUnresponsive(pid.getAsInt(), timeoutRecord);
        } finally {
            timeoutRecord.mLatencyTracker.notifyWindowUnresponsiveEnded();
        }
    }

    /**
     * Notify a window identified by its input token was unresponsive.
     *
     * @return true if the window was identified by the given input token and the request was
     *         handled, false otherwise.
     */
    private boolean notifyWindowUnresponsive(@NonNull IBinder inputToken,
            TimeoutRecord timeoutRecord) {
        timeoutRecord.mLatencyTracker.preDumpIfLockTooSlowStarted();
        preDumpIfLockTooSlow(timeoutRecord);
        timeoutRecord.mLatencyTracker.preDumpIfLockTooSlowEnded();
        final int pid;
        final boolean aboveSystem;
        final ActivityRecord activity;
        final WindowState windowState;
        timeoutRecord.mLatencyTracker.waitingOnGlobalLockStarted();
        synchronized (mService.mGlobalLock) {
            timeoutRecord.mLatencyTracker.waitingOnGlobalLockEnded();
            InputTarget target = mService.getInputTargetFromToken(inputToken);
            if (target == null) {
                return false;
            }
            windowState = target.getWindowState();
            pid = target.getPid();
            if (windowState != null) {
                // Blame the activity if the input token belongs to the window. If the target is
                // embedded, then we will blame the pid instead.
                activity = (windowState.mInputChannelToken == inputToken)
                        ? windowState.mActivityRecord : null;
                aboveSystem = isWindowAboveSystem(windowState);
            } else {
                // Embedded windows without a host window state are assumed to be above 
                // system layers
                activity = null;
                aboveSystem = true;
            }
            Slog.i(TAG_WM, "ANR in " + target + ". Reason:" + timeoutRecord.mReason);
        }
        if (activity != null) {
            activity.inputDispatchingTimedOut(timeoutRecord, pid);
        } else {
            mService.mAmInternal.inputDispatchingTimedOut(pid, aboveSystem, timeoutRecord);
        }
        dumpAnrStateAsync(activity, windowState, timeoutRecord.mReason);
        return true;
    }

    /**
     * Notify a window owned by the provided pid was unresponsive.
     */
    private void notifyWindowUnresponsive(int pid, TimeoutRecord timeoutRecord) {
        Slog.i(TAG_WM,
                "ANR in input window owned by pid=" + pid + ". Reason: " + timeoutRecord.mReason);
        // We cannot determine the z-order of the window, so place the anr dialog as high
        // as possible.
        mService.mAmInternal.inputDispatchingTimedOut(pid, true /*aboveSystem*/, timeoutRecord);
        dumpAnrStateAsync(null /* activity */, null /* windowState */, timeoutRecord.mReason);
    }

    /**
     * Notify a window was responsive after previously being unresponsive.
     *
     * @param token - the input token of the window
     * @param pid - the pid of the window, if known
     */
    void notifyWindowResponsive(@NonNull IBinder token, @NonNull OptionalInt pid) {
        if (notifyWindowResponsive(token)) {
            return;
        }
        if (!pid.isPresent()) {
            Slog.w(TAG_WM, "Failed to notify that window token=" + token + " was responsive.");
            return;
        }
        notifyWindowResponsive(pid.getAsInt());
    }

    /**
     * Notify a window identified by its input token was responsive after previously being
     * unresponsive.
     *
     * @return true if the window was identified by the given input token and the request was
     *         handled, false otherwise.
     */
    private boolean notifyWindowResponsive(@NonNull IBinder inputToken) {
        final int pid;
        synchronized (mService.mGlobalLock) {
            InputTarget target = mService.getInputTargetFromToken(inputToken);
            if (target == null) {
                return false;
            }
            pid = target.getPid();
        }
        mService.mAmInternal.inputDispatchingResumed(pid);
        return true;
    }

    /**
     * Notify a window owned by the provided pid was responsive after previously being unresponsive.
     */
    private void notifyWindowResponsive(int pid) {
        mService.mAmInternal.inputDispatchingResumed(pid);
    }

    /**
     * If we reported an unresponsive apps to AMS, notify AMS that the app is now responsive if a
     * window belonging to the app gets focused.
     * <p>
     * @param newFocus new focused window
     */
    void onFocusChanged(WindowState newFocus) {
        ActivityRecord unresponsiveApp;
        synchronized (mService.mGlobalLock) {
            unresponsiveApp = mUnresponsiveAppByDisplay.get(newFocus.getDisplayId());
            if (unresponsiveApp == null || unresponsiveApp != newFocus.mActivityRecord) {
                return;
            }
        }
        mService.mAmInternal.inputDispatchingResumed(unresponsiveApp.getPid());
        mUnresponsiveAppByDisplay.remove(newFocus.getDisplayId());
    }

    /**
     * Pre-dump stack trace if the locks of activity manager or window manager (they may be locked
     * in the path of reporting ANR) cannot be acquired in time. That provides the stack traces
     * before the real blocking symptom has gone.
     * <p>
     * Do not hold the {@link WindowManagerGlobalLock} while calling this method.
     */
    private void preDumpIfLockTooSlow(TimeoutRecord timeoutRecord) {
        if (!Build.IS_DEBUGGABLE)  {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        if (mLastPreDumpTimeMs > 0 && now - mLastPreDumpTimeMs < PRE_DUMP_MIN_INTERVAL_MS) {
            return;
        }
        Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "preDumpIfLockTooSlow()");
        try {
            final boolean[] shouldDumpSf = { true };
            final ArrayMap<String, Runnable> monitors = new ArrayMap<>(2);
            monitors.put(TAG_WM, mService::monitor);
            monitors.put("ActivityManager", mService.mAmInternal::monitor);
            final CountDownLatch latch = new CountDownLatch(monitors.size());
            // The pre-dump will execute if one of the monitors doesn't complete within
            // the timeout.
            for (int i = 0; i < monitors.size(); i++) {
                final String name = monitors.keyAt(i);
                final Runnable monitor = monitors.valueAt(i);
                // Always create new thread to avoid noise of existing threads. Suppose here won't
                // create too many threads because it means that watchdog will be triggered first.
                new Thread() {
                    @Override
                    public void run() {
                        monitor.run();
                        latch.countDown();
                        final long elapsed = SystemClock.uptimeMillis() - now;
                        if (elapsed > PRE_DUMP_MONITOR_TIMEOUT_MS) {
                            Slog.i(TAG_WM, "Pre-dump acquired " + name + " in " + elapsed + "ms");
                        } else if (TAG_WM.equals(name)) {
                            // Window manager is the main client of SurfaceFlinger.
                            // If window manager is responsive, the stack traces
                            // of SurfaceFlinger may not be important.
                            shouldDumpSf[0] = false;
                        }
                    };
                }.start();
            }
            try {
                if (latch.await(PRE_DUMP_MONITOR_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    return;
                }
            } catch (InterruptedException ignored) { }
            mLastPreDumpTimeMs = now;
            Slog.i(TAG_WM, "Pre-dump for unresponsive");

            final ArrayList<Integer> firstPids = new ArrayList<>(1);
            firstPids.add(WindowManagerService.MY_PID);
            ArrayList<Integer> nativePids = null;
            final int[] pids = shouldDumpSf[0]
                    ? Process.getPidsForCommands(new String[] { "/system/bin/surfaceflinger" })
                    : null;
            if (pids != null) {
                nativePids = new ArrayList<>(1);
                for (int pid : pids) {
                    nativePids.add(pid);
                }
            }

            String criticalEvents =
                    CriticalEventLog.getInstance().logLinesForSystemServerTraceFile();
            final File tracesFile =
                    StackTracesDumpHelper.dumpStackTraces(
                            firstPids,
                            null /* processCpuTracker */,
                            null /* lastPids */,
                            CompletableFuture.completedFuture(nativePids),
                            null /* logExceptionCreatingFile */,
                            null /* firstPidEndOffset */,
                            "Pre-dump",
                            criticalEvents,
                            null /* extraHeaders */,
                            Runnable::run /* auxiliaryTaskExecutor */,
                            null /* firstPidFilePromise */,
                            null /* latencyTracker */,
                            timeoutRecord);
            if (tracesFile != null) {
                tracesFile.renameTo(
                        new File(tracesFile.getParent(), tracesFile.getName() + "_pre"));
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }

    }

    /**
     * Executes asynchronously on the fg thread not to block the stack dump for
     * the ANRing processes.
     */
    private void dumpAnrStateAsync(ActivityRecord activity, WindowState windowState,
            String reason) {
        FgThread.getExecutor().execute(() -> {
            try {
                Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "dumpAnrStateLocked()");
                synchronized (mService.mGlobalLock) {
                    mService.saveANRStateLocked(activity, windowState, reason);
                    mService.mAtmService.saveANRState(activity, reason);
                }
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
            }
        });
    }

    private boolean isWindowAboveSystem(@NonNull WindowState windowState) {
        int systemAlertLayer = mService.mPolicy.getWindowLayerFromTypeLw(
                TYPE_APPLICATION_OVERLAY, windowState.mOwnerCanAddInternalSystemWindow);
        return windowState.mBaseLayer > systemAlertLayer;
    }
}
