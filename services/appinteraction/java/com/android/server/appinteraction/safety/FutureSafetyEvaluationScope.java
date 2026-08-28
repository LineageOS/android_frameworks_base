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

package com.android.server.appinteraction.safety;

import static com.android.extensions.safetyevaluator.SafetyEvaluationResult.DECISION_ALLOW;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.util.Slog;

import com.android.extensions.safetyevaluator.SafetyEvaluationResult;
import com.android.extensions.safetyevaluator.SafetyEvaluationScope;
import com.android.extensions.safetyevaluator.SafetyEvaluatorException;
import com.android.extensions.safetyevaluator.SafetyEvaluatorExtensions;
import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.internal.infra.AndroidFuture;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * An asynchronous, Future-based wrapper around {@link SafetyEvaluationScope}.
 */
public final class FutureSafetyEvaluationScope implements AutoCloseable {
    private static final String TAG = "FutureSafetyEvaluationScope";

    @NonNull private final SafetyEvaluationScope mScope;

    private FutureSafetyEvaluationScope(@NonNull SafetyEvaluationScope scope) {
        mScope = Objects.requireNonNull(scope);
    }

    /**
     * Opens a new asynchronous safety evaluation scope.
     *
     * <p>Callers must check
     * {@link SafetyEvaluationExtensionsUtils#isSafetyEvaluatorEnabled(Context)} before invoking
     * this method to avoid class loading errors when the extension is absent.
     *
     * @param context Application or system context.
     * @param executor Executor on which evaluation callbacks will run.
     * @return An {@link AndroidFuture} containing the opened {@link FutureSafetyEvaluationScope}.
     */
    @NonNull
    public static AndroidFuture<FutureSafetyEvaluationScope> openScope(
            @NonNull Context context, @NonNull Executor executor) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(executor);

        SafetyEvaluatorExtensions extensions =
                Objects.requireNonNull(SafetyEvaluatorExtensions.getInstance(context));

        AndroidFuture<FutureSafetyEvaluationScope> future = new AndroidFuture<>();
        extensions.openEvaluationScope(
                executor,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(@NonNull SafetyEvaluationScope scope) {
                        future.complete(new FutureSafetyEvaluationScope(scope));
                    }

                    @Override
                    public void onError(@NonNull SafetyEvaluatorException e) {
                        Slog.w(TAG, "Failed to open safety evaluation scope", e);
                        future.completeExceptionally(e);
                    }
                });
        return future;
    }

    /**
     * Evaluates a safety event asynchronously.
     *
     * @param event The safety event to evaluate.
     * @return An {@link AndroidFuture} with the {@link SafetyEvaluationResult}. If evaluation
     *     fails, the future completes exceptionally with {@link SafetyEvaluatorException}.
     */
    @NonNull
    public AndroidFuture<SafetyEvaluationResult> evaluateEvent(
            @NonNull SafetyEvent event,
            @Nullable CancellationSignal cancellationSignal) {
        Objects.requireNonNull(event);
        AndroidFuture<SafetyEvaluationResult> future = new AndroidFuture<>();
        mScope.evaluateEvent(
                event,
                cancellationSignal,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(@NonNull SafetyEvaluationResult result) {
                        future.complete(result);
                    }

                    @Override
                    public void onError(@NonNull SafetyEvaluatorException e) {
                        Slog.w(TAG, "Safety evaluation failed", e);
                        future.completeExceptionally(e);
                    }
                });
        return future;
    }

    /**
     * Evaluates a safety event asynchronously.
     *
     * @param event The safety event to evaluate.
     * @return An {@link AndroidFuture} with the {@link SafetyEvaluationResult}. If evaluation
     *     fails, the future completes exceptionally with {@link SafetyEvaluatorException}.
     */
    @NonNull
    public AndroidFuture<SafetyEvaluationResult> evaluateEvent(@NonNull SafetyEvent event) {
        return evaluateEvent(event, /* cancellationSignal= */ null);
    }

    @Override
    public void close() {
        mScope.close();
    }
}
