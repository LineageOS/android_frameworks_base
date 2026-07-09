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

package com.android.systemui.util.lifecycle.kairos

import com.android.systemui.KairosActivatable
import com.android.systemui.dump.util.Printable
import com.android.systemui.dump.util.PrintableRegistry
import com.android.systemui.dump.util.kairos.registerNestedPrintableState
import com.android.systemui.dump.util.kairos.registerPrintableState
import com.android.systemui.dump.util.printNested
import com.android.systemui.kairos.BuildScope
import com.android.systemui.kairos.BuildSpec
import com.android.systemui.kairos.Events
import com.android.systemui.kairos.EventsLoop
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.IncrementalLoop
import com.android.systemui.kairos.KairosNetwork
import com.android.systemui.kairos.State
import com.android.systemui.kairos.StateLoop
import com.android.systemui.kairos.effect
import com.android.systemui.kairos.map
import com.android.systemui.kairos.toColdConflatedFlow
import com.android.systemui.kairos.util.NameTag
import com.android.systemui.kairos.util.nameTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/**
 * Utilities for defining [State] and [Events] from a constructor without a provided [BuildScope].
 * These instances are not active until the builder is [activated][activate]; while you can
 * immediately use them with other Kairos APIs, it is an error to [observe][BuildScope.observe] them
 * if they have not been activated by the time the containing transaction has ended.
 *
 * ```kotlin
 * class MyRepository(private val dataSource: DataSource) : KairosBuilder by kairosBuilder() {
 *   val dataSourceEvent = buildEvents<SomeData> {
 *       // inside this lambda, we have access to a BuildScope, which can be used to create
 *       // new inputs to the Kairos network
 *       dataSource.someDataFlow.toEvents()
 *   }
 * }
 * ```
 */
class KairosBuilder(private val builderName: NameTag?) : KairosActivatable {

    private var _builds: MutableList<KairosActivatable>? = mutableListOf()
    private var _startables: MutableList<KairosActivatable>? = mutableListOf()

    private val startables: MutableList<KairosActivatable>
        get() = checkNotNull(_startables) { "Kairos network has already been initialized" }

    private val builds: MutableList<KairosActivatable>
        get() = checkNotNull(_builds) { "Kairos network has already been initialized" }

    /**
     * Returns a forward-reference to a [State] that will be instantiated when this builder is
     * [activated][activate].
     */
    fun <R> buildState(name: NameTag? = null, block: BuildScope.() -> State<R>): State<R> {
        val qualifiedName =
            if (name == null && builderName == null) {
                null
            } else {
                nameTag { "${builderName?.let { "$it." }.orEmpty()}${name ?: "buildState"}" }
            }
        return StateLoop<R>(
                name = qualifiedName,
                uninitializedErrorMessage = {
                    """State${
                        qualifiedName?.let { "($it)" }.orEmpty()
                    } was sampled before KairosBuilder${
                        builderName?.let { "($it)" }.orEmpty()
                    } was activated."""
                },
            )
            .apply { builds.add { loopback = block() } }
    }

    /**
     * Returns a forward-reference to an [Events] that will be instantiated when this builder is
     * [activated][activate].
     */
    fun <R> buildEvents(block: BuildScope.() -> Events<R>): Events<R> =
        EventsLoop<R>().apply { builds.add { loopback = block() } }

    /**
     * Returns a forward-reference to an [Incremental] that will be instantiated when this builder
     * is [activated][activate].
     */
    fun <K, V> buildIncremental(
        name: NameTag? = null,
        block: BuildScope.() -> Incremental<K, V>,
    ): Incremental<K, V> {
        val qualifiedName =
            if (name == null && builderName == null) {
                null
            } else {
                nameTag { "${builderName?.let { "$it." }.orEmpty()}${name ?: "buildIncremental"}" }
            }
        return IncrementalLoop<K, V>(
                name = qualifiedName,
                uninitializedErrorMessage = {
                    """Incremental${
                    qualifiedName?.let { "($it)" }.orEmpty()
                } was sampled before KairosBuilder${
                    builderName?.let { "($it)" }.orEmpty()
                } was activated."""
                },
            )
            .apply { builds.add { loopback = block() } }
    }

    /** Defers [block] until this builder is [activated][activate]. */
    fun onActivated(block: BuildScope.() -> Unit) {
        startables.add { block() }
    }

    override fun BuildScope.activate() {
        builds.forEach { it.run { activate() } }
        _builds = null
        deferredBuildScopeAction {
            startables.forEach { it.run { activate() } }
            _startables = null
        }
    }
}

/** Convenience base class for [KairosActivatable] that provisions a [KairosBuilder]. */
abstract class BaseKairosActivatableWithBuilder(name: NameTag? = null) : KairosActivatable {

    constructor(name: String) : this(nameTag(name))

    constructor(name: () -> String) : this(nameTag(name))

    protected val builder =
        kairosBuilder(
            name
                ?: nameTag {
                    this::class.simpleName ?: "BaseKairosActivatableWithBuilder(anonymous)"
                }
        )

    final override fun BuildScope.activate() {
        builder.run { activate() }
    }
}

/**
 * Returns a forward-reference to a [State] that will be instantiated when this builder is
 * [activated][KairosBuilder.activate].
 */
fun <R> KairosBuilder.buildState(name: String, block: BuildScope.() -> State<R>): State<R> =
    buildState(nameTag(name), block)

/**
 * Returns a forward-reference to a [State] that will be instantiated when this builder is
 * [activated][KairosBuilder.activate].
 */
fun <R> KairosBuilder.buildState(name: () -> String, block: BuildScope.() -> State<R>): State<R> =
    buildState(nameTag(name), block)

/**
 * Returns a forward-reference to an [Incremental] that will be instantiated when this builder is
 * [activated][KairosBuilder.activate].
 */
fun <K, V> KairosBuilder.buildIncremental(
    name: String,
    block: BuildScope.() -> Incremental<K, V>,
): Incremental<K, V> = buildIncremental(nameTag(name), block)

/**
 * Returns a forward-reference to an [Incremental] that will be instantiated when this builder is
 * [activated][KairosBuilder.activate].
 */
fun <K, V> KairosBuilder.buildIncremental(
    name: () -> String,
    block: BuildScope.() -> Incremental<K, V>,
): Incremental<K, V> = buildIncremental(nameTag(name), block)

/** Returns a [KairosBuilder] that can only be [activated][KairosActivatable.activate] once. */
fun kairosBuilder(name: NameTag? = null): KairosBuilder = KairosBuilder(name)

/** Returns a [KairosBuilder] that can only be [activated][KairosActivatable.activate] once. */
fun kairosBuilder(name: String): KairosBuilder = KairosBuilder(nameTag(name))

/** Returns a [KairosBuilder] that can only be [activated][KairosActivatable.activate] once. */
fun kairosBuilder(name: (() -> String)): KairosBuilder = kairosBuilder(nameTag(name))

fun Any.kairosBuilder(): KairosBuilder =
    kairosBuilder(nameTag { this::class.simpleName ?: "KairosBuilder(anonymous)" })

/**
 * Like [toColdConflatedFlow], but does not attempt to observe [state] until the [KairosBuilder] has
 * been [activated][KairosActivatable.activate].
 */
fun <T> KairosBuilder.buildColdConflatedFlow(state: State<T>): Flow<T> {
    val network = CompletableDeferred<KairosNetwork>()
    onActivated { effect { network.complete(kairosNetwork) } }
    return flow { emitAll(state.toColdConflatedFlow(network.await())) }
}

/**
 * Like [toColdConflatedFlow], but does not attempt to [activate][KairosNetwork.activateSpec] and
 * [observe][BuildScope.observe] [stateSpec] until the [KairosBuilder] has been
 * [activated][KairosActivatable.activate].
 */
@JvmName("buildColdConflatedFlowFromStateSpec")
fun <T> KairosBuilder.buildColdConflatedFlow(stateSpec: BuildSpec<State<T>>): Flow<T> {
    val network = CompletableDeferred<KairosNetwork>()
    onActivated { effect { network.complete(kairosNetwork) } }
    return flow { emitAll(stateSpec.toColdConflatedFlow(network.await())) }
}

/**
 * Like [toColdConflatedFlow], but does not attempt to observe [events] until the [KairosBuilder]
 * has been [activated][KairosActivatable.activate].
 */
fun <T> KairosBuilder.buildColdConflatedFlow(events: Events<T>): Flow<T> {
    val network = CompletableDeferred<KairosNetwork>()
    onActivated { effect { network.complete(kairosNetwork) } }
    return flow { emitAll(events.toColdConflatedFlow(network.await())) }
}

/**
 * Like [toColdConflatedFlow], but does not attempt to [activate][KairosNetwork.activateSpec] and
 * [observe][BuildScope.observe] [eventsSpec] until the [KairosBuilder] has been
 * [activated][KairosActivatable.activate].
 */
@JvmName("buildColdConflatedFlowFromEventsSpec")
fun <T> KairosBuilder.buildColdConflatedFlow(eventsSpec: BuildSpec<Events<T>>): Flow<T> {
    val network = CompletableDeferred<KairosNetwork>()
    onActivated { effect { network.complete(kairosNetwork) } }
    return flow { emitAll(eventsSpec.toColdConflatedFlow(network.await())) }
}

/**
 * Convenience shorthand for:
 * ```
 *     buildColdConflatedFlow(state).stateIn(scope, sharingStarted, initialValue)
 * ```
 *
 * @see buildColdConflatedFlow
 */
fun <T> KairosBuilder.buildStateFlow(
    state: State<T>,
    scope: CoroutineScope,
    sharingStarted: SharingStarted,
    initialValue: T,
): StateFlow<T> = buildColdConflatedFlow(state).stateIn(scope, sharingStarted, initialValue)

/**
 * Convenience shorthand for:
 * ```
 *     buildColdConflatedFlow(spec).stateIn(scope, sharingStarted, initialValue)
 * ```
 *
 * @see buildColdConflatedFlow
 */
fun <T> KairosBuilder.buildStateFlow(
    spec: BuildSpec<State<T>>,
    scope: CoroutineScope,
    sharingStarted: SharingStarted,
    initialValue: T,
): StateFlow<T> = buildColdConflatedFlow(spec).stateIn(scope, sharingStarted, initialValue)

/**
 * Like [KairosBuilder.buildState], but also registers the returned [State] with [registry], such
 * that the current value is printed with the label [name] when registry is
 * [printed][Printable.print].
 *
 * @see KairosBuilder.buildState
 */
fun <T> KairosBuilder.buildDumpableState(
    registry: PrintableRegistry,
    name: String,
    block: BuildScope.() -> State<T>,
): State<T> = buildState { block().also { registerPrintableState(it, registry, name) } }

/**
 * Like [KairosBuilder.buildIncremental], but also registers the returned [Incremental] with
 * [registry], such that the current value is printed with the label [name] when registry is
 * [printed][Printable.print].
 *
 * @see KairosBuilder.buildIncremental
 */
fun <K, V> KairosBuilder.buildDumpableIncremental(
    registry: PrintableRegistry,
    name: String,
    block: BuildScope.() -> Incremental<K, V>,
): Incremental<K, V> =
    buildIncremental(name) { block().also { registerPrintableState(it, registry, name) } }

/**
 * Like [KairosBuilder.buildIncremental], but also registers the returned [Incremental] with
 * [registry], such that the current value is printed with the label [name] when registry is
 * [printed][Printable.print].
 *
 * @see KairosBuilder.buildIncremental
 */
fun <K, V : Printable> KairosBuilder.buildNestedDumpableIncremental(
    registry: PrintableRegistry,
    name: String,
    keyToString: (K) -> String = { it.toString() },
    block: BuildScope.() -> Incremental<K, V>,
): Incremental<K, V> =
    buildIncremental(name) {
        block().also {
            registerNestedPrintableState(
                it.map { printableMap ->
                    Printable {
                        for ((key, printable) in printableMap) {
                            printNested(keyToString(key), printable)
                        }
                    }
                },
                registry,
                name,
            )
        }
    }
