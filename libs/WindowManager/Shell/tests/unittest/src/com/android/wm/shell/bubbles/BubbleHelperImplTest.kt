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

package com.android.wm.shell.bubbles

import android.app.ActivityManager
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TaskAppearedInfo
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.bubbles.BubbleRootTaskTest.Companion.prepareRootTaskForTest
import com.android.wm.shell.shared.bubbles.FakeBubbleFeatureConfig
import com.android.wm.shell.sysui.ShellInit
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

/**
 * Unit tests for [BubbleHelperImpl].
 *
 * Build/Install/Run: atest WMShellUnitTests:BubbleHelperImplTest
 */
@SmallTest
class BubbleHelperImplTest : ShellTestCase() {

    private val leash = mock<SurfaceControl>()
    private val shellInit = mock<ShellInit>()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    val bubbleData = mock<BubbleData>()
    private val bubblePositioner = mock<BubblePositioner>()
    private val bubbleFeatureConfig = FakeBubbleFeatureConfig()

    private lateinit var bubbleRootTask: BubbleRootTask
    private lateinit var bubbleHelperImpl: BubbleHelperImpl

    @Before
    fun setUp() {
        bubbleRootTask = BubbleRootTask(mContext, shellInit, taskOrganizer, bubbleFeatureConfig)
        bubbleHelperImpl = BubbleHelperImpl(bubbleRootTask, bubbleData, bubblePositioner)
    }

    @Test
    fun getAppBubbleRootTaskToken() {
        val token = MockToken.token()
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 123, bubbleRootToken = token)

        assertThat(bubbleHelperImpl.getAppBubbleRootTaskToken()).isEqualTo(token)
    }

    @Test
    fun getAppBubbleVisibilityBarrierToken() {
        val taskToken = MockToken.token()
        val bubbleTask =
            ActivityManager.RunningTaskInfo().apply {
                taskId = 123
                token = taskToken
            }
        taskOrganizer.stub {
            on { createTask(any(), any()) } doReturn TaskAppearedInfo(bubbleTask, leash)
        }
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 123)

        assertThat(bubbleHelperImpl.getAppBubbleVisibilityBarrierToken()).isEqualTo(taskToken)
    }

    @Test
    fun isAppBubbleRootTask() {
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 123)
        val taskInfo0 = ActivityManager.RunningTaskInfo().apply { taskId = 456 }
        val taskInfo1 = ActivityManager.RunningTaskInfo().apply { taskId = 123 }

        assertThat(bubbleHelperImpl.isAppBubbleRootTask(777)).isFalse()
        assertThat(bubbleHelperImpl.isAppBubbleRootTask(123)).isTrue()
        assertThat(bubbleHelperImpl.isAppBubbleRootTask(taskInfo0)).isFalse()
        assertThat(bubbleHelperImpl.isAppBubbleRootTask(taskInfo1)).isTrue()
        assertThat(bubbleHelperImpl.isAppBubbleRootTask(null)).isFalse()
    }

    @Test
    fun isAppBubble_parentTaskMatchesBubbleRootTask_returnsTrue() {
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 777)

        val taskInfo = ActivityManager.RunningTaskInfo().apply { parentTaskId = 777 }

        assertThat(bubbleHelperImpl.isAppBubbleTask(taskInfo)).isTrue()
    }

    @Test
    fun isAppBubble_parentTaskDoesNotMatchesBubbleRootTask_returnsFalse() {
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 123)

        val taskInfo = ActivityManager.RunningTaskInfo().apply { parentTaskId = 456 }

        assertThat(bubbleHelperImpl.isAppBubbleTask(taskInfo)).isFalse()
    }

    @Test
    fun isAppBubbleTask_nullInfo_returnsFalse() {
        // Verifies that a null task info is safely handled and returns false
        assertThat(bubbleHelperImpl.isAppBubbleTask(null)).isFalse()
    }

    @Test
    fun getEnterBubbleTask_filterForOpenTask() {
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 123)

        // Opening of non-Bubble
        val taskInfo0 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 456
            }
        val bubble0 =
            TransitionInfo.Change(taskInfo0.token, mock()).apply {
                taskInfo = taskInfo0
                mode = WindowManager.TRANSIT_OPEN
            }

        // Closing of Bubble
        val taskInfo1 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 123
            }
        val bubble1 =
            TransitionInfo.Change(taskInfo1.token, mock()).apply {
                taskInfo = taskInfo1
                mode = WindowManager.TRANSIT_CLOSE
            }

        // Opening of Bubble
        val taskInfo2 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 123
            }
        val bubble2 =
            TransitionInfo.Change(taskInfo2.token, mock()).apply {
                taskInfo = taskInfo2
                mode = WindowManager.TRANSIT_OPEN
            }

        val info =
            TransitionInfo(WindowManager.TRANSIT_OPEN, 0).apply {
                addChange(bubble0)
                addChange(bubble1)
                addChange(bubble2)
                addRoot(TransitionInfo.Root(0, mock(), 0, 0))
            }

        assertThat(bubbleHelperImpl.getEnterBubbleTask(info)).isEqualTo(bubble2)
    }

    @Test
    fun getEnterBubbleTask_filterForReparentToBubbleRootTask() {
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 123)

        // Changing of existing Bubble
        val taskInfo0 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 123
            }
        val bubble0 =
            TransitionInfo.Change(taskInfo0.token, mock()).apply {
                taskInfo = taskInfo0
                mode = WindowManager.TRANSIT_CHANGE
            }

        // Changing to reparent to Bubble
        val taskInfo1 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 123
            }
        val bubble1 =
            TransitionInfo.Change(taskInfo1.token, mock()).apply {
                taskInfo = taskInfo1
                lastParent = MockToken.token()
                mode = WindowManager.TRANSIT_CHANGE
            }

        val info =
            TransitionInfo(WindowManager.TRANSIT_CHANGE, 0).apply {
                addChange(bubble0)
                addChange(bubble1)
                addRoot(TransitionInfo.Root(0, mock(), 0, 0))
            }

        assertThat(bubbleHelperImpl.getEnterBubbleTask(info)).isEqualTo(bubble1)
    }

    @Test
    fun getClosingBubbleTask_filterForCloseTask() {
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 123)

        // Closing of non-Bubble
        val taskInfo0 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 456
            }
        val bubble0 =
            TransitionInfo.Change(taskInfo0.token, mock()).apply {
                taskInfo = taskInfo0
                mode = WindowManager.TRANSIT_CLOSE
            }

        // Opening of Bubble
        val taskInfo1 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 123
            }
        val bubble1 =
            TransitionInfo.Change(taskInfo1.token, mock()).apply {
                taskInfo = taskInfo1
                mode = WindowManager.TRANSIT_OPEN
            }

        // Closing of Bubble
        val taskInfo2 =
            ActivityManager.RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
                parentTaskId = 123
            }
        val bubble2 =
            TransitionInfo.Change(taskInfo2.token, mock()).apply {
                taskInfo = taskInfo2
                mode = WindowManager.TRANSIT_CLOSE
            }

        val info =
            TransitionInfo(WindowManager.TRANSIT_OPEN, 0).apply {
                addChange(bubble0)
                addChange(bubble1)
                addChange(bubble2)
                addRoot(TransitionInfo.Root(0, mock(), 0, 0))
            }

        assertThat(bubbleHelperImpl.getClosingBubbleTask(info)).isEqualTo(bubble2)
    }

    @Test
    fun isBubbleTask_appBubble() {
        bubbleRootTask.prepareRootTaskForTest(bubbleRootTaskId = 666)
        val taskInfo = ActivityManager.RunningTaskInfo().apply { parentTaskId = 666 }

        assertThat(bubbleHelperImpl.isBubbleTask(taskInfo)).isTrue()
    }

    @Test
    fun isBubbleTask_chatBubble() {
        bubbleData.stub { on { hasAnyBubbleWithTaskId(786) } doReturn true }
        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                parentTaskId = -1
                taskId = 786
            }

        assertThat(bubbleHelperImpl.isBubbleTask(taskInfo)).isTrue()
    }

    @Test
    fun isBubbleTask_notBubble() {
        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                parentTaskId = -1
                taskId = 786
            }

        assertThat(bubbleHelperImpl.isBubbleTask(taskInfo)).isFalse()
    }

    @Test
    fun isBubbleTask_nullInfo_returnsFalse() {
        // Verifies that a null task info is safely handled and returns false
        assertThat(bubbleHelperImpl.isBubbleTask(null)).isFalse()
    }

    @Test
    fun hasStableBubbleForTask_whenBubbleIsCollapsed_returnsTrue() {
        val taskId = 777
        val bubble = mock<Bubble>()
        bubbleData.stub { on { getBubbleInStackWithTaskId(taskId) } doReturn bubble }

        assertThat(bubbleHelperImpl.hasStableBubbleForTask(taskId)).isTrue()
    }

    @Test
    fun hasStableBubbleForTask_whenBubbleInTransition_returnsFalse() {
        val taskId = 777
        val bubble = mock<Bubble> { on { currentTransition } doReturn mock() }
        bubbleData.stub { on { getBubbleInStackWithTaskId(taskId) } doReturn bubble }

        assertThat(bubbleHelperImpl.hasStableBubbleForTask(taskId)).isFalse()
    }

    @Test
    fun hasStableBubbleForTask_noBubble_returnsFalse() {
        assertThat(bubbleHelperImpl.hasStableBubbleForTask(777)).isFalse()
    }

    @Test
    fun getBubbleCornerRadius_whenBubbleExists_returnsRadius() {
        val taskId = 777
        val bubble = mock<Bubble>()
        bubbleData.stub { on { getBubbleInStackWithTaskId(taskId) } doReturn bubble }
        bubblePositioner.stub { on { cornerRadius } doReturn 16f }

        assertThat(bubbleHelperImpl.getBubbleCornerRadius(taskId)).isEqualTo(16f)
    }

    @Test
    fun getBubbleCornerRadius_noBubble() {
        assertThat(bubbleHelperImpl.getBubbleCornerRadius(777)).isEqualTo(-1f)
    }
}
