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

package com.android.server.safetyevaluator;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;

import com.android.extensions.safetyevaluator.SafetyEvaluationResult;
import com.android.extensions.safetyevaluator.SafetyEvaluatorException;
import com.android.extensions.safetyevaluator.events.SafetyEvent;

import java.util.concurrent.Executor;

/**
 * In-process system server API for the Safety Evaluator service.
 *
 * <p>Exposes zero-IPC local evaluation entry points for system platform callers (e.g.
 * ComputerControlService, AppFunctionManagerService) within {@code system_server}.
 */
public interface SafetyEvaluatorManagerInternal {

    /**
     * Synchronously checks whether an evaluator backend service is currently configured and active
     * for the target user.
     *
     * @param userId Target Android user ID.
     * @return {@code true} if an evaluator service is configured, {@code false} otherwise.
     */
    boolean isEvaluatorAvailable(@UserIdInt int userId);

    /**
     * Asynchronously opens an evaluation scope session for the target user.
     *
     * @param userId Target Android user ID whose evaluator service should be bound.
     * @param callingUid Calling process UID.
     * @param cancellationSignal Optional signal to abort scope opening.
     * @param executor Callback executor.
     * @param callback Outcome receiver returning an active {@link SafetyEvaluationScopeInternal} or
     *     {@link SafetyEvaluatorException}.
     */
    void openEvaluationScope(
            @UserIdInt int userId,
            int callingUid,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor executor,
            @NonNull
                    OutcomeReceiver<SafetyEvaluationScopeInternal, SafetyEvaluatorException>
                            callback);

    /** In-process evaluation scope session contract for system platform callers. */
    interface SafetyEvaluationScopeInternal extends AutoCloseable {

        /**
         * Evaluates a safety event in-process with caller-provided callbacks.
         *
         * @param event The safety event to evaluate.
         * @param cancellationSignal Optional signal to cancel an in-flight evaluation.
         * @param executor Callback executor.
         * @param callback Outcome receiver returning the evaluation decision or exception.
         */
        void evaluateEvent(
                @NonNull SafetyEvent event,
                @Nullable CancellationSignal cancellationSignal,
                @NonNull Executor executor,
                @NonNull
                        OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> callback);

        /**
         * Closes this evaluation scope session, releasing resources and notifying the backend host.
         */
        @Override
        void close();
    }
}
