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

package com.android.systemui.animation

import android.animation.AnimatorRuleRecordingSpec
import android.animation.AnimatorTestRuleToolkit
import android.animation.MotionControl
import android.animation.recordMotion
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.GradientDrawable
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.MotionTest
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.activity.EmptyTestActivity
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.kosmos.testScope
import com.android.systemui.runOnMainThreadAndWaitForIdleSync
import com.android.systemui.testKosmos
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.motion.MotionTestRule
import platform.test.motion.RecordedMotion
import platform.test.motion.golden.feature
import platform.test.motion.view.DrawableFeatureCaptures
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters
import platform.test.screenshot.GoldenPathManager
import platform.test.screenshot.PathConfig
import platform.test.screenshot.PathElementNoContext

@SmallTest
@MotionTest
@RunWith(ParameterizedAndroidJunit4::class)
class TransitionAnimatorTest(
    private val fadeWindowBackgroundLayer: Boolean,
    private val drawHole: Boolean,
    private val isLaunching: Boolean,
    private val useSpring: Boolean,
    private val useDynamicPivot: Boolean,
    private val useWobblyLanding: Boolean,
) : SysuiTestCase() {
    companion object {
        private const val GOLDENS_PATH = "frameworks/base/packages/SystemUI/tests/goldens"

        @get:Parameters(
            name =
                "fadeBackground={0}, drawHole={1}, isLaunching={2}, useSpring={3}, " +
                    "useDynamicPivot={4}, useWobblyLanding={5}"
        )
        @JvmStatic
        val parameterValues = buildList {
            booleanArrayOf(true, false).forEach { fadeBackground ->
                booleanArrayOf(true, false).forEach { drawHole ->
                    booleanArrayOf(true, false).forEach { isLaunching ->
                        booleanArrayOf(true, false).forEach { useSpring ->
                            booleanArrayOf(true, false).forEach { useDynamicPivot ->
                                booleanArrayOf(true, false).forEach { useWobblyLanding ->
                                    add(
                                        arrayOf(
                                            fadeBackground,
                                            drawHole,
                                            isLaunching,
                                            useSpring,
                                            useDynamicPivot,
                                            useWobblyLanding,
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private val kosmos = testKosmos()
    private val pathManager =
        GoldenPathManager(
            context,
            GOLDENS_PATH,
            pathConfig = PathConfig(PathElementNoContext("base", isDir = true) { "animations" }),
        )

    private val transitionAnimator =
        TransitionAnimator(
            kosmos.fakeExecutor,
            ActivityTransitionAnimator.TIMINGS,
            ActivityTransitionAnimator.INTERPOLATORS,
            TransitionAnimator.SPRING_TIMINGS,
            TransitionAnimator.SPRING_INTERPOLATORS,
        )

    @get:Rule(order = 1) val activityRule = ActivityScenarioRule(EmptyTestActivity::class.java)
    @get:Rule(order = 2) val animatorTestRule = android.animation.AnimatorTestRule(this)
    @get:Rule(order = 3)
    val motionRule =
        MotionTestRule(
            AnimatorTestRuleToolkit(animatorTestRule, kosmos.testScope) { activityRule.scenario },
            pathManager,
        )

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_SPRING_WOBBLE)
    fun backgroundAnimationTimeSeries() {
        assumeTrue(
            "Skipping redundant parameter combination",
            (!useSpring && !useDynamicPivot && !useWobblyLanding) ||
                (useSpring && !useDynamicPivot && !useWobblyLanding) ||
                (useSpring && useDynamicPivot),
        )

        val goldenName = buildString {
            append("backgroundAnimationTimeSeries")
            append(
                if (fadeWindowBackgroundLayer) {
                    "_withFade"
                } else {
                    "_withoutFade"
                }
            )
            append(
                if (drawHole) {
                    "_withHole"
                } else {
                    "_withoutHole"
                }
            )
            append(
                if (isLaunching) {
                    "_whenLaunching"
                } else {
                    "_whenReturning"
                }
            )
            append(
                if (useSpring) {
                    "_withSpring"
                } else {
                    "_withAnimator"
                }
            )
            append(
                if (!useSpring) {
                    ""
                } else if (useDynamicPivot) {
                    "_withDynamicPivot"
                } else {
                    "_withDefaultPivot"
                }
            )
            append(
                if (!useSpring || !useDynamicPivot) {
                    ""
                } else if (useWobblyLanding) {
                    "_withWobblyLanding"
                } else {
                    "_withDefaultLanding"
                }
            )
        }

        val transitionContainer = createScene()
        val backgroundLayer = createBackgroundLayer()
        val animation = createAnimation(transitionContainer, backgroundLayer)

        val recordedMotion = record(backgroundLayer, animation)

        motionRule.assertThat(recordedMotion).timeSeriesMatchesGolden(goldenName)
    }

    private fun createScene(): ViewGroup {
        lateinit var transitionContainer: ViewGroup
        activityRule.scenario.onActivity { activity ->
            transitionContainer = FrameLayout(activity)
            activity.setContentView(transitionContainer)
        }
        waitForIdleSync()
        return transitionContainer
    }

    private fun createBackgroundLayer() =
        GradientDrawable().apply {
            setColor(Color.BLACK)
            alpha = 0
        }

    private fun createAnimation(
        transitionContainer: ViewGroup,
        backgroundLayer: GradientDrawable,
    ): TransitionAnimator.Animation {
        val controller = TestController(transitionContainer, isLaunching)

        val containerLocation = IntArray(2)
        transitionContainer.getLocationOnScreen(containerLocation)
        val endState =
            TransitionAnimator.State(
                left = containerLocation[0],
                top = containerLocation[1],
                right = containerLocation[0] + 320,
                bottom = containerLocation[1] + 690,
                topCornerRadius = 0f,
                bottomCornerRadius = 0f,
            )

        val startVelocity =
            if (useSpring) {
                PointF(2500f, 30000f)
            } else {
                null
            }

        return transitionAnimator
            .createAnimation(
                controller,
                controller.createAnimatorState(),
                { endState },
                backgroundLayer,
                { fadeWindowBackgroundLayer },
                drawHole,
                startVelocity = startVelocity,
                useDynamicPivot = useDynamicPivot,
                useWobblyLanding = useWobblyLanding,
            )
            .apply { runOnMainThreadAndWaitForIdleSync { start() } }
    }

    private fun record(
        backgroundLayer: GradientDrawable,
        animation: TransitionAnimator.Animation,
    ): RecordedMotion {
        val motionControl: MotionControl
        val sampleIntervalMs: Long
        if (useSpring) {
            assertTrue { animation is TransitionAnimator.MultiSpringAnimation }
            motionControl = MotionControl {
                awaitCondition { (animation as TransitionAnimator.MultiSpringAnimation).isDone }
            }
            sampleIntervalMs = 16L
        } else {
            assertTrue { animation is TransitionAnimator.InterpolatedAnimation }
            motionControl = MotionControl { awaitFrames(count = 25) }
            sampleIntervalMs = 20L
        }

        return motionRule.recordMotion(
            AnimatorRuleRecordingSpec(backgroundLayer, motionControl, sampleIntervalMs) {
                feature("bounds", DrawableFeatureCaptures.bounds)
                feature("corner_radii", DrawableFeatureCaptures.cornerRadii)
                feature("alpha", DrawableFeatureCaptures.alpha)
            }
        )
    }
}

/**
 * A simple implementation of [TransitionAnimator.Controller] which throws if it is called outside
 * of the main thread.
 */
private class TestController(
    override var transitionContainer: ViewGroup,
    override val isLaunching: Boolean,
) : TransitionAnimator.Controller {
    override fun createAnimatorState(): TransitionAnimator.State {
        val containerLocation = IntArray(2)
        transitionContainer.getLocationOnScreen(containerLocation)
        return TransitionAnimator.State(
            left = containerLocation[0] + 100,
            top = containerLocation[1] + 300,
            right = containerLocation[0] + 200,
            bottom = containerLocation[1] + 400,
            topCornerRadius = 10f,
            bottomCornerRadius = 20f,
        )
    }
}
