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

import com.android.systemui.kairos.internal.util.LogIndent
import com.android.systemui.kairos.internal.util.fastForEach
import java.util.PriorityQueue

internal interface Scheduler {
    fun schedule(depth: Int, node: MuxNode<*, *, *, *>)

    fun scheduleIndirect(indirectDepth: Int, node: MuxNode<*, *, *, *>)

    fun isEmpty(): Boolean
}

@Suppress("NOTHING_TO_INLINE") internal inline fun Scheduler.isNotEmpty(): Boolean = !isEmpty()

internal sealed class SchedulerBase : Scheduler {
    private val scheduledQ =
        PriorityQueue<MuxNode<*, *, *, *>> { a, b ->
            Integer.compare(a.scheduledDepth, b.scheduledDepth)
        }
    private val toVisit = ArrayList<MuxNode<*, *, *, *>>()

    abstract var MuxNode<*, *, *, *>.scheduledDepth: Int
    abstract var MuxNode<*, *, *, *>.isEnqueued: Boolean

    fun enqueue(node: MuxNode<*, *, *, *>): Boolean {
        if (node.isEnqueued) {
            return false
        } else {
            node.isEnqueued = true
            return true
        }
    }

    override fun schedule(depth: Int, node: MuxNode<*, *, *, *>) {
        if (enqueue(node)) {
            node.scheduledDepth = depth
            scheduledQ.add(node)
        }
    }

    override fun scheduleIndirect(indirectDepth: Int, node: MuxNode<*, *, *, *>) {
        schedule(Int.MIN_VALUE + indirectDepth, node)
    }

    override fun isEmpty(): Boolean = scheduledQ.isEmpty()

    internal fun drainEval(logIndent: Int, network: Network, evalScope: EvalScope): Int =
        drain(logIndent) { runStep ->
            runStep { muxNode ->
                network.runThenDrainDeferrals {
                    muxNode.markedForEvaluation = false
                    muxNode.visit(currentLogIndent, evalScope)
                }
            }
            // If any visited MuxPromptNodes had their depths increased, eagerly propagate those
            // depth changes now before performing further network evaluation.
            val numNodes = network.compactor.drainCompact(currentLogIndent, evalScope)
            logLn { "promptly compacted $numNodes nodes" }
        }

    internal fun drainCompact(logIndent: Int, evalScope: EvalScope): Int =
        drain(logIndent) { runStep ->
            runStep { muxNode ->
                muxNode.markedForCompaction = false
                muxNode.visitCompact(evalScope, scheduler = this@SchedulerBase)
            }
        }

    private inline fun drain(
        logIndent: Int,
        crossinline onStep:
            LogIndent.(
                runStep: LogIndent.(visit: LogIndent.(MuxNode<*, *, *, *>) -> Unit) -> Unit
            ) -> Unit,
    ): Int {
        var total = 0
        while (scheduledQ.isNotEmpty()) {
            val maxDepth = scheduledQ.peek()?.scheduledDepth ?: error("Unexpected empty scheduler")
            LogIndent(logIndent).onStep { visit ->
                logDuration({ "step $maxDepth" }) {
                    val subtotal = runStep(maxDepth) { visit(it) }
                    logLn { "visited $subtotal nodes" }
                    total += subtotal
                }
            }
        }
        return total
    }

    private inline fun runStep(
        maxDepth: Int,
        crossinline visit: (MuxNode<*, *, *, *>) -> Unit,
    ): Int {
        var total = 0
        toVisit.clear()
        while (scheduledQ.peek()?.scheduledDepth?.let { it <= maxDepth } == true) {
            val node = scheduledQ.remove()
            val d = node.scheduledDepth
            if (
                node.depthTracker.dirty_hasDirectUpstream() &&
                    d < node.depthTracker.dirty_directDepth
            ) {
                node.scheduledDepth = node.depthTracker.dirty_directDepth
                scheduledQ.add(node)
            } else {
                total++
                toVisit.add(node)
            }
        }
        toVisit.fastForEach(visit)
        toVisit.clear()
        return total
    }
}

internal class EvaluationScheduler : SchedulerBase() {
    override var MuxNode<*, *, *, *>.scheduledDepth: Int
        get() = scheduledEvalDepth
        set(value) {
            scheduledEvalDepth = value
        }

    override var MuxNode<*, *, *, *>.isEnqueued: Boolean
        get() = markedForEvaluation
        set(value) {
            markedForEvaluation = value
        }
}

internal class CompactionScheduler : SchedulerBase() {
    override var MuxNode<*, *, *, *>.scheduledDepth: Int
        get() = scheduledCompactDepth
        set(value) {
            scheduledCompactDepth = value
        }

    override var MuxNode<*, *, *, *>.isEnqueued: Boolean
        get() = markedForCompaction
        set(value) {
            markedForCompaction = value
        }
}
