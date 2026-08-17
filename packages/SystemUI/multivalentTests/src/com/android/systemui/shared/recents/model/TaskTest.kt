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

package com.android.systemui.shared.recents.model

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.launcher3.Flags.FLAG_SHOW_TASK_DESCRIPTION_ICON_IN_TASKBAR
import com.android.systemui.SysuiTestCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** Test class for [Task] and [Task.TaskKey]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class TaskTest : SysuiTestCase() {

    private lateinit var intent: Intent
    private lateinit var componentName: ComponentName
    private lateinit var icon1: Icon
    private lateinit var icon2: Icon
    private val label1 = "Test Label 1"
    private val label2 = "Test Label 2"

    @Before
    fun setUp() {
        intent = Intent()
        componentName = ComponentName("com.android.systemui", "TaskTestActivity")
        icon1 = Icon.createWithResource("com.android.systemui", 1)
        icon2 = Icon.createWithResource("com.android.systemui", 2)
    }

    @Test
    @DisableFlags(FLAG_SHOW_TASK_DESCRIPTION_ICON_IN_TASKBAR)
    fun testTaskKey_flagDisabled_descriptionIconAndLabelAreNull() {
        val taskKey1 =
            Task.TaskKey(
                1 /* id */,
                1 /* windowingMode */,
                intent,
                componentName,
                10 /* userId */,
                1000L /* lastActiveTime */,
                2000L /* lastFocusedTime */,
                icon1,
                label1,
            )

        assertNull(taskKey1.taskDescriptionIcon)
        assertNull(taskKey1.taskDescriptionLabel)

        val taskKey2 =
            Task.TaskKey(
                1 /* id */,
                1 /* windowingMode */,
                intent,
                componentName,
                10 /* userId */,
                1000L /* lastActiveTime */,
                2000L /* lastFocusedTime */,
                0 /* displayId */,
                componentName /* baseActivity */,
                1 /* numActivities */,
                false /* isTopActivityNoDisplay */,
                false /* isActivityStackTransparent */,
                1 /* topActivityType */,
                false /* isTopActivityTransparent */,
                icon2,
                label2,
            )

        assertNull(taskKey2.taskDescriptionIcon)
        assertNull(taskKey2.taskDescriptionLabel)
    }

    @Test
    @EnableFlags(FLAG_SHOW_TASK_DESCRIPTION_ICON_IN_TASKBAR)
    fun testTaskKey_flagEnabled_descriptionIconAndLabelAreRetained() {
        val taskKey1 =
            Task.TaskKey(
                1 /* id */,
                1 /* windowingMode */,
                intent,
                componentName,
                10 /* userId */,
                1000L /* lastActiveTime */,
                2000L /* lastFocusedTime */,
                icon1,
                label1,
            )

        assertEquals(icon1, taskKey1.taskDescriptionIcon)
        assertEquals(label1, taskKey1.taskDescriptionLabel)

        val taskKey2 =
            Task.TaskKey(
                1 /* id */,
                1 /* windowingMode */,
                intent,
                componentName,
                10 /* userId */,
                1000L /* lastActiveTime */,
                2000L /* lastFocusedTime */,
                0 /* displayId */,
                componentName /* baseActivity */,
                1 /* numActivities */,
                false /* isTopActivityNoDisplay */,
                false /* isActivityStackTransparent */,
                1 /* topActivityType */,
                false /* isTopActivityTransparent */,
                icon2,
                label2,
            )

        assertEquals(icon2, taskKey2.taskDescriptionIcon)
        assertEquals(label2, taskKey2.taskDescriptionLabel)
    }

    @Test
    @EnableFlags(FLAG_SHOW_TASK_DESCRIPTION_ICON_IN_TASKBAR)
    fun testTaskKey_equalsAndHashCodeConsiderDescriptionIconAndLabel() {
        val key1 = Task.TaskKey(1, 1, intent, componentName, 10, 1000L, 2000L, icon1, label1)
        val key2 = Task.TaskKey(1, 1, intent, componentName, 10, 1000L, 2000L, icon1, label1)
        val key3 = Task.TaskKey(1, 1, intent, componentName, 10, 1000L, 2000L, icon2, label2)

        assertEquals(key1, key2)
        assertEquals(key1.hashCode(), key2.hashCode())

        assertNotEquals(key1, key3)
        assertNotEquals(key1.hashCode(), key3.hashCode())
    }

    @Test
    @DisableFlags(FLAG_SHOW_TASK_DESCRIPTION_ICON_IN_TASKBAR)
    fun testTaskKey_flagDisabled_equalsAndHashCodeIgnoreDescriptionIconAndLabel() {
        val key1 = Task.TaskKey(1, 1, intent, componentName, 10, 1000L, 2000L, icon1, label1)
        val key2 = Task.TaskKey(1, 1, intent, componentName, 10, 1000L, 2000L, icon2, label2)

        assertEquals(key1, key2)
        assertEquals(key1.hashCode(), key2.hashCode())
    }

    @Test
    @DisableFlags(FLAG_SHOW_TASK_DESCRIPTION_ICON_IN_TASKBAR)
    fun testTaskKey_fromTaskInfo_flagDisabled_descriptionIconAndLabelAreNull() {
        val td =
            mock<ActivityManager.TaskDescription>().apply {
                whenever(rawIcon).thenReturn(icon1)
                whenever(label).thenReturn(label1)
            }
        val taskInfo = createRunningTaskInfo(td)

        val key = Task.TaskKey(taskInfo)

        assertNull(key.taskDescriptionIcon)
        assertNull(key.taskDescriptionLabel)
    }

    @Test
    @EnableFlags(FLAG_SHOW_TASK_DESCRIPTION_ICON_IN_TASKBAR)
    fun testTaskKey_fromTaskInfo_flagEnabled_descriptionIconAndLabelAreSet() {
        val td =
            mock<ActivityManager.TaskDescription>().apply {
                whenever(rawIcon).thenReturn(icon1)
                whenever(label).thenReturn(label1)
            }
        val taskInfo = createRunningTaskInfo(td)

        val key = Task.TaskKey(taskInfo)

        assertEquals(icon1, key.taskDescriptionIcon)
        assertEquals(label1, key.taskDescriptionLabel)
    }

    private fun createRunningTaskInfo(
        taskDescription: ActivityManager.TaskDescription
    ): ActivityManager.RunningTaskInfo {
        return ActivityManager.RunningTaskInfo().apply {
            this.taskId = 1
            this.userId = 10
            this.baseIntent = intent
            this.taskDescription = taskDescription
        }
    }
}
