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

import com.android.systemui.kairos.util.NameData

internal fun interface DeferredAction {
    fun run()
}

internal interface DeferScope {
    fun deferAction(action: DeferredAction)

    fun <R> deferAsync(block: () -> R): Lazy<R>
}

internal class DeferScopeImpl : DeferScope {
    val deferrals = ArrayDeque<DeferredAction>()

    fun drainDeferrals() {
        while (deferrals.isNotEmpty()) {
            deferrals.removeFirst().run()
        }
    }

    override fun deferAction(action: DeferredAction) {
        deferrals.add(action)
    }

    override fun <R> deferAsync(block: () -> R): Lazy<R> =
        lazy(LazyThreadSafetyMode.NONE, block).also { deferrals.add { it.value } }
}

internal class CompletableLazy<T>(
    private var _value: Any? = NoValue,
    private val uninitializedErrorMessage: () -> String,
) : Lazy<T> {

    constructor(
        initialValue: Any? = NoValue,
        name: NameData? = null,
    ) : this(
        initialValue,
        { "CompletableLazy${name?.let { "($it)" }.orEmpty()} accessed before initialized" },
    )

    fun setValue(value: T) {
        check(_value === NoValue) { "CompletableLazy value already set" }
        _value = value
    }

    override val value: T
        get() {
            check(_value !== NoValue) { uninitializedErrorMessage() }
            @Suppress("UNCHECKED_CAST")
            return _value as T
        }

    override fun isInitialized(): Boolean = _value !== NoValue

    private object NoValue
}
