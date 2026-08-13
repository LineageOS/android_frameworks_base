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
package com.android.wm.shell.desktopmode

import android.graphics.Rect
import android.os.Binder
import android.os.IBinder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.Display.INVALID_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.DisplayAreaInfo
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.window.flags.Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE
import com.android.window.flags.Flags.FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.desktopfirst.DesktopDisplayModeController
import com.android.wm.shell.fullscreen.FullscreenDisconnectHandler
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.splitscreen.SplitMultiDisplayProvider
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Before
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.whenever

/**
 * Test class for {@link DesktopTasksController}
 *
 * Usage: atest WMShellUnitTests:DisplayDisconnectTransitionHandlerTest
 */
@SmallTest
@EnableFlags(FLAG_ENABLE_DESKTOP_WINDOWING_MODE, FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
class DisplayDisconnectTransitionHandlerTest() : ShellTestCase() {
    private val transitions = mock(Transitions::class.java)
    private val shellInit = mock(ShellInit::class.java)
    private val splitScreenController = mock(SplitScreenController::class.java)
    private val desktopTasksController = mock(DesktopTasksController::class.java)
    private val fullscreenDisconnectHandler = mock(FullscreenDisconnectHandler::class.java)
    private val pinnedLayerController = mock(PinnedLayerController::class.java)
    private val pipDisconnectHandler = mock(PipDisplayDisconnectHandler::class.java)
    private val displayController = mock(DisplayController::class.java)
    private val focusTransitionObserver = mock(FocusTransitionObserver::class.java)
    private val desktopDisplayModeController = mock(DesktopDisplayModeController::class.java)

    private lateinit var disconnectTransitionHandler: DisplayDisconnectTransitionHandler
    private lateinit var splitScreenControllerOptional: Optional<SplitScreenController>
    private lateinit var desktopTasksControllerOptional: Optional<DesktopTasksController>
    private lateinit var fullscreenDisconnectHandlerOptional: Optional<FullscreenDisconnectHandler>
    private lateinit var pinnedLayerControllerOptional: Optional<PinnedLayerController>
    private lateinit var pipDisconnectHandlerOptional: Optional<PipDisplayDisconnectHandler>
    private lateinit var desktopDisplayModeControllerOptional:
        Optional<DesktopDisplayModeController>
    private val transition = Binder()
    private val defaultDisplay = mock(Display::class.java)

    @Before
    fun setUp() {
        splitScreenControllerOptional = Optional.of(splitScreenController)
        desktopTasksControllerOptional = Optional.of(desktopTasksController)
        fullscreenDisconnectHandlerOptional = Optional.of(fullscreenDisconnectHandler)
        pinnedLayerControllerOptional = Optional.of(pinnedLayerController)
        pipDisconnectHandlerOptional = Optional.of(pipDisconnectHandler)
        desktopDisplayModeControllerOptional = Optional.of(desktopDisplayModeController)
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                splitScreenControllerOptional,
                desktopTasksControllerOptional,
                fullscreenDisconnectHandlerOptional,
                pinnedLayerControllerOptional,
                pipDisconnectHandlerOptional,
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        whenever(splitScreenController.multiDisplayProvider)
            .thenReturn(FakeSplitMultiDisplayProvider())
        whenever(displayController.getDisplay(DEFAULT_DISPLAY)).thenReturn(defaultDisplay)
        whenever(defaultDisplay.uniqueId).thenReturn(DEFAULT_DISPLAY_UNIQUE_ID)
        whenever(desktopDisplayModeController.isDisplayDesktopFirstOrPending(any()))
            .thenReturn(true)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
    fun handleRequest_noReparentDisplay_doesNotPerformDisconnect() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = INVALID_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }

        val transition = Binder()
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                desktopTasksControllerOptional,
                fullscreenDisconnectHandlerOptional,
                pinnedLayerControllerOptional,
                pipDisconnectHandlerOptional,
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val finalWct =
            WindowContainerTransaction().apply {
                setBounds(mock(WindowContainerToken::class.java), Rect())
            }
        whenever(desktopTasksController.onDisplayDisconnect(anyInt(), anyInt(), any(), any()))
            .thenReturn(finalWct)
        whenever(fullscreenDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())

        disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)

        verify(desktopTasksController, never())
            .onDisplayDisconnect(SECOND_DISPLAY, DEFAULT_DISPLAY, transition, true)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION,
        com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY,
    )
    fun handleRequest_validReparentDisplay_performsDisconnect() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }
        val transition = Binder()
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                desktopTasksControllerOptional,
                fullscreenDisconnectHandlerOptional,
                pinnedLayerControllerOptional,
                pipDisconnectHandlerOptional,
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val finalWct =
            WindowContainerTransaction().apply {
                setBounds(mock(WindowContainerToken::class.java), Rect())
            }
        whenever(desktopTasksController.onDisplayDisconnect(anyInt(), anyInt(), any(), any()))
            .thenReturn(finalWct)
        whenever(fullscreenDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())
        whenever(pipDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())

        disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)

        // Verify that the disconnect is forwarded to the controller.
        verify(desktopTasksController)
            .onDisplayDisconnect(SECOND_DISPLAY, DEFAULT_DISPLAY, transition, true)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION,
        com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY,
    )
    fun handleRequest_notDesktopFirst_informsDesktopTasksController() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        whenever(desktopDisplayModeController.isDisplayDesktopFirstOrPending(DEFAULT_DISPLAY))
            .thenReturn(false)
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }
        val transition = Binder()
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                desktopTasksControllerOptional,
                fullscreenDisconnectHandlerOptional,
                pinnedLayerControllerOptional,
                pipDisconnectHandlerOptional,
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val finalWct =
            WindowContainerTransaction().apply {
                setBounds(mock(WindowContainerToken::class.java), Rect())
            }
        whenever(desktopTasksController.onDisplayDisconnect(anyInt(), anyInt(), any(), any()))
            .thenReturn(finalWct)
        whenever(fullscreenDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())
        whenever(pipDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())

        disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)

        // Verify that the disconnect is forwarded to the controller, but the destination display
        // is flagged as touch first.
        verify(desktopTasksController)
            .onDisplayDisconnect(SECOND_DISPLAY, DEFAULT_DISPLAY, transition, false)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION,
        com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY,
    )
    fun handleRequest_multipleValidReparentDisplays_performsDisconnectForEach() {
        val nonEmptyTransaction =
            WindowContainerTransaction().apply {
                setBounds(mock(WindowContainerToken::class.java), Rect())
            }
        whenever(desktopTasksController.onDisplayDisconnect(anyInt(), anyInt(), any(), any()))
            .thenReturn(nonEmptyTransaction)
        whenever(fullscreenDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())
        whenever(pipDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                desktopTasksControllerOptional,
                fullscreenDisconnectHandlerOptional,
                pinnedLayerControllerOptional,
                pipDisconnectHandlerOptional,
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )

        val displayChanges =
            listOf(
                createDisplayChange(SECOND_DISPLAY).apply {
                    disconnectReparentDisplay = DEFAULT_DISPLAY
                },
                createDisplayChange(THIRD_DISPLAY).apply {
                    disconnectReparentDisplay = DEFAULT_DISPLAY
                },
            )
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(displayChanges) }

        disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)

        // Verify that the disconnect is forwarded to the controller for both displays
        verify(desktopTasksController)
            .onDisplayDisconnect(SECOND_DISPLAY, DEFAULT_DISPLAY, transition, true)
        verify(desktopTasksController)
            .onDisplayDisconnect(THIRD_DISPLAY, DEFAULT_DISPLAY, transition, true)

        // Verify that the transition is not animated by this handler
        val startT = mock(SurfaceControl.Transaction::class.java)
        val finishT = mock(SurfaceControl.Transaction::class.java)
        val finishCallback = mock(Transitions.TransitionFinishCallback::class.java)
        val info = mock(TransitionInfo::class.java)
        assertFalse(
            disconnectTransitionHandler.startAnimation(
                transition,
                info,
                startT,
                finishT,
                finishCallback,
            ),
            "Disconnect transition should not be animated by this handler",
        )
    }

    @Test
    @DisableFlags(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY)
    fun handleRequest_disconnectWithoutDesktopController_addsPendingTransition() {
        // Re-initialize handler without the optional controller for this test.
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                Optional.empty(), // No SplitScreenController
                Optional.empty(), // No DesktopTasksController
                Optional.empty(), // No FullscreenDisconnectHandler
                Optional.empty(), // No PinnedLayerController
                Optional.empty(), // No PipDisplayDisconnectHandler
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )

        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }
        val transition = Binder()

        // Handle the request.
        val wct = disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)

        // Verify that no WCT is returned as there is no controller to generate one.
        assertTrue(wct == null)

        // Verify that the transition is added to the pending list, so it can be animated.
        val startT = mock(SurfaceControl.Transaction::class.java)
        val finishT = mock(SurfaceControl.Transaction::class.java)
        val finishCallback = mock(Transitions.TransitionFinishCallback::class.java)
        val info = mock(TransitionInfo::class.java)
        assertTrue(
            disconnectTransitionHandler.startAnimation(
                transition,
                info,
                startT,
                finishT,
                finishCallback,
            ),
            "Disconnect transition should be handled even without DesktopTasksController",
        )
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY)
    fun handleRequest_disconnectWithoutDesktopController_doesNotHandleTheAnimation() {
        // Re-initialize handler without the optional controller for this test.
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                Optional.empty(), // No SplitScreenController
                Optional.empty(), // No DesktopTasksController
                Optional.empty(), // No FullscreenDisconnectHandler
                Optional.empty(), // No PinnedLayerController
                Optional.empty(), // No PipDisplayDisconnectHandler
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )

        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }
        val transition = Binder()

        // Handle the request.
        val wct = disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)

        // Verify that no WCT is returned as there is no controller to generate one.
        assertTrue(wct == null)

        // Verify that the transition is added to the pending list, so it can be animated.
        val startT = mock(SurfaceControl.Transaction::class.java)
        val finishT = mock(SurfaceControl.Transaction::class.java)
        val finishCallback = mock(Transitions.TransitionFinishCallback::class.java)
        val info = mock(TransitionInfo::class.java)
        assertFalse(
            disconnectTransitionHandler.startAnimation(
                transition,
                info,
                startT,
                finishT,
                finishCallback,
            ),
            "Disconnect animation should not be handled",
        )
    }

    @Test
    fun handleRequest_notADisconnect_isNotHandled() {
        val transitionRequestInfo =
            TransitionRequestInfo(
                TRANSIT_CHANGE,
                /* triggerTask = */ null,
                /* remoteTransition= */ null,
            )
        // No DisplayChange is set, so this is not a disconnect transition.
        val transition = Binder()

        // Handle the request.
        disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)

        // Verify that the transition is NOT added to the pending list.
        val startT = mock(SurfaceControl.Transaction::class.java)
        val finishT = mock(SurfaceControl.Transaction::class.java)
        val finishCallback = mock(Transitions.TransitionFinishCallback::class.java)
        val info = mock(TransitionInfo::class.java)
        assertFalse(
            disconnectTransitionHandler.startAnimation(
                transition,
                info,
                startT,
                finishT,
                finishCallback,
            ),
            "Non-disconnect transition should not be handled",
        )
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
    @DisableFlags(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY)
    fun transitionHandler_NotHandle_doesFallback() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }

        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                /* desktopTasksControllerOptional */ Optional.empty(),
                /* fullscreenDisconnectHandlerOptional */ Optional.empty(),
                pinnedLayerControllerOptional,
                /* pipDisconnectHandlerOptional */ Optional.empty(),
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val spyHandler = spy(disconnectTransitionHandler)
        spyHandler.handleRequest(transition = transition, request = transitionRequestInfo)
        verify(spyHandler).addPendingTransition((transition))
    }

    @Test
    @EnableFlags(
        FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION,
        com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY,
    )
    fun transitionHandler_syncedDisplayModeUpdatesEnabled_doesNotHandleAnimation() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }

        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                /* desktopTasksControllerOptional */ Optional.empty(),
                /* fullscreenDisconnectHandlerOptional */ Optional.empty(),
                pinnedLayerControllerOptional,
                /* pipDisconnectHandlerOptional */ Optional.empty(),
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val spyHandler = spy(disconnectTransitionHandler)
        spyHandler.handleRequest(transition = transition, request = transitionRequestInfo)

        val startT = mock(SurfaceControl.Transaction::class.java)
        val finishT = mock(SurfaceControl.Transaction::class.java)
        val finishCallback = mock(Transitions.TransitionFinishCallback::class.java)
        val info = mock(TransitionInfo::class.java)
        assertFalse(
            disconnectTransitionHandler.startAnimation(
                transition,
                info,
                startT,
                finishT,
                finishCallback,
            ),
            "Disconnect animation should not be handled",
        )
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
    fun transitionHandler_handledbyDesktopTaskController_returnValidWCT() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                desktopTasksControllerOptional,
                /* fullscreenDisconnectHandlerOptional */ Optional.empty(),
                pinnedLayerControllerOptional,
                /* pipDisconnectHandlerOptional */ Optional.empty(),
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val spyHandler = spy(disconnectTransitionHandler)
        val desktopWct = WindowContainerTransaction()
        desktopWct.reparent(
            mock(WindowContainerToken::class.java),
            mock(WindowContainerToken::class.java),
            true,
        )
        whenever(desktopTasksController.onDisplayDisconnect(anyInt(), anyInt(), any(), any()))
            .thenReturn(desktopWct)
        val wct = spyHandler.handleRequest(transition = transition, request = transitionRequestInfo)
        assertNotNull(wct, "wct should not be null if handled by desktop")
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
    fun transitionHandler_handledbySplitScreenController_returnValidWCT() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                splitScreenControllerOptional,
                /* desktopTasksControllerOptional */ Optional.empty(),
                /* fullscreenDisconnectHandlerOptional */ Optional.empty(),
                /* pinnedLayerControllerOptional */ Optional.empty(),
                /* pipDisconnectHandlerOptional */ Optional.empty(),
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val spyHandler = spy(disconnectTransitionHandler)
        val wct = spyHandler.handleRequest(transition = transition, request = transitionRequestInfo)
        assertNotNull(wct, "wct should not be null if handled by splitscreen")
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
    fun transitionHandler_handledByPinnedLayerController_returnValidWCT() {
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(
                    TRANSIT_CHANGE,
                    /* triggerTask = */ null,
                    /* remoteTransition= */ null,
                )
                .apply { setDisplayChanges(listOf(displayChange)) }
        disconnectTransitionHandler =
            DisplayDisconnectTransitionHandler(
                transitions,
                shellInit,
                /* splitScreenControllerOptional */ Optional.empty(),
                /* desktopTasksControllerOptional */ Optional.empty(),
                /* fullscreenDisconnectHandlerOptional */ Optional.empty(),
                pinnedLayerControllerOptional,
                /* pipDisconnectHandlerOptional */ Optional.empty(),
                displayController,
                focusTransitionObserver,
                desktopDisplayModeControllerOptional,
            )
        val spyHandler = spy(disconnectTransitionHandler)
        pinnedLayerController.stub {
            on { getDisplayDisconnectChanges(transition, SECOND_DISPLAY, DEFAULT_DISPLAY) } doReturn
                WindowContainerTransaction()
        }

        val wct = spyHandler.handleRequest(transition = transition, request = transitionRequestInfo)
        assertNotNull(wct, "wct should not be null if handled by pinned layer")
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
    fun testListener_onTransitionFinished_invokesListener() {
        var appliedTransition = false
        val listener =
            object : DisplayDisconnectTransitionHandler.OnDisplayDisconnectListener {
                override fun onDisplayDisconnectRequested(
                    disconnectedDisplay: Int,
                    destinationDisplay: Int,
                    wct: WindowContainerTransaction,
                ) {}

                override fun onDisplayDisconnectApplied(transition: IBinder, displayId: Int) {
                    appliedTransition = true
                }

                override fun onDisplayDisconnectAborted(displayId: Int) {}
            }
        disconnectTransitionHandler.addOnDisplayDisconnectListener(listener)
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(TRANSIT_CHANGE, null, null).apply {
                setDisplayChanges(listOf(displayChange))
            }
        val desktopWct = WindowContainerTransaction()
        desktopWct.reparent(
            mock(WindowContainerToken::class.java),
            mock(WindowContainerToken::class.java),
            true,
        )
        whenever(desktopTasksController.onDisplayDisconnect(anyInt(), anyInt(), any(), any()))
            .thenReturn(desktopWct)
        whenever(fullscreenDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())
        whenever(pipDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())

        disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)
        disconnectTransitionHandler.onTransitionFinished(transition, false)

        assertTrue(appliedTransition)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_DISCONNECT_INTERACTION)
    fun testListener_onTransitionMerged_invokesListener() {
        var appliedTransition = false
        val listener =
            object : DisplayDisconnectTransitionHandler.OnDisplayDisconnectListener {
                override fun onDisplayDisconnectRequested(
                    disconnectedDisplay: Int,
                    destinationDisplay: Int,
                    wct: WindowContainerTransaction,
                ) {}

                override fun onDisplayDisconnectApplied(transition: IBinder, displayId: Int) {
                    appliedTransition = true
                }

                override fun onDisplayDisconnectAborted(displayId: Int) {}
            }
        disconnectTransitionHandler.addOnDisplayDisconnectListener(listener)
        val displayChange = createDisplayChange(SECOND_DISPLAY)
        displayChange.disconnectReparentDisplay = DEFAULT_DISPLAY
        val transitionRequestInfo =
            TransitionRequestInfo(TRANSIT_CHANGE, null, null).apply {
                setDisplayChanges(listOf(displayChange))
            }
        val desktopWct = WindowContainerTransaction()
        whenever(desktopTasksController.onDisplayDisconnect(anyInt(), anyInt(), any(), any()))
            .thenReturn(desktopWct)
        desktopWct.reparent(
            mock(WindowContainerToken::class.java),
            mock(WindowContainerToken::class.java),
            true,
        )
        whenever(fullscreenDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())
        whenever(pipDisconnectHandler.onDisplayDisconnect(anyInt(), anyInt()))
            .thenReturn(WindowContainerTransaction())

        disconnectTransitionHandler.handleRequest(transition, transitionRequestInfo)
        disconnectTransitionHandler.onTransitionMerged(transition, Binder())

        assertTrue(appliedTransition)
    }

    private fun createDisplayChange(displayId: Int): TransitionRequestInfo.DisplayChange {
        val displayAreaInfo =
            DisplayAreaInfo(mock(WindowContainerToken::class.java), displayId, /* featureId= */ 0)
        return TransitionRequestInfo.DisplayChange(displayAreaInfo)
    }

    private class FakeSplitMultiDisplayProvider : SplitMultiDisplayProvider {
        override fun getDisplayRootForDisplayId(displayId: Int): WindowContainerToken? {
            return mock(WindowContainerToken::class.java)
        }

        override fun prepareMovingSplitScreenRoot(
            wct: WindowContainerTransaction?,
            displayId: Int,
            onTop: Boolean,
        ) {}

        override fun addMoveSplitPairToDisplayChanges(
            oldDisplayId: Int,
            destinationDisplayId: Int,
            wct: WindowContainerTransaction,
            toTop: Boolean,
        ) {
            wct.setBounds(mock(WindowContainerToken::class.java), Rect())
        }
    }

    companion object {
        const val SECOND_DISPLAY = 2
        const val THIRD_DISPLAY = 3
        const val DEFAULT_DISPLAY_UNIQUE_ID = "unique_id"
    }
}
