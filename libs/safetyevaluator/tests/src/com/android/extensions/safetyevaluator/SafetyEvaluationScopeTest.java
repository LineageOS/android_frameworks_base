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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.RemoteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.extensions.safetyevaluator.events.TestSafetyEvent;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Unit tests for client-side {@link SafetyEvaluationScope}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluationScopeTest {

    private ISafetyEvaluationScope.Stub mMockService;
    private SafetyEvaluationScope mScope;

    @Before
    public void setUp() {
        mMockService = mock(ISafetyEvaluationScope.Stub.class);
        mScope = new SafetyEvaluationScope(mMockService);
    }

    @Test
    public void testEvaluateEvent_delegatesToServiceAndDeliversResult() throws RemoteException {
        TestSafetyEvent event = new TestSafetyEvent("test_delegates", SafetyEvent.FLAG_NONE);
        SafetyEvaluationResult expectedResult =
                new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ALLOW).build();

        doAnswer(
                        invocation -> {
                            ISafetyEvaluatorCallback callback = invocation.getArgument(1);
                            callback.onEvaluationResult(expectedResult);
                            return null;
                        })
                .when(mMockService)
                .evaluateEvent(any(SafetyEvent.class), any(ISafetyEvaluatorCallback.class));

        AtomicReference<SafetyEvaluationResult> resultRef = new AtomicReference<>();
        mScope.evaluateEvent(
                event,
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {
                        resultRef.set(result);
                    }

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                });

        assertThat(resultRef.get()).isEqualTo(expectedResult);
        verify(mMockService)
                .evaluateEvent(any(SafetyEvent.class), any(ISafetyEvaluatorCallback.class));
    }

    @Test
    public void testEvaluateEvent_deliversErrorFromService() throws RemoteException {
        TestSafetyEvent event = new TestSafetyEvent("test_error", SafetyEvent.FLAG_NONE);

        doAnswer(
                        invocation -> {
                            ISafetyEvaluatorCallback callback = invocation.getArgument(1);
                            callback.onEvaluationError(
                                    SafetyEvaluatorException.ERROR_EVALUATOR_TIMEOUT);
                            return null;
                        })
                .when(mMockService)
                .evaluateEvent(any(SafetyEvent.class), any(ISafetyEvaluatorCallback.class));

        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();
        mScope.evaluateEvent(
                event,
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorRef.set(error);
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_EVALUATOR_TIMEOUT);
    }

    @Test
    public void testEvaluateEvent_deduplicatesCallbacks() throws RemoteException {
        TestSafetyEvent event = new TestSafetyEvent("test_dedup", SafetyEvent.FLAG_NONE);
        SafetyEvaluationResult expectedResult =
                new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ALLOW).build();

        AtomicInteger resultCount = new AtomicInteger(0);
        AtomicInteger errorCount = new AtomicInteger(0);

        doAnswer(
                        invocation -> {
                            ISafetyEvaluatorCallback callback = invocation.getArgument(1);
                            callback.onEvaluationResult(expectedResult);
                            // Second invocation should be ignored
                            callback.onEvaluationResult(expectedResult);
                            callback.onEvaluationError(SafetyEvaluatorException.ERROR_INTERNAL);
                            return null;
                        })
                .when(mMockService)
                .evaluateEvent(any(SafetyEvent.class), any(ISafetyEvaluatorCallback.class));

        mScope.evaluateEvent(
                event,
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {
                        resultCount.incrementAndGet();
                    }

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorCount.incrementAndGet();
                    }
                });

        assertThat(resultCount.get()).isEqualTo(1);
        assertThat(errorCount.get()).isEqualTo(0);
    }

    @Test
    public void testEvaluateEvent_nonDestructive_preservesCallerEventState() {
        TestSafetyEvent event = new TestSafetyEvent("test_preserve", SafetyEvent.FLAG_NONE);
        assertThat(event.isClosed()).isFalse();

        mScope.evaluateEvent(
                event,
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                });

        assertThat(event.isClosed()).isFalse();
    }

    @Test
    public void testClose_invokesServiceClose() throws RemoteException {
        mScope.close();
        verify(mMockService).close();
    }

    @Test
    public void testClose_isIdempotent() throws RemoteException {
        mScope.close();
        mScope.close();
        mScope.close();

        verify(mMockService, times(1)).close();
    }

    @Test
    public void testEvaluateEvent_nullParameters_throwsNullPointerException() {
        TestSafetyEvent event = new TestSafetyEvent();
        OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> receiver =
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                };

        assertThrows(
                NullPointerException.class,
                () -> mScope.evaluateEvent(null, null, Runnable::run, receiver));
        assertThrows(
                NullPointerException.class,
                () -> mScope.evaluateEvent(event, null, null, receiver));
        assertThrows(
                NullPointerException.class,
                () -> mScope.evaluateEvent(event, null, Runnable::run, null));
    }

    @Test
    public void testEvaluateEvent_afterClose_returnsErrorImmediately() {
        mScope.close();
        TestSafetyEvent event = new TestSafetyEvent();
        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();

        mScope.evaluateEvent(
                event,
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorRef.set(error);
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
    }

    @Test
    public void testEvaluateEvent_systemServerRemoteException_deliversErrorInternal()
            throws RemoteException {
        doThrow(new RemoteException("IPC down"))
                .when(mMockService)
                .evaluateEvent(any(SafetyEvent.class), any());

        TestSafetyEvent event = new TestSafetyEvent();
        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();

        mScope.evaluateEvent(
                event,
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorRef.set(error);
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
    }

    @Test
    public void testEvaluateEvent_withCancellationSignal_cancelsRemoteServiceOnSignalCancel()
            throws RemoteException {
        CancellationSignal signal = new CancellationSignal();
        TestSafetyEvent event = new TestSafetyEvent("event_cancel_test", SafetyEvent.FLAG_NONE);

        mScope.evaluateEvent(
                event,
                signal,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                });

        signal.cancel();
        verify(mMockService).cancelEvent(eq("event_cancel_test"));
    }

    @Test
    public void testEvaluateEvent_withPreCanceledSignal_failsImmediatelyWithCancelled() {
        CancellationSignal signal = new CancellationSignal();
        signal.cancel();

        TestSafetyEvent event = new TestSafetyEvent("precanceled_event", SafetyEvent.FLAG_NONE);
        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();

        mScope.evaluateEvent(
                event,
                signal,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationResult result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorRef.set(error);
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_CANCELLED);
        assertThat(event.isClosed()).isFalse();
    }
}
