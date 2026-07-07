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

package com.android.systemui.util.collection.kairos

import com.android.systemui.kairos.Events
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.KairosScope
import com.android.systemui.kairos.KeyedEvents
import com.android.systemui.kairos.State
import com.android.systemui.kairos.StateScope
import com.android.systemui.kairos.Stateful
import com.android.systemui.kairos.flatten
import com.android.systemui.kairos.groupByKey
import com.android.systemui.kairos.map
import com.android.systemui.kairos.mapCheap
import com.android.systemui.kairos.mapCheapUnsafe
import com.android.systemui.kairos.mergeLeft
import com.android.systemui.kairos.stateOf
import com.android.systemui.kairos.statefully
import com.android.systemui.kairos.transitions
import com.android.systemui.kairos.unzip
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.getMaybe
import com.android.systemui.kairos.util.maybeOf
import com.android.systemui.kairos.util.orError

/**
 * Associates a [State] of an [Iterable] of [T]s into an [Incremental] of [K] and [V]s.
 *
 * The [Incremental] will reflect when entries with unique keys of type [K] appear and disappear in
 * the source list. Consecutive updates to the source state where [K] exists in each will not result
 * in additional updates to the incremental for the entry with key [K]. Instead, these updates will
 * be folded into a single value of type [V], by invoking [initializeValue].
 *
 * [extractKey] is invoked for each entry in the list to obtain its key. [initializeValue] is
 * invoked when a key [K] newly appears; the [State] parameter is a [State] that tracks the current
 * [T] in the list associated with key [K].
 */
fun <T, K, V> State<Iterable<T>>.associateIncrementally(
    extractKey: KairosScope.(T) -> K,
    initializeValue: StateScope.(K, State<T>) -> V,
): Stateful<Incremental<K, V>> = statefully {
    val mapState: State<Map<K, T>> = map { list -> list.associateBy { extractKey(it) } }

    // Allows efficient lookup of removal events for a given key. This is a forward-ref; it is
    // defined below where diffs are calculated between the upstream state updates.
    lateinit var removalsByKey: KeyedEvents<K, T>

    fun value(key: K, initialValue: T): Stateful<V> = statefully {
        // Unsafe lookup of current value. Right now, sampling this state will produce a
        // Maybe.absent value; the entry is *about* to be added (i.e. incoming in the [changes]) but
        // is not yet present.
        val untruncated: State<Maybe<T>> = mapState.map { it.getMaybe(key) }
        // Event fired when the key leaves the upstream state.
        val deathEvent: Events<T> = removalsByKey[key].nextOnly()
        // Looks up the current value in the upstream state.
        val truncated: State<T> =
            mergeLeft(
                    // On death: no longer present, so change to a constant state containing the
                    // last value
                    deathEvent.mapCheap { lastValue -> stateOf(maybeOf(lastValue)) },
                    // Immediate future: will be present after this transaction, so just lookup in
                    // [untruncated]
                    now.mapCheap { untruncated },
                )
                // Right now: not present in the upstream state, so start with a constant state
                // containing [initialValue] (taken from [changes])
                .holdState(stateOf(maybeOf(initialValue)))
                .flatten()
                // All bases are covered, we can safely unwrap the Maybe.
                .mapCheapUnsafe { it.orError { "Missing value for key $key" } }
        initializeValue(key, truncated)
    }

    // Calculate diffs between upstream state updates.
    val (statefulPatches: Events<Map<K, Maybe<Stateful<V>>>>, removals: Events<Map<K, T>>) =
        mapState.transitions
            .map { (oldMap, newMap) ->
                val patch = mutableMapOf<K, Maybe<Stateful<V>>>()
                val removals = mutableMapOf<K, T>()
                for ((key, lastValue) in oldMap) {
                    if (key !in newMap) {
                        removals[key] = lastValue
                        patch[key] = maybeOf()
                    }
                }
                for ((key, initialValue) in newMap) {
                    if (key !in oldMap) {
                        patch[key] = maybeOf(value(key, initialValue))
                    }
                }
                patch to removals
            }
            .unzip()
    removalsByKey = removals.groupByKey()

    val initialStatefuls = deferredStateScope {
        mapState.sample().mapValues { (key, initialValue) -> value(key, initialValue) }
    }
    statefulPatches.holdLatestStatefulForKey(initialStatefuls)
}

/**
 * Associates a [State] of an [Iterable] of [T]s into an [Incremental] of [K] and [T]s.
 *
 * The [Incremental] will reflect when entries with unique keys of type [K] appear and disappear in
 * the source list. Consecutive updates to the source state where [K] exists in each will not result
 * in additional updates to the incremental for the entry with key [K]. Instead, these updates will
 * be folded into a single [State] that tracks the current [T] in the list associated with key [K].
 *
 * [extractKey] is invoked for each entry in the list to obtain its key.
 *
 * @see associateIncrementally
 */
fun <T, K> State<Iterable<T>>.associateIncrementallyBy(
    extractKey: KairosScope.(T) -> K
): Stateful<Incremental<K, State<T>>> = associateIncrementally(extractKey) { _, v -> v }
