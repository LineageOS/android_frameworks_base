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
import android.view.IWindowSession
import android.view.SurfaceControl
import android.view.WindowInputChannelParams
import android.view.WindowManagerGlobal
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.dx.mockito.inline.extended.StaticMockitoSession
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mockito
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
import org.mockito.quality.Strictness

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
    private lateinit var mockitoSession: StaticMockitoSession
    private lateinit var spyWindowSession: IWindowSession

    @Before
    fun setUp() {
        val realWindowSession = WindowManagerGlobal.getWindowSession()
        spyWindowSession = spy(realWindowSession)
        mockitoSession =
            ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(WindowManagerGlobal::class.java, Mockito.CALLS_REAL_METHODS)
                .startMocking()
        whenever(WindowManagerGlobal.getWindowSession()).thenReturn(spyWindowSession)
        spyContext = spy(mContext)
        val spyResources = spy(mContext.resources)
        doReturn(spyResources).whenever(spyContext).resources
        doReturn(EDGE_MARGIN)
            .whenever(spyResources)
            .getDimensionPixelSize(R.dimen.freeform_edge_handle_outset)
        doReturn(EDGE_MARGIN)
            .whenever(spyResources)
            .getDimensionPixelSize(R.dimen.desktop_mode_edge_handle_outset)
        doReturn(CORNER_RADIUS)
            .whenever(spyResources)
            .getDimensionPixelSize(R.dimen.desktop_mode_corner_resize_large)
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

        val deskId = 1
        whenever(desksOrganizer.reparentToDesk(eq(deskId), any(), any())).thenReturn(true)
        monitor.setParentDesk(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        val listenerCaptor = argumentCaptor<DesktopHomeScreenPeekState.OnPeekStateChangeListener>()
        verify(peekState).addListener(listenerCaptor.capture())

        val peekBounds = listOf(Rect(0, 0, 100, 100))
        whenever(peekState.getAllPeekedTaskBounds(deskId)).thenReturn(peekBounds)

        val transaction = transactionSupplier.get()
        listenerCaptor.firstValue.onPeekFinished(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        verify(peekState, atLeastOnce()).getAllPeekedTaskBounds(deskId)
        verify(transaction).show(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onUnpeekStarted_clearsRegionAndHidesSurface() {
        monitor.onInitialized(rootSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        val deskId = 1
        whenever(desksOrganizer.reparentToDesk(eq(deskId), any(), any())).thenReturn(true)
        monitor.setParentDesk(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        val listenerCaptor = argumentCaptor<DesktopHomeScreenPeekState.OnPeekStateChangeListener>()
        verify(peekState).addListener(listenerCaptor.capture())

        val transaction = transactionSupplier.get()
        listenerCaptor.firstValue.onUnpeekStarted(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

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

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onPeekFinished_calculatesAndAppliesCorrectTouchableRegion() {
        monitor.onInitialized(rootSurface)
        val deskId = 1
        whenever(desksOrganizer.reparentToDesk(eq(deskId), any(), any())).thenReturn(true)
        monitor.setParentDesk(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }
        val listenerCaptor = argumentCaptor<DesktopHomeScreenPeekState.OnPeekStateChangeListener>()
        verify(peekState).addListener(listenerCaptor.capture())
        val bounds = Rect(100, 100, 500, 500)
        whenever(peekState.getAllPeekedTaskBounds(any())).thenReturn(listOf(bounds))
        listenerCaptor.firstValue.onPeekFinished(deskId)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { shellExecutor.flushAll() }

        val paramsCaptor = argumentCaptor<WindowInputChannelParams>()
        verify(spyWindowSession, atLeastOnce()).updateInputChannel(paramsCaptor.capture())
        val actualRegion = paramsCaptor.lastValue.region
        assertThat(actualRegion).isNotNull()
        assertThat(actualRegion.contains(bounds.left, bounds.top)).isTrue()
        assertThat(
                actualRegion.contains(
                    bounds.left - SMALLER_THAN_CORNER_RADIUS,
                    bounds.top - SMALLER_THAN_CORNER_RADIUS,
                )
            )
            .isTrue()
        assertThat(
                actualRegion.contains(
                    bounds.right + SMALLER_THAN_CORNER_RADIUS,
                    bounds.bottom + SMALLER_THAN_CORNER_RADIUS,
                )
            )
            .isTrue()
        assertThat(
                actualRegion.contains(
                    bounds.right + LARGER_THAN_CORNER_RADIUS,
                    bounds.bottom + LARGER_THAN_CORNER_RADIUS,
                )
            )
            .isFalse()
    }

    @After
    fun tearDown() {
        mockitoSession.finishMocking()
    }

    companion object {
        private const val EDGE_MARGIN = 10
        private const val CORNER_RADIUS = 40
        private const val SMALLER_THAN_CORNER_RADIUS = 10
        private const val LARGER_THAN_CORNER_RADIUS = 100
    }
}
