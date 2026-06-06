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

package com.android.wm.shell.splitscreen

import android.app.ActivityManager.RunningTaskInfo
import android.content.res.Configuration
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.kotlin.stub

@RunWith(AndroidJUnit4::class)
class RecursiveSplitLayoutTest {

    private lateinit var recursiveSplitLayout: RecursiveSplitLayout
    private lateinit var taskA: StageTaskListener
    private lateinit var taskB: StageTaskListener

    @Before
    fun setUp() {
        recursiveSplitLayout = RecursiveSplitLayout(getConfiguration())

        val taskInfoA = mock(RunningTaskInfo::class.java)
        taskInfoA.taskId = 1
        taskA = mock(StageTaskListener::class.java).stub {
            on { runningTaskInfo }.thenReturn(taskInfoA)
        }

        val taskInfoB = mock(RunningTaskInfo::class.java)
        taskInfoB.taskId = 2
        taskB = mock(StageTaskListener::class.java).stub {
            on { runningTaskInfo }.thenReturn(taskInfoB)
        }
    }

    @Test
    fun setLayout_updatesCurrentTree() {
        val leafA = LeafNode(taskA, 1.0f)
        recursiveSplitLayout.setLayout(leafA)
        // This is a white-box test, but it's a simple way to verify state.
        // A better test would mock the LayoutEngine and verify it's called with the correct tree.
        assertNotNull(recursiveSplitLayout.calculateLayout())
    }

    private fun getConfiguration(): Configuration {
        val configuration = Configuration()
        configuration.unset()
        configuration.orientation = Configuration.ORIENTATION_PORTRAIT
        configuration.windowConfiguration.rotation = 0
        configuration.windowConfiguration.setBounds(
            Rect(0, 0, 100, 100)
        )
        return configuration
    }
}
