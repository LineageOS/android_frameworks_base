/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.wm.shell.desktopmode

import android.app.ActivityManager.RunningTaskInfo
import android.app.KeyguardManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.IBinder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.DisplayAreaInfo
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.server.display.feature.flags.Flags as DisplayFlags
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.RootTaskDisplayAreaOrganizer.RootTaskDisplayAreaListener
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayController.OnDisplaysChangedListener
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.EnterReason
import com.android.wm.shell.desktopmode.data.DesktopDisplay
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.data.DesktopRepositoryInitializer
import com.android.wm.shell.desktopmode.data.DesktopRepositoryInitializer.DeskRootHelper
import com.android.wm.shell.desktopmode.desktopfirst.DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
import com.android.wm.shell.desktopmode.desktopfirst.DesktopDisplayModeController
import com.android.wm.shell.desktopmode.desktopfirst.TOUCH_FIRST_DISPLAY_WINDOWING_MODE
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.desktopmode.multidesks.DesksTransitionObserver
import com.android.wm.shell.fullscreen.FullscreenReconnectHandler
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.Transitions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.whenever

/**
 * Test class for [DesktopDisplayEventHandler]
 *
 * Usage: atest WMShellUnitTests:DesktopDisplayEventHandlerTest
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopDisplayEventHandlerTest : ShellTestCase() {
    @Mock lateinit var testExecutor: ShellExecutor
    @Mock lateinit var displayController: DisplayController
    @Mock private lateinit var mockShellController: ShellController
    @Mock private lateinit var mockRootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer
    @Mock private lateinit var mockDesksOrganizer: DesksOrganizer
    @Mock private lateinit var mockDesksController: DesksController
    @Mock private lateinit var mockDesktopUserRepositories: DesktopUserRepositories
    @Mock private lateinit var mockDesktopRepository: DesktopRepository
    @Mock private lateinit var mockDesktopTasksController: DesktopTasksController
    @Mock private lateinit var mockDesktopDisplayModeController: DesktopDisplayModeController
    @Mock private lateinit var mockDesksTransitionObserver: DesksTransitionObserver
    @Mock private lateinit var mockDisconnectTransitionHandler: DisplayDisconnectTransitionHandler
    @Mock private lateinit var mockFullscreenReconnectHandler: FullscreenReconnectHandler

    @Mock private lateinit var transitions: Transitions
    @Mock private lateinit var keyguardManager: KeyguardManager
    private val desktopRepositoryInitializer = FakeDesktopRepositoryInitializer()
    private val testScope = TestScope()
    private val desktopState = FakeDesktopState()

    private lateinit var shellInit: ShellInit
    private lateinit var handler: DesktopDisplayEventHandler

    private val onDisplaysChangedListenerCaptor = argumentCaptor<OnDisplaysChangedListener>()
    private val onRootTdaListenerCaptor = argumentCaptor<RootTaskDisplayAreaListener>()
    private val externalDisplayId = 100

    @Before
    fun setUp() {
        shellInit = spy(ShellInit(testExecutor))
        whenever(mockDesktopUserRepositories.current).thenReturn(mockDesktopRepository)
        whenever(mockDesktopUserRepositories.getProfile(anyInt())).thenReturn(mockDesktopRepository)
        whenever(mockDesktopRepository.userId).thenReturn(PRIMARY_USER_ID)
        whenever(mockDesksController.canCreateDeskInDisplay(any(), any(), any())).thenReturn(true)
        handler =
            DesktopDisplayEventHandler(
                shellInit,
                testScope.backgroundScope,
                mockShellController,
                displayController,
                mockRootTaskDisplayAreaOrganizer,
                mockDesksOrganizer,
                mockDesksController,
                desktopRepositoryInitializer,
                mockDesktopUserRepositories,
                mockDesktopTasksController,
                mockDesktopDisplayModeController,
                mockDesksTransitionObserver,
                desktopState,
                transitions,
                keyguardManager,
                mockDisconnectTransitionHandler,
                mockFullscreenReconnectHandler,
            )
        shellInit.init()
        verify(displayController)
            .addDisplayWindowListener(onDisplaysChangedListenerCaptor.capture())
        val mockDisplay = mock<Display>()
        whenever(mockDisplay.displayId).thenReturn(externalDisplayId)
        whenever(mockDisplay.uniqueId).thenReturn(UNIQUE_DISPLAY_ID)
        whenever(mockDisplay.canHostTasks()).thenReturn(true)
        whenever(displayController.getDisplay(externalDisplayId)).thenReturn(mockDisplay)
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun testDisplayAdded_registersTdaListener() = testScope.runTest {
        onDisplaysChangedListenerCaptor.lastValue.onDisplayAdded(SECOND_DISPLAY)

        verify(mockRootTaskDisplayAreaOrganizer).registerListener(eq(SECOND_DISPLAY), any())
    }

    @Test
    fun testDisplayRemoved_unregistersTdaListener() = testScope.runTest {
        onDisplaysChangedListenerCaptor.lastValue.onDisplayRemoved(SECOND_DISPLAY)

        verify(mockRootTaskDisplayAreaOrganizer).unregisterListener(eq(SECOND_DISPLAY), any())
    }

    @Test
    fun testDisplayAreaAppeared_desktopRepositoryInitialized_desktopFirst_createsDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)

            addDisplay(SECOND_DISPLAY, withTda = true)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            runCurrent()

            verify(mockDesktopTasksController)
                .createDesk(eq(SECOND_DISPLAY), eq(PRIMARY_USER_ID), any(), any(), any(), any())
        }

    @Test
    fun testDisplayAreaAppeared_desktopRepositoryInitialized_touchFirst_warmsUpDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(DEFAULT_DISPLAY, desktopFirst = false)

            addDisplay(DEFAULT_DISPLAY, withTda = true)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            runCurrent()

            verify(mockDesksOrganizer)
                .warmUpDefaultDesk(DEFAULT_DISPLAY, mockDesktopRepository.userId)
        }

    @Test
    fun onTransitionReady_emptyChanges_doesNothing() {
        val info = TransitionInfo(TRANSIT_CHANGE, 0)

        handler.onTransitionReady(mock(), info, mock(), mock())

        verify(mockDesktopTasksController, never())
            .onDisplayLayoutChanging(any(), anyOrNull(), anyOrNull())
        verify(transitions, never()).unregisterObserver(any())
    }

    @Test
    fun onTransitionReady_displayIdNotInConfig_doesNothing() {
        val info = TransitionInfo(TRANSIT_CHANGE, 0)
        val mockChange: TransitionInfo.Change = mock()
        info.changes.add(mockChange)
        whenever(mockChange.endDisplayId).thenReturn(externalDisplayId)

        handler.onTransitionReady(mock(), info, mock(), mock())

        verify(mockDesktopTasksController, never())
            .onDisplayLayoutChanging(any(), anyOrNull(), anyOrNull())
        verify(transitions, never()).unregisterObserver(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MULTIPLE_DESKTOPS_DEFAULT_ACTIVATION_IN_DESKTOP_FIRST_DISPLAYS)
    fun testDisplayAreaAppeared_desktopRepositoryInitialized_desktopFirst_createsAndActivatesDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(displayId = SECOND_DISPLAY, desktopFirst = true)

            addDisplay(SECOND_DISPLAY, withTda = true)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            runCurrent()

            verify(mockDesktopTasksController)
                .createDesk(
                    displayId = eq(SECOND_DISPLAY),
                    userId = eq(PRIMARY_USER_ID),
                    enforceDeskLimit = eq(false),
                    activateDesk = eq(true),
                    enterReason = any(),
                    onResult = any(),
                )
        }

    @Test
    fun testDisplayAreaAppeared_desktopRepositoryNotInitialized_doesNotCreateDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(DEFAULT_DISPLAY, supportsDesktop = true)

            addDisplay(DEFAULT_DISPLAY, withTda = true)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .createDesk(eq(DEFAULT_DISPLAY), any(), any(), any(), any(), any())
        }

    @Test
    fun testDisplayAreaAppeared_desktopRepositoryInitializedTwice_desktopFirst_createsDeskOnce() =
        testScope.runTest {
            setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)

            addDisplay(SECOND_DISPLAY, withTda = true)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            runCurrent()

            verify(mockDesktopTasksController, times(1))
                .createDesk(eq(SECOND_DISPLAY), eq(PRIMARY_USER_ID), any(), any(), any(), any())
        }

    @Test
    fun testDisplayAreaAppeared_desktopRepositoryInitializedTwice_touchFirst_warmsUpDeskOnce() =
        testScope.runTest {
            setUpDisplayDesktopSupport(DEFAULT_DISPLAY, desktopFirst = false)

            addDisplay(DEFAULT_DISPLAY, withTda = true)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            runCurrent()

            verify(mockDesksOrganizer, times(1))
                .warmUpDefaultDesk(DEFAULT_DISPLAY, mockDesktopRepository.userId)
        }

    @Test
    fun testDisplayAreaAppeared_desktopRepositoryInitialized_deskExists_doesNotCreateDeskOrWarmsUp() =
        testScope.runTest {
            setUpDisplayDesktopSupport(DEFAULT_DISPLAY)
            whenever(mockDesktopRepository.getNumberOfDesks(DEFAULT_DISPLAY)).thenReturn(1)

            addDisplay(DEFAULT_DISPLAY, withTda = true)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .createDesk(eq(DEFAULT_DISPLAY), any(), any(), any(), any(), any())
            verify(mockDesksOrganizer, never())
                .warmUpDefaultDesk(DEFAULT_DISPLAY, mockDesktopRepository.userId)
        }

    @Test
    fun testDisplayAreaAppeared_desktopRepositoryInitialized_deskCreationInProgress_doesNotCreateDeskOrWarmsUp() =
        testScope.runTest {
            setUpDisplayDesktopSupport(DEFAULT_DISPLAY)
            whenever(mockDesktopRepository.getNumberOfDesks(DEFAULT_DISPLAY)).thenReturn(0)
            whenever(
                    mockDesksOrganizer.isDeskCreationInProgress(
                        DEFAULT_DISPLAY,
                        mockDesktopRepository.userId,
                    )
                )
                .thenReturn(true)

            addDisplay(DEFAULT_DISPLAY, withTda = true)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .createDesk(eq(DEFAULT_DISPLAY), any(), any(), any(), any(), any())
            verify(mockDesksOrganizer, never())
                .warmUpDefaultDesk(DEFAULT_DISPLAY, mockDesktopRepository.userId)
        }

    @Test
    fun testDisplayAreaAppeared_desktopNotSupported_doesNotCreateDeskOrWarmsUp() =
        testScope.runTest {
            setUpDisplayDesktopSupport(DEFAULT_DISPLAY, supportsDesktop = false)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)

            addDisplay(DEFAULT_DISPLAY, withTda = true)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .createDesk(eq(DEFAULT_DISPLAY), any(), any(), any(), any(), any())
            verify(mockDesksOrganizer, never())
                .warmUpDefaultDesk(DEFAULT_DISPLAY, mockDesktopRepository.userId)
        }

    @Test
    fun testDeskRemoved_noDesksRemain_desktopFirst_createsDesk() = testScope.runTest {
        setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)
        whenever(mockDesktopRepository.getNumberOfDesks(SECOND_DISPLAY)).thenReturn(0)
        desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)

        handler.onDeskRemoved(
            lastDisplayId = SECOND_DISPLAY,
            deskId = 1,
            userId = PRIMARY_USER_ID,
            onlyDeskInDisplay = true,
        )
        runCurrent()

        verify(mockDesktopTasksController)
            .createDesk(
                eq(SECOND_DISPLAY),
                eq(PRIMARY_USER_ID),
                enforceDeskLimit = eq(false),
                activateDesk = any(),
                enterReason = any(),
                onResult = any(),
            )
    }

    @Test
    fun testDeskRemoved_hasRemainingDesksInDisplay_desktopFirst_doesNotCreateDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)
            whenever(mockDesktopRepository.getNumberOfDesks(SECOND_DISPLAY)).thenReturn(2)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)

            handler.onDeskRemoved(
                lastDisplayId = SECOND_DISPLAY,
                deskId = 1,
                userId = PRIMARY_USER_ID,
                onlyDeskInDisplay = false,
            )
            runCurrent()

            verify(mockDesktopTasksController, never())
                .createDesk(
                    eq(SECOND_DISPLAY),
                    eq(PRIMARY_USER_ID),
                    enforceDeskLimit = eq(false),
                    activateDesk = any(),
                    enterReason = any(),
                    onResult = any(),
                )
        }

    @Test
    fun testDeskRemoved_noDesksRemain_touchFirst_warmsUpDesk() = testScope.runTest {
        setUpDisplayDesktopSupport(DEFAULT_DISPLAY, desktopFirst = false)
        whenever(mockDesktopRepository.getNumberOfDesks(DEFAULT_DISPLAY)).thenReturn(0)
        desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)

        handler.onDeskRemoved(
            lastDisplayId = DEFAULT_DISPLAY,
            deskId = 1,
            userId = PRIMARY_USER_ID,
            onlyDeskInDisplay = true,
        )
        runCurrent()

        verify(mockDesksOrganizer).warmUpDefaultDesk(DEFAULT_DISPLAY, PRIMARY_USER_ID)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MULTIPLE_DESKTOPS_DEFAULT_ACTIVATION_IN_DESKTOP_FIRST_DISPLAYS)
    fun testDeskRemoved_noDesksRemain_desktopFirstDisplay_createsAndActivatesDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)
            whenever(mockDesktopRepository.getNumberOfDesks(SECOND_DISPLAY)).thenReturn(0)
            desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)

            handler.onDeskRemoved(
                lastDisplayId = SECOND_DISPLAY,
                deskId = 1,
                userId = PRIMARY_USER_ID,
                onlyDeskInDisplay = true,
            )
            runCurrent()

            verify(mockDesktopTasksController)
                .createDesk(
                    displayId = eq(SECOND_DISPLAY),
                    userId = eq(PRIMARY_USER_ID),
                    enforceDeskLimit = eq(false),
                    activateDesk = eq(true),
                    enterReason = any(),
                    onResult = any(),
                )
        }

    @Test
    fun testDeskRemoved_desksRemain_doesNotCreateDeskOrWarmsUpDesk() = testScope.runTest {
        setUpDisplayDesktopSupport(DEFAULT_DISPLAY, desktopFirst = false)
        whenever(mockDesktopRepository.getNumberOfDesks(DEFAULT_DISPLAY)).thenReturn(1)
        desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)

        handler.onDeskRemoved(
            lastDisplayId = DEFAULT_DISPLAY,
            deskId = 1,
            userId = PRIMARY_USER_ID,
            onlyDeskInDisplay = true,
        )
        runCurrent()

        verify(mockDesktopTasksController, never())
            .createDesk(eq(DEFAULT_DISPLAY), any(), any(), any(), any(), any())
        verify(mockDesksOrganizer, never()).warmUpDefaultDesk(DEFAULT_DISPLAY, PRIMARY_USER_ID)
    }

    @Test
    fun testUserChanged_createsOrWarmsUpDeskWhenNeeded() = testScope.runTest {
        val userId = 11
        setUpDisplayDesktopSupport(DEFAULT_DISPLAY, supportsDesktop = false)
        setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)
        setUpDisplayDesktopSupport(3, desktopFirst = true)
        setUpDisplayDesktopSupport(4, desktopFirst = true)
        val userChangeListenerCaptor = argumentCaptor<UserChangeListener>()
        verify(mockShellController).addUserChangeListener(userChangeListenerCaptor.capture())
        val mockRepository = mock<DesktopRepository>()
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        whenever(mockRepository.userId).thenReturn(userId)
        whenever(mockDesktopUserRepositories.getProfile(userId)).thenReturn(mockRepository)
        whenever(mockRepository.removePreservedDisplay(anyString())).thenReturn(null)
        whenever(mockRepository.getNumberOfDesks(displayId = DEFAULT_DISPLAY)).thenReturn(0)
        whenever(mockRepository.getNumberOfDesks(displayId = SECOND_DISPLAY)).thenReturn(0)
        whenever(mockRepository.getNumberOfDesks(displayId = 3)).thenReturn(0)
        whenever(mockRepository.getNumberOfDesks(displayId = 4)).thenReturn(1)
        whenever(mockRootTaskDisplayAreaOrganizer.displayIds)
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, SECOND_DISPLAY, 3, 4))
        desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
        addDisplay(displayId = DEFAULT_DISPLAY, withTda = false)
        addDisplay(displayId = SECOND_DISPLAY, withTda = false)
        addDisplay(displayId = 3, withTda = false)
        addDisplay(displayId = 4, withTda = false)
        runCurrent()

        clearInvocations(mockDesktopTasksController)
        userChangeListenerCaptor.lastValue.onUserChanged(userId, context)
        runCurrent()

        verify(mockDesktopTasksController)
            .createDesk(
                displayId = eq(2),
                userId = eq(userId),
                enforceDeskLimit = eq(false),
                activateDesk = any(),
                enterReason = any(),
                onResult = any(),
            )
        verify(mockDesktopTasksController)
            .createDesk(
                displayId = eq(3),
                userId = eq(userId),
                enforceDeskLimit = eq(false),
                activateDesk = any(),
                enterReason = any(),
                onResult = any(),
            )
        verify(mockDesktopTasksController, never())
            .createDesk(
                displayId = eq(4),
                userId = any(),
                enforceDeskLimit = any(),
                activateDesk = any(),
                enterReason = any(),
                onResult = any(),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testUserChanged_startsReconnectEventWhenNeeded() = testScope.runTest {
        val userId = 11
        val userChangeListenerCaptor = argumentCaptor<UserChangeListener>()
        verify(mockShellController).addUserChangeListener(userChangeListenerCaptor.capture())
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        val mockDisplay = mock<Display>()
        whenever(mockDisplay.canHostTasks()).thenReturn(true)
        val mockPreservedDisplay = mock<DesktopDisplay>()
        val mockRepository = mock<DesktopRepository>()
        whenever(displayController.getDisplay(SECOND_DISPLAY)).thenReturn(mockDisplay)
        whenever(mockDisplay.uniqueId).thenReturn(UNIQUE_DISPLAY_ID)
        whenever(mockRepository.removePreservedDisplay(UNIQUE_DISPLAY_ID))
            .thenReturn(mockPreservedDisplay)
        val preservedFocusedTaskIds = listOf(1)
        whenever(mockRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(preservedFocusedTaskIds)
        whenever(mockDesktopTasksController.getExcludedFromProjectedRestoreTasks(any(), any()))
            .thenReturn(emptyList())
        addDisplay(displayId = DEFAULT_DISPLAY, withTda = false)
        addDisplay(displayId = SECOND_DISPLAY, withTda = false)
        whenever(mockRepository.userId).thenReturn(userId)
        whenever(mockDesktopUserRepositories.getProfile(userId)).thenReturn(mockRepository)
        whenever(mockRootTaskDisplayAreaOrganizer.displayIds)
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, SECOND_DISPLAY))
        desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
        runCurrent()

        clearInvocations(mockDesktopTasksController)
        userChangeListenerCaptor.lastValue.onUserChanged(userId, context)
        runCurrent()

        verify(mockDesktopTasksController)
            .restoreDisplay(eq(SECOND_DISPLAY), eq(mockPreservedDisplay), eq(userId))
    }

    @Test
    fun testConnectDefaultDisplay() {
        onDisplaysChangedListenerCaptor.lastValue.onDisplayAdded(DEFAULT_DISPLAY)
        verify(mockDesktopDisplayModeController, never())
            .updateExternalDisplayWindowingMode(any(), anyOrNull())
        verify(mockDesktopDisplayModeController).updateDefaultDisplayWindowingMode()
    }

    @Test
    fun testConnectExternalDisplay() {
        onDisplaysChangedListenerCaptor.lastValue.onDisplayAdded(externalDisplayId)
        verify(mockDesktopDisplayModeController)
            .updateExternalDisplayWindowingMode(externalDisplayId)
        verify(mockDesktopDisplayModeController).updateDefaultDisplayWindowingMode()
    }

    @Test
    fun testDisplayAreaAppeared_externalDisplay_updatesWindowingMode() = testScope.runTest {
        setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)

        addDisplay(SECOND_DISPLAY, withTda = true)
        runCurrent()

        // Called twice: once in onDisplayAdded, once in onDisplayAreaAppeared
        verify(mockDesktopDisplayModeController, times(2))
            .updateExternalDisplayWindowingMode(SECOND_DISPLAY)
    }

    @Test
    fun testDisplayAreaAppeared_defaultDisplay_doesNotUpdateWindowingMode() = testScope.runTest {
        setUpDisplayDesktopSupport(DEFAULT_DISPLAY, desktopFirst = true)

        addDisplay(DEFAULT_DISPLAY, withTda = true)
        runCurrent()

        verify(mockDesktopDisplayModeController, never())
            .updateExternalDisplayWindowingMode(DEFAULT_DISPLAY)
    }

    @Test
    fun testDisplayAreaInfoChanged_externalDisplay_doesNotUpdateWindowingMode() =
        testScope.runTest {
            setUpDisplayDesktopSupport(SECOND_DISPLAY, desktopFirst = true)

            onDisplaysChangedListenerCaptor.lastValue.onDisplayAdded(SECOND_DISPLAY)
            verify(mockRootTaskDisplayAreaOrganizer)
                .registerListener(eq(SECOND_DISPLAY), onRootTdaListenerCaptor.capture())

            // Called once in onDisplayAdded
            verify(mockDesktopDisplayModeController)
                .updateExternalDisplayWindowingMode(SECOND_DISPLAY)

            clearInvocations(mockDesktopDisplayModeController)

            onRootTdaListenerCaptor.lastValue.onDisplayAreaInfoChanged(
                createDisplayAreaInfo(SECOND_DISPLAY)
            )
            runCurrent()

            verify(mockDesktopDisplayModeController, never())
                .updateExternalDisplayWindowingMode(SECOND_DISPLAY)
        }

    @Test
    fun testDisconnectExternalDisplay() {
        onDisplaysChangedListenerCaptor.lastValue.onDisplayRemoved(externalDisplayId)
        verify(mockDesktopDisplayModeController).updateDefaultDisplayWindowingMode()
    }

    @Test
    fun onStableInsetsChanging_noChange_doesNothing() {
        val displayId = DEFAULT_DISPLAY
        val oldLayout = mock<DisplayLayout>()
        val newLayout = mock<DisplayLayout>()

        // No change in stable bounds
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(oldLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(stableBounds)
        }
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(stableBounds)
        }
        whenever(displayController.getDisplayLayout(displayId)).thenReturn(newLayout)

        handler.onStableInsetsChanging(displayId, oldLayout)

        verify(mockDesktopTasksController, never())
            .onDisplayLayoutChanging(any(), anyOrNull(), anyOrNull())
    }

    @Test
    fun onStableInsetsChanging_taskbarInsetsUpdated_callsOnDisplayLayoutChanging() {
        val displayId = DEFAULT_DISPLAY
        val oldLayout = mock<DisplayLayout>()
        val newLayout = mock<DisplayLayout>()

        // taskbarInsetsUpdated depends on oldStableBounds.bottom != newStableBounds.bottom
        whenever(oldLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 900)
        }
        whenever(displayController.getDisplayLayout(displayId)).thenReturn(newLayout)

        handler.onStableInsetsChanging(displayId, oldLayout)

        verify(mockDesktopTasksController)
            .onDisplayLayoutChanging(eq(displayId), eq(null), eq(oldLayout))
    }

    @Test
    fun onStableInsetsChanging_resolutionChanged_addsToBoundsChanged() {
        val displayId = DEFAULT_DISPLAY
        val oldLayout = mock<DisplayLayout>()
        val newLayout = mock<DisplayLayout>()

        // resolutionChanged depends on width or height change
        whenever(oldLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1200, 1200)
        }
        whenever(oldLayout.width()).thenReturn(1000)
        whenever(oldLayout.height()).thenReturn(1000)
        whenever(newLayout.width()).thenReturn(1200)
        whenever(newLayout.height()).thenReturn(1200)
        whenever(displayController.getDisplayLayout(displayId)).thenReturn(newLayout)

        handler.onStableInsetsChanging(displayId, oldLayout)

        // It should NOT call onDisplayLayoutChanging yet, because resolution change needs
        // config and transitionReady.
        verify(mockDesktopTasksController, never())
            .onDisplayLayoutChanging(any(), anyOrNull(), anyOrNull())
    }

    @Test
    fun onStableInsetsChanging_resolutionChanged_thenTransitionReady_callsOnDisplayLayoutChanging() {
        val displayId = DEFAULT_DISPLAY
        val oldLayout = mock<DisplayLayout>()
        val newLayout = mock<DisplayLayout>()
        val config = Configuration()

        // 1. Initial configuration change
        whenever(oldLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1200, 1200)
        }
        whenever(oldLayout.width()).thenReturn(1000)
        whenever(oldLayout.height()).thenReturn(1000)
        whenever(newLayout.width()).thenReturn(1200)
        whenever(newLayout.height()).thenReturn(1200)
        whenever(displayController.getDisplayLayout(displayId)).thenReturn(newLayout)

        handler.onDisplayConfigurationChanged(displayId, config, oldLayout)

        // 2. Stable insets changing
        handler.onStableInsetsChanging(displayId, oldLayout)

        verify(mockDesktopTasksController, never())
            .onDisplayLayoutChanging(any(), anyOrNull(), anyOrNull())

        // 3. Transition ready
        val transition = mock<IBinder>()
        val info = TransitionInfo(TRANSIT_CHANGE, 0)
        // It is possible the displayId we want is not in the first change, so catching that case
        val change = TransitionInfo.Change(null, mock<SurfaceControl>())
        change.setDisplayId(externalDisplayId, externalDisplayId)
        info.addChange(change)
        val change2 = TransitionInfo.Change(null, mock<SurfaceControl>())
        change2.setDisplayId(displayId, displayId)
        info.addChange(change2)

        handler.onTransitionReady(transition, info, mock(), mock())

        verify(mockDesktopTasksController)
            .onDisplayLayoutChanging(eq(displayId), eq(config), eq(oldLayout))
        verify(mockDesktopTasksController, never())
            .onDisplayLayoutChanging(eq(externalDisplayId), anyOrNull(), anyOrNull())
    }

    @Test
    fun onStableInsetsChanging_dpiChanged_callsOnDisplayLayoutChanging() {
        val displayId = DEFAULT_DISPLAY
        val oldLayout = mock<DisplayLayout>()
        val newLayout = mock<DisplayLayout>()
        val config = Configuration()

        // 1. Initial configuration change with DPI change
        whenever(oldLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }
        whenever(oldLayout.densityDpi()).thenReturn(320)
        whenever(newLayout.densityDpi()).thenReturn(480)
        whenever(oldLayout.width()).thenReturn(1000)
        whenever(oldLayout.height()).thenReturn(1000)
        whenever(newLayout.width()).thenReturn(1000)
        whenever(newLayout.height()).thenReturn(1000)
        whenever(displayController.getDisplayLayout(displayId)).thenReturn(newLayout)

        handler.onDisplayConfigurationChanged(displayId, config, oldLayout)

        // 2. Stable insets changing (e.g. taskbar shown/hidden)
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 900)
        }
        handler.onStableInsetsChanging(displayId, oldLayout)

        verify(mockDesktopTasksController)
            .onDisplayLayoutChanging(eq(displayId), eq(config), eq(oldLayout))
    }

    @Test
    @EnableFlags(DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    fun testDesktopModeEligibleChanged() {
        onDisplaysChangedListenerCaptor.lastValue.onDesktopModeEligibleChanged(externalDisplayId)
        verify(mockDesktopDisplayModeController)
            .updateExternalDisplayWindowingMode(externalDisplayId)
        verify(mockDesktopDisplayModeController).updateDefaultDisplayWindowingMode()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testDesktopModeEligibleChanged_performsReconnect() {
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        val mockPreservedDisplay = mock<DesktopDisplay>()
        whenever(mockDesktopRepository.removePreservedDisplay(UNIQUE_DISPLAY_ID))
            .thenReturn(mockPreservedDisplay)
        val preservedFocusedTaskIds = listOf(1)
        whenever(mockDesktopRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(preservedFocusedTaskIds)
        whenever(mockDesktopUserRepositories.getProfile(anyInt())).thenReturn(mockDesktopRepository)
        whenever(mockDesktopTasksController.getExcludedFromProjectedRestoreTasks(any(), any()))
            .thenReturn(emptyList())

        onDisplaysChangedListenerCaptor.lastValue.onDesktopModeEligibleChanged(externalDisplayId)
        testScope.runCurrent()

        verify(mockDesktopTasksController)
            .restoreDisplay(eq(externalDisplayId), eq(mockPreservedDisplay), eq(PRIMARY_USER_ID))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testMultipleReconnectEvents_onlyOneRestore() = testScope.runTest {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        var preservedDisplayPresent = true
        val mockPreservedDisplay = mock<DesktopDisplay>()
        whenever(mockDesktopRepository.removePreservedDisplay(any())).thenAnswer {
            val preservedDisplay = if (preservedDisplayPresent) mockPreservedDisplay else null
            preservedDisplayPresent = false
            preservedDisplay
        }
        whenever(mockDesktopRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(listOf(1, 2, 3))
        whenever(mockDesktopUserRepositories.getProfile(anyInt())).thenReturn(mockDesktopRepository)

        handler.onKeyguardVisibilityChanged(
            visible = false,
            occluded = false,
            animatingDismiss = false,
        )
        handler.onDesktopModeEligibleChanged(externalDisplayId)
        runCurrent()

        verify(mockDesktopTasksController, times(1))
            .restoreDisplay(eq(externalDisplayId), eq(mockPreservedDisplay), eq(PRIMARY_USER_ID))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testDisplayReconnected_tasksFocusedOnDefaultDisplay_skipsReconnect() {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        val mockPreservedDisplay = mock<DesktopDisplay>()
        whenever(mockDesktopRepository.removePreservedDisplay(any()))
            .thenReturn(mockPreservedDisplay)
        val preservedFocusedTaskIds = listOf(1)
        whenever(mockDesktopRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(preservedFocusedTaskIds)
        whenever(mockDesktopTasksController.getExcludedFromProjectedRestoreTasks(any(), any()))
            .thenReturn(listOf())

        addDisplay(SECOND_DISPLAY)

        verify(mockDesktopTasksController, never())
            .restoreDisplay(eq(externalDisplayId), eq(mockPreservedDisplay), eq(PRIMARY_USER_ID))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun handlePotentialReconnect_displayRestored_displayWindowingModeUpdated() {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = false
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        val mockPreservedDisplay = mock<DesktopDisplay>()
        whenever(mockDesktopRepository.removePreservedDisplay(any()))
            .thenReturn(mockPreservedDisplay)
        val preservedFocusedTaskIds = listOf(1)
        whenever(mockDesktopRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(preservedFocusedTaskIds)
        val task = RunningTaskInfo().apply { this.taskId = 1 }
        whenever(mockDesktopTasksController.getExcludedFromProjectedRestoreTasks(any(), any()))
            .thenReturn(listOf(task))

        addDisplay(SECOND_DISPLAY)

        verify(mockDesktopDisplayModeController).updateExternalDisplayWindowingMode(SECOND_DISPLAY)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testDisplayReconnected_keyguardLocked_noOp() {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        val mockPreservedDisplay = mock<DesktopDisplay>()
        whenever(mockDesktopRepository.removePreservedDisplay(UNIQUE_DISPLAY_ID))
            .thenReturn(mockPreservedDisplay)
        val preservedFocusedTaskIds = listOf(1, 2, 3)
        whenever(mockDesktopRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(preservedFocusedTaskIds)
        whenever(keyguardManager.isKeyguardLocked).thenReturn(true)

        addDisplay(2)

        verify(mockDesktopTasksController, never())
            .restoreDisplay(eq(externalDisplayId), eq(mockPreservedDisplay), eq(PRIMARY_USER_ID))
    }

    @Test
    fun onDisplayConfigurationChanged_noRelevantChange_doesNotStoreConfig() {
        val displayId = DEFAULT_DISPLAY
        val oldLayout = mock<DisplayLayout>()
        val newLayout = mock<DisplayLayout>()
        val config = Configuration()

        // DPI, width, height are same
        whenever(oldLayout.densityDpi()).thenReturn(320)
        whenever(newLayout.densityDpi()).thenReturn(320)
        whenever(oldLayout.width()).thenReturn(1000)
        whenever(newLayout.width()).thenReturn(1000)
        whenever(oldLayout.height()).thenReturn(1000)
        whenever(newLayout.height()).thenReturn(1000)
        whenever(displayController.getDisplayLayout(displayId)).thenReturn(newLayout)

        handler.onDisplayConfigurationChanged(displayId, config, oldLayout)

        // Trigger stable insets change which would use config if it was stored
        whenever(oldLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 900)
        }
        handler.onStableInsetsChanging(displayId, oldLayout)

        // Should be called with null config because it wasn't stored
        verify(mockDesktopTasksController).onDisplayLayoutChanging(eq(displayId), eq(null), any())
    }

    @Test
    fun onTransitionReady_clearsConfigAfterUse() {
        val displayId = DEFAULT_DISPLAY
        val oldLayout = mock<DisplayLayout>()
        val newLayout = mock<DisplayLayout>()
        val config = Configuration()

        // 1. DPI change to store config
        whenever(oldLayout.densityDpi()).thenReturn(320)
        whenever(newLayout.densityDpi()).thenReturn(480)
        whenever(oldLayout.width()).thenReturn(1000)
        whenever(newLayout.width()).thenReturn(1000)
        whenever(oldLayout.height()).thenReturn(1000)
        whenever(newLayout.height()).thenReturn(1000)
        whenever(displayController.getDisplayLayout(displayId)).thenReturn(newLayout)
        whenever(oldLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1000, 1000)
        }

        handler.onDisplayConfigurationChanged(displayId, config, oldLayout)

        // 2. Resolution change to require transition
        whenever(newLayout.width()).thenReturn(1200)
        whenever(newLayout.getStableBounds(any())).then {
            (it.arguments[0] as Rect).set(0, 0, 1200, 1000)
        }
        handler.onStableInsetsChanging(displayId, oldLayout)

        // 3. Transition ready - should use and CLEAR config
        val transition = mock<IBinder>()
        val info = TransitionInfo(TRANSIT_CHANGE, 0)
        val change = TransitionInfo.Change(null, mock<SurfaceControl>())
        change.setDisplayId(displayId, displayId)
        info.addChange(change)

        handler.onTransitionReady(transition, info, mock(), mock())

        verify(mockDesktopTasksController).onDisplayLayoutChanging(eq(displayId), eq(config), any())
        clearInvocations(mockDesktopTasksController)

        // 4. Another transition ready - should NOT use config again as it should be cleared
        handler.onTransitionReady(transition, info, mock(), mock())
        verify(mockDesktopTasksController, never())
            .onDisplayLayoutChanging(eq(displayId), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testDisplayReconnected_cannotHostTasks_skipsReconnect() = testScope.runTest {
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        val mockDisplay = displayController.getDisplay(externalDisplayId)
        whenever(mockDisplay.canHostTasks()).thenReturn(false)

        val mockPreservedDisplay = mock<DesktopDisplay>()
        whenever(mockDesktopRepository.removePreservedDisplay(UNIQUE_DISPLAY_ID))
            .thenReturn(mockPreservedDisplay)
        val preservedFocusedTaskIds = listOf(1)
        whenever(mockDesktopRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(preservedFocusedTaskIds)
        whenever(mockDesktopTasksController.getExcludedFromProjectedRestoreTasks(any(), any()))
            .thenReturn(emptyList())

        handler.onDesktopModeEligibleChanged(externalDisplayId)
        runCurrent()

        verify(mockDesktopTasksController, never())
            .restoreDisplay(eq(externalDisplayId), eq(mockPreservedDisplay), eq(PRIMARY_USER_ID))
        verify(mockDesktopRepository, never()).removePreservedDisplay(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testDisplayReconnected_cannotCreateDesk_skipsReconnect() = testScope.runTest {
        desktopState.overrideDesktopModeSupportPerDisplay[externalDisplayId] = true
        whenever(mockDesksController.canCreateDeskInDisplay(any(), any(), any())).thenReturn(false)

        val mockPreservedDisplay = mock<DesktopDisplay>()
        whenever(mockDesktopRepository.removePreservedDisplay(UNIQUE_DISPLAY_ID))
            .thenReturn(mockPreservedDisplay)
        val preservedFocusedTaskIds = listOf(1)
        whenever(mockDesktopUserRepositories.getProfile(anyInt())).thenReturn(mockDesktopRepository)
        whenever(mockDesktopRepository.getPreservedTasks(mockPreservedDisplay))
            .thenReturn(preservedFocusedTaskIds)
        whenever(mockDesktopTasksController.getExcludedFromProjectedRestoreTasks(any(), any()))
            .thenReturn(emptyList())

        handler.onDesktopModeEligibleChanged(externalDisplayId)
        runCurrent()

        verify(mockDesktopTasksController, never())
            .restoreDisplay(eq(externalDisplayId), eq(mockPreservedDisplay), eq(PRIMARY_USER_ID))
        verify(mockDesktopRepository, never()).removePreservedDisplay(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_RECONNECT_INTERACTION)
    fun testKeyguardUnlock_defaultDisplay_warmsUpIfNeeded() = testScope.runTest {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        whenever(displayController.allDisplaysByUniqueId)
            .thenReturn(mapOf(UNIQUE_DISPLAY_ID to DEFAULT_DISPLAY))

        handler.onKeyguardVisibilityChanged(
            visible = false,
            occluded = false,
            animatingDismiss = false,
        )

        desktopRepositoryInitializer.initialize(mockDesktopUserRepositories)
        runCurrent()

        verify(mockDesksOrganizer).warmUpDefaultDesk(DEFAULT_DISPLAY, mockDesktopRepository.userId)
    }

    @Test
    @EnableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testDisplayEligible_taskRestorationOnSignInEnabled_activeDeskPresent_reactivatesActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = true)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(5)

            handler.onDesktopModeEligibleChanged(externalDisplayId)
            runCurrent()

            verify(mockDesktopTasksController)
                .activateDesk(
                    deskId = eq(5),
                    userId = eq(PRIMARY_USER_ID),
                    remoteTransition = isNull(),
                    taskIdToReorderToFront = isNull(),
                    enterReason = eq(EnterReason.UNKNOWN_ENTER),
                )
            verify(mockDesktopTasksController, never())
                .createDesk(any(), any(), any(), any(), any(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testDisplayEligible_taskRestorationOnSignInEnabled_notDesktopFirst_skipsReactivateActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = false)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(5)

            handler.onDesktopModeEligibleChanged(externalDisplayId)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .activateDesk(any(), any(), anyOrNull(), anyOrNull(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testDisplayEligible_taskRestorationOnSignInEnabled_noActiveDesk_skipsReactivateActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = true)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(null)

            handler.onDesktopModeEligibleChanged(externalDisplayId)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .activateDesk(any(), any(), anyOrNull(), anyOrNull(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testDisplayEligible_taskRestorationOnSignInEnabled_keyguardLocked_skipsReactivateActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = true)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(true)
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(5)

            handler.onDesktopModeEligibleChanged(externalDisplayId)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .activateDesk(any(), any(), anyOrNull(), anyOrNull(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testDisplayEligible_taskRestorationOnSignInEnabled_cannotHostTasks_skipsReactivateActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = true)
            val mockDisplay = displayController.getDisplay(externalDisplayId)
            whenever(mockDisplay.canHostTasks()).thenReturn(false)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(5)

            handler.onDesktopModeEligibleChanged(externalDisplayId)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .activateDesk(any(), any(), anyOrNull(), anyOrNull(), any())
        }

    @Test
    @DisableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testDisplayEligible_taskRestorationOnSignInDisabled_skipsReactivateActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = true)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(5)

            handler.onDesktopModeEligibleChanged(externalDisplayId)
            runCurrent()

            verify(mockDesktopTasksController, never())
                .activateDesk(any(), any(), anyOrNull(), anyOrNull(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testKeyguardUnlock_taskRestorationOnSignInEnabled_reactivatesActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = true)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
            whenever(displayController.allDisplaysByUniqueId)
                .thenReturn(mapOf(UNIQUE_DISPLAY_ID to externalDisplayId))
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(5)

            handler.onKeyguardVisibilityChanged(
                visible = false,
                occluded = false,
                animatingDismiss = false,
            )
            runCurrent()

            verify(mockDesktopTasksController)
                .activateDesk(
                    deskId = eq(5),
                    userId = eq(PRIMARY_USER_ID),
                    remoteTransition = isNull(),
                    taskIdToReorderToFront = isNull(),
                    enterReason = eq(EnterReason.UNKNOWN_ENTER),
                )
        }

    @Test
    @DisableFlags(Flags.FLAG_TASK_RESTORATION_ON_SIGN_IN)
    fun testKeyguardUnlock_taskRestorationOnSignInDisabled_skipsReactivateActiveDesk() =
        testScope.runTest {
            setUpDisplayDesktopSupport(externalDisplayId, desktopFirst = true)
            whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
            whenever(displayController.allDisplaysByUniqueId)
                .thenReturn(mapOf(UNIQUE_DISPLAY_ID to externalDisplayId))
            whenever(mockDesktopRepository.getActiveDeskId(externalDisplayId)).thenReturn(5)

            handler.onKeyguardVisibilityChanged(
                visible = false,
                occluded = false,
                animatingDismiss = false,
            )
            runCurrent()

            verify(mockDesktopTasksController, never())
                .activateDesk(any(), any(), anyOrNull(), anyOrNull(), any())
        }

    private fun addDisplay(displayId: Int, withTda: Boolean = false) {
        onDisplaysChangedListenerCaptor.lastValue.onDisplayAdded(displayId)
        if (withTda) {
            verify(mockRootTaskDisplayAreaOrganizer)
                .registerListener(eq(displayId), onRootTdaListenerCaptor.capture())
            onRootTdaListenerCaptor.lastValue.onDisplayAreaAppeared(
                createDisplayAreaInfo(displayId)
            )
        }
    }

    private fun setUpDisplayDesktopSupport(
        displayId: Int,
        supportsDesktop: Boolean = true,
        desktopFirst: Boolean = false,
    ) {
        desktopState.overrideDesktopModeSupportPerDisplay[displayId] = supportsDesktop
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId))
            .thenReturn(
                createDisplayAreaInfo(displayId).apply {
                    configuration.windowConfiguration.windowingMode =
                        if (desktopFirst) {
                            DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
                        } else {
                            TOUCH_FIRST_DISPLAY_WINDOWING_MODE
                        }
                }
            )
    }

    private fun createDisplayAreaInfo(displayId: Int) =
        DisplayAreaInfo(/* token= */ mock(), displayId, /* featureId= */ 0)

    private class FakeDesktopRepositoryInitializer : DesktopRepositoryInitializer {
        override var deskRootHelper: DeskRootHelper =
            object : DeskRootHelper {
                override suspend fun recreateDeskRoot(
                    userId: Int,
                    destinationDisplayId: Int,
                    deskId: Int,
                ): Int? = deskId

                override suspend fun removeDeskRoots(
                    requests: List<DeskRootHelper.DeskRootRemovalRequest>
                ) {
                    // Do nothing.
                }
            }

        override val isInitialized: MutableStateFlow<Boolean> = MutableStateFlow(false)

        override fun initialize(userRepositories: DesktopUserRepositories) {
            isInitialized.value = true
        }
    }

    companion object {
        private const val SECOND_DISPLAY = 2
        private const val PRIMARY_USER_ID = 10
        private const val UNIQUE_DISPLAY_ID = "unique_id"
    }
}
