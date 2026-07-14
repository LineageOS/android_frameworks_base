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

package com.android.wm.shell.desktopmode

import android.os.Binder
import android.testing.AndroidTestingRunner
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidTestingRunner::class)
class OverviewToDesktopTransitionObserverTest : ShellTestCase() {

    @Mock private lateinit var transitions: Transitions

    @Mock private lateinit var moveToDesktopCallback: IMoveToDesktopCallback
    @Mock private lateinit var moveToDeskCallback: IMoveToDeskCallback

    private val testExecutor = mock<ShellExecutor>()
    private lateinit var shellInit: ShellInit
    private lateinit var transitionObserver: OverviewToDesktopTransitionObserver
    private val token = Binder()

    @Before
    fun setup() {
        shellInit = spy(ShellInit(testExecutor))
        transitionObserver = OverviewToDesktopTransitionObserver(transitions, shellInit)
    }

    @Test
    fun moveToDesktop_onTransitionEnd_invokesCallback() {
        transitionObserver.addPendingOverviewTransition(token, moveToDesktopCallback)

        transitionObserver.onTransitionFinished(token, false)

        verify(moveToDesktopCallback).onTaskMovedToDesktop()
    }

    @Test
    fun moveToDesk_onTransitionEnd_invokesCallbackWithSuccess() {
        val minimizedTaskIds = intArrayOf(1, 2)
        transitionObserver.addPendingMoveToDeskTransition(
            token,
            moveToDeskCallback,
            minimizedTaskIds,
        )

        transitionObserver.onTransitionFinished(token, false)

        val captor = argumentCaptor<MoveToDeskResult>()
        verify(moveToDeskCallback).onMoveToDeskResult(captor.capture())
        val result = captor.firstValue
        assertEquals(MoveToDeskResultType.SUCCESS, result.type)
        assertArrayEquals(minimizedTaskIds, result.minimizedTaskIds)
    }

    @Test
    fun moveToDesk_onTransitionEnd_aborted_invokesCallbackWithSuccess() {
        val minimizedTaskIds = intArrayOf()
        transitionObserver.addPendingMoveToDeskTransition(
            token,
            moveToDeskCallback,
            minimizedTaskIds,
        )

        transitionObserver.onTransitionFinished(token, true)

        val captor = argumentCaptor<MoveToDeskResult>()
        verify(moveToDeskCallback).onMoveToDeskResult(captor.capture())
        val result = captor.firstValue
        assertEquals(MoveToDeskResultType.SUCCESS, result.type)
        assertArrayEquals(minimizedTaskIds, result.minimizedTaskIds)
    }

    @Test
    fun moveToDesktop_onTransitionMerged_invokesCallbackOnPlayingTransitionFinished() {
        transitionObserver.addPendingOverviewTransition(token, moveToDesktopCallback)
        val playingToken = Binder()

        transitionObserver.onTransitionMerged(token, playingToken)

        // Verify callback is not invoked immediately on merge
        verifyNoMoreInteractions(moveToDesktopCallback)

        // Verify callback is invoked when the playing transition finishes
        transitionObserver.onTransitionFinished(playingToken, false)
        verify(moveToDesktopCallback).onTaskMovedToDesktop()
    }

    @Test
    fun moveToDesk_onTransitionMerged_invokesCallbackWithSuccessOnPlayingTransitionFinished() {
        val minimizedTaskIds = intArrayOf(1, 2)
        transitionObserver.addPendingMoveToDeskTransition(
            token,
            moveToDeskCallback,
            minimizedTaskIds,
        )
        val playingToken = Binder()

        transitionObserver.onTransitionMerged(token, playingToken)

        // Verify callback is not invoked immediately on merge
        verifyNoMoreInteractions(moveToDeskCallback)

        // Verify callback is invoked when the playing transition finishes
        transitionObserver.onTransitionFinished(playingToken, false)

        val captor = argumentCaptor<MoveToDeskResult>()
        verify(moveToDeskCallback).onMoveToDeskResult(captor.capture())
        val result = captor.firstValue
        assertEquals(MoveToDeskResultType.SUCCESS, result.type)
        assertArrayEquals(minimizedTaskIds, result.minimizedTaskIds)
    }

    @Test
    fun transitionMerged_onlyInvokesCallbackOnce() {
        transitionObserver.addPendingOverviewTransition(token, moveToDesktopCallback)
        val playingToken = Binder()

        // Merge the transition
        transitionObserver.onTransitionMerged(token, playingToken)
        // Verify callback is NOT invoked on merge
        verify(moveToDesktopCallback, times(0)).onTaskMovedToDesktop()

        // Finish the playing transition
        transitionObserver.onTransitionFinished(playingToken, false)
        // Verify callback IS invoked now
        verify(moveToDesktopCallback, times(1)).onTaskMovedToDesktop()

        // Finish the merged transition (should be a no-op as it was removed)
        transitionObserver.onTransitionFinished(token, false)

        // Verify no more interactions occurred (wasn't called a second time)
        verifyNoMoreInteractions(moveToDesktopCallback)
    }

    @Test
    fun transitionMerged_multipleCallbacks_invokesAllCallbacks() {
        val token1 = Binder()
        val token2 = Binder()
        val callback1 = mock<IMoveToDesktopCallback>()
        val callback2 = mock<IMoveToDesktopCallback>()

        transitionObserver.addPendingOverviewTransition(token1, callback1)
        transitionObserver.addPendingOverviewTransition(token2, callback2)

        val playingToken = Binder()

        transitionObserver.onTransitionMerged(token1, playingToken)
        transitionObserver.onTransitionMerged(token2, playingToken)

        transitionObserver.onTransitionFinished(playingToken, false)

        verify(callback1).onTaskMovedToDesktop()
        verify(callback2).onTaskMovedToDesktop()
    }

    @Test
    fun moveToDesk_transitionMerged_multipleCallbacks_invokesAllCallbacks() {
        val token1 = Binder()
        val token2 = Binder()
        val callback1 = mock<IMoveToDeskCallback>()
        val callback2 = mock<IMoveToDeskCallback>()

        transitionObserver.addPendingMoveToDeskTransition(token1, callback1, intArrayOf(1))
        transitionObserver.addPendingMoveToDeskTransition(token2, callback2, intArrayOf(2))

        val playingToken = Binder()

        transitionObserver.onTransitionMerged(token1, playingToken)
        transitionObserver.onTransitionMerged(token2, playingToken)

        transitionObserver.onTransitionFinished(playingToken, false)

        val captor1 = argumentCaptor<MoveToDeskResult>()
        verify(callback1).onMoveToDeskResult(captor1.capture())
        assertEquals(1, captor1.firstValue.minimizedTaskIds[0])

        val captor2 = argumentCaptor<MoveToDeskResult>()
        verify(callback2).onMoveToDeskResult(captor2.capture())
        assertEquals(2, captor2.firstValue.minimizedTaskIds[0])
    }
}
