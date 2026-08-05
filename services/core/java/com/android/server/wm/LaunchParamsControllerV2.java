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

import static android.app.WindowConfiguration.windowingModeToString;
import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA;
import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_REAL_CALLING_PROCESS_TDA;
import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA;
import static android.window.FallbackDisplayLaunchRuleData.FALLBACK_TARGET_ACTIVITY_PROCESS_TDA;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_TARGET_TASK_TDA;

import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_TASKS_LAUNCH_PARAMS;
import static com.android.server.wm.DisplayLaunchRule.Result.STATUS_UNRESOLVED;

import android.annotation.NonNull;
import android.window.FallbackDisplayLaunchRuleData;
import android.window.PreferredDisplayLaunchRuleData;

import com.android.internal.protolog.ProtoLog;

import java.util.ArrayList;
import java.util.List;

/** Calculates display and params for activity launches by the registered rules. */
class LaunchParamsControllerV2 {
    private final ActivityTaskManagerService mService;
    private final List<DisplayLaunchRule> mDisplayRules = new ArrayList<>();

    LaunchParamsControllerV2(@NonNull ActivityTaskManagerService service) {
        mService = service;
        registerDefaultRules();
    }

    /**
     * Adds default registered rules before IPC from Shell is called.
     */
    private void registerDefaultRules() {
        setDisplayRules(List.of(
                new PreferredDisplayLaunchRule(mService,
                        new PreferredDisplayLaunchRuleData(
                                new int[]{
                                        RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN,
                                        RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID,
                                        RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID,
                                        RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA,
                                        RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID,
                                        RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK,
                                        RESOLVER_TARGET_TASK_TDA,
                                        RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID
                                },
                                true /* resolveAsFinal */
                        )),
                new FallbackDisplayLaunchRule(mService,
                        new FallbackDisplayLaunchRuleData(
                                new int[]{
                                        FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA,
                                        FALLBACK_TARGET_ACTIVITY_PROCESS_TDA,
                                        FALLBACK_REAL_CALLING_PROCESS_TDA,
                                        FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA
                                },
                                true /* resolveAsFinal */
                        ))
                // TODO(b/424359358): Register projected mode rules in desktop mode.
        ));
    }

    /** Replaces the registered display rules. */
    void setDisplayRules(@NonNull List<DisplayLaunchRule> displayRules) {
        mDisplayRules.clear();
        mDisplayRules.addAll(displayRules);
    }

    /** Calculates display area. */
    @NonNull
    TaskDisplayArea calculateDisplay(@NonNull LaunchArgs args) {
        DisplayLaunchRule.Result currentResult =
                new DisplayLaunchRule.Result(null, "init", STATUS_UNRESOLVED);
        for (int i = 0; i < mDisplayRules.size(); i++) {
            final DisplayLaunchRule rule = mDisplayRules.get(i);
            currentResult = rule.evaluate(args, currentResult);
            if (currentResult.isFinal()) {
                break;
            }
        }

        final DisplayLaunchRule.Result finalResult = currentResult.applyFallbackIfNeeded(
                mService.mRootWindowContainer::getDefaultTaskDisplayArea,
                "default-task-display-area");
        ProtoLog.v(WM_DEBUG_TASKS_LAUNCH_PARAMS, "calculateDisplay resolved tda="
                        + "%s (mode=%s, display-id=%d) via source '%s' for reason '%s'",
                finalResult.taskDisplayArea(),
                windowingModeToString(finalResult.taskDisplayArea().getWindowingMode()),
                finalResult.taskDisplayArea().getDisplayId(),
                finalResult.reason(), args.reason());
        return finalResult.taskDisplayArea();
    }
}
