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

/** Iterates through the [ArraySet] without allocating an iterator object. */
internal inline fun <T> ArraySet<T>.fastForEach(action: (T) -> Unit) {
    for (i in 0 until size) {
        action(valueAt(i))
    }
}

/** Iterates through the [ArraySet] without allocating an iterator object. */
internal inline fun <T> ImmutableArraySet<T>.fastForEach(action: (T) -> Unit) {
    for (i in 0 until size) {
        action(valueAt(i))
    }
}

/**
 * Returns `true` if at least one element matches the given [predicate]. Does not allocate an
 * iterator object.
 */
internal inline fun <T> ArraySet<T>.fastAny(predicate: (T) -> Boolean): Boolean {
    for (i in 0 until size) {
        if (predicate(valueAt(i))) return true
    }
    return false
}

/** Returns an [ArraySet] instance containing the distinct elements of this collection. */
internal fun <T> Collection<T>.toArraySet(): ArraySet<T> {
    if (this is ArraySet) return this
    val set = ArraySet<T>()
    set.addAll(this)
    return set
}
