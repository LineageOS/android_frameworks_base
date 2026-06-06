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

@file:Suppress("FunctionName")

package com.android.compose.animation.scene.util

internal fun <K1 : Any, V : Any> Cache(computeValue: (K1) -> V): ReferenceCache<K1, V> {
    return ReferenceCache(computeValue)
}

internal fun <K1 : Any, K2 : Any, V : Any> Cache(
    computeValue: (K1, K2) -> V
): TwoKeyReferenceCache<K1, K2, V> {
    return TwoKeyReferenceCache(computeValue)
}

/**
 * A high performance cache that memoizes a value based on reference equality (===) of the key.
 *
 * LRU cache with capacity of 1. So only the most recent value can be cached as long as the key is
 * not changing.
 */
internal class ReferenceCache<K : Any, V : Any>(private val computeValue: (K) -> V) {
    private var lastKey: K? = null
    private var lastValue: V? = null

    /**
     * Returns the precomputed value only when the [key] is identical to the last invocation,
     * otherwise computes a new value via [computeValue] and memorizes it.
     */
    fun get(key: K): V {
        val cached = lastValue
        if (lastKey === key && cached != null) {
            return cached
        }
        val newValue = computeValue(key)
        lastValue = newValue
        lastKey = key
        return newValue
    }
}

/**
 * A high performance cache that memoizes a value based on reference equality (===) of two keys.
 *
 * LRU cache with capacity of 1. So only the most recent value can be cached as long as the key is
 * not changing.
 */
internal class TwoKeyReferenceCache<K1 : Any, K2 : Any, V : Any>(
    private val computeValue: (K1, K2) -> V
) {
    private var lastKey1: K1? = null
    private var lastKey2: K2? = null
    private var lastValue: V? = null

    /**
     * Returns the precomputed value only when the keys are identical to the last invocation,
     * otherwise computes a new value via [computeValue] and memorizes it.
     */
    fun get(key1: K1, key2: K2): V {
        val cached = lastValue
        if (lastKey1 === key1 && lastKey2 === key2 && cached != null) {
            return cached
        }
        val newValue = computeValue(key1, key2)
        lastValue = newValue
        lastKey1 = key1
        lastKey2 = key2
        return newValue
    }
}
