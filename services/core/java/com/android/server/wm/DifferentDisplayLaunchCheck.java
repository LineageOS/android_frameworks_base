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
import android.util.Slog;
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
public class DifferentDisplayLaunchCheck {
    private static final String TAG = "DifferentDisplayCheck";

    private static final int LOST_FOCUS_GRACE_PERIOD_MS = 3_000;
    private final ActivityTaskManagerService mService;
    private final SparseLongArray mUidToFocusLossTime = new SparseLongArray();
    private final Clock mClock;

    public DifferentDisplayLaunchCheck(ActivityTaskManagerService service) {
        this(service, Clock.SYSTEM_CLOCK);
    }

    @VisibleForTesting
    DifferentDisplayLaunchCheck(ActivityTaskManagerService service, Clock clock) {
        mService = service;
        mClock = clock;
    }

    void onTaskFocusChanged(@NonNull Task task, boolean focused) {
        if (!focused) {
            Slog.i(TAG, "Focus lost for Task " + task);
            mUidToFocusLossTime.put(task.effectiveUid, mClock.uptimeMillis());
            //TODO: clear focus cache
        }
    }

    boolean shouldBeBlocked(BalState state, int uid, WindowProcessController callerApp,
            BalExemptionCheck... checks) {
        if (excludedByInitialChecks(state, callerApp, checks)) {
            return false;
        }

        Task focusedTask = mService.mRootWindowContainer.getTopDisplayFocusedLeafTask();
        boolean isFocused = focusedTask != null && focusedTask.effectiveUid == uid;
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
