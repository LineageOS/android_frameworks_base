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

import static com.google.common.truth.Truth.assertThat;

import android.os.CancellationSignal;
import android.os.OutcomeReceiver;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.extensions.safetyevaluator.events.TestSafetyEvent;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Unit tests for host-side {@link SafetyEvaluatorScope}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluatorScopeTest {

    private static class DummyHostScope extends SafetyEvaluatorScope {
        final AtomicBoolean mOpened = new AtomicBoolean(false);
        final AtomicBoolean mClosed = new AtomicBoolean(false);
        final AtomicInteger mCloseCount = new AtomicInteger(0);

        @Override
        public void onOpen() {
            mOpened.set(true);
        }

        @Override
        public void onEvaluateEvent(
                @NonNull SafetyEvent event,
                @NonNull CancellationSignal cancellationSignal,
                @NonNull
                        OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException>
                                callback) {
            callback.onResult(
                    new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_DENY)
                            .build());
        }

        @Override
        public void onClose() {
            mClosed.set(true);
            mCloseCount.incrementAndGet();
        }
    }

    private static class DefaultNoOpScope extends SafetyEvaluatorScope {
        @Override
        public void onEvaluateEvent(
                @NonNull SafetyEvent event,
                @NonNull CancellationSignal cancellationSignal,
                @NonNull
                        OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException>
                                callback) {}
    }

    @Test
    public void testLifecycle_openEvaluateClose() {
        DummyHostScope scope = new DummyHostScope();
        scope.onOpen();
        assertThat(scope.mOpened.get()).isTrue();
        assertThat(scope.isClosed()).isFalse();

        TestSafetyEvent event = new TestSafetyEvent("event_scope_test", SafetyEvent.FLAG_NONE);
        CancellationSignal signal = new CancellationSignal();
        try {
            AtomicReference<SafetyEvaluationResult> resultRef = new AtomicReference<>();
            scope.onEvaluateEvent(
                    event,
                    signal,
                    new OutcomeReceiver<>() {
                        @Override
                        public void onResult(SafetyEvaluationResult result) {
                            resultRef.set(result);
                        }

                        @Override
                        public void onError(SafetyEvaluatorException error) {}
                    });

            assertThat(resultRef.get()).isNotNull();
            assertThat(resultRef.get().getDecisionCode())
                    .isEqualTo(SafetyEvaluationResult.DECISION_DENY);

            scope.close();
            assertThat(scope.mClosed.get()).isTrue();
            assertThat(scope.isClosed()).isTrue();
        } finally {
            event.close();
        }
    }

    @Test
    public void testClose_isIdempotent() {
        DummyHostScope scope = new DummyHostScope();
        scope.close();
        scope.close();
        scope.close();

        assertThat(scope.isClosed()).isTrue();
        assertThat(scope.mCloseCount.get()).isEqualTo(1);
    }

    @Test
    public void testDefaultImplementations_noOp() {
        DefaultNoOpScope scope = new DefaultNoOpScope();
        // onOpen and onClose defaults do not throw
        scope.onOpen();
        scope.close();
        assertThat(scope.isClosed()).isTrue();
    }

    @Test
    public void testClose_handlesExceptionInOnCloseGracefully() {
        class FaultyScope extends SafetyEvaluatorScope {
            @Override
            public void onEvaluateEvent(
                    @NonNull SafetyEvent event,
                    @NonNull CancellationSignal cancellationSignal,
                    @NonNull
                            OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException>
                                    callback) {}

            @Override
            public void onClose() {
                throw new RuntimeException("Simulated exception in onClose");
            }
        }

        FaultyScope scope = new FaultyScope();
        // Should catch and log the exception rather than throwing
        scope.close();
        assertThat(scope.isClosed()).isTrue();
    }
}
