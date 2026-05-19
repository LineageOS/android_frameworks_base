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

import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.coroutineScope
import com.android.systemui.Flags
import com.android.systemui.util.Compile
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * A custom Lifecycle-bound [CoroutineScope] for SystemUI.
 *
 * It operates on the [AndroidUiDispatcher.Main] dispatcher and correctly terminates when the
 * associated [Lifecycle] is destroyed.
 *
 * The standard [androidx.lifecycle.lifecycleScope] is bound to [Dispatchers.Main.immediate]. In
 * contrast, this scope uses [AndroidUiDispatcher.Main], which is specifically designed for
 * Android's UI thread and is synchronized with the Choreographer's frame clock. This alignment
 * ensures that coroutine execution within this scope is better coordinated with the timing of UI
 * frames, which can be crucial for performance and smooth animations in SystemUI.
 *
 * @see androidx.lifecycle.lifecycleScope
 */
class SysUiLifecycleCoroutineScope(
    val lifecycle: Lifecycle,
    override val coroutineContext: CoroutineContext,
) : CoroutineScope, LifecycleEventObserver {

    init {
        if (lifecycle.currentState == Lifecycle.State.DESTROYED) {
            coroutineContext.cancel()
        } else {
            launch {
                if (lifecycle.currentState >= Lifecycle.State.INITIALIZED) {
                    lifecycle.addObserver(this@SysUiLifecycleCoroutineScope)
                } else {
                    coroutineContext.cancel()
                }
            }
        }
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (lifecycle.currentState <= Lifecycle.State.DESTROYED) {
            lifecycle.removeObserver(this)
            coroutineContext.cancel()
            sysuiScopes.remove(lifecycle)
        }
    }
}

// TODO: We use a global WeakHashMap to associate custom scopes with Lifecycle because we don't own
// Lifecycle.
// Ideally, we should:
// - Push for upstream AndroidX changes to support custom dispatchers in Lifecycle utilities.
// - Alternatively, house the lifecycle scope objects in the caller classes to avoid a global cache,
// though this is higher risk.
// Remove this workaround once a cleaner solution is available.
//
// A global thread-safe cache to store custom scopes for Lifecycle instances. Since we don't own the
// Lifecycle class, we cannot store the scope directly on the object. We use a WeakHashMap with
// WeakReference values to prevent circular strong references (Lifecycle -> Scope -> Observer ->
// Lifecycle)
// which would cause memory leaks, allowing both to be garbage collected when no longer in use.
private val sysuiScopes =
    Collections.synchronizedMap(WeakHashMap<Lifecycle, WeakReference<CoroutineScope>>())

/**
 * Returns a [CoroutineScope] tied to this [LifecycleOwner]'s [Lifecycle] and bound to
 * [AndroidUiDispatcher.Main].
 *
 * This provides convenient access to the custom scope for UI components (like Keyguard, Biometrics)
 * that operate on a [LifecycleOwner] context (for example, inside repeatWhenAttached).
 */
val LifecycleOwner.sysuiLifecycleScope: CoroutineScope
    get() = lifecycle.sysuiLifecycleScope

/**
 * Returns a cached [CoroutineScope] tied to this [Lifecycle] and bound to
 * [AndroidUiDispatcher.Main].
 *
 * The scope is cached in a global map using [WeakReference] values to break the circular reference
 * cycle (`Lifecycle -> Scope -> Lifecycle` via the observer list), ensuring proper garbage
 * collection.
 *
 * Falls back to [Lifecycle.coroutineScope] if the [uiDispatcherForSysuiLifecycle] flag is disabled
 * or if running in a test environment (detected via [isTest]).
 */
val Lifecycle.sysuiLifecycleScope: CoroutineScope
    get() {
        if (!Flags.uiDispatcherForSysuiLifecycle() || isTest) {
            return this.coroutineScope
        }
        synchronized(sysuiScopes) {
            val ref = sysuiScopes.get(this)
            var scope = ref?.get()
            if (scope == null) {
                val scopeJob = SupervisorJob()
                val scopeContext = AndroidUiDispatcher.Main + scopeJob
                scope = SysUiLifecycleCoroutineScope(this, scopeContext)
                sysuiScopes.put(this, WeakReference(scope))
            }
            return scope
        }
    }

// Detects if the test environment has replaced the Main dispatcher (e.g. via Dispatchers.setMain).
// If so, we must fall back to the standard coroutineScope to respect the test dispatcher.
private val isTest by lazy {
    val mainName = Dispatchers.Main.javaClass.name
    Compile.IS_DEBUG &&
        (mainName.contains("kotlinx.coroutines.test") || mainName.contains("Unconfined"))
}
