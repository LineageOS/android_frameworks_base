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

package com.android.wm.shell.desktopmode.homescreenpeeking

import android.content.Context
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.ShellDesktopState
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopHomeScreenPeekTouchMonitorManagerTest : ShellTestCase() {

    private var displayController = mock<DisplayController>()
    private var rootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
    private var touchMonitorFactory =
        mock<DesktopHomeScreenPeekTouchMonitor.PeekTouchMonitorFactory>()
    private var desktopUserRepositories = mock<DesktopUserRepositories>()
    private var desktopRepository = mock<DesktopRepository>()
    private var mainExecutor = mock<ShellExecutor>()
    private var desktopState = mock<ShellDesktopState>()
    private var shellInit = mock<ShellInit>()
    private var shellController = mock<ShellController>()
    private var monitor = mock<DesktopHomeScreenPeekTouchMonitor>()

    private lateinit var manager: DesktopHomeScreenPeekTouchMonitorManager

    @Before
    fun setUp() {
        whenever(desktopState.canEnterDesktopMode).thenReturn(true)
        whenever(desktopState.isDesktopModeSupportedOnDisplay(anyInt())).thenReturn(true)
        whenever(touchMonitorFactory.create(any())).thenReturn(monitor)
        whenever(shellController.currentUserId).thenReturn(0)
        whenever(desktopUserRepositories.getProfile(any())).thenReturn(desktopRepository)

        manager =
            DesktopHomeScreenPeekTouchMonitorManager(
                displayController,
                rootTaskDisplayAreaOrganizer,
                touchMonitorFactory,
                desktopUserRepositories,
                mainExecutor,
                desktopState,
                shellInit,
                shellController,
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onInit_registersListeners() {
        val initCaptor = argumentCaptor<Runnable>()
        verify(shellInit).addInitCallback(initCaptor.capture(), eq(manager))
        initCaptor.firstValue.run()

        verify(displayController).addDisplayWindowListener(manager)
        verify(shellController).addUserChangeListener(manager)
        verify(desktopRepository).addDeskChangeListener(eq(manager), eq(mainExecutor))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onUserChanged_updatesListeners() {
        val initCaptor = argumentCaptor<Runnable>()
        verify(shellInit).addInitCallback(initCaptor.capture(), eq(manager))
        initCaptor.firstValue.run()
        clearInvocations(desktopRepository)

        val newUserId = 1
        val newUserRepository = mock<DesktopRepository>()
        whenever(desktopUserRepositories.getProfile(newUserId)).thenReturn(newUserRepository)

        manager.onUserChanged(newUserId, mock<Context>())

        verify(desktopRepository).removeDeskChangeListener(manager)
        verify(newUserRepository).addDeskChangeListener(eq(manager), eq(mainExecutor))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onInit_flagDisabled_doesNotRegisterListeners() {
        verify(shellInit, never()).addInitCallback(any(), eq(manager))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onDisplayAdded_createsAndInitializesMonitor() {
        val displayId = 1
        val rootLeash = mock<SurfaceControl>()
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaLeash(displayId)).thenReturn(rootLeash)

        manager.onDisplayAdded(displayId)

        verify(touchMonitorFactory).create(displayId)
        verify(monitor).onInitialized(rootLeash)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onDisplayAdded_desktopNotSupportedOnDisplay_doesNothing() {
        whenever(desktopState.isDesktopModeSupportedOnDisplay(anyInt())).thenReturn(false)
        val displayId = 1
        val rootLeash = mock<SurfaceControl>()
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaLeash(displayId)).thenReturn(rootLeash)

        manager.onDisplayAdded(displayId)

        verify(touchMonitorFactory, never()).create(displayId)
        verify(monitor, never()).onInitialized(rootLeash)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onActiveDeskChanged_reparentsMonitor() {
        val deskId = 1
        val rootLeash = mock<SurfaceControl>()
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaLeash(DEFAULT_DISPLAY))
            .thenReturn(rootLeash)

        manager.onDisplayAdded(DEFAULT_DISPLAY) // Pre-create
        manager.onActiveDeskChanged(DEFAULT_DISPLAY, deskId, DesktopRepository.INVALID_DESK_ID)

        verify(monitor).setParentDesk(eq(deskId))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onDisplayRemoved_releasesMonitor() {
        val rootLeash = mock<SurfaceControl>()
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaLeash(DEFAULT_DISPLAY))
            .thenReturn(rootLeash)
        manager.onDisplayAdded(DEFAULT_DISPLAY)

        manager.onDisplayRemoved(DEFAULT_DISPLAY)

        verify(monitor).release()
    }
}
