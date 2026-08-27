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

package com.android.systemui.agenticon.domain.interactor

import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.coroutines.assertCompleted
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi

/**
 * Asserts that the [SetAgentTaskResultModel] is a [SetAgentTaskResultModel.Outcome] and optionally
 * verifies its properties. Returns the cast [SetAgentTaskResultModel.Outcome] for chaining.
 */
fun SetAgentTaskResultModel.assertOutcome(
    wasStateChanged: Boolean? = null,
    wasEventShown: Boolean? = null,
): SetAgentTaskResultModel.Outcome {
    assertThat(this).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
    val outcome = this as SetAgentTaskResultModel.Outcome
    if (wasStateChanged != null) {
        assertThat(outcome.wasStateChanged).isEqualTo(wasStateChanged)
    }
    if (wasEventShown != null) {
        assertThat(outcome.wasEventShown).isEqualTo(wasEventShown)
    }
    return outcome
}

/**
 * Asserts that the [Deferred] is completed, that its result is a [SetAgentTaskResultModel.Outcome],
 * and optionally verifies its properties.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Deferred<SetAgentTaskResultModel>.assertCompletedWithOutcome(
    wasStateChanged: Boolean? = null,
    wasEventShown: Boolean? = null,
): SetAgentTaskResultModel.Outcome {
    assertCompleted()
    return getCompleted()
        .assertOutcome(wasStateChanged = wasStateChanged, wasEventShown = wasEventShown)
}

/**
 * Asserts that the [SetAgentTaskResultModel] is a [SetAgentTaskResultModel.Error] and optionally
 * verifies its error message. Returns the cast [SetAgentTaskResultModel.Error] for chaining.
 */
fun SetAgentTaskResultModel.assertError(
    expectedError: String? = null,
    errorContains: String? = null,
): SetAgentTaskResultModel.Error {
    assertThat(this).isInstanceOf(SetAgentTaskResultModel.Error::class.java)
    val errorResult = this as SetAgentTaskResultModel.Error
    if (expectedError != null) {
        assertThat(errorResult.error).isEqualTo(expectedError)
    }
    if (errorContains != null) {
        assertThat(errorResult.error).contains(errorContains)
    }
    return errorResult
}

/**
 * Asserts that the [Deferred] is completed and that its result is a
 * [SetAgentTaskResultModel.Error].
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Deferred<SetAgentTaskResultModel>.assertCompletedWithError(
    expectedError: String? = null,
    errorContains: String? = null,
): SetAgentTaskResultModel.Error {
    assertCompleted()
    return getCompleted().assertError(expectedError = expectedError, errorContains = errorContains)
}
