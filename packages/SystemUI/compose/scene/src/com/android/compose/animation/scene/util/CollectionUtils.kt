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

/** Iterates through the [ImmutableArraySet] without allocating an iterator object. */
inline fun <T> ImmutableArraySet<T>.fastForEach(action: (T) -> Unit) {
    for (i in 0 until size) {
        action(valueAt(i))
    }
}

/** Iterates through the [ImmutableArraySet] without allocating an iterator object. */
inline fun <T> ImmutableArraySet<T>.fastAny(predicate: (T) -> Boolean): Boolean {
    fastForEach { if (predicate(it)) return true }
    return false
}
