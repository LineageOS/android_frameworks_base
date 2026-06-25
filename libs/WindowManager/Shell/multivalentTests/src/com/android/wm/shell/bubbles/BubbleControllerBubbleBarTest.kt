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

package com.android.wm.shell.bubbles

import android.app.ActivityManager
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Insets
import android.graphics.Point
import android.graphics.Rect
import android.os.Handler
import android.os.UserHandle
import android.os.UserManager
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.IWindowManager
import android.view.SurfaceControl
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.android.internal.logging.InstanceIdSequence
import com.android.internal.logging.testing.UiEventLoggerFake
import com.android.internal.protolog.ProtoLog
import com.android.internal.statusbar.IStatusBarService
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.Bubbles.SysuiProxy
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
import com.android.wm.shell.draganddrop.DragAndDropController
import com.android.wm.shell.shared.TransactionPool
import com.android.wm.shell.shared.bubbles.BubbleBarLocation
import com.android.wm.shell.shared.bubbles.BubbleBarUpdate
import com.android.wm.shell.shared.bubbles.DeviceConfig
import com.android.wm.shell.shared.bubbles.FakeBubbleFeatureConfig
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.MoreExecutors.directExecutor
import java.util.Optional
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.reset
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [BubbleController] when using bubble bar */
@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_BUBBLE_BAR)
@RunWith(AndroidJUnit4::class)
class BubbleControllerBubbleBarTest {

    companion object {
        private const val SCREEN_WIDTH = 2000
        private const val SCREEN_HEIGHT = 1000
        private const val BUBBLE_BAR_TOP_FROM_BOTTOM = 80
        private const val IME_TOP = 750
    }

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val bubbleTransitions = mock<BubbleTransitions>()
    private val displayImeController = mock<DisplayImeController>()

    private lateinit var bubbleController: BubbleController
    private lateinit var uiEventLoggerFake: UiEventLoggerFake
    private val bubbleFeatureConfig = FakeBubbleFeatureConfig()
    private lateinit var bubblePositioner: BubblePositioner
    private lateinit var bubbleData: BubbleData
    private lateinit var mainExecutor: TestShellExecutor
    private lateinit var bgExecutor: TestShellExecutor
    private lateinit var sessionTracker: BubbleSessionTracker
    private lateinit var bubbleViewInfoTaskFactory: BubbleViewInfoTask.Factory

    @Before
    fun setUp() {
        ProtoLog.REQUIRE_PROTOLOGTOOL = false
        ProtoLog.init()

        mainExecutor = TestShellExecutor()
        bgExecutor = TestShellExecutor()

        uiEventLoggerFake = UiEventLoggerFake()
        val bubbleLogger = BubbleLogger(uiEventLoggerFake)

        val instanceIdSequence = InstanceIdSequence(/* instanceIdMax= */ 10)
        sessionTracker = BubbleSessionTrackerImpl(instanceIdSequence, bubbleLogger)

        val deviceConfig =
            DeviceConfig(
                windowBounds = Rect(0, 0, SCREEN_WIDTH, SCREEN_HEIGHT),
                isLargeScreen = true,
                isSmallTablet = false,
                isLandscape = true,
                isRtl = false,
                insets = Insets.of(10, 20, 30, 40),
            )

        bubblePositioner = BubblePositioner(context, deviceConfig, bubbleFeatureConfig)
        bubblePositioner.isShowingInBubbleBar = true

        bubbleData =
            BubbleData(
                context,
                bubbleLogger,
                bubblePositioner,
                BubbleEducationController(context),
                FakeBubbleAppInfoProvider(),
                mainExecutor,
            )

        val shellInit = ShellInit(mainExecutor)
        val fakeTaskViewFactory = FakeBubbleTaskViewFactory(context, mainExecutor)
        bubbleViewInfoTaskFactory =
            FakeBubbleViewInfoTaskFactory(
                bubblePositioner,
                FakeBubbleAppInfoProvider(),
                mainExecutor,
                bgExecutor,
                FakeBubbleUserResolver(),
                fakeTaskViewFactory,
            )

        bubbleController =
            createBubbleController(
                shellInit,
                bubbleData,
                bubbleLogger,
                bubblePositioner,
                mainExecutor,
                bgExecutor,
            )
        bubbleController.asBubbles().setSysuiProxy(mock<SysuiProxy>())
        bubbleController.setInflateSynchronously(true)

        shellInit.init()

        mainExecutor.flushAll()
        bgExecutor.flushAll()

        bubbleController.setLauncherHasBubbleBar(true)
        bubbleController.registerBubbleStateListener(FakeBubblesStateListener())
    }

    @After
    fun tearDown() {
        mainExecutor.flushAll()
        bgExecutor.flushAll()
        getInstrumentation().waitForIdleSync()
    }

    @Test
    fun testEventLogging_bubbleBar_dragBarLeft() {
        addBubble()

        bubblePositioner.bubbleBarLocation = BubbleBarLocation.RIGHT

        bubbleController.setBubbleBarLocation(
            BubbleBarLocation.LEFT,
            BubbleBarLocation.UpdateSource.DRAG_BAR,
        )

        // 2 events: add bubble + drag event
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake.eventId(1))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_MOVED_LEFT_DRAG_BAR.id)
    }

    @Test
    fun testEventLogging_bubbleBar_dragBarRight() {
        addBubble()

        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT

        bubbleController.setBubbleBarLocation(
            BubbleBarLocation.RIGHT,
            BubbleBarLocation.UpdateSource.DRAG_BAR,
        )

        // 2 events: add bubble + drag event
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake.eventId(1))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_MOVED_RIGHT_DRAG_BAR.id)
    }

    @Test
    fun testEventLogging_bubbleBar_dragBubbleLeft() {
        addBubble()

        bubblePositioner.bubbleBarLocation = BubbleBarLocation.RIGHT

        bubbleController.setBubbleBarLocation(
            BubbleBarLocation.LEFT,
            BubbleBarLocation.UpdateSource.DRAG_BUBBLE,
        )

        // 2 events: add bubble + drag event
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake.eventId(1))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_MOVED_LEFT_DRAG_BUBBLE.id)
    }

    @Test
    fun testEventLogging_bubbleBar_dragBubbleRight() {
        addBubble()

        bubblePositioner.bubbleBarLocation = BubbleBarLocation.LEFT

        bubbleController.setBubbleBarLocation(
            BubbleBarLocation.RIGHT,
            BubbleBarLocation.UpdateSource.DRAG_BUBBLE,
        )

        // 2 events: add bubble + drag event
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake.eventId(1))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_MOVED_RIGHT_DRAG_BUBBLE.id)
    }

    @Test
    fun testEventLogging_bubbleBar_addBubble() {
        addBubble()

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_POSTED.id)
    }

    @Test
    fun testEventLogging_bubbleBar_updateBubble() {
        val bubble = addBubble()
        uiEventLoggerFake.logs.clear()

        bubble.setTextChangedForTest(true)
        bubbleController.inflateAndAdd(bubble, false, true)

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_UPDATED.id)
    }

    @Test
    fun testEventLogging_bubbleBar_dragSelectedBubbleToDismiss() {
        addBubble("key1")
        addBubble("key2")
        expandAndSelectBubble("key2")
        uiEventLoggerFake.logs.clear()

        // Dismiss selected bubble
        assertThat(bubbleData.selectedBubbleKey).isEqualTo("key2")
        getInstrumentation().runOnMainSync {
            bubbleController.startBubbleDrag("key2")
            bubbleController.dragBubbleToDismiss("key2", System.currentTimeMillis())
        }
        // Log bubble dismissed via drag and there's a switch event
        assertThat(bubbleData.selectedBubbleKey).isEqualTo("key1")
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(4)
        assertThat(uiEventLoggerFake.logs.map { it.eventId })
            .containsExactly(
                BubbleLogger.Event.BUBBLE_BAR_BUBBLE_DISMISSED_DRAG_BUBBLE.id,
                BubbleLogger.Event.BUBBLE_BAR_BUBBLE_SWITCHED.id,
                BubbleLogger.Event.BUBBLE_BAR_SESSION_SWITCHED_FROM.id,
                BubbleLogger.Event.BUBBLE_BAR_SESSION_SWITCHED_TO.id,
            )
            .inOrder()
    }

    @Test
    fun testEventLogging_bubbleBar_dragOtherBubbleToDismiss() {
        addBubble("key1")
        addBubble("key2")
        expandAndSelectBubble("key2")

        uiEventLoggerFake.logs.clear()

        // Dismiss the non selected bubble
        assertThat(bubbleData.selectedBubbleKey).isEqualTo("key2")
        getInstrumentation().runOnMainSync {
            bubbleController.startBubbleDrag("key1")
            bubbleController.dragBubbleToDismiss("key1", System.currentTimeMillis())
        }

        // Log bubble dismissed via drag, but no switch event
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_DISMISSED_DRAG_BUBBLE.id)
    }

    @Test
    fun testEventLogging_bubbleBar_dragBarToDismiss() {
        addBubble()
        uiEventLoggerFake.logs.clear()

        bubbleController.removeAllBubbles(Bubbles.DISMISS_USER_GESTURE)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_DISMISSED_DRAG_BAR.id)
    }

    @Test
    fun testEventLogging_bubbleBar_dragSelectedBubbleToFullscreen() {
        addBubble("key1")
        addBubble("key2")
        expandAndSelectBubble("key2")
        uiEventLoggerFake.logs.clear()

        assertThat(bubbleData.selectedBubbleKey).isEqualTo("key2")
        getInstrumentation().runOnMainSync {
            bubbleController.startBubbleDrag("key2")
            bubbleController.moveDraggedBubbleToFullscreen("key2", Point(100, 10))
        }

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs.first().eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_TRANSIT_TO_FULLSCREEN_ICON_DRAG.id)
    }

    @EnableFlags(Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE)
    @Test
    fun testEventLogging_fullscreenAppConvertedToBubbleFromAppHandle() {
        uiEventLoggerFake.logs.clear()

        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                userId = 0
                taskId = 666
                baseIntent = Intent()
                baseActivity = ComponentName("fake.package", "FakeActivity")
            }
        getInstrumentation().runOnMainSync {
            bubbleController.expandStackAndSelectBubble(taskInfo, /* dragData= */ null)
        }

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs.first().eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_CREATED_FROM_FULLSCREEN_APP_HANDLE.id)
    }

    @Test
    fun testEventLogging_bubbleBar_blocked() {
        val bubble = addBubble()
        uiEventLoggerFake.logs.clear()

        bubbleController.removeBubble(bubble.key, Bubbles.DISMISS_NO_LONGER_BUBBLE)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_REMOVED_BLOCKED.id)
    }

    @Test
    fun testEventLogging_bubbleBar_notifCanceled() {
        val bubble = addBubble()
        uiEventLoggerFake.logs.clear()

        bubbleController.removeBubble(bubble.key, Bubbles.DISMISS_NOTIF_CANCEL)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_REMOVED_CANCELED.id)
    }

    @Test
    fun testEventLogging_bubbleBar_taskFinished() {
        val bubble = addBubble()
        uiEventLoggerFake.logs.clear()

        bubbleController.removeBubble(bubble.key, Bubbles.DISMISS_TASK_FINISHED)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_ACTIVITY_FINISH.id)
    }

    @Test
    fun testEventLogging_bubbleBar_expandAndCollapse() {
        addBubble("key")
        uiEventLoggerFake.logs.clear()

        expandAndSelectBubble("key")

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake.logs.map { it.eventId })
            .containsExactly(
                BubbleLogger.Event.BUBBLE_BAR_EXPANDED.id,
                BubbleLogger.Event.BUBBLE_BAR_SESSION_STARTED.id,
            )
            .inOrder()
        uiEventLoggerFake.logs.clear()

        getInstrumentation().runOnMainSync { bubbleController.collapseStack() }

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake.logs.map { it.eventId })
            .containsExactly(
                BubbleLogger.Event.BUBBLE_BAR_COLLAPSED.id,
                BubbleLogger.Event.BUBBLE_BAR_SESSION_ENDED.id,
            )
            .inOrder()
    }

    @Test
    fun testEventLogging_bubbleBar_autoExpandingBubble() {
        addBubble("key", autoExpand = true)

        // 3 events: add bubble + expand + session started
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(3)
        assertThat(uiEventLoggerFake.logs.map { it.eventId })
            .containsExactly(
                BubbleLogger.Event.BUBBLE_BAR_BUBBLE_POSTED.id,
                BubbleLogger.Event.BUBBLE_BAR_EXPANDED.id,
                BubbleLogger.Event.BUBBLE_BAR_SESSION_STARTED.id,
            )
            .inOrder()
    }

    @Test
    fun testEventLogging_bubbleBar_switchBubble() {
        addBubble("key1")
        addBubble("key2")
        expandAndSelectBubble("key2")
        assertThat(bubbleData.selectedBubbleKey).isEqualTo("key2")
        uiEventLoggerFake.logs.clear()

        // Select the next bubble
        expandAndSelectBubble("key1")

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(3)
        assertThat(uiEventLoggerFake.logs.map { it.eventId })
            .containsExactly(
                BubbleLogger.Event.BUBBLE_BAR_BUBBLE_SWITCHED.id,
                BubbleLogger.Event.BUBBLE_BAR_SESSION_SWITCHED_FROM.id,
                BubbleLogger.Event.BUBBLE_BAR_SESSION_SWITCHED_TO.id,
            )
            .inOrder()
    }

    @Test
    fun testEventLogging_bubbleBar_openOverflow() {
        addBubble("key")
        expandAndSelectBubble("key")
        uiEventLoggerFake.logs.clear()

        expandAndSelectBubble(BubbleOverflow.KEY)

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_OVERFLOW_SELECTED.id)
    }

    @Test
    fun testEventLogging_bubbleBar_fromOverflowToBar() {
        val bubble = addBubble()

        // Dismiss the bubble so it's in the overflow
        bubbleController.removeBubble(bubble.key, Bubbles.DISMISS_USER_GESTURE)
        val overflowBubble = bubbleData.getOverflowBubbleWithKey(bubble.key)
        assertThat(overflowBubble).isNotNull()

        // Promote overflow bubble and check that it is logged
        bubbleController.promoteBubbleFromOverflow(overflowBubble)

        // 2 events: add + remove
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(uiEventLoggerFake.eventId(1))
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_OVERFLOW_REMOVE_BACK_TO_BAR.id)
    }

    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_BAR, Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE)
    @Test
    fun promoteBubbleFromOverflow_shouldStartNewTransition() {
        addBubble()
        val bubble = addAppBubble()

        assertThat(bubbleData.hasAnyBubbleWithKey(bubble.key)).isTrue()

        // Dismiss the bubble so it's in the overflow
        bubbleController.removeBubble(bubble.key, Bubbles.DISMISS_USER_GESTURE)
        val overflowBubble = bubbleData.getOverflowBubbleWithKey(bubble.key)
        assertThat(overflowBubble).isNotNull()

        bubbleController.promoteBubbleFromOverflow(overflowBubble)

        verify(bubbleTransitions)
            .startLaunchIntoOrConvertToBubble(
                any(),
                any(),
                any(),
                any(),
                eq(null),
                any(),
                any(),
                eq(true),
                eq(null),
            )
    }

    @Test
    fun updateNotNotifyingEntry_triggersBubbleStateListenerUpdate() {
        val bubble = addBubble("key")
        val entry = createBubbleEntry("key", bubble.packageName)

        val stateListener = mock<Bubbles.BubbleStateListener>()
        bubbleController.registerBubbleStateListener(stateListener)
        reset(stateListener)

        getInstrumentation().runOnMainSync {
            bubbleController.updateNotNotifyingEntry(bubble, entry, /* showInShade= */ false)
        }

        val updateCaptor = argumentCaptor<BubbleBarUpdate>()
        verify(stateListener).onBubbleStateChange(updateCaptor.capture())

        val update = updateCaptor.firstValue
        assertThat(update.updatedBubble).isNotNull()
        assertThat(update.updatedBubble!!.key).isEqualTo("key")
        val suppressedFlag = Notification.BubbleMetadata.FLAG_SUPPRESS_NOTIFICATION
        assertThat(update.updatedBubble!!.flags and suppressedFlag).isNotEqualTo(0)
    }

    @Test
    @EnableFlags(Flags.FLAG_BUBBLE_IME_INSET_AFTER_ROTATION)
    fun testAbortedImeShowTransition_resetsBottomClip() {
        val positionProcessorCaptor = argumentCaptor<DisplayImeController.ImePositionProcessor>()
        verify(displayImeController).addPositionProcessor(positionProcessorCaptor.capture())
        val bubblesImeListener = positionProcessorCaptor.lastValue

        // Wrap in ActivityScenario to attach the view hierarchy to a window context.
        // This is required for View.getBoundsOnScreen() to return non-zero bounds,
        // allowing WMShell to calculate a valid bottom crop/clip.
        ActivityScenario.launch(TestActivity::class.java).use { scenario ->
            bubblePositioner.updateBubbleBarTopOnScreen(BUBBLE_BAR_TOP_FROM_BOTTOM)
            val bubble = addBubble()
            getInstrumentation().runOnMainSync {
                bubbleController.layerView!!.showExpandedView(bubble)
            }

            val layerView = bubbleController.layerView
            assertThat(layerView).isNotNull()
            scenario.onActivity { activity ->
                activity.findViewById<FrameLayout>(android.R.id.content).addView(layerView)
            }
            getInstrumentation().waitForIdleSync()

            val expandedView = bubble.bubbleBarExpandedView
            assertThat(expandedView).isNotNull()
            val taskView = bubble.taskView
            assertThat(taskView).isNotNull()

            // Force a layout pass so that the views have non-zero screen coordinates.
            // This allows getContentBottomOnScreen() to compute a real clip value.
            getInstrumentation().runOnMainSync {
                layerView?.layout(0, 0, SCREEN_WIDTH, SCREEN_HEIGHT)
            }
            getInstrumentation().waitForIdleSync()

            getInstrumentation().runOnMainSync {
                bubblesImeListener.onImeStartPositioning(
                    context.displayId,
                    /* hiddenTop= */ SCREEN_HEIGHT,
                    /* shownTop= */ IME_TOP - 250,
                    /* showing= */ true,
                    /* isFloating= */ false,
                    SurfaceControl.Transaction(),
                )
            }
            assertThat(bubblePositioner.isImeVisible).isTrue()

            var expectedBottomClip = 0
            getInstrumentation().runOnMainSync {
                bubblesImeListener.onImePositionChanged(
                    context.displayId,
                    IME_TOP,
                    SurfaceControl.Transaction(),
                )
                val contentBottom = expandedView!!.getContentBottomOnScreen()
                expectedBottomClip = Math.max(0, contentBottom - IME_TOP)
            }

            // Verify that the exact calculated clip bounds are applied to the TaskView
            val expectedClip = Rect(0, 0, taskView.width, taskView.height - expectedBottomClip)
            assertThat(taskView.clipBounds).isEqualTo(expectedClip)

            getInstrumentation().runOnMainSync { bubblePositioner.setImeVisible(false, 0) }
            assertThat(bubblePositioner.isImeVisible).isFalse()

            // Animation to show the IME ends (cancelled)
            getInstrumentation().runOnMainSync {
                bubblesImeListener.onImeEndPositioning(
                    context.displayId,
                    /* cancel= */ true,
                    SurfaceControl.Transaction(),
                )
            }

            // Verify that the task view clip bounds reflect that the IME is not showing.
            assertThat(taskView.clipBounds).isNull()

            scenario.onActivity { activity ->
                activity.findViewById<FrameLayout>(android.R.id.content).removeAllViews()
            }
        }
    }

    private fun createBubbleEntry(
        bubbleKey: String = "key",
        pkgName: String,
        isDismissable: Boolean = true,
    ): BubbleEntry {
        val notif =
            Notification.Builder(context)
                .setBubbleMetadata(Notification.BubbleMetadata.Builder("shortcutId").build())
                .setFlag(Notification.FLAG_BUBBLE, true)
                .build()
        val sbn =
            mock<StatusBarNotification>().stub {
                on { key } doReturn bubbleKey
                on { packageName } doReturn pkgName
                on { notification } doReturn notif
                on { user } doReturn UserHandle.of(0)
            }
        return BubbleEntry(
            sbn,
            mock<NotificationListenerService.Ranking>(),
            isDismissable,
            /* shouldSuppressNotificationDot= */ true,
            /* shouldSuppressNotificationList= */ true,
            /* shouldSuppressPeek= */ true,
        )
    }

    private fun expandAndSelectBubble(key: String) {
        getInstrumentation().runOnMainSync {
            bubbleController.expandStackAndSelectBubbleFromLauncher(key, 0)
        }
    }

    private fun addBubble(key: String = "key", autoExpand: Boolean = false): Bubble {
        val bubble = FakeBubbleFactory.createChatBubble(context, key)
        bubble.setInflateSynchronously(true)
        bubble.setShouldAutoExpand(autoExpand)
        bubbleController.inflateAndAdd(
            bubble,
            /* suppressFlyout= */ true,
            /* showInShade= */ true,
            /* bubbleBarLocation = */ null,
        )
        return bubble
    }

    private fun addAppBubble(): Bubble {
        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                taskId = 123
                baseActivity = ComponentName("com.example.app", "com.example.app.MainActivity")
            }
        val bubble = Bubble.createTaskBubble(taskInfo, UserHandle.of(0), null)
        bubble.setInflateSynchronously(true)
        bubbleController.inflateAndAdd(
            bubble,
            /* suppressFlyout= */ true,
            /* showInShade= */ true,
            /* bubbleBarLocation = */ null,
        )
        return bubble
    }

    private fun createBubbleController(
        shellInit: ShellInit,
        bubbleData: BubbleData,
        bubbleLogger: BubbleLogger,
        bubblePositioner: BubblePositioner,
        mainExecutor: TestShellExecutor,
        bgExecutor: TestShellExecutor,
    ): BubbleController {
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

        val shellTaskOrganizer = mock<ShellTaskOrganizer>()
        whenever(shellTaskOrganizer.executor).thenReturn(directExecutor())

        return BubbleController(
            context,
            shellInit,
            shellCommandHandler,
            shellController,
            bubbleData,
            surfaceSynchronizer,
            FloatingContentCoordinator(),
            bubbleDataRepository,
            bubbleTransitions,
            mock<IStatusBarService>(),
            mock<WindowManager>(),
            mock<DisplayInsetsController>(),
            displayImeController,
            mock<UserManager>(),
            mock<LauncherApps>(),
            bubbleLogger,
            mock<TaskStackListenerImpl>(),
            shellTaskOrganizer,
            bubblePositioner,
            mock<DisplayController>(),
            /* oneHandedOptional= */ Optional.empty(),
            mock<DragAndDropController>(),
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
            mock<BubbleHelper>(),
            bubbleFeatureConfig,
        )
    }

    private class FakeBubblesStateListener : Bubbles.BubbleStateListener {
        override fun onBubbleStateChange(update: BubbleBarUpdate?) {}

        override fun animateBubbleBarLocation(location: BubbleBarLocation?) {}

        override fun showBubbleBarDropTargetAt(location: BubbleBarLocation?) {}
    }
}
