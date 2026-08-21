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

package com.android.wm.shell.fullscreen

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.os.Binder
import android.os.IBinder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_TO_BACK
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REMOVE_TASK
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [FullscreenHideAndRemoveTransitionHandler].
 *
 * Usage: atest
 * WMShellUnitTests:com.android.wm.shell.fullscreen.FullscreenHideAndRemoveTransitionHandlerTest
 */
@SmallTest
@RunWith(JUnit4::class)
class FullscreenHideAndRemoveTransitionHandlerTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val shellInit = mock<ShellInit>()

    private lateinit var handler: FullscreenHideAndRemoveTransitionHandler

    @Before
    fun setUp() {
        handler = FullscreenHideAndRemoveTransitionHandler(transitions, shellInit)
    }

    @Test
    fun init_registersToTransitions() {
        val initCaptor = argumentCaptor<Runnable>()
        verify(shellInit).addInitCallback(initCaptor.capture(), eq(handler))
        initCaptor.firstValue.run()
        verify(transitions).addHandler(handler)
    }

    @Test
    fun handleRequest_returnsNull() {
        val transition = mock<IBinder>()
        val request = mock<TransitionRequestInfo>()
        assertThat(handler.handleRequestOnly(transition, request)).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startHideAndRemoveTransition_flagEnabled_startsTransitionWithHandler() {
        val transition = Binder()
        val wct = WindowContainerTransaction()
        whenever(transitions.startTransition(eq(TRANSIT_CLOSE), eq(wct), eq(handler)))
            .thenReturn(transition)

        val taskToken = mock<WindowContainerToken>()
        val result = handler.startHideAndRemoveTransition(wct, taskId = 1, taskToken)

        assertThat(result).isEqualTo(transition)
        verify(transitions).startTransition(eq(TRANSIT_CLOSE), eq(wct), eq(handler))
    }

    @Test
    @DisableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startHideAndRemoveTransition_flagDisabled_throwsException() {
        val wct = WindowContainerTransaction()

        assertThrows(IllegalStateException::class.java) {
            handler.startHideAndRemoveTransition(wct, taskId = 1, mock())
        }
        verify(transitions, never()).startTransition(any(), any(), any())
    }

    @Test
    fun startAnimation_unknownTransition_returnsFalse() {
        val transition = mock<IBinder>()
        val info = mock<TransitionInfo>()
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        assertThat(
                handler.startAnimation(
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
            )
            .isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startAnimation_noMatchingChange_returnsFalse() {
        val transition = Binder()
        val wct = WindowContainerTransaction()
        whenever(transitions.startTransition(eq(TRANSIT_CLOSE), eq(wct), eq(handler)))
            .thenReturn(transition)
        handler.startHideAndRemoveTransition(wct, taskId = 1, mock())

        val taskToken = mock<WindowContainerToken>()
        val otherTask = createFullscreenTask(taskId = 2, token = taskToken)
        val info =
            TransitionInfo(TRANSIT_CLOSE, 0).apply {
                addChange(
                    TransitionInfo.Change(taskToken, mock<SurfaceControl>()).apply {
                        taskInfo = otherTask
                        mode = TRANSIT_TO_BACK
                    }
                )
            }
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        val result =
            handler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        assertThat(result).isFalse()
        verify(transitions, never()).runOnIdle(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startAnimation_tokenMismatch_throwsException() {
        val transition = Binder()
        val wct = WindowContainerTransaction()
        val registeredToken = mock<WindowContainerToken>()
        whenever(transitions.startTransition(eq(TRANSIT_CLOSE), eq(wct), eq(handler)))
            .thenReturn(transition)
        handler.startHideAndRemoveTransition(wct, taskId = 1, registeredToken)

        val mismatchedToken = mock<WindowContainerToken>()
        val task = createFullscreenTask(taskId = 1, token = mismatchedToken)
        val info =
            TransitionInfo(TRANSIT_CLOSE, 0).apply {
                addChange(
                    TransitionInfo.Change(mismatchedToken, mock<SurfaceControl>()).apply {
                        taskInfo = task
                        mode = TRANSIT_TO_BACK
                    }
                )
            }

        assertThrows(IllegalStateException::class.java) {
            handler.startAnimation(
                transition,
                info,
                mock<SurfaceControl.Transaction>(),
                mock<SurfaceControl.Transaction>(),
                mock<Transitions.TransitionFinishCallback>(),
            )
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startAnimation_hideAndRemoveTransition_runsRemovalOnIdleAndReturnsFalse() {
        val transition = Binder()
        val wct = WindowContainerTransaction()
        val taskToken = mock<WindowContainerToken>()
        whenever(transitions.startTransition(eq(TRANSIT_CLOSE), eq(wct), eq(handler)))
            .thenReturn(transition)
        handler.startHideAndRemoveTransition(wct, taskId = 1, taskToken)

        val task = createFullscreenTask(taskId = 1, token = taskToken)
        val info =
            TransitionInfo(TRANSIT_CLOSE, 0).apply {
                addChange(
                    TransitionInfo.Change(taskToken, mock<SurfaceControl>()).apply {
                        taskInfo = task
                        mode = TRANSIT_TO_BACK
                    }
                )
            }
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        val result =
            handler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        assertThat(result).isFalse()
        val idleCaptor = argumentCaptor<Runnable>()
        verify(transitions).runOnIdle(idleCaptor.capture())

        // Run the idle callback to verify task removal transition is started
        val removeTransition = Binder()
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        whenever(transitions.startTransition(eq(TRANSIT_CLOSE), wctCaptor.capture(), eq(null)))
            .thenReturn(removeTransition)

        idleCaptor.firstValue.run()

        verify(transitions).startTransition(eq(TRANSIT_CLOSE), any(), eq(null))
        assertThat(
                wctCaptor.firstValue.hierarchyOps.any {
                    it.container == taskToken.asBinder() && it.type == HIERARCHY_OP_TYPE_REMOVE_TASK
                }
            )
            .isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun onTransitionConsumed_hideAndRemoveTransition_runsRemovalOnIdle() {
        val transition = Binder()
        val wct = WindowContainerTransaction()
        val taskToken = mock<WindowContainerToken>()
        whenever(transitions.startTransition(eq(TRANSIT_CLOSE), eq(wct), eq(handler)))
            .thenReturn(transition)
        handler.startHideAndRemoveTransition(wct, taskId = 1, taskToken)

        handler.onTransitionConsumed(transition, aborted = false, finishTransaction = null)

        val idleCaptor = argumentCaptor<Runnable>()
        verify(transitions).runOnIdle(idleCaptor.capture())

        val removeTransition = Binder()
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        whenever(transitions.startTransition(eq(TRANSIT_CLOSE), wctCaptor.capture(), eq(null)))
            .thenReturn(removeTransition)

        idleCaptor.firstValue.run()

        verify(transitions).startTransition(eq(TRANSIT_CLOSE), any(), eq(null))
        assertThat(
                wctCaptor.firstValue.hierarchyOps.any {
                    it.container == taskToken.asBinder() && it.type == HIERARCHY_OP_TYPE_REMOVE_TASK
                }
            )
            .isTrue()
    }

    @Test
    fun onTransitionConsumed_unknownTransition_doesNothing() {
        val transition = Binder()
        handler.onTransitionConsumed(transition, aborted = false, finishTransaction = null)
        verify(transitions, never()).runOnIdle(any())
    }

    private fun createFullscreenTask(
        taskId: Int,
        token: WindowContainerToken = mock<WindowContainerToken>(),
    ): RunningTaskInfo {
        return TestRunningTaskInfoBuilder()
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .build()
            .apply {
                this.taskId = taskId
                this.token = token
            }
    }
}
