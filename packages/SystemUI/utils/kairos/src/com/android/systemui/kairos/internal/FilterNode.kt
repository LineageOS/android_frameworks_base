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

import androidx.collection.ScatterSet
import com.android.systemui.kairos.internal.util.logDuration
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.NameData
import com.android.systemui.kairos.util.forceInit
import com.android.systemui.kairos.util.isPresent
import com.android.systemui.kairos.util.orElseGet
import com.android.systemui.kairos.util.plus

internal class FilterNode<A>(
    val nameData: NameData,
    val lifecycle: FilterLifecycle<A>,
    private val spec: FilterActivator<A>,
    private val predicate: EvalScope.(A) -> Boolean,
) : SchedulableNode, PushNode<A> {

    init {
        nameData.forceInit()
    }

    private val downstreamSet = DownstreamSet()
    lateinit var upstreamConnection: NodeConnection<A>
    private var epoch: Long = Long.MIN_VALUE

    override val isMarkedForEvaluation: Boolean
        get() = upstreamConnection.schedulerUpstream.isMarkedForEvaluation

    @Suppress("NOTHING_TO_INLINE")
    inline fun hasCurrentValue(evalScope: EvalScope): Boolean = evalScope.epoch == epoch

    override fun schedule(logIndent: Int, evalScope: EvalScope) {
        logDuration(logIndent, { "FilterNode.schedule" }) {
            val upstreamResult =
                logDuration({ "upstream.getPushEvent" }) {
                    upstreamConnection.getPushEvent(currentLogIndent, evalScope)
                }
            if (evalScope.predicate(upstreamResult)) {
                updateEpoch(evalScope)
                if (!scheduleAll(currentLogIndent, downstreamSet, evalScope)) {
                    evalScope.scheduleDeactivation(this@FilterNode)
                }
            }
        }
    }

    override fun adjustDirectUpstream(scheduler: Scheduler, oldDepth: Int, newDepth: Int) {
        downstreamSet.adjustDirectUpstream(scheduler, oldDepth, newDepth)
    }

    override fun moveIndirectUpstreamToDirect(
        scheduler: Scheduler,
        oldIndirectDepth: Int,
        oldIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        newDirectDepth: Int,
    ) {
        downstreamSet.moveIndirectUpstreamToDirect(
            scheduler,
            oldIndirectDepth,
            oldIndirectSet,
            newDirectDepth,
        )
    }

    override fun adjustIndirectUpstream(
        scheduler: Scheduler,
        oldDepth: Int,
        newDepth: Int,
        removals: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        additions: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        downstreamSet.adjustIndirectUpstream(scheduler, oldDepth, newDepth, removals, additions)
    }

    override fun moveDirectUpstreamToIndirect(
        scheduler: Scheduler,
        oldDirectDepth: Int,
        newIndirectDepth: Int,
        newIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        downstreamSet.moveDirectUpstreamToIndirect(
            scheduler,
            oldDirectDepth,
            newIndirectDepth,
            newIndirectSet,
        )
    }

    override fun removeIndirectUpstream(
        scheduler: Scheduler,
        depth: Int,
        indirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        lifecycle.lifecycleState = FilterLifecycleState.Dead
        downstreamSet.removeIndirectUpstream(scheduler, depth, indirectSet)
    }

    override fun removeDirectUpstream(scheduler: Scheduler, depth: Int) {
        lifecycle.lifecycleState = FilterLifecycleState.Dead
        downstreamSet.removeDirectUpstream(scheduler, depth)
    }

    fun updateEpoch(evalScope: EvalScope) {
        epoch = evalScope.epoch
    }

    override fun toString(): String = "${super.toString()}[$nameData]"

    override val depthTracker: DepthTracker
        get() = upstreamConnection.depthTracker

    override fun hasCurrentValue(logIndent: Int, evalScope: EvalScope): Boolean =
        hasCurrentValue(evalScope)

    override fun getPushEvent(logIndent: Int, evalScope: EvalScope): A =
        logDuration(logIndent, { "Filter.getPushEvent()" }) {
            upstreamConnection.getPushEvent(currentLogIndent, evalScope)
        }

    override fun addDownstream(downstream: SchedulableTarget) {
        downstreamSet.add(downstream)
    }

    override fun removeDownstream(downstream: SchedulableTarget) {
        downstreamSet.remove(downstream)
    }

    override fun removeDownstreamAndDeactivateIfNeeded(
        downstream: SchedulableTarget,
        evalScope: EvalScope,
    ) {
        removeDownstream(downstream)
        deactivateIfNeeded(evalScope)
    }

    override fun deactivateIfNeeded(evalScope: EvalScope) {
        if (downstreamSet.isEmpty()) {
            lifecycle.lifecycleState = FilterLifecycleState.Inactive(spec)
            upstreamConnection.removeDownstreamAndDeactivateIfNeeded(
                downstream = this,
                evalScope = evalScope,
            )
        }
    }

    override fun scheduleDeactivationIfNeeded(evalScope: EvalScope) {
        if (downstreamSet.isEmpty()) {
            evalScope.scheduleDeactivation(this)
        }
    }
}

internal class FilterActivator<A>(
    private val nameData: NameData,
    private val getUpstream: EvalScope.() -> EventsImpl<A>,
    private val predicate: EvalScope.(A) -> Boolean,
) {

    init {
        nameData.forceInit()
    }

    fun activate(
        evalScope: EvalScope,
        lifecycle: FilterLifecycle<A>,
    ): Triple<FilterNode<A>, EvalStatus, (() -> Unit)?>? {
        val filter = FilterNode(nameData, lifecycle, this, predicate)
        return evalScope.getUpstream().activate(evalScope, filter)?.let {
            (conn, evalStatus, postWork) ->
            filter.apply {
                upstreamConnection = conn
                if (
                    evalStatus == EvalStatus.HasResult &&
                        evalScope.predicate(conn.getPushEvent(logIndent = 0, evalScope))
                ) {
                    updateEpoch(evalScope)
                }
            }
            val status =
                when {
                    filter.hasCurrentValue(evalScope) -> EvalStatus.HasResult
                    evalStatus == EvalStatus.Pending -> EvalStatus.Pending
                    else -> EvalStatus.None
                }
            Triple(filter, status, postWork)
        }
    }

    override fun toString(): String = "${super.toString()}[$nameData]"
}

internal class FilterLifecycle<A>(
    val nameData: NameData,
    var lifecycleState: FilterLifecycleState<A>,
) : EventsImpl<A> {

    init {
        nameData.forceInit()
    }

    private var midActivation: SchedulableTarget? = null

    override fun activate(
        evalScope: EvalScope,
        downstream: SchedulableTarget,
    ): ActivationResult<A>? =
        when (val state = lifecycleState) {
            is FilterLifecycleState.Dead -> {
                null
            }

            is FilterLifecycleState.Active -> {
                state.node.addDownstream(downstream)
                val status =
                    when {
                        state.node.hasCurrentValue(evalScope) -> EvalStatus.HasResult
                        state.node.isMarkedForEvaluation -> EvalStatus.Pending
                        else -> EvalStatus.None
                    }
                ActivationResult(
                    connection = NodeConnection(state.node, state.node),
                    evalStatus = status,
                    followUpWork = null,
                )
            }

            is FilterLifecycleState.Inactive -> {
                check(midActivation == null) {
                    "Cannot connect $downstream to FilterNode $nameData: mid-activation with $midActivation"
                }
                midActivation = downstream
                state.spec
                    .activate(evalScope, this@FilterLifecycle)
                    .also { result ->
                        midActivation = null
                        lifecycleState =
                            if (result == null) {
                                FilterLifecycleState.Dead
                            } else {
                                FilterLifecycleState.Active(result.first)
                            }
                    }
                    ?.let { (filterNode, evalStatus, postWork) ->
                        filterNode.addDownstream(downstream)
                        ActivationResult(
                            connection = NodeConnection(filterNode, filterNode),
                            evalStatus = evalStatus,
                            followUpWork = postWork,
                        )
                    }
            }
        }

    override fun toString(): String = "${super.toString()}[$nameData]"
}

internal sealed interface FilterLifecycleState<out A> {
    class Inactive<A>(val spec: FilterActivator<A>) : FilterLifecycleState<A> {
        override fun toString(): String = "Inactive"
    }

    class Active<A>(val node: FilterNode<A>) : FilterLifecycleState<A> {
        override fun toString(): String = "Active(node=$node)"
    }

    data object Dead : FilterLifecycleState<Nothing>
}

internal fun <A> filterPresentImpl(
    nameData: NameData,
    getPulse: EvalScope.() -> EventsImpl<Maybe<A>>,
): EventsImpl<A> {
    val filter = filterImpl(nameData, getPulse) { ma -> ma.isPresent() }
    return mapImpl({ filter }, nameData + "fromMaybe") { ma, _ ->
        ma.orElseGet { error("unexpected missing filter result") }
    }
}

internal fun <A> filterImpl(
    nameData: NameData,
    getPulse: EvalScope.() -> EventsImpl<A>,
    predicate: EvalScope.(A) -> Boolean,
): EventsImpl<A> =
    FilterLifecycle(
        nameData,
        FilterLifecycleState.Inactive(FilterActivator(nameData, getPulse, predicate)),
    )

internal fun <A> EventsImpl<A>.demuxed(name: NameData) = filterImpl(name, { this@demuxed }) { true }
