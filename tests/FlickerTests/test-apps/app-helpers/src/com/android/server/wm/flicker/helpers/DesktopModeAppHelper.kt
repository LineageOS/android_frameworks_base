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

package com.android.server.wm.flicker.helpers

import android.app.ActivityOptions
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.content.Context
import android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.graphics.Insets
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import android.platform.uiautomatorhelpers.DeviceHelpers
import android.tools.PlatformConsts
import android.tools.device.apphelpers.IStandardAppHelper
import android.tools.device.apphelpers.StandardAppHelper
import android.tools.helpers.SYSTEMUI_PACKAGE
import android.tools.traces.component.IComponentMatcher
import android.tools.traces.parsers.WindowManagerStateHelper
import android.tools.traces.wm.WindowingMode
import android.view.Display.DEFAULT_DISPLAY
import android.view.KeyEvent.KEYCODE_D
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_EQUALS
import android.view.KeyEvent.KEYCODE_LEFT_BRACKET
import android.view.KeyEvent.KEYCODE_MINUS
import android.view.KeyEvent.KEYCODE_RIGHT_BRACKET
import android.view.KeyEvent.KEYCODE_W
import android.view.KeyEvent.META_CTRL_ON
import android.view.KeyEvent.META_META_ON
import android.view.WindowInsets
import android.view.WindowManager
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.android.hardware.input.Flags.enableCloseWindowMetaWBugfix
import com.android.server.wm.flicker.helpers.MotionEventHelper.InputMethod.TOUCH
import com.android.window.flags.Flags
import com.google.common.truth.Truth.assertThat
import java.time.Duration
import kotlin.math.abs

/**
 * Wrapper class around App helper classes. This class adds functionality to the apps that the
 * desktop apps would have.
 */
open class DesktopModeAppHelper(private val innerHelper: StandardAppHelper) :
    IStandardAppHelper by innerHelper {

    enum class Corners {
        LEFT_TOP,
        RIGHT_TOP,
        LEFT_BOTTOM,
        RIGHT_BOTTOM
    }

    enum class Edges {
        LEFT,
        RIGHT,
        TOP,
        BOTTOM
    }

    enum class AppProperty {
        STANDARD,
        NON_RESIZABLE
    }

    val appName = innerHelper.appName

    /** Launch an app and ensure it's moved to Desktop if it has not. */
    fun enterDesktopMode(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        inputMethod: MotionEventHelper.InputMethod = TOUCH,
        shouldUseDragToDesktop: Boolean = false,
        isImmersiveApp: Boolean = false,
    ) {
        innerHelper.launchViaIntent(
            wmHelper,
            options = ActivityOptions.makeBasic()
                .setLaunchDisplayId(DEFAULT_DISPLAY),
        )
        if (isInDesktopWindowingMode(wmHelper)) return

        if (shouldUseDragToDesktop) {
            enterDesktopModeWithDrag(
                wmHelper = wmHelper,
                device = device,
                inputMethod = inputMethod,
            )
        } else {
            enterDesktopModeFromAppHandleMenu(wmHelper, device, isImmersiveApp = isImmersiveApp)
        }
    }

    /** Move an app to Desktop by dragging the app handle at the top. */
    private fun enterDesktopModeWithDrag(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        inputMethod: MotionEventHelper.InputMethod = TOUCH,
    ) {
        if (isAnyDesktopWindowVisible(wmHelper)) error("Already in Desktop Mode")

        dragToDesktop(wmHelper = wmHelper, device = device, inputMethod = inputMethod)
        waitForTransitionToFreeform(wmHelper)
    }

    private fun dragToDesktop(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        inputMethod: MotionEventHelper.InputMethod,
    ) {
        val (startX, startY) = getAppHandleDragPosition(wmHelper)
        val displayRect = getDisplayRect(wmHelper)

        // The position we want to drag to
        val endY = displayRect.centerY() / 2
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)

        // drag the window to move to desktop
        if (inputMethod == TOUCH) {
            // Touch requires hold-to-drag.
            motionEventHelper.holdToDrag(startX, startY, startX, endY, steps = DEFAULT_DRAG_STEPS)
        } else {
            motionEventHelper.drag(startX, startY, startX, endY, steps = DEFAULT_DRAG_STEPS)
        }
    }

    /**
     * Drags a window to one side of the screen to enter split-screen mode.
     *
     * This function simulates a user dragging an application window from near the top-center
     * to either the left or right edge of the display, triggering a split-screen view.
     *
     * @param wmHelper Helper class to get information about the window manager state, such as the
     * window's current position and size.
     * @param device The UiDevice instance used to interact with the device, specifically to perform
     * the drag gesture.
     * @param direction The target side of the screen to drag the window to, either
     * {@link SplitDirection#LEFT} or {@link SplitDirection#RIGHT}.
     * @param motionEventHelper A helper for dispatching motion events. It is used for touch-based
     * input.
     */
    fun dragFromFullscreenToSplit(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        direction: SplitDirection,
        inputMethod: MotionEventHelper.InputMethod = TOUCH,
    ) {
        if (!isInFullscreenMode(wmHelper)) {
            error("Should be in Fullscreen mode")
        }

        val (startX, startY) = getAppHandleDragPosition(wmHelper)
        val displayRect = getDisplayRect(wmHelper)

        // Determine the end coordinates for the drag.
        val endY = displayRect.centerY()
        val endX = when (direction) {
            SplitDirection.LEFT -> displayRect.left + 20 // Target the left edge with an offset.
            SplitDirection.RIGHT -> displayRect.right - 20 // Target the right edge with an offset.
        }

        val steps = DEFAULT_DRAG_STEPS // Number of move steps in the drag gesture.
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)

        // Perform the drag action.
        if (inputMethod == TOUCH) {
            // We need more sleep because we are waiting for the split screen indicator.
            motionEventHelper.holdToDrag(
                startX,
                startY,
                endX,
                endY,
                steps,
                sleepTimeBeforeDrop = 1000,
            )
        } else {
            motionEventHelper.drag(startX, startY, endX, endY, steps = steps)
        }
    }

    private fun getAppHandleDragPosition(wmHelper: WindowManagerStateHelper): Pair<Int, Int> {
        val windowRect = wmHelper.getWindowRegion(innerHelper).bounds
        val startX = windowRect.centerX()

        // Start dragging a little under the top to prevent dragging the notification shade.
        val startY = 10
        return Pair(startX, startY)
    }

    private fun getMaximizeButtonForTheApp(caption: UiObject2?): UiObject2 {
        return caption
            ?.children
            ?.find { it.resourceName.endsWith(MAXIMIZE_BUTTON_VIEW) }
            ?.children
            ?.get(0)
            ?: error("Unable to find resource $MAXIMIZE_BUTTON_VIEW\n")
    }

    /** Toggle the maximize state of a given app. If maximized, restores to windowed. If windowed, maximizes. */
    fun toggleDesktopAppMaximizeState(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        trigger: MaximizeDesktopAppTrigger = MaximizeDesktopAppTrigger.LAYOUT_MENU,
    ) {
        val window = wmHelper.getWindow(innerHelper) ?: error("Unable to find the window\n")
        val displayId = window.displayId
        val caption = getCaptionForTheApp(wmHelper, device)!!
        val maximizeButton = getMaximizeButtonForTheApp(caption)

        when (trigger) {
            MaximizeDesktopAppTrigger.LAYOUT_MENU -> maximizeButton.click()
            MaximizeDesktopAppTrigger.DOUBLE_TAP_APP_HEADER -> {
                val motionEventHelper = MotionEventHelper(getInstrumentation(), TOUCH, displayId)
                motionEventHelper.doubleClick(
                    caption.visibleBounds.centerX(),
                    caption.visibleBounds.centerY()
                )
            }

            MaximizeDesktopAppTrigger.KEYBOARD_SHORTCUT -> {
                val keyEventHelper = KeyEventHelper(getInstrumentation())
                keyEventHelper.press(KEYCODE_EQUALS, META_META_ON)
            }

            MaximizeDesktopAppTrigger.MAXIMIZE_BUTTON_IN_MENU -> {
                maximizeButton.longClick()
                wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
                val buttonResId = MAXIMIZE_BUTTON_IN_MENU
                val layoutMenu = getDesktopAppViewByRes(LAYOUT_MENU, displayId)
                val maximizeButtonInMenu =
                    layoutMenu
                        .wait(
                            Until.findObject(By.res(SYSTEMUI_PACKAGE, buttonResId)),
                            TIMEOUT.toMillis()
                        )
                        ?: error("Unable to find object with resource id $buttonResId")
                maximizeButtonInMenu.click()
            }
        }
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    private fun getMinimizeButtonForTheApp(caption: UiObject2?): UiObject2 {
        return caption
            ?.children
            ?.find { it.resourceName.endsWith(MINIMIZE_BUTTON_VIEW) }
            ?: error("Unable to find resource $MINIMIZE_BUTTON_VIEW\n")
    }

    fun minimizeDesktopApp(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        isPip: Boolean = false,
        usingKeyboard: Boolean = false,
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        if (usingKeyboard) {
            val keyEventHelper = KeyEventHelper(getInstrumentation())
            keyEventHelper.press(KEYCODE_MINUS, META_META_ON)
        } else {
            val caption = getCaptionForTheApp(wmHelper, device)
            val minimizeButton = getMinimizeButtonForTheApp(caption)
            minimizeButton.click()
        }

        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .apply {
                if (isPip) withPipShown()
                else
                    withWindowSurfaceDisappeared(innerHelper, displayId)
                        .withActivityState(innerHelper, PlatformConsts.STATE_STOPPED)
            }
            .waitForAndVerify()
    }

    private fun getHeaderEmptyView(caption: UiObject2?): UiObject2 {
        return caption
            ?.children
            ?.find { it.resourceName.endsWith(HEADER_EMPTY_VIEW) }
            ?: error("Unable to find resource $HEADER_EMPTY_VIEW\n")
    }

    /** Click on an existing window to bring the app to the front. */
    fun bringToFront(wmHelper: WindowManagerStateHelper, device: UiDevice) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        if (isInDesktopWindowingMode(wmHelper)) {
            val caption = getCaptionForTheApp(wmHelper, device)
            val openHeaderView = getHeaderEmptyView(caption)
            openHeaderView.click()
        } else {
            // Caption and header exist only in desktop mode windows, so click the app handle
            // coordinate instead.
            clickAppHandle(wmHelper, device)
        }
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .withTopVisibleApp(innerHelper, displayId)
            .waitForAndVerify()
    }

    private fun openMaximizeMenu(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val caption = getCaptionForTheApp(wmHelper, device)
        val maximizeButton = getMaximizeButtonForTheApp(caption)
        maximizeButton.longClick()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    /** Open maximize menu and click snap resize button on the app header for the given app. */
    fun snapResizeDesktopApp(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        context: Context,
        toLeft: Boolean
    ) {
        openMaximizeMenu(wmHelper, device)

        val buttonResId = if (toLeft) SNAP_LEFT_BUTTON else SNAP_RIGHT_BUTTON
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val layoutMenu = getDesktopAppViewByRes(LAYOUT_MENU, displayId)

        val snapResizeButton =
            layoutMenu
                .wait(Until.findObject(By.res(SYSTEMUI_PACKAGE, buttonResId)), TIMEOUT.toMillis())
                ?: error("Unable to find object with resource id $buttonResId")
        snapResizeButton.click()

        waitAndVerifySnapResize(wmHelper, context, toLeft)
    }

    fun snapResizeWithKeyboard(
        wmHelper: WindowManagerStateHelper,
        context: Context,
        keyEventHelper: KeyEventHelper,
        toLeft: Boolean,
    ) {
        val bracketKey = if (toLeft) KEYCODE_LEFT_BRACKET else KEYCODE_RIGHT_BRACKET
        keyEventHelper.press(bracketKey, META_META_ON)
        waitAndVerifySnapResize(wmHelper, context, toLeft)
    }

    private fun waitAndVerifySnapResize(
        wmHelper: WindowManagerStateHelper,
        context: Context,
        toLeft: Boolean
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val displayRect = getDisplayRect(wmHelper)
        val insets = getWindowInsets(
            context, WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
        )
        displayRect.inset(insets)

        val expectedWidth = displayRect.width() / 2
        val expectedRect = Rect(displayRect).apply {
            if (toLeft) right -= expectedWidth else left += expectedWidth
        }
        wmHelper.StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .withSurfaceMatchingVisibleRegion(
                this,
                Region(expectedRect),
                { surfaceRegion, expectedRegion ->
                    areSnapWindowRegionsMatchingWithinThreshold(
                        surfaceRegion, expectedRegion, toLeft
                    )
                })
            .waitForAndVerify()
    }

    private fun waitAndVerifyNoSnapResize(wmHelper: WindowManagerStateHelper, prevBounds: Region) {
        // check window snaps back to original bounds (same position & same size)
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        wmHelper.StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .withSurfaceMatchingVisibleRegion(this, prevBounds)
            .waitForAndVerify()
    }

    /** Close a desktop app by clicking the close button on the app header for the given app. */
    fun closeDesktopApp(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val caption = getCaptionForTheApp(wmHelper, device)
        val closeButton = caption?.children?.find { it.resourceName.endsWith(CLOSE_BUTTON) }
        closeButton?.click()

        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .withWindowSurfaceDisappeared(innerHelper, displayId)
            .waitForAndVerify()
    }

    /** Close a desktop app by using the keyboard shortcut META+CTRL+W. */
    fun closeDesktopAppViaShortcut(
        wmHelper: WindowManagerStateHelper,
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val keyEventHelper = KeyEventHelper(getInstrumentation())
        if (enableCloseWindowMetaWBugfix()) {
            keyEventHelper.press(KEYCODE_W, META_META_ON)
        } else {
            keyEventHelper.press(KEYCODE_W, META_META_ON or META_CTRL_ON)
        }

        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .withWindowSurfaceDisappeared(innerHelper, displayId)
            .waitForAndVerify()
    }

    fun getCaptionForTheApp(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice
    ): UiObject2? {
        val window = wmHelper.getWindow(innerHelper) ?: error("Unable to find the window\n")
        if (
            window.windowingMode != WindowingMode.WINDOWING_MODE_FREEFORM.value
        ) error("expected a freeform window with caption but window is not in freeform mode")
        val displayId = window.displayId
        val captions =
            device.wait(Until.findObjects(caption.displayId(displayId)), TIMEOUT.toMillis())
                ?: error("Unable to find view $caption\n")

        val task = wmHelper.currentState.wmState.getTaskForActivity(innerHelper)
            ?: error("Unable to find task for $innerHelper")

        return captions.find {
            task.bounds.contains(it.visibleBounds)
        }
    }

    /** Resize a desktop app from its corners. */
    fun cornerResize(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        corner: Corners,
        horizontalChange: Int,
        verticalChange: Int,
        inputMethod: MotionEventHelper.InputMethod = TOUCH
    ) {
        val windowRect = wmHelper.getWindowRegion(innerHelper).bounds
        val (startX, startY) = getStartCoordinatesForCornerResize(windowRect, corner)

        // The position we want to drag to
        val endY = startY + verticalChange
        val endX = startX + horizontalChange

        // drag the specified corner of the window to the end coordinate.
        dragWindow(startX, startY, endX, endY, wmHelper, device, inputMethod)
    }

    /** Resize a desktop app from its edges. */
    fun edgeResize(
        wmHelper: WindowManagerStateHelper,
        inputMethod: MotionEventHelper.InputMethod = MotionEventHelper.InputMethod.TOUCH,
        edge: Edges
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)
        val windowRect = wmHelper.getWindowRegion(innerHelper).bounds
        val (startX, startY) = getStartCoordinatesForEdgeResize(windowRect, edge)
        val verticalChange = when (edge) {
            Edges.LEFT -> 0
            Edges.RIGHT -> 0
            Edges.TOP -> -100
            Edges.BOTTOM -> 100
        }
        val horizontalChange = when (edge) {
            Edges.LEFT -> -100
            Edges.RIGHT -> 100
            Edges.TOP -> 0
            Edges.BOTTOM -> 0
        }

        // The position we want to drag to
        val endY = startY + verticalChange
        val endX = startX + horizontalChange

        dragWithHoldForTouch(motionEventHelper, startX, startY, endX, endY)
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .waitForAndVerify()
    }

    /** Drag a window from a source coordinate to a destination coordinate. */
    fun dragWindow(
        startX: Int, startY: Int,
        endX: Int, endY: Int,
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        inputMethod: MotionEventHelper.InputMethod = MotionEventHelper.InputMethod.TOUCH,
        steps: Int = DEFAULT_DRAG_STEPS,
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)
        dragWithHoldForTouch(motionEventHelper, startX, startY, endX, endY, steps)
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .waitForAndVerify()
    }

    /**
     * Simulates dragging the top-left corner of the current window to the center of the device
     * screen.
     *
     * This function calculates a starting point slightly offset from the actual top-left corner and
     * drags it to the center of the display.
     *
     * @param device The UiDevice instance used to perform the drag interaction on the device.
     * @param wmHelper A helper class instance used to retrieve window and display dimension
     *   information.
     * @param direction A direction where the window should be dragged to.
     * @throws IllegalStateException if the default display information cannot be obtained from the
     *   wmHelper.
     */
    fun dragWindowTopLeftCorner(
        device: UiDevice,
        wmHelper: WindowManagerStateHelper,
        direction: WindowDraggingDirection = WindowDraggingDirection.CENTER,
        inputMethod: MotionEventHelper.InputMethod = TOUCH
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val windowBounds = wmHelper.getWindowRegion(this).bounds
        val displayBounds = getDisplayRect(wmHelper)
        // The start-drag point is just to the right of the open-menu button, to make sure we start
        // the drag from the app header.
        val openMenuButtonBounds = getDesktopAppViewByRes(OPEN_MENU_BUTTON).getVisibleBounds()
        assertThat(windowBounds.contains(openMenuButtonBounds)).isTrue()
        val startDraggingPoint =
            Point(/* x= */ openMenuButtonBounds.right + 10, /* y= */ openMenuButtonBounds.centerY())
        val endDraggingPoint =
            when (direction) {
                WindowDraggingDirection.CENTER ->
                    Point(/* x= */ displayBounds.centerX(), /* y= */ displayBounds.centerY())
            }

        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)
        dragWithHoldForTouch(
            motionEventHelper,
            startDraggingPoint.x,
            startDraggingPoint.y,
            endDraggingPoint.x,
            endDraggingPoint.y
        )
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .waitForAndVerify()
        val expectedBounds = Rect(windowBounds)
        expectedBounds.offset(endDraggingPoint.x - startDraggingPoint.x, endDraggingPoint.y - startDraggingPoint.y)
        assertBounds(wmHelper, expectedBounds)
    }

    private fun assertBounds(
        wmHelper: WindowManagerStateHelper,
        expectedBounds: Rect,
        positionTolerance: Int = DRAG_POSITION_TOLERANCE,
    ) {
        val actualBounds = wmHelper.getWindowRegion(this).bounds
        assertThat(actualBounds.width()).isEqualTo(expectedBounds.width())
        assertThat(actualBounds.height()).isEqualTo(expectedBounds.height())
        assertThat(actualBounds.left).isWithin(positionTolerance).of(expectedBounds.left)
        assertThat(actualBounds.top).isWithin(positionTolerance).of(expectedBounds.top)
    }

    /** Drag a window to a snap resize region, found at the left and right edges of the screen. */
    fun dragToSnapResizeRegion(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        context: Context,
        isLeft: Boolean,
        isResizable: Boolean = true,
        inputMethod: MotionEventHelper.InputMethod = TOUCH
    ) {
        val windowRegion = wmHelper.getWindowRegion(innerHelper)
        val windowRect = windowRegion.bounds
        // Set start x-coordinate as center of app header.
        val startX = windowRect.centerX()
        val startY = windowRect.top

        val displayRect = getDisplayRect(wmHelper)

        val endX = if (isLeft) {
            displayRect.left + SNAP_RESIZE_DRAG_INSET
        } else {
            displayRect.right - SNAP_RESIZE_DRAG_INSET
        }
        val endY = displayRect.centerY() / 2

        // drag the window to snap resize
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)
        dragWithHoldForTouch(motionEventHelper, startX, startY, endX, endY)
        if (isResizable) {
            waitAndVerifySnapResize(wmHelper, context, isLeft)
        } else {
            waitAndVerifyNoSnapResize(wmHelper, windowRegion)
        }
    }

    fun dragRight(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        distance: Int,
        inputMethod: MotionEventHelper.InputMethod = TOUCH
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val windowRect = wmHelper.getWindowRegion(innerHelper).bounds
        // Set start x-coordinate as center of app header.
        val startX = windowRect.centerX()
        val startY = windowRect.top

        val endX = startX + distance
        val endY = startY + distance

        // drag the window to to the right by [distance].
        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)
        dragWithHoldForTouch(motionEventHelper, startX, startY, endX, endY)
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .waitForAndVerify()
    }

    private fun getStartCoordinatesForCornerResize(
        windowRect: Rect,
        corner: Corners
    ): Pair<Int, Int> {
        return when (corner) {
            Corners.LEFT_TOP -> Pair(windowRect.left, windowRect.top)
            Corners.RIGHT_TOP -> Pair(windowRect.right, windowRect.top)
            Corners.LEFT_BOTTOM -> Pair(windowRect.left, windowRect.bottom)
            Corners.RIGHT_BOTTOM -> Pair(windowRect.right, windowRect.bottom)
        }
    }

    private fun getStartCoordinatesForEdgeResize(
        windowRect: Rect,
        edge: Edges
    ): Pair<Int, Int> {
        return when (edge) {
            Edges.LEFT -> Pair(windowRect.left, windowRect.bottom / 2)
            Edges.RIGHT -> Pair(windowRect.right, windowRect.bottom / 2)
            Edges.TOP -> Pair(windowRect.right / 2, windowRect.top)
            Edges.BOTTOM -> Pair(windowRect.right / 2, windowRect.bottom)
        }
    }

    /** Exit desktop mode by dragging the app handle to the top drag zone. */
    fun exitDesktopWithDragToTopDragZone(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
    ) {
        dragAppWindowToTopDragZone(wmHelper, device)
        waitForTransitionToFullscreen(wmHelper)
    }

    /** Maximize an app by dragging the app handle to the top drag zone. */
    fun maximizeAppWithDragToTopDragZone(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
    ) {
        dragAppWindowToTopDragZone(wmHelper, device)
    }

    private fun dragAppWindowToTopDragZone(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        inputMethod: MotionEventHelper.InputMethod = TOUCH
    ) {
        val windowRect = wmHelper.getWindowRegion(innerHelper).bounds
        val task = wmHelper.currentState.wmState.getTaskForActivity(innerHelper)
            ?: error("Unable to find task for $innerHelper")
        val startX = task.bounds.centerX()

        val displayRect = getDisplayRect(wmHelper)
        val endX = displayRect.centerX()

        // Use windowRect.top to avoid touching outside of the task bounds.
        val startY = windowRect.top
        val endY = 0 // top of the screen

        // drag the app window to top drag zone
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val motionEventHelper = MotionEventHelper(getInstrumentation(), inputMethod, displayId)
        dragWithHoldForTouch(motionEventHelper, startX, startY, endX, endY)
    }

    /**
     * Performs automated dragging from start to end coordinates. This method should be used for
     * drag operations on windows.
     *
     * The delay is needed for TOUCH because of the logic in [DragDetector]. To let it recognize
     * drag correctly, we need to hold down the finger.
     */
    private fun dragWithHoldForTouch(
        motionEventHelper: MotionEventHelper,
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        steps: Int = DEFAULT_DRAG_STEPS
    ) {
        if (motionEventHelper.inputMethod == TOUCH) {
            motionEventHelper.holdToDrag(startX, startY, endX, endY, steps = steps)
        } else {
            motionEventHelper.drag(startX, startY, endX, endY, steps = steps)
        }
    }

    fun enterDesktopModeViaKeyboard(
        wmHelper: WindowManagerStateHelper,
    ) {
        if (isAnyDesktopWindowVisible(wmHelper)) error("Already in Desktop Mode")

        val keyEventHelper = KeyEventHelper(getInstrumentation())
        keyEventHelper.press(KEYCODE_DPAD_DOWN, META_META_ON or META_CTRL_ON)
        waitForTransitionToFreeform(wmHelper)
    }

    fun exitDesktopModeToFullScreenViaKeyboard(
        wmHelper: WindowManagerStateHelper,
        displayId: Int = DEFAULT_DISPLAY
    ) {
        val keyEventHelper = KeyEventHelper(getInstrumentation())
        keyEventHelper.press(KEYCODE_DPAD_UP, META_META_ON or META_CTRL_ON)
        waitForTransitionToFullscreen(wmHelper, displayId)
    }

    private fun clickAppHandle(wmHelper: WindowManagerStateHelper, device: UiDevice) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val task = wmHelper.currentState.wmState.getTaskForActivity(innerHelper)
            ?: error("Unable to find task for $innerHelper")
        val startX = task.bounds.centerX()
        // Click a little under the top to prevent opening the notification shade.
        val startY = task.bounds.top + 30

        // Click on the app handle coordinates.
        device.click(startX, startY)
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    fun enterDesktopModeFromAppHandleMenu(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        isImmersiveApp: Boolean = false,
    ) {
        if (isAnyDesktopWindowVisible(wmHelper)) error("Already in Desktop Mode")
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        if (isImmersiveApp) {
            val windowRect = wmHelper.getWindowRegion(innerHelper).bounds
            val startX = windowRect.centerX()
            val startY = windowRect.top
            val endY = windowRect.centerY() / 2
            // Swipe down from the top edge of the screen to show the app handle
            device.swipe(startX, startY, startX, endY, 10)
        }
        clickAppHandle(wmHelper, device)

        val pill = getDesktopAppViewByRes(PILL_CONTAINER, displayId)
        val desktopModeButton =
            pill.children?.find { it.resourceName.endsWith(DESKTOP_MODE_BUTTON) }
                ?: error("Unable to find Desktop Mode button")

        desktopModeButton.click()
        waitForTransitionToFreeform(wmHelper)
    }

    fun enterImmersiveMode(wmHelper: WindowManagerStateHelper, device: UiDevice) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val caption = getCaptionForTheApp(wmHelper, device)
        val maximizeButton = getMaximizeButtonForTheApp(caption)
        maximizeButton.longClick()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()

        val buttonResId = IMMERSIVE_BUTTON_IN_MENU
        val layoutMenu = getDesktopAppViewByRes(LAYOUT_MENU, displayId)

        val immersiveButton =
            layoutMenu
                .wait(Until.findObject(By.res(SYSTEMUI_PACKAGE, buttonResId)), TIMEOUT.toMillis())
                ?: error("Unable to find object with resource id $buttonResId")

        immersiveButton.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    /** Exits immersive mode to maximized in desktop window via META+= keyboard shortcut. */
    fun exitImmersiveToDesktopWithKeyboard(wmHelper: WindowManagerStateHelper, targetApp: IComponentMatcher) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val keyEventHelper = KeyEventHelper(getInstrumentation())
        keyEventHelper.press(KEYCODE_EQUALS, META_META_ON)
        wmHelper
            .StateSyncBuilder()
            .withFreeformApp(targetApp, displayId)
            .withAppTransitionIdle(displayId)
            .withTopVisibleApp(targetApp, displayId)
            .withStatusBarVisible()
            .withNavOrTaskBarVisible()
            .waitForAndVerify()
    }

    fun enterSplitScreenFromAppHandleMenu(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        clickAppHandle(wmHelper, device)

        val pill = getDesktopAppViewByRes(PILL_CONTAINER, displayId)
        val splitScreenButton =
            pill.children?.find { it.resourceName.endsWith(SPLIT_SCREEN_BUTTON) }
                ?: error("Unable to find Split Screen button")

        splitScreenButton.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    fun clickOpenMenuButton(wmHelper: WindowManagerStateHelper) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val openMenuButton = getDesktopAppViewByRes(OPEN_MENU_BUTTON, displayId)
        openMenuButton.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    /** Moves the given app to Fullscreen if it isn't already there. */
    fun exitDesktopModeToFullScreenIfNeeded(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
    ) {
        if (isInFullscreenMode(wmHelper)) return
        exitDesktopModeToFullScreenWithDesktopLayoutMenu(wmHelper, device)
    }

    fun exitDesktopModeToFullScreenWithDesktopLayoutMenu(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        if (Flags.enableConsolidatedWindowOptions()) {
            openMaximizeMenu(wmHelper, device)
        } else {
            clickOpenMenuButton(wmHelper)
        }

        val pill = getDesktopAppViewByRes(PILL_CONTAINER, displayId)
        val fullScreenModeButton =
            pill
                .children
                ?.find { it.resourceName.endsWith(FULL_SCREEN_BUTTON) }

        fullScreenModeButton?.click()
        waitForTransitionToFullscreen(wmHelper, displayId)
    }

    fun exitDesktopModeToSplitScreenWithDesktopLayoutMenu(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        if (Flags.enableConsolidatedWindowOptions()) {
            openMaximizeMenu(wmHelper, device)
        } else {
            clickOpenMenuButton(wmHelper)
        }

        val pill = getDesktopAppViewByRes(PILL_CONTAINER, displayId)
        val splitScreenModeButton =
            pill
                .children
                ?.find { it.resourceName.endsWith(SPLIT_SCREEN_BUTTON) }

        splitScreenModeButton?.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    fun restartFromAppHandleMenu(wmHelper: WindowManagerStateHelper) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        clickOpenMenuButton(wmHelper)

        val restartHandleMenu = getDesktopAppViewByRes(RESTART_BUTTON, displayId)
        restartHandleMenu.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()

        val restartDialogConfirmButton =
            getDesktopAppViewByRes(RESTART_DIALOG_RESTART_BUTTON, displayId)
        restartDialogConfirmButton.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    fun moveToNextDisplayViaKeyboard(wmHelper: WindowManagerStateHelper, expectedDisplayId: Int) {
        val initialDisplayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        val keyEventHelper = KeyEventHelper(getInstrumentation())
        keyEventHelper.press(KEYCODE_D, META_META_ON or META_CTRL_ON)
        wmHelper.StateSyncBuilder()
            .withAppTransitionIdle(initialDisplayId)
            .withAppTransitionIdle(expectedDisplayId)
            .waitForAndVerify()

        wmHelper.StateSyncBuilder().apply {
            add("App is on display #$expectedDisplayId") { dump ->
                val display = requireNotNull(dump.wmState.getDisplay(expectedDisplayId)) {
                    "Display $expectedDisplayId not found"
                }
                display.containsActivity(innerHelper)
            }
        }.waitForAndVerify()
    }

    fun clickNewWindowButton(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        clickOpenMenuButton(wmHelper)

        val newWindowButton = device.wait(Until.findObject(By.text("New Window")), TIMEOUT.toMillis())

        newWindowButton.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    fun clickOpenAppInBrowserButton(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        isDesktop: Boolean,
    ) {
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        if (isDesktop) {
            clickOpenMenuButton(wmHelper)
        } else {
            clickAppHandle(wmHelper, device)
        }
        val openInBrowserButton = getDesktopAppViewByRes(OPEN_IN_APP_OR_BROWSER_BUTTON, displayId)
        openInBrowserButton.click()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(displayId).waitForAndVerify()
    }

    /**
     * Opens a specified number of the same application.
     *
     * This method iterates a number of times, defined by the {@code numTasks}, and on each
     * iteration, it launches a new instance of an application.
     *
     * @param wmHelper The helper class that waits until some action (like app opening) is completed.
     * @param numTasks The number of tasks to open from the same application.
     */
    fun openTasks(wmHelper: WindowManagerStateHelper, numTasks: Int) {
        for (i in 0..<numTasks) {
            launchViaIntent(
                wmHelper = wmHelper,
                intent = innerHelper.openAppIntent.apply {
                    addFlags(FLAG_ACTIVITY_MULTIPLE_TASK or FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    fun clickCaption(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
    ) {
        val caption = checkNotNull(getCaptionForTheApp(wmHelper, device)) {
           "Unable to find caption"
        }
        caption.click()
        val displayId = wmHelper.getWindow(innerHelper)?.displayId ?: DEFAULT_DISPLAY
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .withTopVisibleApp(innerHelper, displayId)
            .waitForAndVerify()
    }

    private fun getDesktopAppViewByRes(
        viewResId: String,
        displayId: Int = android.view.Display.DEFAULT_DISPLAY
    ): UiObject2 =
        DeviceHelpers.waitForObj(By.res(SYSTEMUI_PACKAGE, viewResId).displayId(displayId), TIMEOUT)

    private fun getDisplayRect(wmHelper: WindowManagerStateHelper): Rect {
        val window = wmHelper.getWindow(innerHelper)
            ?: error("Unable to find the window for $innerHelper")
        val displayId = window.displayId
        return wmHelper.currentState.wmState.getDisplay(displayId)?.displayRect
            ?: throw IllegalStateException("Display $displayId is null")
    }

    /** Wait for transition to full screen to finish. */
    fun waitForTransitionToFullscreen(
        wmHelper: WindowManagerStateHelper,
        displayId: Int = DEFAULT_DISPLAY,
    ) {
        wmHelper
            .StateSyncBuilder()
            .withFullScreenApp(innerHelper, displayId)
            .withAppTransitionIdle(displayId)
            .waitForAndVerify()
    }

    /** Wait for transition to freeform to finish. */
    fun waitForTransitionToFreeform(
        wmHelper: WindowManagerStateHelper,
        displayId: Int = DEFAULT_DISPLAY,
    ) {
        wmHelper
            .StateSyncBuilder()
            .withWindowSurfaceAppeared(innerHelper, displayId)
            .withFreeformApp(innerHelper, displayId)
            .withAppTransitionIdle(displayId)
            .waitForAndVerify()
    }

    fun launchViaIntentOnDisplay(wmHelper: WindowManagerStateHelper, displayId: Int) {
        innerHelper.launchViaIntent(
            wmHelper = wmHelper,
            options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
        )
    }

    private fun getWindowInsets(context: Context, typeMask: Int): Insets {
        val wm: WindowManager = context.getSystemService(WindowManager::class.java)
            ?: error("Unable to connect to WindowManager service")
        val metricInsets = wm.currentWindowMetrics.windowInsets
        return metricInsets.getInsetsIgnoringVisibility(typeMask)
    }

    // Requirement of DesktopWindowingMode is having a minimum of 1 app in WINDOWING_MODE_FREEFORM.
    private fun isInDesktopWindowingMode(wmHelper: WindowManagerStateHelper) =
        wmHelper.getWindow(innerHelper)?.windowingMode == WINDOWING_MODE_FREEFORM

    private fun isInFullscreenMode(wmHelper: WindowManagerStateHelper) =
        wmHelper.getWindow(innerHelper)?.windowingMode == WINDOWING_MODE_FULLSCREEN

    private fun isAnyDesktopWindowVisible(wmHelper: WindowManagerStateHelper) =
        wmHelper.currentState.wmState.hasFreeformWindow()

    private fun areSnapWindowRegionsMatchingWithinThreshold(
        surfaceRegion: Region, expectedRegion: Region, toLeft: Boolean
    ): Boolean {
        val surfaceBounds = surfaceRegion.bounds
        val expectedBounds = expectedRegion.bounds
        // If snapped to left, right bounds will be cut off by the center divider.
        // Else if snapped to right, the left bounds will be cut off.
        val leftSideMatching: Boolean
        val rightSideMatching: Boolean
        if (toLeft) {
            leftSideMatching = surfaceBounds.left == expectedBounds.left
            rightSideMatching =
                abs(surfaceBounds.right - expectedBounds.right) <=
                        surfaceBounds.right * SNAP_WINDOW_MAX_THRESHOLD_DIFF
        } else {
            leftSideMatching =
                abs(surfaceBounds.left - expectedBounds.left) <=
                        surfaceBounds.left * SNAP_WINDOW_MAX_THRESHOLD_DIFF
            rightSideMatching = surfaceBounds.right == expectedBounds.right
        }

        return surfaceBounds.top == expectedBounds.top &&
                surfaceBounds.bottom == expectedBounds.bottom &&
                leftSideMatching &&
                rightSideMatching
    }

    enum class MaximizeDesktopAppTrigger {
        LAYOUT_MENU,
        DOUBLE_TAP_APP_HEADER,
        KEYBOARD_SHORTCUT,
        MAXIMIZE_BUTTON_IN_MENU
    }

    enum class WindowDraggingDirection {
        CENTER
    }

    enum class SplitDirection {
        LEFT,
        RIGHT
    }

    private companion object {
        val TIMEOUT: Duration = Duration.ofSeconds(5)
        const val SNAP_RESIZE_DRAG_INSET: Int = 5 // inset to avoid dragging to display edge
        const val CAPTION: String = "desktop_mode_caption"
        const val MAXIMIZE_BUTTON_VIEW: String = "maximize_button_view"
        const val LAYOUT_MENU: String = "layout_menu"
        const val CLOSE_BUTTON: String = "close_window"
        const val PILL_CONTAINER: String = "windowing_pill"
        const val DESKTOP_MODE_BUTTON: String = "desktop_button"
        const val SNAP_LEFT_BUTTON: String = "layout_menu_snap_left_button"
        const val SNAP_RIGHT_BUTTON: String = "layout_menu_snap_right_button"
        const val MAXIMIZE_BUTTON_IN_MENU: String = "layout_menu_size_toggle_button"
        const val MINIMIZE_BUTTON_VIEW: String = "minimize_window"
        const val HEADER_EMPTY_VIEW: String = "caption_handle"
        const val OPEN_MENU_BUTTON: String = "open_menu_button"
        const val RESTART_BUTTON: String = "handle_menu_restart_button"
        const val RESTART_DIALOG_RESTART_BUTTON: String = "letterbox_restart_dialog_restart_button"
        const val FULL_SCREEN_BUTTON: String = "fullscreen_button"
        const val SPLIT_SCREEN_BUTTON: String = "split_screen_button"
        const val IMMERSIVE_BUTTON_IN_MENU: String = "layout_menu_immersive_toggle_button"
        const val OPEN_IN_APP_OR_BROWSER_BUTTON: String = "open_in_app_or_browser_button"
        val caption: BySelector
            get() = By.res(SYSTEMUI_PACKAGE, CAPTION)

        // In DesktopMode, window snap can be done with just a single window. In this case, the
        // divider tiling between left and right window won't be shown, and hence its states are not
        // obtainable in test.
        // As the test should just focus on ensuring window goes to one side of the screen, an
        // acceptable approach is to ensure snapped window still fills > 95% of either side of the
        // screen.
        const val SNAP_WINDOW_MAX_THRESHOLD_DIFF = 0.05

        const val DRAG_POSITION_TOLERANCE: Int = 10
        const val DEFAULT_DRAG_STEPS: Int = 100
    }
}
