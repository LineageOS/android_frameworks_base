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

package com.android.systemui.kairos

import com.android.systemui.kairos.internal.CompletableLazy
import com.android.systemui.kairos.internal.IncrementalImpl
import com.android.systemui.kairos.internal.Init
import com.android.systemui.kairos.internal.InitScope
import com.android.systemui.kairos.internal.NoScope
import com.android.systemui.kairos.internal.constIncremental
import com.android.systemui.kairos.internal.constInit
import com.android.systemui.kairos.internal.init
import com.android.systemui.kairos.internal.mapValuesImpl
import com.android.systemui.kairos.internal.util.hashString
import com.android.systemui.kairos.util.MapPatch
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.NameData
import com.android.systemui.kairos.util.NameTag
import com.android.systemui.kairos.util.NameTaggingDisabled
import com.android.systemui.kairos.util.filterPresentValues
import com.android.systemui.kairos.util.isPresent
import com.android.systemui.kairos.util.map
import com.android.systemui.kairos.util.mapMaybeValues
import com.android.systemui.kairos.util.mapPatchFromFullDiff
import com.android.systemui.kairos.util.maybeOf
import com.android.systemui.kairos.util.nameTag
import com.android.systemui.kairos.util.plus
import com.android.systemui.kairos.util.toNameData
import kotlin.reflect.KProperty

/**
 * A [State] tracking a [Map] that receives incremental updates.
 *
 * [Incremental] allows one to react to the [subset of changes][updates] to the held map, without
 * having to perform a manual diff of the map to determine what changed.
 *
 * @sample com.android.systemui.kairos.KairosSamples.incrementals
 */
sealed class Incremental<K, out V> : State<Map<K, V>>() {
    abstract override val init: Init<IncrementalImpl<K, V>>
}

/**
 * Returns a constant [Incremental] that never changes. [changes] and [updates] are both equivalent
 * to [emptyEvents], and [TransactionScope.sample] will always produce [value].
 */
fun <K, V> incrementalOf(value: Map<K, V>): Incremental<K, V> {
    val nameTag = nameTag { "incrementalOf($value)" }.toNameData("incrementalOf")
    return IncrementalInit(constInit(nameTag, constIncremental(nameTag, value)))
}

/**
 * Returns an [Incremental] that acts as a deferred-reference to the [Incremental] produced by this
 * [Lazy].
 *
 * When the returned [Incremental] is accessed by the Kairos network, the [Lazy]'s
 * [value][Lazy.value] will be queried and used.
 *
 * Useful for recursive definitions.
 *
 * ```
 *   fun <A> Lazy<Incremental<K, V>>.defer() = deferredIncremental { value }
 * ```
 */
fun <K, V> Lazy<Incremental<K, V>>.defer(): Incremental<K, V> = deferInline { value }

/**
 * Returns an [Incremental] that acts as a deferred-reference to the [Incremental] produced by this
 * [DeferredValue].
 *
 * When the returned [Incremental] is accessed by the Kairos network, the [DeferredValue] will be
 * queried and used.
 *
 * Useful for recursive definitions.
 *
 * ```
 *   fun <A> DeferredValue<Incremental<K, V>>.defer() = deferredIncremental { get() }
 * ```
 */
fun <K, V> DeferredValue<Incremental<K, V>>.defer(): Incremental<K, V> = deferInline {
    unwrapped.value
}

/**
 * Returns an [Incremental] that acts as a deferred-reference to the [Incremental] produced by
 * [block].
 *
 * When the returned [Incremental] is accessed by the Kairos network, [block] will be invoked and
 * the returned [Incremental] will be used.
 *
 * Useful for recursive definitions.
 */
fun <K, V> deferredIncremental(block: KairosScope.() -> Incremental<K, V>): Incremental<K, V> =
    deferInline {
        NoScope.block()
    }

/**
 * An [Events] that emits every time this [Incremental] changes, containing the subset of the map
 * that has changed.
 *
 * @see MapPatch
 */
val <K, V> Incremental<K, V>.updates: Events<MapPatch<K, V>>
    get() = updates(nameTag("Incremental.updates").toNameData("Incremental.updates"))

internal fun <K, V> Incremental<K, V>.updates(nameData: NameData) =
    EventsInit(init(nameData) { init.connect(this).patches })

internal class IncrementalInit<K, V>(override val init: Init<IncrementalImpl<K, V>>) :
    Incremental<K, V>()

/**
 * Returns an [Incremental] that tracks the entries of the original incremental, but values replaced
 * with those obtained by applying [transform] to each original entry.
 */
fun <K, V, U> Incremental<K, V>.mapValues(
    transform: KairosScope.(Map.Entry<K, V>) -> U
): Incremental<K, U> =
    mapValues(nameTag("Incremental.mapValues").toNameData("Incremental.mapValues"), transform)

internal fun <K, V, U> Incremental<K, V>.mapValues(
    nameData: NameData,
    transform: KairosScope.(Map.Entry<K, V>) -> U,
): Incremental<K, U> =
    IncrementalInit(
        init(nameData) { mapValuesImpl({ init.connect(this) }, nameData) { NoScope.transform(it) } }
    )

/**
 * A forward-reference to an [Incremental]. Useful for recursive definitions.
 *
 * This reference can be used like a standard [Incremental], but will throw an error if its
 * [loopback] is unset before it is [observed][BuildScope.observe] or
 * [sampled][TransactionScope.sample]. Note that it is safe to invoke
 * [TransactionScope.sampleDeferred] before [loopback] is set, provided the [DeferredValue] is not
 * [queried][DeferredValue.value].
 */
class IncrementalLoop<K, V>
private constructor(
    internal val nameData: NameData,
    uninitializedErrorMessage: () -> String,
    private val alreadySetErrorMessage: () -> String,
) : Incremental<K, V>() {

    /**
     * A forward-reference to an [Incremental]. Useful for recursive definitions.
     *
     * This reference can be used like a standard [Incremental], but will throw an error if its
     * [loopback] is unset before it is [observed][BuildScope.observe] or
     * [sampled][TransactionScope.sample]. Note that it is safe to invoke
     * [TransactionScope.sampleDeferred] before [loopback] is set, provided the [DeferredValue] is
     * not [queried][DeferredValue.value].
     */
    companion object {
        /** Returns a new [IncrementalLoop] with optional debugging information. */
        operator fun <K, V> invoke(
            name: NameTag? = null,
            uninitializedErrorMessage: (() -> String)? = null,
            alreadySetErrorMessage: (() -> String)? = null,
        ): IncrementalLoop<K, V> {
            val nameData = name.toNameData("IncrementalLoop")
            return IncrementalLoop(
                nameData,
                uninitializedErrorMessage
                    ?: {
                        "IncrementalLoop($nameData) accessed before initialized"
                    },
                alreadySetErrorMessage ?: { "IncrementalLoop($nameData) has already been set." },
            )
        }
    }

    private val deferred =
        CompletableLazy<Incremental<K, V>>(uninitializedErrorMessage = uninitializedErrorMessage)

    override val init: Init<IncrementalImpl<K, V>> =
        init(nameData) { deferred.value.init.connect(initScope = this) }

    /**
     * The [Incremental] this reference is referring to. Must be set before this [IncrementalLoop]
     * is [observed][BuildScope.observe].
     */
    var loopback: Incremental<K, V>? = null
        set(value) {
            value?.let {
                check(!deferred.isInitialized()) { alreadySetErrorMessage() }
                deferred.setValue(value)
                field = value
            }
        }

    operator fun getValue(thisRef: Any?, property: KProperty<*>): Incremental<K, V> = this

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: Incremental<K, V>) {
        loopback = value
    }

    override fun toString(): String = "${this::class.simpleName}@$hashString[$nameData]"
}

/**
 * Returns an [Incremental] whose [updates] are calculated by [diffing][mapPatchFromFullDiff] the
 * given [State]'s [transitions].
 */
fun <K, V> State<Map<K, V>>.asIncremental(name: NameTag? = null): Incremental<K, V> {
    val nameData = name.toNameData("State.asIncremental")
    return asIncremental(nameData)
}

/**
 * Returns an [Incremental] that reflects the state of the original [Incremental], but updates
 * entries to contain the current value of the [State] held by associated entry in the original.
 */
fun <K, V> Incremental<K, State<V>>.flattenStateIncrementally(): Incremental<K, V> =
    flattenStateIncrementally(
        nameTag("Incremental.flattenStateIncrementally")
            .toNameData("Incremental.flattenStateIncrementally"),
        this,
    )

/**
 * Returns an [Incremental] that reflects the state of the original [Incremental], but also adds /
 * removes entries based on the state of the original's values.
 */
fun <K, V> Incremental<K, State<Maybe<V>>>.applyStateIncrementally(): Incremental<K, V> =
    applyStateIncrementally(
        nameTag("Incremental.applyStateIncrementally")
            .toNameData("Incremental.applyStateIncrementally"),
        this,
    )

/**
 * Returns an [Incremental] that reflects the state of the original [Incremental], but also adds /
 * removes entries based on the [State] returned from applying [transform] to the original's
 * entries.
 *
 * ```
 *   fun <K, V, U> Incremental<K, V>.mapIncrementalState(
 *       transform: KairosScope.(Map.Entry<K, V>) -> State<Maybe<U>>
 *   ): Incremental<K, U> = mapValues { transform(it) }.applyStateIncrementally()
 * ```
 */
fun <K, V, U> Incremental<K, V>.mapIncrementalState(
    transform: KairosScope.(Map.Entry<K, V>) -> State<Maybe<U>>
): Incremental<K, U> =
    mapIncrementalState(
        nameTag("Incremental.mapIncrementalState").toNameData("Incremental.mapIncrementalState"),
        this,
        transform,
    )

/**
 * Returns an [Incremental] that reflects the state of the original [Incremental], but also adds /
 * removes entries based on the [State] returned from applying [transform] to the original's
 * entries, such that entries are added when that state is `true`, and removed when `false`.
 *
 * ```
 *   fun <K, V> Incremental<K, V>.filterIncrementally(
 *       transform: KairosScope.(Map.Entry<K, V>) -> State<Boolean>
 *   ): Incremental<K, V> = mapIncrementalState { entry ->
 *       transform(entry).map { if (it) Maybe.present(entry.value) else Maybe.absent }
 *   }
 * ```
 */
fun <K, V> Incremental<K, V>.filterIncrementally(
    transform: KairosScope.(Map.Entry<K, V>) -> State<Boolean>
): Incremental<K, V> =
    filterIncrementally(
        nameTag("Incremental.filterIncrementally").toNameData("Incremental.filterIncrementally"),
        this,
        transform,
    )

internal fun <K, V> flattenStateIncrementally(
    nameData: NameData,
    incremental: Incremental<K, State<V>>,
): Incremental<K, V> =
    applyStateIncrementally(
        nameData,
        incremental.mapValues(nameData + "wrapMaybe") { (_, v) -> v.map { maybeOf(it) } },
    )

internal fun <K, V> applyStateIncrementally(
    nameData: NameData,
    incremental: Incremental<K, State<Maybe<V>>>,
): Incremental<K, V> {
    // Pull-based state store: no incremental operators
    val stateStore: State<Map<K, V>> = run {
        val name = nameData + "stateStore"
        incremental.flatMap(name) {
            it.combine(name + "combine").map(name + "presentValues") { it.filterPresentValues() }
        }
    }
    // All additions and updates. Combines structural [updates] to the Incremental and inner
    // [changes] to current State.
    val additionsAndUpdates: Events<MapPatch<K, V>> = run {
        val name = nameData + "additionsAndUpdates"
        mergeEventsIncrementallyPromptly(
            events =
                run {
                    val name = name + "events"
                    incremental.updates(name + "getUpdates").map(name) {
                        it.mapValues { (_, mv) ->
                            mv.map { s ->
                                val initial = now.sample(name + "initial", s) { _, value -> value }
                                mergeLeft(name + "merged", s.changes(name + "changes"), initial)
                            }
                        }
                    }
                },
            store =
                run {
                    val name = name + "changeStore"
                    incremental.mapValues(name) { it.value.changes(name + "changes") }
                },
            nameData = name,
        )
    }
    // Structural removals to the Incremental (via [updates])
    val removals: Events<MapPatch<K, V>> =
        incremental.updates.map(nameData + "removals") { patch ->
            patch.mapMaybeValues { (_, value) ->
                if (value.isPresent()) {
                    maybeOf()
                } else {
                    maybeOf(maybeOf())
                }
            }
        }
    // All patches. Structural removal events take precedence.
    val patches: Events<MapPatch<K, V>> =
        additionsAndUpdates.mergeWith(nameData + "patches", removals) { flat, rem -> flat + rem }
    return IncrementalInit(
        init(nameData) {
            val store = stateStore.init.connect(this)
            IncrementalImpl(
                nameData,
                changes = store.changes,
                patches = patches.init.connect(initScope = this),
                store = store.store,
            )
        }
    )
}

internal fun <K, V, U> mapIncrementalState(
    nameData: NameData,
    incremental: Incremental<K, V>,
    transform: KairosScope.(Map.Entry<K, V>) -> State<Maybe<U>>,
): Incremental<K, U> =
    applyStateIncrementally(
        nameData,
        incremental.mapValues(nameData + "transformValues") { transform(it) },
    )

internal fun <K, V> filterIncrementally(
    nameData: NameData,
    incremental: Incremental<K, V>,
    transform: KairosScope.(Map.Entry<K, V>) -> State<Boolean>,
): Incremental<K, V> =
    mapIncrementalState(nameData, incremental) { entry ->
        transform(entry).map(nameData + { "filter[key=${entry.key}]" }) {
            if (it) maybeOf(entry.value) else maybeOf()
        }
    }

internal fun <K, V> State<Map<K, V>>.asIncremental(nameData: NameData): Incremental<K, V> {
    if (this is Incremental<K, V>) return this

    val hashState = map(nameData + "hashState") { it as? HashMap ?: HashMap(it) }

    val patches =
        transitions.mapNotNull(nameData + "patches") { (old, new) ->
            mapPatchFromFullDiff(old, new).takeIf { it.isNotEmpty() }
        }

    return IncrementalInit(
        init(nameData) {
            val upstream = hashState.init.connect(this)
            IncrementalImpl(nameData, upstream.changes, patches.init.connect(this), upstream.store)
        }
    )
}

private inline fun <K, V> deferInline(
    crossinline block: InitScope.() -> Incremental<K, V>
): Incremental<K, V> =
    IncrementalInit(init(NameTaggingDisabled) { block().init.connect(initScope = this) })
