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

package com.android.systemui.agenticon.domain.scheduler

import com.android.systemui.agenticon.domain.scheduler.model.ItemCategory
import com.android.systemui.agenticon.domain.scheduler.model.OverflowBehavior
import com.android.systemui.agenticon.domain.scheduler.model.SchedulableItem
import com.android.systemui.agenticon.domain.scheduler.model.ScheduledEntry
import com.android.systemui.agenticon.shared.model.AvailableUi
import java.util.EnumMap

/**
 * Multi-bucket priority deque container.
 *
 * Manages category-specific deques with independent capacity limits, FIFO/LIFO insertion, and O(1)
 * priority selection.
 */
class BucketQueue {
    private val buckets =
        EnumMap<ItemCategory, ArrayDeque<ScheduledEntry>>(ItemCategory::class.java).apply {
            ItemCategory.entries.forEach { put(it, ArrayDeque()) }
        }

    /**
     * Enqueues [entry] into its category bucket according to its [ScheduledEntry.queuePolicy].
     *
     * @param atStart If true, prepends to the head of the category bucket; otherwise appends to the
     *   tail.
     * @param onOverflow Callback invoked with the evicted [ScheduledEntry] if adding this entry
     *   exceeded category capacity.
     */
    fun enqueue(
        entry: ScheduledEntry,
        atStart: Boolean = false,
        onOverflow: (ScheduledEntry) -> Unit = {},
    ) {
        val deque = buckets.getValue(entry.category)
        val policy = entry.queuePolicy

        if (deque.size >= policy.capacity) {
            val evicted =
                when (policy.onOverflow) {
                    OverflowBehavior.DROP_START -> deque.removeFirst()
                    OverflowBehavior.DROP_END -> deque.removeLast()
                }
            onOverflow(evicted)
        }

        if (atStart) {
            deque.addFirst(entry)
        } else {
            deque.addLast(entry)
        }
    }

    /**
     * Returns the highest priority entry waiting across all non-empty buckets without removing it.
     *
     * @param availableUi The current maximum availableUi
     */
    fun peekHighestPriority(availableUi: AvailableUi = AvailableUi.SHORT_WHISPER): ScheduledEntry? {
        return buckets.entries
            .filter { (category, deque) ->
                deque.isNotEmpty() && availableUi.canDisplay(category.queuePolicy.requiredUi)
            }
            .map { it.value.first() }
            .maxByOrNull { it.priority }
    }

    /**
     * Polls the highest priority entry across all non-empty buckets that can be displayed with
     * [availableUi].
     *
     * @param availableUi The current maximum availableUi
     */
    fun pollHighestPriority(availableUi: AvailableUi = AvailableUi.SHORT_WHISPER): ScheduledEntry? {
        val highest = peekHighestPriority(availableUi) ?: return null
        return buckets.getValue(highest.category).removeFirst()
    }

    /** Returns the current number of entries in [category]'s bucket. */
    fun getBucketSize(category: ItemCategory): Int = buckets.getValue(category).size

    /** Removes a specific [entry] from its category bucket, returning true if it was present. */
    fun remove(entry: ScheduledEntry): Boolean {
        return buckets.getValue(entry.category).remove(entry)
    }

    /** Removes all entries matching [predicate] across all buckets and returns them. */
    fun removeAll(predicate: ((SchedulableItem) -> Boolean)? = null): List<ScheduledEntry> {
        val removed = mutableListOf<ScheduledEntry>()
        buckets.values.forEach { deque ->
            val iterator = deque.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (predicate == null || predicate(entry.item)) {
                    removed.add(entry)
                    iterator.remove()
                }
            }
        }
        return removed
    }
}
