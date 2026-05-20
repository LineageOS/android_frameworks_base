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

package com.android.test.input

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.platform.test.annotations.DisabledOnRavenwood
import android.view.DragEvent
import android.view.DragEvent.ACTION_DRAG_ENDED
import android.view.DragEvent.ACTION_DRAG_ENTERED
import android.view.DragEvent.ACTION_DRAG_LOCATION
import android.view.DragEvent.ACTION_DRAG_STARTED
import android.view.DragEvent.ACTION_DROP
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.cts.input.BlockingQueueEventVerifier
import com.android.cts.input.EvdevInputEventCodes
import com.android.cts.input.EvdevInputEventCodes.Companion.BTN_LEFT
import com.android.cts.input.InputDeviceAssociationByDescriptor
import com.android.cts.input.UinputAbsoluteMouse
import com.android.cts.input.UinputKeyboard
import com.android.cts.input.VirtualDisplayActivityScenario
import com.android.cts.input.inputeventmatchers.withKeyAction
import com.android.cts.input.inputeventmatchers.withMotionAction
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.BlockingQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** Instrumentation test for Drag and Drop functionality. */
@RunWith(AndroidJUnit4::class)
@DisabledOnRavenwood(
    blockedBy = [Activity::class],
    reason = "Launching activities with ActivityScenarioRule is unsupported",
)
class DragDropTest {
    companion object {
        private const val TAG = "DragDropTest"
        private const val TIMEOUT_MS = 2000L
        private const val MT_SLOT = 0

        private val sClipDescription = ClipDescription("TestLabel", arrayOf("text/plain"))
        private val sClipData = ClipData(sClipDescription, ClipData.Item("TestText"))
        private val sLocalState = Any()

        private val META_TO_KEYCODE =
            mapOf(
                KeyEvent.META_SHIFT_LEFT_ON or
                    KeyEvent.META_SHIFT_ON to
                    EvdevInputEventCodes.KEY_LEFTSHIFT,
                KeyEvent.META_ALT_LEFT_ON or
                    KeyEvent.META_ALT_ON to
                    EvdevInputEventCodes.KEY_LEFTALT,
                KeyEvent.META_META_LEFT_ON or
                    KeyEvent.META_META_ON to
                    EvdevInputEventCodes.KEY_LEFTMETA,
            )
    }

    private lateinit var instrumentation: Instrumentation
    private lateinit var uiAutomation: UiAutomation
    private lateinit var activity: DragDropActivity
    private lateinit var verifier: BlockingQueueEventVerifier

    private lateinit var draggableListener: BlockingDragEventListener
    private lateinit var dropTargetListener: BlockingDragEventListener

    private lateinit var displayManager: DisplayManager

    @get:Rule val testName = TestName()
    @get:Rule
    val virtualDisplayActivity = VirtualDisplayActivityScenario.Rule<DragDropActivity>(testName)

    /** A View.OnDragListener that stores received DragEvents in a BlockingQueue. */
    class BlockingDragEventListener(private val name: String) : View.OnDragListener {
        private val events: BlockingQueue<DragEvent> = LinkedBlockingQueue()

        override fun onDrag(v: View, event: DragEvent): Boolean {
            events.offer(DragEvent.obtain(event))
            return true
        }

        /** Asserts that the given drag event matches the expected parameters */
        fun assertDragEvent(
            expectedAction: Int,
            expectedX: Float,
            expectedY: Float,
            expectedResult: Boolean,
            expectedSource: Int,
            expectedMetaState: Int,
        ) {
            val event = pollEvent(TIMEOUT_MS)
            try {
                val tolerance = 0.1f
                assertWithMessage("DragEvent action mismatch")
                    .that(event.action)
                    .isEqualTo(expectedAction)

                // The X and Y coordinates are only valid for {@link DragEvent#ACTION_DRAG_STARTED},
                // {@link DragEvent#ACTION_DRAG_LOCATION}, and {@link DragEvent#ACTION_DROP}
                // according to the {@link DragEvent} API.
                if (expectedAction == ACTION_DRAG_STARTED ||
                    expectedAction == ACTION_DRAG_LOCATION ||
                    expectedAction == ACTION_DROP) {
                    assertWithMessage("DragEvent X coordinate mismatch")
                        .that(event.x)
                        .isWithin(tolerance)
                        .of(expectedX)
                    assertWithMessage("DragEvent Y coordinate mismatch")
                        .that(event.y)
                        .isWithin(tolerance)
                        .of(expectedY)
                }
                assertWithMessage("DragEvent result flag mismatch")
                    .that(event.result)
                    .isEqualTo(expectedResult)
                assertWithMessage("DragEvent input source mismatch")
                    .that(event.inputSource)
                    .isEqualTo(expectedSource)
                assertWithMessage("DragEvent meta state mismatch")
                    .that(event.metaState)
                    .isEqualTo(expectedMetaState)
            } finally {
                event.recycle()
            }
        }

        fun assertNoMoreEvents() {
            val event = events.poll(100, TimeUnit.MILLISECONDS)
            assertWithMessage("$name: Expected no more events, but got $event").that(event).isNull()
        }

        private fun pollEvent(timeoutMs: Long): DragEvent {
            val event = events.poll(timeoutMs, TimeUnit.MILLISECONDS)
            assertWithMessage("$name: Timeout waiting for drag event").that(event).isNotNull()
            return event!!
        }
    }

    @Before
    fun setUp() {
        instrumentation = InstrumentationRegistry.getInstrumentation()
        uiAutomation = instrumentation.uiAutomation
        displayManager = instrumentation.context.getSystemService(DisplayManager::class.java)

        draggableListener = BlockingDragEventListener("Draggable")
        dropTargetListener = BlockingDragEventListener("DropTarget")

        activity = virtualDisplayActivity.activity
        verifier = activity.inputEventVerifier

        instrumentation.runOnMainSync {
            activity.findViewById<View>(R.id.draggable_view).setOnDragListener(draggableListener)
            activity.findViewById<View>(R.id.drop_target_view).setOnDragListener(dropTargetListener)
        }
    }

    @After
    fun tearDown() {
        draggableListener.assertNoMoreEvents()
        dropTargetListener.assertNoMoreEvents()
        verifier.assertNoEvents()
    }

    @Test
    fun testDragDrop_validateSourceMeta() {
        val source = InputDevice.SOURCE_MOUSE
        // It seems the system will always attach the generic SHIFT_ON (1) flag
        // alongside the specific SHIFT_LEFT_ON (64) flag. Expect the combined
        // bitmask (65).
        val initialMetaState = KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_ON
        val moveMetaState = KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_ON

        UinputKeyboard(instrumentation).use { keyboard ->
            displayAssociation(keyboard.deviceId, virtualDisplayActivity.displayId).use {
                val display = displayManager.getDisplay(virtualDisplayActivity.displayId)
                UinputAbsoluteMouse(instrumentation, display).use { mouse ->
                        val draggableView = activity.findViewById<View>(R.id.draggable_view)
                        val draggableCenter = getCoords(R.id.draggable_view)
                        val dropTargetCenter = getCoords(R.id.drop_target_view)
                        val dropTargetOrigin = getViewLocationOnScreen(R.id.drop_target_view)

                        // IMPORTANT: To ensure UinputAbsoluteMouse is treated as a mouse rather
                        // than a trackpad, we MUST explicitly inject BTN_TOOL_MOUSE. Otherwise,
                        // the absolute coordinates will be lost and converted into relative ones.
                        mouse.sendBtn(EvdevInputEventCodes.BTN_TOOL_MOUSE, true)
                        mouse.sendDown(MT_SLOT, draggableCenter)
                        mouse.sync()
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_ENTER))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_MOVE))

                        pressKeys(initialMetaState, keyboard)

                        mouse.sendBtn(BTN_LEFT, isDown = true)
                        mouse.sync()
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_EXIT))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_DOWN))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_BUTTON_PRESS))

                        startDrag(draggableView)

                        // After startDragAndDrop is called, the Window Manager creates a new,
                        // invisible "drag window" to handle the ongoing gesture. The touch pointer
                        // stream is transferred to this new window, and the original window
                        // (where the drag originated) receives an ACTION_CANCEL MotionEvent to
                        // indicate it will no longer receive events for this pointer.
                        // Subsequent pointer movements generate DragEvents (e.g.,
                        // ACTION_DRAG_STARTED, ACTION_DRAG_LOCATION, ACTION_DROP), which are
                        // dispatched to the relevant OnDragListeners rather than being sent as
                        // MotionEvents to the original window's dispatchTouchEvent.
                        verifier.assertReceivedMotion(withMotionAction(MotionEvent.ACTION_CANCEL))

                        val startXInDraggable = draggableView.width.toFloat() / 2
                        val startYInDraggable = draggableView.height.toFloat() / 2
                        val startXInTarget = draggableCenter.x.toFloat() - dropTargetOrigin.x
                        val startYInTarget = draggableCenter.y.toFloat() - dropTargetOrigin.y

                        // Both views get DRAG_STARTED
                        draggableListener.assertDragEvent(
                            ACTION_DRAG_STARTED,
                            startXInDraggable,
                            startYInDraggable,
                            expectedResult = false,
                            source,
                            initialMetaState,
                        )
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_STARTED,
                            startXInTarget,
                            startYInTarget,
                            expectedResult = false,
                            source,
                            initialMetaState,
                        )

                        releaseKeys(initialMetaState, keyboard)
                        pressKeys(moveMetaState, keyboard)

                        mouse.sendMove(MT_SLOT, dropTargetCenter)
                        mouse.sync()

                        val expectedX = dropTargetCenter.x.toFloat() - dropTargetOrigin.x
                        val expectedY = dropTargetCenter.y.toFloat() - dropTargetOrigin.y

                        // Check for ENTERED and LOCATION drag actions
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_ENTERED,
                            expectedX = 0f,
                            expectedY = 0f,
                            expectedResult = false,
                            source,
                            moveMetaState,
                        )
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_LOCATION,
                            expectedX,
                            expectedY,
                            expectedResult = false,
                            source,
                            moveMetaState,
                        )

                        mouse.sendBtn(BTN_LEFT, isDown = false)
                        mouse.sync()

                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_ENTER))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_MOVE))

                        releaseKeys(moveMetaState, keyboard)

                        dropTargetListener.assertDragEvent(
                            ACTION_DROP,
                            expectedX,
                            expectedY,
                            expectedResult = false,
                            source,
                            moveMetaState,
                        )

                        draggableListener.assertDragEvent(
                            ACTION_DRAG_ENDED,
                            expectedX = 0f,
                            expectedY = 0f,
                            expectedResult = true,
                            source,
                            moveMetaState,
                        )
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_ENDED,
                            expectedX = 0f,
                            expectedY = 0f,
                            expectedResult = true,
                            source,
                            moveMetaState,
                        )

                        draggableListener.assertNoMoreEvents()
                        dropTargetListener.assertNoMoreEvents()

                        mouse.sendUp(MT_SLOT)
                        mouse.sendBtn(EvdevInputEventCodes.BTN_TOOL_MOUSE, false)
                        mouse.sync()
                        // Consume the final HOVER_EXIT event triggered by the removal of the
                        // mouse pointer
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_EXIT))
                }
            }
        }
    }

    @Test
    fun testDragDrop_cancelled() {
        val source = InputDevice.SOURCE_MOUSE
        // It seems the system will always attach the generic SHIFT_ON (1) flag
        // alongside the specific SHIFT_LEFT_ON (64) flag. Expect the combined
        // bitmask (65).
        val initialMetaState = KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_ON
        val moveMetaState = KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_ON

        UinputKeyboard(instrumentation).use { keyboard ->
            displayAssociation(keyboard.deviceId, virtualDisplayActivity.displayId).use {
                val display = displayManager.getDisplay(virtualDisplayActivity.displayId)
                UinputAbsoluteMouse(instrumentation, display).use { mouse ->
                        val draggableView = activity.findViewById<View>(R.id.draggable_view)
                        val draggableCenter = getCoords(R.id.draggable_view)
                        val dropTargetCenter = getCoords(R.id.drop_target_view)
                        val dropTargetOrigin = getViewLocationOnScreen(R.id.drop_target_view)

                        // IMPORTANT: To ensure UinputAbsoluteMouse is treated as a mouse rather
                        // than a trackpad, we MUST explicitly inject BTN_TOOL_MOUSE. Otherwise,
                        // the absolute coordinates will be lost and converted into relative ones.
                        mouse.sendBtn(EvdevInputEventCodes.BTN_TOOL_MOUSE, true)
                        mouse.sendDown(MT_SLOT, draggableCenter)
                        mouse.sync()
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_ENTER))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_MOVE))

                        pressKeys(initialMetaState, keyboard)

                        mouse.sendBtn(BTN_LEFT, isDown = true)
                        mouse.sync()
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_EXIT))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_DOWN))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_BUTTON_PRESS))

                        startDrag(draggableView)
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_CANCEL))

                        val startXInDraggable = draggableView.width.toFloat() / 2
                        val startYInDraggable = draggableView.height.toFloat() / 2
                        val startXInTarget = draggableCenter.x.toFloat() - dropTargetOrigin.x
                        val startYInTarget = draggableCenter.y.toFloat() - dropTargetOrigin.y

                        // Both views get DRAG_STARTED
                        draggableListener.assertDragEvent(
                            ACTION_DRAG_STARTED,
                            startXInDraggable,
                            startYInDraggable,
                            expectedResult = false,
                            source,
                            initialMetaState,
                        )
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_STARTED,
                            startXInTarget,
                            startYInTarget,
                            expectedResult = false,
                            source,
                            initialMetaState,
                        )

                        releaseKeys(initialMetaState, keyboard)
                        pressKeys(moveMetaState, keyboard)

                        mouse.sendMove(MT_SLOT, dropTargetCenter)
                        mouse.sync()

                        val expectedX = dropTargetCenter.x.toFloat() - dropTargetOrigin.x
                        val expectedY = dropTargetCenter.y.toFloat() - dropTargetOrigin.y

                        // Check for ENTERED and LOCATION drag actions
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_ENTERED,
                            expectedX = 0f,
                            expectedY = 0f,
                            expectedResult = false,
                            source,
                            moveMetaState,
                        )
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_LOCATION,
                            expectedX,
                            expectedY,
                            expectedResult = false,
                            source,
                            moveMetaState,
                        )

                        cancelDrag(draggableView)

                        // Passing 0 for X/Y here because assertDragEvent ignores coordinates
                        // for ACTION_DRAG_ENDED. Per the DragEvent API, coordinates are only
                        // valid/defined for drag actions STARTED, LOCATION and DROP.
                        val cancelX = 0f
                        val cancelY = 0f

                        // Usually for a drag and drop cancellation, we would expect to receive the
                        // moveMetaState. However, because we are canceling the drag
                        // programmatically via View.cancelDragAndDrop(), this call bypasses the
                        // InputDispatcher and therefore does not update the final meta state.
                        // TODO(b/498965998): Expect moveMetaState once the bug is fixed
                        draggableListener.assertDragEvent(
                            ACTION_DRAG_ENDED,
                            cancelX,
                            cancelY,
                            expectedResult = false,
                            source,
                            initialMetaState,
                        )
                        dropTargetListener.assertDragEvent(
                            ACTION_DRAG_ENDED,
                            cancelX,
                            cancelY,
                            expectedResult = false,
                            source,
                            initialMetaState,
                        )

                        draggableListener.assertNoMoreEvents()
                        dropTargetListener.assertNoMoreEvents()

                        // Release the mouse button while the display association is still active
                        mouse.sendBtn(BTN_LEFT, isDown = false)
                        mouse.sync()
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_ENTER))
                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_MOVE))

                        mouse.sendUp(MT_SLOT)
                        mouse.sendBtn(EvdevInputEventCodes.BTN_TOOL_MOUSE, false)
                        mouse.sync()

                        verifier.assertReceivedMotion(
                            withMotionAction(MotionEvent.ACTION_HOVER_EXIT))

                        // We must explicitly release any held modifier keys before destroying the
                        // mouse device. If a modifier key is still down when the mouse is closed,
                        // InputDispatcher may synthesize an extra ACTION_UP event during the
                        // subsequent input reconfiguration to prevent stuck keys. This unexpected
                        // event would cause the test verifier to fail in tearDown().
                        releaseKeys(moveMetaState, keyboard)
                }
            }
        }
    }

    private fun pressKeys(metaState: Int, keyboard: UinputKeyboard) {
        for ((metaBit, keyCode) in META_TO_KEYCODE) {
            if (metaState and metaBit != 0) {
                keyboard.injectKeyDown(keyCode)
                verifier.assertReceivedKey(withKeyAction(KeyEvent.ACTION_DOWN))
            }
        }
        uiAutomation.syncInputTransactions()
    }

    private fun releaseKeys(metaState: Int, keyboard: UinputKeyboard) {
        for ((metaBit, keyCode) in META_TO_KEYCODE) {
            if (metaState and metaBit != 0) {
                keyboard.injectKeyUp(keyCode)
                verifier.assertReceivedKey(withKeyAction(KeyEvent.ACTION_UP))
            }
        }
    }

    private fun displayAssociation(deviceId: Int, displayId: Int) =
        InputDeviceAssociationByDescriptor.Associator(instrumentation)
            .associate(deviceId, displayManager.getDisplay(displayId))

    private fun startDrag(draggableView: View) {
        instrumentation.runOnMainSync {
            assertWithMessage("Couldn't start drag").that(
                draggableView.startDragAndDrop(
                    sClipData,
                    View.DragShadowBuilder(draggableView),
                    sLocalState,
                    0,
                )
            ).isTrue()
        }
    }

    private fun cancelDrag(draggableView: View) {
        instrumentation.runOnMainSync { draggableView.cancelDragAndDrop() }
    }

    private fun getCoords(viewId: Int): Point {
        val view = activity.findViewById<View>(viewId)
        val pos = getViewLocationOnScreen(viewId)
        return Point(pos.x + view.width / 2, pos.y + view.height / 2)
    }

    private fun getViewLocationOnScreen(viewId: Int): Point {
        val pos = IntArray(2)
        activity.findViewById<View>(viewId).getLocationOnScreen(pos)
        return Point(pos[0], pos[1])
    }

    /** Activity used for drag and drop testing. */
    class DragDropActivity : Activity() {
        private val inputEvents: BlockingQueue<InputEvent> = LinkedBlockingQueue()
        val inputEventVerifier = BlockingQueueEventVerifier(inputEvents)

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(R.layout.drag_drop_activity)
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            inputEvents.offer(MotionEvent.obtain(ev))
            return super.dispatchTouchEvent(ev)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            // Only capture the initial press and release, ignore auto-repeats
            if (event.repeatCount == 0) {
                inputEvents.offer(KeyEvent.obtain(event))
            }
            return super.dispatchKeyEvent(event)
        }

        override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
            inputEvents.offer(MotionEvent.obtain(ev))
            return super.dispatchGenericMotionEvent(ev)
        }
    }
}
