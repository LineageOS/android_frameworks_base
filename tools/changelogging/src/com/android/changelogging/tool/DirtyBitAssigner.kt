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

package com.android.changelogging.tool

class DirtyBitAssigner {
    fun assign(graph: TrackedGraph) {
        for (type in graph.types) {
            if (type.isImmutable) {
                continue
            }

            var nextIndex = 0

            type.fields
                // Skip immutable fields (just can't become dirty)
                .filter { !it.isImmutable }
                // Skip final fields (can't become dirty through re-assignment),
                // unless they are collections (can become dirty through mutator method calls).
                .filter { !it.isFinal || it.collectionType != CollectionType.NONE }
                .sortedBy { it.name }
                .forEach { it.dirtyBitIndex = nextIndex++ }
        }
    }
}
