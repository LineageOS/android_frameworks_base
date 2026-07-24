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

package com.android.compose.gesture

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTrackpadInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.Velocity
import com.android.systemui.Flags
import com.google.common.truth.Truth.assertThat
import kotlin.math.ceil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import platform.test.compose.createComposeRule

@RunWith(Parameterized::class)
class NestedDraggableTest(override val orientation: Orientation) : OrientationAware {
    companion object {
        @Parameterized.Parameters(name = "{0}")
        @JvmStatic
        fun orientations() = listOf(Orientation.Horizontal, Orientation.Vertical)
    }

    @get:Rule val rule = createComposeRule(useV2ComposeTestRule = false)

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Test
    fun simpleDrag() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation, effect))
            }

        assertThat(draggable.shouldStartDragCalled).isFalse()
        assertThat(draggable.onDragStartedCalled).isFalse()
        assertThat(draggable.onDragCalled).isFalse()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        var rootCenter = Offset.Zero
        rule.onRoot().performTouchInput {
            rootCenter = center
            down(center)
            moveBy((touchSlop + 10f).toOffset())
        }

        assertThat(draggable.shouldStartDragCalled).isTrue()
        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(10f)
        assertThat(draggable.onDragStartedPosition).isEqualTo(rootCenter)
        assertThat(draggable.onDragStartedSign).isEqualTo(1f)
        assertThat(draggable.onDragStoppedCalled).isFalse()

        rule.onRoot().performTouchInput { moveBy(20f.toOffset()) }

        assertThat(draggable.onDragDelta).isEqualTo(30f)
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(effect.applyToFlingDone).isFalse()

        rule.onRoot().performTouchInput {
            moveBy((-15f).toOffset())
            up()
        }

        assertThat(draggable.onDragDelta).isEqualTo(15f)
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    fun nestedScrollable() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation, effect)
                        .nestedScrollable(rememberScrollState())
                )
            }

        assertThat(draggable.onDragStartedCalled).isFalse()
        assertThat(draggable.onDragCalled).isFalse()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        var rootCenter = Offset.Zero
        rule.onRoot().performTouchInput {
            rootCenter = center
            down(center)
            moveBy((-touchSlop - 10f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(-10f)
        assertThat(draggable.onDragStartedPosition).isEqualTo(rootCenter)
        assertThat(draggable.onDragStartedSign).isEqualTo(-1f)
        assertThat(draggable.onDragStoppedCalled).isFalse()

        rule.onRoot().performTouchInput { moveBy((-20f).toOffset()) }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(-30f)
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(effect.applyToFlingDone).isFalse()

        rule.onRoot().performTouchInput {
            moveBy(15f.toOffset())
            up()
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(-15f)
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    fun nestedScrollable_disabled() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation, effect, nestedDragsEnabled = false)
                        .nestedScrollable(rememberScrollState())
                )
            }

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((-touchSlop - 10f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isFalse()
    }

    @Test
    fun onDragStoppedIsCalledWhenDraggableIsUpdatedAndReset() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        var orientation by mutableStateOf(orientation)
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation, effect))
            }

        assertThat(draggable.onDragStartedCalled).isFalse()

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(touchSlop.toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(effect.applyToFlingDone).isFalse()

        orientation =
            when (orientation) {
                Orientation.Horizontal -> Orientation.Vertical
                Orientation.Vertical -> Orientation.Horizontal
            }
        rule.waitForIdle()
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    fun onDragStoppedIsCalledWhenDraggableIsUpdatedAndReset_nestedScroll() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        var orientation by mutableStateOf(orientation)
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation, effect)
                        .nestedScrollable(rememberScrollState())
                )
            }

        assertThat(draggable.onDragStartedCalled).isFalse()

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 1f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(effect.applyToFlingDone).isFalse()

        orientation =
            when (orientation) {
                Orientation.Horizontal -> Orientation.Vertical
                Orientation.Vertical -> Orientation.Horizontal
            }
        rule.waitForIdle()
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    fun onDragStoppedIsCalledWhenDraggableIsRemovedDuringDrag() {
        val draggable = TestDraggable()
        val postFlingDelay = 10 * 16L
        val effect =
            TestOverscrollEffect(
                orientation,
                onPostFling = {
                    // We delay the fling so that we can check that the draggable node methods are
                    // still called until completion even when the node is removed.
                    delay(postFlingDelay)
                    it
                },
            ) {
                0f
            }
        var composeContent by mutableStateOf(true)
        val touchSlop =
            rule.setContentWithTouchSlop {
                // We add an empty nested scroll connection here from which the scope will be used
                // when dispatching the flings.
                Box(Modifier.nestedScroll(remember { object : NestedScrollConnection {} })) {
                    if (composeContent) {
                        Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation, effect))
                    }
                }
            }

        assertThat(draggable.onDragStartedCalled).isFalse()

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(touchSlop.toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(effect.applyToFlingDone).isFalse()

        composeContent = false
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(postFlingDelay)
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    fun onDragStoppedIsCalledWhenDraggableIsRemovedDuringDrag_nestedScroll() {
        val draggable = TestDraggable()
        val postFlingDelay = 10 * 16L
        val effect =
            TestOverscrollEffect(
                orientation,
                onPostFling = {
                    // We delay the fling so that we can check that the draggable node methods are
                    // still called until completion even when the node is removed.
                    delay(postFlingDelay)
                    it
                },
            ) {
                0f
            }
        var composeContent by mutableStateOf(true)
        val touchSlop =
            rule.setContentWithTouchSlop {
                // We add an empty nested scroll connection here from which the scope will be used
                // when dispatching the flings.
                Box(Modifier.nestedScroll(remember { object : NestedScrollConnection {} })) {
                    if (composeContent) {
                        Box(
                            Modifier.fillMaxSize()
                                .nestedDraggable(draggable, orientation, effect)
                                .nestedScrollable(rememberScrollState())
                        )
                    }
                }
            }

        assertThat(draggable.onDragStartedCalled).isFalse()

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 1f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(effect.applyToFlingDone).isFalse()

        composeContent = false
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(postFlingDelay)
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    fun onDragStoppedIsCalledWhenDraggableIsRemovedDuringFling() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        var composeContent by mutableStateOf(true)
        var preFlingCalled = false
        val unblockPrefling = CompletableDeferred<Velocity>()
        rule.setContent {
            if (composeContent) {
                Box(
                    Modifier.fillMaxSize()
                        // This nested scroll connection indefinitely suspends on pre fling, so that
                        // we can emulate what happens when the draggable is removed from
                        // composition while the pre-fling happens and onDragStopped() was not
                        // called yet.
                        .nestedScroll(
                            remember {
                                object : NestedScrollConnection {
                                    override suspend fun onPreFling(available: Velocity): Velocity {
                                        preFlingCalled = true
                                        return unblockPrefling.await()
                                    }
                                }
                            }
                        )
                        .nestedDraggable(draggable, orientation, effect)
                )
            }
        }

        assertThat(draggable.onDragStartedCalled).isFalse()

        // Swipe down.
        rule.onRoot().performTouchInput {
            when (orientation) {
                Orientation.Horizontal -> swipeLeft()
                Orientation.Vertical -> swipeDown()
            }
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(effect.applyToFlingDone).isFalse()
        assertThat(preFlingCalled).isTrue()

        composeContent = false
        unblockPrefling.complete(Velocity.Zero)
        rule.waitForIdle()
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    @Ignore("b/303224944#comment22")
    fun onDragStoppedIsCalledWhenNestedScrollableIsRemoved() {
        val draggable = TestDraggable()
        var composeNestedScrollable by mutableStateOf(true)
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation)
                        .then(
                            if (composeNestedScrollable) {
                                Modifier.nestedScrollable(rememberScrollState())
                            } else {
                                Modifier
                            }
                        )
                )
            }

        assertThat(draggable.onDragStartedCalled).isFalse()

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 1f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        composeNestedScrollable = false
        rule.waitForIdle()
        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    fun enabled() {
        val draggable = TestDraggable()
        var enabled by mutableStateOf(false)
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation, enabled = enabled)
                )
            }

        assertThat(draggable.onDragStartedCalled).isFalse()

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(touchSlop.toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isFalse()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        enabled = true
        rule.onRoot().performTouchInput {
            // Release previously up finger.
            up()

            down(center)
            moveBy(touchSlop.toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        enabled = false
        rule.waitForIdle()
        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    fun pointersDown() {
        val draggable = TestDraggable()
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation))
            }

        (1..5).forEach { nDown ->
            rule.onRoot().performTouchInput {
                repeat(nDown) { pointerId -> down(pointerId, center) }

                moveBy(pointerId = 0, touchSlop.toOffset())
            }

            assertThat(draggable.onDragStartedPointersDown).isEqualTo(nDown)

            rule.onRoot().performTouchInput {
                repeat(nDown) { pointerId -> up(pointerId = pointerId) }
            }
        }
    }

    @Test
    fun pointersDown_nestedScroll() {
        val draggable = TestDraggable()
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation)
                        .nestedScrollable(rememberScrollState())
                )
            }

        (1..5).forEach { nDown ->
            rule.onRoot().performTouchInput {
                repeat(nDown) { pointerId -> down(pointerId, center) }

                moveBy(pointerId = 0, (touchSlop + 1f).toOffset())
            }

            assertThat(draggable.onDragStartedPointersDown).isEqualTo(nDown)

            rule.onRoot().performTouchInput {
                repeat(nDown) { pointerId -> up(pointerId = pointerId) }
            }
        }
    }

    @Test
    fun pointersDown_downThenUpThenDown() {
        val draggable = TestDraggable()
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation))
            }

        val slopThird = ceil(touchSlop / 3f).toOffset()
        rule.onRoot().performTouchInput {
            repeat(5) { down(pointerId = it, center) } // + 5
            moveBy(pointerId = 0, slopThird)

            listOf(2, 3).forEach { up(pointerId = it) } // - 2
            moveBy(pointerId = 0, slopThird)

            listOf(5, 6, 7).forEach { down(pointerId = it, center) } // + 3
            moveBy(pointerId = 0, slopThird)
        }

        assertThat(draggable.onDragStartedPointersDown).isEqualTo(6)
    }

    @Test
    fun shouldStartDrag() {
        val draggable = TestDraggable()
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation))
            }

        // Drag in one direction.
        draggable.shouldStartDrag = false
        rule.onRoot().performTouchInput {
            down(center)
            moveBy(touchSlop.toOffset())
        }
        assertThat(draggable.onDragStartedCalled).isFalse()

        // Drag in the other direction.
        draggable.shouldStartDrag = true
        rule.onRoot().performTouchInput { moveBy(-touchSlop.toOffset()) }
        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStartedSign).isEqualTo(-1f)
        assertThat(draggable.onDragDelta).isEqualTo(0f)
    }

    @Test
    fun overscrollEffectIsUsedDuringNestedScroll() {
        var consumeDrag = true
        var consumedByDrag = 0f
        var consumedByEffect = 0f
        val draggable =
            TestDraggable(
                onDrag = {
                    if (consumeDrag) {
                        consumedByDrag += it
                        it
                    } else {
                        0f
                    }
                }
            )
        val effect =
            TestOverscrollEffect(orientation) { delta ->
                /* Consumes everything. */
                consumedByEffect += delta
                delta
            }

        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation, overscrollEffect = effect)
                        .nestedScrollable(rememberScrollState())
                )
            }

        // Swipe on the nested scroll. The draggable consumes the scrolls.
        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 10f).toOffset())
        }
        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(consumedByDrag).isEqualTo(10f)
        assertThat(consumedByEffect).isEqualTo(0f)

        // Stop consuming the scrolls in the draggable. The overscroll effect should now consume
        // the scrolls.
        consumeDrag = false
        rule.onRoot().performTouchInput { moveBy(20f.toOffset()) }
        assertThat(consumedByDrag).isEqualTo(10f)
        assertThat(consumedByEffect).isEqualTo(20f)

        assertThat(effect.applyToFlingDone).isFalse()
        rule.onRoot().performTouchInput { up() }
        assertThat(effect.applyToFlingDone).isTrue()
    }

    @Test
    fun awaitFling() = runTest {
        var flingIsDone = false
        val draggable =
            TestDraggable(
                onDragStopped = { _, awaitFling ->
                    // Start a coroutine in the background that waits for the fling to be finished.
                    launch {
                        awaitFling()
                        flingIsDone = true
                    }

                    0f
                }
            )

        val effectPostFlingCompletable = CompletableDeferred<Unit>()
        val effect =
            TestOverscrollEffect(
                orientation,
                onPostScroll = { 0f },
                onPostFling = {
                    effectPostFlingCompletable.await()
                    it
                },
            )

        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation, overscrollEffect = effect)
                )
            }

        assertThat(draggable.onDragStartedCalled).isFalse()

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(touchSlop.toOffset())
            up()
        }

        // The drag was started and stopped, but the fling is not finished yet as the overscroll
        // effect is stuck on the effectPostFlingCompletable.
        runCurrent()
        rule.waitForIdle()
        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isTrue()
        assertThat(flingIsDone).isFalse()

        effectPostFlingCompletable.complete(Unit)
        runCurrent()
        rule.waitForIdle()
        assertThat(flingIsDone).isTrue()
    }

    @Test
    fun pointerType() {
        val draggable = TestDraggable()
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation))
            }

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(touchSlop.toOffset())
        }

        assertThat(draggable.onDragStartedPointerType).isEqualTo(PointerType.Touch)
    }

    @Test
    fun pointerType_mouse() {
        val draggable = TestDraggable()
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation))
            }

        rule.onRoot().performMouseInput {
            moveTo(center)
            press()
            moveBy(touchSlop.toOffset())
            release()
        }

        assertThat(draggable.onDragStartedPointerType).isEqualTo(PointerType.Mouse)
    }

    @Test
    @Ignore("b/388507816: re-enable this when the crash in HitPath is fixed")
    fun pointersDown_clearedWhenDisabled() {
        val draggable = TestDraggable()
        var enabled by mutableStateOf(true)
        rule.setContent {
            Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation, enabled = enabled))
        }

        rule.onRoot().performTouchInput { down(center) }

        enabled = false
        rule.waitForIdle()

        rule.onRoot().performTouchInput { up() }

        enabled = true
        rule.waitForIdle()

        rule.onRoot().performTouchInput { down(center) }
    }

    @Test
    // TODO(b/388231324): Remove this.
    fun nestedScrollWithMouseWheelIsIgnored() {
        val draggable = TestDraggable()
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation)
                        .scrollable(rememberScrollableState { 0f }, orientation)
                )
            }

        rule.onRoot().performMouseInput {
            enter(center)
            scroll(
                touchSlop + 1f,
                when (orientation) {
                    Orientation.Horizontal -> ScrollWheel.Horizontal
                    Orientation.Vertical -> ScrollWheel.Vertical
                },
            )
        }

        assertThat(draggable.onDragStartedCalled).isFalse()
    }

    @Test
    fun doesNotConsumeGesturesWhenDisabled() {
        val buttonTag = "button"
        rule.setContent {
            Box {
                var count by remember { mutableStateOf(0) }
                Button(onClick = { count++ }, Modifier.testTag(buttonTag).align(Alignment.Center)) {
                    Text("Count: $count")
                }

                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(remember { TestDraggable() }, orientation, enabled = false)
                )
            }
        }

        rule.onNodeWithTag(buttonTag).assertTextEquals("Count: 0")

        // Click on the root at its center, where the button is located. Clicks should go through
        // the draggable and reach the button given that it is disabled.
        repeat(3) { rule.onRoot().performClick() }
        rule.onNodeWithTag(buttonTag).assertTextEquals("Count: 3")
    }

    @Test
    fun nestedDragNotStartedWhenEnabledAfterDragStarted() {
        val draggable = TestDraggable()
        var enabled by mutableStateOf(false)
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation, enabled = enabled)
                        .scrollable(rememberScrollableState { 0f }, orientation)
                )
            }

        rule.onRoot().performTouchInput { down(center) }

        enabled = true
        rule.waitForIdle()

        rule.onRoot().performTouchInput { moveBy((touchSlop + 1f).toOffset()) }

        assertThat(draggable.onDragStartedCalled).isFalse()
    }

    @Test
    fun availableAndConsumedScrollDeltas() {
        val totalScroll = 200f
        val consumedByEffectPreScroll = 10f // 200f => 190f
        val consumedByConnectionPreScroll = 20f // 190f => 170f
        val consumedByScroll = 30f // 170f => 140f
        val consumedByConnectionPostScroll = 40f // 140f => 100f

        // Available scroll values that we will check later.
        var availableToEffectPreScroll = 0f
        var availableToConnectionPreScroll = 0f
        var availableToScroll = 0f
        var availableToConnectionPostScroll = 0f
        var availableToEffectPostScroll = 0f

        val effect =
            TestOverscrollEffect(
                orientation,
                onPreScroll = {
                    availableToEffectPreScroll = it
                    consumedByEffectPreScroll
                },
                onPostScroll = {
                    availableToEffectPostScroll = it
                    it
                },
            )

        val connection =
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    availableToConnectionPreScroll = available.toFloat()
                    return consumedByConnectionPreScroll.toOffset()
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    assertThat(consumed.toFloat()).isEqualTo(consumedByScroll)
                    availableToConnectionPostScroll = available.toFloat()
                    return consumedByConnectionPostScroll.toOffset()
                }
            }

        val draggable =
            TestDraggable(
                onDrag = {
                    availableToScroll = it
                    consumedByScroll
                }
            )

        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedScroll(connection)
                        .nestedDraggable(draggable, orientation, effect)
                )
            }

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + totalScroll).toOffset())
        }

        assertThat(availableToEffectPreScroll).isEqualTo(200f)
        assertThat(availableToConnectionPreScroll).isEqualTo(190f)
        assertThat(availableToScroll).isEqualTo(170f)
        assertThat(availableToConnectionPostScroll).isEqualTo(140f)
        assertThat(availableToEffectPostScroll).isEqualTo(100f)
    }

    @Test
    fun availableAndConsumedVelocities() {
        val totalVelocity = 200f
        val consumedByEffectPreFling = 10f // 200f => 190f
        val consumedByConnectionPreFling = 20f // 190f => 170f
        val consumedByFling = 30f // 170f => 140f
        val consumedByConnectionPostFling = 40f // 140f => 100f

        // Available velocities that we will check later.
        var availableToEffectPreFling = 0f
        var availableToConnectionPreFling = 0f
        var availableToFling = 0f
        var availableToConnectionPostFling = 0f
        var availableToEffectPostFling = 0f

        val effect =
            TestOverscrollEffect(
                orientation,
                onPreFling = {
                    availableToEffectPreFling = it
                    consumedByEffectPreFling
                },
                onPostFling = {
                    availableToEffectPostFling = it
                    it
                },
                onPostScroll = { 0f },
            )

        val connection =
            object : NestedScrollConnection {
                override suspend fun onPreFling(available: Velocity): Velocity {
                    availableToConnectionPreFling = available.toFloat()
                    return consumedByConnectionPreFling.toVelocity()
                }

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity,
                ): Velocity {
                    assertThat(consumed.toFloat()).isEqualTo(consumedByFling)
                    availableToConnectionPostFling = available.toFloat()
                    return consumedByConnectionPostFling.toVelocity()
                }
            }

        val draggable =
            TestDraggable(
                onDragStopped = { velocity, _ ->
                    availableToFling = velocity
                    consumedByFling
                },
                onDrag = { 0f },
            )

        rule.setContent {
            Box(
                Modifier.fillMaxSize()
                    .nestedScroll(connection)
                    .nestedDraggable(draggable, orientation, effect)
            )
        }

        rule.onRoot().performTouchInput {
            when (orientation) {
                Orientation.Horizontal -> swipeWithVelocity(topLeft, topRight, totalVelocity)
                Orientation.Vertical -> swipeWithVelocity(topLeft, bottomLeft, totalVelocity)
            }
        }

        assertThat(availableToEffectPreFling).isWithin(1f).of(200f)
        assertThat(availableToConnectionPreFling).isWithin(1f).of(190f)
        assertThat(availableToFling).isWithin(1f).of(170f)
        assertThat(availableToConnectionPostFling).isWithin(1f).of(140f)
        assertThat(availableToEffectPostFling).isWithin(1f).of(100f)
    }

    @Test
    fun isReadyToDrag() {
        var isReadyToDrag by mutableStateOf(false)
        val draggable = TestDraggable(isReadyToDrag = { isReadyToDrag })
        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation))
            }

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 10f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(0f)

        rule.onRoot().performTouchInput { moveBy(20f.toOffset()) }
        assertThat(draggable.onDragDelta).isEqualTo(0f)

        // Flag as ready to drag. We still ignore the next drag after that.
        isReadyToDrag = true
        rule.onRoot().performTouchInput { moveBy(30f.toOffset()) }
        assertThat(draggable.onDragDelta).isEqualTo(0f)

        // Now we drag.
        rule.onRoot().performTouchInput { moveBy(40f.toOffset()) }
        assertThat(draggable.onDragDelta).isEqualTo(40f)
    }

    @Test
    fun consumeNestedPreScroll() {
        var consumeNestedPreScroll by mutableStateOf(false)
        val draggable = TestDraggable(shouldConsumeNestedPreScroll = { consumeNestedPreScroll })

        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation)
                        // Always consume everything so that the only way to start the drag is to
                        // intercept preScroll events.
                        .scrollable(rememberScrollableState { it }, orientation)
                )
            }

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 1f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isFalse()

        consumeNestedPreScroll = true
        rule.onRoot().performTouchInput { moveBy(1f.toOffset()) }

        assertThat(draggable.onDragStartedCalled).isTrue()
    }

    @Test
    fun autoStopNestedDrags() {
        var consumeScrolls by mutableStateOf(true)
        val draggable =
            TestDraggable(autoStopNestedDrags = true, onDrag = { if (consumeScrolls) it else 0f })

        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(
                    Modifier.fillMaxSize()
                        .nestedDraggable(draggable, orientation)
                        .scrollable(rememberScrollableState { 0f }, orientation)
                )
            }

        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 1f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        rule.onRoot().performTouchInput { moveBy(50f.toOffset()) }

        assertThat(draggable.onDragStoppedCalled).isFalse()

        consumeScrolls = false
        rule.onRoot().performTouchInput { moveBy(1f.toOffset()) }

        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    // Regression test for b/458382766.
    fun twoNestedScrollablesWithBadTiming() = runTest {
        val draggable = TestDraggable()
        val dispatcher = NestedScrollDispatcher()
        val connection = object : NestedScrollConnection {}

        /**
         * Emulates a nested scroll through calls to [dispatcher] using the expected order of calls:
         * - preScroll(source=UserInput)
         * - postScroll(source=UserInput)
         * - ...
         * - preFling()
         * - preScroll(source=SideEffect)
         * - postScroll(source=SideEffect)
         * - ...
         * - postFling()
         */
        suspend fun emulateNestedScroll(
            beforePreFling: suspend () -> Unit = {},
            afterPreFling: suspend () -> Unit = {},
        ) {
            // Scroll.
            val scroll = 20f.toOffset()
            val preConsumed = dispatcher.dispatchPreScroll(scroll, NestedScrollSource.UserInput)
            dispatcher.dispatchPostScroll(
                preConsumed,
                scroll - preConsumed,
                NestedScrollSource.UserInput,
            )

            // Fling.
            beforePreFling()
            val velocity = 10f.toVelocity()
            dispatcher.dispatchPreFling(velocity)
            afterPreFling()

            // Assumes the remaining velocity translates into a scroll of 5f.
            val flingScroll = 5f.toOffset()
            val flingPreConsumed =
                dispatcher.dispatchPreScroll(flingScroll, NestedScrollSource.SideEffect)
            dispatcher.dispatchPostScroll(
                flingPreConsumed,
                flingScroll - flingPreConsumed,
                NestedScrollSource.SideEffect,
            )
            dispatcher.dispatchPostFling(Velocity.Zero, Velocity.Zero)
        }

        rule.setContent {
            Box(
                Modifier.fillMaxSize()
                    .nestedDraggable(draggable, orientation)
                    .nestedScroll(connection, dispatcher)
            )
        }

        // Start a real touch down (otherwise nested scrolls are ignored).
        rule.onRoot().performTouchInput { down(center) }

        // Do one normal nested scroll to check that the drag is correctly started when emulating a
        // nested scroll.
        emulateNestedScroll()
        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isTrue()

        // Do one nested scroll and simulate bad timing where a second nested scroll is started
        // right between the preFling() and preScroll(SideEffect) calls of the first scroll.
        emulateNestedScroll(
            afterPreFling = {
                coroutineScope {
                    val latch = CompletableDeferred<Unit>()
                    val job = launch {
                        emulateNestedScroll(
                            beforePreFling = {
                                // Unlock the first scroll and block this preFling so that
                                // the firstScroll preScroll(SideEffect) runs.
                                latch.complete(Unit)
                                awaitCancellation()
                            }
                        )
                    }

                    latch.await()
                    job.cancel()
                }
            }
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_NESTEDDRAGGABLE_GESTURE_PICKUP)
    fun gesturePickup_continuesDragWhenChildScrollableIsRemoved() {
        var showChildScrollable by mutableStateOf(true)
        val draggable = TestDraggable()

        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation)) {
                    if (showChildScrollable) {
                        Box(
                            Modifier.fillMaxSize()
                                // Return 0f so the scroll bubbles up to the parent NestedDraggable
                                .scrollable(rememberScrollableState { 0f }, orientation)
                        )
                    }
                }
            }

        // 1. Start the gesture on the child scrollable.
        rule.onRoot().performTouchInput {
            down(center)
            moveBy((touchSlop + 10f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(draggable.onDragDelta).isEqualTo(10f)

        // Reset the tracker so we can explicitly see the pickup happen.
        draggable.onDragStartedCalled = false

        // 2. Remove the child scrollable mid-gesture.
        showChildScrollable = false
        rule.waitForIdle()

        // 3. Continue the gesture, the parent pointerInput loop picks up the raw touch events.
        rule.onRoot().performTouchInput {
            // Wakes up the Final pass loop.
            moveBy(20f.toOffset())

            // Evaluated by the slop detector, immediately passing slop and starting a new drag.
            moveBy(30f.toOffset())
        }

        // Because the nested scroll node was removed, it cleanly aborts the nested scroll and calls
        // onDragStopped on the parent.
        assertThat(draggable.onDragStoppedCalled).isTrue()
        // Reset to verify the final stop
        draggable.onDragStoppedCalled = false

        // The parent started a new drag seamlessly!
        assertThat(draggable.onDragStartedCalled).isTrue()

        // The picked-up drag recalculates slop relative to the original down event.
        // Total movement = 10f (initial) + 20f (wake up) + 30f (slop trigger) = 60f.
        assertThat(draggable.onDragDelta).isEqualTo(60f)

        // 4. Finish the gesture normally
        rule.onRoot().performTouchInput { up() }

        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_NESTEDDRAGGABLE_GESTURE_PICKUP)
    fun gesturePickup_ignoresZeroDeltaEvents() {
        val draggable = TestDraggable()

        val touchSlop =
            rule.setContentWithTouchSlop {
                Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation)) {
                    Box(
                        Modifier.fillMaxSize()
                            .scrollable(rememberScrollableState { 0f }, orientation)
                    )
                }
            }

        rule.onRoot().performTouchInput {
            down(center)
            moveTo(center + (touchSlop + 10f).toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        // 0-delta event: move to the same position.
        rule.onRoot().performTouchInput { moveTo(center + (touchSlop + 10f).toOffset()) }

        // Continue drag.
        rule.onRoot().performTouchInput { moveTo(center + (touchSlop + 20f).toOffset()) }

        // It should still be started (not restarted, so onDragStoppedCalled should still be false).
        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        rule.onRoot().performTouchInput { up() }

        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_NESTEDDRAGGABLE_TOUCHPAD_PAN_DRAGS)
    fun pan_simplePan() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        rule.setContent {
            Box(
                Modifier.fillMaxSize()
                    .nestedDraggable(
                        draggable = draggable,
                        orientation = orientation,
                        overscrollEffect = effect,
                    )
            )
        }

        assertThat(draggable.shouldStartDragCalled).isFalse()
        assertThat(draggable.onDragStartedCalled).isFalse()
        assertThat(draggable.onDragCalled).isFalse()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        rule.onRoot().performTrackpadInput {
            panStart()
            panMoveBy(10f.toOffset())
            panEnd()
        }

        assertThat(draggable.shouldStartDragCalled).isTrue()

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStartedPointersDown).isEqualTo(1)
        assertThat(draggable.onDragStartedSign).isEqualTo(1f)

        assertThat(draggable.onDragCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(10f)

        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_NESTEDDRAGGABLE_TOUCHPAD_PAN_DRAGS)
    fun pan_multiplePans() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        rule.setContent {
            Box(
                Modifier.fillMaxSize()
                    .nestedDraggable(
                        draggable = draggable,
                        orientation = orientation,
                        overscrollEffect = effect,
                    )
            )
        }

        rule.onRoot().performTrackpadInput {
            panStart()
            panMoveBy(10f.toOffset())
            panMoveBy(20f.toOffset())
            panEnd()
        }

        assertThat(draggable.onDragCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(30f)
        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_NESTEDDRAGGABLE_TOUCHPAD_PAN_DRAGS)
    fun pan_respectsShouldStartDrag() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        rule.setContent {
            Box(
                Modifier.fillMaxSize()
                    .nestedDraggable(
                        draggable = draggable,
                        orientation = orientation,
                        overscrollEffect = effect,
                    )
            )
        }

        assertThat(draggable.shouldStartDragCalled).isFalse()
        assertThat(draggable.onDragStartedCalled).isFalse()
        assertThat(draggable.onDragCalled).isFalse()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        draggable.shouldStartDrag = false

        rule.onRoot().performTrackpadInput {
            panStart()
            panMoveBy(10f.toOffset())
            panEnd()
        }

        assertThat(draggable.shouldStartDragCalled).isTrue()
        assertThat(draggable.onDragStartedCalled).isFalse()

        draggable.shouldStartDrag = true
        draggable.shouldStartDragCalled = false

        rule.onRoot().performTrackpadInput {
            panStart()
            panMoveBy(10f.toOffset())
            panEnd()
        }

        assertThat(draggable.shouldStartDragCalled).isTrue()

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStartedPointersDown).isEqualTo(1)
        assertThat(draggable.onDragStartedSign).isEqualTo(1f)

        assertThat(draggable.onDragCalled).isTrue()
        assertThat(draggable.onDragDelta).isEqualTo(10f)

        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_NESTEDDRAGGABLE_TOUCHPAD_PAN_DRAGS)
    fun pan_disabledIfFlagDisabled() {
        val draggable = TestDraggable()
        val effect = TestOverscrollEffect(orientation) { 0f }
        rule.setContent {
            Box(
                Modifier.fillMaxSize()
                    .nestedDraggable(
                        draggable = draggable,
                        orientation = orientation,
                        overscrollEffect = effect,
                    )
            )
        }

        assertThat(draggable.shouldStartDragCalled).isFalse()
        assertThat(draggable.onDragStartedCalled).isFalse()
        assertThat(draggable.onDragCalled).isFalse()
        assertThat(draggable.onDragStoppedCalled).isFalse()

        rule.onRoot().performTrackpadInput {
            panStart()
            panMoveBy(10f.toOffset())
            panEnd()
        }

        assertThat(draggable.shouldStartDragCalled).isFalse()
        assertThat(draggable.onDragStartedCalled).isFalse()
        assertThat(draggable.onDragCalled).isFalse()
        assertThat(draggable.onDragStoppedCalled).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_NESTEDDRAGGABLE_TOUCHPAD_PAN_DRAGS)
    fun gesturePickup_withPanScrolling() {
        var showChildScrollable by mutableStateOf(true)
        val draggable = TestDraggable()

        val childScrollableTag = "childScrollable"
        rule.setContent {
            Box(Modifier.fillMaxSize().nestedDraggable(draggable, orientation)) {
                if (showChildScrollable) {
                    Box(
                        Modifier.fillMaxSize()
                            .testTag(childScrollableTag)
                            // Return 0f so the scroll bubbles up to the parent NestedDraggable
                            .scrollable(rememberScrollableState { 0f }, orientation)
                    )
                }
            }
        }

        // 1. Start the gesture on the child scrollable. It propagates to the parent NestedDraggable
        // through the NestedScrollConnection.
        rule.onNodeWithTag(childScrollableTag).performTrackpadInput {
            panStart()
            panMoveBy(10f.toOffset())
        }

        assertThat(draggable.onDragStartedCalled).isTrue()
        assertThat(draggable.onDragStoppedCalled).isFalse()
        assertThat(draggable.onDragDelta).isEqualTo(10f)

        // Reset the tracker so we can explicitly see the pickup happen.
        draggable.onDragStartedCalled = false

        // 2. Remove the child scrollable mid-gesture.
        showChildScrollable = false
        rule.waitForIdle()

        // 3. Continue the gesture, the parent pointerInput loop picks up the raw touch events.
        rule.onRoot().performTrackpadInput {
            // Wakes up the Final pass loop.
            panMoveBy(10f.toOffset())

            // Evaluated by the pan motion detector
            panMoveBy(10f.toOffset())
        }

        // Because the nested scroll node was removed, it cleanly aborts the nested scroll and calls
        // onDragStopped on the parent.
        assertThat(draggable.onDragStoppedCalled).isTrue()
        // Reset to verify the final stop
        draggable.onDragStoppedCalled = false

        // The parent starts a new drag.
        assertThat(draggable.onDragStartedCalled).isTrue()

        // There is no slop for trackpad pan drags, so the total seen onDragDelta on the parent is
        // the sum of the drag deltas so far. Note that it is intentional that the deltas from
        // before and during the parent picking up the gesture are part of this (10f before + 10f
        // wake up + 10f after), to be consistent with the "touch drag" case.
        assertThat(draggable.onDragDelta).isEqualTo(30f)

        // 4. Finish the gesture normally
        rule.onRoot().performTrackpadInput { panEnd() }

        assertThat(draggable.onDragStoppedCalled).isTrue()
    }

    private fun ComposeContentTestRule.setContentWithTouchSlop(
        content: @Composable () -> Unit
    ): Float {
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            content()
        }
        return touchSlop
    }

    private fun Modifier.nestedScrollable(scrollState: ScrollState): Modifier {
        return when (orientation) {
            Orientation.Vertical -> verticalScroll(scrollState)
            Orientation.Horizontal -> horizontalScroll(scrollState)
        }
    }

    private class TestDraggable(
        private val onDragStarted: (Offset, Float) -> Unit = { _, _ -> },
        private val onDrag: (Float) -> Float = { it },
        private val onDragStopped: suspend (Float, awaitFling: suspend () -> Unit) -> Float =
            { velocity, _ ->
                velocity
            },
        private val shouldConsumeNestedPostScroll: (Float) -> Boolean = { true },
        private val shouldConsumeNestedPreScroll: (Float) -> Boolean = { false },
        private val isReadyToDrag: () -> Boolean = { true },
        private val autoStopNestedDrags: Boolean = false,
    ) : NestedDraggable {
        var shouldStartDrag = true
        var shouldStartDragCalled = false
        var onDragStartedCalled = false
        var onDragCalled = false
        var onDragStoppedCalled = false

        var onDragStartedPosition = Offset.Zero
        var onDragStartedSign = 0f
        var onDragStartedPointersDown = 0
        var onDragStartedPointerType: PointerType? = null
        var onDragDelta = 0f

        override fun shouldStartDrag(change: PointerInputChange): Boolean {
            shouldStartDragCalled = true
            return shouldStartDrag
        }

        override fun onDragStarted(
            position: Offset,
            sign: Float,
            pointersDown: Int,
            pointerType: PointerType?,
        ): NestedDraggable.Controller {
            onDragStartedCalled = true
            onDragStartedPosition = position
            onDragStartedSign = sign
            onDragStartedPointersDown = pointersDown
            onDragStartedPointerType = pointerType
            onDragDelta = 0f

            onDragStarted.invoke(position, sign)
            return object : NestedDraggable.Controller {
                override val autoStopNestedDrags: Boolean = this@TestDraggable.autoStopNestedDrags

                override val isReadyToDrag: Boolean
                    get() = isReadyToDrag()

                override fun onDrag(delta: Float): Float {
                    onDragCalled = true
                    onDragDelta += delta
                    return onDrag.invoke(delta)
                }

                override suspend fun onDragStopped(
                    velocity: Float,
                    awaitFling: suspend () -> Unit,
                ): Float {
                    onDragStoppedCalled = true
                    return onDragStopped.invoke(velocity, awaitFling)
                }
            }
        }

        override fun shouldConsumeNestedPostScroll(sign: Float): Boolean {
            return shouldConsumeNestedPostScroll.invoke(sign)
        }

        override fun shouldConsumeNestedPreScroll(sign: Float): Boolean {
            return shouldConsumeNestedPreScroll.invoke(sign)
        }
    }
}
