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

import androidx.collection.ArraySet

/** Immutable version of a [androidx.collection.ArraySet]. */
class ImmutableArraySet<out E> private constructor(private val delegate: ArraySet<E>) :
    Set<E> by delegate {
    fun indexOf(key: Any?): Int = delegate.indexOf(key)

    fun valueAt(index: Int): E = delegate.valueAt(index)

    override fun equals(other: Any?): Boolean = delegate == other

    override fun hashCode(): Int = delegate.hashCode()

    override fun toString(): String = delegate.toString()

    companion object {
        private val emptySet = ImmutableArraySet<Any>(ArraySet())

        @Suppress("UNCHECKED_CAST")
        fun <E> emptyImmutableArraySet(): ImmutableArraySet<E> = emptySet as ImmutableArraySet<E>

        fun <E> immutableArraySetOf(element: E): ImmutableArraySet<E> {
            val set = ArraySet<E>(1).apply { add(element) }
            return ImmutableArraySet(set)
        }

        fun <E> immutableArraySetOf(element: E, element2: E): ImmutableArraySet<E> {
            val set =
                ArraySet<E>(2).apply {
                    add(element)
                    add(element2)
                }
            return ImmutableArraySet(set)
        }

        fun <E> immutableArraySetOf(element: E, element2: E, element3: E): ImmutableArraySet<E> {
            val set =
                ArraySet<E>(3).apply {
                    add(element)
                    add(element2)
                    add(element3)
                }
            return ImmutableArraySet(set)
        }

        fun <E> immutableArraySetOf(vararg elements: E): ImmutableArraySet<E> {
            if (elements.isEmpty()) return emptyImmutableArraySet()
            val set =
                ArraySet<E>(elements.size).apply {
                    for (element in elements) {
                        add(element)
                    }
                }
            return ImmutableArraySet(set)
        }

        fun <E> immutableArraySetOf(collection: Collection<E>): ImmutableArraySet<E> {
            if (collection.isEmpty()) return emptyImmutableArraySet()
            val set = ArraySet<E>(collection.size).apply { addAll(collection) }
            return ImmutableArraySet(set)
        }

        /**
         * This factory reuses the underlying [ArraySet] as a delegate to avoid reallocating and
         * copying the set for performance reasons.
         *
         * CAUTION! This means that mutating the [this] will also mutate [ImmutableArraySet].
         */
        internal fun <E> ArraySet<E>.toImmutableArraySet(): ImmutableArraySet<E> {
            return ImmutableArraySet(this)
        }
    }
}
