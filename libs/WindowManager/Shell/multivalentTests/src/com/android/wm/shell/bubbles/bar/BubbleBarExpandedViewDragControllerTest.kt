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
package com.android.wm.shell.bubbles.bar

import android.animation.AnimatorTestRule
import android.content.Context
import android.content.Intent
import android.graphics.Insets
import android.graphics.Rect
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.LayoutInflater
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.android.wm.shell.Flags
import com.android.wm.shell.R
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleExpandedViewManager
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleTaskView
import com.android.wm.shell.common.TestShellExecutor
import com.android.wm.shell.shared.bubbles.DeviceConfig
import com.android.wm.shell.shared.bubbles.DismissView
import com.android.wm.shell.shared.bubbles.DragZone
import com.android.wm.shell.shared.bubbles.DragZoneFactory
import com.android.wm.shell.shared.bubbles.DragZoneFactory.SplitScreenModeChecker.SplitScreenMode
import com.android.wm.shell.shared.bubbles.DraggedObject
import com.android.wm.shell.shared.bubbles.DropTargetManager
import com.android.wm.shell.shared.bubbles.DropTargetManager.DragZoneChangedListener
import com.android.wm.shell.shared.bubbles.FakeBubbleFeatureConfig
import com.android.wm.shell.taskview.TaskView
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class BubbleBarExpandedViewDragControllerTest {

    @get:Rule val setFlagsRule = SetFlagsRule()
    @get:Rule val animatorTestRule = AnimatorTestRule(this)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val listener = TestDragListener()
    private val mainExecutor = TestShellExecutor()
    private lateinit var animationHelper: BubbleBarAnimationHelper
    private val positioner = mock<BubblePositioner>()
    private val container = FrameLayout(context)
    private val dragListener = TestDragZoneChangedListener()
    private val dropTargetManager = DropTargetManager(context, container, dragListener)
    private val dragZoneFactory = createDragZoneFactory()
    private lateinit var expandedView: BubbleBarExpandedView
    private lateinit var dismissView: DismissView
    private lateinit var controller: BubbleBarExpandedViewDragController

    private val mockTaskView = mock<TaskView>()
    private val directExecutor = Executor { it.run() }
    private val mockBubbleController = mock<BubbleController>()
    private lateinit var bubbleTaskView: BubbleTaskView
    private val mockManager = mock<BubbleExpandedViewManager>()
    private lateinit var bubble: Bubble

    @Before
    fun setUp() {
        expandedView =
            LayoutInflater.from(context)
                .inflate(R.layout.bubble_bar_expanded_view, null, false /* attachToRoot */)
                as BubbleBarExpandedView
        expandedView.mFeatureConfig = FakeBubbleFeatureConfig()

        whenever(mockTaskView.height).thenReturn(1000)
        whenever(mockTaskView.width).thenReturn(500)
        bubbleTaskView = BubbleTaskView(mockTaskView, directExecutor, mockBubbleController)

        val intent = Intent().apply { `package` = "com.example.app" }
        val user = UserHandle.of(0)
        bubble = Bubble.createAppBubble(intent, user, null /* icon */)
        dismissView = DismissView(context)

        animationHelper = BubbleBarAnimationHelper(context, positioner, mainExecutor)

        controller =
            BubbleBarExpandedViewDragController(
                context,
                expandedView,
                dismissView,
                animationHelper,
                positioner,
                dropTargetManager,
                dragZoneFactory,
                listener,
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnDown_doesNotStartDrag() {
        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        assertThat(dragListener.onInitialDragZoneSetCalled()).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnMove_dxBelowThreshold_doesNotStartDrag() {
        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        sendTouch(MotionEvent.ACTION_MOVE, 110f, 100f)
        assertThat(dragListener.onInitialDragZoneSetCalled()).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnMove_dxAboveThreshold_startsDrag() {
        getInstrumentation().runOnMainSync {
            sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
            sendTouch(MotionEvent.ACTION_MOVE, 200f, 100f)
        }
        assertThat(dragListener.onInitialDragZoneSetCalled()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnMove_swipeDownThenHorizontalMove_startsDrag() {
        getInstrumentation().runOnMainSync {
            sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
            sendTouch(MotionEvent.ACTION_MOVE, 100f, 120f)
            sendTouch(MotionEvent.ACTION_MOVE, 200f, 120f)
        }
        assertThat(controller.isDragged).isTrue()
        assertThat(dragListener.onInitialDragZoneSetCalled()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnMove_swipeDown_updatesTranslationAndClip() {
        expandedView.initialize(
            mockManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )

        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 200f)

        assertThat(expandedView.translationY).isEqualTo(100f)

        assertThat(expandedView.swipeDownClip).isEqualTo(100)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnMove_swipeDown_overswipe_resists() {
        expandedView.initialize(
            mockManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )

        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        // Swipe down by 300f, which is more than threshold (150f)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 400f)

        // Gesture path is 300f
        // Translation should be less than 300f
        assertThat(expandedView.translationY).isLessThan(300f)
        // Clip should also be less than 300
        assertThat(expandedView.swipeDownClip).isLessThan(300)

        // And it should be at least the threshold (150f)
        assertThat(expandedView.translationY).isAtLeast(150f)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnUp_swipeDown_insufficientDistance_restores() {
        expandedView.initialize(
            mockManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )

        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        // Swipe down by 50f, which is less than threshold (150f)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 150f)

        assertThat(expandedView.translationY).isEqualTo(50f)
        assertThat(expandedView.swipeDownClip).isEqualTo(50)

        // Release touch on main thread to allow animation to start
        getInstrumentation().runOnMainSync { sendTouch(MotionEvent.ACTION_UP, 100f, 150f) }

        // Wait for animation to finish on main thread
        getInstrumentation().runOnMainSync { animatorTestRule.advanceTimeBy(1000) }

        // Should be restored to 0
        assertThat(expandedView.translationY).isEqualTo(0f)
        assertThat(expandedView.swipeDownClip).isEqualTo(0)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnUp_noDrag_swipeDownDistance_triggersSwipeDown() {
        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 150f)
        sendTouch(MotionEvent.ACTION_UP, 100f, 150f)
        assertThat(listener.isOnSwipeDownCalled()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnUp_swipeDown_preservesTranslationAndClip() {
        expandedView.initialize(
            mockManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )

        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 200f)

        assertThat(expandedView.translationY).isEqualTo(100f)
        assertThat(expandedView.swipeDownClip).isEqualTo(100)

        getInstrumentation().runOnMainSync { sendTouch(MotionEvent.ACTION_UP, 100f, 200f) }

        // Verify that translation and clip are NOT reset
        assertThat(expandedView.translationY).isEqualTo(100f)
        assertThat(expandedView.swipeDownClip).isEqualTo(100)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnUp_noDrag_swipeDownVelocity_triggersSwipeDown() {
        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 110f, eventTime = 10)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 150f, eventTime = 20)
        sendTouch(MotionEvent.ACTION_UP, 100f, 150f, eventTime = 30)
        assertThat(listener.isOnSwipeDownCalled()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_SWIPE_DOWN_TO_COLLAPSE)
    fun testOnUp_noDrag_swipeDownDistanceNotCompleted_swipeDownNotTriggered() {
        sendTouch(MotionEvent.ACTION_DOWN, 100f, 100f)
        sendTouch(MotionEvent.ACTION_MOVE, 100f, 150f)
        assertThat(listener.isOnSwipeDownCalled()).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN, Flags.FLAG_ENABLE_BUBBLE_ANYTHING)
    fun testOnUp_dragToFullscreen_flagEnabled_skipsAnimateToRestPosition() {
        val mockAnimationHelper = mock<BubbleBarAnimationHelper>()
        val customDragZoneFactory =
            createDragZoneFactory(
                deviceConfig =
                    DeviceConfig(
                        isLargeScreen = true,
                        isSmallTablet = true,
                        isLandscape = true,
                        isRtl = false,
                        windowBounds = Rect(0, 0, 1000, 2000),
                        insets = Insets.of(0, 0, 0, 0),
                    )
            )
        controller =
            BubbleBarExpandedViewDragController(
                context,
                expandedView,
                dismissView,
                mockAnimationHelper,
                positioner,
                dropTargetManager,
                customDragZoneFactory,
                listener,
            )

        getInstrumentation().runOnMainSync {
            sendTouch(MotionEvent.ACTION_DOWN, 500f, 100f)
            sendTouch(MotionEvent.ACTION_MOVE, 600f, 20f)
        }

        assertThat(controller.isDragged).isTrue()
        assertThat(dropTargetManager.currentDragZone).isInstanceOf(DragZone.FullScreen::class.java)

        getInstrumentation().runOnMainSync { sendTouch(MotionEvent.ACTION_UP, 600f, 20f) }

        verify(mockAnimationHelper, never()).animateToRestPosition()
        assertThat(controller.isDragged).isFalse()
    }

    private fun sendTouch(action: Int, x: Float, y: Float, eventTime: Long = 0) {
        val event = MotionEvent.obtain(0, eventTime, action, x, y, 0)
        expandedView.handleView.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun createDragZoneFactory(
        factoryContext: Context = context,
        deviceConfig: DeviceConfig =
            DeviceConfig(
                isLargeScreen = true,
                isSmallTablet = true,
                isLandscape = true,
                isRtl = false,
                windowBounds = Rect(),
                insets = Insets.of(0, 0, 0, 0),
            ),
        bubbleBarPropertiesProvider: DragZoneFactory.BubbleBarPropertiesProvider =
            object : DragZoneFactory.BubbleBarPropertiesProvider {
                override fun getHeight() = 60

                override fun getWidth() = 90

                override fun getBottomPadding() = 20
            },
    ): DragZoneFactory {
        return DragZoneFactory(
            factoryContext,
            deviceConfig,
            { SplitScreenMode.UNSUPPORTED },
            { false },
            bubbleBarPropertiesProvider,
        )
    }

    private class TestDragListener : BubbleBarExpandedViewDragController.DragListener {

        private var onSwipeDownCallsCounter = 0

        override fun onReleased(inDismiss: Boolean) {}

        override fun onSwipeDown() {
            onSwipeDownCallsCounter++
        }

        fun isOnSwipeDownCalled() = onSwipeDownCallsCounter > 0
    }

    private class TestDragZoneChangedListener : DragZoneChangedListener {

        private val initialDragZones = mutableListOf<DragZone?>()
        private val dragEndZones = mutableListOf<DragZone?>()
        private val dragZoneChanged = mutableListOf<Triple<DraggedObject, DragZone?, DragZone?>>()

        override fun onInitialDragZoneSet(dragZone: DragZone?) {
            initialDragZones.add(dragZone)
        }

        override fun onDragZoneChanged(
            draggedObject: DraggedObject,
            from: DragZone?,
            to: DragZone?,
        ) {
            dragZoneChanged.add(Triple(draggedObject, from, to))
        }

        override fun onDragEnded(zone: DragZone?) {
            dragEndZones.add(zone)
        }

        fun onInitialDragZoneSetCalled() = initialDragZones.isNotEmpty()
    }
}
