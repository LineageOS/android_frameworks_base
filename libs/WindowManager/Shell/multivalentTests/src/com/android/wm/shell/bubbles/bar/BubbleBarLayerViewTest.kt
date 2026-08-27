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

package com.android.wm.shell.bubbles.bar

import android.animation.AnimatorTestRule
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Insets
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.UserManager
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.IWindowManager
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.android.internal.logging.InstanceIdSequence
import com.android.internal.logging.testing.UiEventLoggerFake
import com.android.internal.protolog.ProtoLog
import com.android.internal.statusbar.IStatusBarService
import com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN
import com.android.wm.shell.R
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleDataRepository
import com.android.wm.shell.bubbles.BubbleExpandedViewManager
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleResizabilityChecker
import com.android.wm.shell.bubbles.Bubbles
import com.android.wm.shell.bubbles.Bubbles.SysuiProxy
import com.android.wm.shell.bubbles.FakeBubbleAppInfoProvider
import com.android.wm.shell.bubbles.FakeBubbleExpandedViewManager
import com.android.wm.shell.bubbles.FakeBubbleFactory
import com.android.wm.shell.bubbles.FakeBubbleTaskViewFactory
import com.android.wm.shell.bubbles.FakeBubbleViewInfoTaskFactory
import com.android.wm.shell.bubbles.UiEventSubject.Companion.assertThat
import com.android.wm.shell.bubbles.animation.AnimatableScaleMatrix
import com.android.wm.shell.bubbles.logging.BubbleLogger
import com.android.wm.shell.bubbles.logging.BubbleSessionTracker
import com.android.wm.shell.bubbles.logging.BubbleSessionTrackerImpl
import com.android.wm.shell.bubbles.storage.BubblePersistentRepository
import com.android.wm.shell.bubbles.transitions.BubbleTransitions
import com.android.wm.shell.bubbles.user.data.FakeBubbleUserResolver
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayImeController
import com.android.wm.shell.common.DisplayInsetsController
import com.android.wm.shell.common.FloatingContentCoordinator
import com.android.wm.shell.common.HomeIntentProvider
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.common.TaskStackListenerImpl
import com.android.wm.shell.common.TestShellExecutor
import com.android.wm.shell.shared.TransactionPool
import com.android.wm.shell.shared.animation.PhysicsAnimatorTestUtils
import com.android.wm.shell.shared.bubbles.BubbleBarLocation
import com.android.wm.shell.shared.bubbles.BubbleBarUpdate
import com.android.wm.shell.shared.bubbles.BubbleConstants.BUBBLE_BAR_EXPANDED_SCRIM_ALPHA
import com.android.wm.shell.shared.bubbles.DeviceConfig
import com.android.wm.shell.shared.bubbles.DragZone
import com.android.wm.shell.shared.bubbles.DragZoneFactory
import com.android.wm.shell.shared.bubbles.DragZoneFactory.SplitScreenModeChecker.SplitScreenMode
import com.android.wm.shell.shared.bubbles.DraggedObject
import com.android.wm.shell.shared.bubbles.FakeBubbleFeatureConfig
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [BubbleBarLayerView] */
@SmallTest
@RunWith(AndroidJUnit4::class)
class BubbleBarLayerViewTest {
    companion object {
        const val SCREEN_WIDTH = 2000
        const val SCREEN_HEIGHT = 1000
    }

    @get:Rule val setFlagsRule = SetFlagsRule()

    @get:Rule val animatorTestRule: AnimatorTestRule = AnimatorTestRule(this)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val bubbleHelper = mock<BubbleHelper>()
    private lateinit var bubbleFeatureConfig: FakeBubbleFeatureConfig

    private lateinit var bubbleBarLayerView: BubbleBarLayerView
    private lateinit var uiEventLoggerFake: UiEventLoggerFake
    private lateinit var bubbleController: BubbleController
    private lateinit var bubblePositioner: BubblePositioner
    private lateinit var expandedViewManager: BubbleExpandedViewManager
    private lateinit var mainExecutor: TestShellExecutor
    private lateinit var bgExecutor: TestShellExecutor
    private lateinit var bubbleLogger: BubbleLogger
    private lateinit var testBubblesList: MutableList<Bubble>
    private lateinit var bubbleData: BubbleData
    private lateinit var dragZoneFactory: DragZoneFactory
    private lateinit var sessionTracker: BubbleSessionTracker
    private lateinit var bubbleStateListener: FakeBubbleStateListener
    private lateinit var bubbleViewInfoTaskFactory: FakeBubbleViewInfoTaskFactory

    @Before
    fun setUp() {
        ProtoLog.REQUIRE_PROTOLOGTOOL = false
        ProtoLog.init()
        PhysicsAnimatorTestUtils.prepareForTest()

        uiEventLoggerFake = UiEventLoggerFake()
        bubbleLogger = BubbleLogger(uiEventLoggerFake)

        bubbleFeatureConfig = FakeBubbleFeatureConfig()

        val instanceIdSequence = InstanceIdSequence(/* instanceIdMax= */ 10)
        sessionTracker = BubbleSessionTrackerImpl(instanceIdSequence, bubbleLogger)

        mainExecutor = TestShellExecutor()
        bgExecutor = TestShellExecutor()

        val windowManager = context.getSystemService(WindowManager::class.java)

        bubblePositioner = BubblePositioner(context, windowManager, bubbleFeatureConfig)
        bubblePositioner.setShowingInBubbleBar(true)
        val deviceConfig =
            DeviceConfig(
                windowBounds = Rect(0, 0, SCREEN_WIDTH, SCREEN_HEIGHT),
                isLargeScreen = true,
                isSmallTablet = false,
                isLandscape = true,
                isRtl = false,
                insets = Insets.of(10, 20, 30, 40),
            )
        bubblePositioner.update(deviceConfig)

        testBubblesList = mutableListOf()
        bubbleData =
            mock<BubbleData> {
                on { bubbles } doReturn testBubblesList
                on { hasBubbles() } doReturn testBubblesList.isNotEmpty()
                on { initialStateForBubbleBar } doReturn BubbleBarUpdate()
            }

        val bubbleBarPropertiesProvider =
            object : DragZoneFactory.BubbleBarPropertiesProvider {
                override fun getHeight() = 60

                override fun getWidth() = 90

                override fun getBottomPadding() = 20
            }
        dragZoneFactory =
            DragZoneFactory(
                context,
                deviceConfig,
                { SplitScreenMode.UNSUPPORTED },
                { false },
                bubbleBarPropertiesProvider,
            )

        bubbleViewInfoTaskFactory =
            FakeBubbleViewInfoTaskFactory(
                bubblePositioner,
                FakeBubbleAppInfoProvider(),
                mainExecutor,
                bgExecutor,
                FakeBubbleUserResolver(),
            )

        val realController =
            createBubbleController(
                bubbleData,
                windowManager,
                bubbleLogger,
                bubblePositioner,
                mainExecutor,
                bgExecutor,
            )
        bubbleController = spy(realController)
        val mockProxy = mock<SysuiProxy>()
        bubbleController.asBubbles().setSysuiProxy(mockProxy)
        whenever(bubbleController.sysuiProxy).doReturn(mockProxy)
        bubbleStateListener = FakeBubbleStateListener()
        bubbleController.registerBubbleStateListener(bubbleStateListener)
        bubbleController.setLauncherHasBubbleBar(true)
        // Flush so that proxy gets set
        mainExecutor.flushAll()

        val mockAccessibilityManager = mock<AccessibilityManager>()
        whenever(mockAccessibilityManager.isEnabled).thenReturn(false)
        whenever(mockAccessibilityManager.isTouchExplorationEnabled).thenReturn(false)
        val spyContext = spy(context)
        whenever(spyContext.getSystemService(AccessibilityManager::class.java))
            .thenReturn(mockAccessibilityManager)

        bubbleBarLayerView =
            BubbleBarLayerView(
                spyContext,
                bubbleController,
                bubbleData,
                bubbleFeatureConfig,
                bubbleLogger,
                mainExecutor,
            )

        expandedViewManager =
            FakeBubbleExpandedViewManager(bubbleHelper, bubbleBar = true, expanded = true)
    }

    @After
    fun tearDown() {
        PhysicsAnimatorTestUtils.tearDown()
        getInstrumentation().waitForIdleSync()
    }

    private fun createBubbleController(
        bubbleData: BubbleData,
        windowManager: WindowManager?,
        bubbleLogger: BubbleLogger,
        bubblePositioner: BubblePositioner,
        mainExecutor: TestShellExecutor,
        bgExecutor: TestShellExecutor,
    ): BubbleController {
        val shellInit = ShellInit(mainExecutor)
        val shellCommandHandler = ShellCommandHandler()
        val shellController =
            ShellController(
                context,
                shellInit,
                shellCommandHandler,
                mock<DisplayInsetsController>(),
                mock<UserManager>(),
                mainExecutor,
            )
        val surfaceSynchronizer = { obj: Runnable -> obj.run() }

        val bubbleDataRepository =
            BubbleDataRepository(
                mock<LauncherApps>(),
                mainExecutor,
                BubblePersistentRepository(context),
            )

        return BubbleController(
            context,
            shellInit,
            shellCommandHandler,
            shellController,
            bubbleData,
            surfaceSynchronizer,
            FloatingContentCoordinator(),
            bubbleDataRepository,
            mock<BubbleTransitions>(),
            mock<IStatusBarService>(),
            windowManager,
            mock<DisplayInsetsController>(),
            mock<DisplayImeController>(),
            mock<UserManager>(),
            mock<LauncherApps>(),
            bubbleLogger,
            mock<TaskStackListenerImpl>(),
            mock<ShellTaskOrganizer>(),
            bubblePositioner,
            mock<DisplayController>(),
            null,
            null,
            mainExecutor,
            mock<Handler>(),
            bgExecutor,
            mock<TaskViewTransitions>(),
            mock<Transitions>(),
            SyncTransactionQueue(TransactionPool(), mainExecutor),
            mock<IWindowManager>(),
            BubbleResizabilityChecker(),
            HomeIntentProvider(context),
            { Optional.empty() },
            Optional.empty(),
            { false },
            sessionTracker,
            bubbleViewInfoTaskFactory,
            bubbleHelper,
            bubbleFeatureConfig,
        )
    }

    @Test
    fun showExpandedView() {
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isTrue()

        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isFalse()

        // Scrim, dismiss view and expanded view
        assertThat(bubbleBarLayerView.childCount).isEqualTo(3)
        assertThat(bubbleBarLayerView.getChildAt(2)).isEqualTo(bubble.bubbleBarExpandedView)
    }

    @Test
    fun twoBubbles_dismissActiveBubble_newBubbleShown() {
        val firstBubble = createBubble("first")
        val secondBubble = createBubble("second")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(firstBubble) }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isTrue()

        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isFalse()

        getInstrumentation().runOnMainSync { bubbleBarLayerView.removeBubble(firstBubble) {} }
        // Expanded view is removed when bubble is removed
        assertThat(firstBubble.bubbleBarExpandedView).isNull()

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(secondBubble) }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(secondBubble)).isTrue()

        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(secondBubble)).isFalse()

        assertThat(bubbleBarLayerView.children.count { it is BubbleBarExpandedView }).isEqualTo(1)
        assertThat(bubbleBarLayerView.children.last()).isEqualTo(secondBubble.bubbleBarExpandedView)
    }

    @Test
    fun twoBubbles_switchBubbles_newBubbleShown() {
        val firstBubble = createBubble("first")
        val secondBubble = createBubble("second")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(firstBubble) }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isTrue()

        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isFalse()

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(secondBubble) }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isTrue()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(secondBubble)).isTrue()

        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isFalse()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(secondBubble)).isFalse()

        assertThat(bubbleBarLayerView.children.count { it is BubbleBarExpandedView }).isEqualTo(1)
        assertThat(bubbleBarLayerView.children.last()).isEqualTo(secondBubble.bubbleBarExpandedView)
    }

    @Test
    fun twoBubbles_removeBubbleInTransition_skipCollapse() {
        val firstBubble = createBubble("first")
        val secondBubble = createBubble("second")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(firstBubble) }
        waitForExpandedViewAnimation()

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(secondBubble) }
        waitForExpandedViewAnimation()

        firstBubble.currentTransition = object : BubbleTransitions.BubbleTransition {}

        getInstrumentation().runOnMainSync { bubbleBarLayerView.removeBubble(firstBubble) {} }

        assertThat(bubbleBarLayerView.isExpanded).isTrue()
    }

    @Test
    fun testEventLogging_dismissExpandedViewViaDrag() {
        val bubble = createBubble("first")
        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        assertThat(bubbleBarLayerView.findViewById<View>(R.id.bubble_bar_handle_view)).isNotNull()

        bubbleBarLayerView.dragController?.dragListener?.onReleased(true)

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_DISMISSED_DRAG_EXP_VIEW.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @Test
    fun testEventLogging_dragExpandedViewLeft() {
        val bubble = createBubble("first")
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.RIGHT

        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.showExpandedView(bubble)
            bubble.bubbleBarExpandedView!!.onContentVisibilityChanged(true /* visible */)
        }
        waitForExpandedViewAnimation()

        val handleView = bubbleBarLayerView.findViewById<View>(R.id.bubble_bar_handle_view)
        assertThat(handleView).isNotNull()

        val dragZones =
            dragZoneFactory.createSortedDragZones(
                DraggedObject.ExpandedView(BubbleBarLocation.RIGHT)
            )
        val rightDragZone = dragZones.filterIsInstance<DragZone.Bubble.Right>().first()
        val rightPoint =
            PointF(
                rightDragZone.bounds.rect.centerX().toFloat(),
                rightDragZone.bounds.rect.centerY().toFloat(),
            )
        val leftDragZone = dragZones.filterIsInstance<DragZone.Bubble.Left>().first()
        val leftPoint =
            PointF(
                leftDragZone.bounds.rect.centerX().toFloat(),
                leftDragZone.bounds.rect.centerY().toFloat(),
            )

        // Drag from right to left
        handleView.dispatchTouchEvent(0L, MotionEvent.ACTION_DOWN, rightPoint)
        handleView.dispatchTouchEvent(10L, MotionEvent.ACTION_MOVE, leftPoint)
        handleView.dispatchTouchEvent(20L, MotionEvent.ACTION_UP, leftPoint)

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_MOVED_LEFT_DRAG_EXP_VIEW.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @Test
    fun testEventLogging_dragExpandedViewRight() {
        val bubble = createBubble("first")
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT

        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.showExpandedView(bubble)
            bubble.bubbleBarExpandedView!!.onContentVisibilityChanged(true /* visible */)
        }
        waitForExpandedViewAnimation()

        val handleView = bubbleBarLayerView.findViewById<View>(R.id.bubble_bar_handle_view)
        assertThat(handleView).isNotNull()

        val dragZones =
            dragZoneFactory.createSortedDragZones(
                DraggedObject.ExpandedView(BubbleBarLocation.LEFT)
            )
        val rightDragZone = dragZones.filterIsInstance<DragZone.Bubble.Right>().first()
        val rightPoint =
            PointF(
                rightDragZone.bounds.rect.centerX().toFloat(),
                rightDragZone.bounds.rect.centerY().toFloat(),
            )
        val leftDragZone = dragZones.filterIsInstance<DragZone.Bubble.Left>().first()
        val leftPoint =
            PointF(
                leftDragZone.bounds.rect.centerX().toFloat(),
                leftDragZone.bounds.rect.centerY().toFloat(),
            )

        // Drag from left to right
        handleView.dispatchTouchEvent(0L, MotionEvent.ACTION_DOWN, leftPoint)
        handleView.dispatchTouchEvent(10L, MotionEvent.ACTION_MOVE, rightPoint)
        handleView.dispatchTouchEvent(20L, MotionEvent.ACTION_UP, rightPoint)

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_MOVED_RIGHT_DRAG_EXP_VIEW.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    @Test
    fun testEventLogging_moveToFullscreen() {
        val bubble = createBubble("first")
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.RIGHT

        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.showExpandedView(bubble)
            bubble.bubbleBarExpandedView!!.onContentVisibilityChanged(true /* visible */)
        }
        waitForExpandedViewAnimation()

        val handleView = bubbleBarLayerView.findViewById<View>(R.id.bubble_bar_handle_view)
        assertThat(handleView).isNotNull()

        val dragZones =
            dragZoneFactory.createSortedDragZones(
                DraggedObject.ExpandedView(BubbleBarLocation.RIGHT)
            )
        val rightDragZone = dragZones.filterIsInstance<DragZone.Bubble.Right>().first()
        val rightPoint =
            PointF(
                rightDragZone.bounds.rect.centerX().toFloat(),
                rightDragZone.bounds.rect.centerY().toFloat(),
            )
        val fullscreenDragZone = dragZones.filterIsInstance<DragZone.FullScreen>().first()
        val fullscreenPoint =
            PointF(
                fullscreenDragZone.bounds.rect.centerX().toFloat(),
                fullscreenDragZone.bounds.rect.centerY().toFloat(),
            )

        // Drag from right to fullscreen
        handleView.dispatchTouchEvent(0L, MotionEvent.ACTION_DOWN, rightPoint)
        handleView.dispatchTouchEvent(10L, MotionEvent.ACTION_MOVE, fullscreenPoint)
        handleView.dispatchTouchEvent(20L, MotionEvent.ACTION_UP, fullscreenPoint)

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_TRANSIT_TO_FULLSCREEN_EXPANDED_VIEW_DRAG.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @Test
    fun dragExpandedViewRight_shouldUpdateBubbleBarLocation() {
        val bubble = createBubble("first")
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT

        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.showExpandedView(bubble)
            bubble.bubbleBarExpandedView!!.onContentVisibilityChanged(true /* visible */)
        }
        waitForExpandedViewAnimation()

        val handleView = bubbleBarLayerView.findViewById<View>(R.id.bubble_bar_handle_view)
        assertThat(handleView).isNotNull()

        val dragZones =
            dragZoneFactory.createSortedDragZones(
                DraggedObject.ExpandedView(BubbleBarLocation.LEFT)
            )
        val rightDragZone = dragZones.filterIsInstance<DragZone.Bubble.Right>().first().bounds.rect
        val rightPoint = PointF(rightDragZone.exactCenterX(), rightDragZone.exactCenterY())
        val leftDragZone = dragZones.filterIsInstance<DragZone.Bubble.Left>().first().bounds.rect
        val leftPoint = PointF(leftDragZone.exactCenterX(), leftDragZone.exactCenterY())

        // Drag from left to right
        handleView.dispatchTouchEvent(0L, MotionEvent.ACTION_DOWN, leftPoint)
        handleView.dispatchTouchEvent(10L, MotionEvent.ACTION_MOVE, rightPoint)
        handleView.dispatchTouchEvent(20L, MotionEvent.ACTION_UP, rightPoint)

        assertThat(bubblePositioner.bubbleBarLocation).isEqualTo(BubbleBarLocation.RIGHT)
        assertThat(bubbleStateListener.bubbleBarLocation).isEqualTo(BubbleBarLocation.RIGHT)
    }

    @Test
    fun dragExpandedViewToRight_thenToDismiss_shouldNotUpdateBubbleBarLocation() {
        val bubble = createBubble("first")
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT

        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.showExpandedView(bubble)
            bubble.bubbleBarExpandedView!!.onContentVisibilityChanged(true /* visible */)
        }
        waitForExpandedViewAnimation()

        val handleView = bubbleBarLayerView.findViewById<View>(R.id.bubble_bar_handle_view)
        assertThat(handleView).isNotNull()

        val dragZones =
            dragZoneFactory.createSortedDragZones(
                DraggedObject.ExpandedView(BubbleBarLocation.LEFT)
            )
        val rightDragZone = dragZones.filterIsInstance<DragZone.Bubble.Right>().first().bounds.rect
        val rightPoint = PointF(rightDragZone.exactCenterX(), rightDragZone.exactCenterY())
        val leftDragZone = dragZones.filterIsInstance<DragZone.Bubble.Left>().first().bounds.rect
        val leftPoint = PointF(leftDragZone.exactCenterX(), leftDragZone.exactCenterY())
        val dismissZone = dragZones.filterIsInstance<DragZone.Dismiss>().first().bounds
        val dismissPoint = PointF(dismissZone.x.toFloat(), dismissZone.y.toFloat())

        // Drag from left to right then to dismiss
        handleView.dispatchTouchEvent(0L, MotionEvent.ACTION_DOWN, leftPoint)
        handleView.dispatchTouchEvent(10L, MotionEvent.ACTION_MOVE, rightPoint)
        handleView.dispatchTouchEvent(20L, MotionEvent.ACTION_MOVE, dismissPoint)
        handleView.dispatchTouchEvent(30L, MotionEvent.ACTION_UP, dismissPoint)

        assertThat(bubblePositioner.bubbleBarLocation).isEqualTo(BubbleBarLocation.LEFT)
        // since we dragged to dismiss, the bubble bar location should not be updated
        assertThat(bubbleStateListener.bubbleBarLocation).isNull()
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    @Test
    fun dragExpandedViewToRight_thenToFullscreen_shouldNotUpdateBubbleBarLocation() {
        val bubble = createBubble("bubble")
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT

        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.showExpandedView(bubble)
            bubble.bubbleBarExpandedView!!.onContentVisibilityChanged(true /* visible */)
        }
        waitForExpandedViewAnimation()

        val handleView = bubbleBarLayerView.findViewById<View>(R.id.bubble_bar_handle_view)
        assertThat(handleView).isNotNull()

        val dragZones =
            dragZoneFactory.createSortedDragZones(
                DraggedObject.ExpandedView(BubbleBarLocation.LEFT)
            )
        val rightDragZone = dragZones.filterIsInstance<DragZone.Bubble.Right>().first().bounds.rect
        val rightPoint = PointF(rightDragZone.exactCenterX(), rightDragZone.exactCenterY())
        val leftDragZone = dragZones.filterIsInstance<DragZone.Bubble.Left>().first().bounds.rect
        val leftPoint = PointF(leftDragZone.exactCenterX(), leftDragZone.exactCenterY())
        val fullscreenZone = dragZones.filterIsInstance<DragZone.FullScreen>().first().bounds.rect
        val fullscreenPoint = PointF(fullscreenZone.exactCenterX(), fullscreenZone.exactCenterY())

        // Drag from left to right then to dismiss
        handleView.dispatchTouchEvent(0L, MotionEvent.ACTION_DOWN, leftPoint)
        handleView.dispatchTouchEvent(10L, MotionEvent.ACTION_MOVE, rightPoint)
        handleView.dispatchTouchEvent(20L, MotionEvent.ACTION_MOVE, fullscreenPoint)
        handleView.dispatchTouchEvent(30L, MotionEvent.ACTION_UP, fullscreenPoint)

        assertThat(bubblePositioner.bubbleBarLocation).isEqualTo(BubbleBarLocation.LEFT)
        // since we dragged to fullscreen, the bubble bar location should not be updated
        assertThat(bubbleStateListener.bubbleBarLocation).isNull()
    }

    @Test
    fun testClickOutsideBubble_collapsesBubble() {
        bubbleFeatureConfig.isPinningEnabled = false
        val bblv =
            BubbleBarLayerView(
                context,
                bubbleController,
                bubbleData,
                bubbleFeatureConfig,
                bubbleLogger,
                mainExecutor,
            )
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bblv.showExpandedView(bubble) }
        waitForExpandedViewAnimation()
        assertThat(bblv.isExpanded).isTrue()

        // Clicks outside the bubble should collapse the bubble when pinning is disabled.
        getInstrumentation().runOnMainSync { bblv.performClick() }

        // Note: Because BubbleData is mocked, the callback loop via BubbleController to notify
        // listeners (which would then visually collapse the layer view) is incomplete. Instead,
        // verify that the view successfully dispatched the intent to collapse.
        verify(bubbleData).setExpanded(false)
    }

    @Test
    fun testClickOutsideBubble_pinnedBubble_doesNothing() {
        bubbleFeatureConfig.isPinningEnabled = true
        val bblv =
            BubbleBarLayerView(
                context,
                bubbleController,
                bubbleData,
                bubbleFeatureConfig,
                bubbleLogger,
                mainExecutor,
            )
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bblv.showExpandedView(bubble) }
        waitForExpandedViewAnimation()
        assertThat(bblv.isExpanded).isTrue()

        // Clicks outside the bubble should not collapse the bubble when pinning is enabled.
        getInstrumentation().runOnMainSync { bblv.performClick() }

        // Verify the intent to collapse was NOT dispatched.
        verify(bubbleData, org.mockito.kotlin.never()).setExpanded(false)
    }

    @Test
    fun testUpdateExpandedView_updateLocation() {
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.RIGHT
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        waitForExpandedViewAnimation()

        val previousX = bubble.bubbleBarExpandedView!!.x

        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT
        getInstrumentation().runOnMainSync { bubbleBarLayerView.updateExpandedView() }

        assertThat(bubble.bubbleBarExpandedView!!.x).isNotEqualTo(previousX)
    }

    @Test
    fun testUpdatedExpandedView_updateLocation_skipWhileAnimating() {
        bubblePositioner.bubbleBarLocation = BubbleBarLocation.RIGHT
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        waitForExpandedViewAnimation()

        val previousX = bubble.bubbleBarExpandedView!!.x
        bubble.bubbleBarExpandedView!!.isAnimating = true

        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT
        getInstrumentation().runOnMainSync { bubbleBarLayerView.updateExpandedView() }

        // Expanded view is not updated while animating
        assertThat(bubble.bubbleBarExpandedView!!.x).isEqualTo(previousX)
    }

    @Test
    fun testSwitchBubblesQuickly() {
        val firstBubble = createBubble("first")
        val secondBubble = createBubble("second")
        val thirdBubble = createBubble("third")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(firstBubble) }
        waitForExpandedViewAnimation()

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(secondBubble) }
        waitForExpandedViewAnimation()

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(thirdBubble) }
        waitForExpandedViewAnimation()

        // Switch from 3rd -> 2nd, then immediately followed by 2nd -> 1st, without waiting for
        // animation completion.
        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(secondBubble) }
        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(firstBubble) }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isTrue()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(secondBubble)).isTrue()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(thirdBubble)).isTrue()

        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(firstBubble)).isFalse()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(secondBubble)).isFalse()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(thirdBubble)).isFalse()

        assertThat(bubbleBarLayerView.children.count { it is BubbleBarExpandedView }).isEqualTo(1)
        assertThat(bubbleBarLayerView.children.last()).isEqualTo(firstBubble.bubbleBarExpandedView)
    }

    @Test
    fun testCollapse() {
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isTrue()

        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isFalse()

        getInstrumentation().runOnMainSync { bubbleBarLayerView.collapse() }
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isTrue()

        waitForCollapseViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isFalse()

        assertThat(bubbleBarLayerView.children.count { it is BubbleBarExpandedView }).isEqualTo(0)
    }

    @Test
    fun testCollapseThenImmediatelyExpand() {
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        waitForExpandedViewAnimation()

        // Without waiting for animation completion, we collapse then immediately expand.
        getInstrumentation().runOnMainSync { bubbleBarLayerView.collapse() }
        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.showExpandedView(bubble)
            assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isTrue()
        }

        // waitForExpandedViewAnimation() also covers the collapse animation.
        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isAnimatingBubbleTracked(bubble)).isFalse()

        assertThat(bubbleBarLayerView.children.count { it is BubbleBarExpandedView }).isEqualTo(1)
    }

    /** Tests scenario where the scrim is enabled on this display, so the scrim is shown. */
    @Test
    fun showAndCollapse_updatesScrimAlpha() {
        bubbleFeatureConfig.isScrimEnabled = true
        validateScrimAlpha_showAndCollapse(BUBBLE_BAR_EXPANDED_SCRIM_ALPHA)
    }

    /** Tests scenario where the scrim is disabled on this display, so the scrim isn't shown. */
    @Test
    fun showAndCollapse_desktopSupported_hasNoScrim() {
        bubbleFeatureConfig.isScrimEnabled = false
        validateScrimAlpha_showAndCollapse(0F)
    }

    private fun validateScrimAlpha_showAndCollapse(expandedAlpha: Float) {
        val bubble = createBubble("first")
        // Scrim is the first child added.
        val scrimView = bubbleBarLayerView.getChildAt(0)
        assertThat(scrimView.alpha).isEqualTo(0.0F)

        // Show expanded view
        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        waitForExpandedViewAnimation()

        // Verify scrim is visible with the correct alpha
        assertThat(scrimView.alpha).isEqualTo(expandedAlpha)

        // Collapse the view
        getInstrumentation().runOnMainSync { bubbleBarLayerView.collapse() }
        waitForCollapseViewAnimation()

        // Verify scrim is hidden
        assertThat(scrimView.alpha).isEqualTo(0.0F)
    }

    @Test
    fun testRemoveBubbleCleansUpBubbleViews() {
        val bubble = createBubble("first")
        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        waitForExpandedViewAnimation()

        assertThat(bubble.bubbleBarExpandedView).isNotNull()
        assertThat(bubble.icon).isNotNull()

        val endAction = Runnable {}
        getInstrumentation().runOnMainSync { bubbleBarLayerView.removeBubble(bubble, endAction) }
        waitForCollapseViewAnimation()
        assertThat(bubble.bubbleBarExpandedView).isNull()
        assertThat(bubble.getIconView()).isNull()
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    @Test
    fun testExpand_doesNotSetFocusable() {
        val bubble = createBubble("first")

        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }

        verify(bubbleController, never()).updateWindowFlagsForBackpress(any())
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    @Test
    fun testConvert_whenTalkBackEnabled_updatesFocusableFlags() {
        val mockAccessibilityManager = mock<AccessibilityManager>()
        whenever(mockAccessibilityManager.isEnabled).thenReturn(true)
        whenever(mockAccessibilityManager.isTouchExplorationEnabled).thenReturn(true)
        val spyContext = spy(context)
        whenever(spyContext.getSystemService(AccessibilityManager::class.java))
            .thenReturn(mockAccessibilityManager)

        val layerView =
            BubbleBarLayerView(
                spyContext,
                bubbleController,
                bubbleData,
                bubbleFeatureConfig,
                bubbleLogger,
                mainExecutor,
            )

        val bubble = createBubble("first")
        bubblePositioner.updateBubbleBarTopOnScreen(120)

        getInstrumentation().runOnMainSync { layerView.prepareConvertedView(bubble) }

        // When TalkBack is enabled, window is made focusable at start of conversion
        verify(bubbleController).updateWindowFlagsForBackpress(true)

        val transaction = SurfaceControl.Transaction()
        val snapshot = SurfaceControl.Builder().setName("snapshot").build()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val startBounds = Rect(0, 0, 500, 500)
        val animFinish = Runnable {}

        getInstrumentation().runOnMainSync {
            layerView.animateConvert(
                transaction,
                startBounds,
                1.0f,
                snapshot,
                taskLeash,
                animFinish,
            )
        }
        waitForExpandedViewAnimation()

        // Flush mainExecutor to execute the delayed mRemoveFocusableFlagsRunnable.
        mainExecutor.flushAll()

        // Verify window is made non-focusable after
        verify(bubbleController).updateWindowFlagsForBackpress(false)
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    @Test
    fun testConvert_whenTalkBackDisabled_doesNotUpdateFocusableFlags() {
        val bubble = createBubble("first")
        bubblePositioner.updateBubbleBarTopOnScreen(120)

        getInstrumentation().runOnMainSync { bubbleBarLayerView.prepareConvertedView(bubble) }

        // When TalkBack is disabled, window flags should never be touched
        verify(bubbleController, never()).updateWindowFlagsForBackpress(any())

        val transaction = SurfaceControl.Transaction()
        val snapshot = SurfaceControl.Builder().setName("snapshot").build()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val startBounds = Rect(0, 0, 500, 500)
        val animFinish = Runnable {}

        getInstrumentation().runOnMainSync {
            bubbleBarLayerView.animateConvert(
                transaction,
                startBounds,
                1.0f,
                snapshot,
                taskLeash,
                animFinish,
            )
        }

        waitForExpandedViewAnimation()

        verify(bubbleController, never()).updateWindowFlagsForBackpress(any())
    }

    @Test
    fun removeLastBubble_collapsesView() {
        // Create a single bubble and expand it.
        val bubble = createBubble("first")
        getInstrumentation().runOnMainSync { bubbleBarLayerView.showExpandedView(bubble) }
        waitForExpandedViewAnimation()
        assertThat(bubbleBarLayerView.isExpanded).isTrue()

        // Remove the bubble from the data source, this makes it the "last" bubble being removed.
        testBubblesList.remove(bubble)

        var endActionCalled = false
        val endAction = Runnable { endActionCalled = true }

        // When the last bubble is removed, the expanded view should collapse.
        getInstrumentation().runOnMainSync { bubbleBarLayerView.removeBubble(bubble, endAction) }
        waitForCollapseViewAnimation()

        // Verify the view is collapsed and the end action is executed.
        assertThat(bubbleBarLayerView.isExpanded).isFalse()
        assertThat(endActionCalled).isTrue()
    }

    private fun createBubble(key: String): Bubble {
        val bubble =
            FakeBubbleFactory.createChatBubble(context, key).also { testBubblesList.add(it) }
        val bubbleTaskViewFactory = FakeBubbleTaskViewFactory(context, mainExecutor)
        val bubbleTaskView = bubble.getOrCreateBubbleTaskView(bubbleTaskViewFactory)
        bubbleTaskView.listener.onTaskCreated(/* taskId= */ 1, ComponentName("package", "class"))
        val bubbleBarExpandedView =
            FakeBubbleFactory.createExpandedView(
                context,
                bubblePositioner,
                expandedViewManager,
                bubble,
                bubbleTaskView,
                bubbleLogger,
                bubbleFeatureConfig,
            )
        // Mark visible so we don't wait for task view before animations can start
        bubbleBarExpandedView.onContentVisibilityChanged(true /* visible */)

        return bubble
    }

    private fun leftEdge(): PointF {
        val screenSize = bubblePositioner.availableRect
        return PointF(screenSize.left.toFloat(), screenSize.height() / 2f)
    }

    private fun rightEdge(): PointF {
        val screenSize = bubblePositioner.availableRect
        return PointF(screenSize.right.toFloat(), screenSize.height() / 2f)
    }

    private fun waitForExpandedViewAnimation() {
        // wait for idle to allow the animation to start
        getInstrumentation().runOnMainSync { animatorTestRule.advanceTimeBy(1000) }
        PhysicsAnimatorTestUtils.blockUntilAnimationsEnd(
            AnimatableScaleMatrix.SCALE_X,
            AnimatableScaleMatrix.SCALE_Y,
        )
        getInstrumentation().waitForIdleSync()
    }

    private fun waitForCollapseViewAnimation() {
        // Collapse animation also uses both the animator and physical animator, so waiting for
        // collapse animation is the same as waiting for the expand animation.
        waitForExpandedViewAnimation()
    }

    private fun View.dispatchTouchEvent(eventTime: Long, action: Int, point: PointF) {
        val event = MotionEvent.obtain(0L, eventTime, action, point.x, point.y, 0)
        getInstrumentation().runOnMainSync { dispatchTouchEvent(event) }
    }

    class FakeBubbleStateListener : Bubbles.BubbleStateListener {

        var bubbleBarLocation: BubbleBarLocation? = null

        override fun onBubbleStateChange(update: BubbleBarUpdate) {
            bubbleBarLocation = update.bubbleBarLocation
        }

        override fun animateBubbleBarLocation(location: BubbleBarLocation) {}

        override fun showBubbleBarDropTargetAt(location: BubbleBarLocation?) {}
    }
}
