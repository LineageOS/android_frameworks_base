/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.compose.animation.scene

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.util.Log
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.overscroll
import androidx.compose.material3.Button
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTrackpadInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.RecordingOverscrollEffect.Companion.SemanticsKey
import com.android.compose.animation.scene.RecordingOverscrollEffect.PerformFlingInvocation
import com.android.compose.animation.scene.RecordingOverscrollEffectSubject.Companion.assertThat
import com.android.compose.animation.scene.TestOverlays.OverlayA
import com.android.compose.animation.scene.TestOverlays.OverlayB
import com.android.compose.animation.scene.TestScenes.SceneA
import com.android.compose.animation.scene.TestScenes.SceneB
import com.android.compose.animation.scene.TestScenes.SceneC
import com.android.compose.animation.scene.TestScenes.SceneD
import com.android.compose.animation.scene.content.state.TransitionState.Transition.ChangeScene
import com.android.compose.animation.scene.inContent as inSemanticContent
import com.android.compose.animation.scene.subjects.assertThat
import com.android.compose.gesture.effect.ContentOverscrollEffect
import com.android.compose.gesture.effect.ContentOverscrollEffectOptions
import com.android.compose.gesture.effect.ContentOverscrollFactory
import com.android.compose.gesture.effect.OffsetOverscrollEffect
import com.android.compose.modifiers.thenIf
import com.android.systemui.Flags.FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT
import com.google.common.truth.FailureMetadata
import com.google.common.truth.FloatSubject
import com.google.common.truth.Subject
import com.google.common.truth.Truth.assertAbout
import com.google.common.truth.Truth.assertThat
import com.google.errorprone.annotations.CheckReturnValue
import kotlinx.coroutines.CoroutineScope
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.compose.createComposeRule
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@RunWith(ParameterizedAndroidJunit4::class)
class SwipeToSceneTest(val useOverscroll: Boolean) {

    companion object {
        private val LayoutWidth = 200.dp
        private val LayoutHeight = 400.dp

        /** The middle of the layout, in pixels. */
        private val Density.middle: Offset
            get() = Offset((LayoutWidth / 2).toPx(), (LayoutHeight / 2).toPx())

        /** The middle-top of the layout, in pixels. */
        private val Density.middleTop: Offset
            get() = Offset((LayoutWidth / 2).toPx(), 0f)

        /** The middle-left of the layout, in pixels. */
        private val Density.middleLeft: Offset
            get() = Offset(0f, (LayoutHeight / 2).toPx())

        @JvmStatic
        @Parameters(name = "overscroll={0}")
        fun getParams(): List<Boolean> = listOf(true, false)
    }

    @get:Rule val rule = createComposeRule()

    @get:Rule val setFlagsRule = SetFlagsRule()

    private fun layoutState(
        initialScene: SceneKey = SceneA,
        transitions: SceneTransitions = EmptyTestTransitions,
    ): MutableSceneTransitionLayoutState {
        return rule.runOnUiThread {
            MutableSceneTransitionLayoutStateForTests(initialScene, transitions)
        }
    }

    val mutableUserActionsSceneA =
        mutableStateMapOf(Swipe.Left to SceneB, Swipe.Down to SceneC, Swipe.Up to SceneB)

    /** The content under test. */
    @Composable
    private fun TestContent(
        layoutState: SceneTransitionLayoutState,
        swipesEnabled: () -> Boolean = { true },
    ) {
        SceneTransitionLayoutForTesting(
            state = layoutState,
            modifier = Modifier.size(LayoutWidth, LayoutHeight).testTag(TestElements.Foo.debugName),
        ) {
            scene(
                key = SceneA,
                userActions = if (swipesEnabled()) mutableUserActionsSceneA else emptyMap(),
            ) {
                Box(
                    Modifier.fillMaxSize().thenIf(useOverscroll) {
                        Modifier.overscroll(verticalOverscrollEffect)
                    }
                )
            }
            scene(
                key = SceneB,
                userActions = if (swipesEnabled()) mapOf(Swipe.Right to SceneA) else emptyMap(),
            ) {
                Box(
                    Modifier.fillMaxSize().thenIf(useOverscroll) {
                        Modifier.overscroll(verticalOverscrollEffect)
                    }
                )
            }
            scene(
                key = SceneC,
                userActions =
                    if (swipesEnabled())
                        mapOf(
                            Swipe.Down to SceneA,
                            Swipe.Down(pointerCount = 2) to SceneB,
                            Swipe.Down(pointerType = PointerType.Mouse) to SceneD,
                            Swipe.Down(fromSource = Edge.Top) to SceneB,
                            Swipe.Right(fromSource = Edge.Left) to SceneB,
                        )
                    else emptyMap(),
            ) {
                Box(
                    Modifier.fillMaxSize().thenIf(useOverscroll) {
                        Modifier.overscroll(verticalOverscrollEffect)
                    }
                )
            }
            scene(
                key = SceneD,
                userActions = if (swipesEnabled()) mapOf(Swipe.Up to SceneC) else emptyMap(),
            ) {
                Box(
                    Modifier.fillMaxSize().thenIf(useOverscroll) {
                        Modifier.overscroll(verticalOverscrollEffect)
                    }
                )
            }
        }
    }

    @Test
    fun testDragWithPositionalThreshold() = runSwipeTest {
        // The draggable touch slop, i.e. the min px distance a touch pointer must move before it is
        // detected as a drag event.
        var touchSlop = 0f

        val layoutState = layoutState()
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Drag left (i.e. from right to left) by 55dp. We pick 55dp here because 56dp is the
        // positional threshold from which we commit the gesture.
        onRoot().performTouchInput {
            down(middle)

            // We use a high delay so that the velocity of the gesture is slow (otherwise it would
            // commit the gesture, even if we are below the positional threshold).
            moveBy(Offset(-55.dp.toPx() - touchSlop, 0f), delayMillis = 1_000)
        }

        // We should be at a progress = 55dp / LayoutWidth given that we use the layout size in
        // the gesture axis as swipe distance.
        var transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneB)
        assertThat(transition).hasCurrentScene(SceneA)
        assertThat(transition).hasProgress(55.dp / LayoutWidth)
        assertThat(transition).isInitiatedByUserInput()

        // Release the finger. We should now be animating back to A (currentScene = SceneA) given
        // that 55dp < positional threshold.
        onRoot().performTouchInput { up() }
        transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneB)
        assertThat(transition).hasCurrentScene(SceneA)
        assertThat(transition).hasProgress(55.dp / LayoutWidth)
        assertThat(transition).isInitiatedByUserInput()

        // Wait for the animation to finish. We should now be in scene A.
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Now we do the same but vertically and with a drag distance of 56dp, which is >=
        // positional threshold.
        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, 56.dp.toPx() + touchSlop), delayMillis = 1_000)
        }

        // Drag is in progress, so currentScene = SceneA and progress = 56dp / LayoutHeight
        transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneC)
        assertThat(transition).hasCurrentScene(SceneA)
        assertThat(transition).hasProgress(56.dp / LayoutHeight)
        assertThat(transition).isInitiatedByUserInput()

        // Release the finger. We should now be animating to C (currentScene = SceneC) given
        // that 56dp >= positional threshold.
        onRoot().performTouchInput { up() }
        transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneC)
        assertThat(transition).hasCurrentScene(SceneC)
        assertThat(transition).hasProgress(56.dp / LayoutHeight)
        assertThat(transition).isInitiatedByUserInput()

        // Wait for the animation to finish. We should now be in scene C.
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)
    }

    @Test
    fun testSwipeWithVelocityThreshold() = runSwipeTest {
        // The draggable touch slop, i.e. the min px distance a touch pointer must move before it is
        // detected as a drag event.
        var touchSlop = 0f
        val layoutState = layoutState()
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Swipe left (i.e. from right to left) using a velocity of 124 dp/s. We pick 124 dp/s here
        // because 125 dp/s is the velocity threshold from which we commit the gesture. We also use
        // a swipe distance < 56dp, the positional threshold, to make sure that we don't commit
        // the gesture because of a large enough swipe distance.
        onRoot().performTouchInput {
            swipeWithVelocity(
                start = middle,
                end = middle - Offset(55.dp.toPx() + touchSlop, 0f),
                endVelocity = 124.dp.toPx(),
            )
        }

        // We should be animating back to A (currentScene = SceneA) given that 124 dp/s < velocity
        // threshold.
        var transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneB)
        assertThat(transition).hasCurrentScene(SceneA)
        assertThat(transition).hasProgress(55.dp / LayoutWidth)

        // Wait for the animation to finish. We should now be in scene A.
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Now we do the same but vertically and with a swipe velocity of 126dp, which is >
        // velocity threshold. Note that in theory we could have used 125 dp (= velocity threshold)
        // but it doesn't work reliably with how swipeWithVelocity() computes move events to get to
        // the target velocity, probably because of float rounding errors.
        onRoot().performTouchInput {
            swipeWithVelocity(
                start = middle,
                end = middle + Offset(0f, 55.dp.toPx() + touchSlop),
                endVelocity = 126.dp.toPx(),
            )
        }

        // We should be animating to C (currentScene = SceneC).
        transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneC)
        assertThat(transition).hasCurrentScene(SceneC)
        assertThat(transition).hasProgress(55.dp / LayoutHeight)

        // Wait for the animation to finish. We should now be in scene C.
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)
    }

    @Test
    fun multiPointerSwipe() = runSwipeTest {
        // Start at scene C.
        val layoutState = layoutState(SceneC)

        // The draggable touch slop, i.e. the min px distance a touch pointer must move before it is
        // detected as a drag event.
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)

        // Swipe down with two fingers.
        onRoot().performTouchInput {
            repeat(2) { i -> down(pointerId = i, middle) }
            repeat(2) { i ->
                moveBy(pointerId = i, Offset(0f, touchSlop + 10.dp.toPx()), delayMillis = 1_000)
            }
        }

        // We are transitioning to B because we used 2 fingers.
        val transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneC)
        assertThat(transition).hasToScene(SceneB)

        // Release the fingers and wait for the animation to end. We are back to C because we only
        // swiped 10dp.
        onRoot().performTouchInput { repeat(2) { i -> up(pointerId = i) } }
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)
    }

    @Test
    fun defaultEdgeSwipe() = runSwipeTest {
        // Start at scene C.
        val layoutState = layoutState(SceneC)

        // The draggable touch slop, i.e. the min px distance a touch pointer must move before it is
        // detected as a drag event.
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)

        // Swipe down from the top edge.
        onRoot().performTouchInput {
            down(middleTop)
            moveBy(Offset(0f, touchSlop + 10.dp.toPx()), delayMillis = 1_000)
        }

        // We are transitioning to B (and not A) because we started from the top edge.
        var transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneC)
        assertThat(transition).hasToScene(SceneB)

        // Release the fingers and wait for the animation to end. We are back to C because we only
        // swiped 10dp.
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)

        // Swipe right from the left edge.
        onRoot().performTouchInput {
            down(middleLeft)
            moveBy(Offset(touchSlop + 10.dp.toPx(), 0f), delayMillis = 1_000)
        }

        // We are transitioning to B (and not A) because we started from the left edge.
        transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneC)
        assertThat(transition).hasToScene(SceneB)

        // Release the fingers and wait for the animation to end. We are back to C because we only
        // swiped 10dp.
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)
    }

    @Test
    fun swipeDistance() = runSwipeTestAndFinishGesture {
        // The draggable touch slop, i.e. the min px distance a touch pointer must move before it is
        // detected as a drag event.
        var touchSlop = 0f

        val verticalSwipeDistance = 50.dp
        val layoutState =
            layoutState(
                transitions =
                    transitions {
                        from(SceneA, to = SceneB) {
                            distance = FixedDistance(verticalSwipeDistance)
                        }
                    }
            )
        assertThat(verticalSwipeDistance).isNotEqualTo(LayoutHeight)

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop

            SceneTransitionLayout(
                state = layoutState,
                modifier = Modifier.size(LayoutWidth, LayoutHeight),
            ) {
                scene(SceneA, userActions = mapOf(Swipe.Down to SceneB)) {
                    Spacer(Modifier.fillMaxSize())
                }
                scene(SceneB) { Spacer(Modifier.fillMaxSize()) }
            }
        }

        assertThat(layoutState.currentTransition).isNull()

        // Swipe by half of verticalSwipeDistance.
        onRoot().performTouchInput {
            down(middleTop)
            moveBy(Offset(0f, touchSlop + (verticalSwipeDistance / 2).toPx()), delayMillis = 1_000)
        }

        // We should be at 50%
        val transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).isNotNull()
        assertThat(transition).hasProgress(0.5f)
    }

    @Test
    fun swipeByTouchSlop() = runSwipeTestAndFinishGesture {
        val layoutState = layoutState()
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        // Swipe down by exactly touchSlop, so that the drag overSlop is 0f.
        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop), delayMillis = 1_000)
        }

        // We should still correctly compute that we are swiping down to scene C.
        var transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasToScene(SceneC)

        // Release the finger, animating back to scene A.
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Swipe up by exactly touchSlop, so that the drag overSlop is 0f.
        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, -touchSlop), delayMillis = 1_000)
        }

        // We should still correctly compute that we are swiping up to scene B.
        transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasToScene(SceneB)

        // Release the finger, animating back to scene A.
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Swipe left by exactly touchSlop, so that the drag overSlop is 0f.
        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(-touchSlop, 0f), delayMillis = 1_000)
        }

        // We should still correctly compute that we are swiping down to scene B.
        transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasToScene(SceneB)
    }

    @Test
    fun swipeEnabledLater() = runSwipeTestAndFinishGesture {
        val layoutState = layoutState()
        var swipesEnabled by mutableStateOf(false)
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState, swipesEnabled = { swipesEnabled })
        }

        // Drag down from the middle. This should not do anything, because swipes are disabled.
        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop), delayMillis = 1_000)
        }
        assertThat(layoutState.currentTransition).isNull()

        // Release finger.
        onRoot().performTouchInput { up() }

        // Enable swipes.
        swipesEnabled = true
        waitForIdle()

        // Drag down from the middle. Now it should start a transition.
        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop), delayMillis = 1_000)
        }
        assertThat(layoutState.currentTransition).isNotNull()
    }

    @Test
    fun mousePointerSwipe() = runSwipeTest {
        // Start at scene C.
        val layoutState = layoutState(SceneC)

        // The draggable touch slop, i.e. the min px distance a touch pointer must move before it is
        // detected as a drag event.
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)

        onRoot().performMouseInput {
            enter(middle)
            press()
            moveBy(Offset(0f, touchSlop + 10.dp.toPx()), 1_000)
        }

        // We are transitioning to D because we are moving the mouse while the primary button is
        // pressed.
        val transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneC)
        assertThat(transition).hasToScene(SceneD)

        onRoot().performMouseInput {
            release()
            exit(middle)
        }
        // Release the mouse primary button and wait for the animation to end. We are back to C
        // because we only swiped 10dp.
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_NESTEDDRAGGABLE_TOUCHPAD_PAN_DRAGS)
    fun touchpadPan_flagEnabled() = runSwipeTest {
        val layoutState = layoutState()
        setContent { TestContent(layoutState) }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Pan down by 56dp (>= DrggableHandler's positional threshold).
        onRoot().performTrackpadInput {
            panStart()
            panMoveBy(Offset(0f, 56.dp.toPx()))
        }

        // Drag is in progress
        var transition = assertThat(layoutState.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneC)
        assertThat(transition).hasProgress(56.dp / LayoutHeight)

        onRoot().performTrackpadInput { panEnd() }

        // Wait for the animation to finish. We should now be in scene C because the drag was
        // >=56dp.
        waitForIdle()
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneC)
    }

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_NESTEDDRAGGABLE_TOUCHPAD_PAN_DRAGS)
    fun touchpadPan_flagDisabled() = runSwipeTest {
        val layoutState = layoutState()
        setContent { TestContent(layoutState) }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        // Pan down.
        onRoot().performTrackpadInput {
            panStart()
            panMoveBy(Offset(0f, 56.dp.toPx()))
        }

        // Should NOT start transition
        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)

        onRoot().performTrackpadInput { panEnd() }

        assertThat(layoutState.transitionState).isIdle()
        assertThat(layoutState.transitionState).hasCurrentScene(SceneA)
    }

    @Test
    fun mouseWheel_pointerInputApi_ignoredByStl() = runSwipeTest {
        val layoutState = layoutState()
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performMouseInput {
            enter(middle)
            scroll(touchSlop, ScrollWheel.Vertical)
        }

        // Mouse wheel scroll are ignored
        assertThat(layoutState.currentTransition).isNull()
    }

    @Test
    fun mouseWheel_scrollableCannotScroll_ignoredByStl() = runSwipeTest {
        val layoutState = layoutState()
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayout(layoutState, Modifier.size(LayoutWidth, LayoutHeight)) {
                scene(SceneA, userActions = mapOf(Swipe.Up to SceneB, Swipe.Down to SceneB)) {
                    Box(
                        Modifier.fillMaxSize()
                            // A scrollable that does not consume the scroll gesture
                            .scrollable(rememberScrollableState { 0f }, Orientation.Vertical)
                    )
                }
                scene(SceneB) { Box(Modifier.fillMaxSize()) }
            }
        }

        onRoot().performMouseInput {
            enter(middle)
            scroll(touchSlop, ScrollWheel.Vertical)
        }

        // Mouse wheel scroll are ignored
        assertThat(layoutState.currentTransition).isNull()
    }

    @Test
    fun mouseWheel_scrollableConsume_ignoredByStl() = runSwipeTest {
        val layoutState = layoutState()
        var touchSlop = 0f
        var lastScroll = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayout(layoutState, Modifier.size(LayoutWidth, LayoutHeight)) {
                scene(SceneA, userActions = mapOf(Swipe.Down to SceneB)) {
                    Box(
                        Modifier.fillMaxSize()
                            // A scrollable that consumes the scroll gesture
                            .scrollable(
                                rememberScrollableState {
                                    lastScroll = it
                                    it
                                },
                                Orientation.Vertical,
                            )
                    )
                }
                scene(SceneB) { Box(Modifier.fillMaxSize()) }
            }
        }

        onRoot().performMouseInput {
            enter(middle)
            scroll(touchSlop * 10, ScrollWheel.Vertical)
        }

        // Mouse wheel scroll are ignored
        assertThat(layoutState.currentTransition).isNull()

        // Mouse wheel scroll can still be consumed by the scrollable
        assertThat(lastScroll).isNotEqualTo(0f)
        assertThat(touchSlop).isNotEqualTo(0f)
    }

    @Test
    fun transitionKey() = runSwipeTestAndFinishGesture {
        val transitionkey = TransitionKey(debugName = "foo")
        val state =
            layoutState(
                SceneA,
                transitions {
                    from(SceneA, to = SceneB) { fade(TestElements.Foo) }
                    from(SceneA, to = SceneB, key = transitionkey) {
                        fade(TestElements.Foo)
                        fade(TestElements.Bar)
                    }
                },
            )

        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayout(state, Modifier.size(LayoutWidth, LayoutHeight)) {
                scene(
                    SceneA,
                    userActions =
                        mapOf(
                            Swipe.Down to SceneB,
                            Swipe.Up to UserActionResult(SceneB, transitionKey = transitionkey),
                        ),
                ) {
                    Box(Modifier.fillMaxSize())
                }
                scene(SceneB) { Box(Modifier.fillMaxSize()) }
            }
        }

        // Move the pointer up to swipe to scene B using the new transition.
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop - 1.dp.toPx()), delayMillis = 1_000)
        }
        assertThat(state.isTransitioning(from = SceneA, to = SceneB)).isTrue()
        assertThat(state.currentTransition?.transformationSpec?.transformationMatchers).hasSize(2)
    }

    @Test
    fun dynamicSwipeDistance() = runSwipeTestAndFinishGesture {
        val swipeDistance =
            object : UserActionDistance {
                override fun UserActionDistanceScope.absoluteDistance(
                    fromContent: ContentKey,
                    toContent: ContentKey,
                    orientation: Orientation,
                ): Float {
                    // Foo is going to have a vertical offset of 50dp. Let's make the swipe distance
                    // the difference between the bottom of the scene and the bottom of the element,
                    // so that we use the offset and size of the element as well as the size of the
                    // scene.
                    val fooSize = TestElements.Foo.targetSize(SceneB) ?: return 0f
                    val fooOffset = TestElements.Foo.targetOffset(SceneB) ?: return 0f
                    val sceneSize = SceneB.targetSize() ?: return 0f
                    return sceneSize.height - fooOffset.y - fooSize.height
                }
            }

        val state =
            layoutState(
                SceneA,
                transitions { from(SceneA, to = SceneB) { distance = swipeDistance } },
            )

        val layoutSize = 200.dp
        val fooYOffset = 50.dp
        val fooSize = 25.dp

        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop

            SceneTransitionLayout(state, Modifier.size(layoutSize)) {
                scene(SceneA, userActions = mapOf(Swipe.Up to SceneB)) {
                    Box(Modifier.fillMaxSize())
                }
                scene(SceneB) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.offset(y = fooYOffset).element(TestElements.Foo).size(fooSize))
                    }
                }
            }
        }

        // Swipe up by half the expected distance to get to 50% progress.
        val expectedDistance = layoutSize - fooYOffset - fooSize
        onRoot().performTouchInput {
            val middle = (layoutSize / 2).toPx()
            down(Offset(middle, middle))
            moveBy(Offset(0f, -touchSlop - (expectedDistance / 2f).toPx()), delayMillis = 1_000)
        }

        waitForIdle()
        val transition = assertThat(state.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneB)
        assertThat(transition).hasProgress(0.5f, tolerance = 0.01f)
    }

    @Test
    fun startEnd_ltrLayout() = runSwipeTestAndFinishGesture {
        val state = runOnUiThread {
            MutableSceneTransitionLayoutStateForTests(
                initialScene = SceneA,
                transitions =
                    transitions {
                        from(SceneA, to = SceneB) {
                            // We go to B by swiping to the start (left in LTR), so we make
                            // scene B appear from the end (right) edge.
                            translate(SceneB.rootElementKey, Edge.End)
                        }

                        from(SceneA, to = SceneC) {
                            // We go to C by swiping to the end (right in LTR), so we make
                            // scene C appear from the start (left) edge.
                            translate(SceneC.rootElementKey, Edge.Start)
                        }
                    },
            )
        }

        val layoutSize = 200.dp
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayoutForTesting(state, Modifier.size(layoutSize)) {
                scene(SceneA, userActions = mapOf(Swipe.Start to SceneB, Swipe.End to SceneC)) {
                    Box(Modifier.fillMaxSize())
                }
                scene(SceneB) { Box(Modifier.element(SceneB.rootElementKey).fillMaxSize()) }
                scene(SceneC) { Box(Modifier.element(SceneC.rootElementKey).fillMaxSize()) }
            }
        }

        // Swipe to the left (start).
        onRoot().performTouchInput {
            val middle = (layoutSize / 2).toPx()
            down(Offset(middle, middle))
            moveBy(Offset(-touchSlop, 0f), delayMillis = 1_000)
        }

        // Scene B should come from the right (end) edge.
        var transition = assertThat(state.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneB)
        rule
            .onNode(isElement(SceneB.rootElementKey))
            .assertPositionInRootIsEqualTo(layoutSize, 0.dp)

        // Release to go back to A.
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneA)

        // Swipe to the right (end).
        onRoot().performTouchInput {
            val middle = (layoutSize / 2).toPx()
            down(Offset(middle, middle))
            moveBy(Offset(touchSlop, 0f), delayMillis = 1_000)
        }

        // Scene C should come from the left (start) edge.
        transition = assertThat(state.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneC)
        rule
            .onNode(isElement(SceneC.rootElementKey))
            .assertPositionInRootIsEqualTo(-layoutSize, 0.dp)
    }

    @Test
    fun startEnd_rtlLayout() = runSwipeTestAndFinishGesture {
        val state = runOnUiThread {
            MutableSceneTransitionLayoutStateForTests(
                initialScene = SceneA,
                transitions =
                    transitions {
                        from(SceneA, to = SceneB) {
                            // We go to B by swiping to the start (right in RTL), so we make
                            // scene B appear from the end (left) edge.
                            translate(SceneB.rootElementKey, Edge.End)
                        }

                        from(SceneA, to = SceneC) {
                            // We go to C by swiping to the end (left in RTL), so we make
                            // scene C appear from the start (right) edge.
                            translate(SceneC.rootElementKey, Edge.Start)
                        }
                    },
            )
        }

        val layoutSize = 200.dp
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                SceneTransitionLayoutForTesting(state, Modifier.size(layoutSize)) {
                    scene(SceneA, userActions = mapOf(Swipe.Start to SceneB, Swipe.End to SceneC)) {
                        Box(Modifier.fillMaxSize())
                    }
                    scene(SceneB) { Box(Modifier.element(SceneB.rootElementKey).fillMaxSize()) }
                    scene(SceneC) { Box(Modifier.element(SceneC.rootElementKey).fillMaxSize()) }
                }
            }
        }

        // Swipe to the left (end).
        onRoot().performTouchInput {
            val middle = (layoutSize / 2).toPx()
            down(Offset(middle, middle))
            moveBy(Offset(-touchSlop, 0f), delayMillis = 1_000)
        }

        // Scene C should come from the right (start) edge.
        var transition = assertThat(state.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneC)
        rule
            .onNode(isElement(SceneC.rootElementKey))
            .assertPositionInRootIsEqualTo(layoutSize, 0.dp)

        // Release to go back to A.
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneA)

        // Swipe to the right (start).
        onRoot().performTouchInput {
            val middle = (layoutSize / 2).toPx()
            down(Offset(middle, middle))
            moveBy(Offset(touchSlop, 0f), delayMillis = 1_000)
        }

        // Scene C should come from the left (end) edge.
        transition = assertThat(state.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneB)
        rule
            .onNode(isElement(SceneB.rootElementKey))
            .assertPositionInRootIsEqualTo(-layoutSize, 0.dp)
    }

    @Test
    fun sceneWithoutSwipesDoesNotConsumeGestures() = runSwipeTest {
        val buttonTag = "button"

        setContent {
            Box {
                var count by remember { mutableStateOf(0) }
                Button(onClick = { count++ }, Modifier.testTag(buttonTag).align(Alignment.Center)) {
                    Text("Count: $count")
                }

                SceneTransitionLayout(
                    remember { MutableSceneTransitionLayoutStateForTests(SceneA) }
                ) {
                    scene(SceneA) { Box(Modifier.fillMaxSize()) }
                }
            }
        }

        onNodeWithTag(buttonTag).assertTextEquals("Count: 0")

        // Click on the root at its center, where the button is located. Clicks should go through
        // the STL and reach the button given that there is no swipes for the current scene.
        repeat(3) { onRoot().performClick() }
        onNodeWithTag(buttonTag).assertTextEquals("Count: 3")
    }

    @Test
    fun swipeToSceneSupportsUpdates() = runSwipeTest {
        val state = runOnUiThread { MutableSceneTransitionLayoutStateForTests(SceneA) }

        setContent {
            SceneTransitionLayout(state) {
                // SceneA only has vertical actions, so only one vertical Modifier.swipeToScene()
                // is composed.
                scene(SceneA, mapOf(Swipe.Up to SceneB)) { Box(Modifier.fillMaxSize()) }

                // SceneB only has horizontal actions, so only one vertical Modifier.swipeToScene()
                // is composed, which will be force update it with a new draggableHandler.
                scene(SceneB, mapOf(Swipe.Right to SceneC)) { Box(Modifier.fillMaxSize()) }
                scene(SceneC) { Box(Modifier.fillMaxSize()) }
            }
        }

        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneA)

        // Swipe up to scene B.
        onRoot().performTouchInput { swipeUp() }
        waitForIdle()
        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneB)

        // Swipe right to scene C.
        onRoot().performTouchInput { swipeRight() }
        waitForIdle()
        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneC)
    }

    @Test
    fun swipeToSceneNodeIsKeptWhenDisabled() = runSwipeTestAndFinishGesture {
        var hasHorizontalActions by mutableStateOf(false)
        val state = runOnUiThread { MutableSceneTransitionLayoutStateForTests(SceneA) }
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayout(state) {
                scene(
                    SceneA,
                    userActions =
                        buildList {
                                add(Swipe.Down to SceneB)

                                if (hasHorizontalActions) {
                                    add(Swipe.Left to SceneC)
                                }
                            }
                            .toMap(),
                ) {
                    Box(Modifier.fillMaxSize())
                }
                scene(SceneB) { Box(Modifier.fillMaxSize()) }
            }
        }

        // Swipe down to start a transition to B.
        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop))
        }

        assertThat(state.transitionState).isSceneTransition()

        // Add new horizontal user actions. This should not stop the current transition, even if a
        // new horizontal Modifier.swipeToScene() handler is introduced where the vertical one was.
        hasHorizontalActions = true
        waitForIdle()
        assertThat(state.transitionState).isSceneTransition()
    }

    @Test
    fun nestedScroll_useFromSourceInfo() = runSwipeTestAndFinishGesture {
        val state = runOnUiThread { MutableSceneTransitionLayoutStateForTests(SceneA) }
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayout(state) {
                scene(
                    SceneA,
                    userActions =
                        mapOf(Swipe.Down to SceneB, Swipe.Down(fromSource = Edge.Top) to SceneC),
                ) {
                    // Use a fullscreen nested scrollable to use the nested scroll connection.
                    Box(
                        Modifier.fillMaxSize()
                            .scrollable(rememberScrollableState { 0f }, Orientation.Vertical)
                    )
                }
                scene(SceneB) { Box(Modifier.fillMaxSize()) }
                scene(SceneC) { Box(Modifier.fillMaxSize()) }
            }
        }

        // Swiping down from the middle of the screen leads to B.
        onRoot().performTouchInput {
            down(center)
            // crossing the touch slop must be a couple frames to keep the velocity below the
            // fling threshold
            moveBy(Offset(0f, touchSlop + 1f), delayMillis = 64)
        }

        var transition = assertThat(state.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneB)

        // Release finger and wait to settle back to A.
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneA)

        // Swiping down from the top of the screen leads to B.
        onRoot().performTouchInput {
            down(center.copy(y = 0f))
            moveBy(Offset(0f, touchSlop + 1f))
        }

        transition = assertThat(state.transitionState).isSceneTransition()
        assertThat(transition).hasFromScene(SceneA)
        assertThat(transition).hasToScene(SceneC)
    }

    @Test
    fun nestedScroll_ignoreMouseWheel() = runSwipeTest {
        val state = runOnUiThread { MutableSceneTransitionLayoutStateForTests(SceneA) }
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayout(state) {
                scene(SceneA, userActions = mapOf(Swipe.Down to SceneB)) {
                    // Use a fullscreen nested scrollable to use the nested scroll connection.
                    Box(
                        Modifier.fillMaxSize()
                            .scrollable(rememberScrollableState { 0f }, Orientation.Vertical)
                    )
                }
                scene(SceneB) { Box(Modifier.fillMaxSize()) }
            }
        }

        onRoot().performMouseInput { scroll(-touchSlop - 1f, scrollWheel = ScrollWheel.Vertical) }
        assertThat(state.transitionState).isIdle()
    }

    @Test
    fun nestedScroll_keepPriorityEvenIfWeCanNoLongerScrollOnThatDirection() =
        runSwipeTestAndFinishGesture {
            val state = runOnUiThread { MutableSceneTransitionLayoutStateForTests(SceneA) }
            var touchSlop = 0f
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                SceneTransitionLayout(state) {
                    scene(SceneA, userActions = mapOf(Swipe.Down to SceneB)) {
                        // Use a fullscreen nested scrollable to use the nested scroll connection.
                        Box(
                            Modifier.fillMaxSize()
                                .scrollable(rememberScrollableState { 0f }, Orientation.Vertical)
                        )
                    }
                    scene(SceneB) { Box(Modifier.fillMaxSize()) }
                }
            }

            fun TouchInjectionScope.height() = bottom
            fun TouchInjectionScope.halfHeight() = height() / 2f

            onRoot().performTouchInput {
                down(center.copy(y = 0f))
                moveBy(Offset(0f, touchSlop + halfHeight()))
            }
            val transition = assertThat(state.transitionState).isSceneTransition()
            assertThat(transition).hasProgress(0.5f, tolerance = 0.01f)

            // The progress should never go above 100%.
            onRoot().performTouchInput { moveBy(Offset(0f, height())) }
            assertThat(transition).hasProgress(1f, tolerance = 0.01f)

            // Because the overscroll effect of scene B is not attached, swiping in the opposite
            // direction will directly decrease the progress.
            onRoot().performTouchInput { moveBy(Offset(0f, -halfHeight())) }
            assertThat(transition).hasProgress(0.5f, tolerance = 0.01f)
        }

    @Test
    fun nestedScroll_replaceOverlay() = runSwipeTest {
        val state = runOnUiThread {
            MutableSceneTransitionLayoutStateForTests(SceneA, initialOverlays = setOf(OverlayA))
        }
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            SceneTransitionLayout(state) {
                scene(SceneA) { Box(Modifier.fillMaxSize()) }
                overlay(
                    OverlayA,
                    mapOf(Swipe.Down to UserActionResult.ReplaceByOverlay(OverlayB)),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .scrollable(rememberScrollableState { 0f }, Orientation.Vertical)
                    )
                }
                overlay(OverlayB) { Box(Modifier.fillMaxSize()) }
            }
        }

        // Swipe down 100% to replace A by B.
        onRoot().performTouchInput {
            down(center.copy(y = 0f))
            moveBy(Offset(0f, touchSlop + bottom))
        }

        val transition = assertThat(state.transitionState).isReplaceOverlayTransition()
        assertThat(transition).hasCurrentScene(SceneA)
        assertThat(transition).hasFromOverlay(OverlayA)
        assertThat(transition).hasToOverlay(OverlayB)
        assertThat(transition).hasCurrentOverlays(OverlayA)
        assertThat(transition).hasProgress(1f, tolerance = 0.01f)

        // Commit the gesture. The overlays are instantly swapped in the set of current overlays.
        onRoot().performTouchInput { up() }
        assertThat(transition).hasCurrentScene(SceneA)
        assertThat(transition).hasCurrentOverlays(OverlayB)

        waitForIdle()
        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneA)
        assertThat(state.transitionState).hasCurrentOverlays(OverlayB)
    }

    @Test
    fun invalidSwipeAction() = runSwipeTest {
        val state = runOnUiThread {
            MutableSceneTransitionLayoutStateForTests(initialScene = SceneA)
        }

        setContent {
            SceneTransitionLayout(state) {
                scene(
                    SceneA,
                    userActions = mapOf(Swipe.Up to UserActionResult.HideOverlay(OverlayA)),
                ) {
                    Box(Modifier.fillMaxSize())
                }
                overlay(OverlayA) { Box(Modifier.size(100.dp)) }
            }
        }

        // OverlayA is not shown.
        // Swipe up on SceneA. This should not trigger the HideOverlay action given that OverlayA is
        // already hidden.
        onRoot().performTouchInput { swipeUp() }

        // The state should remain unchanged.
        assertThat(state.transitionState).isIdle()
        assertThat(state.transitionState).hasCurrentScene(SceneA)
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_swipeUp_delegatesToSceneB() = runSwipeTestAndFinishGesture {
        assumeTrue(useOverscroll)

        var touchSlop = 0f
        val layoutState = layoutState()
        setContentWithRecordingOverscrollFactory {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, -touchSlop))
        }

        assertThat(layoutState.transitionState).isSceneTransition().also {
            assertThat(it).hasToScene(SceneB)
        }

        val overscrollB = recordingOverscrollEffectOfContent(SceneB)
        assertThat(overscrollB).rawDistance().isZero()

        onRoot().performTouchInput { moveBy(Offset(0f, -LayoutHeight.toPx())) }
        assertThat(overscrollB).rawDistance().isZero()

        onRoot().performTouchInput { moveBy(Offset(0f, -50f)) }
        assertThat(overscrollB).rawDistance().isEqualTo(-50f)

        // No overscroll must have been reported on scene A
        val overscrollA = recordingOverscrollEffectOfContent(SceneA)
        assertThat(overscrollA).hasNoScrollInvocations()
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_swipeDown_delegatesToSceneC() = runSwipeTestAndFinishGesture {
        assumeTrue(useOverscroll)

        var touchSlop = 0f
        val layoutState = layoutState()
        setContentWithRecordingOverscrollFactory {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop))
        }

        assertThat(layoutState.transitionState).isSceneTransition().also {
            assertThat(it).hasToScene(SceneC)
        }

        val overscrollC = recordingOverscrollEffectOfContent(SceneC)
        assertThat(overscrollC).rawDistance().isZero()

        onRoot().performTouchInput { moveBy(Offset(0f, LayoutHeight.toPx())) }
        assertThat(overscrollC).rawDistance().isZero()

        onRoot().performTouchInput { moveBy(Offset(0f, 50f)) }
        assertThat(overscrollC).rawDistance().isEqualTo(50f)

        // No overscroll must have been reported on scene A
        val overscrollA = recordingOverscrollEffectOfContent(SceneA)
        assertThat(overscrollA).hasNoScrollInvocations()
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_swipe_delegatesToSceneInDragDirection() = runSwipeTestAndFinishGesture {
        assumeTrue(useOverscroll)

        var touchSlop = 0f
        val layoutState = layoutState()
        setContentWithRecordingOverscrollFactory {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop))
        }

        assertThat(layoutState.transitionState).isSceneTransition().also {
            assertThat(it).hasToScene(SceneC)
        }

        val overscrollA = recordingOverscrollEffectOfContent(SceneA)
        val overscrollC = recordingOverscrollEffectOfContent(SceneC)

        onRoot().performTouchInput { moveBy(Offset(0f, 10f)) }
        assertThat(overscrollC).verticalScrollsContainExactly(10f)
        assertThat(overscrollC).rawDistance().isZero()
        assertThat(overscrollA).hasNoScrollInvocations()
        assertThat(overscrollA).rawDistance().isZero()

        onRoot().performTouchInput { moveBy(Offset(0f, -5f)) }
        assertThat(overscrollC).verticalScrollsContainExactly(10f)
        assertThat(overscrollC).rawDistance().isZero()
        assertThat(overscrollA).verticalScrollsContainExactly(-5f)
        assertThat(overscrollA).rawDistance().isZero()
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_swipe_whileInProgress_dispatchesToLast() = runSwipeTestAndFinishGesture {
        assumeTrue(useOverscroll)

        var touchSlop = 0f
        val layoutState = layoutState()
        setContentWithRecordingOverscrollFactory {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop))
        }

        assertThat(layoutState.transitionState).isSceneTransition().also {
            assertThat(it).hasToScene(SceneC)
        }

        val overscrollA = recordingOverscrollEffectOfContent(SceneA)
        val overscrollC = recordingOverscrollEffectOfContent(SceneC)

        onRoot().performTouchInput { moveBy(Offset(0f, LayoutHeight.toPx())) }

        overscrollC.scrollInvocations.clear()

        onRoot().performTouchInput { moveBy(Offset(0f, 10f)) }
        assertThat(overscrollC).verticalScrollsContainExactly(10f)
        assertThat(overscrollC).rawDistance().isEqualTo(10f)

        onRoot().performTouchInput { moveBy(Offset(0f, -5f)) }
        assertThat(overscrollC).verticalScrollsContainExactly(10f, -5f)
        assertThat(overscrollC).rawDistance().isEqualTo(5f)

        onRoot().performTouchInput { moveBy(Offset(0f, -6f)) }
        assertThat(overscrollC).verticalScrollsContainExactly(10f, -5f, -6f)
        assertThat(overscrollC).rawDistance().isZero()

        // Up to now, all invocations were dispatched to C
        overscrollC.scrollInvocations.clear()
        assertThat(overscrollA).hasNoScrollInvocations()
        assertThat(overscrollA).rawDistance().isZero()

        onRoot().performTouchInput { moveBy(Offset(0f, -6f)) }
        assertThat(overscrollA).verticalScrollsContainExactly(-6f)
        assertThat(overscrollA).rawDistance().isZero()

        assertThat(overscrollC).hasNoScrollInvocations()
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_applyToFlingCalledOnAllDelegates() = runSwipeTest {
        assumeTrue(useOverscroll)

        var touchSlop = 0f
        val layoutState = layoutState()
        setContentWithRecordingOverscrollFactory {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performTouchInput { down(middle) }
        onRoot().performTouchInput { moveBy(Offset(0f, touchSlop)) }
        assertThat(layoutState.transitionState).isSceneTransition().also {
            assertThat(it).hasToScene(SceneC)
        }

        onRoot().performTouchInput { moveBy(Offset(0f, 5f)) }
        onRoot().performTouchInput { moveBy(Offset(0f, -5f)) }

        val overscrollA =
            recordingOverscrollEffectOfContent(SceneA).also {
                assertThat(it).verticalScrollsContainExactly(-5f)
                assertThat(it).rawDistance().isZero()
            }

        val overscrollC =
            recordingOverscrollEffectOfContent(SceneC).also {
                assertThat(it).verticalScrollsContainExactly(5f)
                assertThat(it).rawDistance().isZero()
            }

        onRoot().performTouchInput { up() }
        waitForIdle()

        // Both overscroll must receive an applyToFling invocation at the end of the gesture
        assertThat(overscrollA.applyToFlingInvocations).isNotEmpty()
        assertThat(overscrollC.applyToFlingInvocations).isNotEmpty()
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_flingToOtherScene_targetSceneReceivesVelocity() = runSwipeTest {
        assumeTrue(useOverscroll)

        var touchSlop = 0f
        val layoutState = layoutState()
        setContentWithRecordingOverscrollFactory {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performTouchInput { down(middle) }
        onRoot().performTouchInput { moveBy(Offset(0f, touchSlop)) }
        assertThat(layoutState.transitionState).isSceneTransition().also {
            assertThat(it).hasToScene(SceneC)
        }

        val overscrollA = recordingOverscrollEffectOfContent(SceneA)
        val overscrollC = recordingOverscrollEffectOfContent(SceneC)

        val verticalGestureEndVelocity =
            endOngoingGestureWithVerticalSwipe(
                flingDistance = with(rule.density) { LayoutHeight.toPx() }
            )

        // Both overscrolls receive the full vertical gesture end velocity
        assertThat(overscrollA).hasSingleVerticalFlingInvocation(verticalGestureEndVelocity)
        assertThat(overscrollC).hasSingleVerticalFlingInvocation(verticalGestureEndVelocity)

        // A is not the target and must not receive any remaining velocity
        assertThat(overscrollA).hasSinglePerformFlingInvocationThat().consumedAllAvailableVelocity()

        // C is must receive all the velocity that is left from STL fling
        assertThat(overscrollC)
            .hasSinglePerformFlingInvocationThat()
            .hasSignificantRemainingVelocity(verticalGestureEndVelocity / 10)
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_beforePositionalUnderVelocityThreshold_sourceSceneReceivesVelocity() =
        runSwipeTest {
            assumeTrue(useOverscroll)

            var touchSlop = 0f
            val layoutState = layoutState()

            mutableUserActionsSceneA[Swipe.Down] =
                UserActionResult(SceneC, requiresFullDistanceSwipe = true)

            setContentWithRecordingOverscrollFactory {
                touchSlop = LocalViewConfiguration.current.touchSlop
                TestContent(layoutState)
            }

            onRoot().performTouchInput { down(middle) }
            onRoot().performTouchInput { moveBy(Offset(0f, touchSlop)) }
            assertThat(layoutState.transitionState).isSceneTransition().also {
                assertThat(it).hasToScene(SceneC)
            }

            val overscrollA = recordingOverscrollEffectOfContent(SceneA)
            val overscrollC = recordingOverscrollEffectOfContent(SceneC)

            // swipe half the screen but slowly, for the velocity threshold not to kick in
            val verticalGestureEndVelocity =
                endOngoingGestureWithVerticalSwipe(
                    flingDistance = with(rule.density) { LayoutHeight.toPx() } / 2,
                    flingFrames = 60,
                )

            // direction is downwards
            assertThat(verticalGestureEndVelocity).isGreaterThan(0)

            // Both overscrolls receive the full vertical gesture end velocity
            assertThat(overscrollA).hasSingleVerticalFlingInvocation(verticalGestureEndVelocity)
            assertThat(overscrollC).hasSingleVerticalFlingInvocation(verticalGestureEndVelocity)

            // due to requiresFullDistanceSwipe, the transition is aborted and the spring overshoot
            // velocity is passed to A
            assertThat(overscrollA)
                .hasSinglePerformFlingInvocationThat()
                .hasSignificantRemainingVelocity(-20f)

            // C does not receive any overshoot velocity
            assertThat(overscrollC)
                .hasSinglePerformFlingInvocationThat()
                .consumedAllAvailableVelocity()
        }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun flingDelegation_flingBackwardsDuringOverscroll_flingVelocityDoesNotAffectTargetContent() =
        runSwipeTest {
            assumeTrue(useOverscroll)
            var touchSlop = 0f
            val layoutState = layoutState()
            setContentWithRecordingOverscrollFactory {
                touchSlop = LocalViewConfiguration.current.touchSlop
                TestContent(layoutState)
            }

            onRoot().performTouchInput { down(middle) }
            onRoot().performTouchInput { moveBy(Offset(0f, touchSlop)) }
            assertThat(layoutState.transitionState).isSceneTransition().also {
                assertThat(it).hasToScene(SceneC)
            }

            // Massively overdrag
            onRoot().performTouchInput { moveBy(Offset(0f, 2 * LayoutHeight.toPx())) }

            val overscrollA = recordingOverscrollEffectOfContent(SceneA)
            val overscrollC = recordingOverscrollEffectOfContent(SceneC)

            // swipe half the screen but slowly, for the velocity threshold not to kick in
            val verticalGestureEndVelocity =
                endOngoingGestureWithVerticalSwipe(
                    flingDistance = with(rule.density) { -LayoutHeight.toPx() } / 2,
                    flingFrames = 4,
                )

            assertThat(layoutState.transitionState).isIdle().also {
                // Must have ended on scene C, despite the high fling velocity
                assertThat(it).hasCurrentScene(SceneC)
            }

            // direction is upwards
            assertThat(verticalGestureEndVelocity).isLessThan(0)

            // C performFling did not receive (and consume) any velocity
            assertThat(overscrollC).hasSinglePerformFlingInvocationThat().also {
                it.availableVelocity().isZero()
                it.consumedVelocity().isZero()
            }

            assertThat(overscrollA)
                .hasSinglePerformFlingInvocationThat()
                .consumedAllAvailableVelocity()
        }

    @Test
    fun fling_noOverscrollEffect_flingEndsImmediately() = runSwipeTest {
        assumeFalse(useOverscroll)

        var touchSlop = 0f
        val layoutState = layoutState()
        setContentWithRecordingOverscrollFactory {
            touchSlop = LocalViewConfiguration.current.touchSlop
            TestContent(layoutState)
        }

        onRoot().performTouchInput {
            down(middle)
            moveBy(Offset(0f, touchSlop))
        }

        assertThat(layoutState.transitionState).isSceneTransition().also {
            assertThat(it).hasToScene(SceneC)
        }

        mainClock.autoAdvance = false
        endOngoingGestureWithVerticalSwipe(
            flingDistance = with(rule.density) { LayoutHeight.toPx() } / 2,
            flingFrames = 4,
        )

        // Animate to the end of the transition
        while (layoutState.transitionState is ChangeScene) {
            // When the transition reached 1, it's expected to be Idle instead. A ChangeScene with
            // progress of 1 indicates that an overscroll effect is running, which must not happen.
            assertThat((layoutState.transitionState as ChangeScene).progress).isLessThan(1f)
            mainClock.advanceTimeByFrame()
        }

        assertThat(layoutState.transitionState).isIdle().also {
            assertThat(it).hasCurrentScene(SceneC)
        }
    }

    /** Utility to end an ongoing gesture and return the vertical end velocity of it */
    private fun ComposeContentTestRule.endOngoingGestureWithVerticalSwipe(
        flingDistance: Float,
        flingFrames: Int = 4,
    ): Float {
        var terminalVelocity = 0f

        onRoot().performTouchInput {
            // touch input must be dispatched over a few frames to ensure proper fling velocity is
            // computed
            val flingDuration = (flingFrames * 16) / 1000f
            val flingVelocity = flingDistance / flingDuration
            repeat(flingFrames) { moveBy(Offset(0f, flingDistance / flingFrames)) }
            terminalVelocity = flingVelocity
        }

        // up() must be called in a separate performTouchInput block, otherwise the Compose test
        // framework does not properly compute velocity.
        onRoot().performTouchInput { up() }
        waitForIdle()
        return terminalVelocity
    }

    /**
     * Runs the [testBody], and logs failures.
     *
     * This is a workaround to ensure an actionable error is logged in case an assertion fails while
     * a transition is ongoing, since tearing down STL with ongoing transitions will throw.
     */
    private fun runSwipeTest(testBody: ComposeContentTestRule.() -> Unit) {
        try {
            rule.testBody()
        } catch (e: Throwable) {
            Log.e("SwipeToSceneTest", "Test method did throw", e)
            throw e
        }
    }

    /**
     * Runs the [testBody] and sends a final ACTION_UP event to complete an ongoing gesture.
     *
     * This is a workaround to ensure an actionable error is logged in case an assertion fails while
     * a transition is ongoing, since tearing down STL with ongoing transitions will throw.
     */
    private fun runSwipeTestAndFinishGesture(testBody: ComposeContentTestRule.() -> Unit) =
        runSwipeTest {
            testBody()
            onRoot().performTouchInput { up() }
            waitForIdle()
        }
}

private fun ComposeContentTestRule.setContentWithRecordingOverscrollFactory(
    content: @Composable () -> Unit
) {
    setContent {
        val scope = rememberCoroutineScope()
        val overscrollFactory =
            remember(scope) {
                RecordingOverscrollFactory(scope, MotionScheme.standard().defaultSpatialSpec())
            }

        CompositionLocalProvider(LocalOverscrollFactory provides overscrollFactory) { content() }
    }
}

private fun SemanticsNodeInteractionsProvider.recordingOverscrollEffectOfContent(
    contentKey: ContentKey
): RecordingOverscrollEffect {
    return onNode(
            keyIsDefined(SemanticsKey) and SemanticsMatcher.Companion.inSemanticContent(contentKey)
        )
        .fetchSemanticsNode()
        .config[SemanticsKey]
}

private data class RecordingOverscrollFactory(
    val animationScope: CoroutineScope,
    val animationSpec: AnimationSpec<Float>,
) : ContentOverscrollFactory {
    override fun createContentOverscrollEffect(
        options: ContentOverscrollEffectOptions
    ): ContentOverscrollEffect {
        return RecordingOverscrollEffect(
            OffsetOverscrollEffect(animationScope, animationSpec, options)
        )
    }
}

private class RecordingOverscrollEffect(val delegate: OffsetOverscrollEffect) :
    ContentOverscrollEffect by delegate {
    val scrollInvocations = mutableListOf<Offset>()
    val applyToFlingInvocations = mutableListOf<Velocity>()
    val performFlingInvocations = mutableListOf<PerformFlingInvocation>()

    data class PerformFlingInvocation(
        val availableVelocity: Velocity,
        val consumedVelocity: Velocity,
    ) {
        val remainingVelocity
            get() = availableVelocity - consumedVelocity
    }

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        scrollInvocations.add(delta)
        return delegate.applyToScroll(delta, source, performScroll)
    }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ) {
        applyToFlingInvocations.add(velocity)
        delegate.applyToFling(velocity) { velocityIn ->
            performFling(velocityIn).also { velocityOut ->
                performFlingInvocations.add(PerformFlingInvocation(velocityIn, velocityOut))
            }
        }
    }

    override val node: DelegatableNode =
        object : DelegatingNode(), SemanticsModifierNode {
            init {
                delegate(delegate.node)
            }

            override fun SemanticsPropertyReceiver.applySemantics() {
                set(SemanticsKey, this@RecordingOverscrollEffect)
            }
        }

    companion object {
        val SemanticsKey =
            SemanticsPropertyKey<RecordingOverscrollEffect>("RecordingOverscrollEffect")
    }
}

private class RecordingOverscrollEffectSubject(
    metadata: FailureMetadata,
    private val actual: RecordingOverscrollEffect?,
) : Subject(metadata, actual) {
    fun rawDistance(): FloatSubject {
        return check("rawDistance").that(actual?.rawDistance?.value)
    }

    fun verticalScrollsContainExactly(vararg expected: Float) {
        check("scrollInvocations")
            .that(actual?.scrollInvocations?.map { it.y })
            .containsExactlyElementsIn(expected.toList())
            .inOrder()
    }

    fun hasNoScrollInvocations() {
        check("scrollInvocations").that(actual?.scrollInvocations).isEmpty()
    }

    fun verticalFlingsContainExactly(vararg expected: Float, tolerance: Float = 0f) {
        val actualFlings = actual?.applyToFlingInvocations?.map { it.y } ?: emptyList()
        check("flingInvocations.size").that(actualFlings.size).isEqualTo(expected.size)
        expected.forEachIndexed { index, expectedValue ->
            assertThat(actualFlings[index]).isWithin(tolerance).of(expectedValue)
        }
    }

    fun hasSingleVerticalFlingInvocation(expectedVelocity: Float) {
        verticalFlingsContainExactly(expectedVelocity, tolerance = 1f)
    }

    fun hasNoFlingInvocations() {
        check("flingInvocations").that(actual?.applyToFlingInvocations).isEmpty()
    }

    @CheckReturnValue
    fun hasSinglePerformFlingInvocationThat(): PerformFlingInvocationSubject {
        val invocations = actual?.performFlingInvocations ?: emptyList()
        check("performFlingInvocations.size").that(invocations.size).isEqualTo(1)
        return assertAbout(PerformFlingInvocationSubject.SubjectFactory)
            .that(invocations.firstOrNull())
    }

    companion object {
        private val SubjectFactory =
            Factory<RecordingOverscrollEffectSubject, RecordingOverscrollEffect> { metadata, actual
                ->
                RecordingOverscrollEffectSubject(metadata, actual)
            }

        fun assertThat(actual: RecordingOverscrollEffect): RecordingOverscrollEffectSubject {
            return assertAbout(SubjectFactory).that(actual)
        }
    }
}

private class PerformFlingInvocationSubject(
    metadata: FailureMetadata,
    private val actual: PerformFlingInvocation?,
) : Subject(metadata, actual) {

    @CheckReturnValue
    fun availableVelocity(): FloatSubject {
        return check("inVelocity").that(actual?.availableVelocity?.y)
    }

    @CheckReturnValue
    fun consumedVelocity(): FloatSubject {
        return check("consumedVelocity").that(actual?.consumedVelocity?.y)
    }

    fun consumedAllAvailableVelocity() {
        check("outVelocity").that(actual?.remainingVelocity?.y).isWithin(0.01f).of(0f)
    }

    fun hasSignificantRemainingVelocity(minVelocityInDirection: Float) {
        val remainingY = actual?.remainingVelocity?.y ?: 0f

        if (minVelocityInDirection > 0f) {
            assertThat(remainingY).isGreaterThan(minVelocityInDirection)
        } else {
            assertThat(remainingY).isLessThan(minVelocityInDirection)
        }
    }

    companion object {
        val SubjectFactory =
            Factory<PerformFlingInvocationSubject, PerformFlingInvocation> { metadata, actual ->
                PerformFlingInvocationSubject(metadata, actual)
            }
    }
}
