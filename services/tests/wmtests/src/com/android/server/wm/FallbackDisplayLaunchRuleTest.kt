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
import android.window.FallbackDisplayLaunchRuleData
import android.window.FallbackDisplayLaunchRuleData.FALLBACK_REAL_CALLING_PROCESS_TDA
import android.window.FallbackDisplayLaunchRuleData.FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA
import android.window.FallbackDisplayLaunchRuleData.FALLBACK_TARGET_ACTIVITY_PROCESS_TDA
import android.window.FallbackDisplayLaunchRuleData.FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA
import android.window.FallbackDisplayLaunchRuleData.MAX_FALLBACK
import android.window.FallbackDisplayLaunchRuleData.MIN_FALLBACK
import androidx.test.filters.SmallTest
import com.android.server.wm.DisplayLaunchRule.Result
import com.android.server.wm.DisplayLaunchRule.Result.STATUS_CANDIDATE
import com.android.server.wm.DisplayLaunchRule.Result.STATUS_UNRESOLVED
import com.android.server.wm.WindowContainer.POSITION_TOP
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

/**
 * Tests for [FallbackDisplayLaunchRule].
 *
 * Build/Install/Run:
 *  atest WmTests:FallbackDisplayLaunchRuleTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner::class)
class FallbackDisplayLaunchRuleTest : WindowTestsBase() {
    private val emptyArgs = launchArgs()
    private val initResult = Result(null /* taskDisplayArea */, "init", STATUS_UNRESOLVED)

    @Test
    fun testEvaluate_currentResultResolved_returnsCurrentResult() {
        val fallbacks = intArrayOf(FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA)
        val data = FallbackDisplayLaunchRuleData(fallbacks)
        val rule = FallbackDisplayLaunchRule(mAtm, data)
        val currentResult = Result(null /* taskDisplayArea */, "already-resolved", STATUS_CANDIDATE)

        val result = rule.evaluate(emptyArgs, currentResult)

        assertThat(result).isEqualTo(currentResult)
        assertThat(result.hasCandidate()).isTrue()
    }

    @Test
    fun testEvaluate_emptyFallback_returnsNoFallbackResolved() {
        val fallbacks = intArrayOf()
        val data = FallbackDisplayLaunchRuleData(fallbacks)
        val rule = FallbackDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(emptyArgs, initResult)

        assertThat(result.taskDisplayArea).isNull()
        assertThat(result.reason).isEqualTo("no-fallback-resolved")
        assertThat(result.hasCandidate()).isFalse()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_allFallbacksEmptyArgs_resolvesToNullTda() {
        val fallbacks = (MIN_FALLBACK..MAX_FALLBACK).toList().toIntArray()
        val data = FallbackDisplayLaunchRuleData(fallbacks)
        val rule = FallbackDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(emptyArgs, initResult)

        assertThat(result.taskDisplayArea).isNull()
        assertThat(result.reason).isEqualTo("display-area-from-root-default-fallback")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_targetActivityLaunchedFromProcessFallback_resolvesToLaunchProcessTda() {
        val (pid, uid) = Pair(123, 777)
        val secondScreen = addNewDisplayContentAt(POSITION_TOP)
        val tda = secondScreen.defaultTaskDisplayArea
        val wpc = mock<WindowProcessController> { on { topActivityDisplayArea } doReturn tda }
        mAtm.stub { on { getProcessController(pid, uid) } doReturn wpc }
        val activity = ActivityBuilder(mAtm).setLaunchedFromPid(pid).setLaunchedFromUid(uid).build()

        val args = launchArgs(reason = "applicationLaunching", startActivity = activity)
        val fallbacks = intArrayOf(FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA)
        val data = FallbackDisplayLaunchRuleData(fallbacks)
        val rule = FallbackDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isEqualTo(tda)
        assertThat(result.reason).isEqualTo("display-area-for-launching-record")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_targetActivityProcessFallback_resolvesToRecordTda() {
        val (processName, uid) = Pair("testProcess", 777)
        val secondScreen = addNewDisplayContentAt(POSITION_TOP)
        val tda = secondScreen.defaultTaskDisplayArea
        val wpc = mock<WindowProcessController> { on { topActivityDisplayArea } doReturn tda }
        mAtm.stub { on { getProcessController(processName, uid) } doReturn wpc }
        val activity = mock<ActivityRecord> {
            on { canBeLaunchedOnDisplay(tda.displayId) } doReturn true
            on { getProcessName() } doReturn processName
            on { getUid() } doReturn uid
        }
        val request = ActivityStarter.Request()

        val args = launchArgs(
            reason = "topMostActivityInApplicationLaunching",
            startActivity = activity,
            request = request,
        )
        val fallbacks = intArrayOf(FALLBACK_TARGET_ACTIVITY_PROCESS_TDA)
        val data = FallbackDisplayLaunchRuleData(fallbacks, true /* resolveAsFinal */)
        val rule = FallbackDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isEqualTo(tda)
        assertThat(result.reason).isEqualTo("display-area-for-record")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isTrue()
    }

    @Test
    fun testEvaluate_realCallingProcessFallback_resolvesToSourceProcessTda() {
        val (pid, uid) = Pair(123, 777)
        val secondScreen = addNewDisplayContentAt(POSITION_TOP)
        val tda = secondScreen.defaultTaskDisplayArea
        val wpc = mock<WindowProcessController> { on { topActivityDisplayArea } doReturn tda }
        mAtm.stub { on { getProcessController(pid, uid) } doReturn wpc }
        val activity = ActivityBuilder(mAtm).setLaunchedFromPid(pid).setLaunchedFromUid(uid).build()
        val request = ActivityStarter.Request().apply {
            realCallingPid = pid
            realCallingUid = uid
        }

        val args = launchArgs(
            reason = "sourceProcess",
            startActivity = activity,
            request = request,
        )
        val fallbacks = intArrayOf(FALLBACK_REAL_CALLING_PROCESS_TDA)
        val data = FallbackDisplayLaunchRuleData(fallbacks)
        val rule = FallbackDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isEqualTo(tda)
        assertThat(result.reason).isEqualTo("display-area-from-source-process")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_topFocusedOrRootDefaultFallback_resolvesToTopFocusedTda() {
        val homeRootTask = getHomeRootTaskAndMoveToTop(mRootWindowContainer.defaultTaskDisplayArea)
        val activity = ActivityBuilder(mAtm).setTask(homeRootTask).build()

        val args = launchArgs(reason = "home", startActivity = activity)
        val fallbacks = intArrayOf(FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA)
        val data = FallbackDisplayLaunchRuleData(fallbacks)
        val rule = FallbackDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(args, initResult)

        assertThat(result.taskDisplayArea).isEqualTo(mRootWindowContainer.defaultTaskDisplayArea)
        assertThat(result.reason).isEqualTo("display-area-from-top-focused-fallback")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isFalse()
    }

    @Test
    fun testEvaluate_topFocusedOrRootDefaultFallback_resolvesToNullTda() {
        val fallbacks = intArrayOf(FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA)
        val data = FallbackDisplayLaunchRuleData(fallbacks)
        val rule = FallbackDisplayLaunchRule(mAtm, data)

        val result = rule.evaluate(emptyArgs, initResult)

        assertThat(result.taskDisplayArea).isNull()
        assertThat(result.reason).isEqualTo("display-area-from-root-default-fallback")
        assertThat(result.hasCandidate()).isTrue()
        assertThat(result.isFinal).isFalse()
    }
}
