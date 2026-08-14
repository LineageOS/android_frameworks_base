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

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link SafetyEvaluatorException}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluatorExceptionTest {

    @Test
    public void testGettersAndMessages() {
        SafetyEvaluatorException ex =
                new SafetyEvaluatorException(
                        SafetyEvaluatorException.ERROR_INTERNAL, "Internal pipeline error");
        assertThat(ex.getErrorCode()).isEqualTo(SafetyEvaluatorException.ERROR_INTERNAL);
        assertThat(ex.getMessage()).isEqualTo("Internal pipeline error");
        assertThat(ex.getCause()).isNull();
    }

    @Test
    public void testEvaluatorUnavailableWithCause() {
        Throwable cause = new IllegalStateException("Connection dropped");
        SafetyEvaluatorException ex =
                new SafetyEvaluatorException(
                        SafetyEvaluatorException.ERROR_EVALUATOR_UNAVAILABLE,
                        "Host disconnected",
                        cause);
        assertThat(ex.getErrorCode())
                .isEqualTo(SafetyEvaluatorException.ERROR_EVALUATOR_UNAVAILABLE);
        assertThat(ex.getMessage()).isEqualTo("Host disconnected");
        assertThat(ex.getCause()).isEqualTo(cause);
    }

    @Test
    public void testCancelledException() {
        SafetyEvaluatorException ex =
                new SafetyEvaluatorException(
                        SafetyEvaluatorException.ERROR_CANCELLED, "Evaluation was cancelled");
        assertThat(ex.getErrorCode()).isEqualTo(SafetyEvaluatorException.ERROR_CANCELLED);
        assertThat(ex.getMessage()).isEqualTo("Evaluation was cancelled");
    }
}
