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

package com.android.server.wm;

import android.annotation.NonNull;
import android.os.Process;
import android.util.Slog;
import android.util.SparseIntArray;
import android.util.SparseLongArray;
import android.view.Display;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.Clock;
import com.android.server.wm.BackgroundActivityStartController.BalExemptionCheck;
import com.android.server.wm.BackgroundActivityStartController.BalState;

/**
 * Checks for launching on different display restrictions, which requires app to be focused or
 * focused within last {@link #LOST_FOCUS_GRACE_PERIOD_MS }.
 */
// TODO(b/535317893): Separate the class into repository and check logic and get rid of the plumbing
// calls in BackgroundActivityStartController..
public class DifferentDisplayLaunchCheck {
    private static final String TAG = "DifferentDisplayCheck";

    static final int LOST_FOCUS_GRACE_PERIOD_MS = 3_000;
    private final SparseLongArray mUidToFocusLossTime = new SparseLongArray();
    private final Clock mClock;
    private final SparseIntArray mUidOfLastFocusedTaskPerDisplay = new SparseIntArray();
    private int mFocusedDisplayId = Display.INVALID_DISPLAY;

    public DifferentDisplayLaunchCheck() {
        this(Clock.SYSTEM_CLOCK);
    }

    @VisibleForTesting
    DifferentDisplayLaunchCheck(Clock clock) {
        mClock = clock;
    }

    void onFocusedDisplayChanged(int focusedDisplayId) {
        final int previousFocusedUid = mUidOfLastFocusedTaskPerDisplay.get(
                mFocusedDisplayId, Process.INVALID_UID);

        Slog.d(TAG, "Focus shifted from display " + mFocusedDisplayId + " to display "
                + focusedDisplayId + " previous focused UID: " + previousFocusedUid);
        mFocusedDisplayId = focusedDisplayId;

        if (previousFocusedUid != Process.INVALID_UID) {
            mUidToFocusLossTime.put(previousFocusedUid, mClock.uptimeMillis());
        }
    }

    void onTaskFocusChanged(@NonNull Task task, boolean focused) {
        final int displayId = task.getDisplayId();
        final int effectiveUid = task.effectiveUid;
        if (displayId == Display.INVALID_DISPLAY) {
            Slog.w(TAG, "Received a focus event from a task without a valid display ID: " + task);
            return;
        }

        if (focused) {
            Slog.d(TAG, "Focus gained for Task " + task + " on display " + displayId);
            mUidOfLastFocusedTaskPerDisplay.put(displayId, effectiveUid);
        }

        if (!focused) {
            Slog.d(TAG, "Focus lost for Task " + task + " on display " + displayId);

            final int uidOfLastFocusedTask =
                    mUidOfLastFocusedTaskPerDisplay.get(displayId, Process.INVALID_UID);
            if (uidOfLastFocusedTask == effectiveUid) {
                mUidOfLastFocusedTaskPerDisplay.delete(displayId);
            }

            if (displayId == mFocusedDisplayId) {
                mUidToFocusLossTime.put(effectiveUid, mClock.uptimeMillis());
            }
            // TODO(b/535309893): clear focus cache when the last package is removed
        }
    }

    void onDisplayRemoved(int displayId) {
        final int uidOfLastFocusedTask =
                mUidOfLastFocusedTaskPerDisplay.get(mFocusedDisplayId, Process.INVALID_UID);
        if (mFocusedDisplayId == displayId && uidOfLastFocusedTask != Process.INVALID_UID) {
            mUidToFocusLossTime.put(uidOfLastFocusedTask, mClock.uptimeMillis());
        }

        mUidOfLastFocusedTaskPerDisplay.delete(displayId);

        if (mFocusedDisplayId == displayId) {
            mFocusedDisplayId = Display.INVALID_DISPLAY;
        }
    }

    boolean shouldBeBlocked(BalState state, int uid, WindowProcessController callerApp,
            BalExemptionCheck... checks) {
        if (excludedByInitialChecks(state, callerApp, checks)) {
            return false;
        }

        if (mFocusedDisplayId == Display.INVALID_DISPLAY) {
            Slog.w(TAG, "No display is focused.");
            return true;
        }

        final int uidOfLastFocusedTask =
                mUidOfLastFocusedTaskPerDisplay.get(mFocusedDisplayId, Process.INVALID_UID);
        boolean isFocused = uidOfLastFocusedTask == uid;
        if (isFocused) {
            return false;
        }

        long focusLossTime = mUidToFocusLossTime.get(uid, -1);
        if (focusLossTime == -1) {
            Slog.w(TAG, "Trying to launch on another display with no focus for uid: " + uid);
            return true;
        } else {
            long l = mClock.uptimeMillis() - focusLossTime;
            Slog.w(TAG, "Trying to launch on another display after " + l
                    + "ms of no focus for uid: " + uid);
            return l > LOST_FOCUS_GRACE_PERIOD_MS;
        }
    }

    /* quick initial checks/exemptions to verify if the main logic should be even run */
    private static boolean excludedByInitialChecks(BalState state,
            WindowProcessController callerApp, BalExemptionCheck[] checks) {
        int targetDisplayId = state.mCheckedOptions.getLaunchDisplayId();
        if (targetDisplayId == Display.INVALID_DISPLAY) { // quick return for empty display target
            return true;
        }
        if (callerApp != null && callerApp.isInstrumenting()) {
            return true;
        }
        for (BalExemptionCheck check : checks) {
            if (check.evaluate(state).allows()) {
                return true;
            }
        }
        return targetingSameDisplay(callerApp, targetDisplayId);
    }

    private static boolean targetingSameDisplay(WindowProcessController callerApp,
            int targetDisplayId) {
        int callerDisplayId = Display.INVALID_DISPLAY;
        if (callerApp != null) {
            TaskDisplayArea tda = callerApp.getTopActivityDisplayArea();
            if (tda != null) {
                callerDisplayId = tda.getDisplayId();
            }
        }
        return callerDisplayId == targetDisplayId;
    }
}
