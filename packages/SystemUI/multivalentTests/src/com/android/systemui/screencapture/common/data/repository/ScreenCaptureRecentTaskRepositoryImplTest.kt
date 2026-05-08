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

package com.android.systemui.screencapture.common.data.repository

import android.annotation.SuppressLint
import android.app.ActivityManager.RunningTaskInfo
import android.app.TaskStackListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.currentValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.mediaprojection.appselector.data.RecentTask
import com.android.systemui.mediaprojection.appselector.data.RecentTaskListProvider
import com.android.systemui.shared.system.taskStackChangeListeners
import com.android.systemui.testKosmosNew
import com.android.users.UserType
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SuppressLint("VisibleForTests")
@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureRecentTaskRepositoryImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val fakeRecentTask1 =
        RecentTask(
            taskId = 1,
            displayId = 1,
            userId = 1,
            topActivityComponent = null,
            baseIntentComponent = null,
            baseIntent = null,
            colorBackground = null,
            isForegroundTask = true,
            userType = UserType.MAIN,
            splitBounds = null,
        )

    private val fakeRecentTask2 =
        RecentTask(
            taskId = 2,
            displayId = 2,
            userId = 2,
            topActivityComponent = null,
            baseIntentComponent = null,
            baseIntent = null,
            colorBackground = null,
            isForegroundTask = false,
            userType = UserType.MAIN,
            splitBounds = null,
        )

    private val fakeRecentTaskListProvider = FakeRecentTaskListProvider()

    @Test
    fun recentTasks_emitsCurrentValue() =
        kosmos.runTest {
            // Arrange
            fakeRecentTaskListProvider.fakeRecentTasks = listOf(fakeRecentTask1)
            val repository = createRepository()

            // Act
            val result = currentValue(repository.recentTasks)

            // Assert
            assertThat(result).containsExactly(fakeRecentTask1)
        }

    @Test
    fun recentTasks_whenTaskStackChanges_Updates() = verifyUpdateTriggeredBy {
        it.onTaskStackChanged()
    }

    @Test
    fun recentTasks_whenTaskCreated_Updates() = verifyUpdateTriggeredBy {
        it.onTaskCreated(123, null)
    }

    @Test
    fun recentTasks_whenTaskRemoved_Updates() =
        kosmos.runTest {
            // Arrange
            fakeRecentTaskListProvider.fakeRecentTasks = listOf(fakeRecentTask1, fakeRecentTask2)
            val repository = createRepository()
            val recentTasks by collectLastValue(repository.recentTasks)
            assertThat(recentTasks).containsExactly(fakeRecentTask1, fakeRecentTask2)

            // Act
            fakeRecentTaskListProvider.fakeRecentTasks = listOf(fakeRecentTask1)
            kosmos.taskStackChangeListeners.listenerImpl.onTaskRemoved(123)

            // Assert
            assertThat(recentTasks).containsExactly(fakeRecentTask1)
        }

    @Test
    fun recentTasks_whenTaskMovedToFront_Updates() = verifyUpdateTriggeredBy {
        val taskInfo = RunningTaskInfo().apply { taskId = 123 }
        it.onTaskMovedToFront(taskInfo)
    }

    @Test
    fun recentTasks_whenRecentTaskListUpdated_Updates() = verifyUpdateTriggeredBy {
        it.onRecentTaskListUpdated()
    }

    private fun verifyUpdateTriggeredBy(action: (TaskStackListener) -> Unit) =
        kosmos.runTest {
            // Arrange
            fakeRecentTaskListProvider.fakeRecentTasks = listOf(fakeRecentTask1)
            val repository = createRepository()
            val recentTasks by collectLastValue(repository.recentTasks)
            assertThat(recentTasks).containsExactly(fakeRecentTask1)

            // Act
            fakeRecentTaskListProvider.fakeRecentTasks = listOf(fakeRecentTask1, fakeRecentTask2)
            action(kosmos.taskStackChangeListeners.listenerImpl)

            // Assert
            assertThat(recentTasks).containsExactly(fakeRecentTask1, fakeRecentTask2).inOrder()
        }

    private fun createRepository() =
        ScreenCaptureRecentTaskRepositoryImpl(
            scope = kosmos.backgroundScope,
            bgContext = kosmos.testDispatcher,
            recentTaskListProvider = fakeRecentTaskListProvider,
            taskStackChangeListeners = kosmos.taskStackChangeListeners,
        )

    private class FakeRecentTaskListProvider : RecentTaskListProvider {

        var fakeRecentTasks = emptyList<RecentTask>()
        var loadRecentTasksCallCount = 0

        override suspend fun loadRecentTasks(): List<RecentTask> {
            loadRecentTasksCallCount++
            return fakeRecentTasks
        }
    }
}
