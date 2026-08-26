/*
 * Copyright 2025 The Android Open Source Project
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

package com.android.wm.shell.compatui.letterbox

import android.content.Context
import android.graphics.Rect
import android.graphics.Region
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.UsesFlags
import android.testing.AndroidTestingRunner
import android.view.IWindowSession
import android.view.InputChannel
import android.view.SurfaceControl
import android.view.WindowInputChannelParams
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.window.flags.Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.suppliers.WindowSessionSupplier
import com.android.wm.shell.compatui.letterbox.LetterboxControllerRobotTest.Companion.ANOTHER_TASK_ID
import com.android.wm.shell.compatui.letterbox.LetterboxMatchers.asAnyMode
import com.android.wm.shell.compatui.letterbox.events.ReachabilityGestureListener
import com.android.wm.shell.compatui.letterbox.events.ReachabilityGestureListenerFactory
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModelTestsBase.Companion.TAG
import com.google.common.truth.Truth.assertThat
import java.util.function.Consumer
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [LetterboxInputController].
 *
 * Build/Install/Run: atest WMShellUnitTests:LetterboxInputControllerTest
 */
@RunWith(AndroidTestingRunner::class)
@SmallTest
@UsesFlags(Flags::class)
class LetterboxInputControllerTest : ShellTestCase() {

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Input surface parent is taskLeash when flag enabled`() {
        runTestScenario { r ->
            r.sendCreateSurfaceRequest()

            r.checkInputSurfaceBuilderInvoked(leash = r.taskLeash)
        }
    }

    @Test
    fun `When creation is requested the surface is created if not present`() {
        runTestScenario { r ->
            r.sendCreateSurfaceRequest()

            r.checkInputSurfaceBuilderInvoked()
        }
    }

    @Test
    fun `When creation is requested multiple times the input surface is created once`() {
        runTestScenario { r ->
            r.sendCreateSurfaceRequest()
            r.sendCreateSurfaceRequest()
            r.sendCreateSurfaceRequest()
            r.sendCreateSurfaceRequest()

            r.checkInputSurfaceBuilderInvoked(times = 1)
        }
    }

    @Test
    fun `A different input surface is created for every key`() {
        runTestScenario { r ->
            r.sendCreateSurfaceRequest()
            r.sendCreateSurfaceRequest()
            r.sendCreateSurfaceRequest(taskId = ANOTHER_TASK_ID)
            r.sendCreateSurfaceRequest(taskId = ANOTHER_TASK_ID)

            r.checkInputSurfaceBuilderInvoked(times = 2)
        }
    }

    @Test
    fun `Created spy surface is removed once`() {
        runTestScenario { r ->
            r.sendCreateSurfaceRequest()
            r.checkInputSurfaceBuilderInvoked()

            r.sendDestroySurfaceRequest()
            r.sendDestroySurfaceRequest()
            r.sendDestroySurfaceRequest()

            r.checkTransactionRemovedInvoked()
        }
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Created spy surface is NOT removed when destroy has specific activityToken`() {
        runTestScenario { r ->
            val token = mock<IBinder>()
            r.sendCreateSurfaceRequest(activityToken = token)
            r.checkInputSurfaceBuilderInvoked()

            // Destroy with activityToken (per-activity destroy) -> should NOT stop input detector
            r.sendDestroySurfaceRequest(activityToken = token)
            r.checkTransactionRemovedInvoked(times = 0)

            // Destroy with activityToken = null (task-level vanish) -> should stop input detector
            r.sendDestroySurfaceRequest(activityToken = null)
            r.checkTransactionRemovedInvoked(times = 1)
        }
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `Created spy surface visibility is NOT updated when visibility update has specific activityToken`() {
        runTestScenario { r ->
            val token = mock<IBinder>()
            r.sendCreateSurfaceRequest(activityToken = token)
            r.checkInputSurfaceBuilderInvoked()

            // Visibility update with activityToken (per-activity) -> should NOT update input
            // surface visibility
            r.sendUpdateSurfaceVisibilityRequest(visible = false, activityToken = token)
            r.checkVisibilityUpdated(times = 0, expectedVisibility = false)

            // Visibility update with activityToken = null (task-level) -> should update input
            // surface visibility
            r.sendUpdateSurfaceVisibilityRequest(visible = false, activityToken = null)
            r.checkVisibilityUpdated(times = 1, expectedVisibility = false)

            // Clean up task-level detector
            r.sendDestroySurfaceRequest(activityToken = null)
        }
    }

    @Test
    fun `Only existing surfaces receive visibility update`() {
        runTestScenario { r ->
            r.sendCreateSurfaceRequest()
            r.sendUpdateSurfaceVisibilityRequest(visible = true)
            r.sendUpdateSurfaceVisibilityRequest(visible = true, taskId = ANOTHER_TASK_ID)

            r.checkVisibilityUpdated(expectedVisibility = true)
        }
    }

    @Test
    fun `Only existing surfaces receive taskBounds update`() {
        runTestScenario { r ->
            r.sendUpdateSurfaceBoundsRequest(
                taskBounds = Rect(0, 0, 2000, 1000),
                activityBounds = Rect(500, 0, 1500, 1000),
            )

            r.checkUpdateSessionRegion(times = 0, region = Region(0, 0, 2000, 1000))
            r.checkSurfaceSizeUpdated(times = 0, expectedWidth = 2000, expectedHeight = 1000)

            r.resetTransitionTest()

            r.sendCreateSurfaceRequest()
            r.sendUpdateSurfaceBoundsRequest(
                taskBounds = Rect(0, 0, 2000, 1000),
                activityBounds = Rect(500, 0, 1500, 1000),
            )
            r.checkUpdateSessionRegion(region = Region(0, 0, 2000, 1000))
            r.checkSurfaceSizeUpdated(expectedWidth = 2000, expectedHeight = 1000)
        }
    }

    /** Runs a test scenario providing a Robot. */
    fun runTestScenario(consumer: Consumer<InputLetterboxControllerRobotTest>) {
        val robot = InputLetterboxControllerRobotTest(mContext).apply { initController() }
        try {
            consumer.accept(robot)
        } finally {
            robot.releaseController()
        }
    }

    class InputLetterboxControllerRobotTest(private val context: Context) :
        LetterboxControllerRobotTest() {

        private val inputSurfaceBuilder: LetterboxInputSurfaceBuilder
        private val handler = Handler(Looper.getMainLooper())
        private val reachabilityListener: ReachabilityGestureListener
        private val reachabilityListenerFactory: ReachabilityGestureListenerFactory
        private val windowSessionSupplier: WindowSessionSupplier
        private val windowSession: IWindowSession

        init {
            inputSurfaceBuilder = getLetterboxInputSurfaceBuilderMock()
            reachabilityListener = mock<ReachabilityGestureListener>()
            reachabilityListenerFactory = mock<ReachabilityGestureListenerFactory>()
            doReturn(reachabilityListener)
                .`when`(reachabilityListenerFactory)
                .createReachabilityGestureListener(any(), anyOrNull())
            windowSessionSupplier = mock<WindowSessionSupplier>()
            windowSession = mock<IWindowSession>()
            doReturn(windowSession).`when`(windowSessionSupplier).get()
            whenever(windowSession.grantInputChannel(any())).thenAnswer {
                val inputChannels =
                    InputChannel.openInputChannelPair(
                        "TestChannel-InputLetterboxControllerRobotTest: $TAG"
                    )
                inputChannels.first().dispose()
                inputChannels.last()
            }
        }

        override fun buildController(): LetterboxController =
            LetterboxInputController(
                context,
                handler,
                inputSurfaceBuilder,
                reachabilityListenerFactory,
                windowSessionSupplier,
            )

        fun checkInputSurfaceBuilderInvoked(
            times: Int = 1,
            leash: SurfaceControl = taskLeash,
            name: String = "",
            callSite: String = "",
        ) {
            verify(inputSurfaceBuilder, times(times))
                .createInputSurface(
                    eq(transaction),
                    eq(leash),
                    name.asAnyMode(),
                    callSite.asAnyMode(),
                )
        }

        fun checkUpdateSessionRegion(times: Int = 1, displayId: Int = DISPLAY_ID, region: Region) {
            val paramsCaptor = argumentCaptor<WindowInputChannelParams>()

            verify(windowSession, times(times)).updateInputChannel(paramsCaptor.capture())

            if (times > 0) {
                val params = paramsCaptor.firstValue
                assertThat(params.displayId).isEqualTo(displayId)
                assertThat(params.region).isEqualTo(region)
            }
        }
    }
}
