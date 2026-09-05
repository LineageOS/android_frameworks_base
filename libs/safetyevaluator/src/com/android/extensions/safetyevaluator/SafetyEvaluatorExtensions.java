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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.OutcomeReceiver;
import android.os.ServiceManager;

import com.android.extensions.safetyevaluator.events.SafetyEvent;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Entry point for platform components and agent subsystems to open safety evaluation scopes and
 * dispatch asynchronous {@link SafetyEvent} payloads for policy and safety evaluation.
 *
 * <p>Clients use this extensions class to open active, resource-safe {@link SafetyEvaluationScope}
 * handles via {@link #openEvaluationScope(Executor, OutcomeReceiver)}. Events are then evaluated
 * directly against the scope, which can be cleanly closed using {@code try-with-resources} blocks.
 */
public final class SafetyEvaluatorExtensions {

    private static final int EXTENSION_VERSION = 1;

    private final ISafetyEvaluatorManager mService;

    /**
     * Retrieve the current version of the safety evaluator extensions.
     *
     * @return The integer version code of this extension library.
     */
    public static int getVersion() {
        return EXTENSION_VERSION;
    }

    /**
     * Acquires an instance of {@link SafetyEvaluatorExtensions} via the system service manager.
     *
     * @param context Application or System context.
     * @return A {@link SafetyEvaluatorExtensions} instance, or null if service is unavailable.
     */
    @Nullable
    public static SafetyEvaluatorExtensions getInstance(@NonNull Context context) {
        Objects.requireNonNull(context);
        IBinder binder = ServiceManager.getService(Context.SAFETY_EVALUATOR_SERVICE);
        if (binder == null) {
            return null;
        }
        return new SafetyEvaluatorExtensions(ISafetyEvaluatorManager.Stub.asInterface(binder));
    }

    /**
     * Constructs a {@link SafetyEvaluatorExtensions} backed by the given AIDL service proxy.
     *
     * @param service Proxy interface to the system server service.
     */
    SafetyEvaluatorExtensions(@NonNull ISafetyEvaluatorManager service) {
        mService = Objects.requireNonNull(service);
    }

    /**
     * Opens a new asynchronous safety evaluation scope.
     *
     * <p>Returns an {@link AutoCloseable} client handle tracking evaluation session lifecycle via
     * {@link OutcomeReceiver#onResult(Object)}. If the client terminates unexpectedly, system
     * server automatically receives a Binder death notification and flushes associated resources.
     *
     * @param executor The executor on which to invoke the callback.
     * @param callback The {@link OutcomeReceiver} to receive the opened {@link
     *     SafetyEvaluationScope} or {@link SafetyEvaluatorException}.
     */
    public void openEvaluationScope(
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<SafetyEvaluationScope, SafetyEvaluatorException> callback) {
        Objects.requireNonNull(executor, "executor cannot be null");
        Objects.requireNonNull(callback, "callback cannot be null");
        try {
            Binder clientToken = new Binder();
            ISafetyEvaluationScope scopeInterface = mService.openEvaluationScope(clientToken);
            if (scopeInterface == null) {
                executor.execute(
                        () ->
                                callback.onError(
                                        new SafetyEvaluatorException(
                                                SafetyEvaluatorException
                                                        .ERROR_EVALUATOR_UNAVAILABLE,
                                                "Failed to open evaluation scope")));
                return;
            }
            SafetyEvaluationScope scope = new SafetyEvaluationScope(scopeInterface);
            executor.execute(() -> callback.onResult(scope));
        } catch (Exception e) {
            executor.execute(
                    () ->
                            callback.onError(
                                    new SafetyEvaluatorException(
                                            SafetyEvaluatorException.ERROR_INTERNAL,
                                            "Failed to open evaluation scope due to internal error",
                                            e)));
        }
    }
}
