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
import com.android.systemui.kairos.util.NameData
import com.android.systemui.kairos.util.forceInit

internal class Output<A>(
    val nameData: NameData,
    val onDeath: () -> Unit = {},
    val onDeactivated: () -> Unit = {},
    val onEmit: EvalScope.(A) -> Unit,
) : SchedulableTarget {

    init {
        nameData.forceInit()
    }

    var upstream: NodeConnection<A>? = null
    var result: Any? = NoResult

    private object NoResult

    // invoked by network
    fun visit(evalScope: EvalScope) {
        val upstreamResult = result
        check(upstreamResult !== NoResult) { "output visited with null upstream result" }
        result = NoResult
        @Suppress("UNCHECKED_CAST") evalScope.onEmit(upstreamResult as A)
    }

    fun kill() {
        onDeactivated()
        onDeath()
        upstream = null
    }

    override fun schedule(logIndent: Int, evalScope: EvalScope) {
        result =
            checkNotNull(upstream) { "output scheduled with null upstream" }
                .getPushEvent(logIndent, evalScope)
        evalScope.scheduleOutput(this)
    }

    override fun addTo(downstreamSet: DownstreamSet) {
        downstreamSet.addOutput(this)
    }

    override fun removeFrom(downstreamSet: DownstreamSet) {
        downstreamSet.removeOutput(this)
    }

    override fun adjustDirectUpstream(scheduler: Scheduler, oldDepth: Int, newDepth: Int) {}

    override fun moveIndirectUpstreamToDirect(
        scheduler: Scheduler,
        oldIndirectDepth: Int,
        oldIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        newDirectDepth: Int,
    ) {}

    override fun adjustIndirectUpstream(
        scheduler: Scheduler,
        oldDepth: Int,
        newDepth: Int,
        removals: ScatterSet<MuxDeferredNode<*, *, *, *>>,
        additions: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {}

    override fun moveDirectUpstreamToIndirect(
        scheduler: Scheduler,
        oldDirectDepth: Int,
        newIndirectDepth: Int,
        newIndirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {}

    override fun removeIndirectUpstream(
        scheduler: Scheduler,
        depth: Int,
        indirectSet: ScatterSet<MuxDeferredNode<*, *, *, *>>,
    ) {
        kill()
    }

    override fun removeDirectUpstream(scheduler: Scheduler, depth: Int) {
        kill()
    }

    override fun toString(): String = "${super.toString()}[$nameData]"
}

internal inline fun OneShot(
    nameData: NameData,
    crossinline onEmit: EvalScope.() -> Unit,
): Output<Unit> = Output<Unit>(nameData, onEmit = { onEmit() }).apply { result = Unit }
