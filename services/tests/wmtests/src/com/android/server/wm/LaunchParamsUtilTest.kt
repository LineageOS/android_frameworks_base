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
import androidx.test.filters.SmallTest
import com.android.server.wm.LaunchParamsController.LaunchParams
import com.google.common.truth.Truth.assertThat
import java.util.function.Consumer
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

/**
 * Tests for [LaunchParamsUtil].
 *
 * Build/Install/Run:
 *  atest WmTests:LaunchParamsUtilTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner::class)
class LaunchParamsUtilTest : WindowTestsBase() {

    @Test
    fun getPreferredLaunchTaskDisplayArea_usesSourcesDisplayAreaIdPriorToTaskIfSet() {
        val sourceRecord = ActivityBuilder(mAtm).setCreateTask(true).build()
        val task = TaskBuilder(mSupervisor).build()
        val logger: Consumer<String> = mock()

        // Both source and task have display areas.
        // Resolution order in getPreferredDisplayAreaInner favors source first.
        val result = LaunchParamsUtil.getPreferredLaunchTaskDisplayArea(
            mSupervisor, task, /* options= */ null, sourceRecord,
            /* currentParams= */ null, /* activityRecord= */ null, /* request= */ null, logger,
        )

        assertThat(result).isEqualTo(sourceRecord.displayArea)
        verify(logger).accept(eq("display-area-from-source=${sourceRecord.displayArea}"))
    }

    @Test
    fun getPreferredLaunchTaskDisplayArea_multiDisplayUnsupported_reroutesToDefaultTaskDisplayArea() {
        mAtm.mSupportsMultiDisplay = false
        val display = createNewDisplay()
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(display.displayId)
        val logger: Consumer<String> = mock()

        val result = LaunchParamsUtil.getPreferredLaunchTaskDisplayArea(
            mSupervisor, /* task= */ null, options, /* source= */ null,
            /* currentParams= */ null, /* activityRecord= */ null, /* request= */ null, logger,
        )

        assertThat(result).isEqualTo(mRootWindowContainer.defaultTaskDisplayArea)
        // It initially resolves to the requested display area from options
        verify(logger).accept(eq("display-from-option=${display.displayId}"))
        verify(logger).accept(eq("rerouted-to-default-no-multi-display"))
    }

    @Test
    fun getPreferredLaunchTaskDisplayArea_homeActivityOnUnsupportedDisplay_reroutesToDefaultTaskDisplayArea() {
        val display = createNewDisplay()
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(display.displayId)
        val logger: Consumer<String> = mock()
        val activityRecord = ActivityBuilder(mAtm).build()
        activityRecord.setActivityType(ACTIVITY_TYPE_HOME)

        val result = LaunchParamsUtil.getPreferredLaunchTaskDisplayArea(
            mSupervisor, /* task= */ null, options, /* source= */ null,
            /* currentParams= */ null, activityRecord, /* request= */ null, logger,
        )

        assertThat(result).isEqualTo(mRootWindowContainer.defaultTaskDisplayArea)
        // It initially resolves to the requested display area from options
        verify(logger).accept(eq("display-from-option=${display.displayId}"))
        verify(logger).accept(eq("rerouted-to-default-unsupported-home"))
    }

    @Test
    fun getPreferredLaunchTaskDisplayArea_defaultsToPrimaryDisplayArea() {
        val activityRecord = ActivityBuilder(mAtm).build()
        val logger: Consumer<String> = mock()

        val result = LaunchParamsUtil.getPreferredLaunchTaskDisplayArea(
            mSupervisor, /* task= */ null, /* options= */ null, /* source= */ null,
            /* currentParams= */ null, activityRecord, /* request= */ null, logger,
        )

        assertThat(result).isEqualTo(mRootWindowContainer.defaultTaskDisplayArea)
        verify(logger).accept(eq("display-area-from-default-fallback=${mRootWindowContainer.defaultTaskDisplayArea}"))
    }

    @Test
    fun getDisplayAreaFromOption_returnsDisplayAreaFromOptions() {
        val displayArea = mRootWindowContainer.defaultTaskDisplayArea
        val token = displayArea.mRemoteToken.toWindowContainerToken()
        val options = ActivityOptions.makeBasic().apply {
            launchTaskDisplayArea = token
        }

        val result = LaunchParamsUtil.getDisplayAreaFromOption(options)

        assertThat(result).isEqualTo(displayArea)
    }

    @Test
    fun getDisplayAreaFeatureFromOption_returnsDisplayAreaFeatureFromOptions() {
        val displayArea = mRootWindowContainer.defaultTaskDisplayArea
        val options = ActivityOptions.makeBasic().apply {
            launchTaskDisplayAreaFeatureId = displayArea.mFeatureId
            launchDisplayId = displayArea.displayId
        }

        val result = LaunchParamsUtil.getDisplayAreaFeatureFromOption(mSupervisor, options)

        assertThat(result).isEqualTo(displayArea)
    }

    @Test
    fun getDisplayFromOption_returnsDisplayFromOptions() {
        val displayContent = mRootWindowContainer.defaultDisplay
        val options = ActivityOptions.makeBasic().apply {
            launchDisplayId = displayContent.displayId
        }

        val result = LaunchParamsUtil.getDisplayFromOption(mSupervisor, options)

        assertThat(result).isEqualTo(displayContent.defaultTaskDisplayArea)
    }

    @Test
    fun getDisplayAreaFromSource_returnsSourceDisplayArea() {
        val sourceRecord = ActivityBuilder(mAtm).setCreateTask(true).build()
        val displayArea = sourceRecord.displayArea

        val result = LaunchParamsUtil.getDisplayAreaFromSource(sourceRecord, null /* task */)

        assertThat(result).isEqualTo(displayArea)
        assertThat(displayArea).isNotNull()
    }

    @Test
    fun getDisplayFromTask_returnsTaskDisplayArea() {
        val task = TaskBuilder(mSupervisor).build()

        val result = LaunchParamsUtil.getDisplayFromTask(task)

        assertThat(result).isEqualTo(task.displayArea)
    }

    @Test
    fun getDisplayFromCaller_returnsCallerDisplayArea() {
        val displayContent = mRootWindowContainer.defaultDisplay
        val options = ActivityOptions.makeBasic().apply {
            callerDisplayId = displayContent.displayId
        }

        val result = LaunchParamsUtil.getDisplayFromCaller(mSupervisor, options)

        assertThat(result).isEqualTo(displayContent.defaultTaskDisplayArea)
    }

    @Test
    fun getDisplayAreaFromNoDisplaySource_returnsHandoverDisplayArea() {
        val displayArea = mRootWindowContainer.defaultTaskDisplayArea
        val sourceRecord = ActivityBuilder(mAtm).build().apply {
            setIsNoDisplay(true)
            mHandoverTaskDisplayArea = displayArea
        }

        val result = LaunchParamsUtil.getDisplayAreaFromNoDisplaySource(sourceRecord)

        assertThat(result).isEqualTo(displayArea)
    }

    @Test
    fun getDisplayFromNoDisplaySource_returnsHandoverDisplayArea() {
        val displayContent = mRootWindowContainer.defaultDisplay
        val sourceRecord = ActivityBuilder(mAtm).build().apply {
            setIsNoDisplay(true)
            mHandoverLaunchDisplayId = displayContent.displayId
        }

        val result = LaunchParamsUtil.getDisplayFromNoDisplaySource(mSupervisor, sourceRecord)

        assertThat(result).isEqualTo(displayContent.defaultTaskDisplayArea)
    }

    @Test
    fun getDisplayAreaFromCurrentParams_returnsPreferredDisplayArea() {
        val displayArea = mRootWindowContainer.defaultTaskDisplayArea
        val params = LaunchParams().apply {
            mPreferredTaskDisplayArea = displayArea
        }

        val result = LaunchParamsUtil.getDisplayAreaFromCurrentParams(params)

        assertThat(result).isEqualTo(displayArea)
    }
}
