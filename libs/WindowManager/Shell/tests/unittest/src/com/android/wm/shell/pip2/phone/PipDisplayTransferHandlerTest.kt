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
package com.android.wm.shell.pip2.phone

import android.app.ActivityManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.os.Bundle
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.testing.TestableResources
import android.util.ArrayMap
import android.view.Display
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.DisplayAreaInfo
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.modules.utils.testing.ExtendedMockitoRule
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.MultiDisplayDragMoveBoundsCalculator
import com.android.wm.shell.common.MultiDisplayTestUtil.TestDisplay
import com.android.wm.shell.common.pip.PipBoundsAlgorithm
import com.android.wm.shell.common.pip.PipBoundsState
import com.android.wm.shell.common.pip.PipDesktopState
import com.android.wm.shell.common.pip.PipDisplayLayoutState
import com.android.wm.shell.common.pip.PipMenuController
import com.android.wm.shell.common.pip.PipSnapAlgorithm
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.desktoptaskshandlers.DesktopTasksTransitionHandler
import com.android.wm.shell.pip2.PipSurfaceTransactionHelper
import com.android.wm.shell.pip2.animation.PipResizeAnimator
import com.android.wm.shell.pip2.phone.PipDisplayTransferHandler.ORIGIN_DISPLAY_ID_KEY
import com.android.wm.shell.pip2.phone.PipDisplayTransferHandler.TARGET_DISPLAY_ID_KEY
import com.android.wm.shell.pip2.phone.PipTransition.PIP_DESTINATION_BOUNDS
import com.android.wm.shell.pip2.phone.PipTransition.PIP_START_TX
import com.android.wm.shell.pip2.phone.PipTransitionState.CHANGING_PIP_BOUNDS
import com.android.wm.shell.pip2.phone.PipTransitionState.ENTERED_PIP
import com.android.wm.shell.pip2.phone.PipTransitionState.EXITED_PIP
import com.android.wm.shell.pip2.phone.PipTransitionState.EXITING_PIP
import com.android.wm.shell.pip2.phone.PipTransitionState.SCHEDULED_BOUNDS_CHANGE
import com.android.wm.shell.pip2.phone.PipTransitionState.UNDEFINED
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import java.util.Optional.empty
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Unit test against [PipDisplayTransferHandler]. */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class PipDisplayTransferHandlerTest : ShellTestCase() {
    private val mockPipDisplayLayoutState = mock<PipDisplayLayoutState>()
    private val mockDesktopUserRepositories = mock<DesktopUserRepositories>()
    private val mockDesktopRepository = mock<DesktopRepository>()
    private val mockPipTransitionState = mock<PipTransitionState>()
    private val mockPipScheduler = mock<PipScheduler>()
    private val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
    private val mockPipBoundsState = mock<PipBoundsState>()
    private val mockPipBoundsAlgorithm = mock<PipBoundsAlgorithm>()
    private val mockPipSnapAlgorithm = mock<PipSnapAlgorithm>()
    private val mockTaskInfo = mock<ActivityManager.RunningTaskInfo>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockTransaction = mock<SurfaceControl.Transaction>()
    private val mockLeash = mock<SurfaceControl>()
    private val mockFactory = mock<PipSurfaceTransactionHelper.SurfaceControlTransactionFactory>()
    private val mockSurfaceTransactionHelper = mock<PipSurfaceTransactionHelper>()
    private val mockPipResizeAnimator = mock<PipResizeAnimator>()
    private val mockPipDesktopState = mock<PipDesktopState>()

    private lateinit var testableResources: TestableResources
    private lateinit var resources: Resources
    private lateinit var defaultTda: DisplayAreaInfo
    private lateinit var pipDisplayTransferHandler: PipDisplayTransferHandler

    private val displayIds = intArrayOf(ORIGIN_DISPLAY_ID, TARGET_DISPLAY_ID, SECONDARY_DISPLAY_ID)
    private val displayLayouts = ArrayMap<Int, DisplayLayout>()
    private val mockBounds = Rect()

    @JvmField
    @Rule
    val extendedMockitoRule =
        ExtendedMockitoRule.Builder(this).mockStatic(SurfaceControl::class.java).build()!!

    @Before
    fun setUp() {
        testableResources = mContext.getOrCreateTestableResources()
        val resourceConfiguration = Configuration()
        resourceConfiguration.uiMode = 0
        testableResources.overrideConfiguration(resourceConfiguration)
        resources = testableResources.resources

        whenever(resources.getDimensionPixelSize(R.dimen.pip_corner_radius))
            .thenReturn(TEST_CORNER_RADIUS)
        whenever(resources.getDimensionPixelSize(R.dimen.pip_shadow_radius))
            .thenReturn(TEST_SHADOW_RADIUS)
        whenever(SurfaceControl.mirrorSurface(any())).thenReturn(mockLeash)
        whenever(mockPipTransitionState.pinnedTaskLeash).thenReturn(mockLeash)
        whenever(mockDesktopUserRepositories.current).thenReturn(mockDesktopRepository)
        whenever(mockTaskInfo.getDisplayId()).thenReturn(ORIGIN_DISPLAY_ID)
        whenever(mockPipDisplayLayoutState.displayId).thenReturn(ORIGIN_DISPLAY_ID)
        whenever(mockTransaction.remove(any())).thenReturn(mockTransaction)
        whenever(mockTransaction.show(any())).thenReturn(mockTransaction)
        whenever(mockFactory.transaction).thenReturn(mockTransaction)
        whenever(mockPipBoundsState.bounds).thenReturn(mockBounds)
        whenever(mockPipBoundsAlgorithm.snapAlgorithm).thenReturn(mockPipSnapAlgorithm)
        whenever(mockPipSnapAlgorithm.getSnapFraction(any(), anyOrNull(), anyInt())).thenReturn(0.5f)
        whenever(mockPipBoundsState.minSize).thenReturn(MIN_SIZE)
        whenever(mockPipBoundsState.maxSize).thenReturn(MAX_SIZE)
        whenever(mockPipDesktopState.isFreeFloatingPipEnabled()).thenReturn(false)
        whenever(mockPipTransitionState.pipTaskInfo).thenReturn(PIP_TASK)
        whenever(
                mockSurfaceTransactionHelper.setPipTransformations(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mockSurfaceTransactionHelper)
        whenever(mockSurfaceTransactionHelper.round(any(), any(), any()))
            .thenReturn(mockSurfaceTransactionHelper)
        defaultTda =
            DisplayAreaInfo(mock<WindowContainerToken>(), ORIGIN_DISPLAY_ID, /* featureId= */ 0)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(ORIGIN_DISPLAY_ID))
            .thenReturn(defaultTda)
        whenever(mockRootTaskDisplayAreaOrganizer.displayIds).thenReturn(displayIds)

        for (id in displayIds) {
            val display = mock<Display>()
            whenever(mockDisplayController.getDisplay(id)).thenReturn(display)
            val displayLayout =
                TestDisplay.entries.find { it.id == id }?.getSpyDisplayLayout(resources)
            displayLayouts.put(id, displayLayout)
            whenever(mockDisplayController.getDisplayLayout(id)).thenReturn(displayLayout)
            whenever(mockDisplayController.isDisplayInTopology(id)).thenReturn(true)
        }
        whenever(mockPipDisplayLayoutState.displayLayout)
            .thenReturn(displayLayouts.get(ORIGIN_DISPLAY_ID))

        pipDisplayTransferHandler =
            PipDisplayTransferHandler(
                mContext,
                mockPipTransitionState,
                mockPipScheduler,
                mockRootTaskDisplayAreaOrganizer,
                mockPipBoundsState,
                mockDisplayController,
                mockPipDisplayLayoutState,
                mockPipBoundsAlgorithm,
                mockSurfaceTransactionHelper,
                mockPipDesktopState,
            )
        pipDisplayTransferHandler.setSurfaceControlTransactionFactory(mockFactory)
        pipDisplayTransferHandler.setSurfaceTransactionHelper(mockSurfaceTransactionHelper)
        pipDisplayTransferHandler.setPipResizeAnimatorSupplier {
            context,
            pipSurfaceTransactionHelper,
            leash,
            startTx,
            finishTx,
            baseBounds,
            startBounds,
            endBounds,
            duration,
            delta ->
            mockPipResizeAnimator
        }
    }

    @Test
    fun scheduleMovePipToDisplay_setsDisplayAndTransitionStates() {
        pipDisplayTransferHandler.scheduleMovePipToDisplay(
            ORIGIN_DISPLAY_ID,
            TARGET_DISPLAY_ID,
            DESTINATION_BOUNDS,
        )

        verify(mockPipDisplayLayoutState).displayId = eq(TARGET_DISPLAY_ID)
        verify(mockPipDisplayLayoutState).displayLayout =
            eq(displayLayouts.get(TARGET_DISPLAY_ID))!!
        verify(mockPipSnapAlgorithm).applySnapFraction(
            eq(DESTINATION_BOUNDS),
            anyOrNull(),
            eq(0.5f),
            anyInt(),
            anyInt(),
            anyOrNull(),
            anyOrNull(),
        )
        verify(mockPipTransitionState).setState(eq(SCHEDULED_BOUNDS_CHANGE), any())
    }

    @Test
    fun scheduleMovePipToDisplay_notUserResized_usesNormalBounds() {
        val normalBounds = Rect(0, 0, 150, 250)
        whenever(mockPipBoundsState.hasUserResizedPip()).thenReturn(false)
        whenever(mockPipBoundsAlgorithm.normalBounds).thenReturn(normalBounds)

        pipDisplayTransferHandler.scheduleMovePipToDisplay(
            ORIGIN_DISPLAY_ID,
            TARGET_DISPLAY_ID,
            DESTINATION_BOUNDS,
        )

        verify(mockPipSnapAlgorithm).applySnapFraction(
            eq(normalBounds),
            anyOrNull(),
            eq(0.5f),
            anyInt(),
            anyInt(),
            anyOrNull(),
            anyOrNull(),
        )
    }

    @Test
    fun scheduleMovePipToDisplay_userResized_scalesBoundsWithDisplay() {
        val expectedScaledBounds = Rect(0, 0, 240, 320)
        whenever(mockPipBoundsState.hasUserResizedPip()).thenReturn(true)
        whenever(mockPipBoundsState.boundsScale).thenReturn(0.8f)

        pipDisplayTransferHandler.scheduleMovePipToDisplay(
            ORIGIN_DISPLAY_ID,
            TARGET_DISPLAY_ID,
            DESTINATION_BOUNDS,
        )

        verify(mockPipSnapAlgorithm).applySnapFraction(
            eq(expectedScaledBounds),
            anyOrNull(),
            eq(0.5f),
            anyInt(),
            anyInt(),
            anyOrNull(),
            anyOrNull(),
        )
    }

    @Test
    fun scheduleMovePipToDisplay_freeFloating_centersAndSnapsBounds() {
        val dropBounds = Rect(100, 100, 700, 700)
        val normalBounds = Rect(0, 0, 200, 200)
        val expectedCenteredBounds = Rect(300, 300, 500, 500)
        whenever(mockPipDesktopState.isFreeFloatingPipEnabled()).thenReturn(true)
        whenever(mockPipBoundsState.hasUserResizedPip()).thenReturn(false)
        whenever(mockPipBoundsAlgorithm.normalBounds).thenReturn(normalBounds)

        pipDisplayTransferHandler.scheduleMovePipToDisplay(
            ORIGIN_DISPLAY_ID,
            TARGET_DISPLAY_ID,
            dropBounds,
        )

        verify(mockPipBoundsAlgorithm).snapToMovementBoundsEdge(eq(expectedCenteredBounds))
        verify(mockPipSnapAlgorithm, never())
            .applySnapFraction(any(), anyOrNull(), anyFloat(), anyInt(), anyInt(), anyOrNull(), anyOrNull())
    }

    @Test
    fun onPipTransitionStateChanged_schedulingBoundsChange_triggersPipScheduler() {
        val extra = Bundle()
        extra.putInt(ORIGIN_DISPLAY_ID_KEY, ORIGIN_DISPLAY_ID)
        extra.putInt(TARGET_DISPLAY_ID_KEY, TARGET_DISPLAY_ID)
        pipDisplayTransferHandler.onPipTransitionStateChanged(
            UNDEFINED,
            SCHEDULED_BOUNDS_CHANGE,
            extra,
        )

        verify(mockPipScheduler).scheduleMoveToDisplay(eq(TARGET_DISPLAY_ID), anyOrNull())
    }

    @Test
    fun onPipTransitionStateChanged_schedulingBoundsChange_withinSameDisplay_doesNotScheduleMove() {
        val extra = Bundle()
        extra.putInt(ORIGIN_DISPLAY_ID_KEY, ORIGIN_DISPLAY_ID)
        extra.putInt(TARGET_DISPLAY_ID_KEY, ORIGIN_DISPLAY_ID)
        pipDisplayTransferHandler.onPipTransitionStateChanged(
            UNDEFINED,
            SCHEDULED_BOUNDS_CHANGE,
            extra,
        )

        verify(mockPipScheduler, never()).scheduleMoveToDisplay(any(), anyOrNull())
    }

    @Test
    fun onPipTransitionStateChanged_changingPipBounds_changesPipTransitionStates() {
        val extra = Bundle()
        val destinationBounds = Rect(0, 0, 100, 100)
        extra.putParcelable(PIP_START_TX, SurfaceControl.Transaction())
        extra.putParcelable(PIP_DESTINATION_BOUNDS, destinationBounds)
        pipDisplayTransferHandler.mWaitingForDisplayTransfer = true
        pipDisplayTransferHandler.mTargetDisplayId = TARGET_DISPLAY_ID
        mockPipTransitionState.pipTaskInfo = mockTaskInfo
        mockPipTransitionState.pipCandidateTaskInfo = mockTaskInfo
        val animEndCallback = ArgumentCaptor.forClass(Runnable::class.java)

        pipDisplayTransferHandler.onPipTransitionStateChanged(UNDEFINED, CHANGING_PIP_BOUNDS, extra)

        verify(mockPipTransitionState).state = eq(EXITING_PIP)
        verify(mockPipTransitionState).state = eq(EXITED_PIP)
        verify(mockPipTransitionState).pinnedTaskLeash = eq(mockLeash)
        verify(mockPipTransitionState).pipTaskInfo = eq(mockTaskInfo)
        verify(mockPipTransitionState).pipCandidateTaskInfo = eq(mockTaskInfo)
        verify(mockPipResizeAnimator).start()

        verify(mockPipResizeAnimator).setAnimationEndCallback(animEndCallback.capture())
        animEndCallback.value.run()
        verify(mockPipTransitionState).state = eq(ENTERED_PIP)
        verify(mockPipScheduler).scheduleFinishPipBoundsChange(eq(destinationBounds))
        assertFalse(pipDisplayTransferHandler.mWaitingForDisplayTransfer)
    }

    @Test
    fun onPipTransitionStateChanged_changingPipBounds_pipRemovedMidTransfer_resetStates() {
        val extra = Bundle()
        val destinationBounds = Rect(0, 0, 100, 100)
        extra.putParcelable(PIP_START_TX, SurfaceControl.Transaction())
        extra.putParcelable(PIP_DESTINATION_BOUNDS, destinationBounds)
        pipDisplayTransferHandler.mWaitingForDisplayTransfer = true
        pipDisplayTransferHandler.mPipRemovedMidDisplayTransfer = true
        val animEndCallback = ArgumentCaptor.forClass(Runnable::class.java)

        pipDisplayTransferHandler.onPipTransitionStateChanged(UNDEFINED, CHANGING_PIP_BOUNDS, extra)

        verify(mockPipResizeAnimator).setAnimationEndCallback(animEndCallback.capture())
        animEndCallback.value.run()
        verify(mockPipTransitionState, never()).state = eq(ENTERED_PIP)
        verify(mockPipScheduler).scheduleFinishPipBoundsChange(eq(mockPipBoundsState.bounds))
        assertFalse(pipDisplayTransferHandler.mWaitingForDisplayTransfer)
    }

    @Test
    fun onPipTransitionStateChanged_exitedPip_removesMirrors() {
        pipDisplayTransferHandler.mOnDragMirrorPerDisplayId = ArrayMap()
        pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.apply {
            put(0, mockLeash)
            put(1, mockLeash)
            put(2, mockLeash)
        }

        pipDisplayTransferHandler.onPipTransitionStateChanged(UNDEFINED, EXITED_PIP, null)

        verify(mockTransaction, times(3)).remove(any())
        verify(mockTransaction, times(1)).apply()
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.isEmpty()).isTrue()
    }

    @Test
    fun showDragMirrorOnConnectedDisplays_hasNotLeftOriginDisplay_shouldNotCreateMirrors() {
        val globalDpBounds =
            MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                displayLayouts.get(ORIGIN_DISPLAY_ID)!!,
                START_DRAG_COORDINATES,
                PIP_BOUNDS,
                displayLayouts.get(ORIGIN_DISPLAY_ID)!!,
                150f,
                150f,
            )
        pipDisplayTransferHandler.showDragMirrorOnConnectedDisplays(
            globalDpBounds,
            ORIGIN_DISPLAY_ID,
        )

        verify(mockRootTaskDisplayAreaOrganizer, never()).reparentToDisplayArea(any(), any(), any())
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.isEmpty()).isTrue()
        verify(mockSurfaceTransactionHelper, never())
            .setPipTransformations(any(), any(), any(), any(), any())
        verify(mockSurfaceTransactionHelper, never()).setMirrorTransformations(any(), any())
        verify(mockTransaction, times(1)).apply()
        assertThat(pipDisplayTransferHandler.isMirrorShown()).isFalse()
    }

    @Test
    fun showDragMirrorOnConnectedDisplays_completelyMovedToAnotherDisplay_noMirrorCreated() {
        val globalDpBounds =
            MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                displayLayouts.get(ORIGIN_DISPLAY_ID)!!,
                START_DRAG_COORDINATES,
                PIP_BOUNDS,
                displayLayouts.get(TARGET_DISPLAY_ID)!!,
                TestDisplay.DISPLAY_1.bounds.centerX(),
                TestDisplay.DISPLAY_1.bounds.centerY(),
            )

        pipDisplayTransferHandler.showDragMirrorOnConnectedDisplays(
            globalDpBounds,
            TARGET_DISPLAY_ID,
        )

        verify(mockRootTaskDisplayAreaOrganizer, never()).reparentToDisplayArea(any(), any(), any())
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.isEmpty()).isTrue()
        verify(mockSurfaceTransactionHelper, never())
            .setPipTransformations(any(), any(), any(), any(), any())
        verify(mockSurfaceTransactionHelper, never()).setMirrorTransformations(any(), any())
        verify(mockTransaction, times(1)).apply()
        assertThat(pipDisplayTransferHandler.isMirrorShown()).isFalse()
    }

    @Test
    fun showDragMirrorOnConnectedDisplays_partiallyMovedToAnotherDisplay_createsOneMirror() {
        val globalDpBounds =
            MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                displayLayouts.get(ORIGIN_DISPLAY_ID)!!,
                START_DRAG_COORDINATES,
                PIP_BOUNDS,
                displayLayouts.get(TARGET_DISPLAY_ID)!!,
                TestDisplay.DISPLAY_1.bounds.centerX(),
                TestDisplay.DISPLAY_1.bounds.centerY(),
            )

        pipDisplayTransferHandler.showDragMirrorOnConnectedDisplays(
            globalDpBounds,
            ORIGIN_DISPLAY_ID,
        )

        verify(mockRootTaskDisplayAreaOrganizer)
            .reparentToDisplayArea(eq(TARGET_DISPLAY_ID), any(), any())
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.size).isEqualTo(1)
        assertThat(
                pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.containsKey(TARGET_DISPLAY_ID)
            )
            .isTrue()
        verify(mockSurfaceTransactionHelper, times(1))
            .setPipTransformations(any(), any(), any(), any(), any())
        verify(mockSurfaceTransactionHelper, times(1)).setMirrorTransformations(any(), any())
        verify(mockTransaction, times(1)).apply()
        assertThat(pipDisplayTransferHandler.isMirrorShown()).isTrue()
    }

    @Test
    fun showDragMirrorOnConnectedDisplays_inBetweenThreeDisplays_createsTwoMirrors() {
        val globalDpBounds =
            MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                displayLayouts.get(ORIGIN_DISPLAY_ID)!!,
                START_DRAG_COORDINATES,
                PIP_BOUNDS,
                displayLayouts.get(TARGET_DISPLAY_ID)!!,
                1000f,
                -100f,
            )

        pipDisplayTransferHandler.showDragMirrorOnConnectedDisplays(
            globalDpBounds,
            ORIGIN_DISPLAY_ID,
        )

        verify(mockRootTaskDisplayAreaOrganizer)
            .reparentToDisplayArea(eq(SECONDARY_DISPLAY_ID), any(), any())
        verify(mockRootTaskDisplayAreaOrganizer)
            .reparentToDisplayArea(eq(TARGET_DISPLAY_ID), any(), any())
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.size).isEqualTo(2)
        assertThat(
                pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.containsKey(
                    SECONDARY_DISPLAY_ID
                )
            )
            .isTrue()
        assertThat(
                pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.containsKey(TARGET_DISPLAY_ID)
            )
            .isTrue()
        verify(mockSurfaceTransactionHelper, times(2))
            .setPipTransformations(any(), any(), any(), any(), any())
        verify(mockSurfaceTransactionHelper, times(2)).setMirrorTransformations(any(), any())
        verify(mockTransaction, times(1)).apply()
        assertThat(pipDisplayTransferHandler.isMirrorShown()).isTrue()
    }

    @Test
    fun showDragMirrorOnConnectedDisplays_displayNotInTopology_createsOneFewerMirror() {
        val globalDpBounds =
            MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                displayLayouts.get(ORIGIN_DISPLAY_ID)!!,
                START_DRAG_COORDINATES,
                PIP_BOUNDS,
                displayLayouts.get(TARGET_DISPLAY_ID)!!,
                1000f,
                -100f,
            )
        whenever(mockDisplayController.isDisplayInTopology(SECONDARY_DISPLAY_ID)).thenReturn(false)

        pipDisplayTransferHandler.showDragMirrorOnConnectedDisplays(
            globalDpBounds,
            ORIGIN_DISPLAY_ID,
        )

        verify(mockRootTaskDisplayAreaOrganizer)
            .reparentToDisplayArea(eq(TARGET_DISPLAY_ID), any(), any())
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.size).isEqualTo(1)
        assertThat(
                pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.containsKey(
                    SECONDARY_DISPLAY_ID
                )
            )
            .isFalse()
        assertThat(
                pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.containsKey(TARGET_DISPLAY_ID)
            )
            .isTrue()
        verify(mockSurfaceTransactionHelper, times(1))
            .setPipTransformations(any(), any(), any(), any(), any())
        verify(mockSurfaceTransactionHelper, times(1)).setMirrorTransformations(any(), any())
        verify(mockTransaction, times(1)).apply()
        assertThat(pipDisplayTransferHandler.isMirrorShown()).isTrue()
    }

    @Test
    fun showDragMirrorOnConnectedDisplays_focusedDisplayNotInTopology_doesNotCreateMirrors() {
        val globalDpBounds =
            MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                displayLayouts.get(ORIGIN_DISPLAY_ID)!!,
                START_DRAG_COORDINATES,
                PIP_BOUNDS,
                displayLayouts.get(TARGET_DISPLAY_ID)!!,
                1000f,
                -100f,
            )
        whenever(mockDisplayController.isDisplayInTopology(ORIGIN_DISPLAY_ID)).thenReturn(false)

        pipDisplayTransferHandler.showDragMirrorOnConnectedDisplays(
            globalDpBounds,
            ORIGIN_DISPLAY_ID,
        )

        verify(mockRootTaskDisplayAreaOrganizer, never()).reparentToDisplayArea(any(), any(), any())
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.isEmpty()).isTrue()
        verify(mockSurfaceTransactionHelper, never())
            .setPipTransformations(any(), any(), any(), any(), any())
        verify(mockSurfaceTransactionHelper, never()).setMirrorTransformations(any(), any())
        verify(mockTransaction, never()).apply()
        assertThat(pipDisplayTransferHandler.isMirrorShown()).isFalse()
    }

    @Test
    fun removeMirrors_removesAllMirrorsAndAppliesTransactionOnce() {
        pipDisplayTransferHandler.mOnDragMirrorPerDisplayId = ArrayMap()
        pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.apply {
            put(0, mockLeash)
            put(1, mockLeash)
            put(2, mockLeash)
        }

        pipDisplayTransferHandler.removeMirrors()

        verify(mockTransaction, times(3)).remove(any())
        verify(mockTransaction, times(1)).apply()
        assertThat(pipDisplayTransferHandler.mOnDragMirrorPerDisplayId.isEmpty()).isTrue()
    }

    @Test
    fun isPipRemovedMidDisplayTransfer_notClosingType_returnsFalse() {
        val info = createTransitionInfo(type = WindowManager.TRANSIT_OPEN)
        pipDisplayTransferHandler.mWaitingForDisplayTransfer = true

        assertFalse(pipDisplayTransferHandler.isPipRemovedMidDisplayTransfer(info))
    }

    @Test
    fun isPipRemovedMidDisplayTransfer_notMidDisplayTransfer_returnsFalse() {
        val info = createTransitionInfo()
        pipDisplayTransferHandler.mWaitingForDisplayTransfer = false

        assertFalse(pipDisplayTransferHandler.isPipRemovedMidDisplayTransfer(info))
    }

    @Test
    fun isPipRemovedMidDisplayTransfer_closingType_midDisplayTransfer_returnsTrue() {
        val info = createTransitionInfo()
        pipDisplayTransferHandler.mWaitingForDisplayTransfer = true

        assertTrue(pipDisplayTransferHandler.isPipRemovedMidDisplayTransfer(info))
    }

    @Test
    fun testDisplayTransfer_onExitedPip_skipsSetPinnedTaskLeashNull() {
        val realPipTransitionState = PipTransitionState(mock(), mock())
        val spyPipTransitionState = spy(realPipTransitionState)

        // Set mPinnedTaskLeash, mPipTaskInfo, and mPipCandidateTaskInfo on spyPipTransitionState
        // directly
        // since they have been made package-private/package-visible for testing in
        // PipTransitionState.java
        spyPipTransitionState.mPinnedTaskLeash = mockLeash
        spyPipTransitionState.mPipTaskInfo = mockTaskInfo
        spyPipTransitionState.mPipCandidateTaskInfo = mockTaskInfo

        // Create a local display transfer handler with our spyPipTransitionState natively
        val localDisplayTransferHandler =
            PipDisplayTransferHandler(
                    mContext,
                    spyPipTransitionState,
                    mockPipScheduler,
                    mockRootTaskDisplayAreaOrganizer,
                    mockPipBoundsState,
                    mockDisplayController,
                    mockPipDisplayLayoutState,
                    mockPipBoundsAlgorithm,
                    mockSurfaceTransactionHelper,
                    mockPipDesktopState,
                )
                .apply {
                    setSurfaceControlTransactionFactory(mockFactory)
                    setSurfaceTransactionHelper(mockSurfaceTransactionHelper)
                    setPipResizeAnimatorSupplier { _, _, _, _, _, _, _, _, _, _ ->
                        mockPipResizeAnimator
                    }
                }

        // Instantiate PipTransition to automatically register it as a state change listener on
        // spyPipTransitionState. We do not need to keep a reference to this variable as its
        // registration is performed natively within its constructor.
        PipTransition(
            mContext,
            mockSurfaceTransactionHelper,
            mock<ShellInit>(),
            mock<ShellTaskOrganizer>(),
            mock<Transitions>(),
            mockPipBoundsState,
            mock<PipMenuController>(),
            mockPipBoundsAlgorithm,
            mock<PipTaskListener>(),
            mockPipScheduler,
            spyPipTransitionState,
            mockPipDisplayLayoutState,
            mock<PipUiStateChangeController>(),
            mockDisplayController,
            empty<SplitScreenController>(),
            mockPipDesktopState,
            mock<DesktopTasksTransitionHandler>(),
            mock<PipInteractionHandler>(),
            localDisplayTransferHandler,
        )

        // Transition state to ENTERED_PIP so isPipStateIdle() returns true
        spyPipTransitionState.setState(ENTERED_PIP)

        // Step 1: SCHEDULED_BOUNDS_CHANGE sets mWaitingForDisplayTransfer = true on
        // localDisplayTransferHandler
        val extra =
            Bundle().apply {
                putInt(ORIGIN_DISPLAY_ID_KEY, ORIGIN_DISPLAY_ID)
                putInt(TARGET_DISPLAY_ID_KEY, TARGET_DISPLAY_ID)
            }
        spyPipTransitionState.setState(SCHEDULED_BOUNDS_CHANGE, extra)
        assertTrue(localDisplayTransferHandler.isWaitingForDisplayTransfer())

        // Step 2: CHANGING_PIP_BOUNDS triggers EXITED_PIP state change
        val changingExtra =
            Bundle().apply {
                putParcelable(PIP_START_TX, SurfaceControl.Transaction())
                putParcelable(PIP_DESTINATION_BOUNDS, Rect(0, 0, 100, 100))
            }
        spyPipTransitionState.setState(CHANGING_PIP_BOUNDS, changingExtra)

        // Verify that setPinnedTaskLeash(null) was never called on spyPipTransitionState
        verify(spyPipTransitionState, never()).pinnedTaskLeash = null
        // Verify that setPipTaskInfo(null) and setPipCandidateTaskInfo(null) were called
        verify(spyPipTransitionState).pipTaskInfo = null
        verify(spyPipTransitionState).pipCandidateTaskInfo = null
    }

    private fun createTransitionInfo(
        type: Int = WindowManager.TRANSIT_CLOSE,
        changeMode: Int = WindowManager.TRANSIT_CLOSE,
    ): TransitionInfo =
        TransitionInfo(type, /* flags= */ 0).apply {
            addChange(
                TransitionInfo.Change(mock(), mock()).apply {
                    taskInfo = PIP_TASK
                    mode = changeMode
                }
            )
        }

    companion object {
        const val TASK_ID = 0
        const val ORIGIN_DISPLAY_ID = 0
        const val TARGET_DISPLAY_ID = 1
        const val SECONDARY_DISPLAY_ID = 2
        const val TEST_CORNER_RADIUS = 5
        const val TEST_SHADOW_RADIUS = 5
        val START_DRAG_COORDINATES = PointF(100f, 100f)
        val PIP_BOUNDS = Rect(0, 0, 700, 700)
        val PIP_TASK = ActivityManager.RunningTaskInfo().apply { taskId = TASK_ID }
        val DESTINATION_BOUNDS = Rect(100, 100, 800, 800)
        val MIN_SIZE = Point(100, 200)
        val MAX_SIZE = Point(300, 400)
    }
}
