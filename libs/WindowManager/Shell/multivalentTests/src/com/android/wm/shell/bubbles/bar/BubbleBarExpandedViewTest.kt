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

import android.app.ActivityManager.RunningTaskInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Insets
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.android.internal.logging.testing.UiEventLoggerFake
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN
import com.android.wm.shell.R
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleExpandedViewManager
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubbleOverflowContainerView
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleTaskView
import com.android.wm.shell.bubbles.FakeBubbleFactory
import com.android.wm.shell.bubbles.FakeBubbleTaskViewFactory
import com.android.wm.shell.bubbles.UiEventSubject.Companion.assertThat
import com.android.wm.shell.bubbles.bar.BubbleBarExpandedView.ObscuredFlag
import com.android.wm.shell.bubbles.logging.BubbleLogger
import com.android.wm.shell.bubbles.util.BubblePolicyHelper
import com.android.wm.shell.common.TestShellExecutor
import com.android.wm.shell.shared.bubbles.DeviceConfig
import com.android.wm.shell.shared.bubbles.FakeBubbleFeatureConfig
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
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
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [BubbleBarExpandedViewTest] */
@SmallTest
@RunWith(AndroidJUnit4::class)
class BubbleBarExpandedViewTest {

    companion object {
        const val SCREEN_WIDTH = 2000
        const val SCREEN_HEIGHT = 1000
    }

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val bubbleHelper = mock<BubbleHelper>()
    private val bubblePolicyHelper = mock<BubblePolicyHelper>()
    private val expandedViewManager =
        mock<BubbleExpandedViewManager> {
            on { isShowingAsBubbleBar() } doReturn true
            on { isStackExpanded() } doReturn true
            on { getBubbleHelper() } doReturn bubbleHelper
        }

    private lateinit var mainExecutor: TestShellExecutor
    private lateinit var bgExecutor: TestShellExecutor

    private lateinit var positioner: BubblePositioner
    private lateinit var bubbleTaskView: BubbleTaskView
    private lateinit var bubble: Bubble
    private lateinit var bubbleTaskViewFactory: FakeBubbleTaskViewFactory

    private lateinit var bubbleExpandedView: BubbleBarExpandedView

    private val uiEventLoggerFake = UiEventLoggerFake()
    private val layerBounds = Rect(0, 0, 100, 100)

    @Before
    fun setUp() {
        ProtoLog.REQUIRE_PROTOLOGTOOL = false
        ProtoLog.init()
        mainExecutor = TestShellExecutor()
        bgExecutor = TestShellExecutor()
        positioner = BubblePositioner(context, windowManager, FakeBubbleFeatureConfig())
        positioner.setShowingInBubbleBar(true)
        val deviceConfig =
            DeviceConfig(
                windowBounds = Rect(0, 0, SCREEN_WIDTH, SCREEN_HEIGHT),
                isLargeScreen = true,
                isSmallTablet = false,
                isLandscape = true,
                isRtl = false,
                insets = Insets.of(10, 20, 30, 40),
            )
        positioner.update(deviceConfig)

        bubbleTaskViewFactory = FakeBubbleTaskViewFactory(context, mainExecutor)

        bubble = FakeBubbleFactory.createChatBubble(context)
        bubbleTaskView = bubbleTaskViewFactory.create()

        bubbleExpandedView = inflateExpandedView()
        bubbleExpandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )

        bubbleExpandedView.update(bubble)
    }

    @After
    fun tearDown() {
        getInstrumentation().waitForIdleSync()
    }

    @Test
    fun testEventLogging_dismissBubbleViaAppMenu() {
        getInstrumentation().runOnMainSync { bubbleExpandedView.handleView.performClick() }
        val dismissMenuItem =
            bubbleExpandedView
                .menuView()
                .actionViewWithText(context.getString(R.string.bubble_dismiss_text))
        assertThat(dismissMenuItem).isNotNull()
        getInstrumentation().runOnMainSync { dismissMenuItem.performClick() }
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_BUBBLE_DISMISSED_APP_MENU.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @Test
    fun testEventLogging_openAppSettings() {
        getInstrumentation().runOnMainSync { bubbleExpandedView.handleView.performClick() }
        val appMenuItem =
            bubbleExpandedView
                .menuView()
                .actionViewWithText(
                    context.getString(R.string.bubbles_app_settings, bubble.appName)
                )
        getInstrumentation().runOnMainSync { appMenuItem.performClick() }
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_APP_MENU_GO_TO_SETTINGS.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @Test
    fun testEventLogging_unBubbleConversation() {
        getInstrumentation().runOnMainSync { bubbleExpandedView.handleView.performClick() }
        val menuItem =
            bubbleExpandedView
                .menuView()
                .actionViewWithText(context.getString(R.string.bubbles_dont_bubble_conversation))
        getInstrumentation().runOnMainSync { menuItem.performClick() }
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_APP_MENU_OPT_OUT.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    @Test
    fun testEventLogging_moveToFullscreen() {
        getInstrumentation().runOnMainSync { bubbleExpandedView.handleView.performClick() }
        val menuItem =
            bubbleExpandedView
                .menuView()
                .actionViewWithText(context.getString(R.string.bubble_fullscreen_text))
        getInstrumentation().runOnMainSync { menuItem.performClick() }
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.logs[0].eventId)
            .isEqualTo(BubbleLogger.Event.BUBBLE_BAR_TRANSIT_TO_FULLSCREEN_MENU.id)
        assertThat(uiEventLoggerFake.logs[0]).hasBubbleInfo(bubble)
    }

    @Test
    fun animateExpansion_waitsUntilTaskCreated() {
        var animated = false
        var endRunnableRun = false
        bubbleExpandedView.animateExpansionWhenTaskViewVisible(
            { animated = true },
            { endRunnableRun = true },
        )
        assertThat(animated).isFalse()
        assertThat(endRunnableRun).isFalse()
        bubbleExpandedView.onTaskCreated()
        assertThat(animated).isTrue()
        // The end runnable should not be run unless the animation is canceled by
        // cancelPendingAnimation.
        assertThat(endRunnableRun).isFalse()
    }

    @Test
    fun animateExpansion_taskViewAttachedAndVisible() {
        val expandedView = inflateExpandedView()
        val taskView = bubbleTaskViewFactory.create()
        val taskViewParent = FrameLayout(context)
        taskViewParent.addView(taskView.taskView)
        taskView.listener.onTaskCreated(666, ComponentName(context, "BubbleBarExpandedViewTest"))
        assertThat(taskView.isVisible).isTrue()

        expandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            taskView,
        )

        // the task view should be added to the expanded view
        assertThat(taskView.taskView.parent).isEqualTo(expandedView)

        var animated = false
        var endRunnableRun = false
        expandedView.animateExpansionWhenTaskViewVisible(
            { animated = true },
            { endRunnableRun = true },
        )
        assertThat(animated).isTrue()
        // The end runnable should not be run unless the animation is canceled by
        // cancelPendingAnimation.
        assertThat(endRunnableRun).isFalse()
    }

    @Test
    fun animateExpansion_taskViewAttachedAndInvisible() {
        val expandedView = inflateExpandedView()
        val taskView = bubbleTaskViewFactory.create()
        val taskViewParent = FrameLayout(context)
        taskViewParent.addView(taskView.taskView)
        taskView.listener.onTaskCreated(666, ComponentName(context, "BubbleBarExpandedViewTest"))
        assertThat(taskView.isVisible).isTrue()
        taskView.listener.onTaskVisibilityChanged(666, false)
        assertThat(taskView.isVisible).isFalse()

        expandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            taskView,
        )

        // the task view should be added to the expanded view
        assertThat(taskView.taskView.parent).isEqualTo(expandedView)

        var animated = false
        var endRunnableRun = false
        expandedView.animateExpansionWhenTaskViewVisible(
            { animated = true },
            { endRunnableRun = true },
        )
        assertThat(animated).isFalse()
        assertThat(endRunnableRun).isFalse()

        // send a visible signal to simulate a new surface getting created
        expandedView.onContentVisibilityChanged(true)

        assertThat(animated).isTrue()
        assertThat(endRunnableRun).isFalse()
    }

    @Test
    fun animateExpansion_taskViewAttachedAndInvisibleThenAnimationCanceled() {
        val expandedView = inflateExpandedView()
        val taskView = bubbleTaskViewFactory.create()
        val taskViewParent = FrameLayout(context)
        taskViewParent.addView(taskView.taskView)
        taskView.listener.onTaskCreated(666, ComponentName(context, "BubbleBarExpandedViewTest"))
        assertThat(taskView.isVisible).isTrue()
        taskView.listener.onTaskVisibilityChanged(666, false)
        assertThat(taskView.isVisible).isFalse()

        expandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            taskView,
        )

        // the task view should be added to the expanded view
        assertThat(taskView.taskView.parent).isEqualTo(expandedView)

        var animated = false
        var endRunnableRun = false
        expandedView.animateExpansionWhenTaskViewVisible(
            { animated = true },
            { endRunnableRun = true },
        )
        assertThat(animated).isFalse()
        assertThat(endRunnableRun).isFalse()

        // Cancel the pending animation.
        expandedView.cancelPendingAnimation()

        assertThat(animated).isFalse()
        assertThat(endRunnableRun).isTrue()
    }

    @Test
    fun initialize_forOverflow_hidesCaptionAndHandle() {
        val overflowExpandedView = inflateExpandedView()

        overflowExpandedView.initialize(
            expandedViewManager,
            positioner,
            true /* isOverflow */,
            null, /* bubble */
            null, /* bubbleTaskView */
        )

        val captionView = overflowExpandedView.findViewById<View>(R.id.bubble_bar_caption_view)
        assertThat(captionView.visibility).isEqualTo(View.GONE)
        assertThat(overflowExpandedView.handleView.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun initialize_resetsTaskViewClipBounds() {
        val expandedView = inflateExpandedView()
        val taskView = bubbleTaskViewFactory.create()
        taskView.taskView.clipBounds = Rect(0, 0, 100, 100)

        expandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            taskView,
        )

        assertThat(taskView.taskView.clipBounds).isNull()
    }

    @Test
    fun elevation_scrimDisabled_setsHighElevation() {
        val featureConfig = FakeBubbleFeatureConfig()
        featureConfig.isScrimEnabled = false

        val expandedView = inflateExpandedView().apply { mFeatureConfig = featureConfig }

        expandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )

        expandedView.onTaskCreated()

        val expectedElevation =
            context.resources.getDimensionPixelSize(R.dimen.bubble_elevation_without_scrim)
        assertThat(expandedView.elevation).isEqualTo(expectedElevation.toFloat())
    }

    @Test
    fun elevation_scrimEnabled_keepsDefaultElevation() {
        val featureConfig = FakeBubbleFeatureConfig()
        featureConfig.isScrimEnabled = true

        val expandedView = inflateExpandedView().apply { mFeatureConfig = featureConfig }

        expandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )

        val initialElevation = expandedView.elevation
        val defaultElevation =
            context.resources.getDimensionPixelSize(R.dimen.bubble_elevation).toFloat()
        assertThat(initialElevation).isEqualTo(defaultElevation)

        expandedView.onTaskCreated()

        assertThat(expandedView.elevation).isEqualTo(defaultElevation)
    }

    @Test
    fun onTaskInfoChanged_invalidTask_collapseStack() {
        val taskInfo = RunningTaskInfo()
        taskInfo.supportsMultiWindow = false
        bubblePolicyHelper.stub { on { isValidToBubble(taskInfo) } doReturn false }

        bubbleExpandedView.onTaskInfoChanged(taskInfo)

        verify(expandedViewManager).collapseStack()
    }

    @Test
    fun onTaskInfoChanged_validTask_doesNotCollapseStack() {
        val taskInfo = RunningTaskInfo()
        taskInfo.supportsMultiWindow = true
        bubblePolicyHelper.stub { on { isValidToBubble(taskInfo) } doReturn true }

        bubbleExpandedView.onTaskInfoChanged(taskInfo)

        verify(expandedViewManager, never()).collapseStack()
    }

    @Test
    fun onTaskInfoChanged_gainsFocus_togglesFocusBorder() {
        // GIVEN feature config has focus outline enabled
        val config = bubbleExpandedView.mFeatureConfig as FakeBubbleFeatureConfig
        config.isFocusOutlineEnabled = true
        bubbleExpandedView.applyThemeAttrs()

        val taskInfo = RunningTaskInfo()
        taskInfo.supportsMultiWindow = true
        taskInfo.isFocused = true
        bubblePolicyHelper.stub { on { isValidToBubble(taskInfo) } doReturn true }

        // WHEN task gains focus
        bubbleExpandedView.onTaskInfoChanged(taskInfo)

        // THEN outline border is drawn
        assertThat(bubbleExpandedView.isTaskFocused).isTrue()
    }

    @Test
    fun onTaskInfoChanged_losesFocus_clearsFocusBorder() {
        // GIVEN feature config has focus outline enabled and starts focused
        val config = bubbleExpandedView.mFeatureConfig as FakeBubbleFeatureConfig
        config.isFocusOutlineEnabled = true
        bubbleExpandedView.applyThemeAttrs()
        bubbleExpandedView.setTaskFocused(true)

        val taskInfo = RunningTaskInfo()
        taskInfo.supportsMultiWindow = true
        taskInfo.isFocused = false // Focus lost!
        bubblePolicyHelper.stub { on { isValidToBubble(taskInfo) } doReturn true }

        // WHEN task loses focus
        bubbleExpandedView.onTaskInfoChanged(taskInfo)

        // THEN outline border is cleared
        assertThat(bubbleExpandedView.isTaskFocused).isFalse()
    }

    @Test
    fun updateLocale_forOverflow_callsUpdateLocaleOnOverflowView() {
        // Create an overflow expanded view with a mocked overflow container.
        val (overflowExpandedView, mockOverflowView) = createOverflowViewWithMockContent()

        // When updateLocale is called on the expanded view
        overflowExpandedView.updateLocale()

        // Then the call is delegated to the overflow container view.
        verify(mockOverflowView).updateLocale()
    }

    @Test
    fun updateFontSize_forOverflow_callsUpdateFontSizeOnOverflowView() {
        // Create an overflow expanded view with a mocked overflow container.
        val (overflowExpandedView, mockOverflowView) = createOverflowViewWithMockContent()

        // When updateFontSize is called on the expanded view
        overflowExpandedView.updateFontSize()

        // Then the call is delegated to the overflow container view.
        verify(mockOverflowView).updateFontSize()
    }

    @Test
    fun updateTheme_forOverflow_callsUpdateThemeOnOverflowView() {
        // Create an overflow expanded view with a mocked overflow container.
        val (overflowExpandedView, mockOverflowView) = createOverflowViewWithMockContent()

        // When updateTheme is called on the expanded view
        overflowExpandedView.updateTheme()

        // Then the call is delegated to the overflow container view.
        verify(mockOverflowView).updateTheme()
    }

    @Test
    fun updateMethods_notForOverflow_doesNotCrash() {
        bubbleExpandedView.updateLocale()
        bubbleExpandedView.updateFontSize()
        bubbleExpandedView.updateTheme()
    }

    @Test
    fun setObscured_trueThenFalse_setsAndClearsObscuredRect() {
        // The view needs a supplier for the bounds of the obscuring view.
        bubbleExpandedView.setLayerBoundsSupplier { layerBounds }
        val taskView = bubbleTaskView.taskView!!

        // WHEN the view is obscured
        bubbleExpandedView.setObscured(true, ObscuredFlag.USER_EDUCATION_VISIBLE)

        // THEN the obscured touch rect is set on the task view
        verify(taskView).setObscuredTouchRect(layerBounds)

        // WHEN the view is no longer obscured
        bubbleExpandedView.setObscured(false, ObscuredFlag.USER_EDUCATION_VISIBLE)

        // THEN the obscured touch rect is cleared
        verify(taskView).setObscuredTouchRect(null)
    }

    @Test
    fun setObscured_multipleFlags_clearsOnlyWhenAllRemoved() {
        // The view needs a supplier for the bounds of the obscuring view.
        bubbleExpandedView.setLayerBoundsSupplier { layerBounds }
        val taskView = bubbleTaskView.taskView!!

        // WHEN the view is obscured by a user education view
        bubbleExpandedView.setObscured(true, ObscuredFlag.USER_EDUCATION_VISIBLE)
        verify(taskView).setObscuredTouchRect(layerBounds)

        // AND WHEN the view is also obscured by the handle menu
        bubbleExpandedView.setObscured(true, ObscuredFlag.HANDLE_MENU_VISIBLE)
        // THEN the obscured rect is set again
        verify(taskView, times(2)).setObscuredTouchRect(layerBounds)

        // WHEN the user education view is removed
        bubbleExpandedView.setObscured(false, ObscuredFlag.USER_EDUCATION_VISIBLE)
        // THEN the obscured rect is NOT cleared yet
        verify(taskView, never()).setObscuredTouchRect(null)

        // WHEN the handle menu is also removed
        bubbleExpandedView.setObscured(false, ObscuredFlag.HANDLE_MENU_VISIBLE)
        // THEN the obscured rect is cleared
        verify(taskView).setObscuredTouchRect(null)
    }

    @Test
    fun setObscured_sameFlagTwice_setsObscuredRectOnlyOnce() {
        // The view needs a supplier for the bounds of the obscuring view.
        bubbleExpandedView.setLayerBoundsSupplier { layerBounds }
        val taskView = bubbleTaskView.taskView!!

        // WHEN the view is obscured
        bubbleExpandedView.setObscured(true, ObscuredFlag.USER_EDUCATION_VISIBLE)

        // THEN the obscured rect is set
        verify(taskView).setObscuredTouchRect(layerBounds)

        // WHEN the view is obscured again with the same flag
        bubbleExpandedView.setObscured(true, ObscuredFlag.USER_EDUCATION_VISIBLE)

        // THEN the obscured rect is NOT set again
        verify(taskView, times(1)).setObscuredTouchRect(layerBounds)
    }

    @Test
    fun setObscured_nullLayerBoundsSupplier_doesNothing() {
        val taskView = bubbleTaskView.taskView!!
        // Note: layer bounds supplier is NOT set for this test.

        // WHEN setObscured is called
        bubbleExpandedView.setObscured(true, ObscuredFlag.USER_EDUCATION_VISIBLE)

        // THEN nothing happens because the supplier is null
        verify(taskView, never()).setObscuredTouchRect(any())
    }

    @Test
    fun setObscured_nullTaskView_doesNothing() {
        // GIVEN an expanded view for overflow, which has no task view
        val overflowExpandedView = inflateExpandedView()
        overflowExpandedView.initialize(
            expandedViewManager,
            positioner,
            true /* isOverflow */,
            null, /* bubble */
            null, /* bubbleTaskView */
        )
        overflowExpandedView.setLayerBoundsSupplier { layerBounds }
        assertThat(overflowExpandedView.bubbleTaskView).isNull()

        // WHEN setObscured is called
        // THEN it does not crash, because it should handle the null task view gracefully
        overflowExpandedView.setObscured(true, ObscuredFlag.USER_EDUCATION_VISIBLE)
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    @Test
    fun accessibilityAction_moveToFullscreen() {
        val info = AccessibilityNodeInfo()
        getInstrumentation().runOnMainSync {
            bubbleExpandedView.handleView.onInitializeAccessibilityNodeInfo(info)
        }
        val actionIds = info.actionList.map { it.id }
        assertThat(actionIds).contains(R.id.action_move_to_fullscreen)
    }

    @Test
    fun initialize_whenFeatureDisabled_doesNotApplyPaddingAndRadius() {
        // GIVEN feature config has focus outline disabled (default in setUp)
        // THEN padding is 0 and corner radius is resting
        assertThat(bubbleExpandedView.paddingLeft).isEqualTo(0)
        assertThat(bubbleExpandedView.cornerRadius)
            .isEqualTo(bubbleExpandedView.restingCornerRadius)
    }

    @Test
    fun initialize_focusOutlineEnabled_appliesPaddingAndConcentricRadius() {
        // GIVEN feature config has focus outline enabled
        val config = bubbleExpandedView.mFeatureConfig as FakeBubbleFeatureConfig
        config.isFocusOutlineEnabled = true

        // WHEN initialized
        bubbleExpandedView.initialize(
            expandedViewManager,
            positioner,
            false /* isOverflow */,
            bubble,
            bubbleTaskView,
        )
        bubbleExpandedView.applyThemeAttrs()

        // THEN padding matches border width and corner radius is increased concentrically
        val borderWidth = bubbleExpandedView.borderWidthPixels
        assertThat(bubbleExpandedView.paddingLeft).isEqualTo(borderWidth)
        assertThat(bubbleExpandedView.paddingTop).isEqualTo(borderWidth)
        assertThat(bubbleExpandedView.paddingRight).isEqualTo(borderWidth)
        assertThat(bubbleExpandedView.paddingBottom).isEqualTo(borderWidth)

        val borderWidthFloat = context.resources.getDimension(
            R.dimen.bubble_bar_expanded_view_border_width
        )
        val expectedRadius = bubbleExpandedView.restingCornerRadius + borderWidthFloat
        assertThat(bubbleExpandedView.cornerRadius).isEqualTo(expectedRadius)
    }

    @Test
    fun setTaskFocused_focusOutlineDisabled_doesNotToggleFocusedFlag() {
        // GIVEN feature config has focus outline disabled (default in setUp)
        assertThat(bubbleExpandedView.isTaskFocused).isFalse()

        // WHEN focused is set to true
        getInstrumentation().runOnMainSync { bubbleExpandedView.setTaskFocused(true) }

        // THEN the focused flag remains false
        assertThat(bubbleExpandedView.isTaskFocused).isFalse()
    }

    @Test
    fun setTaskFocused_focusOutlineEnabled_togglesFocusedFlag() {
        // GIVEN feature config has focus outline enabled
        val config = bubbleExpandedView.mFeatureConfig as FakeBubbleFeatureConfig
        config.isFocusOutlineEnabled = true
        bubbleExpandedView.applyThemeAttrs()
        assertThat(bubbleExpandedView.isTaskFocused).isFalse()

        // WHEN focused is set to true
        getInstrumentation().runOnMainSync { bubbleExpandedView.setTaskFocused(true) }

        // THEN the focused flag becomes true
        assertThat(bubbleExpandedView.isTaskFocused).isTrue()
    }

    @Test
    fun setCornerRadius_focusOutlineEnabled_invalidatesView() {
        // GIVEN feature config has focus outline enabled
        val config = bubbleExpandedView.mFeatureConfig as FakeBubbleFeatureConfig
        config.isFocusOutlineEnabled = true
        bubbleExpandedView.applyThemeAttrs()

        val spyView = spy(bubbleExpandedView)

        // WHEN corner radius changes
        val newRadius = bubbleExpandedView.restingCornerRadius + 10f
        getInstrumentation().runOnMainSync {
            BubbleBarExpandedView.CORNER_RADIUS.setValue(spyView, newRadius)
        }

        // THEN the view is invalidated
        verify(spyView).invalidate()
        verify(spyView).invalidateOutline()
    }

    @Test
    fun setCornerRadius_focusOutlineDisabled_doesNotInvalidateView() {
        // GIVEN feature config has focus outline disabled (default)
        val spyView = spy(bubbleExpandedView)

        // WHEN corner radius changes
        val newRadius = bubbleExpandedView.restingCornerRadius + 10f
        getInstrumentation().runOnMainSync {
            BubbleBarExpandedView.CORNER_RADIUS.setValue(spyView, newRadius)
        }

        // THEN the view is not invalidated; only the outline.
        verify(spyView, never()).invalidate()
        verify(spyView).invalidateOutline()
    }

    @Test
    fun testUpdate_setsHandleContentDescription() {
        val testAppName = "My Test App"
        val testBubble = FakeBubbleFactory.createChatBubble(context, appName = testAppName)

        getInstrumentation().runOnMainSync { bubbleExpandedView.update(testBubble) }

        assertThat(bubbleExpandedView.handleView.contentDescription).isEqualTo(testAppName)
    }

    @Test
    fun setDragging_trueThenFalse_togglesClientDrawnRoundedCornersOpt() {
        val spyView = spy(bubbleExpandedView)

        spyView.setDragging(true)
        verify(spyView).toggleClientDrawnRoundedCornersOpt(false)

        spyView.setDragging(false)
        verify(spyView).toggleClientDrawnRoundedCornersOpt(true)
    }

    private fun createOverflowViewWithMockContent():
        Pair<BubbleBarExpandedView, BubbleOverflowContainerView> {
        val mockOverflowView = mock<BubbleOverflowContainerView>()
        val mockInflater = mock<LayoutInflater>()
        whenever(mockInflater.inflate(R.layout.bubble_overflow_container, null))
            .thenReturn(mockOverflowView)

        val spyContext = spy(context)
        whenever(spyContext.getSystemService(Context.LAYOUT_INFLATER_SERVICE))
            .thenReturn(mockInflater)

        val realInflater = LayoutInflater.from(context)
        val overflowExpandedView =
            realInflater
                .cloneInContext(spyContext)
                .inflate(R.layout.bubble_bar_expanded_view, null, false) as BubbleBarExpandedView

        overflowExpandedView.bubbleLogger = BubbleLogger(uiEventLoggerFake)
        overflowExpandedView.mFeatureConfig = FakeBubbleFeatureConfig()
        overflowExpandedView.initialize(
            expandedViewManager,
            positioner,
            true /* isOverflow */,
            null, /* bubble */
            null, /* bubbleTaskView */
        )
        return overflowExpandedView to mockOverflowView
    }

    private fun inflateExpandedView(): BubbleBarExpandedView {
        val view =
            LayoutInflater.from(context).inflate(R.layout.bubble_bar_expanded_view, null, false)
                as BubbleBarExpandedView
        view.bubbleLogger = BubbleLogger(uiEventLoggerFake)
        view.mFeatureConfig = FakeBubbleFeatureConfig()
        view.mBubblePolicyHelper = bubblePolicyHelper
        return view
    }

    private fun BubbleBarExpandedView.menuView(): BubbleBarMenuView {
        return findViewByPredicate { it is BubbleBarMenuView }
    }

    private fun BubbleBarMenuView.actionViewWithText(text: CharSequence): View {
        val views = ArrayList<View>()
        findViewsWithText(views, text, View.FIND_VIEWS_WITH_TEXT)
        assertWithMessage("Expecting a single action with text '$text'").that(views).hasSize(1)
        // findViewsWithText returns the TextView, but the click listener is on the parent container
        return views.first().parent as View
    }
}
