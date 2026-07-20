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

package com.android.systemui.utils.lifecycle

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle as androidxRepeatOnLifecycle
import com.android.systemui.Flags
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A custom mirror of [androidx.lifecycle.repeatOnLifecycle] designed for SystemUI.
 *
 * Runs the given [block] in a new coroutine when this [Lifecycle] is at least in [state] and
 * cancels it when it falls below [state].
 *
 * Key differences:
 * 1. Runs the block in the current coroutine context (instead of forcing
 *    [Dispatchers.Main.immediate]). This allows it to preserve the caller's coroutine context and
 *    run on [AndroidUiDispatcher.Main] when invoked from [sysuiLifecycleScope].
 * 2. Enforces that it must be called from the main thread.
 *
 * For detailed documentation on behavior and lifecycle states, please refer to the standard
 * [androidx.lifecycle.repeatOnLifecycle].
 */
// TODO: Remove this custom implementation once upstream AndroidX repeatOnLifecycle supports custom
// dispatchers.
suspend fun Lifecycle.repeatOnLifecycle(
    state: Lifecycle.State,
    block: suspend CoroutineScope.() -> Unit,
) {
    if (!Flags.uiDispatcherForSysuiLifecycle()) {
        return androidxRepeatOnLifecycle(state, block)
    }

    require(state !== Lifecycle.State.INITIALIZED) {
        "repeatOnLifecycle cannot start work with the INITIALIZED lifecycle state."
    }
    require(currentState !== Lifecycle.State.DESTROYED) {
        "repeatOnLifecycle cannot start after its input Lifecycle has already been destroyed."
    }
    require(Looper.getMainLooper().thread === Thread.currentThread()) {
        "repeatOnLifecycle must be called from the main thread."
    }

    coroutineScope {
        var launchedJob: Job? = null
        var observer: LifecycleEventObserver? = null
        try {
            suspendCancellableCoroutine<Unit> { cont ->
                val startWorkEvent = Lifecycle.Event.upTo(state)
                val cancelWorkEvent = Lifecycle.Event.downFrom(state)
                val mutex = Mutex()
                observer = LifecycleEventObserver { _, event ->
                    if (event == startWorkEvent) {
                        launchedJob =
                            this@coroutineScope.launch {
                                mutex.withLock { coroutineScope { block() } }
                            }
                        return@LifecycleEventObserver
                    }
                    if (event == cancelWorkEvent) {
                        launchedJob?.cancel()
                        launchedJob = null
                    }
                    if (event == Lifecycle.Event.ON_DESTROY) {
                        cont.resume(Unit)
                    }
                }
                this@repeatOnLifecycle.addObserver(observer as LifecycleEventObserver)
            }
        } finally {
            launchedJob?.cancel()
            observer?.let { this@repeatOnLifecycle.removeObserver(it) }
        }
    }
}

/**
 * [LifecycleOwner]'s extension function for [Lifecycle.repeatOnLifecycle] to allow an easier call
 * to the API from LifecycleOwners such as Activities and Fragments.
 */
public suspend fun LifecycleOwner.repeatOnLifecycle(
    state: Lifecycle.State,
    block: suspend CoroutineScope.() -> Unit,
): Unit = lifecycle.repeatOnLifecycle(state, block)
