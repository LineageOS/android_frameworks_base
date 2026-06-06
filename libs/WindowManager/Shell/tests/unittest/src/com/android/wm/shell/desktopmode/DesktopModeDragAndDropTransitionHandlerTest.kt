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

package com.android.wm.shell.desktopmode

import android.app.ActivityManager
import android.app.WindowConfiguration
import android.os.IBinder
import android.testing.AndroidTestingRunner
import android.view.DragEvent
import android.view.SurfaceControl
import android.view.WindowManager
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopModeDragAndDropTransitionHandlerTest {

    private val transitions = mock<Transitions>()
    private val animatorHelper = mock<DesktopModeDragAndDropAnimatorHelper>()
    private val desktopModeDragAndDropAnimator = mock<DesktopModeDragAndDropAnimator>()
    private val transaction = mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val finishCallback = mock<Function1<WindowContainerTransaction?, Unit>>()
    private val dragEvent = mock<DragEvent>()
    private val transitionHandler =
        DesktopModeDragAndDropTransitionHandler(
            transitions = transitions,
            animatorHelper = animatorHelper,
        )

    @Before
    fun setUp() {
        whenever(animatorHelper.createAnimator(any(), any(), any()))
            .thenReturn(desktopModeDragAndDropAnimator)
        whenever(dragEvent.dragSurface).thenReturn(mock<SurfaceControl>())
    }

    @Test
    fun startAnimation_noExpectedTransition_returnsFalse() {
        assertThat(
                transitionHandler.startAnimation(
                    transition = mock(),
                    info = DRAG_TRANSITION_INFO,
                    startTransaction = transaction,
                    finishTransaction = transaction,
                    finishCallback = finishCallback,
                )
            )
            .isFalse()
    }

    @Test
    fun startAnimation_noExpectedChange_returnsFalse() {
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), any(), any())).thenReturn(transition)
        transitionHandler.handleDropEvent(wct = mock(), dragEvent = dragEvent)
        val emptyTransitionInfo = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)

        assertThat(
                transitionHandler.startAnimation(
                    transition = transition,
                    info = emptyTransitionInfo,
                    startTransaction = transaction,
                    finishTransaction = transaction,
                    finishCallback = finishCallback,
                )
            )
            .isFalse()
    }

    @Test
    fun startAnimation_expectedTransitionAndChange_returnsTrue() {
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), any(), any())).thenReturn(transition)
        transitionHandler.handleDropEvent(wct = mock(), dragEvent = dragEvent)

        assertThat(
                transitionHandler.startAnimation(
                    transition = transition,
                    info = DRAG_TRANSITION_INFO,
                    startTransaction = transaction,
                    finishTransaction = transaction,
                    finishCallback = finishCallback,
                )
            )
            .isTrue()
    }

    private companion object {
        val TASK_INFO_FREEFORM =
            ActivityManager.RunningTaskInfo().apply {
                taskId = 123
                configuration.windowConfiguration.windowingMode =
                    WindowConfiguration.WINDOWING_MODE_FREEFORM
            }

        val OPEN_CHANGE =
            TransitionInfo.Change(/* container= */ mock(), /* leash= */ mock()).apply {
                mode = WindowManager.TRANSIT_OPEN
                taskInfo = TASK_INFO_FREEFORM
            }

        val DRAG_TRANSITION_INFO =
            TransitionInfo(TRANSIT_OPEN, /* flags= */ 0).apply { addChange(OPEN_CHANGE) }
    }
}
