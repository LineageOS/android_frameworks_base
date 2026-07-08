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
 * limitations under the License
 */

package com.android.server.wm

import android.app.ActivityManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.os.Binder
import android.platform.test.annotations.Presubmit
import androidx.test.filters.SmallTest
import com.android.server.wm.ActivityStarter.Factory
import com.android.window.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for the [ActivityStartController].
 *
 * Build/Install/Run:
 *  atest WmTests:ActivityStartControllerTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner::class)
class ActivityStartControllerTest : WindowTestsBase() {
    private val intent = Intent()
    private val testHomeActivityInfo = ActivityInfo().apply {
        applicationInfo = ApplicationInfo()
        name = TEST_HOME_ACTIVITY_NAME
        packageName = TEST_HOME_PACKAGE_NAME
    }
    private val factory = mock<Factory>()
    private lateinit var controller: ActivityStartController
    private lateinit var starter: ActivityStarter

    @Before
    fun setUp() {
        controller = ActivityStartController(mAtm, mAtm.mTaskSupervisor, factory)
        starter = ActivityStarter(controller, mAtm, mAtm.mTaskSupervisor, mock(), mock())
        factory.stub { on { obtain() } doReturn starter }
    }

    /**
     * Verifies the post-execution recycling behavior based on the object pool flag.
     */
    @Test
    fun testObtainStarter_executed_recyclingBehavior() {
        val starter = controller.obtainStarter(intent, "starterAfterExecution")

        starter.execute()

        if (Flags.removeActivityStarterObjectPool()) {
            verify(factory, never()).recycle(eq(starter))
        } else {
            verify(factory).recycle(eq(starter))
        }
    }

    /**
     * Verifies the instance reuse behavior of the default factory based on the object pool flag.
     */
    @Test
    fun testObtainStarter_defaultFactory_objectPoolBehavior() {
        val defaultFactory = ActivityStarter.DefaultFactory(mAtm, mAtm.mTaskSupervisor, mock())
        controller = ActivityStartController(mAtm, mAtm.mTaskSupervisor, defaultFactory)

        val starter1 = controller.obtainStarter(intent, "defaultFactory_starter1")
        defaultFactory.recycle(starter1)
        val starter2 = controller.obtainStarter(intent, "defaultFactory_starter2")

        if (Flags.removeActivityStarterObjectPool()) {
            assertThat(starter1).isNotSameInstanceAs(starter2)
        } else {
            assertThat(starter1).isSameInstanceAs(starter2)
        }
    }

    /**
     * Ensures that when an [Activity] is started in a [TaskFragment] the associated
     * [ActivityStarter.Request] has the intent's resolved type correctly set.
     */
    @Test
    fun testStartActivityInTaskFragment_setsActivityStarterRequestResolvedType() {
        val intent = intent.setType(TEST_TYPE)

        controller.startActivityInTaskFragment(
            mock<TaskFragment>(),
            intent,
            null, /* activityOptions */
            null, /* resultTo */
            Binder.getCallingPid(),
            Binder.getCallingUid(),
            null, /* errorCallbackToken */
        )

        assertThat(starter.mRequest.resolvedType).isEqualTo(TEST_TYPE)
    }

    /**
     * Verifies that starting a home activity doesn't cause a NullPointerException when the
     * associated TaskDisplayArea has no root home task. This is the regression test for the
     * crash fixed in the change.
     */
    @Test
    fun testStartHomeActivity_nullRootHomeTask_noNpe() {
        // Get the default TaskDisplayArea and spy on it to control its methods to return a null
        // root home task, simulating the crash condition.
        val taskDisplayArea = mDefaultDisplay.defaultTaskDisplayArea.stub {
            on { taskDisplayArea!!.rootHomeTask } doReturn null
        }
        starter.spyAndStubExecuteResult(ActivityManager.START_SUCCESS)

        // Execute the method under test. This should not throw a NullPointerException.
        controller.startHomeActivity(
            intent,
            testHomeActivityInfo,
            "startHomeNullRootTaskNoNpe", /* reason */
            taskDisplayArea,
            true, /* onTop */
        )

        // Verify that since the root home task is null, we don't attempt to schedule a resume.
        verify(mAtm.mTaskSupervisor, never()).scheduleResumeTopActivities()
    }

    /**
     * Verifies that if a home activity start is successful and its root task was already in the
     * process of resuming, a new resume pass is scheduled.
     */
    @Test
    fun testStartHomeActivity_resumesWhenInResumeTopActivity() {
        // Create a mock root home task to set the condition that triggers the resume.
        val rootHomeTask = mock<Task>().apply { mInResumeTopActivity = true }
        // Get the default TaskDisplayArea and spy on it to return our mock task.
        val taskDisplayArea = mDefaultDisplay.defaultTaskDisplayArea.stub {
            on { taskDisplayArea!!.rootHomeTask } doReturn rootHomeTask
        }
        starter.spyAndStubExecuteResult(ActivityManager.START_SUCCESS)

        // Execute the method under test.
        controller.startHomeActivity(
            intent,
            testHomeActivityInfo,
            "startHomeInResume", /* reason */
            taskDisplayArea,
            true, /* onTop */
        )

        // Verify that since the start was successful and the task was in resume,
        // we schedule another resume.
        verify(mAtm.mTaskSupervisor).scheduleResumeTopActivities()
    }

    /**
     * Re-wraps the starter to return the specified [result] and registers it to the [factory].
     */
    private fun ActivityStarter.spyAndStubExecuteResult(result: Int) {
        starter = spy(this)
        doReturn(result).whenever(starter).execute()
        factory.stub { on { obtain() } doReturn starter }
    }

    companion object {
        private const val TEST_TYPE = "testType"
        private const val TEST_HOME_ACTIVITY_NAME = "TestHomeActivity"
        private const val TEST_HOME_PACKAGE_NAME = "com.android.test.home"
    }
}
