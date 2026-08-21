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

package com.android.extensions.safetyevaluator;

import com.android.extensions.safetyevaluator.ISafetyEvaluatorCallback;
import com.android.extensions.safetyevaluator.events.SafetyEvent;

/**
 * Top-level system interface implemented by the system-configured Safety Evaluator service.
 */
oneway interface ISafetyEvaluatorService {

    /**
     * Notifies the evaluator that a new evaluation scope has been opened by a client.
     * Allows the evaluator to pre-warm models, prepare scope contexts, or allocate buffers.
     *
     * @param scopeId Monotonically increasing system-server scope identifier.
     */
    void notifyScopeOpened(long scopeId);

    /**
     * Evaluates a safety event within a specific evaluation scope.
     *
     * @param scopeId Monotonically increasing system-server scope identifier.
     * @param event The wrapped safety event.
     * @param callback Callback delivering the evaluation result or error.
     */
    void evaluateEvent(
            long scopeId,
            in SafetyEvent event,
            in ISafetyEvaluatorCallback callback);

    /**
     * Notifies the evaluator that an in-flight safety event evaluation has been cancelled.
     *
     * @param scopeId Monotonically increasing system-server scope identifier.
     * @param eventId Unique identifier of the safety event being cancelled.
     */
    void cancelEvent(long scopeId, in String eventId);

    /**
     * Notifies the evaluator that an evaluation scope has closed and associated resources can be freed.
     *
     * @param scopeId Monotonically increasing system-server scope identifier.
     */
    void notifyScopeClosed(long scopeId);
}
