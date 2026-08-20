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

/* Initialized Events */
internal fun interface EventsImpl<out A> {
    fun activate(evalScope: EvalScope, downstream: SchedulableTarget): ActivationResult<A>?
}

internal enum class EvalStatus {
    None,
    Pending,
    HasResult,
}

internal data class ActivationResult<out A>(
    val connection: NodeConnection<A>,
    val evalStatus: EvalStatus,
    val followUpWork: (() -> Unit)?,
)

internal inline fun <A> EventsImplCheap(crossinline cheap: CheapNodeSubscribe<A>) =
    EventsImpl { scope, ds ->
        scope.cheap(ds)
    }

internal typealias CheapNodeSubscribe<A> =
    EvalScope.(downstream: SchedulableTarget) -> ActivationResult<A>?

internal data class NodeConnection<out A>(
    val directUpstream: PullNode<A>,
    val schedulerUpstream: PushNode<*>,
)

internal fun <A> NodeConnection<A>.removeDownstreamAndDeactivateIfNeeded(
    downstream: SchedulableTarget,
    evalScope: EvalScope,
) = schedulerUpstream.removeDownstreamAndDeactivateIfNeeded(downstream, evalScope)

internal fun <A> NodeConnection<A>.scheduleDeactivationIfNeeded(evalScope: EvalScope) =
    schedulerUpstream.scheduleDeactivationIfNeeded(evalScope)

internal fun <A> NodeConnection<A>.removeDownstream(downstream: SchedulableTarget) =
    schedulerUpstream.removeDownstream(downstream)

internal fun <A> NodeConnection<A>.getPushEvent(logIndent: Int, evalScope: EvalScope): A =
    directUpstream.getPushEvent(logIndent, evalScope)

internal val <A> NodeConnection<A>.depthTracker: DepthTracker
    get() = schedulerUpstream.depthTracker
