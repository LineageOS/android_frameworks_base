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

import androidx.collection.MutableScatterMap
import com.android.systemui.kairos.CoalescingPolicy
import com.android.systemui.kairos.internal.util.LogIndent
import com.android.systemui.kairos.internal.util.fastForEach
import com.android.systemui.kairos.internal.util.logDuration
import com.android.systemui.kairos.internal.util.logDurationCoroutine
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.maybeOf
import com.android.systemui.kairos.util.whenPresent
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private val nextNetworkId = AtomicLong()

internal class Network(
    val coroutineScope: CoroutineScope,
    private val coalescingPolicy: CoalescingPolicy,
) : NetworkScope {

    override val networkId: Any = nextNetworkId.getAndIncrement()

    @Volatile
    override var epoch: Long = 0L
        private set

    override val network
        get() = this

    override val compactor = CompactionScheduler()
    override val scheduler = EvaluationScheduler()
    override val transactionStore = TransactionStore()

    private val deferScopeImpl = DeferScopeImpl()
    private val fastOutputs = ArrayDeque<Output<*>>()
    private val outputsByDispatcher =
        MutableScatterMap<ContinuationInterceptor, ArrayDeque<() -> Unit>>()
    private val muxMovers = ArrayDeque<MuxDeferredNode<*, *, *, *>>()
    private val deactivations = ArrayDeque<PushNode<*>>()
    private val outputDeactivations = ArrayDeque<Output<*>>()
    private val inputScheduleChan = Channel<ScheduledAction<*>>(Channel.UNLIMITED)
    private val completedJobs = ArrayDeque<CompletableJob>()

    override fun scheduleOutput(output: Output<*>) {
        fastOutputs.add(output)
    }

    override fun scheduleJobCompletion(job: CompletableJob) {
        completedJobs.add(job)
    }

    override fun scheduleDispatchedOutput(
        interceptor: ContinuationInterceptor?,
        block: () -> Unit,
    ) {
        outputsByDispatcher
            .getOrPut(interceptor ?: Dispatchers.Unconfined) { ArrayDeque() }
            .add(block)
    }

    override fun scheduleMuxMover(muxMover: MuxDeferredNode<*, *, *, *>) {
        muxMovers.add(muxMover)
    }

    override fun scheduleDeactivation(node: PushNode<*>) {
        deactivations.add(node)
    }

    override fun scheduleDeactivation(output: Output<*>) {
        outputDeactivations.add(output)
    }

    /** Listens for external events and starts Kairos transactions. Runs forever. */
    suspend fun runInputScheduler() {
        val actions = mutableListOf<ScheduledAction<*>>()
        for (first in inputScheduleChan) {
            // Drain and coalesce all transaction requests into a single transaction
            actions.add(first)
            when (coalescingPolicy) {
                CoalescingPolicy.None -> {}
                CoalescingPolicy.Normal -> {
                    while (true) {
                        val func = inputScheduleChan.tryReceive().getOrNull() ?: break
                        actions.add(func)
                    }
                }

                CoalescingPolicy.Eager -> {
                    while (true) {
                        yield()
                        val func = inputScheduleChan.tryReceive().getOrNull() ?: break
                        actions.add(func)
                    }
                }
            }
            val e = epoch
            logDurationCoroutine(indent = 0, { "Kairos Transaction epoch=$e" }, trace = true) {
                val evalScope =
                    EvalScopeImpl(networkScope = this@Network, deferScope = deferScopeImpl)
                try {
                    logDuration(getPrefix = { "process inputs" }, trace = true) {
                        // Run all actions
                        runThenDrainDeferrals { actions.fastForEach { it.started(evalScope) } }
                    }
                    // Step through the network
                    doTransaction(evalScope)
                } catch (e: Exception) {
                    // Signal failure
                    while (actions.isNotEmpty()) {
                        actions.removeLast().fail(e)
                    }
                    // re-throw, cancelling this coroutine
                    throw e
                } finally {
                    logDuration(getPrefix = { "signal completions" }, trace = true) {
                        // Signal completion
                        while (actions.isNotEmpty()) {
                            actions.removeLast().completed()
                        }
                    }
                }
            }
        }
    }

    /** Evaluates [block] inside of a new transaction when the network is ready. */
    fun <R> transaction(reason: () -> String, block: EvalScope.() -> R): Deferred<R> =
        CompletableDeferred<R>(parent = coroutineScope.coroutineContext.job).also { onResult ->
            if (coroutineScope.isActive) {
                inputScheduleChan.trySend(
                    ScheduledAction(reason, onStartTransaction = block, onResult = onResult)
                )
            } else {
                onResult.cancel()
            }
        }

    inline fun <R> runThenDrainDeferrals(block: () -> R): R =
        block().also { deferScopeImpl.drainDeferrals() }

    /** Performs a transactional update of the Kairos network. */
    private suspend fun LogIndent.doTransaction(evalScope: EvalScope) {
        // Traverse network, then run outputs
        logDuration({ "traverse network" }, trace = true) {
            do {
                val numNodes: Int =
                    logDuration({ "drain scheduler" }, trace = true) {
                        scheduler.drainEval(currentLogIndent, this@Network, evalScope)
                    }
                logLn { "drained $numNodes nodes" }
            } while (
                logDuration({ "drain sync outputs" }, trace = true) {
                    runThenDrainDeferrals { evalFastOutputs(evalScope) }
                }
            )
        }
        coroutineScope {
            if (outputsByDispatcher.isNotEmpty()) {
                logDuration({ "drain launched outputs" }) {
                    evalLaunchedOutputs(this@coroutineScope)
                }
            }

            // Invalidate caches
            // Note: this needs to occur before deferred switches
            logDuration({ "clear store" }) { transactionStore.clear() }
            epoch++
            // Perform deferred switches
            if (muxMovers.isNotEmpty()) {
                logDuration({ "deferred moves" }, trace = true) {
                    runThenDrainDeferrals { evalMuxMovers(evalScope) }
                }
            }
            // Compact depths
            if (scheduler.isNotEmpty() || compactor.isNotEmpty()) {
                logDuration({ "compact depths" }, trace = true) {
                    scheduler.drainCompact(currentLogIndent, evalScope)
                    compactor.drainCompact(currentLogIndent, evalScope)
                }
            }
            // Deactivate nodes with no downstream
            if (deactivations.isNotEmpty() || outputDeactivations.isNotEmpty()) {
                logDuration({ "deactivations" }, trace = true) { evalDeactivations(evalScope) }
            }
        }
        // Complete any defunct Jobs
        if (completedJobs.isNotEmpty()) {
            logDuration({ "complete jobs" }, trace = true) { completeJobs() }
        }
    }

    private fun completeJobs() {
        while (true) {
            completedJobs.removeFirstOrNull()?.complete() ?: break
        }
    }

    private fun evalFastOutputs(evalScope: EvalScope): Boolean {
        if (fastOutputs.isEmpty()) {
            return false
        }
        while (true) {
            fastOutputs.removeFirstOrNull()?.visit(evalScope) ?: break
        }
        return true
    }

    private fun evalLaunchedOutputs(coroutineScope: CoroutineScope) {
        if (outputsByDispatcher.isEmpty()) return
        outputsByDispatcher.forEach { key, outputs ->
            if (outputs.isNotEmpty()) {
                coroutineScope.launch(key) {
                    while (outputs.isNotEmpty()) {
                        val output = outputs.removeFirst()
                        launch { output() }
                    }
                }
            }
        }
        outputsByDispatcher.clear()
    }

    private fun evalMuxMovers(evalScope: EvalScope) {
        while (muxMovers.isNotEmpty()) {
            val toMove = muxMovers.removeFirst()
            toMove.performMove(evalScope)
        }
    }

    private fun evalDeactivations(evalScope: EvalScope) {
        while (deactivations.isNotEmpty()) {
            // traverse in reverse order
            //   - deactivations are added in depth-order during the node traversal phase
            //   - perform deactivations in reverse order, in case later ones propagate to
            //     earlier ones
            val toDeactivate = deactivations.removeLast()
            toDeactivate.deactivateIfNeeded(evalScope)
        }

        while (outputDeactivations.isNotEmpty()) {
            val toDeactivate = outputDeactivations.removeFirst()
            toDeactivate.onDeactivated()
            toDeactivate.upstream?.removeDownstreamAndDeactivateIfNeeded(
                downstream = toDeactivate,
                evalScope = evalScope,
            )
        }
        check(deactivations.isEmpty()) { "unexpected lingering deactivations" }
        check(outputDeactivations.isEmpty()) { "unexpected lingering output deactivations" }
    }
}

private class ScheduledAction<T>(
    val reason: () -> String,
    private val onResult: CompletableDeferred<T>? = null,
    private val onStartTransaction: EvalScope.() -> T,
) {
    private var result: Maybe<T> = maybeOf()

    fun started(evalScope: EvalScope) {
        logDuration(0, reason, trace = true) { result = maybeOf(onStartTransaction(evalScope)) }
    }

    fun fail(ex: Exception) {
        result = maybeOf()
        onResult?.completeExceptionally(ex)
    }

    fun completed() {
        if (onResult != null) {
            logDuration(0, reason, trace = true) { result.whenPresent { onResult.complete(it) } }
        }
        result = maybeOf()
    }
}
