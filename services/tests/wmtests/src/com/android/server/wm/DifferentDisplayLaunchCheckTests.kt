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
import android.app.TaskStackListener
import android.content.Intent
import androidx.test.filters.SmallTest
import com.android.server.wm.BackgroundActivityStartController.BalExemptionCheck
import com.android.server.wm.BackgroundActivityStartController.BalState
import com.android.server.wm.BackgroundActivityStartController.BalVerdict
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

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
        const val CURRENT_APP_DISPLAY = 2
        const val DIFFERENT_DISPLAY = 3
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
        on { displayId } doReturn DIFFERENT_DISPLAY
    }
    private val callerApp = mock<WindowProcessController> {
        on { topActivityDisplayArea } doReturn displayArea
    }
    private val focusedTask = mock<Task>()

    private val options = mock<ActivityOptions> {
        on { launchDisplayId } doReturn CURRENT_APP_DISPLAY
    }
    private val check = DifferentDisplayLaunchCheck(service, clock)
    private lateinit var listener: TaskStackListener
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

        check.onSystemReady()

        val captor = ArgumentCaptor.forClass(TaskStackListener::class.java)
        verify(service).registerTaskStackListener(captor.capture())
        listener = captor.value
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
        setFocusedTaskUid(CALLING_UID)
        rootWindowContainer.stub { on { topDisplayFocusedLeafTask } doReturn focusedTask }
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testNotFocusedTask_shouldBeBlocked() {
        setFocusedTaskUid(CALLING_UID + 1)
        rootWindowContainer.stub { on { topDisplayFocusedLeafTask } doReturn focusedTask }
        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    @Test
    fun testWithinGracePeriod_shouldNotBeBlocked() {
        setFocusedTaskUid(CALLING_UID)
        rootWindowContainer.stub { on { anyTaskForId(anyInt()) } doReturn focusedTask }

        listener.onTaskFocusChanged(123, /* focused= */ false)
        clock.advanceTime(100)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isFalse()
    }

    @Test
    fun testGracePeriod_expired_shouldBeBlocked() {
        setFocusedTaskUid(CALLING_UID)
        rootWindowContainer.stub { on { anyTaskForId(anyInt()) } doReturn focusedTask }

        listener.onTaskFocusChanged(123, /* focused= */ false)

        // Advance time beyond grace period (3000ms)
        clock.advanceTime(3001)

        val blocked = check.shouldBeBlocked(
            state, state.mCallingUid, state.mCallerApp, checkAllowlisted
        )
        assertThat(blocked).isTrue()
    }

    private fun setFocusedTaskUid(uid: Int) {
        val field = Task::class.java.getDeclaredField("effectiveUid")
        field.isAccessible = true
        field.set(focusedTask, uid)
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
