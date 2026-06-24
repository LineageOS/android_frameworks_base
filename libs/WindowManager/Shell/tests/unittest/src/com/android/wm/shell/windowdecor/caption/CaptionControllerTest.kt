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

package com.android.wm.shell.windowdecor.caption

import android.content.Context
import android.graphics.Insets
import android.graphics.Matrix
import android.os.IBinder
import android.testing.AndroidTestingRunner
import android.view.Display
import android.view.InsetsBoundingRect
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets.Type.captionBar
import android.view.WindowInsets.Type.mandatorySystemGestures
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.testing.wm.util.StubTransaction
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.windowdecor.TaskFocusStateConsumer
import com.android.wm.shell.windowdecor.WindowDecoration2
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.never
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.check
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [CaptionController].
 *
 * Build/Install/Run: atest WMShellUnitTests:CaptionControllerTest
 */
@RunWith(AndroidTestingRunner::class)
@ExperimentalCoroutinesApi
class CaptionControllerTest : ShellTestCase() {
    private val mockSurfaceControl = mock<SurfaceControl>()
    private val mockViewHost = mock<WindowDecorViewHost>()
    private val mockViewHostSupplier = mock<WindowDecorViewHostSupplier<WindowDecorViewHost>>()

    private val mockTaskOrganizer = mock<ShellTaskOrganizer>()

    private val mockRootView = mock<TestCaptionView>()
    private val mockParentView = mock<ViewGroup>()
    private val mockWindowDecorViewHolder =
        mock<WindowDecorationViewHolder<WindowDecorationViewHolder.Data>>()

    private val stubStartTransaction = StubTransaction()
    private val stubFinishTransaction = StubTransaction()

    private val testDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
    private val testScope = TestScope(testDispatcher)

    @Before
    fun setUp() {
        doReturn(true).whenever(mockSurfaceControl).isValid
        doReturn(mockSurfaceControl).whenever(mockViewHost).surfaceControl
        doReturn(mockViewHost).whenever(mockViewHostSupplier).acquire(any(), any())

        doReturn(mockRootView).whenever(mockWindowDecorViewHolder).rootView
        doReturn(mockParentView).whenever(mockRootView).parent
    }

    @Test
    fun relayout_runBackgroundTaskBeforeSurfaceReleased() =
        testScope.runTest {
            val taskInfo = createFreeformTask()

            val target =
                TestCaptionController(
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        taskInfo = taskInfo,
                        windowDecorViewHostSupplier = mockViewHostSupplier,
                        taskOrganizer = mockTaskOrganizer,
                        testScope = testScope.backgroundScope,
                    )
                    .apply { shouldExcludeCaptionFromTaskSnapshotValue = true }

            val params =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                )
            target.relayout(
                params = params,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = mock<WindowContainerTransaction>(),
            )
            runCurrent()

            verify(mockTaskOrganizer).setExcludeLayersFromTaskSnapshot(any(), any())
        }

    @Test
    fun relayout_runBackgroundTaskAfterSurfaceReleased() =
        testScope.runTest {
            val taskInfo = createFreeformTask()

            val target =
                TestCaptionController(
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        taskInfo = taskInfo,
                        windowDecorViewHostSupplier = mockViewHostSupplier,
                        taskOrganizer = mockTaskOrganizer,
                        testScope = testScope.backgroundScope,
                    )
                    .apply { shouldExcludeCaptionFromTaskSnapshotValue = true }

            val params =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                )
            target.relayout(
                params = params,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = mock<WindowContainerTransaction>(),
            )
            doReturn(false).whenever(mockSurfaceControl).isValid
            runCurrent()

            verify(mockTaskOrganizer, never()).setExcludeLayersFromTaskSnapshot(any(), any())
        }

    @Test
    fun relayout_excludeCaptionFromTaskSnapshot_doesNotExcludeLayers() =
        testScope.runTest {
            val taskInfo = createFreeformTask()

            val target =
                TestCaptionController(
                        captionType = CaptionController.CaptionType.APP_HEADER,
                        taskInfo = taskInfo,
                        windowDecorViewHostSupplier = mockViewHostSupplier,
                        taskOrganizer = mockTaskOrganizer,
                        testScope = testScope.backgroundScope,
                    )
                    .apply { shouldExcludeCaptionFromTaskSnapshotValue = false }

            val params =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                )
            target.relayout(
                params = params,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = mock<WindowContainerTransaction>(),
            )
            runCurrent()

            verify(mockTaskOrganizer, never()).setExcludeLayersFromTaskSnapshot(any(), any())
        }

    @Test
    fun relayout_viewHolderCreated_updateViewHolderCalled() =
        testScope.runTest {
            val taskInfo = createFreeformTask()
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )
            val params =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                )

            assertFalse(target.updateViewHolderCalled)

            target.relayout(
                params = params,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = mock<WindowContainerTransaction>(),
            )

            assertTrue(target.updateViewHolderCalled)
            assertFalse(target.updateViewHolderParamHasGlobalFocus)
            assertFalse(target.updateViewHolderParamAnimatingTaskResizeOrReposition)
        }

    @Test
    fun relayout_viewHolderExists_updateViewHolderNotCalled() =
        testScope.runTest {
            val taskInfo = createFreeformTask()
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )
            val params =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                )

            // First relayout creates the view holder and calls updateViewHolder
            target.relayout(
                params = params,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = mock<WindowContainerTransaction>(),
            )
            assertTrue(target.updateViewHolderCalled)

            // Reset the flag
            target.updateViewHolderCalled = false

            // Second relayout should NOT call updateViewHolder again in the base class
            target.relayout(
                params = params,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = mock<WindowContainerTransaction>(),
            )
            assertFalse(target.updateViewHolderCalled)
        }

    @Test
    fun onAnimatingTaskRepositioningOrResize_called() =
        testScope.runTest {
            val taskInfo = createFreeformTask()
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )

            assertFalse(target.onAnimatingTaskRepositioningOrResizeCalled)

            target.onAnimatingTaskRepositioningOrResize(true)

            assertTrue(target.onAnimatingTaskRepositioningOrResizeCalled)
        }

    @Test
    fun constructor_mainScopeImmediateNonNull_linkedAndNotSame() =
        testScope.runTest {
            val taskInfo = createFreeformTask()
            val immediateDispatcher = StandardTestDispatcher(testScheduler)
            val immediateScope = CoroutineScope(immediateDispatcher)
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                    mainScopeImmediate = immediateScope,
                )

            assertNotSame(target.testMainControllerScope, target.testMainControllerScopeImmediate)

            // Verify they are active
            assertTrue(target.testMainControllerScope.isActive)
            assertTrue(target.testMainControllerScopeImmediate.isActive)

            // Cancel parent scope (testMainControllerScope) and verify immediate scope is also
            // cancelled
            target.testMainControllerScope.cancel()
            assertFalse(target.testMainControllerScopeImmediate.isActive)
        }

    @Test
    fun addCaptionInset_captionLayoutResultNotInitialized_doesNotCrash() =
        testScope.runTest {
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = createFreeformTask(),
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )
            // Verifies that calling addCaptionInset before relayout (when captionLayoutResult
            // is not initialized) does not throw an UninitializedPropertyAccessException.
            target.addCaptionInset(WindowContainerTransaction())
        }

    @Test
    fun checkTouchEventInCustomizableRegion_captionLayoutResultNotInitialized_returnsFalse() =
        testScope.runTest {
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = createFreeformTask(),
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )
            // Verifies that calling checkTouchEventInCustomizableRegion before relayout
            // returns false and does not throw an UninitializedPropertyAccessException.
            assertFalse(
                target.checkTouchEventInCustomizableRegion(
                    MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
                )
            )
        }

    @Test
    fun relayout_captionHides_removesCaptionInsets() =
        testScope.runTest {
            val taskInfo = createFreeformTask()
            taskInfo.isVisible = true

            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )

            // Pass 1: Relayout with caption visible
            val paramsVisible =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    isCaptionVisible = true,
                    shouldForceShowCaption = true,
                    isInsetSource = true,
                )
            val wct1 = mock<WindowContainerTransaction>()
            target.relayout(
                params = paramsVisible,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = wct1,
            )
            runCurrent()

            // Verify insets were added in Pass 1
            verify(wct1)
                .addInsetsSource(
                    any<WindowContainerToken>(),
                    any<IBinder>(),
                    any<Int>(),
                    eq(captionBar()),
                    any<Insets>(),
                    anyOrNull<Array<InsetsBoundingRect>>(),
                    any<Int>(),
                )
            verify(wct1)
                .addInsetsSource(
                    any<WindowContainerToken>(),
                    any<IBinder>(),
                    any<Int>(),
                    eq(mandatorySystemGestures()),
                    any<Insets>(),
                    anyOrNull<Array<InsetsBoundingRect>>(),
                    any<Int>(),
                )

            // Pass 2: Relayout with caption hidden
            taskInfo.isVisible = false
            val paramsHidden =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    isCaptionVisible = false,
                    shouldForceShowCaption = false,
                    isInsetSource = true,
                )
            val wct2 = mock<WindowContainerTransaction>()
            target.relayout(
                params = paramsHidden,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = wct2,
            )
            runCurrent()

            // Verify insets were removed in Pass 2
            verify(wct2).removeInsetsSource(any(), any(), any(), eq(captionBar()))
            verify(wct2).removeInsetsSource(any(), any(), any(), eq(mandatorySystemGestures()))

            // Verify insets were NOT added in Pass 2
            verify(wct2, never())
                .addInsetsSource(
                    any<WindowContainerToken>(),
                    any<IBinder>(),
                    any<Int>(),
                    any<Int>(),
                    any<Insets>(),
                    anyOrNull<Array<InsetsBoundingRect>>(),
                    any<Int>(),
                )
        }

    @Test
    fun relayout_captionInvisible_setsEmptyTouchableRegion() =
        testScope.runTest {
            val taskInfo = createFreeformTask()
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )
            val params =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    isCaptionVisible = false,
                )

            target.relayout(
                params = params,
                parentContainer = mock<SurfaceControl>(),
                display = mock<Display>(),
                decorWindowContext = context,
                startT = stubStartTransaction,
                finishT = stubFinishTransaction,
                wct = mock<WindowContainerTransaction>(),
            )
            runCurrent()

            // Verify updateView on viewHost was called with an empty touchable region
            verify(mockViewHost)
                .updateView(
                    eq(taskInfo.token),
                    any(),
                    any(),
                    any(),
                    check { region -> assertTrue(region?.isEmpty == true) },
                    anyOrNull(),
                    anyOrNull(),
                )
        }

    @Test
    fun relayout_propagatesWindowMatrixToViewHost() =
        testScope.runTest {
            val taskInfo = createFreeformTask()
            val target =
                TestCaptionController(
                    captionType = CaptionController.CaptionType.APP_HEADER,
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = mockViewHostSupplier,
                    taskOrganizer = mockTaskOrganizer,
                    testScope = testScope.backgroundScope,
                )
            val params =
                WindowDecoration2.RelayoutParams(
                    runningTaskInfo = taskInfo,
                    captionType = CaptionController.CaptionType.APP_HEADER,
                )

            val layoutResult =
                target.relayout(
                    params = params,
                    parentContainer = mock<SurfaceControl>(),
                    display = mock<Display>(),
                    decorWindowContext = context,
                    startT = stubStartTransaction,
                    finishT = stubFinishTransaction,
                    wct = mock<WindowContainerTransaction>(),
                )

            val expectedCaptionX = layoutResult.captionX
            verify(mockViewHost)
                .setWindowMatrix(
                    argThat { matrix ->
                        val values = FloatArray(9)
                        matrix.getValues(values)
                        values[Matrix.MTRANS_X] == expectedCaptionX.toFloat() &&
                            values[Matrix.MTRANS_Y] == 0f
                    }
                )
        }

    private class TestCaptionView(context: Context) : View(context), TaskFocusStateConsumer {
        override fun setTaskFocusState(focused: Boolean) {}
    }
}
