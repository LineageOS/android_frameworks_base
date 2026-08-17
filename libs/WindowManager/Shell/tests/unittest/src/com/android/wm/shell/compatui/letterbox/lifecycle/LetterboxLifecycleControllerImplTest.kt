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

package com.android.wm.shell.compatui.letterbox.lifecycle

import android.graphics.Point
import android.graphics.Rect
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.UsesFlags
import android.testing.AndroidTestingRunner
import android.view.SurfaceControl
import android.view.SurfaceControl.Transaction
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.window.flags.Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.compatui.letterbox.LetterboxController
import com.android.wm.shell.compatui.letterbox.LetterboxControllerStrategy
import com.android.wm.shell.compatui.letterbox.LetterboxKey
import com.android.wm.shell.compatui.letterbox.asMode
import java.util.function.Consumer
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

/**
 * Tests for [LetterboxLifecycleControllerImpl].
 *
 * Build/Install/Run: atest WMShellUnitTests:LetterboxLifecycleControllerImplTest
 */
@RunWith(AndroidTestingRunner::class)
@SmallTest
@UsesFlags(Flags::class)
class LetterboxLifecycleControllerImplTest : ShellTestCase() {

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Letterbox is hidden with OPEN Transition but not letterboxed when flag enabled`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(type = LetterboxLifecycleEventType.OPEN)
            )
            r.verifyUpdateLetterboxSurfaceVisibility(expected = true)
            r.verifyDestroyLetterboxSurface(expected = true)
        }
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Letterbox is hidden with OPEN Transition but not letterboxed as empty`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(),
                )
            )
            r.verifyUpdateLetterboxSurfaceVisibility(expected = true)
            r.verifyDestroyLetterboxSurface(expected = true)
        }
    }

    @Test
    fun `Surface created with OPEN Transition and letterboxed with leash`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                )
            )
            r.verifyStrategyIsInvoked(expected = true)
            r.verifyCreateLetterboxSurface(expected = true)
            r.verifyDestroyLetterboxSurface(expected = false)
            r.verifyUpdateLetterboxSurfaceVisibility(
                expected = true,
                useStartTransaction = true,
                visible = true,
            )
        }
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Surface NOT created with OPEN Transition and NO letterboxed with leash when flag enabled`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(),
                )
            )
            r.verifyStrategyIsInvoked(expected = false)
            r.verifyCreateLetterboxSurface(expected = false)
            r.verifyDestroyLetterboxSurface(expected = true)
        }
    }

    @Test
    fun `Surface NOT created with OPEN Transition and letterboxed with NO leash`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                    eventActivityLeash = null,
                    eventTaskLeash = null,
                )
            )
            r.verifyStrategyIsInvoked(expected = false)
            r.verifyCreateLetterboxSurface(expected = false)
        }
    }

    @Test
    fun `Surface is NOT destroyed across multiple invocations for the same key`() {
        runTestScenario { r ->
            val leash1 = mock<SurfaceControl>()
            val leash2 = mock<SurfaceControl>()

            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                    eventActivityLeash = leash1,
                    eventTaskLeash = leash1,
                )
            )
            r.verifyCreateLetterboxSurface(
                expected = true,
                expectedParentLeash = leash1,
                expectedTaskLeash = leash1,
            )

            r.resetInvocations()

            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                    eventActivityLeash = leash2,
                    eventTaskLeash = leash2,
                )
            )
            r.verifyDestroyLetterboxSurface(expected = false)
            r.verifyCreateLetterboxSurface(
                expected = true,
                expectedParentLeash = leash2,
                expectedTaskLeash = leash2,
            )
        }
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Parent leash uses activityLeash when flag is enabled`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                    eventActivityLeash = r.activityLeash,
                    eventTaskLeash = r.taskLeash,
                )
            )
            r.verifyCreateLetterboxSurface(
                expected = true,
                expectedParentLeash = r.activityLeash,
                expectedTaskLeash = r.taskLeash,
            )
        }
    }

    @Test
    @DisableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Parent leash uses taskLeash when flag is disabled`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                    eventActivityLeash = r.activityLeash,
                    eventTaskLeash = r.taskLeash,
                )
            )
            r.verifyCreateLetterboxSurface(
                expected = true,
                expectedParentLeash = r.taskLeash,
                expectedTaskLeash = r.taskLeash,
            )
        }
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Surface NOT created when flag is enabled and activityLeash is null`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                    eventActivityLeash = null,
                    eventTaskLeash = r.taskLeash,
                )
            )
            r.verifyStrategyIsInvoked(expected = false)
            r.verifyCreateLetterboxSurface(expected = false)
        }
    }

    @Test
    fun `Surface Bounds updated with OPEN Transition and letterboxed`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(500, 0, 800, 1800),
                    eventTaskLeash = null,
                )
            )
            r.verifyUpdateLetterboxSurfaceBounds(
                expected = true,
                letterboxBounds = Rect(500, 0, 800, 1800),
            )
        }
    }

    @Test
    fun `Surface Bounds NOT updated with OPEN Transition and NOT letterboxed`() {
        runTestScenario { r ->
            r.invokeLifecycleControllerWith(
                r.createLifecycleEvent(
                    type = LetterboxLifecycleEventType.OPEN,
                    letterboxBounds = Rect(),
                    eventTaskLeash = null,
                )
            )
            r.verifyUpdateLetterboxSurfaceBounds(expected = false, letterboxBounds = Rect())
        }
    }

    /** Runs a test scenario providing a Robot. */
    fun runTestScenario(consumer: Consumer<LetterboxLifecycleControllerImplRobotTest>) {
        val robot = LetterboxLifecycleControllerImplRobotTest()
        consumer.accept(robot)
    }

    class LetterboxLifecycleControllerImplRobotTest {

        private val lifecycleController: LetterboxLifecycleControllerImpl
        private val letterboxController: LetterboxController
        private val letterboxModeStrategy: LetterboxControllerStrategy
        private val startTransaction: Transaction
        private val finishTransaction: Transaction
        val token: WindowContainerToken
        val taskLeash: SurfaceControl
        val activityLeash: SurfaceControl

        companion object {
            @JvmStatic private val DISPLAY_ID = 1

            @JvmStatic private val TASK_ID = 20

            @JvmStatic private val TASK_BOUNDS = Rect(0, 0, 2800, 1400)
        }

        init {
            letterboxController = mock<LetterboxController>()
            letterboxModeStrategy = mock<LetterboxControllerStrategy>()
            startTransaction = mock<Transaction>()
            finishTransaction = mock<Transaction>()
            token = mock<WindowContainerToken>()
            taskLeash = mock<SurfaceControl>()
            activityLeash = mock<SurfaceControl>()
            lifecycleController =
                LetterboxLifecycleControllerImpl(letterboxController, letterboxModeStrategy)
        }

        fun createLifecycleEvent(
            type: LetterboxLifecycleEventType = LetterboxLifecycleEventType.NONE,
            displayId: Int = DISPLAY_ID,
            taskId: Int = TASK_ID,
            taskBounds: Rect = TASK_BOUNDS,
            letterboxBounds: Rect? = null,
            letterboxActivityToken: WindowContainerToken = token,
            eventTaskLeash: SurfaceControl? = taskLeash,
            eventActivityLeash: SurfaceControl? = activityLeash,
            activityOffset: Point = Point(0, 0),
        ): LetterboxLifecycleEvent =
            LetterboxLifecycleEvent(
                type = type,
                displayId = displayId,
                taskId = taskId,
                taskBounds = taskBounds,
                letterboxBounds = letterboxBounds,
                containerToken = letterboxActivityToken,
                taskLeash = eventTaskLeash,
                activityLeash = eventActivityLeash,
                activityOffset = activityOffset,
            )

        fun invokeLifecycleControllerWith(event: LetterboxLifecycleEvent) {
            lifecycleController.onLetterboxLifecycleEvent(
                event,
                startTransaction,
                finishTransaction,
            )
        }

        fun verifyCreateLetterboxSurface(
            expected: Boolean,
            displayId: Int = DISPLAY_ID,
            taskId: Int = TASK_ID,
            expectedParentLeash: SurfaceControl =
                if (Flags.appCompatRefactoringUseActivityLeashForLetterboxing()) {
                    activityLeash
                } else {
                    taskLeash
                },
            expectedTaskLeash: SurfaceControl = taskLeash,
        ) {
            verify(letterboxController, expected.asMode())
                .createLetterboxSurface(
                    eq(LetterboxKey(displayId, taskId)),
                    eq(startTransaction),
                    eq(expectedParentLeash),
                    eq(token),
                    eq(expectedTaskLeash),
                )
        }

        fun verifyDestroyLetterboxSurface(
            expected: Boolean,
            displayId: Int = DISPLAY_ID,
            taskId: Int = TASK_ID,
            times: Int = 1,
        ) {
            verify(letterboxController, if (expected) times(times) else never())
                .destroyLetterboxSurface(
                    eq(LetterboxKey(displayId, taskId)),
                    eq(finishTransaction),
                )
        }

        fun verifyUpdateLetterboxSurfaceVisibility(
            expected: Boolean,
            displayId: Int = DISPLAY_ID,
            taskId: Int = TASK_ID,
            useStartTransaction: Boolean = false,
            visible: Boolean = false,
        ) {
            verify(letterboxController, expected.asMode())
                .updateLetterboxSurfaceVisibility(
                    eq(LetterboxKey(displayId, taskId)),
                    eq(if (useStartTransaction) startTransaction else finishTransaction),
                    eq(visible),
                )
        }

        fun verifyUpdateLetterboxSurfaceBounds(
            expected: Boolean,
            displayId: Int = DISPLAY_ID,
            taskId: Int = TASK_ID,
            taskBounds: Rect = TASK_BOUNDS,
            letterboxBounds: Rect,
            activityOffset: Point = Point(0, 0),
        ) {
            verify(letterboxController, expected.asMode())
                .updateLetterboxSurfaceBounds(
                    eq(LetterboxKey(displayId, taskId)),
                    eq(startTransaction),
                    eq(taskBounds),
                    eq(letterboxBounds),
                    eq(activityOffset),
                )
        }

        fun verifyStrategyIsInvoked(expected: Boolean = true) {
            verify(letterboxModeStrategy, expected.asMode())
                .configureLetterboxMode(any<LetterboxLifecycleEvent>())
        }

        fun resetInvocations() {
            clearInvocations(letterboxController, letterboxModeStrategy)
        }
    }
}
