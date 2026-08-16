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

package com.android.server.wm

import android.platform.test.annotations.Presubmit
import androidx.test.filters.SmallTest
import com.android.server.wm.DisplayLaunchRule.Result
import com.android.server.wm.DisplayLaunchRule.Result.STATUS_UNRESOLVED
import com.android.server.wm.DisplayLaunchRule.Result.STATUS_CANDIDATE
import com.google.common.truth.Truth.assertThat
import java.util.function.Supplier
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

/**
 * Creates an anonymous [DisplayLaunchRule] for testing purposes.
 *
 * This factory function simplifies the setup of display rules by accepting an
 * [evaluation] lambda to dictate the behavior of [DisplayLaunchRule.evaluate]. This
 * avoids the boilerplate of creating concrete rule subclasses for every test case.
 *
 * @param evaluation the lambda providing the logic for evaluating a [LaunchArgs]
 *                   and returning a [DisplayLaunchRule.Result].
 * @return an instance of [DisplayLaunchRule] configured with the given [evaluation].
 */
internal fun createDisplayRule(
    evaluation: (LaunchArgs) -> Result,
): DisplayLaunchRule = object : DisplayLaunchRule() {
    override fun evaluate(args: LaunchArgs, currentResult: Result) = evaluation(args)
}

/**
 * Tests for [DisplayLaunchRule.Result].
 *
 * Build/Install/Run:
 *  atest WmTests:DisplayLaunchRuleTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner::class)
class DisplayLaunchRuleTest : WindowTestsBase() {
    private val tda = mock<TaskDisplayArea>()
    private val fallbackTda = mock<TaskDisplayArea>()
    private val fallbackTdaSupplier = Supplier<TaskDisplayArea> { fallbackTda }

    @Test
    fun testResult_withFinalStatus_returnsFinalResult() {
        val result = Result(tda, "test-reason", STATUS_CANDIDATE)

        val finalResult = result.withFinalStatus()

        assertThat(finalResult.taskDisplayArea()).isEqualTo(tda)
        assertThat(finalResult.reason()).isEqualTo("test-reason")
        assertThat(finalResult.isFinal).isTrue()
    }

    @Test
    fun testResult_applyFallbackIfNeeded_hasTaskDisplayArea_returnsSelf() {
        val result = Result(tda, "rule-applied-reason", STATUS_CANDIDATE)

        val finalResult = result.applyFallbackIfNeeded(fallbackTdaSupplier, "fallback-reason")

        assertThat(finalResult).isSameInstanceAs(result)
        assertThat(finalResult.taskDisplayArea()).isEqualTo(tda)
        assertThat(finalResult.reason()).isEqualTo("rule-applied-reason")
    }

    @Test
    fun testResult_applyFallbackIfNeeded_nullTdaCandidate_usesFallbackTdaWithRuleReason() {
        val result = Result(null, "rerouted-to-default", STATUS_CANDIDATE)

        val finalResult = result.applyFallbackIfNeeded(fallbackTdaSupplier, "fallback-reason")

        assertThat(finalResult).isNotSameInstanceAs(result)
        assertThat(finalResult.taskDisplayArea()).isEqualTo(fallbackTda)
        assertThat(finalResult.reason()).isEqualTo("rerouted-to-default")
        assertThat(finalResult.hasCandidate()).isTrue()
    }

    @Test
    fun testResult_applyFallbackIfNeeded_nullTdaUnresolved_usesFallbackTdaAndFallbackReason() {
        val result = Result(null, "init", STATUS_UNRESOLVED)

        val finalResult = result.applyFallbackIfNeeded(fallbackTdaSupplier, "default-task-display-area")

        assertThat(finalResult).isNotSameInstanceAs(result)
        assertThat(finalResult.taskDisplayArea()).isEqualTo(fallbackTda)
        assertThat(finalResult.reason()).isEqualTo("default-task-display-area")
        assertThat(finalResult.isFinal).isTrue()
    }
}
