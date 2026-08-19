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

import androidx.collection.MutableScatterSet
import androidx.collection.ScatterSet
import androidx.collection.emptyScatterSet
import androidx.collection.mutableScatterSetOf
import com.android.systemui.kairos.internal.util.Bag
import com.android.systemui.kairos.internal.util.fastForEach

internal val InputTracker = DepthTracker().apply { snapshotIsDirect = true }

/**
 * Tracks all upstream connections for Mux nodes.
 *
 * Connections come in two flavors:
 * 1. **DIRECT** :: The upstream node may emit events that would cause the owner of this depth
 *    tracker to also emit.
 * 2. **INDIRECT** :: The upstream node will not emit events, but may start doing so in a future
 *    transaction (at which point its depth will change to DIRECT).
 *
 * DIRECT connections are the standard, active connections that propagate events through the graph.
 * They are used to calculate the evaluation depth of a node, so that it is only visited once it is
 * certain that all DIRECT upstream connections have already been visited (or are not emitting in
 * the current transaction).
 *
 * It is *invalid* for a node to be directly upstream of itself. Doing so is an error.
 *
 * INDIRECT connections identify nodes that are still "alive" (should not be garbage-collected) but
 * are presently "dormant". This only occurs when a MuxDeferredNode has nothing switched-in, but is
 * still connected to its "patches" upstream node, implying that something *may* be switched-in at a
 * later time.
 *
 * It is *invalid* for a node to be indirectly upstream of itself. These connections are
 * automatically filtered out.
 *
 * When there are no connections, either DIRECT or INDIRECT, a node *dies* and all incoming/outgoing
 * connections are freed so that it can be garbage-collected.
 *
 * Note that there is an edge case where a MuxDeferredNode is connected to itself via its "patches"
 * upstream node. In this case:
 * 1. If the node has switched-in upstream nodes, then this is perfectly valid. Downstream nodes
 *    will see a direct connection to this MuxDeferredNode.
 * 2. Otherwise, the node would normally be considered "dormant" and downstream nodes would see an
 *    indirect connection. However, because a node cannot be indirectly upstream of itself, then the
 *    MuxDeferredNode sees no connection via its patches upstream node, and so is considered "dead".
 *    Conceptually, this makes some sense: The only way for this recursive MuxDeferredNode to become
 *    non-dormant is to switch some upstream nodes back in, but since the patches node is itself,
 *    this will never happen.
 *
 * This behavior underpins the recursive definition of `nextOnly`.
 */
internal class DepthTracker {

    var snapshotIsDirect = false
    private var snapshotIsIndirectRoot = false

    var snapshotIndirectDepth: Int = 0
    var snapshotDirectDepth: Int = 0

    private var _snapshotIndirectRoots: MutableScatterSet<MuxDeferredNode<*, *, *, *>>? = null

    val snapshotIndirectRoots: ScatterSet<MuxDeferredNode<*, *, *, *>>
        get() = _snapshotIndirectRoots ?: emptyScatterSet()

    private var indirectAdditions: MutableScatterSet<MuxDeferredNode<*, *, *, *>>? = null
    private var indirectRemovals: MutableScatterSet<MuxDeferredNode<*, *, *, *>>? = null

    private inline val trackIndirectRootDiffs
        get() = !snapshotIsDirect // && !snapshotIsIndirectRoot

    private val dirty_directUpstreamDepths = SmallIntMap()
    private var dirty_indirectUpstreamDepths: SmallIntMap? = null
    private var dirty_indirectUpstreamRoots: Bag<MuxDeferredNode<*, *, *, *>>? = null
    var dirty_directDepth = 0
    private var dirty_indirectDepth = 0
    private var dirty_depthIsDirect = false
    private var dirty_isIndirectRoot = false

    fun schedule(scheduler: Scheduler, node: MuxNode<*, *, *, *>) {
        if (dirty_depthIsDirect) {
            scheduler.schedule(dirty_directDepth, node)
        } else {
            scheduler.scheduleIndirect(dirty_indirectDepth, node)
        }
    }

    // only used by MuxDeferred
    // and only when there is a direct connection to the patch node
    fun setIsIndirectRoot(isRoot: Boolean): Boolean {
        if (isRoot != dirty_isIndirectRoot) {
            dirty_isIndirectRoot = isRoot
            return !dirty_depthIsDirect
        }
        return false
    }

    // adds an upstream connection, and recalcs depth
    // returns true if depth has changed
    fun addDirectUpstream(oldDepth: Int, newDepth: Int): Boolean {
        if (oldDepth >= 0) {
            dirty_directUpstreamDepths.add(oldDepth, -1)
        }
        dirty_directUpstreamDepths.add(newDepth, 1)
        return recalcDepth()
    }

    private fun recalcDepth(): Boolean {
        val newDepth = dirty_directUpstreamDepths.maxKeyOrDefault(-1) + 1

        val isDirect = dirty_directUpstreamDepths.isNotEmpty()
        val isDirectChanged = dirty_depthIsDirect != isDirect
        dirty_depthIsDirect = isDirect

        return (newDepth != dirty_directDepth).also { dirty_directDepth = newDepth } or
            isDirectChanged
    }

    private fun recalcIndirDepth(): Boolean {
        val newDepth = (dirty_indirectUpstreamDepths?.maxKeyOrDefault(-1) ?: -1) + 1
        return (!dirty_depthIsDirect && !dirty_isIndirectRoot && newDepth != dirty_indirectDepth)
            .also { dirty_indirectDepth = newDepth }
    }

    fun removeDirectUpstream(depth: Int): Boolean {
        dirty_directUpstreamDepths.add(depth, -1)
        return recalcDepth()
    }

    fun addIndirectUpstream(oldDepth: Int, newDepth: Int): Boolean =
        if (oldDepth == newDepth) {
            false
        } else {
            if (oldDepth >= 0) {
                dirty_indirectUpstreamDepths?.add(oldDepth, -1)
                if (dirty_indirectUpstreamDepths?.isNotEmpty() == false) {
                    dirty_indirectUpstreamDepths = null
                }
            }
            val depths =
                dirty_indirectUpstreamDepths
                    ?: SmallIntMap().also { dirty_indirectUpstreamDepths = it }
            depths.add(newDepth, 1)
            recalcIndirDepth()
        }

    fun removeIndirectUpstream(depth: Int): Boolean {
        dirty_indirectUpstreamDepths?.add(depth, -1)
        if (dirty_indirectUpstreamDepths?.isNotEmpty() == false) {
            dirty_indirectUpstreamDepths = null
        }
        return recalcIndirDepth()
    }

    fun updateIndirectRoots(
        additions: ScatterSet<MuxDeferredNode<*, *, *, *>>? = null,
        removals: ScatterSet<MuxDeferredNode<*, *, *, *>>? = null,
        butNot: MuxDeferredNode<*, *, *, *>? = null,
    ): Boolean {
        val addsChanged =
            additions
                ?.let {
                    val roots =
                        dirty_indirectUpstreamRoots
                            ?: Bag<MuxDeferredNode<*, *, *, *>>().also {
                                dirty_indirectUpstreamRoots = it
                            }
                    roots.addAll(additions, butNot)
                }
                ?.let { newlyAdded ->
                    if (trackIndirectRootDiffs) {
                        val remainder = indirectRemovals.applyRemovalDiff(newlyAdded)
                        val adds =
                            indirectAdditions
                                ?: mutableScatterSetOf<MuxDeferredNode<*, *, *, *>>().also {
                                    indirectAdditions = it
                                }
                        adds.addAll(remainder)
                    }
                    true
                } ?: false
        val removalsChanged =
            removals
                ?.let {
                    val roots =
                        dirty_indirectUpstreamRoots
                            ?: Bag<MuxDeferredNode<*, *, *, *>>().also {
                                dirty_indirectUpstreamRoots = it
                            }
                    roots.removeAll(removals)
                }
                ?.let { fullyRemoved ->
                    if (dirty_indirectUpstreamRoots?.isEmpty() == true) {
                        dirty_indirectUpstreamRoots = null
                    }
                    if (trackIndirectRootDiffs) {
                        val remainder = indirectAdditions.applyRemovalDiff(fullyRemoved)
                        val rems =
                            indirectRemovals
                                ?: mutableScatterSetOf<MuxDeferredNode<*, *, *, *>>().also {
                                    indirectRemovals = it
                                }
                        rems.addAll(remainder)
                    }
                    true
                } ?: false
        return (!dirty_depthIsDirect && (addsChanged || removalsChanged))
    }

    private fun <T> MutableScatterSet<T>?.applyRemovalDiff(
        changeSet: ScatterSet<T>
    ): ScatterSet<T> {
        if (this == null || isEmpty()) return changeSet
        val remainder = mutableScatterSetOf<T>()
        changeSet.forEach { element ->
            if (!remove(element)) {
                remainder.add(element)
            }
        }
        return remainder
    }

    fun propagateChanges(scheduler: Scheduler, muxNode: MuxNode<*, *, *, *>) {
        if (isDirty()) {
            schedule(scheduler, muxNode)
        }
    }

    private fun <T> buildScatterSet(block: MutableScatterSet<T>.() -> Unit): ScatterSet<T> =
        mutableScatterSetOf<T>().apply(block)

    private fun <T> ScatterSet<T>.toScatterSet(): ScatterSet<T> = buildScatterSet {
        addAll(this@toScatterSet)
    }

    fun applyChanges(
        evalScope: EvalScope,
        scheduler: Scheduler,
        downstream: SchedulableTarget?,
        owner: MuxNode<*, *, *, *>,
    ) {
        when {
            dirty_depthIsDirect -> {
                if (snapshotIsDirect) {
                    val oldDepth = snapshotDirectDepth
                    reset(owner as? MuxDeferredNode<*, *, *, *>)
                    downstream?.adjustDirectUpstream(
                        scheduler,
                        oldDepth = oldDepth,
                        newDepth = dirty_directDepth,
                    )
                } else {
                    val oldIndirectDepth = snapshotIndirectDepth
                    val oldIndirectSet = snapshotIndirectRoots
                    reset(owner as? MuxDeferredNode<*, *, *, *>)
                    downstream?.moveIndirectUpstreamToDirect(
                        scheduler,
                        oldIndirectDepth = oldIndirectDepth,
                        oldIndirectSet = oldIndirectSet,
                        newDirectDepth = dirty_directDepth,
                    )
                }
            }

            dirty_hasIndirectUpstream() || dirty_isIndirectRoot -> {
                if (snapshotIsDirect) {
                    val oldDirectDepth = snapshotDirectDepth
                    val newIndirectSet = buildScatterSet {
                        dirty_indirectUpstreamRoots?.addAllKeysTo(this)
                        if (dirty_isIndirectRoot) {
                            add(owner as MuxDeferredNode<*, *, *, *>)
                        }
                    }
                    reset(owner as? MuxDeferredNode<*, *, *, *>)
                    downstream?.moveDirectUpstreamToIndirect(
                        scheduler,
                        oldDirectDepth = oldDirectDepth,
                        newIndirectDepth = dirty_indirectDepth,
                        newIndirectSet = newIndirectSet,
                    )
                } else {
                    val oldDepth = snapshotIndirectDepth
                    val wasIndirectRoot = snapshotIsIndirectRoot
                    val removals = buildScatterSet {
                        indirectRemovals?.let { addAll(it) }
                        if (wasIndirectRoot && !dirty_isIndirectRoot) {
                            add(owner as MuxDeferredNode<*, *, *, *>)
                        }
                    }
                    val additions = buildScatterSet {
                        indirectAdditions?.let { addAll(it) }
                        if (!wasIndirectRoot && dirty_isIndirectRoot) {
                            add(owner as MuxDeferredNode<*, *, *, *>)
                        }
                    }
                    reset(owner as? MuxDeferredNode<*, *, *, *>)
                    downstream?.adjustIndirectUpstream(
                        scheduler,
                        oldDepth = oldDepth,
                        newDepth = dirty_indirectDepth,
                        removals = removals,
                        additions = additions,
                    )
                }
            }

            else -> {
                // die
                owner.lifecycle.lifecycleState = MuxLifecycleState.Dead
                owner.die(evalScope)

                if (snapshotIsDirect) {
                    downstream?.removeDirectUpstream(scheduler, depth = snapshotDirectDepth)
                } else {
                    downstream?.removeIndirectUpstream(
                        scheduler,
                        depth = snapshotIndirectDepth,
                        indirectSet = snapshotIndirectRoots,
                    )
                }
            }
        }
    }

    fun dirty_hasDirectUpstream(): Boolean = dirty_depthIsDirect

    private fun dirty_hasIndirectUpstream(): Boolean =
        dirty_indirectUpstreamRoots?.isNotEmpty() ?: false

    override fun toString(): String =
        "DepthTracker(" +
            "sIsDirect=$snapshotIsDirect, " +
            "sDirectDepth=$snapshotDirectDepth, " +
            "sIndirectDepth=$snapshotIndirectDepth, " +
            "sIndirectRoots=$snapshotIndirectRoots, " +
            "dIsIndirectRoot=$dirty_isIndirectRoot, " +
            "dDirectDepths=$dirty_directUpstreamDepths, " +
            "dIndirectDepths=$dirty_indirectUpstreamDepths, " +
            "dIndirectRoots=$dirty_indirectUpstreamRoots" +
            ")"

    fun reset(owner: MuxDeferredNode<*, *, *, *>?) {
        snapshotIsDirect = dirty_depthIsDirect
        snapshotDirectDepth = dirty_directDepth
        snapshotIndirectDepth = dirty_indirectDepth
        if (
            (indirectAdditions?.isNotEmpty() ?: false) ||
                (indirectRemovals?.isNotEmpty() ?: false) ||
                snapshotIsIndirectRoot != dirty_isIndirectRoot
        ) {
            val hasRoots =
                (dirty_indirectUpstreamRoots?.isNotEmpty() ?: false) || dirty_isIndirectRoot
            if (hasRoots) {
                val snapshotRoots =
                    _snapshotIndirectRoots
                        ?: mutableScatterSetOf<MuxDeferredNode<*, *, *, *>>().also {
                            _snapshotIndirectRoots = it
                        }
                snapshotRoots.clear()
                dirty_indirectUpstreamRoots?.addAllKeysTo(snapshotRoots)
                if (dirty_isIndirectRoot) {
                    snapshotRoots.add(owner!!)
                }
            } else {
                _snapshotIndirectRoots = null
            }
        }
        snapshotIsIndirectRoot = dirty_isIndirectRoot
        indirectAdditions = null
        indirectRemovals = null
    }

    fun isDirty(): Boolean =
        when {
            snapshotIsDirect -> !dirty_depthIsDirect || snapshotDirectDepth != dirty_directDepth
            else ->
                dirty_depthIsDirect ||
                    snapshotIsIndirectRoot != dirty_isIndirectRoot ||
                    snapshotIndirectDepth != dirty_indirectDepth ||
                    (indirectAdditions?.isNotEmpty() ?: false) ||
                    (indirectRemovals?.isNotEmpty() ?: false)
        }

    fun dirty_depthIncreased(): Boolean =
        snapshotDirectDepth < dirty_directDepth || !snapshotIsDirect && dirty_depthIsDirect
}

/**
 * Tracks downstream nodes to be scheduled when the owner of this DownstreamSet produces a value in
 * a transaction.
 */
internal class DownstreamSet {

    private var _outputs: MutableScatterSet<Output<*>>? = null
    private var _stateWriters: ArrayList<StateSource<*>>? = null
    private var _muxMovers: MutableScatterSet<MuxDeferredNode<*, *, *, *>>? = null
    private var _nodes: MutableScatterSet<SchedulableNode>? = null

    val outputs: ScatterSet<Output<*>>
        get() = _outputs ?: emptyScatterSet()

    val stateWriters: List<StateSource<*>>
        get() = _stateWriters ?: emptyList()

    val muxMovers: ScatterSet<MuxDeferredNode<*, *, *, *>>
        get() = _muxMovers ?: emptyScatterSet()

    val nodes: ScatterSet<SchedulableNode>
        get() = _nodes ?: emptyScatterSet()

    fun isEmpty(): Boolean =
        (_nodes?.isEmpty() ?: true) &&
            (_outputs?.isEmpty() ?: true) &&
            (_muxMovers?.isEmpty() ?: true) &&
            (_stateWriters?.isEmpty() ?: true)

    fun add(target: SchedulableTarget) {
        target.addTo(this)
    }

    fun addMuxMover(target: MuxDeferredNode<*, *, *, *>) {
        val set =
            _muxMovers
                ?: mutableScatterSetOf<MuxDeferredNode<*, *, *, *>>().also { _muxMovers = it }
        set.add(target)
    }

    fun removeMuxMover(target: MuxDeferredNode<*, *, *, *>) {
        _muxMovers?.remove(target)
    }

    fun addSchedulableNode(target: SchedulableNode) {
        val set = _nodes ?: mutableScatterSetOf<SchedulableNode>().also { _nodes = it }
        set.add(target)
    }

    fun removeSchedulableNode(target: SchedulableNode) {
        _nodes?.remove(target)
    }

    fun addOutput(target: Output<*>) {
        val set = _outputs ?: mutableScatterSetOf<Output<*>>().also { _outputs = it }
        set.add(target)
    }

    fun removeOutput(output: Output<*>) {
        _outputs?.remove(output)
    }

    fun addStateWriter(target: StateSource<*>) {
        val list = _stateWriters ?: ArrayList<StateSource<*>>(2).also { _stateWriters = it }
        list.add(target)
    }

    fun remove(target: SchedulableTarget) {
        target.removeFrom(this)
    }

    fun adjustDirectUpstream(scheduler: Scheduler, oldDepth: Int, newDepth: Int) {
        _nodes?.forEach { node -> node.adjustDirectUpstream(scheduler, oldDepth, newDepth) }
    }

    fun moveIndirectUpstreamToDirect(
        scheduler: Scheduler,
        oldIndirectDepth: Int,
        oldIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        newDirectDepth: Int,
    ) {
        _nodes?.forEach { node ->
            node.moveIndirectUpstreamToDirect(
                scheduler,
                oldIndirectDepth,
                oldIndirectSet,
                newDirectDepth,
            )
        }
        _muxMovers?.forEach { mover ->
            mover.moveIndirectPatchNodeToDirect(scheduler, oldIndirectSet)
        }
    }

    fun adjustIndirectUpstream(
        scheduler: Scheduler,
        oldDepth: Int,
        newDepth: Int,
        removals: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        additions: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        _nodes?.forEach { node ->
            node.adjustIndirectUpstream(scheduler, oldDepth, newDepth, removals, additions)
        }
        _muxMovers?.forEach { mover ->
            mover.adjustIndirectPatchNode(scheduler, removals, additions)
        }
    }

    fun moveDirectUpstreamToIndirect(
        scheduler: Scheduler,
        oldDirectDepth: Int,
        newIndirectDepth: Int,
        newIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        _nodes?.forEach { node ->
            node.moveDirectUpstreamToIndirect(
                scheduler,
                oldDirectDepth,
                newIndirectDepth,
                newIndirectSet,
            )
        }
        _muxMovers?.forEach { mover ->
            mover.moveDirectPatchNodeToIndirect(scheduler, newIndirectSet)
        }
    }

    fun removeIndirectUpstream(
        scheduler: Scheduler,
        depth: Int,
        indirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        _nodes?.forEach { node -> node.removeIndirectUpstream(scheduler, depth, indirectSet) }
        _muxMovers?.forEach { mover -> mover.removeIndirectPatchNode(scheduler, indirectSet) }
        _outputs?.forEach { output -> output.kill() }
        _stateWriters?.fastForEach { writer -> writer.kill() }
    }

    fun removeDirectUpstream(scheduler: Scheduler, depth: Int) {
        _nodes?.forEach { node -> node.removeDirectUpstream(scheduler, depth) }
        _muxMovers?.forEach { mover -> mover.removeDirectPatchNode(scheduler) }
        _outputs?.forEach { output -> output.kill() }
        _stateWriters?.fastForEach { writer -> writer.kill() }
    }

    fun clear() {
        _outputs = null
        _stateWriters = null
        _muxMovers = null
        _nodes = null
    }
}

internal sealed interface SchedulableTarget {
    fun addTo(downstreamSet: DownstreamSet)

    fun removeFrom(downstreamSet: DownstreamSet)

    fun adjustDirectUpstream(scheduler: Scheduler, oldDepth: Int, newDepth: Int)

    fun moveIndirectUpstreamToDirect(
        scheduler: Scheduler,
        oldIndirectDepth: Int,
        oldIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        newDirectDepth: Int,
    )

    fun adjustIndirectUpstream(
        scheduler: Scheduler,
        oldDepth: Int,
        newDepth: Int,
        removals: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        additions: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    )

    fun moveDirectUpstreamToIndirect(
        scheduler: Scheduler,
        oldDirectDepth: Int,
        newIndirectDepth: Int,
        newIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    )

    fun removeIndirectUpstream(
        scheduler: Scheduler,
        depth: Int,
        indirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    )

    fun removeDirectUpstream(scheduler: Scheduler, depth: Int)

    /** schedule this node w/ given NodeEvalScope */
    fun schedule(logIndent: Int, evalScope: EvalScope)
}

@Suppress("NOTHING_TO_INLINE") internal inline fun DownstreamSet.isNotEmpty() = !isEmpty()

internal fun scheduleAll(
    logIndent: Int,
    downstreamSet: DownstreamSet,
    evalScope: EvalScope,
): Boolean {
    downstreamSet.nodes.forEach { node -> node.schedule(logIndent, evalScope) }
    downstreamSet.muxMovers.forEach { mover -> mover.scheduleMover(logIndent, evalScope) }
    downstreamSet.outputs.forEach { output -> output.schedule(logIndent, evalScope) }
    downstreamSet.stateWriters.fastForEach { writer -> writer.schedule(logIndent, evalScope) }
    return downstreamSet.isNotEmpty()
}

internal class SmallIntMap {
    private var array = IntArray(8) // key-value pairs: [k0, v0, k1, v1, ...]
    private var size = 0
    private var cachedMaxKey: Int = -1

    fun add(key: Int, delta: Int) {
        for (i in 0 until size) {
            if (array[i * 2] == key) {
                val newValue = array[i * 2 + 1] + delta
                if (newValue <= 0) {
                    removeAt(i)
                    if (key == cachedMaxKey) {
                        recomputeMaxKey()
                    }
                } else {
                    array[i * 2 + 1] = newValue
                }
                return
            }
        }
        if (delta > 0) {
            ensureCapacity()
            array[size * 2] = key
            array[size * 2 + 1] = delta
            size++
            cachedMaxKey = if (cachedMaxKey == -1) key else maxOf(cachedMaxKey, key)
        }
    }

    private fun removeAt(index: Int) {
        val lastIndex = size - 1
        if (index < lastIndex) {
            array[index * 2] = array[lastIndex * 2]
            array[index * 2 + 1] = array[lastIndex * 2 + 1]
        }
        size--
    }

    private fun recomputeMaxKey() {
        if (size == 0) {
            cachedMaxKey = -1
            return
        }
        var max = array[0]
        for (i in 1 until size) {
            val key = array[i * 2]
            if (key > max) max = key
        }
        cachedMaxKey = max
    }

    private fun ensureCapacity() {
        if (size * 2 >= array.size) {
            array = array.copyOf(array.size * 2)
        }
    }

    fun isNotEmpty(): Boolean = size > 0

    fun maxKeyOrDefault(defaultValue: Int): Int =
        if (cachedMaxKey == -1) defaultValue else cachedMaxKey

    override fun toString() = buildString {
        append("{")
        for (i in 0 until size) {
            if (i > 0) append(", ")
            append(array[i * 2]).append("=").append(array[i * 2 + 1])
        }
        append("}")
    }
}
