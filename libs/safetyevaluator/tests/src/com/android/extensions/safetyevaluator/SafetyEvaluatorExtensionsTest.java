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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.os.OutcomeReceiver;
import android.os.RemoteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/** Unit tests for {@link SafetyEvaluatorExtensions}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluatorExtensionsTest {

    private ISafetyEvaluatorManager mMockManager;
    private SafetyEvaluatorExtensions mExtensions;

    @Before
    public void setUp() {
        mMockManager = mock(ISafetyEvaluatorManager.class);
        mExtensions = new SafetyEvaluatorExtensions(mMockManager);
    }

    @Test
    public void testOpenEvaluationScope_successDeliversScope() throws RemoteException {
        ISafetyEvaluationScope mockScopeService = mock(ISafetyEvaluationScope.class);
        when(mMockManager.openEvaluationScope(any())).thenReturn(mockScopeService);

        AtomicReference<SafetyEvaluationScope> scopeRef = new AtomicReference<>();
        mExtensions.openEvaluationScope(
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationScope result) {
                        scopeRef.set(result);
                    }

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                });

        assertThat(scopeRef.get()).isNotNull();
    }

    @Test
    public void testOpenEvaluationScope_nullFromServiceDeliversUnavailableError()
            throws RemoteException {
        when(mMockManager.openEvaluationScope(any())).thenReturn(null);

        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();
        mExtensions.openEvaluationScope(
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationScope result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {
                        errorRef.set(error);
                    }
                });

        assertThat(errorRef.get()).isNotNull();
        assertThat(errorRef.get().getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_EVALUATOR_UNAVAILABLE);
    }

    @Test
    public void testOpenEvaluationScope_exceptionDeliversInternalError() throws RemoteException {
        when(mMockManager.openEvaluationScope(any()))
                .thenThrow(new RuntimeException("IPC failure"));

        AtomicReference<SafetyEvaluatorException> errorRef = new AtomicReference<>();
        mExtensions.openEvaluationScope(
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationScope result) {}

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
    public void testOpenEvaluationScope_nullParameters_throwsNullPointerException() {
        OutcomeReceiver<SafetyEvaluationScope, SafetyEvaluatorException> receiver =
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(SafetyEvaluationScope result) {}

                    @Override
                    public void onError(SafetyEvaluatorException error) {}
                };

        assertThrows(
                NullPointerException.class, () -> mExtensions.openEvaluationScope(null, receiver));
        assertThrows(
                NullPointerException.class,
                () -> mExtensions.openEvaluationScope(Runnable::run, null));
    }

    @Test
    public void testGetInstance_nullContext_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () -> SafetyEvaluatorExtensions.getInstance(null));
    }

    @Test
    public void testGetVersion_returnsExpectedVersion() {
        assertThat(SafetyEvaluatorExtensions.getVersion()).isEqualTo(1);
    }
}
