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
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [DesktopHomeScreenPeekTouchMonitor].
 *
 * Usage: atest WMShellUnitTests:DesktopHomeScreenPeekTouchMonitorTest
 */
@SmallTest
@RunWith(JUnit4::class)
class DesktopHomeScreenPeekTouchMonitorTest : ShellTestCase() {
    private val displayController = mock<DisplayController>()
    private val shellExecutor = TestShellExecutor()
    private val peekController = mock<DesktopHomeScreenPeekController>()
    private val peekState = mock<DesktopHomeScreenPeekState>()
    private val rootSurface = mock<SurfaceControl>()
    private val displayLayout = mock<DisplayLayout>()
    private val transactionSupplier = mock<TransactionSupplier>()
    private val desksOrganizer = mock<DesksOrganizer>()

    private lateinit var monitor: DesktopHomeScreenPeekTouchMonitor
    private lateinit var spyContext: Context

    @Before
    fun setUp() {
        spyContext = spy(mContext)
        val spyResources = spy(mContext.resources)
        doReturn(spyResources).whenever(spyContext).resources
        doReturn(10)
            .whenever(spyResources)
            .getDimensionPixelSize(R.dimen.freeform_edge_handle_outset)
        doReturn(spyContext).whenever(spyContext).createDisplayContext(any())

        val transaction = spy(StubTransaction())
        whenever(transactionSupplier.get()).thenReturn(transaction)

        whenever(displayController.getDisplay(any())).thenReturn(mContext.display)
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.width()).thenReturn(2000)
        whenever(displayLayout.height()).thenReturn(1000)

        monitor =
            DesktopHomeScreenPeekTouchMonitor(
                spyContext,
                displayController,
                shellExecutor,
                peekController,
                peekState,
                DEFAULT_DISPLAY,
                transactionSupplier,
                desksOrganizer,
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onInitialized_registersListenerAndConfiguresLayer() {
        val transaction = transactionSupplier.get()

        monitor.onInitialized(rootSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        verify(peekState).addListener(any())
        verify(transaction).setLayer(any(), eq(Int.MAX_VALUE))
        verify(transaction).hide(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onPeekFinished_updatesRegionAndShowsSurface() {
        monitor.onInitialized(rootSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }
        val listenerCaptor = argumentCaptor<DesktopHomeScreenPeekState.OnPeekStateChangeListener>()
        verify(peekState).addListener(listenerCaptor.capture())

        val peekBounds = listOf(Rect(0, 0, 100, 100))
        whenever(peekState.getAllPeekedTaskBounds()).thenReturn(peekBounds)

        val transaction = transactionSupplier.get()
        listenerCaptor.firstValue.onPeekFinished(DEFAULT_DISPLAY)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        verify(peekState, atLeastOnce()).getAllPeekedTaskBounds()
        verify(transaction).show(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onUnpeekStarted_clearsRegionAndHidesSurface() {
        monitor.onInitialized(rootSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }
        val listenerCaptor = argumentCaptor<DesktopHomeScreenPeekState.OnPeekStateChangeListener>()
        verify(peekState).addListener(listenerCaptor.capture())

        val transaction = transactionSupplier.get()
        listenerCaptor.firstValue.onUnpeekStarted(DEFAULT_DISPLAY)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        verify(peekState, atLeastOnce()).addListener(any())
        verify(transaction, atLeastOnce()).hide(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun setParentDesk_reparentsSurface() {
        val transaction = transactionSupplier.get()
        monitor.onInitialized(rootSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }
        clearInvocations(transaction)
        val deskId = 1
        whenever(desksOrganizer.reparentToDesk(eq(deskId), any(), any())).thenReturn(true)

        monitor.setParentDesk(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        verify(desksOrganizer).reparentToDesk(eq(deskId), any(), eq(transaction))
        verify(transaction).setLayer(any(), eq(Int.MAX_VALUE))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun setParentDesk_sameDesk_skipsReparenting() {
        val transaction = transactionSupplier.get()
        monitor.onInitialized(rootSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }
        val deskId = 1
        whenever(desksOrganizer.reparentToDesk(eq(deskId), any(), any())).thenReturn(true)

        // First call
        monitor.setParentDesk(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }
        verify(desksOrganizer).reparentToDesk(eq(deskId), any(), eq(transaction))

        // Second call with same deskId
        monitor.setParentDesk(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }
        // verify it was only called once
        verify(desksOrganizer, times(1)).reparentToDesk(eq(deskId), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun release_unregistersListenerAndRemovesSurface() {
        val transaction = transactionSupplier.get()
        monitor.onInitialized(rootSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        monitor.release()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        verify(peekState).removeListener(any())
        verify(transaction).remove(any())
    }
}
