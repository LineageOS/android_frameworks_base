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

package com.android.systemui.notifications.ui.composable

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Velocity
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.notifications.ui.composable.ScrollTrackingModifierTest.TestScrollEvent.Finished
import com.android.systemui.notifications.ui.composable.ScrollTrackingModifierTest.TestScrollEvent.Started
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@SmallTest
class ScrollTrackingModifierTest : SysuiTestCase() {

    @get:Rule val rule = createComposeRule()

    sealed class TestScrollEvent {
        data object Started : TestScrollEvent()

        data class Finished(val cancelled: Boolean = false) : TestScrollEvent()
    }

    /** Events fired by the Node under test. */
    private lateinit var events: MutableList<TestScrollEvent>

    /**
     * Post to this NestedScrollDispatcher to fire the exact same nested scroll events
     * (dispatchPreScroll, dispatchPostScroll, etc.) that a real scrollable component would trigger
     * when scrolled. This allows us to simulate consumption and check the behavior of
     * trackScrolling without the overhead and potential flakiness of simulating real touch inputs.
     */
    private lateinit var dispatcher: NestedScrollDispatcher

    /** Set this to false to remove the Node under test from composition. */
    private var showComponent by mutableStateOf(true)

    @Before
    fun setUp() {
        events = mutableListOf()
        dispatcher = NestedScrollDispatcher()
        rule.setContent {
            if (showComponent) {
                Box(
                    Modifier.trackScrolling(
                            onScrollStarted = { events.add(Started) },
                            onScrollFinished = { cancelled -> events.add(Finished(cancelled)) },
                        )
                        .nestedScroll(remember { object : NestedScrollConnection {} }, dispatcher)
                )
            }
        }
    }

    /**
     * Simulates a scroll where all the amount is consumed by the inner nodes.
     *
     * @param availableOnStart delta available pre-scroll, which will be all consumed by inner nodes
     * @param source the source of the scroll event
     */
    private fun simulateScrollConsumed(
        availableOnStart: Offset = Offset(0f, 10f),
        source: NestedScrollSource = NestedScrollSource.UserInput,
    ) {
        dispatcher.dispatchPreScroll(availableOnStart, source)
        dispatcher.dispatchPostScroll(
            consumed = availableOnStart,
            available = Offset.Zero,
            source = source,
        )
    }

    /**
     * Simulate zero-consumption scroll (nothing consumed by inner nodes).
     *
     * @param available delta available pre-scroll, which will all come back post-scroll
     * @param source the source of the scroll event
     */
    private fun simulateZeroScroll(
        available: Offset = Offset(0f, 10f),
        source: NestedScrollSource = NestedScrollSource.UserInput,
    ) {
        dispatcher.dispatchPreScroll(available, source)
        dispatcher.dispatchPostScroll(
            consumed = Offset.Zero,
            available = available,
            source = source,
        )
    }

    /**
     * Simulate a fully settled fling cycle.
     *
     * @param availableOnStart the velocity which is available pre-fling, which will be all consumed
     *   by inner nodes, so there is nothing available post-fling
     */
    private suspend fun simulateFlingSettled(availableOnStart: Velocity = Velocity.Zero) {
        dispatcher.dispatchPreFling(availableOnStart)
        dispatcher.dispatchPostFling(consumed = availableOnStart, available = Velocity.Zero)
    }

    @Test
    fun zeroConsumption_doesNotTriggerEvents() {
        simulateZeroScroll(available = Offset(0f, 10f))

        assertThat(events).isEmpty()
    }

    @Test
    fun scrollUp_triggersOnScrollStarted() {
        simulateScrollConsumed(availableOnStart = Offset(0f, 10f))

        assertThat(events).containsExactly(Started)
    }

    @Test
    fun scrollDown_triggersOnScrollStarted() {
        simulateScrollConsumed(availableOnStart = Offset(0f, -10f))

        assertThat(events).containsExactly(Started)
    }

    @Test
    fun fullScrollCycle_triggersStartAndFinishCallbacks() = runTest {
        simulateScrollConsumed()
        simulateFlingSettled()

        assertThat(events).containsExactly(Started, Finished(false))
    }

    @Test
    fun fullScrollCycle_sideEffectSource_triggersStartAndFinishCallbacks() = runTest {
        simulateScrollConsumed(source = NestedScrollSource.SideEffect)
        simulateFlingSettled()

        assertThat(events).containsExactly(Started, Finished(false))
    }

    @Test
    fun activeSession_subsequentConsumption_doesNotFireAgain() {
        simulateScrollConsumed()
        simulateScrollConsumed()
        simulateScrollConsumed()

        assertThat(events).containsExactly(Started)
    }

    @Test
    fun activeSession_preFlingDoesNotTriggerOnScrollFinished() = runTest {
        simulateScrollConsumed()

        dispatcher.dispatchPreFling(Velocity(0f, 1000f))
        assertThat(events).containsExactly(Started)
    }

    @Test
    fun noPriorStart_flingSettled_doesNotFireFinish() = runTest {
        // No scroll consumed → no session active → onPostFling should not fire finish.
        simulateFlingSettled()

        assertThat(events).isEmpty()
    }

    @Test
    fun manySessions_produceOrderedCallbacks() = runTest {
        val n = 20
        repeat(n) {
            simulateScrollConsumed()
            simulateFlingSettled()
        }

        events.chunked(2).forEach { (startedEvent, finishedEvent) ->
            assertThat(startedEvent).isEqualTo(Started)
            assertThat(finishedEvent).isEqualTo(Finished())
        }
    }

    @Test
    fun activeSession_detach_firesOnScrollFinishedWithCancelledTrue() {
        simulateScrollConsumed()

        // Remove the component from composition
        showComponent = false
        rule.waitForIdle()

        assertThat(events).containsExactly(Started, Finished(true))
    }

    @Test
    fun onPreScroll_returnsZero() {
        val result = dispatcher.dispatchPreScroll(Offset(100f, 200f), NestedScrollSource.UserInput)

        assertThat(result).isEqualTo(Offset.Zero)
    }

    @Test
    fun onPostScroll_returnsZero() {
        val result =
            dispatcher.dispatchPostScroll(
                consumed = Offset(50f, 100f),
                available = Offset(50f, 100f),
                source = NestedScrollSource.UserInput,
            )

        assertThat(result).isEqualTo(Offset.Zero)
    }

    @Test
    fun onPreFling_returnsZero() = runTest {
        val result = dispatcher.dispatchPreFling(Velocity(0f, 5000f))

        assertThat(result).isEqualTo(Velocity.Zero)
    }

    @Test
    fun onPostFling_returnsZero() = runTest {
        val result = dispatcher.dispatchPostFling(Velocity(0f, 3000f), Velocity(0f, 2000f))

        assertThat(result).isEqualTo(Velocity.Zero)
    }
}
