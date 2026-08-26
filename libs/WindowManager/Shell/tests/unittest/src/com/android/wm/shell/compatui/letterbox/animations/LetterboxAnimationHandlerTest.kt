/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.wm.shell.compatui.letterbox.animations

import android.graphics.Point
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.TransitionInfoTestInputBuilder
import com.android.window.flags.Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.compatui.letterbox.MixedLetterboxController
import com.android.wm.shell.compatui.letterbox.events.LetterboxState
import com.android.wm.shell.compatui.letterbox.getTransactionMock
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TRANSIT_MOVE_LETTERBOX_REACHABILITY
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

/**
 * Tests for [LetterboxAnimationHandler].
 *
 * Build/Install/Run: atest WMShellUnitTests:LetterboxAnimationHandlerTest
 */
@RunWith(AndroidTestingRunner::class)
@SmallTest
class LetterboxAnimationHandlerTest : ShellTestCase() {

    private val testExecutor = TestShellExecutor()
    private val shellInit = ShellInit(testExecutor)
    private val transitions = mock<Transitions>()
    private val mixedLetterboxController = mock<MixedLetterboxController>()
    private val letterboxState = LetterboxState()
    private val transaction = getTransactionMock()
    private val transactionSupplier =
        mock<TransactionSupplier> { on { get() } doReturn transaction }

    private lateinit var handler: LetterboxAnimationHandler

    @Before
    fun setUp() {
        handler =
            LetterboxAnimationHandler(
                shellInit,
                transitions,
                testExecutor,
                transactionSupplier,
                { mixedLetterboxController },
                letterboxState,
            )
        shellInit.init()
    }

    @Test
    fun `when initialized handler is registered to transitions`() {
        verify(transitions).addHandler(handler)
    }

    @Test
    fun `handleRequest always returns null`() {
        assertNull(handler.handleRequest(mock(), mock()))
    }

    @Test
    fun `startAnimation returns false if transit type is not reachability`() {
        val info =
            createTransitionInfo(type = TRANSIT_OPEN) { addChange { activityTransitionInfo {} } }
        val animates = handler.startAnimation(mock(), info, transaction, transaction, mock())
        assertFalse(animates)
    }

    @Test
    fun `startAnimation returns false if changes is empty`() {
        val info = createTransitionInfo(type = TRANSIT_MOVE_LETTERBOX_REACHABILITY)
        val animates = handler.startAnimation(mock(), info, transaction, transaction, mock())
        assertFalse(animates)
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `startAnimation returns false if no activity change when flag enabled`() {
        val info =
            createTransitionInfo(type = TRANSIT_MOVE_LETTERBOX_REACHABILITY) {
                addChange { runningTaskInfo { ti -> ti.appCompatTaskInfo.setIsLeafTask(true) } }
            }
        val animates = handler.startAnimation(mock(), info, transaction, transaction, mock())
        assertFalse(animates)
    }

    @Test
    @EnableFlags(FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    fun `startAnimation filters changes to select activity change when flag enabled`() {
        letterboxState.lastInputSourceId = 1
        val startBounds = Rect(0, 0, 100, 200)
        val endOffset = Point(50, 0)
        val info =
            createTransitionInfo(type = TRANSIT_MOVE_LETTERBOX_REACHABILITY) {
                // Task change at index 0 (non-activity change)
                addChange { runningTaskInfo { ti -> ti.appCompatTaskInfo.setIsLeafTask(true) } }
                // Activity change at index 1
                addChange {
                        endAbsBounds = startBounds
                        endRelOffset = endOffset
                        activityTransitionInfo {}
                    }
                    .apply { this.startAbsBounds.set(startBounds) }
            }

        val animates = handler.startAnimation(mock(), info, transaction, transaction, mock())
        assertTrue(animates)
        verify(mixedLetterboxController)
            .updateLetterboxSurfaceBounds(
                any(),
                eq(transaction),
                any(),
                eq(startBounds),
                eq(Point(startBounds.left, startBounds.top)),
            )
    }

    @Test
    fun `startAnimation returns false if activity change offset has not changed`() {
        letterboxState.lastInputSourceId = 1
        val startBounds = Rect(10, 20, 100, 200)
        val endOffset = Point(10, 20)
        val info =
            createTransitionInfo(type = TRANSIT_MOVE_LETTERBOX_REACHABILITY) {
                addChange { runningTaskInfo { ti -> ti.appCompatTaskInfo.setIsLeafTask(true) } }
                addChange {
                        endAbsBounds = startBounds
                        endRelOffset = endOffset
                        activityTransitionInfo {}
                    }
                    .apply { this.startAbsBounds.set(startBounds) }
            }

        val animates = handler.startAnimation(mock(), info, transaction, transaction, mock())
        assertFalse(animates)
        verify(mixedLetterboxController, never())
            .updateLetterboxSurfaceBounds(any(), any(), any(), any(), any())
    }

    private fun createTransitionInfo(
        type: Int = TRANSIT_MOVE_LETTERBOX_REACHABILITY,
        builder: TransitionInfoTestInputBuilder.() -> Unit = {},
    ): TransitionInfo {
        val input = TransitionInfoTestInputBuilder()
        input.type = type
        input.builder()
        return input.build()
    }
}
