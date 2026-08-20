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

package com.android.systemui.kairos.internal

import com.android.systemui.kairos.internal.util.logDuration
import com.android.systemui.kairos.util.NameData
import com.android.systemui.kairos.util.forceInit
import java.util.concurrent.atomic.AtomicBoolean

internal class InputNode<A>(
    val nameData: NameData,
    private val activate: EvalScope.() -> Unit = {},
    private val deactivate: EvalScope.() -> Unit = {},
) : PushNode<A> {

    init {
        nameData.forceInit()
    }

    private val downstreamSet = DownstreamSet()
    val activated = AtomicBoolean(false)

    private val transactionCache = TransactionCache<A>()
    private val epoch
        get() = transactionCache.epoch

    override val depthTracker: DepthTracker
        get() = InputTracker

    override val isMarkedForEvaluation: Boolean
        get() = false

    override fun hasCurrentValue(logIndent: Int, evalScope: EvalScope): Boolean =
        epoch == evalScope.epoch

    fun visit(evalScope: EvalScope, value: A) {
        transactionCache.put(evalScope, value)
        if (!scheduleAll(0, downstreamSet, evalScope)) {
            evalScope.scheduleDeactivation(this@InputNode)
        }
    }

    override fun removeDownstream(downstream: SchedulableTarget) {
        downstreamSet.remove(downstream)
    }

    override fun deactivateIfNeeded(evalScope: EvalScope) {
        if (downstreamSet.isEmpty() && activated.getAndSet(false)) {
            deactivate(evalScope)
        }
    }

    override fun scheduleDeactivationIfNeeded(evalScope: EvalScope) {
        if (downstreamSet.isEmpty()) {
            evalScope.scheduleDeactivation(this)
        }
    }

    override fun addDownstream(downstream: SchedulableTarget) {
        downstreamSet.add(downstream)
    }

    fun addDownstreamAndActivateIfNeeded(downstream: SchedulableTarget, evalScope: EvalScope) {
        val needsActivation = run {
            val wasEmpty = downstreamSet.isEmpty()
            downstreamSet.add(downstream)
            wasEmpty && !activated.getAndSet(true)
        }
        if (needsActivation) {
            activate(evalScope)
        }
    }

    override fun removeDownstreamAndDeactivateIfNeeded(
        downstream: SchedulableTarget,
        evalScope: EvalScope,
    ) {
        removeDownstream(downstream)
        deactivateIfNeeded(evalScope)
    }

    override fun getPushEvent(logIndent: Int, evalScope: EvalScope): A =
        logDuration(logIndent, { "Input.getPushEvent" }, false) {
            transactionCache.getCurrentValue(evalScope)
        }

    override fun toString(): String = "${super.toString()}[$nameData]"
}

internal fun <A> InputNode<A>.activated(): EventsImpl<A> {
    val input = this@activated
    val connection = NodeConnection(input, input)
    return EventsImplCheap { downstream ->
        addDownstreamAndActivateIfNeeded(downstream, evalScope = this)
        ActivationResult(
            connection = connection,
            evalStatus =
                if (input.hasCurrentValue(0, evalScope = this)) {
                    EvalStatus.HasResult
                } else {
                    EvalStatus.None
                },
            followUpWork = null,
        )
    }
}

internal data object AlwaysNode : PushNode<Unit> {

    override val isMarkedForEvaluation: Boolean
        get() = false

    override val depthTracker
        get() = InputTracker

    override fun hasCurrentValue(logIndent: Int, evalScope: EvalScope): Boolean = true

    override fun removeDownstream(downstream: SchedulableTarget) {}

    override fun deactivateIfNeeded(evalScope: EvalScope) {}

    override fun scheduleDeactivationIfNeeded(evalScope: EvalScope) {}

    override fun addDownstream(downstream: SchedulableTarget) {}

    override fun removeDownstreamAndDeactivateIfNeeded(
        downstream: SchedulableTarget,
        evalScope: EvalScope,
    ) {}

    override fun getPushEvent(logIndent: Int, evalScope: EvalScope) = Unit
}
