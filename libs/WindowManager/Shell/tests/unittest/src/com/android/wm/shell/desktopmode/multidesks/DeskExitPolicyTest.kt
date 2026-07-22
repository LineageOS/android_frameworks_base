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

package com.android.wm.shell.desktopmode.multidesks

import android.os.UserManager
import android.platform.test.annotations.EnableFlags
import android.view.Display.DEFAULT_DISPLAY
import android.window.DisplayAreaInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepositoryInitializer
import com.android.wm.shell.desktopmode.data.persistence.DesktopPersistentRepository
import com.android.wm.shell.desktopmode.desktopfirst.DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
import com.android.wm.shell.desktopmode.desktopfirst.TOUCH_FIRST_DISPLAY_WINDOWING_MODE
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestScope
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Tests for [DeskExitPolicy].
 *
 * Usage: atest WMShellUnitTests:DeskExitPolicyTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class DeskExitPolicyTest : ShellTestCase() {
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer = mock()
    private val shellController: ShellController = mock()
    private val persistentRepository: DesktopPersistentRepository = mock()
    private val repositoryInitializer: DesktopRepositoryInitializer = mock()
    private val userManager: UserManager = mock()
    private val shellExecutor = TestShellExecutor()
    private val shellInit = ShellInit(shellExecutor)
    private val testScope = TestScope()
    private val desktopState = FakeDesktopState()
    private val desktopConfig = FakeDesktopConfig()

    private lateinit var userRepositories: DesktopUserRepositories
    private lateinit var policy: DeskExitPolicy

    companion object {
        private const val USER_ID = 10
        private const val TRIGGER_TASK_ID = 1
        private const val DESK_ID = 5
        private const val SECONDARY_DISPLAY = 2
    }

    @Before
    fun setUp() {
        userRepositories =
            DesktopUserRepositories(
                shellInit,
                shellController,
                persistentRepository,
                repositoryInitializer,
                testScope.backgroundScope,
                testScope.backgroundScope,
                userManager,
                desktopState,
                desktopConfig,
            )
        policy = DeskExitPolicy(desktopState, rootTaskDisplayAreaOrganizer, userRepositories)
    }

    @Test
    fun getAction_lastTask_nullDeskId_desktopFirst_returnsDeactivate() {
        setUpDesktopFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = null, // Should still find the task in the desk since it is the active one.
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE)
    }

    @Test
    fun getAction_lastTask_defaultDisplay_touchFirst_returnsDeactivateAndRemove() {
        setUpTouchFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE_AND_REMOVE)
    }

    @Test
    fun getAction_lastTask_defaultDisplay_desktopFirst_returnsDeactivate() {
        setUpDesktopFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE)
    }

    @Test
    fun getAction_lastTask_secondaryDisplay_desktopFirst_returnsKeepActive() {
        setUpDesktopFirstDisplay(SECONDARY_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = SECONDARY_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = 5,
                displayId = SECONDARY_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.KEEP_ACTIVE_AND_EMPTY)
    }

    @Test
    fun getAction_notLastTask_defaultDisplay_touchFirst_returnsKeepActive() {
        setUpTouchFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithMultipleTasks(
            taskId1 = 101,
            taskId2 = 102,
            deskId = 5,
            displayId = DEFAULT_DISPLAY,
        )

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.KEEP_ACTIVE_AND_EMPTY)
    }

    @Test
    fun getAction_notLastTask_defaultDisplay_desktopFirst_returnsKeepActive() {
        setUpDesktopFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithMultipleTasks(
            taskId1 = 101,
            taskId2 = 102,
            deskId = 5,
            displayId = DEFAULT_DISPLAY,
        )

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.KEEP_ACTIVE_AND_EMPTY)
    }

    @Test
    fun getAction_notLastTask_secondaryDisplay_desktopFirst_returnsKeepActive() {
        setUpDesktopFirstDisplay(SECONDARY_DISPLAY)
        setUpDeskWithMultipleTasks(
            taskId1 = 101,
            taskId2 = 102,
            deskId = 5,
            displayId = SECONDARY_DISPLAY,
        )

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = 5,
                displayId = SECONDARY_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.KEEP_ACTIVE_AND_EMPTY)
    }

    @Test
    fun getAction_forceRemoveDesk_defaultDisplay_touchFirst_returnsDeactivateAndRemove() {
        setUpTouchFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceRemoveDesk = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE_AND_REMOVE)
    }

    @Test
    fun getAction_forceRemoveDesk_defaultDisplay_desktopFirst_returnsDeactivateAndRemove() {
        setUpDesktopFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceRemoveDesk = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE_AND_REMOVE)
    }

    @Test
    fun getAction_forceRemoveDesk_secondaryDisplay_desktopFirst_returnsDeactivateAndRemove() {
        setUpDesktopFirstDisplay(SECONDARY_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = SECONDARY_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = SECONDARY_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceRemoveDesk = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE_AND_REMOVE)
    }

    @Test
    fun getAction_forceExitDesktop_isLastTask_defaultDisplay_touchFirst_returnsDeactivateAndRemove() {
        setUpTouchFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceExitDesktop = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE_AND_REMOVE)
    }

    @Test
    fun getAction_forceExitDesktop_isLastTask_defaultDisplay_desktopFirst_returnsDeactivate() {
        setUpDesktopFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceExitDesktop = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE)
    }

    @Test
    fun getAction_forceExitDesktop_isLastTask_secondaryDisplay_desktopFirst_returnsDeactivate() {
        setUpDesktopFirstDisplay(SECONDARY_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = SECONDARY_DISPLAY)

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = SECONDARY_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceExitDesktop = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE)
    }

    @Test
    fun getAction_forceExitDesktop_notLastTask_defaultDisplay_touchFirst_returnsDeactivate() {
        setUpTouchFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithMultipleTasks(
            taskId1 = 101,
            taskId2 = 102,
            deskId = 5,
            displayId = DEFAULT_DISPLAY,
        )

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceExitDesktop = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE)
    }

    @Test
    fun getAction_forceExitDesktop_notLastTask_defaultDisplay_desktopFirst_returnsDeactivate() {
        setUpDesktopFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithMultipleTasks(
            taskId1 = 101,
            taskId2 = 102,
            deskId = 5,
            displayId = DEFAULT_DISPLAY,
        )

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceExitDesktop = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE)
    }

    @Test
    fun getAction_forceExitDesktop_notLastTask_secondaryDisplay_desktopFirst_returnsDeactivate() {
        setUpDesktopFirstDisplay(SECONDARY_DISPLAY)
        setUpDeskWithMultipleTasks(
            taskId1 = 101,
            taskId2 = 102,
            deskId = 5,
            displayId = SECONDARY_DISPLAY,
        )

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = SECONDARY_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
                forceExitDesktop = true,
            )

        assertThat(action).isEqualTo(DeskExitAction.DEACTIVATE)
    }

    @Test
    @EnableFlags(Flags.FLAG_KEEP_EMPTY_DESK_ACTIVE_IN_DESKTOP_FIRST_SHOWING_HOME)
    fun getAction_lastTask_desktopFirst_showingHome_returnsKeepActiveAndEmpty() {
        setUpDesktopFirstDisplay(DEFAULT_DISPLAY)
        setUpDeskWithOnlyTask(taskId = 101, deskId = 5, displayId = DEFAULT_DISPLAY)
        desktopState.shouldShowHomeBehindDesktop = true

        val action =
            policy.getDeskExitAction(
                triggerTaskId = 101,
                deskId = DESK_ID,
                displayId = DEFAULT_DISPLAY,
                userId = USER_ID,
                triggerSite = "Test",
            )

        assertThat(action).isEqualTo(DeskExitAction.KEEP_ACTIVE_AND_EMPTY)
    }

    private fun setUpTouchFirstDisplay(displayId: Int) {
        val tdaInfo = DisplayAreaInfo(MockToken().token(), displayId, 0)
        tdaInfo.configuration.windowConfiguration.windowingMode = TOUCH_FIRST_DISPLAY_WINDOWING_MODE
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)).thenReturn(tdaInfo)
    }

    private fun setUpDesktopFirstDisplay(displayId: Int) {
        val tdaInfo = DisplayAreaInfo(MockToken().token(), displayId, 0)
        tdaInfo.configuration.windowConfiguration.windowingMode =
            DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
        val token = MockToken().token()
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)).thenReturn(tdaInfo)
    }

    private fun setUpDeskWithOnlyTask(taskId: Int, deskId: Int, displayId: Int) {
        val repository = userRepositories.getProfile(USER_ID)
        repository.addDesk(displayId, deskId)
        repository.setActiveDesk(displayId, deskId)
        repository.addTaskToDesk(
            displayId = displayId,
            deskId = deskId,
            taskId = taskId,
            isVisible = true,
            taskBounds = null,
        )
    }

    private fun setUpDeskWithMultipleTasks(
        taskId1: Int,
        taskId2: Int,
        deskId: Int,
        displayId: Int,
    ) {
        val repository = userRepositories.getProfile(USER_ID)
        repository.addDesk(displayId, deskId)
        repository.setActiveDesk(displayId, deskId)
        repository.addTaskToDesk(
            displayId = displayId,
            deskId = deskId,
            taskId = taskId1,
            isVisible = true,
            taskBounds = null,
        )
        repository.addTaskToDesk(
            displayId = displayId,
            deskId = deskId,
            taskId = taskId2,
            isVisible = true,
            taskBounds = null,
        )
    }
}
