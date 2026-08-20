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
import com.android.systemui.kairos.internal.store.FastIterable
import com.android.systemui.kairos.internal.store.MutableMapK
import com.android.systemui.kairos.internal.store.SingletonMapK
import com.android.systemui.kairos.internal.store.asSingletonMapK
import com.android.systemui.kairos.internal.store.isNotEmpty
import com.android.systemui.kairos.internal.store.singletonMapKOf
import com.android.systemui.kairos.internal.util.fastForEach
import com.android.systemui.kairos.internal.util.hashString
import com.android.systemui.kairos.internal.util.logDuration
import com.android.systemui.kairos.util.NameData
import com.android.systemui.kairos.util.forceInit
import com.android.systemui.kairos.util.plus

internal class MuxPromptNode<W, K, V, R>(
    nameData: NameData,
    lifecycle: MuxLifecycle<W, K, V, R>,
    private val spec: MuxActivator<W, K, V, R>,
    private val combiner: EvalScope.(MuxResult<W, K, V>) -> R,
) : MuxNode<W, K, V, R>(nameData, lifecycle) {

    var patchData: FastIterable<K, EventsImpl<V>?>? = null
    var patches: PatchNode? = null

    override fun visit(logIndent: Int, evalScope: EvalScope) {
        if (lifecycle.lifecycleState is MuxLifecycleState.Dead) return
        logDuration(logIndent, { "MuxPrompt.visit" }) {
            val patch: FastIterable<K, EventsImpl<V>?>? = patchData
            patchData = null

            // If there's a patch, process it.
            patch?.let {
                val needsReschedule = processPatch(patch, evalScope)
                // We may need to reschedule if newly-switched-in nodes have not yet been visited
                // within this transaction.
                val depthIncreased = depthTracker.dirty_depthIncreased()
                if (needsReschedule || depthIncreased) {
                    if (depthIncreased) {
                        depthTracker.schedule(evalScope.compactor, this@MuxPromptNode)
                    }
                    schedule(evalScope)
                    return
                }
            }

            // If we don't need to reschedule, or there wasn't a patch at all, then we proceed
            // with merging pre-switch and post-switch results
            adjustDownstreamDepths(evalScope)
            if (upstreamData.isNotEmpty()) {
                check(epoch < evalScope.epoch) {
                    "${this@MuxPromptNode} unexpectedly visited multiple times in transaction $epoch"
                }
                val results = evalScope.combiner(upstreamData)
                upstreamData.clear()
                transactionCache.put(evalScope, results)
                downstream?.schedule(currentLogIndent, evalScope)
            }
        }
    }

    // side-effect: this will populate `upstreamData` with any immediately available results
    private fun processPatch(
        patch: FastIterable<K, EventsImpl<V>?>,
        evalScope: EvalScope,
    ): Boolean {
        var needsReschedule = false
        // We have a patch, process additions/updates and removals
        val adds = mutableListOf<Pair<K, EventsImpl<V>>>()
        val removes = mutableListOf<K>()
        patch.forEach { k, newUpstream ->
            when (newUpstream) {
                null -> removes.add(k)
                else -> adds.add(k to newUpstream)
            }
        }

        val severed = mutableListOf<NodeConnection<*>>()

        // remove and sever
        removes.fastForEach { k ->
            switchedIn.remove(k)?.let { branchNode: BranchNode ->
                val conn: NodeConnection<V> = branchNode.upstream
                severed.add(conn)
                conn.removeDownstream(downstream = branchNode)
                if (conn.depthTracker.snapshotIsDirect) {
                    depthTracker.removeDirectUpstream(conn.depthTracker.snapshotDirectDepth)
                } else {
                    depthTracker.removeIndirectUpstream(conn.depthTracker.snapshotIndirectDepth)
                    depthTracker.updateIndirectRoots(
                        removals = conn.depthTracker.snapshotIndirectRoots
                    )
                }
            }
        }

        // add or replace
        adds.fastForEach { (k, newUpstream: EventsImpl<V>) ->
            // remove old and sever, if present
            switchedIn.remove(k)?.let { oldBranch: BranchNode ->
                val conn: NodeConnection<V> = oldBranch.upstream
                severed.add(conn)
                conn.removeDownstream(downstream = oldBranch)
                if (conn.depthTracker.snapshotIsDirect) {
                    depthTracker.removeDirectUpstream(conn.depthTracker.snapshotDirectDepth)
                } else {
                    depthTracker.removeIndirectUpstream(conn.depthTracker.snapshotIndirectDepth)
                    depthTracker.updateIndirectRoots(
                        removals = conn.depthTracker.snapshotIndirectRoots
                    )
                }
            }

            // add new
            val newBranch = BranchNode(k)
            newUpstream.activate(evalScope, newBranch)?.let { (conn, evalStatus, postWork) ->
                newBranch.upstream = conn
                postWork?.invoke()
                switchedIn[k] = newBranch
                when (evalStatus) {
                    EvalStatus.HasResult -> {
                        upstreamData[k] = newBranch.upstream.directUpstream
                    }
                    EvalStatus.Pending -> {
                        needsReschedule = true
                    }
                    EvalStatus.None -> {
                        if (
                            conn.depthTracker.snapshotIsDirect &&
                                conn.depthTracker.snapshotDirectDepth >=
                                    depthTracker.snapshotDirectDepth
                        ) {
                            needsReschedule = true
                        }
                    }
                }
                val branchDepthTracker = newBranch.upstream.depthTracker
                if (branchDepthTracker.snapshotIsDirect) {
                    depthTracker.addDirectUpstream(
                        oldDepth = -1,
                        newDepth = branchDepthTracker.snapshotDirectDepth,
                    )
                } else {
                    depthTracker.addIndirectUpstream(
                        oldDepth = -1,
                        newDepth = branchDepthTracker.snapshotIndirectDepth,
                    )
                    depthTracker.updateIndirectRoots(
                        additions = branchDepthTracker.snapshotIndirectRoots,
                        butNot = null,
                    )
                }
            }
        }

        severed.fastForEach { it.scheduleDeactivationIfNeeded(evalScope) }

        return needsReschedule
    }

    private fun adjustDownstreamDepths(evalScope: EvalScope) {
        if (depthTracker.dirty_depthIncreased()) {
            // schedule downstream nodes on the compaction scheduler; this scheduler is drained at
            // the end of this eval depth, so that all depth increases are applied before we advance
            // the eval step
            depthTracker.schedule(evalScope.compactor, node = this@MuxPromptNode)
        } else if (depthTracker.isDirty()) {
            // schedule downstream nodes on the eval scheduler; this is more efficient and is only
            // safe if the depth hasn't increased
            depthTracker.applyChanges(
                evalScope,
                evalScope.scheduler,
                downstream,
                owner = this@MuxPromptNode,
            )
        }
    }

    override fun doDeactivate(evalScope: EvalScope) {
        // Update lifecycle
        if (lifecycle.lifecycleState !is MuxLifecycleState.Active) return
        lifecycle.lifecycleState = MuxLifecycleState.Inactive(spec)
        // Process branch nodes
        switchedIn.forEach { _, branchNode ->
            branchNode.upstream.removeDownstreamAndDeactivateIfNeeded(
                downstream = branchNode,
                evalScope = evalScope,
            )
        }
        // Process patch node
        patches?.let { patches ->
            patches.upstream.removeDownstreamAndDeactivateIfNeeded(
                downstream = patches,
                evalScope = evalScope,
            )
        }
    }

    fun removeIndirectPatchNode(
        scheduler: Scheduler,
        oldDepth: Int,
        indirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        patches = null
        if (
            depthTracker.removeIndirectUpstream(oldDepth) or
                depthTracker.updateIndirectRoots(removals = indirectSet)
        ) {
            depthTracker.schedule(scheduler, this)
        }
    }

    fun removeDirectPatchNode(scheduler: Scheduler, depth: Int) {
        patches = null
        if (depthTracker.removeDirectUpstream(depth)) {
            depthTracker.schedule(scheduler, this)
        }
    }

    override fun toString(): String = "${this::class.simpleName}@$hashString[$nameData]"

    inner class PatchNode : SchedulableNode {

        lateinit var upstream: NodeConnection<FastIterable<K, EventsImpl<V>?>>

        override fun schedule(logIndent: Int, evalScope: EvalScope) {
            logDuration(logIndent, { "MuxPromptPatchNode.schedule" }) {
                patchData = upstream.getPushEvent(currentLogIndent, evalScope)
                this@MuxPromptNode.schedule(evalScope)
            }
        }

        override fun adjustDirectUpstream(scheduler: Scheduler, oldDepth: Int, newDepth: Int) {
            this@MuxPromptNode.adjustDirectUpstream(scheduler, oldDepth, newDepth)
        }

        override fun moveIndirectUpstreamToDirect(
            scheduler: Scheduler,
            oldIndirectDepth: Int,
            oldIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
            newDirectDepth: Int,
        ) {
            this@MuxPromptNode.moveIndirectUpstreamToDirect(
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
            this@MuxPromptNode.adjustIndirectUpstream(
                scheduler,
                oldDepth,
                newDepth,
                removals,
                additions,
            )
        }

        override fun moveDirectUpstreamToIndirect(
            scheduler: Scheduler,
            oldDirectDepth: Int,
            newIndirectDepth: Int,
            newIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        ) {
            this@MuxPromptNode.moveDirectUpstreamToIndirect(
                scheduler,
                oldDirectDepth,
                newIndirectDepth,
                newIndirectSet,
            )
        }

        override fun removeDirectUpstream(scheduler: Scheduler, depth: Int) {
            this@MuxPromptNode.removeDirectPatchNode(scheduler, depth)
        }

        override fun removeIndirectUpstream(
            scheduler: Scheduler,
            depth: Int,
            indirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        ) {
            this@MuxPromptNode.removeIndirectPatchNode(scheduler, depth, indirectSet)
        }
    }
}

internal inline fun <A> switchPromptImplSingle(
    nameData: NameData,
    crossinline getStorage: EvalScope.() -> EventsImpl<A>,
    noinline getPatches: EvalScope.() -> EventsImpl<EventsImpl<A>>,
): EventsImpl<A> {
    val patches =
        mapImpl(getPatches, nameData + "patches") { newEvents, _ -> singletonMapKOf(newEvents) }
    val switchPromptImpl =
        switchPromptImpl(
            nameData,
            getStorage = { singletonMapKOf(getStorage()) },
            getPatches = { patches },
            storeFactory = SingletonMapK.Factory,
        ) { singletonMap ->
            singletonMap.asSingletonMapK().getValue(Unit)
        }
    val resultName = nameData + "getResult"
    return mapImpl({ switchPromptImpl }, resultName) { node, logIndent ->
        node.getPushEvent(logIndent, this)
    }
}

internal fun <W, K, V, R> switchPromptImpl(
    nameData: NameData,
    getStorage: EvalScope.() -> FastIterable<K, EventsImpl<V>>,
    getPatches: EvalScope.() -> EventsImpl<FastIterable<K, EventsImpl<V>?>>,
    storeFactory: MutableMapK.Factory<W, K>,
    combiner: EvalScope.(MuxResult<W, K, V>) -> R,
): EventsImpl<R> =
    MuxLifecycle(MuxPromptActivator(nameData, getStorage, storeFactory, getPatches, combiner))

private class MuxPromptActivator<W, K, V, R>(
    private val nameData: NameData,
    private val getStorage: EvalScope.() -> FastIterable<K, EventsImpl<V>>,
    private val storeFactory: MutableMapK.Factory<W, K>,
    private val getPatches: EvalScope.() -> EventsImpl<FastIterable<K, EventsImpl<V>?>>,
    private val combiner: EvalScope.(MuxResult<W, K, V>) -> R,
) : MuxActivator<W, K, V, R> {

    init {
        nameData.forceInit()
    }

    override fun activate(
        evalScope: EvalScope,
        lifecycle: MuxLifecycle<W, K, V, R>,
    ): Triple<MuxNode<W, K, V, R>, EvalStatus, (() -> Boolean)?>? {
        // Initialize mux node and switched-in connections.
        val movingNode = MuxPromptNode(nameData, lifecycle, this, combiner)
        var hasUpstreamPending = false
        val postWork: (() -> Boolean)? = movingNode.run {
            val (pending, work) = initializeUpstream(evalScope, getStorage, storeFactory)
            hasUpstreamPending = pending
            // Setup patches connection
            val patchNode = PatchNode()
            val moreWork =
                getPatches(evalScope)
                    .activate(evalScope = evalScope, downstream = patchNode)
                    ?.let { (conn, patchesEvalStatus, postWork) ->
                        if (patchesEvalStatus == EvalStatus.Pending) {
                            hasUpstreamPending = true
                        }
                        patchNode.upstream = conn
                        patches = patchNode
                        if (patchesEvalStatus == EvalStatus.HasResult) {
                            patchData = conn.getPushEvent(0, evalScope)
                        }
                        postWork
                    }
            // Update depth based on all initial switched-in nodes.
            initializeDepth()
            // Update depth based on patches node.
            patches?.upstream?.let { conn ->
                if (conn.depthTracker.snapshotIsDirect) {
                    depthTracker.addDirectUpstream(
                        oldDepth = -1,
                        newDepth = conn.depthTracker.snapshotDirectDepth,
                    )
                } else {
                    depthTracker.addIndirectUpstream(
                        oldDepth = -1,
                        newDepth = conn.depthTracker.snapshotIndirectDepth,
                    )
                    depthTracker.updateIndirectRoots(
                        additions = conn.depthTracker.snapshotIndirectRoots,
                        butNot = null,
                    )
                }
            }
            // Reset all depth adjustments, since no downstream has been notified
            depthTracker.reset(null)

            if (work != null || moreWork != null) {
                {
                    work?.invoke()
                    moreWork?.invoke()
                    true
                }
            } else {
                null
            }
        }

        // Schedule for evaluation if any switched-in nodes or the patches node have
        // already emitted within this transaction.
        if (movingNode.patchData != null || movingNode.upstreamData.isNotEmpty()) {
            movingNode.schedule(evalScope)
        }

        val evalStatus =
            when {
                movingNode.hasCurrentValue(evalScope) -> EvalStatus.HasResult
                movingNode.markedForEvaluation || hasUpstreamPending -> EvalStatus.Pending
                else -> EvalStatus.None
            }

        return if (movingNode.patches == null && movingNode.switchedIn.isEmpty()) {
            null
        } else {
            Triple(movingNode, evalStatus, postWork)
        }
    }

    override fun toString(): String = "${super.toString()}[$nameData]"
}
