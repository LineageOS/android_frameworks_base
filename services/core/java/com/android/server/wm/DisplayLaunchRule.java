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

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.function.Supplier;

/**
 * Represents a launch rule that aims to dictate a specific display area for a launch.
 */
abstract class DisplayLaunchRule {

    /**
     * Evaluates this rule against the given launch arguments and the current evaluation result.
     *
     * @param args          information about the launch request.
     * @param currentResult outcome from previous display rule evaluations.
     * @return the evaluation outcome, which can dictate a target display area, mark the decision as
     *         resolved, or stop further evaluation.
     */
    @NonNull
    abstract Result evaluate(@NonNull LaunchArgs args, @NonNull Result currentResult);

    /**
     * The evaluation outcome of a display launch rule.
     *
     * @param taskDisplayArea evaluated target display area, or null if not dictated (unresolved)
     *                        or intentionally rerouted to default (resolved).
     * @param reason          reason for this evaluation decision for logging purposes.
     * @param status          the resolution state of this result, see {@link EvaluationStatus} for
     *                        possible values and their meaning.
     */
    record Result(@Nullable TaskDisplayArea taskDisplayArea,
                  @NonNull String reason,
                  @EvaluationStatus int status) {

        /** No candidate selected yet, continue evaluating subsequent rules. */
        static final int STATUS_UNRESOLVED = 0;

        /** A candidate was selected, but subsequent rules may still override it. */
        static final int STATUS_CANDIDATE = 1;

        /** A final target was selected, stop evaluating further rules. */
        static final int STATUS_FINAL = 2;

        @IntDef(prefix = {"STATUS_"}, value = {
                STATUS_UNRESOLVED,
                STATUS_CANDIDATE,
                STATUS_FINAL
        })
        @Retention(RetentionPolicy.SOURCE)
        @interface EvaluationStatus {}

        boolean hasCandidate() {
            return status == STATUS_CANDIDATE || status == STATUS_FINAL;
        }

        boolean isFinal() {
            return status == STATUS_FINAL;
        }

        /** Constructs a new result based on this but with evaluations halted. */
        @NonNull
        Result withFinalStatus() {
            return new Result(taskDisplayArea, reason, STATUS_FINAL);
        }

        /** Applies the fallback display area if no specific display area was set. */
        @NonNull
        Result applyFallbackIfNeeded(@NonNull Supplier<TaskDisplayArea> fallbackTdaSupplier,
                @NonNull String fallbackReason) {
            if (taskDisplayArea != null) {
                return this;
            }
            final String finalReason = hasCandidate() ? reason : fallbackReason;
            return new Result(fallbackTdaSupplier.get(), finalReason, STATUS_FINAL);
        }
    }
}
