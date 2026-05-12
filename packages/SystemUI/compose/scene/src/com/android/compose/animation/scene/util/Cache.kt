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

package com.android.compose.animation.scene.util

/** A cache to efficiently store a value based on a key. */
internal interface Cache<K : Any, V : Any> {
    fun get(key: K): V
}

/** A high performance cache that memoizes a value based on reference equality (===) of the key. */
internal class ReferenceCache<K : Any, V : Any>(private val computeValue: (K) -> V) : Cache<K, V> {
    private var lastKey: K? = null
    private var lastValue: V? = null

    override fun get(key: K): V {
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
