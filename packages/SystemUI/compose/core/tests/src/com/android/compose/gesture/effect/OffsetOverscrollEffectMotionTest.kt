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

package com.android.compose.gesture.effect

import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.compose.gesture.effect.OffsetOverscrollEffectMotionTest.Companion.delta
import com.android.systemui.Flags.FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT
import com.android.systemui.Flags.FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT
import com.android.systemui.Flags.FLAG_STL_FLING_DYNAMIC_SPRING
import com.google.common.truth.Correspondence
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.motion.compose.ComposeRecordingSpec
import platform.test.motion.compose.FixedConfiguration
import platform.test.motion.compose.MotionControl
import platform.test.motion.compose.MotionControlFn
import platform.test.motion.compose.createFixedConfigurationComposeMotionTestRule
import platform.test.motion.compose.feature
import platform.test.motion.compose.recordMotion
import platform.test.motion.compose.runTest
import platform.test.motion.golden.Feature
import platform.test.motion.golden.FeatureCapture
import platform.test.motion.golden.TimeSeries
import platform.test.motion.golden.ValueDataPoint
import platform.test.motion.golden.asDataPoint
import platform.test.motion.golden.dataPointType
import platform.test.motion.testing.createGoldenPathManager

@RunWith(AndroidJUnit4::class)
@EnableFlags(
    FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT,
    FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT,
    FLAG_STL_FLING_DYNAMIC_SPRING,
)
@OptIn(ExperimentalFoundationApi::class)
class OffsetOverscrollEffectMotionTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private var previousVelocityTrackerFixFlag = true

    @Before
    fun setUp() {
        // TODO(b/548074866): Re-enable once motion goldens are updated after Compose drop.
        previousVelocityTrackerFixFlag = ComposeFoundationFlags.isDraggableVelocityTrackerFixEnabled
        ComposeFoundationFlags.isDraggableVelocityTrackerFixEnabled = false
    }

    @After
    fun tearDown() {
        ComposeFoundationFlags.isDraggableVelocityTrackerFixEnabled = previousVelocityTrackerFixFlag
    }

    private val goldenPathManager =
        createGoldenPathManager("frameworks/base/packages/SystemUI/compose/core/tests/goldens")

    @get:Rule
    val motionTestRule =
        createFixedConfigurationComposeMotionTestRule(
            goldenPathManager,
            configuration = FixedConfiguration(density = Density(1f), touchSlop = 10.dp),
        )

    val density
        get() = checkNotNull(motionTestRule.toolkit.fixedConfiguration).density

    private val scrollableSize = 150.dp
    private val scrollableSizePx = with(density) { scrollableSize.toPx() }

    @Test
    fun fling_whileScrolling_scrollsToEndAndOvershoots() {
        overscrollGoldenTest(
            recording = {
                // Swipe down, the fling needs to scroll to the end of the scrollable and overshoot
                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    swipeWithVelocity(
                        start = Offset(0f, scrollableSize.toPx() / 2),
                        end = Offset.Zero,
                        endVelocity = 2000f,
                    )
                }
            }
        ) { timeSeries, scrollState ->
            assertThat(scrollState.value).isEqualTo(scrollableSizePx.toInt())
        }
    }

    @Test
    fun fling_whileOverscrolling_animatesOvershootBack() {
        overscrollGoldenTest(
            recording = {
                // Overscroll at the beginning
                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    swipeWithVelocity(
                        start = Offset.Zero,
                        end = Offset(0f, scrollableSize.toPx() / 2),
                        endVelocity = 2000f,
                    )
                }
            }
        ) { timeSeries, scrollState ->
            assertThat(scrollState.value).isEqualTo(0)
        }
    }

    @Test
    fun fling_whileMassivelyOverscrolling_animatesOvershootBack_doesNotPerformFling() {
        overscrollGoldenTest(
            recording = {
                // Overscroll at the beginning
                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    swipeWithVelocity(
                        start = Offset.Zero,
                        end = Offset(0f, scrollableSize.toPx() * 4),
                        endVelocity = 15000f,
                    )
                }
            }
        ) { timeSeries, scrollState ->
            // the overscroll must have settled, and consumed all the velocity;
            assertThat(scrollState.value).isEqualTo(0)
            // must not have scrolled
            assertThat(timeSeries.scrollOffset.all { it == 0 }).isTrue()
        }
    }

    @Test
    fun flingInOppositeDirection_whileOverscrolling_clearsOvershootAndScrolls() {
        overscrollGoldenTest(
            options = ContentOverscrollEffectOptions(),
            recording = {
                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    // This gesture overdrag by twice the scrollable distance, reverses and ends
                    // with a high velocity before the overscroll is complete
                    down(topCenter)
                    listOf(1f, 2f, 1.5f, 1f, 0.5f).forEach {
                        moveTo(Offset(centerX, scrollableSize.toPx() * it))
                    }

                    up()
                }
            },
        ) { timeSeries, scrollState ->
            // we expect to have scrolled somewhat
            assertThat(scrollState.value).isGreaterThan(0)
        }
    }

    @Test
    fun flingInOppositeDirection_alwaysConsumeFullFling_clearsOvershootButDoesNotScroll() {
        overscrollGoldenTest(
            options = ContentOverscrollEffectOptions(alwaysConsumeFullFling = true),
            recording = {
                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    // This gesture overdrag by twice the scrollable distance, reverses and ends
                    // with a high velocity before the overscroll is complete
                    down(topCenter)
                    listOf(1f, 2f, 1.5f, 1f, 0.5f).forEach {
                        moveTo(Offset(centerX, scrollableSize.toPx() * it))
                    }

                    up()
                }
            },
        ) { timeSeries, scrollState ->
            // the overscroll must have settled, and consumed all the velocity;
            assertThat(scrollState.value).isEqualTo(0)
            // must not have scrolled
            assertThat(timeSeries.scrollOffset.all { it == 0 }).isTrue()
        }
    }

    @Test
    fun whileOverscrolled_newFlingInOppositeDirection_consumesOverscrollAndScrolls() {
        overscrollGoldenTest(
            recording = {
                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    swipeWithVelocity(
                        start = Offset.Zero,
                        end = Offset(0f, scrollableSize.toPx()),
                        endVelocity = 2000f,
                    )
                }
                awaitFrames(2)

                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    swipeWithVelocity(
                        start = Offset(0f, scrollableSize.toPx() * .75f),
                        end = Offset.Zero,
                        endVelocity = 3000f,
                    )
                }
            }
        ) { timeSeries, scrollState ->
            assertThat(scrollState.value).isGreaterThan(0)

            // Scrolling and overscrolling must never happen at the same time
            assertThat(
                    timeSeries.scrollOffset.zip(timeSeries.overscrollAmount).map {
                        (scrollOffset, overscrollAmount) ->
                        (scrollOffset != 0) && (overscrollAmount != 0f)
                    }
                )
                .doesNotContain(true)
        }
    }

    @Test
    fun nextScrollGesture_whileBouncing_doesNotStopAnimation() {
        // This test verifies that starting a new gesture into the opposite direction just at the
        // time the overscroll animation bounces in the opposite direction:
        // 1) the first gesture overscrolls and let's go
        //    -> the gesture ended in the direction of the overscroll, thus the overscroll must
        //       settle at 0
        // 2) while overscroll animates back, it will become negative as the spring bounces around
        //    zero
        // 3) just at this time, a gesture in the opposite direction starts
        //    -> this gesture must still work under the assumption of the original overdrag
        // The failure this catches is if the user flings to the ens of the list, and while the
        // overscroll settles, flings back in the other direction. This test verifies this is always
        // possible, and is not depending on the oscillations of the spring.
        overscrollGoldenTest(
            converter = LinearOverscrollDistanceConverter,
            spec = MotionScheme.expressive().fastSpatialSpec(),
            recording = {
                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    swipe(
                        start = Offset.Zero,
                        end = Offset(0f, scrollableSize.toPx()),
                        durationMillis = 64,
                    )
                }

                awaitFrames(9)

                performTouchInputAsync(onNodeWithTag("scrollable")) {
                    swipe(
                        start = Offset.Zero,
                        end = Offset(0f, -scrollableSize.toPx()),
                        durationMillis = 64,
                    )
                }
            },
        ) { timeSeries, scrollState ->
            val gestureRanges = timeSeries.gestureRanges
            val pointer = timeSeries.pointer
            val overscrollAmount = timeSeries.overscrollAmount
            val scrollOffset = timeSeries.scrollOffset
            val marker = timeSeries.marker

            // we performed two gestures in this test
            assertThat(gestureRanges).hasSize(2)
            // the first gesture must have produced positive overscroll values
            assertThat(overscrollAmount.slice(gestureRanges[0]).all { it >= 0 }).isTrue()
            // the second gesture must have run while the overscroll are negative
            assertThat(overscrollAmount.slice(gestureRanges[1]).all { it < 0 }).isTrue()

            // the scroll deltas of the second gesture must be the inverse of the pointer deltas
            val scrollDeltas = scrollOffset.delta.slice(gestureRanges[1])
            val pointerDeltas = pointer.delta.slice(gestureRanges[1])
            // +- 0.5, due to int rounding
            assertThat(scrollDeltas)
                .comparingElementsUsing(Correspondence.tolerance(0.5))
                .containsExactlyElementsIn(pointerDeltas.map { -it })

            // verify the marker position before and after the second gesture starts
            val secondGestureStart = gestureRanges[1].start
            // before, the effective position must always be positive (its overdragged)
            assertThat(marker.take(secondGestureStart).all { it >= 0 }).isTrue()
            // afterward, the position must always be negative (its now dragged)
            assertThat(marker.drop(secondGestureStart + 1).all { it < 0 }).isTrue()
        }
    }

    fun overscrollGoldenTest(
        recording: MotionControlFn,
        options: ContentOverscrollEffectOptions = ContentOverscrollEffectOptions.Defaults,
        converter: OverscrollDistanceConverter = density.TanhOverscrollDistanceConverter(),
        spec: FiniteAnimationSpec<Float> = MotionScheme.standard().slowSpatialSpec(),
        verification: (TimeSeries, ScrollState) -> Unit,
    ) =
        motionTestRule.runTest {
            var pointerY by mutableFloatStateOf(Float.NaN)
            val scrollState = ScrollState(0)
            lateinit var overscrollEffect: BaseContentOverscrollEffect

            val motion =
                recordMotion(
                    {
                        val animationScope = rememberCoroutineScope()
                        overscrollEffect =
                            remember(animationScope, spec, converter, options) {
                                OffsetOverscrollEffect(animationScope, spec, options, converter)
                            }

                        Box(
                            Modifier.padding(all = 20.dp).pointerInput(Unit) {
                                awaitEachGesture {
                                    pointerY = awaitFirstDown(requireUnconsumed = false).position.y

                                    var isDown = true
                                    do {
                                        val changes = awaitPointerEvent().changes
                                        pointerY = changes.last().position.y
                                        isDown = changes.any { it.pressed }
                                    } while (isDown)
                                    pointerY = Float.NaN
                                }
                            }
                        ) {
                            Box(
                                Modifier.height(scrollableSize)
                                    .background(Color.Red)
                                    .verticalScroll(
                                        state = scrollState,
                                        overscrollEffect = overscrollEffect,
                                    )
                                    .testTag("scrollable")
                            ) {
                                // Marker box to track accumulated scroll + offset, this is what the
                                // user sees.
                                // The visual pattern is to easily see the movement during debugging
                                Box(
                                    modifier =
                                        Modifier.padding(horizontal = 10.dp)
                                            .size(width = 10.dp, height = scrollableSize * 2)
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(Color.Black, Color.White),
                                                    start = Offset(0f, 0f),
                                                    end =
                                                        Offset(
                                                            0f,
                                                            with(density) { scrollableSize.toPx() },
                                                        ),
                                                    tileMode = TileMode.Repeated,
                                                )
                                            )
                                            .testTag("marker")
                                )
                            }
                        }
                    },
                    ComposeRecordingSpec(
                        MotionControl {
                            recording()
                            awaitIdle()
                        },
                        recordBefore = false,
                        recordAfter = false,
                    ) {
                        feature("scrollOffset") { scrollState.value.asDataPoint() }
                        feature("overscrollAmount") {
                            overscrollEffect.visualDistance.value.asDataPoint()
                        }
                        feature("overscrollDirection") {
                            overscrollEffect.overscrollDirection.asDataPoint()
                        }
                        feature("pointer") { pointerY.asDataPoint() }
                        feature(hasTestTag("marker"), yPositionInRoot, "marker")
                    },
                )
            assertThat(motion).timeSeriesMatchesGolden()

            // at the end of each test, the overscroll effect must not be active
            assertThat(overscrollEffect.visualDistance.value).isEqualTo(0f)
            assertThat(overscrollEffect.isInProgress).isEqualTo(false)

            verification(motion.timeSeries, scrollState)
        }

    private companion object {

        val yPositionInRoot =
            FeatureCapture<SemanticsNode, Float>("y", Float.dataPointType) { it.positionInRoot.y }

        val TimeSeries.scrollOffset: List<Int>
            get() = dataPoints("scrollOffset")

        val TimeSeries.overscrollAmount: List<Float>
            get() = dataPoints("overscrollAmount")

        val TimeSeries.pointer: List<Float>
            get() = dataPoints("pointer")

        val TimeSeries.marker: List<Float>
            get() = dataPoints("marker")

        val List<Number>.delta: List<Float>
            get() = mapIndexed { index, value ->
                if (index == 0) 0f
                else (value.toFloat() - this[index - 1].toFloat()).takeIf { it.isFinite() } ?: 0f
            }

        val TimeSeries.gestureRanges: List<IntRange>
            get() = buildList {
                var start = -1
                pointer.forEachIndexed { index, value ->
                    if (!value.isNaN() && start == -1) {
                        start = index
                    } else if (value.isNaN() && start != -1) {
                        add(start until index)
                        start = -1
                    }
                }
            }

        /**
         * Returns data points for the given [featureName].
         *
         * Throws a [ClassCastException] if any data point is not a [ValueDataPoint] of type [T].
         */
        inline fun <reified T : Any> TimeSeries.dataPoints(featureName: String): List<T> {
            return (features[featureName] as Feature<*>).dataPoints.map {
                (it as ValueDataPoint).value as T
            }
        }

        object LinearOverscrollDistanceConverter : OverscrollDistanceConverter {
            override val RawDistance.toVisual: VisualDistance
                get() = VisualDistance(value)

            override val VisualDistance.toRaw: RawDistance
                get() = RawDistance(value)

            override fun RawDistance.toVisualVelocity(rawVelocity: Float): Float {
                return rawVelocity
            }
        }
    }
}
