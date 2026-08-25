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

package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.Region
import android.os.Looper
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.AndroidTestingRunner
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowInsets
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_ADD_INSETS_FRAME_PROVIDER
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REMOVE_INSETS_FRAME_PROVIDER
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestHandler
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.caption.TestCaptionController
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import android.view.WindowManager
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.whenever

/**
 * Tests for [WindowDecoration2].
 *
 * Build/Install/Run: atest WMShellUnitTests:WindowDecoration2Tests
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class WindowDecoration2Tests : ShellTestCase() {

    @JvmField @Rule val setFlagsRule = SetFlagsRule()

    private val mockContext = mock<Context>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockTaskSurface = mock<SurfaceControl>()
    private val mockSurfaceControl = mock<SurfaceControl>()
    private val mockShellTaskOrganizer = mock<ShellTaskOrganizer>()
    private val mockTransitions = mock<Transitions>()
    private val mockDisplay = mock<Display>()
    private val mockCaptionController = mock<CaptionController<WindowDecorLinearLayout>>()
    private val mockCaptionRelayoutResult = mock<CaptionController.CaptionRelayoutResult>()
    private val mockViewHost = mock<WindowDecorViewHost>()
    private val mockViewHostSupplier = mock<WindowDecorViewHostSupplier<WindowDecorViewHost>>()

    private val testHandler = TestHandler(Looper.getMainLooper())
    private val testDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
    private val testScope = TestScope(testDispatcher)
    private val stubStartTransaction = StubTransaction()
    private val stubFinishTransaction = StubTransaction()

    @Before
    fun setUp() {
        whenever(mockContext.createConfigurationContext(any())).thenReturn(context)
        whenever(mockDisplayController.getDisplay(DEFAULT_DISPLAY)).thenReturn(mockDisplay)
        whenever(mockDisplayController.getDisplayContext(anyInt())).thenReturn(mContext)
        whenever(
                mockCaptionController.relayout(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mockCaptionRelayoutResult)
        whenever(mockTaskSurface.isValid).thenReturn(true)
        doReturn(mockSurfaceControl).whenever(mockViewHost).surfaceControl
        doReturn(mockViewHost).whenever(mockViewHostSupplier).acquire(any(), any())
    }

    @Test
    fun releaseViewsIfNeeded_viewsReleasedWhenFontWeightChanges() =
        testScope.runTest {
            val taskInfo1 =
                createFreeformTask().apply {
                    isVisible = true
                    configuration.fontWeightAdjustment = 300
                }
            TestWindowDecoration(taskInfo1).use {
                it.relayout(
                    taskInfo = taskInfo1,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    hasGlobalFocus = true,
                    displayExclusionRegion = Region.obtain(),
                )
                val firstRelayoutController = it.captionController as TestCaptionController

                val taskInfo2 =
                    createFreeformTask().apply {
                        isVisible = true
                        configuration.fontWeightAdjustment = 500
                    }
                it.relayout(
                    taskInfo = taskInfo2,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    hasGlobalFocus = true,
                    displayExclusionRegion = Region.obtain(),
                )
                val secondRelayoutController = it.captionController as TestCaptionController

                assertThat(firstRelayoutController).isNotEqualTo(secondRelayoutController)
                assertThat(firstRelayoutController.closed).isTrue()
                assertThat(secondRelayoutController.closed).isFalse()
            }
        }

    @Test
    fun captionTypeChanged_swapInsetSources_shouldHappenInASingleTransaction() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            TestWindowDecoration(taskInfo).use {
                it.relayout(
                    taskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    hasGlobalFocus = true,
                    isCaptionVisible = true,
                    displayExclusionRegion = Region.obtain(),
                )
                val appHeaderController = it.captionController as TestCaptionController

                val pinnedWct = WindowContainerTransaction()
                it.relayout(
                    taskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_PINNED,
                    hasGlobalFocus = true,
                    isCaptionVisible = true,
                    wct = pinnedWct,
                    displayExclusionRegion = Region.obtain(),
                )
                val appPinnedController = it.captionController as TestCaptionController

                assertThat(appHeaderController).isNotEqualTo(appPinnedController)
                assertThat(appHeaderController.closed).isTrue()
                assertThat(appPinnedController.closed).isFalse()
                pinnedWct.assertRemoveInsetsSource(taskInfo.token)
                pinnedWct.assertAddInsetsSource(taskInfo.token)
            }
        }

    @Test
    fun captionTypeChanged_toNoCaption_removesCaptionInsets() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            TestWindowDecoration(taskInfo).use {
                it.relayout(
                    taskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    hasGlobalFocus = true,
                    isCaptionVisible = true,
                    displayExclusionRegion = Region.obtain(),
                )
                val appHeaderController = it.captionController as TestCaptionController

                val noCaptionWct = WindowContainerTransaction()
                it.relayout(
                    taskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.NO_CAPTION,
                    hasGlobalFocus = true,
                    isCaptionVisible = false,
                    wct = noCaptionWct,
                    displayExclusionRegion = Region.obtain(),
                )

                assertThat(it.captionController).isNull()
                assertThat(appHeaderController.closed).isTrue()
                noCaptionWct.assertRemoveInsetsSource(taskInfo.token)
            }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PRESERVE_CAPTION_INSETS_FOR_INVISIBLE_TASKS)
    fun relayout_invisibleTask_doesNotRemoveCaptionInsets() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            val decoration = TestWindowDecoration(taskInfo)
            decoration.relayout(
                taskInfo = taskInfo,
                captionType = CaptionController.CaptionType.APP_HEADER,
                hasGlobalFocus = true,
                isCaptionVisible = true,
                displayExclusionRegion = Region.obtain(),
            )
            val controller = decoration.captionController as TestCaptionController

            val invisibleWct = WindowContainerTransaction()
            val invisibleTaskInfo = createFreeformTask().apply { isVisible = false }
            decoration.relayout(
                taskInfo = invisibleTaskInfo,
                captionType = CaptionController.CaptionType.APP_HEADER,
                hasGlobalFocus = false,
                isCaptionVisible = false,
                wct = invisibleWct,
                displayExclusionRegion = Region.obtain(),
            )

            // Views should be released and controller closed, but insets are NOT removed from WCT
            assertThat(controller.closed).isTrue()
            assertThat(decoration.captionController).isNull()
            assertThat(
                invisibleWct.hierarchyOps.any { op ->
                    op.type == HIERARCHY_OP_TYPE_REMOVE_INSETS_FRAME_PROVIDER &&
                        op.container == taskInfo.token.asBinder() &&
                        op.insetsFrameProvider?.type == WindowInsets.Type.captionBar()
                }
            ).isFalse()
        }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PRESERVE_CAPTION_INSETS_FOR_INVISIBLE_TASKS)
    fun relayout_invisibleTask_flagDisabled_removesCaptionInsets() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            val decoration = TestWindowDecoration(taskInfo)
            decoration.relayout(
                taskInfo = taskInfo,
                captionType = CaptionController.CaptionType.APP_HEADER,
                hasGlobalFocus = true,
                isCaptionVisible = true,
                displayExclusionRegion = Region.obtain(),
            )
            val controller = decoration.captionController as TestCaptionController

            val invisibleWct = WindowContainerTransaction()
            val invisibleTaskInfo = createFreeformTask().apply { isVisible = false }
            decoration.relayout(
                taskInfo = invisibleTaskInfo,
                captionType = CaptionController.CaptionType.APP_HEADER,
                hasGlobalFocus = false,
                isCaptionVisible = false,
                wct = invisibleWct,
                displayExclusionRegion = Region.obtain(),
            )

            // When flag is disabled, insets should be removed from WCT on invisible
            assertThat(controller.closed).isTrue()
            assertThat(decoration.captionController).isNull()
            assertThat(
                invisibleWct.hierarchyOps.any { op ->
                    op.type == HIERARCHY_OP_TYPE_REMOVE_INSETS_FRAME_PROVIDER &&
                        op.container == taskInfo.token.asBinder() &&
                        op.insetsFrameProvider?.type == WindowInsets.Type.captionBar()
                }
            ).isTrue()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PRESERVE_CAPTION_INSETS_FOR_INVISIBLE_TASKS)
    fun close_whenPreviouslyInvisible_removesCaptionInsets() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            val decoration = TestWindowDecoration(taskInfo)
            decoration.relayout(
                taskInfo = taskInfo,
                captionType = CaptionController.CaptionType.APP_HEADER,
                hasGlobalFocus = true,
                isCaptionVisible = true,
                displayExclusionRegion = Region.obtain(),
            )

            val invisibleWct = WindowContainerTransaction()
            val invisibleTaskInfo = createFreeformTask().apply { isVisible = false }
            decoration.relayout(
                taskInfo = invisibleTaskInfo,
                captionType = CaptionController.CaptionType.APP_HEADER,
                hasGlobalFocus = false,
                isCaptionVisible = false,
                wct = invisibleWct,
                displayExclusionRegion = Region.obtain(),
            )
            assertThat(decoration.captionController).isNull()

            decoration.close()
            runCurrent()
            verify(mockTransitions).startTransition(
                eq(WindowManager.TRANSIT_CHANGE),
                argThat {
                    this.hierarchyOps.any { op ->
                        op.type == HIERARCHY_OP_TYPE_REMOVE_INSETS_FRAME_PROVIDER &&
                            op.container == taskInfo.token.asBinder() &&
                            op.insetsFrameProvider?.type == WindowInsets.Type.captionBar()
                    }
                },
                isNull(),
            )
        }

    private fun WindowContainerTransaction.assertAddInsetsSource(token: WindowContainerToken) {
        assertThat(
                hierarchyOps.any { op ->
                    op.type == HIERARCHY_OP_TYPE_ADD_INSETS_FRAME_PROVIDER &&
                        op.container == token.asBinder() &&
                        op.insetsFrameProvider?.type == WindowInsets.Type.captionBar()
                }
            )
            .isTrue()
    }

    private fun WindowContainerTransaction.assertRemoveInsetsSource(token: WindowContainerToken) {
        assertThat(
                hierarchyOps.any { op ->
                    op.type == HIERARCHY_OP_TYPE_REMOVE_INSETS_FRAME_PROVIDER &&
                        op.container == token.asBinder() &&
                        op.insetsFrameProvider?.type == WindowInsets.Type.captionBar()
                }
            )
            .isTrue()
    }

    @Test
    fun relayout_clearsShadowsWhenNullOrInvalid() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            TestWindowDecoration(taskInfo).use {
                // First relayout with valid border and box shadow settings.
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        isCaptionVisible = false,
                        boxShadowSettingsIds = intArrayOf(R.style.BoxShadowParamsKeyFocused),
                        borderSettingsId = R.style.BorderSettingsFocusedDark,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = true,
                    ),
                    StubTransaction(),
                    StubTransaction(),
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                // Second relayout with null/invalid border and box shadow settings;
                // should clear them.
                val mockStartT = spy(StubTransaction())
                val mockFinishT = spy(StubTransaction())
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        isCaptionVisible = false,
                        boxShadowSettingsIds = null,
                        shadowRadiusId = android.content.res.Resources.ID_NULL,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = true,
                    ),
                    mockStartT,
                    mockFinishT,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                verify(mockStartT)
                    .setBoxShadowSettings(eq(mockSurfaceControl), argThat { boxShadows.isEmpty() })
                verify(mockStartT)
                    .setBorderSettings(eq(mockSurfaceControl), argThat { strokeWidth == 0.0f })

                // Third relayout with null/invalid settings; should not redundantly clear border
                // or box shadow.
                val mockStartT2 = spy(StubTransaction())
                val mockFinishT2 = spy(StubTransaction())
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        isCaptionVisible = false,
                        boxShadowSettingsIds = null,
                        shadowRadiusId = android.content.res.Resources.ID_NULL,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = true,
                    ),
                    mockStartT2,
                    mockFinishT2,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                verify(mockStartT2, never()).setBoxShadowSettings(any(), any())
                verify(mockStartT2, never()).setBorderSettings(any(), any())
                verify(mockFinishT2, never()).setBoxShadowSettings(any(), any())
                verify(mockFinishT2, never()).setBorderSettings(any(), any())
            }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun relayout_shouldUpdateTaskSurfaceOutlineFalse_clearsBorderAndBoxShadow() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            TestWindowDecoration(taskInfo).use {
                // First relayout in freeform mode with valid border and box shadow settings.
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        isCaptionVisible = false,
                        boxShadowSettingsIds = intArrayOf(R.style.BoxShadowParamsKeyFocused),
                        borderSettingsId = R.style.BorderSettingsFocusedDark,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = true,
                    ),
                    StubTransaction(),
                    StubTransaction(),
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                // Second relayout transitioning to fullscreen; should clear border and box shadow.
                val mockStartT = spy(StubTransaction())
                val mockFinishT = spy(StubTransaction())
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        isCaptionVisible = false,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = false,
                    ),
                    mockStartT,
                    mockFinishT,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                verify(mockStartT)
                    .setBoxShadowSettings(eq(mockSurfaceControl), argThat { boxShadows.isEmpty() })
                verify(mockStartT)
                    .setBorderSettings(eq(mockSurfaceControl), argThat { strokeWidth == 0.0f })
                verify(mockFinishT)
                    .setBoxShadowSettings(eq(mockSurfaceControl), argThat { boxShadows.isEmpty() })
                verify(mockFinishT)
                    .setBorderSettings(eq(mockSurfaceControl), argThat { strokeWidth == 0.0f })

                // Third relayout in fullscreen; should not redundantly clear border or box shadow.
                val mockStartT2 = spy(StubTransaction())
                val mockFinishT2 = spy(StubTransaction())
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        isCaptionVisible = false,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = false,
                    ),
                    mockStartT2,
                    mockFinishT2,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                verify(mockStartT2, never()).setBoxShadowSettings(any(), any())
                verify(mockStartT2, never()).setBorderSettings(any(), any())
                verify(mockFinishT2, never()).setBoxShadowSettings(any(), any())
                verify(mockFinishT2, never()).setBorderSettings(any(), any())
            }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun relayout_fullscreenTask_doesNotSetBorderOrBoxShadow() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            TestWindowDecoration(taskInfo).use {
                val mockStartT = spy(StubTransaction())
                val mockFinishT = spy(StubTransaction())
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        isCaptionVisible = false,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = false,
                    ),
                    mockStartT,
                    mockFinishT,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                verify(mockStartT, never()).setBoxShadowSettings(any(), any())
                verify(mockStartT, never()).setBorderSettings(any(), any())
                verify(mockFinishT, never()).setBoxShadowSettings(any(), any())
                verify(mockFinishT, never()).setBorderSettings(any(), any())
            }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun relayout_updatesCornerRadiusPropertyAnimator() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            val cornerRadiusId = 123
            val cornerRadius = 20
            mContext.getOrCreateTestableResources().addOverride(cornerRadiusId, cornerRadius)

            whenever(mockDisplayController.getDisplayContext(taskInfo.displayId))
                .thenReturn(mockContext)

            TestWindowDecoration(taskInfo).use {
                val mockStartT = spy(StubTransaction())
                val mockFinishT = spy(StubTransaction())
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        cornerRadiusId = cornerRadiusId,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = true,
                    ),
                    mockStartT,
                    mockFinishT,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                verify(mockFinishT).setCornerRadius(mockSurfaceControl, cornerRadius.toFloat())
            }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun createPropertyValuesHolderForAnimation_returnsHolder() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            val cornerRadiusId = 123
            val cornerRadius = 20
            mContext.getOrCreateTestableResources().addOverride(cornerRadiusId, cornerRadius)
            val newCornerRadiusId = 124
            val newCornerRadius = 30
            mContext.getOrCreateTestableResources().addOverride(newCornerRadiusId, newCornerRadius)

            whenever(mockDisplayController.getDisplayContext(taskInfo.displayId))
                .thenReturn(mockContext)

            TestWindowDecoration(taskInfo).use {
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        cornerRadiusId = 123,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = true,
                    ),
                    StubTransaction(),
                    StubTransaction(),
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        hasGlobalFocus = true,
                        displayExclusionRegion = Region.obtain(),
                        cornerRadiusId = newCornerRadiusId,
                        inSyncWithTransition = true,
                        shouldUpdateTaskSurfaceOutline = true,
                    ),
                    StubTransaction(),
                    StubTransaction(),
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )

                val holder = it.createPropertyValuesHolderForAnimation()
                assertThat(holder).isNotNull()
                assertThat(holder?.propertyValuesHolder).isNotNull()
                assertThat(holder?.propertyUpdater).isNotNull()
            }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun relayout_doesNotCrash_whenDisplayContextIsNull() =
        testScope.runTest {
            val taskInfo = createFreeformTask(displayId = 5).apply { isVisible = true }
            // Return null whenever display is queried
            whenever(mockDisplayController.getDisplayContext(taskInfo.displayId)).thenReturn(null)
            whenever(mockDisplayController.getDisplay(taskInfo.displayId)).thenReturn(null)
            TestWindowDecoration(taskInfo).use {
                // Provide a changed configuration to trigger updateDecorWindowContext
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                    ),
                    stubStartTransaction,
                    stubFinishTransaction,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )
                // Verify it did not crash
            }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun relayout_usesDisplayContext_forConfigurationContext() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            val mockDisplayContext = mock<Context>()
            val mockConfigContext =
                mock<Context>().apply { whenever(this.resources).thenReturn(mock()) }
            whenever(mockDisplayController.getDisplayContext(any())).thenReturn(mockDisplayContext)
            whenever(mockDisplayContext.createConfigurationContext(any()))
                .thenReturn(mockConfigContext)

            TestWindowDecoration(taskInfo).use {
                it.relayout(
                    WindowDecoration2.RelayoutParams(
                        runningTaskInfo = taskInfo,
                        captionType = CaptionController.CaptionType.APP_HEADER,
                    ),
                    stubStartTransaction,
                    stubFinishTransaction,
                    WindowContainerTransaction(),
                    mockTaskSurface,
                )
                verify(mockDisplayContext).createConfigurationContext(any())
                assertThat(it.decorWindowContext).isEqualTo(mockConfigContext)
            }
        }

    @Test
    fun relayout_invisibleTask_calculatesLastValidDragAreaBeforeReleasingViews() =
        testScope.runTest {
            val taskInfo = createFreeformTask().apply { isVisible = true }
            TestWindowDecoration(taskInfo).use {
                it.relayout(
                    taskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    hasGlobalFocus = true,
                    displayExclusionRegion = Region.obtain(),
                )
                val controller = it.captionController as TestCaptionController
                val expectedDragArea = Rect(0, 0, 100, 100)
                controller.validDragArea = expectedDragArea

                val invisibleTaskInfo = createFreeformTask().apply { isVisible = false }
                it.relayout(
                    taskInfo = invisibleTaskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    hasGlobalFocus = true,
                    displayExclusionRegion = Region.obtain(),
                )

                assertThat(controller.closed).isTrue()
                assertThat(it.captionController).isNull()
                assertThat(it.getValidDragArea()).isEqualTo(expectedDragArea)
            }
        }

    private inner class TestWindowDecoration(taskInfo: RunningTaskInfo) :
        WindowDecoration2<WindowDecorLinearLayout>(
            taskInfo,
            mockContext,
            mockDisplayController,
            mockTaskSurface,
            { mockSurfaceControl },
            mockShellTaskOrganizer,
            testHandler,
            testScope,
            mockTransitions,
        ) {

        override fun calculateValidDragArea(displayId: Int): Rect? = null

        override fun createCaptionController(
            captionType: CaptionController.CaptionType
        ): CaptionController<WindowDecorLinearLayout>? =
            if (captionType == CaptionController.CaptionType.NO_CAPTION) {
                null
            } else {
                TestCaptionController(
                    captionType,
                    taskInfo,
                    mockViewHostSupplier,
                    testScope = testScope,
                )
            }

        override fun relayout(
            targetTaskInfo: RunningTaskInfo,
            hasGlobalFocus: Boolean,
            displayExclusionRegion: Region,
        ) {}

        /** Creates a [RelayoutParams] object and calls [WindowDecoration2.relayout]. */
        fun relayout(
            taskInfo: RunningTaskInfo,
            captionType: CaptionController.CaptionType = CaptionController.CaptionType.NO_CAPTION,
            hasGlobalFocus: Boolean = true,
            displayExclusionRegion: Region = Region.obtain(),
            isCaptionVisible: Boolean = false,
            wct: WindowContainerTransaction = WindowContainerTransaction(),
        ) {
            relayout(
                RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = captionType,
                    hasGlobalFocus = hasGlobalFocus,
                    displayExclusionRegion = displayExclusionRegion,
                    isCaptionVisible = isCaptionVisible,
                ),
                stubStartTransaction,
                stubFinishTransaction,
                wct,
                mockTaskSurface,
            )
        }
    }
}
