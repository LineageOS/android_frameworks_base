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

package com.android.wm.shell.windowdecor

import android.app.ActivityManager
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.LayoutInflater
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.WindowInsets.Type.systemBars
import android.view.WindowManager
import android.widget.ImageButton
import android.window.DesktopExperienceFlags
import androidx.core.graphics.toPointF
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.Flags as WmShellFlags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.shared.bubbles.FakeBubbleFeatureConfig
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_UNDEFINED
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.windowdecor.WindowDecoration2.SurfaceControlViewHostFactory
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalSystemViewContainer
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalViewHostViewContainer
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.OPACITY_38
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.whenever

/**
 * Tests for [HandleMenu].
 *
 * Build/Install/Run: atest WMShellUnitTests:HandleMenuTest
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner::class)
class HandleMenuTest : ShellTestCase() {
    @Mock private lateinit var mockDesktopWindowDecoration: DesktopModeWindowDecoration
    @Mock private lateinit var mockWindowManager: WindowManager
    @Mock private lateinit var displayController: DisplayController
    @Mock private lateinit var mockDisplay: Display
    @Mock private lateinit var mockSurfaceControl: SurfaceControl
    @Mock private lateinit var splitScreenController: SplitScreenController
    @Mock private lateinit var displayLayout: DisplayLayout
    @Mock private lateinit var mockSurfaceControlViewHost: SurfaceControlViewHost
    @Mock private lateinit var mockTaskResourceLoader: WindowDecorTaskResourceLoader
    @Mock private lateinit var mockWindowDecorationActions: WindowDecorationActions
    @Mock private lateinit var mockAppIcon: Bitmap
    @Mock private lateinit var mockDesktopModeUiEventLogger: DesktopModeUiEventLogger
    @Mock private lateinit var mockSurfaceControlViewHostFactory: SurfaceControlViewHostFactory

    private val decorThemeUtilFactory = DecorThemeUtil.Factory()
    private val bubbleFeatureConfig = FakeBubbleFeatureConfig()
    private val handleMenuFactory = HandleMenu.HandleMenuFactory
    private lateinit var handleMenu: HandleMenu

    @Before
    fun setUp() {
        val mockAdditionalViewHostViewContainer =
            AdditionalViewHostViewContainer(
                mock(SurfaceControl::class.java),
                mockSurfaceControlViewHost,
            ) {
                SurfaceControl.Transaction()
            }
        val menuView =
            LayoutInflater.from(mContext)
                .inflate(R.layout.desktop_mode_window_decor_handle_menu, null)
        whenever(
                mockDesktopWindowDecoration.addWindow(
                    anyInt(),
                    any(),
                    any(),
                    any(),
                    anyInt(),
                    anyInt(),
                    anyInt(),
                    anyInt(),
                )
            )
            .thenReturn(mockAdditionalViewHostViewContainer)
        whenever(
                mockDesktopWindowDecoration.addWindow(
                    any<View>(),
                    any(),
                    any(),
                    any(),
                    anyInt(),
                    anyInt(),
                    anyInt(),
                    anyInt(),
                )
            )
            .thenReturn(mockAdditionalViewHostViewContainer)
        mockDesktopWindowDecoration.mDecorationContainerSurface = mockSurfaceControl
        mockDesktopWindowDecoration.mDisplay = mockDisplay
        whenever(mockAdditionalViewHostViewContainer.view).thenReturn(menuView)
        whenever(displayController.getDisplayLayout(anyInt())).thenReturn(displayLayout)
        whenever(displayLayout.width()).thenReturn(DISPLAY_BOUNDS.width())
        whenever(displayLayout.height()).thenReturn(DISPLAY_BOUNDS.height())
        whenever(displayLayout.isLandscape).thenReturn(true)
        whenever(mockSurfaceControlViewHostFactory.create(any(), any(), any(), any()))
            .thenReturn(mockSurfaceControlViewHost)
        mContext.orCreateTestableResources.apply {
            addOverride(R.dimen.desktop_mode_handle_menu_width, MENU_WIDTH)
            addOverride(R.dimen.desktop_mode_handle_menu_height, MENU_HEIGHT)
            addOverride(R.dimen.desktop_mode_handle_menu_margin_top, MENU_TOP_MARGIN)
            addOverride(R.dimen.desktop_mode_handle_menu_padding_left_bottom_right, MENU_PADDING)
            addOverride(
                R.dimen.desktop_mode_handle_menu_pill_spacing_margin,
                MENU_PILL_SPACING_MARGIN,
            )
        }
        mockDesktopWindowDecoration.mDecorWindowContext = mContext
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX)
    fun testFullscreenMenuUsesSystemViewContainer() = runTest {
        createTaskInfo(WINDOWING_MODE_FULLSCREEN, SPLIT_POSITION_UNDEFINED)
        val handleMenu = createAndShowHandleMenu(SPLIT_POSITION_UNDEFINED)
        assertTrue(handleMenu.handleMenuViewContainer is AdditionalSystemViewContainer)
        // Verify menu is created at coordinates that, when added to WindowManager,
        // show at the top-center of display.
        val expected = Point(DISPLAY_BOUNDS.centerX() - MENU_WIDTH / 2, MENU_TOP_MARGIN)
        assertEquals(expected.toPointF(), handleMenu.handleMenuPosition)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX)
    fun testFreeformMenu_usesViewHostViewContainer() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM, SPLIT_POSITION_UNDEFINED)
        handleMenu = createAndShowHandleMenu(SPLIT_POSITION_UNDEFINED)
        assertTrue(handleMenu.handleMenuViewContainer is AdditionalViewHostViewContainer)
        // Verify menu is created near top-left of task.
        val expected = Point(0, MENU_TOP_MARGIN)
        assertEquals(expected.toPointF(), handleMenu.handleMenuPosition)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX)
    fun testSplitLeftMenu_usesSystemViewContainer() = runTest {
        createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, SPLIT_POSITION_TOP_OR_LEFT)
        handleMenu = createAndShowHandleMenu(SPLIT_POSITION_TOP_OR_LEFT)
        assertTrue(handleMenu.handleMenuViewContainer is AdditionalSystemViewContainer)
        // Verify menu is created at coordinates that, when added to WindowManager,
        // show at the top-center of split left task.
        val expected = Point(SPLIT_LEFT_BOUNDS.centerX() - MENU_WIDTH / 2, MENU_TOP_MARGIN)
        assertEquals(expected.toPointF(), handleMenu.handleMenuPosition)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX)
    fun testSplitRightMenu_usesSystemViewContainer() = runTest {
        createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, SPLIT_POSITION_BOTTOM_OR_RIGHT)
        handleMenu = createAndShowHandleMenu(SPLIT_POSITION_BOTTOM_OR_RIGHT)
        assertTrue(handleMenu.handleMenuViewContainer is AdditionalSystemViewContainer)
        // Verify menu is created at coordinates that, when added to WindowManager,
        // show at the top-center of split right task.
        val expected = Point(SPLIT_RIGHT_BOUNDS.centerX() - MENU_WIDTH / 2, MENU_TOP_MARGIN)
        assertEquals(expected.toPointF(), handleMenu.handleMenuPosition)
    }

    @Test
    fun testCreate_forceShowSystemBars_usesSystemViewContainer() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)

        handleMenu = createAndShowHandleMenu(forceShowSystemBars = true)

        // Only AdditionalSystemViewContainer supports force showing system bars.
        assertTrue(handleMenu.handleMenuViewContainer is AdditionalSystemViewContainer)
    }

    @Test
    fun testCreate_forceShowSystemBars() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)

        handleMenu = createAndShowHandleMenu(forceShowSystemBars = true)

        val types =
            (handleMenu.handleMenuViewContainer as AdditionalSystemViewContainer)
                .lp
                .forciblyShownTypes
        assertTrue((types and systemBars()) != 0)
    }

    @Test
    fun testCreate_loadsAppInfoInBackground() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)

        handleMenu = createAndShowHandleMenu()
        advanceUntilIdle()

        assertThat(handleMenu.handleMenuView!!.appNameView.text).isEqualTo(APP_NAME)
        val drawable = handleMenu.handleMenuView!!.appIconView.drawable as BitmapDrawable
        assertThat(drawable.bitmap).isEqualTo(mockAppIcon)
    }

    @Test
    @DisableFlags(FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    fun splitButton_onDefaultDisplay_flagOff_isVisible() = runTest {
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN, displayId = DEFAULT_DISPLAY)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val splitButton =
            handleMenuView.windowingPillView.findViewById<View>(R.id.split_screen_button)
        assertThat(splitButton.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @DisableFlags(FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    fun splitButton_onExternalDisplay_flagOff_isGone() = runTest {
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN, displayId = EXTERNAL_DISPLAY_ID)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val splitButton =
            handleMenuView.windowingPillView.findViewById<View>(R.id.split_screen_button)
        assertThat(splitButton.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    fun splitButton_onExternalDisplay_flagOn_isVisible() = runTest {
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN, displayId = EXTERNAL_DISPLAY_ID)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val splitButton =
            handleMenuView.windowingPillView.findViewById<View>(R.id.split_screen_button)
        assertThat(splitButton.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    fun splitButton_onDefaultDisplay_flagOn_isVisible() = runTest {
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN, displayId = DEFAULT_DISPLAY)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val splitButton =
            handleMenuView.windowingPillView.findViewById<View>(R.id.split_screen_button)
        assertThat(splitButton.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun testDisabledIconOpacity_is38Percent() = runTest {
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN, displayId = DEFAULT_DISPLAY)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val fullscreenBtn =
            handleMenuView.windowingPillView.findViewById<ImageButton>(R.id.fullscreen_button)

        assertThat(fullscreenBtn.isEnabled).isFalse()
        assertThat(fullscreenBtn.imageAlpha).isEqualTo(OPACITY_38)
    }

    @Test
    fun testWindowingPill_shownWhenConfigured() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)
        handleMenu = createAndShowHandleMenu(shouldShowWindowingPill = true)

        val windowingPill = handleMenu.handleMenuView!!.windowingPillView
        assertThat(windowingPill.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun testWindowingPill_hiddenWhenConfigured() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)
        handleMenu = createAndShowHandleMenu(shouldShowWindowingPill = false)

        val windowingPill = handleMenu.handleMenuView!!.windowingPillView
        assertThat(windowingPill.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun relayout_shouldShowWindowingPillFalse_doesNotCrash() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)
        handleMenu = createAndShowHandleMenu(shouldShowWindowingPill = false)

        // Relayout should not crash even if shouldShowWindowingPill is false
        handleMenu.relayout(
            SurfaceControl.Transaction(),
            mContext.resources.configuration,
            captionX = 0,
            captionY = 0,
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX, Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    fun testFullscreenHeaderMenu_positionsAtEdge() = runTest {
        createTaskInfo(WINDOWING_MODE_FULLSCREEN, SPLIT_POSITION_UNDEFINED)
        val handleMenu =
            createAndShowHandleMenu(
                splitPosition = SPLIT_POSITION_UNDEFINED,
                layoutResId = R.layout.desktop_mode_fullscreen_header,
            )
        // Verify menu is created at coordinates that, when added to WindowManager,
        // show at the top-start of display (0 for LTR).
        val expected = Point(0, MENU_TOP_MARGIN)
        assertEquals(expected.toPointF(), handleMenu.handleMenuPosition)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_MENU_BELOW_HEADER)
    fun testAppPill_shownWhenConfigured() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)
        handleMenu = createAndShowHandleMenu(shouldShowAppPill = true)

        val appPill = handleMenu.handleMenuView!!.appPill
        assertThat(appPill.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_MENU_BELOW_HEADER)
    fun testAppPill_hiddenWhenConfigured() = runTest {
        createTaskInfo(WINDOWING_MODE_FULLSCREEN)
        handleMenu = createAndShowHandleMenu(shouldShowAppPill = false)

        val appPill = handleMenu.handleMenuView!!.appPill
        assertThat(appPill.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_MENU_BELOW_HEADER)
    fun relayout_shouldShowAppPill_doesNotCrash() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)
        handleMenu = createAndShowHandleMenu(shouldShowAppPill = false)

        // Relayout should not crash even if shouldShowAppPill is false
        handleMenu.relayout(
            SurfaceControl.Transaction(),
            mContext.resources.configuration,
            captionX = 0,
            captionY = 0,
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_MENU_BELOW_HEADER)
    fun offsetCaptionHeight_placesMenuBelowCaption() = runTest {
        createTaskInfo(WINDOWING_MODE_FREEFORM)
        handleMenu = createAndShowHandleMenu(shouldOffsetMenuBelowHeader = true)

        // Verify menu is shifted below caption
        assertEquals((MENU_TOP_MARGIN + CAPTION_HEIGHT).toFloat(), handleMenu.handleMenuPosition.y)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX, Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    fun testSplitRightFullscreenHeaderMenu_positionsAtEdge() = runTest {
        createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, SPLIT_POSITION_BOTTOM_OR_RIGHT)
        val handleMenu =
            createAndShowHandleMenu(
                splitPosition = SPLIT_POSITION_BOTTOM_OR_RIGHT,
                layoutResId = R.layout.desktop_mode_fullscreen_header,
            )
        // Verify menu is created at coordinates that, when added to WindowManager,
        // show at the top-start of the split task (SPLIT_RIGHT_BOUNDS.left for LTR).
        val expected = Point(SPLIT_RIGHT_BOUNDS.left, MENU_TOP_MARGIN)
        assertEquals(expected.toPointF(), handleMenu.handleMenuPosition)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX, Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    fun testFullscreenHeaderMenu_withCaptionY_positionsWithOffset() = runTest {
        createTaskInfo(WINDOWING_MODE_FULLSCREEN, SPLIT_POSITION_UNDEFINED)
        val captionY = 50
        val handleMenu =
            createAndShowHandleMenu(
                splitPosition = SPLIT_POSITION_UNDEFINED,
                layoutResId = R.layout.desktop_mode_fullscreen_header,
                captionY = captionY,
            )
        // Verify menu is created at coordinates that account for captionY (status bar height).
        val expected = Point(0, captionY + MENU_TOP_MARGIN)
        assertEquals(expected.toPointF(), handleMenu.handleMenuPosition)
    }

    @Test
    @DisableFlags(WmShellFlags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    fun bubbleButton_flagOff_isHidden() = runTest {
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val bubbleButton = handleMenuView.windowingPillView.findViewById<View>(R.id.floating_button)
        assertThat(bubbleButton.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(WmShellFlags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    fun bubbleButton_flagOn_appBubblesNotSupported_isHidden() = runTest {
        bubbleFeatureConfig.areAppBubblesSupported = false
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val bubbleButton = handleMenuView.windowingPillView.findViewById<View>(R.id.floating_button)
        assertThat(bubbleButton.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(WmShellFlags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    fun bubbleButton_flagOn_inSplitScreen_isHidden() = runTest {
        createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, SPLIT_POSITION_TOP_OR_LEFT)
        splitScreenController.stub { on { isTaskInSplitScreen(anyInt()) } doReturn true }
        handleMenu = createAndShowHandleMenu(SPLIT_POSITION_TOP_OR_LEFT)
        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val bubbleButton = handleMenuView.windowingPillView.findViewById<View>(R.id.floating_button)
        assertThat(bubbleButton.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(WmShellFlags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN)
    fun bubbleButton_flagOn_appBubblesSupported_isVisible() = runTest {
        bubbleFeatureConfig.areAppBubblesSupported = true
        createTaskInfo(windowingMode = WINDOWING_MODE_FULLSCREEN)
        val handleMenu = createAndShowHandleMenu()

        val handleMenuView =
            checkNotNull(handleMenu.handleMenuView) { "Expected non-null handle menu view" }
        val bubbleButton = handleMenuView.windowingPillView.findViewById<View>(R.id.floating_button)
        assertThat(bubbleButton.visibility).isEqualTo(View.VISIBLE)
    }

    private suspend fun createTaskInfo(
        windowingMode: Int,
        splitPosition: Int? = null,
        displayId: Int = DEFAULT_DISPLAY,
    ) {
        val taskDescriptionBuilder =
            ActivityManager.TaskDescription.Builder().setBackgroundColor(Color.YELLOW)
        val bounds =
            when (windowingMode) {
                WINDOWING_MODE_FULLSCREEN -> DISPLAY_BOUNDS
                WINDOWING_MODE_FREEFORM -> FREEFORM_BOUNDS
                WINDOWING_MODE_MULTI_WINDOW -> {
                    checkNotNull(splitPosition)
                    if (splitPosition == SPLIT_POSITION_TOP_OR_LEFT) {
                        SPLIT_LEFT_BOUNDS
                    } else {
                        SPLIT_RIGHT_BOUNDS
                    }
                }
                else -> error("Unsupported windowing mode")
            }
        mockDesktopWindowDecoration.mTaskInfo =
            TestRunningTaskInfoBuilder()
                .setDisplayId(displayId)
                .setTaskDescriptionBuilder(taskDescriptionBuilder)
                .setWindowingMode(windowingMode)
                .setBounds(bounds)
                .setVisible(true)
                .build()
        if (windowingMode == WINDOWING_MODE_MULTI_WINDOW) {
            whenever(splitScreenController.getSplitPosition(any())).thenReturn(splitPosition)
            whenever(splitScreenController.getStageBounds(any(), any())).thenAnswer {
                (it.arguments.first() as Rect).set(SPLIT_LEFT_BOUNDS)
                (it.arguments[1] as Rect).set(SPLIT_RIGHT_BOUNDS)
            }
        }
        whenever(mockTaskResourceLoader.getNameAndHeaderIcon(mockDesktopWindowDecoration.mTaskInfo))
            .thenReturn(Pair(APP_NAME, mockAppIcon))
    }

    private fun TestScope.createAndShowHandleMenu(
        splitPosition: Int? = null,
        forceShowSystemBars: Boolean = false,
        shouldShowAppPill: Boolean = true,
        shouldShowWindowingPill: Boolean = true,
        shouldOffsetMenuBelowHeader: Boolean = false,
        layoutResId: Int? = null,
        captionY: Int = 0,
    ): HandleMenu {
        val layoutId =
            layoutResId
                ?: if (mockDesktopWindowDecoration.mTaskInfo.isFreeform) {
                    R.layout.desktop_mode_app_header
                } else {
                    R.layout.desktop_mode_app_handle
                }
        val captionX =
            when (mockDesktopWindowDecoration.mTaskInfo.windowingMode) {
                WINDOWING_MODE_FULLSCREEN -> (DISPLAY_BOUNDS.width() / 2) - (HANDLE_WIDTH / 2)
                WINDOWING_MODE_FREEFORM -> 0
                WINDOWING_MODE_MULTI_WINDOW -> {
                    checkNotNull(splitPosition)
                    if (splitPosition == SPLIT_POSITION_TOP_OR_LEFT) {
                        (SPLIT_LEFT_BOUNDS.width() / 2) - (HANDLE_WIDTH / 2)
                    } else {
                        SPLIT_LEFT_BOUNDS.width() + (SPLIT_RIGHT_BOUNDS.width() / 2) -
                            (HANDLE_WIDTH / 2)
                    }
                }
                else -> error("Invalid windowing mode")
            }
        val captionView = LayoutInflater.from(mContext).inflate(layoutId, null)
        val handleMenu =
            if (DesktopExperienceFlags.ENABLE_WINDOW_DECORATION_REFACTOR.isTrue) {
                handleMenuFactory.create(
                    StandardTestDispatcher(testScheduler),
                    this,
                    mContext,
                    mockDesktopWindowDecoration.mTaskInfo,
                    mockSurfaceControl,
                    mockDisplay,
                    WindowManagerWrapper(mockWindowManager),
                    mockWindowDecorationActions,
                    mockTaskResourceLoader,
                    layoutId,
                    splitScreenController,
                    shouldShowAppPill = shouldShowAppPill,
                    shouldShowWindowingPill = shouldShowWindowingPill,
                    shouldShowNewWindowButton = true,
                    shouldShowManageWindowsButton = false,
                    shouldShowChangeAspectRatioButton = false,
                    shouldShowGameControlsButton = false,
                    shouldShowDesktopModeButton = true,
                    shouldShowRestartButton = true,
                    shouldOffsetMenuBelowCaption = shouldOffsetMenuBelowHeader,
                    appToWebData = null,
                    mockDesktopModeUiEventLogger,
                    captionView = captionView,
                    captionWidth = HANDLE_WIDTH,
                    captionHeight = CAPTION_HEIGHT,
                    captionX = captionX,
                    captionY = captionY,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    surfaceControlViewHostFactory = mockSurfaceControlViewHostFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
            } else {
                handleMenuFactory.create(
                    StandardTestDispatcher(testScheduler),
                    this,
                    mockDesktopWindowDecoration,
                    WindowManagerWrapper(mockWindowManager),
                    mockWindowDecorationActions,
                    mockTaskResourceLoader,
                    layoutId,
                    splitScreenController,
                    shouldShowWindowingPill = shouldShowWindowingPill,
                    shouldShowNewWindowButton = true,
                    shouldShowManageWindowsButton = false,
                    shouldShowChangeAspectRatioButton = false,
                    shouldShowGameControlsButton = false,
                    shouldShowDesktopModeButton = true,
                    shouldShowRestartButton = true,
                    appToWebData = null,
                    mockDesktopModeUiEventLogger,
                    captionView = captionView,
                    captionWidth = HANDLE_WIDTH,
                    captionHeight = CAPTION_HEIGHT,
                    captionX = captionX,
                    captionY = captionY,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    surfaceControlViewHostFactory = mockSurfaceControlViewHostFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
            }
        handleMenu.show(
            openInAppOrBrowserClickListener = mock(),
            onOpenByDefaultClickListener = mock(),
            onCloseMenuClickListener = mock(),
            onOutsideTouchListener = mock(),
            onHandleMenuClicked = mock(),
            forceShowSystemBars = forceShowSystemBars,
        )
        return handleMenu
    }

    companion object {
        private val DISPLAY_BOUNDS = Rect(0, 0, 2560, 1600)
        private val FREEFORM_BOUNDS = Rect(500, 500, 2000, 1200)
        private val SPLIT_LEFT_BOUNDS = Rect(0, 0, 1280, 1600)
        private val SPLIT_RIGHT_BOUNDS = Rect(1280, 0, 2560, 1600)
        private const val MENU_WIDTH = 200
        private const val MENU_HEIGHT = 400
        private const val MENU_TOP_MARGIN = 10
        private const val MENU_PADDING = 20
        private const val MENU_PILL_SPACING_MARGIN = 4
        private const val CAPTION_HEIGHT = 50
        private const val HANDLE_WIDTH = 80
        private const val APP_NAME = "Test App"
        private const val EXTERNAL_DISPLAY_ID = 1
        private const val FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX =
            "com.android.window.flags.enable_non_default_display_split_bugfix"
    }
}
