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
import android.content.Intent
import com.android.server.wm.utils.FakeSystemClock
import androidx.test.filters.SmallTest
import com.android.server.wm.BackgroundActivityStartController.BalExemptionCheck
import com.android.server.wm.BackgroundActivityStartController.BalState
import com.android.server.wm.BackgroundActivityStartController.BalVerdict
import com.android.server.wm.DifferentDisplayLaunchCheck.LOST_FOCUS_GRACE_PERIOD_MS
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

/**
 * Tests for [DifferentDisplayLaunchCheck].
 *
 * atest WmTests:DifferentDisplayLaunchCheckTests
 */
@SmallTest
@RunWith(JUnit4::class)
class DifferentDisplayLaunchCheckTests {

    companion object {
        const val CALLING_UID = 1001
        const val DIFFERENT_CALLING_UID = 1002

        const val CURRENT_APP_DISPLAY = 2
        const val TASK_DISPLAY = 3
        const val DIFFERENT_TASK_DISPLAY = 4

        private fun setTaskUid(task: Task, uid: Int) {
            val field = Task::class.java.getDeclaredField("effectiveUid")
            field.isAccessible = true
            field.set(task, uid)
        }

        private fun setViaReflection(obj: Any, property: String, value: Any?) {
            try {
                val field = obj.javaClass.getDeclaredField(property)
                field.isAccessible = true
                field.set(obj, value)
            } catch (e: NoSuchFieldException) {
                throw IllegalArgumentException("Cannot set $property of ${obj.javaClass}", e)
            } catch (e: IllegalAccessException) {
                throw IllegalArgumentException("Cannot set $property of ${obj.javaClass}", e)
            }
        }
    }

    private val clock = FakeSystemClock()
    private val service = mock<ActivityTaskManagerService> {
        on { getPackageNameIfUnique(anyInt(), anyInt()) } doReturn "package"
    }
    private val rootWindowContainer = mock<RootWindowContainer>()
    private val checkAllowlisted = mock<BalExemptionCheck> {
        on { evaluate(any()) } doReturn BalVerdict.BLOCK
    }
    private val displayArea = mock<TaskDisplayArea> {
        on { displayId } doReturn TASK_DISPLAY
    }
    private val callerApp = mock<WindowProcessController> {
        on { topActivityDisplayArea } doReturn displayArea
    }

    private val task = mock<Task> {
        on { displayId } doReturn TASK_DISPLAY
        on { toString() } doReturn "Task"
    }
    private val differentTask = mock<Task> {
        on { displayId } doReturn TASK_DISPLAY
        on { toString() } doReturn "DifferentTask"
    }
    private val taskOnDifferentDisplay = mock<Task> {
        on { displayId } doReturn DIFFERENT_TASK_DISPLAY
        on { toString() } doReturn "TaskOnDifferentDisplay"
    }
    private val differentTaskOnDifferentDisplay = mock<Task> {
        on { displayId } doReturn DIFFERENT_TASK_DISPLAY
        on { toString() } doReturn "DifferentTaskOnDifferentDisplay"
    }

    private val options = mock<ActivityOptions> {
        on { launchDisplayId } doReturn CURRENT_APP_DISPLAY
    }
    private val check = DifferentDisplayLaunchCheck(clock)

    private lateinit var state: BalState

    @Before
    fun setUp() {
        setViaReflection(service, "mActiveUids", MirrorActiveUids())
        setViaReflection(service, "mVisibleActivityProcessTracker",
            mock<VisibleActivityProcessTracker>()
        )
        setViaReflection(service, "mGlobalLock", WindowManagerGlobalLock())
        service.mRootWindowContainer = rootWindowContainer

        val realController = BackgroundActivityStartController(service,
            mock<ActivityTaskSupervisor>()
        )
        state = realController.BalState(
            /* callingUid= */ CALLING_UID,
            /* callingPid= */ 100,
            /* callingPackage= */ "package",
            /* realCallingUid= */ CALLING_UID,
            /* realCallingPid= */ 100,
            /* callerApp= */ callerApp,
            /* originatingPendingIntent= */ null,
            /* allowBalExemptionForSystemProcess= */ false,
            /* resultRecord= */ null,
            /* intent= */ Intent(),
            /* checkedOptions= */ options
        )

        setTaskUid(task, CALLING_UID)
        setTaskUid(differentTask, DIFFERENT_CALLING_UID)
        setTaskUid(taskOnDifferentDisplay, CALLING_UID)
        setTaskUid(differentTaskOnDifferentDisplay, DIFFERENT_CALLING_UID)

        check.onFocusedDisplayChanged(TASK_DISPLAY)
    }

    @Test
    fun testInvalidDisplay_shouldNotBeBlocked() {
        options.stub { on { launchDisplayId } doReturn -1 } // set empty value
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testInstrumenting_shouldNotBeBlocked() {
        callerApp.stub { on { isInstrumenting } doReturn true }
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testAllowlisted_shouldNotBeBlocked() {
        checkAllowlisted.stub {
            on { evaluate(any()) } doReturn BalVerdict(
                BackgroundActivityStartController.BAL_ALLOW_PERMISSION,
                "Permission"
            ).allowNewTask()
        }
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testSameDisplay_shouldNotBeBlocked() {
        displayArea.stub { on { displayId } doReturn CURRENT_APP_DISPLAY }
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testFocusedTask_shouldNotBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testNeverFocusedTask_shouldBeBlocked() {
        check.onTaskFocusChanged(differentTask, /* focused= */ true)
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testWithinGracePeriod_shouldNotBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        check.onTaskFocusChanged(differentTask, /* focused= */ true)
        check.onTaskFocusChanged(task, /* focused= */ false)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() - 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testOutOfGracePeriod_shouldBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        check.onTaskFocusChanged(differentTask, /* focused= */ true)
        check.onTaskFocusChanged(task, /* focused= */ false)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() + 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testOutOfGracePeriod_noNewFocusedTask_shouldBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        check.onTaskFocusChanged(task, /* focused= */ false)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() + 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testFocusedTask_shouldNotBeBlocked_displayFocusChanged() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        check.onTaskFocusChanged(taskOnDifferentDisplay, /* focused= */ true)
        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)
        displayArea.stub { on { displayId } doReturn DIFFERENT_TASK_DISPLAY }
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testWithinGracePeriod_shouldNotBeBlocked_displayFocusChanged() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        val elapsedTime = 10L
        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)
        clock.advanceTime(elapsedTime)
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() - elapsedTime - 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testWithinGracePeriod_shouldNotBeBlocked_displayFocusChangedAfterTaskFocusChanged() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        val elapsedTime = 10L
        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)
        clock.advanceTime(elapsedTime)
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() - elapsedTime - 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testOutOfGracePeriod_shouldBeBlocked_displayFocusChanged() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        val elapsedTime = 10L
        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)
        clock.advanceTime(elapsedTime)
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() - elapsedTime + 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testOutOfGracePeriod_shouldBeBlocked_displayFocusChangedAfterTaskFocusChanged() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong())

        val elapsedTime = 10L
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)
        clock.advanceTime(elapsedTime)
        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() + 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testTaskLostFocusOnUnfocusedDisplay_noGracePeriod_shouldBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)

        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)
        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() + 1)

        check.onTaskFocusChanged(task, /* focused= */ false)
        check.onTaskFocusChanged(differentTask, /* focused= */ true)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testDisplayRemoved_uidOfLastFocusedDisplayInGracePeriod_shouldNotBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)

        check.onDisplayRemoved(TASK_DISPLAY)
        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)

        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() - 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testDisplayRemoved_uidOfLastFocusedDisplayOutOfGracePeriod_shouldBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)

        check.onDisplayRemoved(TASK_DISPLAY)
        check.onFocusedDisplayChanged(DIFFERENT_TASK_DISPLAY)

        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() + 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testFocusedDisplayRemoved_uidOfLastFocusedDisplayOutOfGracePeriod_shouldBeBlocked() {
        check.onTaskFocusChanged(task, /* focused= */ true)
        check.onTaskFocusChanged(differentTaskOnDifferentDisplay, /* focused= */ true)

        check.onDisplayRemoved(TASK_DISPLAY)

        clock.advanceTime(LOST_FOCUS_GRACE_PERIOD_MS.toLong() + 1)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }
}
