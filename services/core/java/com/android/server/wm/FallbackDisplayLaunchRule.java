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

import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_REAL_CALLING_PROCESS_TDA;
import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA;
import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_TARGET_ACTIVITY_PROCESS_TDA;
import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA;
import static android.window.FallbackDisplayLaunchRuleData.MAX_FALLBACK;

import static com.android.server.wm.DisplayLaunchRule.Result.STATUS_CANDIDATE;
import static com.android.server.wm.DisplayLaunchRule.Result.STATUS_UNRESOLVED;
import static com.android.server.wm.LaunchParamsUtil.canPlaceEntityOnDisplay;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.window.FallbackDisplayLaunchRuleData;

/** Rule for evaluating fallback display routing strategies. */
class FallbackDisplayLaunchRule extends DisplayLaunchRule {

    private final ActivityTaskManagerService mService;
    private final FallbackDisplayLaunchRuleData mData;

    FallbackDisplayLaunchRule(@NonNull ActivityTaskManagerService service,
            @NonNull FallbackDisplayLaunchRuleData data) {
        mService = service;
        mData = data;
    }

    @Override
    @NonNull
    Result evaluate(@NonNull LaunchArgs args, @NonNull Result currentResult) {
        if (currentResult.hasCandidate()) {
            return currentResult;
        }
        final int[] fallbacks = mData.getFallbacks();
        for (int i = 0; i < fallbacks.length; i++) {
            final int fallbackIndex = fallbacks[i];
            final DisplayAreaFallback fallback = FALLBACKS[fallbackIndex];
            final Result candidate = fallback.evaluate(args, mService);
            if (candidate != null) {
                return resolveAsFinalIfNeeded(candidate);
            }
        }
        return new Result(null, "no-fallback-resolved", STATUS_UNRESOLVED);
    }

    @NonNull
    private Result resolveAsFinalIfNeeded(@NonNull Result result) {
        return mData.shouldResolveAsFinal() ? result.withFinalStatus() : result;
    }

    @FunctionalInterface
    private interface DisplayAreaFallback {
        @Nullable
        Result evaluate(@NonNull LaunchArgs args, @NonNull ActivityTaskManagerService atms);
    }

    private static final DisplayAreaFallback LAUNCHING_RECORD_FALLBACK = (args, atms) -> {
        final ActivityRecord targetActivity = args.startActivity();
        if (targetActivity == null) {
            return null;
        }
        final WindowProcessController startingProcess = atms.getProcessController(
                targetActivity.launchedFromPid, targetActivity.launchedFromUid);
        if (startingProcess == null) {
            return null;
        }
        final ActivityStarter.Request request = args.request();
        final TaskDisplayArea tda = startingProcess.getTopActivityDisplayArea();
        if (!canPlaceEntityOnDisplay(tda, targetActivity, request, atms)) {
            return null;
        }
        return new Result(tda, "display-area-for-launching-record", STATUS_CANDIDATE);
    };

    private static final DisplayAreaFallback RECORD_FALLBACK = (args, atms) -> {
        final ActivityRecord targetActivity = args.startActivity();
        if (targetActivity == null) {
            return null;
        }
        final WindowProcessController targetProcess = atms.getProcessController(
                targetActivity.getProcessName(), targetActivity.getUid());
        if (targetProcess == null) {
            return null;
        }
        final ActivityStarter.Request request = args.request();
        final TaskDisplayArea tda = targetProcess.getTopActivityDisplayArea();
        if (!canPlaceEntityOnDisplay(tda, targetActivity, request, atms)) {
            return null;
        }
        return new Result(tda, "display-area-for-record", STATUS_CANDIDATE);
    };

    private static final DisplayAreaFallback SOURCE_PROCESS_FALLBACK = (args, atms) -> {
        final ActivityStarter.Request request = args.request();
        if (request == null) {
            return null;
        }
        final WindowProcessController realCallingProcess = atms.getProcessController(
                request.realCallingPid, request.realCallingUid);
        if (realCallingProcess == null) {
            return null;
        }
        final ActivityRecord activityRecord = args.startActivity();
        final TaskDisplayArea tda = realCallingProcess.getTopActivityDisplayArea();
        if (!canPlaceEntityOnDisplay(tda, activityRecord, request, atms)) {
            return null;
        }
        return new Result(tda, "display-area-from-source-process", STATUS_CANDIDATE);
    };

    private static final DisplayAreaFallback DEFAULT_FALLBACK = (args, atms) -> {
        final TaskDisplayArea focusedDisplayArea =
                atms.mRootWindowContainer.getTopFocusedDisplayContent().getDefaultTaskDisplayArea();
        final ActivityRecord activityRecord = args.startActivity();
        final ActivityStarter.Request request = args.request();
        if (canPlaceEntityOnDisplay(focusedDisplayArea, activityRecord, request, atms)) {
            return new Result(focusedDisplayArea, "display-area-from-top-focused-fallback",
                    STATUS_CANDIDATE);
        }
        return new Result(null, "display-area-from-root-default-fallback", STATUS_CANDIDATE);
    };

    private static final DisplayAreaFallback[] FALLBACKS = new DisplayAreaFallback[
            MAX_FALLBACK + 1];

    static {
        FALLBACKS[FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA] = LAUNCHING_RECORD_FALLBACK;
        FALLBACKS[FALLBACK_TARGET_ACTIVITY_PROCESS_TDA] = RECORD_FALLBACK;
        FALLBACKS[FALLBACK_REAL_CALLING_PROCESS_TDA] = SOURCE_PROCESS_FALLBACK;
        FALLBACKS[FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA] = DEFAULT_FALLBACK;
    }
}
