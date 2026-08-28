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

package com.android.server.appfunctions.safety;

import static com.android.server.appfunctions.AppFunctionExecutors.THREAD_POOL_EXECUTOR;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.IAppInteractionSession;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.ExecuteAppFunctionAidlRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.os.CancellationSignal;
import android.os.ICancellationSignal;
import android.util.Slog;

import com.android.extensions.safetyevaluator.SafetyEvaluationResult;
import com.android.extensions.safetyevaluator.events.ExecuteAppFunctionRequestSafetyEvent;
import com.android.extensions.safetyevaluator.events.ExecuteAppFunctionResponseSafetyEvent;
import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.internal.infra.AndroidFuture;
import com.android.server.appinteraction.AppInteractionSessionServer;

import java.util.Objects;

/**
 * Helper class for evaluating safety events in AppFunction executions.
 */
public final class AppFunctionSafetyEvaluationHelper {
    private static final String TAG = "AppFunctionSafetyEvaluationHelper";

    private AppFunctionSafetyEvaluationHelper() {}

    /**
     * Evaluates the request safety event.
     * Completes exceptionally with SecurityException if denied by the safety evaluator.
     */
    @NonNull
    public static AndroidFuture<Void> evaluateExecuteAppFunctionRequest(
            @NonNull ExecuteAppFunctionAidlRequest requestInternal,
            @Nullable ICancellationSignal localCancelTransport) {
        IAppInteractionSession session = requestInternal.getSession();
        Objects.requireNonNull(session);

        ExecuteAppFunctionRequestSafetyEvent event =
                new ExecuteAppFunctionRequestSafetyEvent.Builder(
                                requestInternal.getCallingPackage(),
                                requestInternal.getClientRequest())
                        .build();

        AndroidFuture<Void> requestFuture = new AndroidFuture<>();
        evaluateSafetyEvent(session, event, localCancelTransport)
                .thenAccept(
                        result -> {
                            if (result.getDecisionCode() != SafetyEvaluationResult.DECISION_ALLOW) {
                                String message = "App function execution request denied by safety"
                                        + " evaluator: " + result.getReason();
                                Slog.w(TAG, message);
                                requestFuture.completeExceptionally(
                                        new SecurityException(message));
                            } else {
                                requestFuture.complete(null);
                            }
                        });
        return requestFuture;
    }

    /**
     * Evaluates safety for an app function execution response.
     *
     * <p>If allowed, completes with the {@code response}.
     * If denied, completes exceptionally with {@link AppFunctionException}.
     * If safety evaluation throws or fails, fails open and completes with the {@code response}.
     */
    @NonNull
    public static AndroidFuture<ExecuteAppFunctionResponse>
            evaluateExecuteAppFunctionResponse(
                    @NonNull ExecuteAppFunctionAidlRequest requestInternal,
                    @Nullable ICancellationSignal localCancelTransport,
                    @NonNull ExecuteAppFunctionResponse response) {
        IAppInteractionSession session = requestInternal.getSession();
        Objects.requireNonNull(session);

        ExecuteAppFunctionResponseSafetyEvent event =
                new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                requestInternal.getCallingPackage(),
                                requestInternal.getClientRequest().getTargetPackageName(),
                                response)
                        .build();

        AndroidFuture<ExecuteAppFunctionResponse> responseFuture = new AndroidFuture<>();
        evaluateSafetyEvent(session, event, localCancelTransport)
                .thenAccept(
                        result -> {
                            if (result.getDecisionCode()
                                    != SafetyEvaluationResult.DECISION_ALLOW) {
                                String reason = result.getReason();
                                String message =
                                        "App function execution response denied by safety"
                                                + " evaluator."
                                                + " Decision code: "
                                                + result.getDecisionCode()
                                                + (reason.isEmpty()
                                                        ? ""
                                                        : ". Reason: " + reason);
                                Slog.w(TAG, message);
                                responseFuture.completeExceptionally(
                                        new AppFunctionException(
                                                AppFunctionException.ERROR_DENIED,
                                                message));
                            } else {
                                responseFuture.complete(response);
                            }
                        });
        return responseFuture;
    }

    private static AndroidFuture<SafetyEvaluationResult> evaluateSafetyEvent(
            @NonNull IAppInteractionSession session,
            @NonNull SafetyEvent event,
            @Nullable ICancellationSignal localCancelTransport) {
        if (!(session instanceof AppInteractionSessionServer)) {
            Slog.w(TAG, "Unknown AppInteractionSession type: " + session.getClass());
            return AndroidFuture.completedFuture(
                    new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_DENY)
                            .setReason("Unknown AppInteractionSession type: "
                                    + session.getClass().getName())
                            .build());
        }

        CancellationSignal cancellationSignal =
                localCancelTransport != null
                        ? CancellationSignal.fromTransport(localCancelTransport)
                        : null;

        AndroidFuture<SafetyEvaluationResult> future =
                ((AppInteractionSessionServer) session)
                        .evaluateSafetyEvent(event, cancellationSignal);

        if (future == null) {
            return AndroidFuture.completedFuture(
                    new SafetyEvaluationResult.Builder(
                            SafetyEvaluationResult.DECISION_ALLOW).build());
        }

        AndroidFuture<SafetyEvaluationResult> resultFuture = new AndroidFuture<>();
        future.whenCompleteAsync(
                (result, ex) -> {
                    if (ex != null) {
                        Slog.w(TAG, "Safety evaluation failed; failing open", ex);
                        resultFuture.complete(
                                new SafetyEvaluationResult.Builder(
                                        SafetyEvaluationResult.DECISION_ALLOW).build());
                        return;
                    }
                    resultFuture.complete(result);
                },
                THREAD_POOL_EXECUTOR);
        return resultFuture;
    }
}
