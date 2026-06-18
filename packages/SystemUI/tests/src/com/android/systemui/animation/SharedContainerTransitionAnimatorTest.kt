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

package com.android.systemui.animation

import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.Message
import android.platform.test.annotations.EnableFlags
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.kotlin.any
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.whenever

@EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_SHARED_CONTAINER)
@SmallTest
@RunWith(AndroidJUnit4::class)
class SharedContainerTransitionAnimatorTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { sharedContainerTransitionAnimator }

    @Mock lateinit var sourceExpandable: Expandable
    @Mock lateinit var targetExpandable: Expandable

    @get:Rule(order = 0) val mockitoRule = MockitoJUnit.rule()

    @Test
    fun runAnimationSucceeds_inTheSameWindow() {
        kosmos.runTest {
            val controller = createController(sourceWindowBounds = CONTAINER_LARGE)
            whenever(sourceExpandable.containerTransitionController(any())).thenReturn(controller)
            whenever(targetExpandable.containerTransitionController(any())).thenReturn(controller)

            val animation =
                testScope.launch { underTest.runAnimation(sourceExpandable, targetExpandable) }
            // Must be explicit to make sure the animator actually runs.
            waitForIdleSync()
            animation.join()
        }
    }

    @Test
    fun runAnimationSucceeds_whenWindowBoundsMatch() {
        kosmos.runTest {
            val sourceController = createController(sourceWindowBounds = CONTAINER_LARGE)
            val targetController = createController(sourceWindowBounds = CONTAINER_LARGE)
            whenever(sourceExpandable.containerTransitionController(any()))
                .thenReturn(sourceController)
            whenever(targetExpandable.containerTransitionController(any()))
                .thenReturn(targetController)

            val animation =
                testScope.launch { underTest.runAnimation(sourceExpandable, targetExpandable) }
            // Must be explicit to make sure the animator actually runs.
            waitForIdleSync()
            animation.join()
        }
    }

    @Test
    fun runAnimationSucceeds_whenOriginWindowEncompassesTargetWindow() {
        kosmos.runTest {
            val sourceController = createController(sourceWindowBounds = CONTAINER_LARGE)
            val targetController = createController(sourceWindowBounds = CONTAINER_CENTER)
            whenever(sourceExpandable.containerTransitionController(any()))
                .thenReturn(sourceController)
            whenever(targetExpandable.containerTransitionController(any()))
                .thenReturn(targetController)

            val animation =
                testScope.launch { underTest.runAnimation(sourceExpandable, targetExpandable) }
            // Must be explicit to make sure the animator actually runs.
            waitForIdleSync()
            animation.join()
        }
    }

    @Test
    fun runAnimationSucceeds_whenTargetWindowEncompassesOriginWindow() {
        kosmos.runTest {
            val sourceController = createController(sourceWindowBounds = CONTAINER_CENTER)
            val targetController = createController(sourceWindowBounds = CONTAINER_LARGE)
            whenever(sourceExpandable.containerTransitionController(any()))
                .thenReturn(sourceController)
            whenever(targetExpandable.containerTransitionController(any()))
                .thenReturn(targetController)

            val animation =
                testScope.launch { underTest.runAnimation(sourceExpandable, targetExpandable) }
            // Must be explicit to make sure the animator actually runs.
            waitForIdleSync()
            animation.join()
        }
    }

    @Test
    fun runAnimationInvokesCallbacks() {
        kosmos.runTest {
            val controller = createController(sourceWindowBounds = CONTAINER_LARGE)
            whenever(sourceExpandable.containerTransitionController(any())).thenReturn(controller)
            whenever(targetExpandable.containerTransitionController(any())).thenReturn(controller)

            var started = false
            var ended = false
            val animation =
                testScope.launch {
                    underTest.runAnimation(
                        sourceExpandable,
                        targetExpandable,
                        onStart = { started = true },
                        onEnd = { ended = true },
                    )
                }
            // Must be explicit to make sure the animator actually runs.
            waitForIdleSync()
            animation.join()

            assertTrue { started }
            assertTrue { ended }
        }
    }

    @Test
    fun runAnimationThrows_whenItTimesOut() {
        kosmos.runTest {
            whenever(sourceExpandable.containerTransitionController(any())).doSuspendableAnswer {
                delay(ARTIFICIAL_DELAY)
                null
            }
            whenever(targetExpandable.containerTransitionController(any())).doSuspendableAnswer {
                delay(ARTIFICIAL_DELAY)
                null
            }

            assertFailsWith<TimeoutCancellationException> {
                underTest.runAnimation(sourceExpandable, targetExpandable)
            }
        }
    }

    @Test
    fun runAnimationThrows_ifOneOrBothControllersAreNull() {
        kosmos.runTest {
            // Both controllers are null
            whenever(sourceExpandable.containerTransitionController(any())).thenReturn(null)
            whenever(targetExpandable.containerTransitionController(any())).thenReturn(null)
            assertFailsWith<IllegalStateException> {
                underTest.runAnimation(sourceExpandable, targetExpandable)
            }

            // Source controller is null
            val targetController = createController(sourceWindowBounds = CONTAINER_LARGE)
            whenever(sourceExpandable.containerTransitionController(any())).thenReturn(null)
            whenever(targetExpandable.containerTransitionController(any()))
                .thenReturn(targetController)
            assertFailsWith<IllegalStateException> {
                underTest.runAnimation(sourceExpandable, targetExpandable)
            }

            // Target controller is null
            val sourceController = createController(sourceWindowBounds = CONTAINER_CENTER)
            whenever(sourceExpandable.containerTransitionController(any()))
                .thenReturn(sourceController)
            whenever(targetExpandable.containerTransitionController(any())).thenReturn(null)
            assertFailsWith<IllegalStateException> {
                underTest.runAnimation(sourceExpandable, targetExpandable)
            }
        }
    }

    @Test
    fun runAnimationThrows_ifTransitionContainersAreIncompatible() {
        kosmos.runTest {
            var sourceController: SharedContainerTransitionAnimator.Controller
            var targetController: SharedContainerTransitionAnimator.Controller

            // Windows do not overlap
            sourceController = createController(sourceWindowBounds = CONTAINER_TOP_LEFT)
            targetController = createController(sourceWindowBounds = CONTAINER_BOTTOM_RIGHT)
            whenever(sourceExpandable.containerTransitionController(any()))
                .thenReturn(sourceController)
            whenever(targetExpandable.containerTransitionController(any()))
                .thenReturn(targetController)
            assertFailsWith<IllegalStateException> {
                underTest.runAnimation(sourceExpandable, targetExpandable)
            }

            // Windows overlap partially
            sourceController = createController(sourceWindowBounds = CONTAINER_TOP_LEFT)
            targetController = createController(sourceWindowBounds = CONTAINER_CENTER)
            whenever(sourceExpandable.containerTransitionController(any()))
                .thenReturn(sourceController)
            whenever(targetExpandable.containerTransitionController(any()))
                .thenReturn(targetController)
            assertFailsWith<IllegalStateException> {
                underTest.runAnimation(sourceExpandable, targetExpandable)
            }
        }
    }

    @Test
    fun createAnimationTask_providesATaskThatRunsTheAnimation() {
        kosmos.runTest {
            val controller = createController(sourceWindowBounds = CONTAINER_LARGE)
            whenever(sourceExpandable.containerTransitionController(any())).thenReturn(controller)
            whenever(targetExpandable.containerTransitionController(any())).thenReturn(controller)
            val started = AtomicBoolean(false)
            val onStart = { started.set(true) }
            val ended = AtomicBoolean(false)
            val onEnd = { ended.set(true) }

            val animationTask =
                underTest.createRunAnimationTask(sourceExpandable, targetExpandable, onStart, onEnd)
            val animation = testScope.launch { animationTask.invoke() }
            // Must be explicit to make sure the animator actually runs.
            waitForIdleSync()
            animation.join()

            assertTrue { started.get() }
            assertTrue { ended.get() }
        }
    }

    /**
     * Must be called outside of a Mockito stubbing call, or the call on the main thread will cause
     * an exception.
     */
    private fun createController(
        sourceWindowBounds: Rect = CONTAINER_LARGE
    ): SharedContainerTransitionAnimator.Controller {
        val container = FrameLayout(context)
        val params =
            WindowManager.LayoutParams().apply {
                width = sourceWindowBounds.width()
                height = sourceWindowBounds.height()
                type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                gravity = Gravity.TOP or Gravity.START
                x = sourceWindowBounds.left
                y = sourceWindowBounds.top
                flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            }

        val addView = {
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(
                container,
                params,
            )

            // addView is an async IPC, so the only way to guarantee that it completes before the
            // test starts is to drain the message queue and check until the condition is satisfied.
            val manager =
                InstrumentationRegistry.getInstrumentation()
                    .acquireLooperManager(Looper.getMainLooper())
            try {
                while (!container.isAttachedToWindow) {
                    val msg: Message = manager.next() ?: break
                    manager.execute(msg)
                    manager.recycle(msg)
                }
            } finally {
                manager.release()
            }

            assertTrue { container.isAttachedToWindow }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            addView()
        } else {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { addView() }
        }

        container.measure(
            View.MeasureSpec.makeMeasureSpec(sourceWindowBounds.width(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(sourceWindowBounds.height(), View.MeasureSpec.EXACTLY),
        )
        container.layout(0, 0, sourceWindowBounds.width(), sourceWindowBounds.height())

        return FakeSharedContainerTransitionController(transitionContainer = container)
    }

    companion object {
        private const val ARTIFICIAL_DELAY = 100L

        private val CONTAINER_TOP_LEFT = Rect(0, 0, 200, 200)
        private val CONTAINER_CENTER = Rect(100, 100, 300, 300)
        private val CONTAINER_BOTTOM_RIGHT = Rect(200, 200, 400, 400)
        private val CONTAINER_LARGE = Rect(0, 0, 400, 400)
    }
}
