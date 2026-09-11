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
import android.app.ActivityOptions
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.os.Binder
import android.platform.test.annotations.Presubmit
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn
import com.android.server.wm.ActivityStarter.Factory
import com.android.window.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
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
     * Verifies that startExistingRecentsIfPossible targets the TaskDisplayArea of the display
     * specified in ActivityOptions, moving the background home/recents task to front.
     */
    @Test
    fun testStartExistingRecentsIfPossible_secondaryDisplay_movesTaskToFront() {
        val secondaryDisplay = createNewDisplay()
        val secondaryTda = secondaryDisplay.defaultTaskDisplayArea!!

        // Create a home task on the secondary display
        val homeTask =
            secondaryTda.createRootTask(
                WINDOWING_MODE_UNDEFINED,
                ACTIVITY_TYPE_HOME,
                true, /* onTop */
            )
        val homeActivity =
            ActivityBuilder(mAtm)
                .setTask(homeTask)
                .setComponent(ComponentName(TEST_HOME_PACKAGE_NAME, TEST_HOME_ACTIVITY_NAME))
                .build()

        // Place an app task on top so the home task is in the background
        val topTask =
            secondaryTda.createRootTask(
                WINDOWING_MODE_UNDEFINED,
                ACTIVITY_TYPE_STANDARD,
                true, /* onTop */
            )
        ActivityBuilder(mAtm).setTask(topTask).build()

        // Configure caller as recents
        val recentTasks = mAtm.recentTasks
        spyOn(recentTasks)
        doReturn(true).whenever(recentTasks).isCallerRecents(any())
        doReturn(ComponentName(TEST_RECENTS_PACKAGE_NAME, TEST_RECENTS_ACTIVITY_NAME))
            .whenever(recentTasks)
            .recentsComponent

        assertThat(secondaryTda.topRootTask).isEqualTo(topTask)

        // 1. With null options (targeting default display), it returns false and leaves topTask on
        // top
        val defaultResult = controller.startExistingRecentsIfPossible(homeActivity.intent, null)
        assertThat(defaultResult).isFalse()
        assertThat(secondaryTda.topRootTask).isEqualTo(topTask)

        // 2. With launchDisplayId targeting secondaryDisplay, homeTask is moved to front and
        // returns true
        val options =
            ActivityOptions.makeBasic().apply { launchDisplayId = secondaryDisplay.displayId }
        val secondaryResult =
            controller.startExistingRecentsIfPossible(homeActivity.intent, options)
        assertThat(secondaryResult).isTrue()
        assertThat(secondaryTda.topRootTask).isEqualTo(homeTask)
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
        private const val TEST_RECENTS_ACTIVITY_NAME = "TestRecentsActivity"
        private const val TEST_RECENTS_PACKAGE_NAME = "com.android.test.recents"
    }
}
