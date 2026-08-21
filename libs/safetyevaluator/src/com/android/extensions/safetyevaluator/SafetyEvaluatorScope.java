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

import android.annotation.MainThread;
import android.annotation.NonNull;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.util.Log;

import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.internal.annotations.GuardedBy;

/**
 * An abstract evaluation scope instantiated by the host evaluator service for an active client
 * scope.
 *
 * <p>Implementors extend this class to encapsulate scope-specific state, ML model contexts, and
 * evaluation logic for a single client scope without needing to manually dispatch or track system
 * scope tokens. All lifecycle callbacks and event evaluation methods are invoked on the
 * application's main (UI) thread.
 *
 * <h3>Lifecycle & Call Sequence</h3>
 *
 * <ul>
 *   <li><b>{@link #onOpen()}</b>: Invoked once on the main thread when the client scope is
 *       initialized. Implementors can pre-warm models, load per-scope configurations, or allocate
 *       scope resources.
 *   <li><b>{@link #onEvaluateEvent(SafetyEvent, CancellationSignal, OutcomeReceiver)}</b>: Invoked
 *       on the main thread whenever a client dispatches an incoming {@link SafetyEvent} for safety
 *       evaluation. Implementors may offload processing to a background thread or executor,
 *       resolving the callback asynchronously.
 *   <li><b>{@link #onClose()}</b>: Invoked once on the main thread when the evaluation scope is
 *       closed by the client, unbound by {@code system_server}, or cleaned up after a client
 *       process crash. Implementors must release per-scope contexts, native buffers, or heavy
 *       caches here.
 * </ul>
 */
public abstract class SafetyEvaluatorScope {

    private static final String TAG = "SafetyEvaluatorScope";

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private boolean mClosed = false;

    public SafetyEvaluatorScope() {}

    /**
     * Invoked on the main thread when this evaluation scope is initialized by the framework.
     *
     * <p>Implementations can use this optional lifecycle callback for pre-warming ML models,
     * loading user policy preferences, or allocating per-scope state.
     */
    @MainThread
    public void onOpen() {
        // Optional override for scope initialization
    }

    /**
     * Invoked on the main thread when an asynchronous {@link SafetyEvent} arrives for policy and
     * safety evaluation within this evaluation scope.
     *
     * <p>Implementations can process the incoming event on the main thread or offload heavy compute
     * (e.g. ML inference) to a background thread/executor, delivering the evaluation verdict
     * asynchronously via the provided {@code callback}. The {@code callback} may be completed from
     * any thread.
     *
     * @param event The unboxed, read-only strongly-typed {@link SafetyEvent} to evaluate.
     * @param cancellationSignal The non-null {@link CancellationSignal} for observing cancellation.
     * @param callback The {@link OutcomeReceiver} receiving the {@link SafetyEvaluationResult}
     *     verdict or {@link SafetyEvaluatorException} error.
     */
    @MainThread
    public abstract void onEvaluateEvent(
            @NonNull SafetyEvent event,
            @NonNull CancellationSignal cancellationSignal,
            @NonNull OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> callback);

    /**
     * Invoked on the main thread when the evaluation scope is closed by the client, unbound by
     * system_server, or cleaned up after a client process crash.
     *
     * <p>Implementations maintaining per-scope caches, native handles, or ML model contexts must
     * release associated resources here.
     */
    @MainThread
    public void onClose() {
        // Optional override for scope cleanup
    }

    /**
     * Package-private entry point to check if this evaluation scope is closed.
     *
     * @return {@code true} if closed; {@code false} otherwise.
     */
    boolean isClosed() {
        synchronized (mLock) {
            return mClosed;
        }
    }

    /**
     * Package-private entry point invoked by {@link SafetyEvaluatorService} to close the scope.
     * Invokes {@link #onClose()} idempotently outside of the lock.
     */
    void close() {
        synchronized (mLock) {
            if (mClosed) {
                return;
            }
            mClosed = true;
        }

        try {
            onClose();
        } catch (Exception e) {
            Log.e(TAG, "Error in onClose() during scope teardown", e);
        }
    }
}
