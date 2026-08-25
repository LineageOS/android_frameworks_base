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

import android.app.ActivityOptions
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.platform.test.annotations.Presubmit
import android.window.PreferredDisplayLaunchRuleData
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_TARGET_TASK_TDA
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn
import com.android.server.wm.DisplayLaunchRule.Result
import com.android.server.wm.DisplayLaunchRule.Result.STATUS_CANDIDATE
import com.android.server.wm.DisplayLaunchRule.Result.STATUS_UNRESOLVED
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.whenever

/**
 * Tests for [PreferredDisplayLaunchRule].
 *
 * Build/Install/Run:
 *  atest WmTests:PreferredDisplayLaunchRuleTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner::class)
class PreferredDisplayLaunchRuleTest : WindowTestsBase() {
    private val emptyArgs = launchArgs()
    private val initResult = Result(null /* taskDisplayArea */, "init", STATUS_UNRESOLVED)

    @Test
    fun testEvaluate_currentResultResolved_returnsCurrentResult() {
        val currentResult = Result(null /* taskDisplayArea */, "already-resolved", STATUS_CANDIDATE)
        val data = PreferredDisplayLaunchRuleData(intArrayOf(RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN))
        val rule = PreferredDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(emptyArgs, currentResult)

        assertThat(result).isEqualTo(currentResult)
        assertThat(result.hasCandidate()).isTrue()
    }

    @Test
    fun testEvaluate_emptyData_returnsNoPreferredDisplay() {
        val data = PreferredDisplayLaunchRuleData(intArrayOf())
        val rule = PreferredDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(emptyArgs, initResult)

        assertThat(result.taskDisplayArea).isNull()
        assertThat(result.reason).isEqualTo("no-preferred-display")
        assertThat(result.hasCandidate()).isFalse()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_optionDisplayResolverDefaultConstructor_returnsDisplayFromOptionNonStop() {
        val data = PreferredDisplayLaunchRuleData(
            intArrayOf(RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID),
        )
        val rule = PreferredDisplayLaunchRule(mAtm, data)

        val options = ActivityOptions.makeBasic()
        options.launchDisplayId = mDisplayContent.displayId
        val args = launchArgs(reason = "launchDisplay", options = options)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isEqualTo(mDisplayContent.defaultTaskDisplayArea)
        assertThat(result.reason).isEqualTo("display-from-option=0")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_allResolversEmptyContext_returnsNoPreferredDisplay() {
        val resolvers =
            intArrayOf(
                RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN,
                RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID,
                RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID,
                RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA,
                RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID,
                RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK,
                RESOLVER_TARGET_TASK_TDA,
                RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID,
            )
        val data = PreferredDisplayLaunchRuleData(resolvers)
        val rule = PreferredDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(emptyArgs, initResult)

        assertThat(result.taskDisplayArea).isNull()
        assertThat(result.reason).isEqualTo("no-preferred-display")
        assertThat(result.hasCandidate()).isFalse()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_optionDisplayAllFallbacks_returnsDisplayFromOption() {
        val resolvers = intArrayOf(RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID)
        val data = PreferredDisplayLaunchRuleData(resolvers, true /* resolveAsFinal */)
        val rule = PreferredDisplayLaunchRule(mAtm, data)

        val options = ActivityOptions.makeBasic()
        options.launchDisplayId = mDisplayContent.displayId
        val args = launchArgs(reason = "launchDisplayFallbacks", options = options)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isEqualTo(mDisplayContent.defaultTaskDisplayArea)
        assertThat(result.reason).isEqualTo("display-from-option=0")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isTrue()
    }

    @Test
    fun testEvaluate_multiDisplayUnsupported_returnsNullDisplay() {
        val resolvers = intArrayOf(RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID)
        val data = PreferredDisplayLaunchRuleData(resolvers, true /* resolveAsFinal */)
        val rule = PreferredDisplayLaunchRule(mAtm, data)

        mAtm.mSupportsMultiDisplay = false
        val display = createNewDisplay()
        val options = ActivityOptions.makeBasic()
        options.launchDisplayId = display.displayId
        val args = launchArgs(reason = "noMultiDisplay", options = options)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isNull()
        assertThat(result.reason).isEqualTo("rerouted-to-default-no-multi-display")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isTrue()
    }

    @Test
    fun testEvaluate_homeOnUnsupportedDisplayArea_returnsNullDisplay() {
        val resolvers = intArrayOf(RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID)
        val data = PreferredDisplayLaunchRuleData(resolvers, true /* resolveAsFinal */)
        val rule = PreferredDisplayLaunchRule(mAtm, data)

        spyOn(mAtm.mRootWindowContainer)
        doReturn(false).whenever(mAtm.mRootWindowContainer)
            .canStartHomeOnDisplayArea(any(), any(), any())
        val display = createNewDisplay()
        val options = ActivityOptions.makeBasic()
        options.launchDisplayId = display.displayId
        val homeActivity = ActivityBuilder(mAtm).setCreateTask(true).build()
        homeActivity.windowConfiguration.setActivityType(ACTIVITY_TYPE_HOME)
        val args =
            launchArgs(reason = "unsupportedHome", startActivity = homeActivity, options = options)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isNull()
        assertThat(result.reason).isEqualTo("rerouted-to-default-unsupported-home")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isTrue()
    }
}
