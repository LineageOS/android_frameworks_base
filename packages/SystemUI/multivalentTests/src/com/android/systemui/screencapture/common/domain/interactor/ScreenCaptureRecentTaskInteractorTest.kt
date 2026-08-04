/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.common.domain.interactor

import android.content.ComponentName
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectValues
import com.android.systemui.kosmos.runTest
import com.android.systemui.mediaprojection.appselector.data.RecentTask
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureRecentTaskRepository
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import com.android.systemui.testKosmosNew
import com.android.users.UserType
import com.android.wm.shell.shared.split.SplitBounds
import com.android.wm.shell.shared.split.SplitScreenConstants
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureRecentTaskInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    @Test
    fun recentTasks_emitsRecentTasks() {
        kosmos.runTest {
            // Arrange
            val interactor = screenCaptureRecentTaskInteractor
            val fakeSplitBounds =
                SplitBounds(
                    /* leftTopBounds= */ Rect(1, 1, 1, 1),
                    /* rightBottomBounds= */ Rect(2, 2, 2, 2),
                    /* leftTopTaskId= */ 4,
                    /* rightBottomTaskId= */ 5,
                    /* snapPosition= */ SplitScreenConstants.SNAP_TO_2_33_66,
                )
            val fakeTask = createRecentTask(taskId = 1, splitBounds = fakeSplitBounds)

            // Act
            val result by collectValues(interactor.recentTasks)
            fakeScreenCaptureRecentTaskRepository.setRecentTasks(fakeTask)

            // Assert
            assertThat(result).hasSize(1)
            assertThat(result[0]).containsExactly(ScreenCaptureRecentTask(task = fakeTask))
        }
    }

    @Test
    fun recentTasks_currentTaskIsProjected_retainsCurrentTask() {
        kosmos.runTest {
            // Arrange
            val interactor = screenCaptureRecentTaskInteractor
            val task1 = createRecentTask(taskId = 1, colorBackground = 0x99123456.toInt())
            val task2 = createRecentTask(taskId = 2, colorBackground = 0x99654321.toInt())

            fakeScreenCaptureRecentTaskRepository.setRecentTasks(task1, task2)

            val runningTaskInfo1 =
                android.app.ActivityManager.RunningTaskInfo().apply { taskId = 1 }
            kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    hostPackage = "testPackage",
                    hostDeviceName = null,
                    task = runningTaskInfo1,
                )

            // Act: Collect the standard (unfiltered) flow
            val result by collectValues(interactor.recentTasks)

            // Assert: Both tasks should be retained
            assertThat(result).hasSize(1)
            assertThat(result[0])
                .containsExactly(
                    ScreenCaptureRecentTask(task = task1),
                    ScreenCaptureRecentTask(task = task2),
                )
        }
    }

    @Test
    fun recentTasksExcludingProjected_currentTaskIsProjected_excludesCurrentTask() {
        kosmos.runTest {
            // Arrange
            val interactor = screenCaptureRecentTaskInteractor
            val task1 = createRecentTask(taskId = 1, colorBackground = 0x99123456.toInt())
            val task2 = createRecentTask(taskId = 2, colorBackground = 0x99654321.toInt())

            fakeScreenCaptureRecentTaskRepository.setRecentTasks(task1, task2)

            val runningTaskInfo1 =
                android.app.ActivityManager.RunningTaskInfo().apply { taskId = 1 }
            kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    hostPackage = "testPackage",
                    hostDeviceName = null,
                    task = runningTaskInfo1,
                )

            // Act: Collect the filtered flow used by the Pre-Share UI
            val result by collectValues(interactor.recentTasksExcludingProjected)

            // Assert: Only task2 should be present because task1 is currently projected
            assertThat(result).hasSize(1)
            assertThat(result[0]).containsExactly(ScreenCaptureRecentTask(task = task2))
        }
    }

    private fun createRecentTask(
        taskId: Int,
        colorBackground: Int = 0x99123456.toInt(),
        topActivityComponent: ComponentName = ComponentName("FakeTopPackage", "FakeTopClass"),
        baseIntentComponent: ComponentName = ComponentName("FakeBasePackage", "FakeBaseClass"),
        splitBounds: SplitBounds? = null,
    ): RecentTask =
        RecentTask(
            taskId = taskId,
            displayId = 2,
            userId = 3,
            topActivityComponent = topActivityComponent,
            baseIntentComponent = baseIntentComponent,
            baseIntent = null,
            colorBackground = colorBackground,
            isForegroundTask = true,
            userType = UserType.MAIN,
            splitBounds = splitBounds,
        )
}
