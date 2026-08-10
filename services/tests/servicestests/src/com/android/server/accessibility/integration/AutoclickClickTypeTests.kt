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
package com.android.server.accessibility.integration

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES
import android.graphics.Point
import android.os.Bundle
import android.provider.Settings
import android.view.Display.DEFAULT_DISPLAY
import android.view.GestureDetector
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import com.android.compatibility.common.util.SettingsStateChangerRule
import kotlin.test.assertEquals
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.desktop.DesktopMouseTestRule
import platform.test.desktop.LogicalDisplayPointPx

@RunWith(AndroidJUnit4::class)
class AutoclickClickTypeTests {

    @Rule(order = 0)
    @JvmField
    val activityScenarioRule: ActivityScenarioRule<TestClickActivity> =
        ActivityScenarioRule(TestClickActivity::class.java)

    @Rule(order = 1)
    @JvmField
    val autoclickEnabledSettingRule: SettingsStateChangerRule =
        SettingsStateChangerRule(
            InstrumentationRegistry.getInstrumentation().context,
            Settings.Secure.ACCESSIBILITY_AUTOCLICK_ENABLED,
            "1"
        )

    @Rule(order = 2)
    @JvmField
    val desktopMouseTestRule = DesktopMouseTestRule()
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()

    private lateinit var uiDevice: UiDevice
    private lateinit var testClickButton: Button

    @Before
    fun setup() {
        Configurator.getInstance().setUiAutomationFlags(FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        uiDevice = UiDevice.getInstance(instrumentation)

        activityScenarioRule.scenario.onActivity { activity ->
            testClickButton = activity.findViewById(TEST_BUTTON_ID)
        }

        initiateAutoclickPanel(
            InstrumentationRegistry.getInstrumentation().context, uiDevice, desktopMouseTestRule
        )
    }

    private fun getViewCenter(view: View): Pair<Int, Int> {
        val xOnScreen = view.locationOnScreen[0]
        val yOnScreen = view.locationOnScreen[1]
        val centerX = xOnScreen + (view.width / 2)
        val centerY = yOnScreen + (view.height / 2)
        return Pair(centerX, centerY)
    }

    // Move the mouse to the center of the view
    private fun moveMouseToView(view: View) {
        val (centerX, centerY) = getViewCenter(view)
        desktopMouseTestRule.move(LogicalDisplayPointPx(DEFAULT_DISPLAY, centerX, centerY))
        lastMousePos = Point(centerX, centerY)
    }

    // Move the mouse a given distance away from the center of the view.
    private fun moveMouseAwayFromView(view: View, deltaX: Int, deltaY: Int) {
        val (centerX, centerY) = getViewCenter(view)
        desktopMouseTestRule.move(
            LogicalDisplayPointPx(DEFAULT_DISPLAY, centerX + deltaX, centerY + deltaY)
        )
        lastMousePos = Point(centerX + deltaX, centerY + deltaY)
    }

    private var lastMousePos: Point? = null

    private fun moveMouseToScrollButton(resourceId: String) {
        val scrollButton = findObject(uiDevice, By.res(resourceId))

        // The Autoclick scroll panel draws multiple directional hover-buttons around
        // a center EXIT button.
        // Because DesktopMouseTestRule.move() simulates a real human dragging a cursor
        // across the screen
        // (rather than instantly teleporting), drawing a straight diagonal line between two buttons
        // will often sweep the cursor directly over the center EXIT button or
        // adjacent directional buttons.
        // Even a millisecond transit across the EXIT button instantly closes the
        // panel, ruining the test.
        //
        // To fix this, we build a safe "roundabout" path. We mathematically locate the 4 tiny empty
        // spaces ("gaps") resting between the directional arrows and the center EXIT button.
        // By anchoring waypoints inside these 4 gaps, the mouse navigates smoothly
        // around the center EXIT button in a U-shape without accidentally
        // triggering any hover boundaries!

        // Retrieve the bounds of the panel buttons to define our safe inner gaps
        val leftBtn = findObject(uiDevice, By.res(SCROLL_LEFT_BUTTON_LAYOUT_ID))
        val rightBtn = findObject(uiDevice, By.res(SCROLL_RIGHT_BUTTON_LAYOUT_ID))
        val upBtn = findObject(uiDevice, By.res(SCROLL_UP_BUTTON_LAYOUT_ID))
        val downBtn = findObject(uiDevice, By.res(SCROLL_DOWN_BUTTON_LAYOUT_ID))
        val exitBtn = findObject(uiDevice, By.res(SCROLL_EXIT_BUTTON_LAYOUT_ID))

        // Create safe waypoints directly in the center of the 4 interior gaps
        val cornerTopLeft = Point(
            (leftBtn.visibleBounds.right + exitBtn.visibleBounds.left) / 2,
            (upBtn.visibleBounds.bottom + exitBtn.visibleBounds.top) / 2
        )
        val cornerTopRight = Point(
            (rightBtn.visibleBounds.left + exitBtn.visibleBounds.right) / 2,
            (upBtn.visibleBounds.bottom + exitBtn.visibleBounds.top) / 2
        )
        val cornerBottomLeft = Point(
            (leftBtn.visibleBounds.right + exitBtn.visibleBounds.left) / 2,
            (downBtn.visibleBounds.top + exitBtn.visibleBounds.bottom) / 2
        )
        val cornerBottomRight = Point(
            (rightBtn.visibleBounds.left + exitBtn.visibleBounds.right) / 2,
            (downBtn.visibleBounds.top + exitBtn.visibleBounds.bottom) / 2
        )

        val corners = listOf(cornerTopLeft, cornerTopRight, cornerBottomLeft, cornerBottomRight)

        val target = scrollButton.visibleCenter

        // If we don't have a last position, assume we are starting from the test click button center
        val start = lastMousePos ?: run {
            val (sx, sy) = getViewCenter(testClickButton)
            Point(sx, sy)
        }

        val getClosestCorner = { point: Point ->
            corners.minByOrNull { c ->
                val dx = (c.x - point.x).toLong()
                val dy = (c.y - point.y).toLong()
                dx * dx + dy * dy
            } ?: corners[0]
        }

        // 1. Get off the starting button by jumping to the closest safe gap
        val bestStartCorner = getClosestCorner(start)
        desktopMouseTestRule.move(
            LogicalDisplayPointPx(
                DEFAULT_DISPLAY,
                bestStartCorner.x,
                bestStartCorner.y
            )
        )

        // 2. Identify the gap closest to our final button destination
        val bestTargetCorner = getClosestCorner(target)

        // 3. Drive across safely: if we need to cross the panel diagonally, we hug the perimeter to
        // avoid dragging across the center EXIT button. (e.g. TL -> TR, instead of TL -> BR)
        if (bestStartCorner == cornerTopLeft && bestTargetCorner == cornerBottomRight) {
            desktopMouseTestRule.move(
                LogicalDisplayPointPx(
                    DEFAULT_DISPLAY,
                    cornerTopRight.x,
                    cornerTopRight.y
                )
            )
        } else if (bestStartCorner == cornerBottomRight && bestTargetCorner == cornerTopLeft) {
            desktopMouseTestRule.move(
                LogicalDisplayPointPx(
                    DEFAULT_DISPLAY,
                    cornerBottomLeft.x,
                    cornerBottomLeft.y
                )
            )
        } else if (bestStartCorner == cornerTopRight && bestTargetCorner == cornerBottomLeft) {
            desktopMouseTestRule.move(
                LogicalDisplayPointPx(
                    DEFAULT_DISPLAY,
                    cornerTopLeft.x,
                    cornerTopLeft.y
                )
            )
        } else if (bestStartCorner == cornerBottomLeft && bestTargetCorner == cornerTopRight) {
            desktopMouseTestRule.move(
                LogicalDisplayPointPx(
                    DEFAULT_DISPLAY,
                    cornerBottomRight.x,
                    cornerBottomRight.y
                )
            )
        }

        // 4. Move to the target safe corner
        desktopMouseTestRule.move(
            LogicalDisplayPointPx(
                DEFAULT_DISPLAY,
                bestTargetCorner.x,
                bestTargetCorner.y
            )
        )

        // 5. Finally, plunge directly from the safe gap into the target button itself
        desktopMouseTestRule.move(LogicalDisplayPointPx(DEFAULT_DISPLAY, target.x, target.y))

        lastMousePos = target
    }

    @Test
    fun performLeftClick_buttonReflectsClickType() {
        changeClickType(uiDevice, desktopMouseTestRule, LEFT_CLICK_BUTTON_LAYOUT_ID)
        moveMouseToView(testClickButton)

        waitAndAssert {
            testClickButton.text == LEFT_CLICK_TEXT
        }
    }

    @Test
    fun performDoubleClick_buttonReflectsClickType() {
        changeClickType(uiDevice, desktopMouseTestRule, DOUBLE_CLICK_BUTTON_LAYOUT_ID)
        moveMouseToView(testClickButton)

        waitAndAssert {
            testClickButton.text == DOUBLE_CLICK_TEXT
        }
    }

    @Test
    fun performRightClick_buttonReflectsClickType() {
        changeClickType(uiDevice, desktopMouseTestRule, RIGHT_CLICK_BUTTON_LAYOUT_ID)
        moveMouseToView(testClickButton)

        waitAndAssert {
            testClickButton.text == RIGHT_CLICK_TEXT
        }
    }

    @Test
    fun performLongPress_buttonReflectsClickType() {
        changeClickType(uiDevice, desktopMouseTestRule, LONG_PRESS_BUTTON_LAYOUT_ID)
        moveMouseToView(testClickButton)

        waitAndAssert {
            testClickButton.text == LONG_PRESS_TEXT
        }
    }

    @Test
    fun performDrag_buttonReflectsClickType() {
        val (testClickButtonInitialX, testClickButtonInitialY) = getViewCenter(testClickButton)

        changeClickType(uiDevice, desktopMouseTestRule, DRAG_CLICK_BUTTON_LAYOUT_ID)
        moveMouseToView(testClickButton)

        // Wait until the button detects a long press, this confirms the initial drag click has
        // completed.
        waitAndAssert {
            testClickButton.text == LONG_PRESS_TEXT
        }

        val dragDistanceX = 50
        val dragDistanceY = 100
        moveMouseAwayFromView(testClickButton, dragDistanceX, dragDistanceY)

        // Wait for the click type to switch back to left click which signals the drag is done.
        findObject(uiDevice, By.res(LEFT_CLICK_BUTTON_LAYOUT_ID))

        // Use a small tolerance when verifying the new button location to account for the autoclick
        // default slop.
        val (testClickButtonCurrentX, testClickButtonCurrentY) = getViewCenter(testClickButton)
        assertEquals(
            testClickButtonCurrentX.toDouble(),
            (testClickButtonInitialX + dragDistanceX).toDouble(),
            20.0
        )
        assertEquals(
            testClickButtonCurrentY.toDouble(),
            (testClickButtonInitialY + dragDistanceY).toDouble(),
            20.0
        )
    }

    @Test
    fun performScroll_buttonReflectsClickType() {
        changeClickType(uiDevice, desktopMouseTestRule, SCROLL_BUTTON_LAYOUT_ID)
        moveMouseToView(testClickButton)

        // Scroll to each button in this order to prevent the exit button from being inadvertently
        // hovered.
        moveMouseToScrollButton(SCROLL_RIGHT_BUTTON_LAYOUT_ID)
        waitAndAssert {
            testClickButton.text == SCROLL_RIGHT_TEXT
        }

        moveMouseToScrollButton(SCROLL_UP_BUTTON_LAYOUT_ID)
        waitAndAssert {
            testClickButton.text == SCROLL_UP_TEXT
        }

        moveMouseToScrollButton(SCROLL_LEFT_BUTTON_LAYOUT_ID)
        waitAndAssert {
            testClickButton.text == SCROLL_LEFT_TEXT
        }

        moveMouseToScrollButton(SCROLL_DOWN_BUTTON_LAYOUT_ID)
        waitAndAssert {
            testClickButton.text == SCROLL_DOWN_TEXT
        }

        // Close the scroll panel.
        moveMouseToScrollButton(SCROLL_EXIT_BUTTON_LAYOUT_ID)
        waitAndAssert {
            uiDevice.findObject(By.res(SCROLL_EXIT_BUTTON_LAYOUT_ID)) == null
        }
    }

    // Test activity responsible for receiving clicks and updating its UI depending on the click
    // type.
    class TestClickActivity : Activity() {
        private lateinit var gestureDetector: GestureDetector
        private var initialX = 0f
        private var initialY = 0f

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val contentLayout = LinearLayout(this)
            contentLayout.setOrientation(LinearLayout.VERTICAL)

            val testButton = Button(this)
            testButton.id = TEST_BUTTON_ID

            gestureDetector =
                GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        testButton.text = DOUBLE_CLICK_TEXT
                        return true
                    }
                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                        testButton.text = LEFT_CLICK_TEXT
                        return true
                    }

                    override fun onLongPress(e: MotionEvent) {
                        testButton.text = LONG_PRESS_TEXT
                    }
                })

            testButton.setOnTouchListener { view, event ->
                // Move the button when drag detected.
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        // Store offset from touch point to buttons's top-left corner.
                        initialX = event.rawX - view.x
                        initialY = event.rawY - view.y
                    }

                    MotionEvent.ACTION_MOVE -> {
                        // Set button's new position directly based on mouse's
                        // raw position and initial offset.
                        view.x = event.rawX - initialX
                        view.y = event.rawY - initialY
                    }
                }

                gestureDetector.onTouchEvent(event)
            }

            // Right click and scroll listener.
            val genericMotionListener = View.OnGenericMotionListener { _, motionEvent ->
                if (motionEvent.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    if (motionEvent.action == MotionEvent.ACTION_SCROLL) {
                        val vScroll = motionEvent.getAxisValue(MotionEvent.AXIS_VSCROLL, 0)
                        val hScroll = motionEvent.getAxisValue(MotionEvent.AXIS_HSCROLL, 0)

                        if (vScroll > 0) {
                            testButton.text = SCROLL_UP_TEXT
                        } else if (vScroll < 0) {
                            testButton.text = SCROLL_DOWN_TEXT
                        } else if (hScroll > 0) {
                            testButton.text = SCROLL_LEFT_TEXT
                        } else if (hScroll < 0) {
                            testButton.text = SCROLL_RIGHT_TEXT
                        }
                        true
                    } else if (motionEvent.action == MotionEvent.ACTION_BUTTON_PRESS
                            && motionEvent.actionButton == MotionEvent.BUTTON_SECONDARY) {
                        testButton.text = RIGHT_CLICK_TEXT
                        true
                    }
                }
                false
            }
            testButton.setOnGenericMotionListener(genericMotionListener)

            contentLayout.addView(testButton)
            setContentView(contentLayout)
        }
    }

    private companion object {
        private val TEST_BUTTON_ID = View.generateViewId()

        // Button text.
        private val LEFT_CLICK_TEXT = "Left Clicked!"
        private val DOUBLE_CLICK_TEXT = "Double Clicked!"
        private val RIGHT_CLICK_TEXT = "Right Clicked!"
        private val LONG_PRESS_TEXT = "Long Press Clicked!"
        private val SCROLL_UP_TEXT = "Scrolled Up!"
        private val SCROLL_DOWN_TEXT = "Scrolled Down!"
        private val SCROLL_LEFT_TEXT = "Scrolled Left!"
        private val SCROLL_RIGHT_TEXT = "Scrolled Right!"

        @BeforeClass
        @JvmStatic
        fun setupBeforeClass() {
            // Disables showing an SDK version dialog to prevent it from interfering with the test.
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("setprop debug.wm.disable_deprecated_target_sdk_dialog 1")
                .close()
        }

        @AfterClass
        @JvmStatic
        fun teardownAfterClass() {
            // Wait for the Autoclick panel to be closed.
            waitAndAssert {
                UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                    .findObject(By.res(AUTOCLICK_PANEL_ID)) == null
            }

            // Re-enable SDK version dialog.
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("setprop debug.wm.disable_deprecated_target_sdk_dialog 0")
                .close()
        }
    }
}
