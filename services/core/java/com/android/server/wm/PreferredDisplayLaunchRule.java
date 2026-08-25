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

import static android.view.Display.DEFAULT_DISPLAY;
import static android.window.PreferredDisplayLaunchRuleData.MAX_RESOLVER;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA;
import static android.window.PreferredDisplayLaunchRuleData.RESOLVER_TARGET_TASK_TDA;

import static com.android.server.wm.DisplayLaunchRule.Result.STATUS_CANDIDATE;
import static com.android.server.wm.DisplayLaunchRule.Result.STATUS_UNRESOLVED;
import static com.android.server.wm.LaunchParamsUtil.getDisplayAreaFeatureFromOption;
import static com.android.server.wm.LaunchParamsUtil.getDisplayAreaFromNoDisplaySource;
import static com.android.server.wm.LaunchParamsUtil.getDisplayAreaFromOption;
import static com.android.server.wm.LaunchParamsUtil.getDisplayAreaFromSource;
import static com.android.server.wm.LaunchParamsUtil.getDisplayFromCaller;
import static com.android.server.wm.LaunchParamsUtil.getDisplayFromNoDisplaySource;
import static com.android.server.wm.LaunchParamsUtil.getDisplayFromOption;
import static com.android.server.wm.LaunchParamsUtil.getDisplayFromTask;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityOptions;
import android.window.PreferredDisplayLaunchRuleData;

/** Rule for evaluating standard preferred display routing strategies. */
class PreferredDisplayLaunchRule extends DisplayLaunchRule {

    private final ActivityTaskManagerService mService;
    private final PreferredDisplayLaunchRuleData mData;

    PreferredDisplayLaunchRule(@NonNull ActivityTaskManagerService service,
            @NonNull PreferredDisplayLaunchRuleData data) {
        mService = service;
        mData = data;
    }

    @Override
    @NonNull
    Result evaluate(@NonNull LaunchArgs args, @NonNull Result currentResult) {
        if (currentResult.hasCandidate()) {
            return currentResult;
        }
        final int[] resolvers = mData.getResolvers();
        for (int i = 0; i < resolvers.length; i++) {
            final int resolverIndex = resolvers[i];
            final DisplayAreaResolver resolver = RESOLVERS[resolverIndex];
            final Result candidate = resolver.evaluate(args, mService);
            if (candidate != null) {
                return reRouteForCompatibilityIfNeeded(args, candidate);
            }
        }
        return new Result(null, "no-preferred-display", STATUS_UNRESOLVED);
    }

    @NonNull
    private Result reRouteForCompatibilityIfNeeded(@NonNull LaunchArgs args,
            @NonNull Result candidate) {
        final TaskDisplayArea tda = candidate.taskDisplayArea();
        final Result noMultiDisplayResult = reRouteIfMultiDisplayUnsupported(tda);
        if (noMultiDisplayResult != null) {
            return resolveAsFinalIfNeeded(noMultiDisplayResult);
        }
        final Result unsupportedHomeResult = reRouteIfHomeUnsupportedOnDisplayArea(args, tda);
        if (unsupportedHomeResult != null) {
            return resolveAsFinalIfNeeded(unsupportedHomeResult);
        }
        return resolveAsFinalIfNeeded(candidate);
    }

    @NonNull
    private Result resolveAsFinalIfNeeded(@NonNull Result result) {
        return mData.shouldResolveAsFinal() ? result.withFinalStatus() : result;
    }

    @FunctionalInterface
    private interface DisplayAreaResolver {
        @Nullable
        Result evaluate(@NonNull LaunchArgs args, @NonNull ActivityTaskManagerService atms);
    }

    private static final DisplayAreaResolver OPTION_TOKEN_RESOLVER = (args, unusedAtms) -> {
        final TaskDisplayArea tda = getDisplayAreaFromOption(args.options());
        return tda == null ? null : new Result(tda,
                "display-area-token-from-option", STATUS_CANDIDATE);
    };

    private static final DisplayAreaResolver OPTION_FEATURE_RESOLVER = (args, atms) -> {
        final TaskDisplayArea tda = getDisplayAreaFeatureFromOption(atms, args.options());
        return tda == null ? null : new Result(tda,
                "display-area-feature-from-option", STATUS_CANDIDATE);
    };

    private static final DisplayAreaResolver OPTION_DISPLAY_RESOLVER = (args, atms) -> {
        final ActivityOptions options = args.options();
        final TaskDisplayArea tda = getDisplayFromOption(atms, options);
        return tda == null ? null : new Result(tda,
                "display-from-option=" + options.getLaunchDisplayId(), STATUS_CANDIDATE);
    };

    private static final DisplayAreaResolver SOURCE_NO_DISPLAY_AREA_RESOLVER =
            (args, unusedAtms) -> {
                final TaskDisplayArea tda = getDisplayAreaFromNoDisplaySource(args.source());
                return tda == null ? null : new Result(tda,
                        "display-area-from-no-display-source", STATUS_CANDIDATE);
            };

    private static final DisplayAreaResolver SOURCE_NO_DISPLAY_ID_RESOLVER = (args, atms) -> {
        final TaskDisplayArea tda = getDisplayFromNoDisplaySource(atms, args.source());
        return tda == null ? null : new Result(tda,
                "display-from-no-display-source=" + args.source().mHandoverLaunchDisplayId,
                STATUS_CANDIDATE);
    };

    private static final DisplayAreaResolver SOURCE_AREA_RESOLVER = (args, unusedAtms) -> {
        final TaskDisplayArea tda = getDisplayAreaFromSource(args.source(), args.task());
        return tda == null ? null : new Result(tda, "display-area-from-source", STATUS_CANDIDATE);
    };

    private static final DisplayAreaResolver TASK_RESOLVER = (args, unusedAtms) -> {
        final TaskDisplayArea tda = getDisplayFromTask(args.task());
        return tda == null ? null : new Result(tda,
                "display-from-task=" + args.task().getDisplayId(), STATUS_CANDIDATE);
    };

    private static final DisplayAreaResolver CALLER_RESOLVER = (args, atms) -> {
        final TaskDisplayArea tda = getDisplayFromCaller(atms, args.options());
        return tda == null ? null : new Result(tda,
                "display-from-caller=" + args.options().getCallerDisplayId(), STATUS_CANDIDATE);
    };

    private static final DisplayAreaResolver[] RESOLVERS = new DisplayAreaResolver[
            MAX_RESOLVER + 1];

    static {
        RESOLVERS[RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN] = OPTION_TOKEN_RESOLVER;
        RESOLVERS[RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID] = OPTION_FEATURE_RESOLVER;
        RESOLVERS[RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID] = OPTION_DISPLAY_RESOLVER;
        RESOLVERS[RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA] =
                SOURCE_NO_DISPLAY_AREA_RESOLVER;
        RESOLVERS[RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID] =
                SOURCE_NO_DISPLAY_ID_RESOLVER;
        RESOLVERS[RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK] = SOURCE_AREA_RESOLVER;
        RESOLVERS[RESOLVER_TARGET_TASK_TDA] = TASK_RESOLVER;
        RESOLVERS[RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID] = CALLER_RESOLVER;
    }

    /** Re-route to default display if the device didn't declare support for multi-display. */
    @Nullable
    private Result reRouteIfMultiDisplayUnsupported(@NonNull TaskDisplayArea taskDisplayArea) {
        if (mService.mSupportsMultiDisplay) {
            return null;
        }
        if (taskDisplayArea.getDisplayId() == DEFAULT_DISPLAY) {
            return null;
        }
        return new Result(null, "rerouted-to-default-no-multi-display", STATUS_CANDIDATE);
    }

    /**
     * Re-route to default display if the home activity is not permitted to start on the given
     * task display area.
     */
    @Nullable
    private Result reRouteIfHomeUnsupportedOnDisplayArea(@NonNull LaunchArgs args,
            @NonNull TaskDisplayArea taskDisplayArea) {
        final ActivityRecord activityRecord = args.startActivity();
        if (activityRecord == null || !activityRecord.isActivityTypeHome()) {
            return null;
        }
        if (mService.mRootWindowContainer.canStartHomeOnDisplayArea(activityRecord.info,
                taskDisplayArea, false /* allowInstrumenting */)) {
            return null;
        }
        return new Result(null, "rerouted-to-default-unsupported-home", STATUS_CANDIDATE);
    }
}
