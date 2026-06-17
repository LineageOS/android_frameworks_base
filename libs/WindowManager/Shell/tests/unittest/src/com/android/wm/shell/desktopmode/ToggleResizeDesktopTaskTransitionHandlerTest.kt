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

package com.android.wm.shell.desktopmode

import android.animation.AnimatorTestRule
import android.animation.PropertyValuesHolder
import android.graphics.Rect
import android.os.IBinder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.testing.wm.util.StubTransaction
import com.android.testing.wm.util.TransitionInfoBuilder
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import com.android.wm.shell.windowdecor.SurfaceControlPropertyValuesHolder
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import java.util.function.Supplier
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner::class)
class ToggleResizeDesktopTaskTransitionHandlerTest : ShellTestCase() {

    @JvmField @Rule val animatorTestRule = AnimatorTestRule(this)

    private val transitions = mock<Transitions>()
    private val transaction = StubTransaction()
    private val transactionSupplier = mock<Supplier<SurfaceControl.Transaction>>()
    private val interactionJankMonitor = mock<InteractionJankMonitor>()
    private val desktopTasksTransitionObserver = mock<DesktopTasksTransitionObserver>()
    private val onTaskResizeAnimationListener = mock<OnTaskResizeAnimationListener>()
    private val mockDisplayController = mock<DisplayController>()
    private val animationConfig = mock<DesktopModeAnimationConfig>()
    private val desktopConfig = mock<DesktopConfig>()

    private lateinit var transitionHandler: ToggleResizeDesktopTaskTransitionHandler

    @Before
    fun setUp() {
        whenever(animationConfig.getToggleResizeDuration(any()))
            .thenReturn(DESKTOP_MODE_TOGGLE_RESIZE_DURATION_MS.toLong())

        transitionHandler =
            ToggleResizeDesktopTaskTransitionHandler(
                mContext,
                animationConfig,
                transitions,
                transactionSupplier,
                interactionJankMonitor,
                Optional.of(desktopTasksTransitionObserver),
                desktopConfig,
            )

        onTaskResizeAnimationListener.stub {
            on { onAnimationStart(any(), any(), any()) } doReturn true
            on { onBoundsChange(any(), any(), any()) } doReturn true
        }
        transitionHandler.setOnTaskResizeAnimationListener(onTaskResizeAnimationListener)
        whenever(transactionSupplier.get()).thenReturn(transaction)
    }

    @Test
    fun startTransition_isUserResize_addsPendingUserBoundsChangeTransition() {
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(anyInt(), any(), any())).thenReturn(transition)

        transitionHandler.startTransition(mock(), taskId = 1, isUserResize = true)

        org.mockito.kotlin
            .verify(desktopTasksTransitionObserver)
            .addPendingUserBoundsChangeTransition(transition)
    }

    @Test
    fun startAnimation_noRelevantChanges_returnsFalse() {
        val info = TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).build()
        assertThat(startAnimation(info)).isFalse()
    }

    @Test
    fun startAnimation_twoRelevantChanges_matchingOne_returnsTrue() {
        val changeToAnimate = createTaskChange()
        val otherChange = createTaskChange()
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE)
                .addChange(changeToAnimate)
                .addChange(otherChange)
                .build()
        val transition = mock<IBinder>()
        transitionHandler.setPendingTransitionForTest(transition, changeToAnimate.taskInfo!!.taskId)
        assertThat(
                transitionHandler.startAnimation(
                    transition,
                    info,
                    transaction,
                    transaction,
                    mock<Transitions.TransitionFinishCallback>(),
                )
            )
            .isTrue()
    }

    @Test
    fun startAnimation_twoRelevantChanges_matchingNone_returnsFalse() {
        val change1 = createTaskChange()
        val change2 = createTaskChange()
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE)
                .addChange(change1)
                .addChange(change2)
                .build()
        val transition = mock<IBinder>()
        transitionHandler.setPendingTransitionForTest(
            transition,
            999,
        ) // does not match change1 or change2
        assertThat(
                transitionHandler.startAnimation(
                    transition,
                    info,
                    transaction,
                    transaction,
                    mock<Transitions.TransitionFinishCallback>(),
                )
            )
            .isFalse()
    }

    @Test
    fun startAnimation_oneRelevantChange_returnsTrue() {
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE)
                .addChange(createTaskChange())
                .build()
        assertThat(startAnimation(info)).isTrue()
    }

    @Test
    fun startAnimation_onAnimationCreateReturnsHolder_animatesAdditionalProperty() {
        val taskChange = createTaskChange()
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()
        val taskId = taskChange.taskInfo!!.taskId
        val startBounds = taskChange.startAbsBounds
        val endBounds = taskChange.endAbsBounds

        val propertyName = "testProperty"
        val mockPropertyValuesHolder = PropertyValuesHolder.ofFloat(propertyName, 0f, 1f)
        val mockPropertyUpdater = mock<(SurfaceControl.Transaction, String, Any) -> Unit>()
        val holder =
            SurfaceControlPropertyValuesHolder(mockPropertyValuesHolder, mockPropertyUpdater)

        whenever(
                onTaskResizeAnimationListener.onAnimationCreate(
                    eq(taskId),
                    eq(startBounds),
                    eq(endBounds),
                )
            )
            .thenReturn(holder)

        startAnimation(info)

        // Advance animation to a point where we can check updates
        animatorTestRule.advanceTimeBy(DESKTOP_MODE_TOGGLE_RESIZE_DURATION_MS / 2L)

        verify(onTaskResizeAnimationListener)
            .onAnimationCreate(eq(taskId), eq(startBounds), eq(endBounds))
        verify(mockPropertyUpdater, atLeastOnce()).invoke(any(), eq(propertyName), any())
    }

    @Test
    fun startAnimation_animatesBounds() {
        val startBounds = Rect(0, 0, 100, 100)
        val endBounds = Rect(0, 0, 200, 200)
        val taskChange = createTaskChange(startBounds, endBounds)
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()
        val taskId = taskChange.taskInfo!!.taskId

        startAnimation(info)

        // Advance animation to a point where we can check updates
        animatorTestRule.advanceTimeBy(DESKTOP_MODE_TOGGLE_RESIZE_DURATION_MS / 2L)

        // Verify that onBoundsChange is called with intermediate bounds
        verify(onTaskResizeAnimationListener, atLeastOnce())
            .onBoundsChange(eq(taskId), eq(transaction), any())
    }

    @Test
    fun startAnimation_finishesAnimation() {
        val startBounds = Rect(0, 0, 100, 100)
        val endBounds = Rect(0, 0, 200, 200)
        val taskChange = createTaskChange(startBounds, endBounds)
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()
        val taskId = taskChange.taskInfo!!.taskId
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        val transition = mock<IBinder>()
        transitionHandler.setPendingTransitionForTest(transition, taskId)
        transitionHandler.startAnimation(transition, info, transaction, transaction, finishCallback)

        // Advance animation to the end with large margin for duration scales
        animatorTestRule.advanceTimeBy(100000L)
        TestableLooper.get(this).processAllMessages()

        // Verify that onAnimationEnd is called and transition is finished
        verify(onTaskResizeAnimationListener).onAnimationEnd(eq(taskId))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TASK_VISIBILITY_DURING_VEILED_RESIZE)
    fun startAnimation_callsOnAnimationStartCallback() {
        val taskChange = createTaskChange()
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()
        val taskId = taskChange.taskInfo!!.taskId
        val mockCallback = mock<(Int, SurfaceControl.Transaction) -> Unit>()

        val transition = mock<IBinder>()
        whenever(transitions.startTransition(anyInt(), any(), any())).thenReturn(transition)

        transitionHandler.startTransition(
            mock(),
            taskId = taskId,
            callback = null,
            isUserResize = false,
            onAnimationStartCallback = mockCallback,
        )
        // startAnimation test helper populates its own spec if we call startAnimation(info),
        // but here we already called startTransition which populated the map with 'transition'.
        // We should call transitionHandler.startAnimation directly with this transition!
        transitionHandler.startAnimation(
            transition,
            info,
            transaction,
            transaction,
            mock<Transitions.TransitionFinishCallback>(),
        )

        verify(mockCallback).invoke(eq(taskId), eq(transaction))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_VISIBILITY_DURING_VEILED_RESIZE)
    fun startAnimation_flagDisabled_doesNotCallOnAnimationStartCallback() {
        val taskChange = createTaskChange()
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()
        val taskId = taskChange.taskInfo!!.taskId
        val mockCallback = mock<(Int, SurfaceControl.Transaction) -> Unit>()

        val transition = mock<IBinder>()
        whenever(transitions.startTransition(anyInt(), any(), any())).thenReturn(transition)

        transitionHandler.startTransition(
            mock(),
            taskId = taskId,
            callback = null,
            isUserResize = false,
            onAnimationStartCallback = mockCallback,
        )
        transitionHandler.startAnimation(
            transition,
            info,
            transaction,
            transaction,
            mock<Transitions.TransitionFinishCallback>(),
        )

        verify(mockCallback, never()).invoke(any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun isTransitioning_returnsTrueDuringTransition_andFalseAfter() {
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(anyInt(), any(), any())).thenReturn(transition)

        val startBounds = Rect(0, 0, 100, 100)
        val endBounds = Rect(0, 0, 200, 200)
        val taskChange = createTaskChange(startBounds, endBounds)
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()
        val taskId = taskChange.taskInfo!!.taskId
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        assertThat(transitionHandler.isTransitioning(taskId)).isFalse()

        // 1. Start transition
        transitionHandler.startTransition(mock(), taskId)
        assertThat(transitionHandler.isTransitioning(taskId)).isTrue()

        // 2. Start animation
        transitionHandler.startAnimation(
            transition,
            info,
            transaction,
            transaction,
            finishCallback,
        )
        assertThat(transitionHandler.isTransitioning(taskId)).isTrue()

        // 3. Advance animation to middle
        animatorTestRule.advanceTimeBy(DESKTOP_MODE_TOGGLE_RESIZE_DURATION_MS / 2L)
        assertThat(transitionHandler.isTransitioning(taskId)).isTrue()

        // 4. Advance animation to end
        animatorTestRule.advanceTimeBy(100000L)
        TestableLooper.get(this).processAllMessages()

        // 5. Verify it is no longer transitioning
        assertThat(transitionHandler.isTransitioning(taskId)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun isTransitioning_returnsFalseAfterTransitionConsumed() {
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(anyInt(), any(), any())).thenReturn(transition)

        val taskId = 1
        assertThat(transitionHandler.isTransitioning(taskId)).isFalse()

        // 1. Start transition
        transitionHandler.startTransition(mock(), taskId)
        assertThat(transitionHandler.isTransitioning(taskId)).isTrue()

        // 2. Consume transition
        transitionHandler.onTransitionConsumed(transition, aborted = true, finishTransaction = null)

        // 3. Verify it is no longer transitioning
        assertThat(transitionHandler.isTransitioning(taskId)).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun isTransitioning_returnsFalseIfFlagDisabled() {
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(anyInt(), any(), any())).thenReturn(transition)

        val taskId = 1
        assertThat(transitionHandler.isTransitioning(taskId)).isFalse()

        // 1. Start transition
        transitionHandler.startTransition(mock(), taskId)

        // 2. Verify it is still false because flag is disabled
        assertThat(transitionHandler.isTransitioning(taskId)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun onTransitionConsumed_notifiesListener() {
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(anyInt(), any(), any())).thenReturn(transition)

        val taskId = 1

        // 1. Start transition
        transitionHandler.startTransition(mock(), taskId)

        // 2. Consume transition
        transitionHandler.onTransitionConsumed(transition, aborted = true, finishTransaction = null)

        // 3. Verify listener was notified
        verify(onTaskResizeAnimationListener).onTransitionConsumed(taskId)
    }

    private fun startAnimation(
        info: TransitionInfo,
        startTx: SurfaceControl.Transaction = transaction
    ): Boolean {
        val transition = mock<IBinder>()
        info.changes
            .firstOrNull { it.taskInfo != null }
            ?.taskInfo
            ?.taskId
            ?.let { transitionHandler.setPendingTransitionForTest(transition, it) }
        return transitionHandler.startAnimation(
            transition,
            info,
            startTx,
            transaction,
            mock<Transitions.TransitionFinishCallback>(),
        )
    }

    private fun createTaskChange(startBounds: Rect? = null, endBounds: Rect? = null) =
        TransitionInfo.Change(mock<WindowContainerToken>(), mock<SurfaceControl>()).apply {
            setMode(TRANSIT_CHANGE)
            setTaskInfo(TestRunningTaskInfoBuilder().build())
            startBounds?.let { setStartAbsBounds(it) }
            endBounds?.let { setEndAbsBounds(it) }
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    fun startAnimation_veilLessEnabled_appliesTransaction() {
        whenever(desktopConfig.isVeiledResizeEnabled).thenReturn(false)
        onTaskResizeAnimationListener.stub {
            on { onAnimationStart(any(), any(), any()) } doReturn false
            on { onBoundsChange(any(), any(), any()) } doReturn false
        }

        val startBounds = Rect(0, 0, 100, 100)
        val endBounds = Rect(0, 0, 200, 200)
        val taskChange = createTaskChange(startBounds, endBounds).apply {
            setSnapshot(mock<SurfaceControl>(), 0f)
        }
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()

        val spyTransaction = spy(transaction)

        startAnimation(info, spyTransaction)

        // Verify that startTransaction.apply() was called because onAnimationStart returned false
        verify(spyTransaction).apply()
    }

    @Test
    fun startAnimation_veilLessDisabled_doesNotApplyTransaction() {
        // Veil-less is disabled by default (flag is off, or config returns true)
        whenever(desktopConfig.isVeiledResizeEnabled).thenReturn(true)
        onTaskResizeAnimationListener.stub {
            on { onAnimationStart(any(), any(), any()) } doReturn true
        }

        val startBounds = Rect(0, 0, 100, 100)
        val endBounds = Rect(0, 0, 200, 200)
        val taskChange = createTaskChange(startBounds, endBounds)
        val info =
            TransitionInfoBuilder(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE).addChange(taskChange).build()

        val spyTransaction = spy(transaction)
        startAnimation(info, spyTransaction)

        // Verify that startTransaction.apply() was NOT called because onAnimationStart returned
        // true
        verify(spyTransaction, never()).apply()
    }

    companion object {
        @JvmStatic private val DESKTOP_MODE_TOGGLE_RESIZE_DURATION_MS = 300
    }
}
