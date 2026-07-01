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

package com.android.systemui.kairos

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.getMaybe
import com.android.systemui.kairos.util.maybeOf
import com.android.systemui.kairos.util.orError
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runCurrent
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LoopTests {

    @get:Rule val globalTimeout = Timeout(5, TimeUnit.SECONDS)

    @Test
    fun testRecursiveLoopTimeout() =
        kairosTest(timeout = 5.seconds) { network ->
            println("=== TEST START ===")

            val E = MutableEvents<Events<Unit>>()
            val F = MutableEvents<Events<Unit>>()
            lateinit var A: Events<Unit>
            activateSpec(network) {

                //   E            F
                //   │      ╭─────┼──╮
                //   │      │     │  │
                //   ▼      ▼     ▼  │
                //   Z ───► A ──► B ─┴─► o

                // indirect root: nothing switched in, but connected to patches E
                val Z: Events<Unit> = E.holdState(emptyEvents).switchEvents()
                // currently:
                //   direct: connected to upstream E
                // later on:
                //   indirect: connected to upstream A, but A is indirect, making B indirect
                var B: Events<Events<Unit>> =
                    F.nextOnly().holdState(E).switchEvents().mapCheap { emptyEvents }
                // indirect: upstream is Z, but Z is indirect, making A indirect
                A = B.holdState(Z).switchEvents()

                B.observeSync()
            }

            println("=== BEFORE RUN CURRENT 1 ===")
            runCurrent()

            println("=== ESTABLISH CYCLE ===")
            // connect A to B's upstream
            F.emit(A)

            println("=== BEFORE RUN CURRENT 2 ===")
            runCurrent()
            println("=== TEST END ===")
        }

    @Test
    fun testComplexLoop() = kairosTest { network ->

        // network based off of headline media chip interactor + view model
        val mediaSessions = MutableSharedFlow<List<Int>>()

        activateSpec(network) {

            // HeadlineMediaChipsInteractor
            val chipsById: Incremental<Int, State<Int>> =
                mediaSessions
                    .toState(emptyList())
                    .associateIncrementally(extractKey = { it }) { i: State<Int> ->
                        buildSpec {
                            launchEffect { awaitClose {} }
                            i
                        }
                    }
                    .applyStateful()
                    .applyLatestSpecForKey()

            // HeadlineItemsAdapterImpl
            val mediaChips =
                chipsById.mapLatestBuildForKey { _, session ->
                    launchEffect { awaitClose {} }
                    session
                }
        }

        runCurrent()

        mediaSessions.emit(listOf(1))
        runCurrent()

        mediaSessions.emit(listOf(1, 2))
        runCurrent()

        mediaSessions.emit(listOf(1))
        runCurrent()
    }
}

private fun <T, K, V> State<List<T>>.associateIncrementally(
    extractKey: KairosScope.(T) -> K,
    initializeValue: StateScope.(State<T>) -> V,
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
        initializeValue(truncated)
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
