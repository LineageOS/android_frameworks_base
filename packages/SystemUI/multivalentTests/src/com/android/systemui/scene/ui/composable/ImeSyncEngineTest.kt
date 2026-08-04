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

package com.android.systemui.scene.ui.composable

import android.graphics.Insets
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.scene.ui.composable.ImeSyncEngine.State
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Unit tests for [ImeSyncEngine].
 *
 * Screen Y coordinates increase vertically downward:
 * - `Screen Y = 0f`: Top of the display (Bouncer fully open / target shown / IME fully shown).
 * - `Screen Y = 400f`: Bottom of the display (Bouncer hidden / target hidden / IME hidden).
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class ImeSyncEngineTest : SysuiTestCase() {

    private companion object {
        val HIDDEN_INSETS: Insets = Insets.of(0, 0, 0, 0)
        val SHOWN_INSETS: Insets = Insets.of(0, 0, 0, 400)
        val FOUR_SIDE_SHOWN_INSETS: Insets = Insets.of(10, 20, 30, 400)
        val HALF_SHOWN_INSETS: Insets = Insets.of(0, 0, 0, 200)

        val OFFSET_SHOWN = Offset(0f, 0f)
        val OFFSET_HALF = Offset(0f, 200f)
        const val INITIAL_TRANSLATION_PX = 400f
    }

    private val adapter = FakeImeControllerAdapter()
    private val underTest = ImeSyncEngine(adapter, createTestProgressCalculator())

    @Test
    fun onTransitionStarted_whenTargetShown_requestsControl() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)

        assertThat(adapter.requestControlCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.REQUESTING_CONTROL)
    }

    @Test
    fun onTransitionStarted_whenTargetNotShownButImeCurrentlyVisible_requestsControl() {
        underTest.onTransitionStarted(targetShown = false, isImeCurrentlyVisible = true)

        assertThat(adapter.requestControlCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.REQUESTING_CONTROL)
    }

    @Test
    fun onTransitionStarted_whenTargetNotShownAndImeNotVisible_remainsIdleWithoutRequestingControl() {
        underTest.onTransitionStarted(targetShown = false, isImeCurrentlyVisible = false)

        assertThat(adapter.requestControlCount).isEqualTo(0)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onTransitionStarted_whenInFinishingState_cancelsPreviousControllerAndRequestsNewControl() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        underTest.onTransitionFinished(targetShown = true)

        // A new transition starts immediately before onReady arrives
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)

        assertThat(adapter.cancelCount).isEqualTo(1)
        assertThat(adapter.requestControlCount).isEqualTo(2)
        assertThat(underTest.state).isEqualTo(State.REQUESTING_CONTROL)
    }

    @Test
    fun onTransitionStarted_whenInFinishingStateAndTargetNotShownAndImeNotVisible_cancelsPreviousControllerAndResetsToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        underTest.onTransitionFinished(targetShown = true)
        assertThat(underTest.state).isEqualTo(State.FINISHING)

        underTest.onTransitionStarted(targetShown = false, isImeCurrentlyVisible = false)

        assertThat(adapter.cancelCount).isEqualTo(1)
        assertThat(adapter.requestControlCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onTransitionStarted_whenInCancelledState_recoversAndRequestsControl() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnCancelled()
        assertThat(underTest.state).isEqualTo(State.CANCELLED)

        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)

        // Recovers and requests control again
        assertThat(underTest.state).isEqualTo(State.REQUESTING_CONTROL)
        assertThat(adapter.requestControlCount).isEqualTo(2)
    }

    @Test
    fun onTransitionStarted_whenInSyncingState_updatesTargetDirectionWithoutDuplicateRequestControl() {
        underTest.onTransitionStarted(targetShown = false, isImeCurrentlyVisible = true)
        adapter.triggerOnReady()
        assertThat(underTest.state).isEqualTo(State.SYNCING)

        // Swipe direction reverses back to show target
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = true)

        // Direction is updated without duplicate requestControl call
        assertThat(adapter.requestControlCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.SYNCING)
    }

    @Test
    fun onTransitionStarted_whenInRequestingControlState_updatesTargetDirectionWithoutDuplicateRequestControl() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)

        // Gesture reverses direction to hide before onReady arrives
        underTest.onTransitionStarted(targetShown = false, isImeCurrentlyVisible = false)

        assertThat(adapter.requestControlCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.REQUESTING_CONTROL)

        adapter.triggerOnReady()

        // Applies updated pending fraction (1.0f for exit)
        assertThat(underTest.state).isEqualTo(State.SYNCING)
        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(SHOWN_INSETS, alpha = 1.0f, fraction = 1.0f))
    }

    @Test
    fun onTransitionStarted_whenExitTransition_initializesPendingFractionTo1f() {
        underTest.onTransitionStarted(targetShown = false, isImeCurrentlyVisible = true)

        adapter.triggerOnReady()

        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(SHOWN_INSETS, alpha = 1.0f, fraction = 1.0f))
    }

    @Test
    fun onProgressUpdate_whenSyncing_appliesInterpolatedInsetsAndAlpha() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()

        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 0.8f,
        )

        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(HALF_SHOWN_INSETS, alpha = 0.8f, fraction = 0.5f))
    }

    @Test
    fun onProgressUpdate_whenSyncingWith4SideInsets_interpolatesAllDimensionsCorrectly() {
        val customAdapter =
            FakeImeControllerAdapter(
                hiddenStateInsets = Insets.of(0, 0, 0, 0),
                shownStateInsets = FOUR_SIDE_SHOWN_INSETS,
            )
        val customEngine = ImeSyncEngine(customAdapter, createTestProgressCalculator())

        customEngine.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        customAdapter.triggerOnReady()

        customEngine.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 1f,
        )

        // Interpolates all 4 side insets to 50%
        assertThat(customAdapter.lastUpdate)
            .isEqualTo(ImeUpdate(insets = Insets.of(5, 10, 15, 200), alpha = 1f, fraction = 0.5f))
    }

    @Test
    fun onProgressUpdate_whenRequestingControl_doesNotApplyInsetsImmediately() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)

        // Progress updates while awaiting ready
        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 0.6f,
        )

        assertThat(adapter.updates).isEmpty()
    }

    @Test
    fun onReady_whenPendingUpdateBuffered_appliesBufferedUpdateUponBecomingReady() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 0.6f,
        )

        adapter.triggerOnReady()

        // Applies buffered fraction (0.5f) and alpha (0.6f) immediately and transitions to SYNCING
        assertThat(underTest.state).isEqualTo(State.SYNCING)
        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(HALF_SHOWN_INSETS, alpha = 0.6f, fraction = 0.5f))
    }

    @Test
    fun onProgressUpdate_whenIdle_doesNotApplyInsets() {
        assertThat(underTest.state).isEqualTo(State.IDLE)

        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 1f,
        )

        assertThat(underTest.state).isEqualTo(State.IDLE)
        assertThat(adapter.updates).isEmpty()
    }

    @Test
    fun onProgressUpdate_whenCancelled_doesNotApplyInsets() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnCancelled()
        assertThat(underTest.state).isEqualTo(State.CANCELLED)

        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 1f,
        )

        assertThat(adapter.updates).isEmpty()
    }

    @Test
    fun onReady_whenRequestingControl_transitionsToSyncing() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)

        adapter.triggerOnReady()

        assertThat(underTest.state).isEqualTo(State.SYNCING)
    }

    @Test
    fun onReady_whenInFinishingState_finishesControllerAndReturnsToIdle() {
        // Transition finished before onReady arrived
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        underTest.onTransitionFinished(targetShown = true)
        assertThat(underTest.state).isEqualTo(State.FINISHING)

        adapter.triggerOnReady()

        assertThat(adapter.lastFinishedShowState).isTrue()
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onReady_whenInCancelledState_cancelsControllerAndResetsToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnCancelled()
        assertThat(underTest.state).isEqualTo(State.CANCELLED)

        adapter.triggerOnReady()

        assertThat(adapter.cancelCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onReady_whenAlreadySyncing_isSafeNoOp() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()
        assertThat(underTest.state).isEqualTo(State.SYNCING)

        adapter.triggerOnReady()

        assertThat(underTest.state).isEqualTo(State.SYNCING)
    }

    @Test
    fun onTransitionFinished_whenSyncing_finishesControllerAndReturnsToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()
        assertThat(underTest.state).isEqualTo(State.SYNCING)

        underTest.onTransitionFinished(targetShown = true)

        assertThat(adapter.lastFinishedShowState).isTrue()
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onTransitionFinished_whenRequestingControl_updatesStateToFinishing() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        underTest.onTransitionFinished(targetShown = true)

        assertThat(underTest.state).isEqualTo(State.FINISHING)
    }

    @Test
    fun onTransitionFinished_whenCancelled_resetsToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnCancelled()
        assertThat(underTest.state).isEqualTo(State.CANCELLED)

        underTest.onTransitionFinished(targetShown = false)

        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onTransitionFinished_whenFinishing_isSafeNoOp() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        underTest.onTransitionFinished(targetShown = true)
        assertThat(underTest.state).isEqualTo(State.FINISHING)

        underTest.onTransitionFinished(targetShown = true)

        assertThat(underTest.state).isEqualTo(State.FINISHING)
    }

    @Test
    fun onControllerFinished_transitionsStateToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()
        assertThat(underTest.state).isEqualTo(State.SYNCING)

        adapter.triggerOnFinished()

        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onControllerCancelled_transitionsStateToCancelled() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        assertThat(underTest.state).isEqualTo(State.REQUESTING_CONTROL)

        // System cancels insets control
        adapter.triggerOnCancelled()

        assertThat(underTest.state).isEqualTo(State.CANCELLED)
    }

    @Test
    fun detach_whenSyncing_cancelsControllerAndResetsToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()
        assertThat(underTest.state).isEqualTo(State.SYNCING)

        underTest.detach()

        assertThat(adapter.cancelCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun detach_whenRequestingControl_cancelsControllerAndResetsToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        assertThat(underTest.state).isEqualTo(State.REQUESTING_CONTROL)

        underTest.detach()

        assertThat(adapter.cancelCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun detach_whenFinishing_cancelsControllerAndResetsToIdle() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        underTest.onTransitionFinished(targetShown = true)
        assertThat(underTest.state).isEqualTo(State.FINISHING)

        underTest.detach()

        assertThat(adapter.cancelCount).isEqualTo(1)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun detach_whenCancelled_resetsToIdleWithoutDuplicateCancel() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnCancelled()
        assertThat(underTest.state).isEqualTo(State.CANCELLED)
        assertThat(adapter.cancelCount).isEqualTo(0)

        underTest.detach()

        // Resets to IDLE without calling cancel on adapter again
        assertThat(adapter.cancelCount).isEqualTo(0)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun detach_whenIdle_doesNotCancelController() {
        assertThat(underTest.state).isEqualTo(State.IDLE)

        underTest.detach()

        assertThat(adapter.cancelCount).isEqualTo(0)
        assertThat(underTest.state).isEqualTo(State.IDLE)
    }

    @Test
    fun onProgressUpdate_withUnspecifiedCurrentOffset_skipsUpdate() {
        val initialExpectedUpdate = ImeUpdate(insets = HIDDEN_INSETS, alpha = 1f, fraction = 0f)

        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()
        assertThat(underTest.state).isEqualTo(State.SYNCING)
        assertThat(adapter.updates).containsExactly(initialExpectedUpdate)

        underTest.onProgressUpdate(
            currentOffset = Offset.Unspecified,
            targetOffset = OFFSET_SHOWN,
            alpha = 1f,
        )

        // Inset update is skipped
        assertThat(adapter.updates).containsExactly(initialExpectedUpdate)
    }

    @Test
    fun onProgressUpdate_withUnspecifiedTargetOffset_skipsUpdate() {
        val initialExpectedUpdate = ImeUpdate(insets = HIDDEN_INSETS, alpha = 1f, fraction = 0f)

        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()
        assertThat(underTest.state).isEqualTo(State.SYNCING)
        assertThat(adapter.updates).containsExactly(initialExpectedUpdate)

        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = Offset.Unspecified,
            alpha = 1f,
        )

        assertThat(adapter.updates).containsExactly(initialExpectedUpdate)
    }

    @Test
    fun onProgressUpdate_whenCalculatorReturnsOvershootingFraction_clampsFractionToOne() {
        // Calculator returning overshooting fraction (1.5f)
        val overshootingEngine = ImeSyncEngine(adapter) { _, _ -> 1.5f }
        overshootingEngine.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()

        overshootingEngine.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 1f,
        )

        // Fraction is clamped to 1.0f
        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(SHOWN_INSETS, alpha = 1.0f, fraction = 1.0f))
    }

    @Test
    fun onProgressUpdate_whenCalculatorReturnsUndershootingFraction_clampsFractionToZero() {
        // Calculator returning negative undershooting fraction (-0.5f)
        val undershootingEngine = ImeSyncEngine(adapter) { _, _ -> -0.5f }
        undershootingEngine.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()

        undershootingEngine.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 1f,
        )

        // Fraction is clamped to 0.0f
        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(HIDDEN_INSETS, alpha = 1.0f, fraction = 0.0f))
    }

    @Test
    fun onProgressUpdate_whenCalculatorReturnsNaN_defaultsFractionToZeroWithoutCrashing() {
        // Calculator returning NaN
        val nanEngine = ImeSyncEngine(adapter) { _, _ -> Float.NaN }
        nanEngine.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()

        nanEngine.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 1f,
        )

        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(HIDDEN_INSETS, alpha = 1.0f, fraction = 0.0f))
    }

    @Test
    fun onProgressUpdate_whenAlphaExceedsOne_clampsAlphaToOne() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()

        // Alpha exceeds 1.0 (e.g. 1.4f)
        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = 1.4f,
        )

        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(HALF_SHOWN_INSETS, alpha = 1.0f, fraction = 0.5f))
    }

    @Test
    fun onProgressUpdate_whenAlphaIsNegative_clampsAlphaToZero() {
        underTest.onTransitionStarted(targetShown = true, isImeCurrentlyVisible = false)
        adapter.triggerOnReady()

        // Alpha is negative (e.g. -0.2f)
        underTest.onProgressUpdate(
            currentOffset = OFFSET_HALF,
            targetOffset = OFFSET_SHOWN,
            alpha = -0.2f,
        )

        assertThat(adapter.lastUpdate)
            .isEqualTo(ImeUpdate(HALF_SHOWN_INSETS, alpha = 0.0f, fraction = 0.5f))
    }

    private data class ImeUpdate(val insets: Insets, val alpha: Float, val fraction: Float)

    private class FakeImeControllerAdapter(
        override var hiddenStateInsets: Insets = HIDDEN_INSETS,
        override var shownStateInsets: Insets = SHOWN_INSETS,
    ) : ImeControllerAdapter {
        override var isReady: Boolean = false
            private set

        var listener: ImeControllerAdapter.ImeControlListener? = null
            private set

        val updates = mutableListOf<ImeUpdate>()
        val lastUpdate: ImeUpdate?
            get() = updates.lastOrNull()

        var requestControlCount: Int = 0
            private set

        var cancelCount: Int = 0
            private set

        var finishCount: Int = 0
            private set

        var lastFinishedShowState: Boolean? = null
            private set

        override fun requestControl(listener: ImeControllerAdapter.ImeControlListener) {
            requestControlCount++
            isReady = false
            this.listener = listener
        }

        override fun setInsetsAndAlpha(insets: Insets, alpha: Float, fraction: Float) {
            if (isReady) {
                updates.add(ImeUpdate(insets, alpha, fraction))
            }
        }

        override fun finish(showIme: Boolean) {
            finishCount++
            lastFinishedShowState = showIme
            isReady = false
        }

        override fun cancel() {
            cancelCount++
            isReady = false
        }

        fun triggerOnReady() {
            isReady = true
            listener?.onReady(this)
        }

        fun triggerOnCancelled() {
            isReady = false
            listener?.onCancelled()
        }

        fun triggerOnFinished() {
            isReady = false
            listener?.onFinished()
        }
    }

    private fun createTestProgressCalculator(): ImeSyncEngine.ProgressCalculator =
        ImeSyncEngine.ProgressCalculator { currentOffset, targetOffset ->
            if (!currentOffset.isSpecified || !targetOffset.isSpecified) {
                0f
            } else {
                val translationY = currentOffset.y - targetOffset.y
                (1f - (translationY / INITIAL_TRANSLATION_PX)).coerceIn(0f, 1f)
            }
        }
}
