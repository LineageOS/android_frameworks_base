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

import com.android.systemui.kairos.BuildScope
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.coalescingEvents
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.maybeOf

/**
 * Creates an [Incremental] from the additions and removals emitted from [builder].
 *
 * [builder] can use [IncrementalBuilderScope.emitAddition] and
 * [IncrementalBuilderScope.emitRemoval] to signify the addition or removal of [T] to or from the
 * collection being tracked.
 *
 * This can be useful when wrapping a callback that returns point-wise updates to an underlying
 * structure. For example:
 * ```
 * // For a callback that updates listeners of the addition and removal of `thing`s
 * interface SomeCallback {
 *   fun thingAdded(thing: T)
 *   fun thingRemoved(thing: T)
 * }
 *
 * // Set up an incremental to track the map of what exists after some time
 * val currentSetOfThings: State<Set<T>> =
 *   builder.buildState {
 *     incremental {
 *       val callback = object : SomeCallback() {
 *         override fun thingAdded(thing: T) = emitAddition(T)
 *         override fun thingRemoved(thing: T) = emitRemoval(T)
 *       }
 *
 *       thingManager.addCallback(callback)
 *       awaitClose { thingManager.removeCallback(callback) }
 *     }
 *     .map { it.keys }
 *   }
 * ```
 */
fun <T> BuildScope.incremental(
    builder: suspend IncrementalBuilderScope<T>.() -> Unit
): Incremental<T, Unit> =
    coalescingEvents(
            initialValue = emptyMapPatch<T, Unit>(),
            coalesce = { acc, new: Pair<T, Maybe<Unit>> ->
                val (key, update) = new
                val existing = acc[key]
                when (existing) {
                    null -> acc + new
                    update -> acc
                    else -> acc - key
                }
            },
        ) {
            val scope =
                object : IncrementalBuilderScope<T> {
                    override fun emitAddition(value: T) {
                        emit(value to maybeOf(Unit))
                    }

                    override fun emitRemoval(value: T) {
                        emit(value to maybeOf())
                    }
                }
            scope.builder()
        }
        .foldStateMapIncrementally()

interface IncrementalBuilderScope<in T> {
    fun emitAddition(value: T)

    fun emitRemoval(value: T)
}

/** A [MapPatch] with no updates. */
fun <K, V> emptyMapPatch() = emptyMap<K, Maybe<V>>()
