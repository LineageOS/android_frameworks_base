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
package com.android.wm.shell.transition

import android.os.Binder
import android.os.IBinder
import android.os.Looper
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.testing.wm.util.StubTransaction
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.TestTimelineHandler
import com.android.wm.shell.TestTimelineShellExecutor
import java.util.function.Supplier
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Utility/Helpers for tests that interface with the mixpatcher transition backend. Uses the real
 * Mixpatcher implementation (available via [mixpatcher]) and exposes some of the protected
 * functionality for test usage and mocks-out the legacy part of the Transition backend.
 *
 * Typical flow would be to either let something call [Transitions.startTransition]/
 * [Transitions.startMixpatcherTransition] or call [startTransition] here and then access the
 * arguments via [wmStartedTransitions].
 *
 * Then use [callTransitionReady] to simulate the transition coming back from WM. Then use [flush]
 * if any of the planners/anims post.
 *
 * This implements a "default" planner which will take everything that wasn't claimed and surface
 * the latest set of unclaimed containers in [unclaimedContainers]
 *
 * [wmFinishedTransitions] should contain animation impls which have finished.
 *
 * Both [wmStartedTransitions] and [wmFinishedTransitions] can be cleared directly.
 */
class TestTransitionMixpatcher {
    val organizer = mock<ShellTaskOrganizer>()
    val transitions = mock<Transitions>()

    val mainExecutor = TestTimelineShellExecutor()
    val mixpatcher = TransitionMixpatcher(organizer, mainExecutor)
    val wmFinishedTransitions = ArrayList<IBinder>()
    val wmStartedTransitions = ArrayList<WMTransition>()
    val mainHandler = TestTimelineHandler(Looper.getMainLooper())
    val unclaimedContainers = ArrayList<WindowContainerToken>()

    constructor() {
        whenever(organizer.startNewTransition(anyInt(), anyOrNull())).thenAnswer { Binder() }
        whenever(organizer.finishTransition(any(), anyOrNull())).thenAnswer { invocation ->
            wmFinishedTransitions.add(invocation.getArgument<IBinder?>(0)!!)
        }
        whenever(transitions.addPlanner(any())).thenAnswer { invocation ->
            mixpatcher.mPlanners.add(invocation.getArgument(0))
        }
        whenever(transitions.startMixpatcherTransition(any(), any(), anyOrNull())).thenAnswer {
            invocation ->
            startTransition(
                null,
                invocation.getArgument(0),
                invocation.getArgument(1),
                invocation.getArgument<List<ITransitionPlanner>?>(2),
            )
        }
        mainExecutor.mIsCurrentThread = true
        mixpatcher.mTransactionSupplier = Supplier { StubTransaction() }
        mixpatcher.mPlanners.add(TestDefaultPlanner())
    }

    /** Pass-through to add a planner to this mixpatcher. @see [Transitions.addPlanner]. */
    fun addPlanner(planner: ITransitionPlanner) {
        mixpatcher.mPlanners.add(planner)
    }

    /** Starts a mixpatcher transition (and records information about it for later assertions). */
    fun startTransition(
        transition: IBinder?,
        @WindowManager.TransitionType type: Int,
        wct: WindowContainerTransaction?,
        interest: List<ITransitionPlanner>?,
    ): IBinder {
        val wmTransit = WMTransition(type, wct, interest)
        wmStartedTransitions.add(wmTransit)
        val token = mixpatcher.startTransition(transition, type, wct, interest)
        wmTransit.token = token
        return token
    }

    /** Simulate a transition becoming ready in WM and being sent back. */
    fun callTransitionReady(transition: IBinder, info: TransitionInfo) {
        mixpatcher.onTransitionReady(transition, info, StubTransaction(), StubTransaction())
    }

    /** Flush the executor to clear out posted work. */
    fun flush() {
        mainExecutor.flushAll()
    }

    data class WMTransition(
        val type: Int,
        val wct: WindowContainerTransaction?,
        val interest: List<ITransitionPlanner>? = null,
    ) {
        lateinit var token: IBinder
    }

    class TestDefaultAnim : ITransitionAnimation {
        var mFinishCB: ITransitionAnimation.IFinishedCallback? = null

        fun finishNow() {
            mFinishCB!!.onFinished(null /* finishT */)
        }

        override fun detach(
            containers: MutableList<WindowContainerToken?>,
            startTransaction: SurfaceControl.Transaction,
        ): DetachResult {
            throw IllegalStateException("anim should have finished immediately")
        }

        override fun end() {
            finishNow()
        }

        override fun start(
            info: TransitionInfo,
            from: MutableList<WindowAnimationState?>,
            onFinished: ITransitionAnimation.IFinishedCallback,
        ) {
            mFinishCB = onFinished
            finishNow()
        }

        override fun getDebugName(): String {
            return "TestDefault:" + hashCode()
        }
    }

    inner class TestDefaultPlanner : ITransitionPlanner {
        override fun plan(
            plan: AnimationPlan,
            fullInfo: TransitionInfo,
            transition: IBinder,
            info: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
        ) {
            unclaimedContainers.clear()
            if (info.changes.isEmpty()) return
            val anim = TestDefaultAnim()
            info.changes.forEach {
                plan.setAnimation(it.container!!, anim)
                unclaimedContainers.add(it.container!!)
            }
        }

        override fun getDebugName(): String {
            return "TestDefault:" + hashCode()
        }
    }
}
