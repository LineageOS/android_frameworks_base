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

package com.android.systemui.agenticon.domain.scheduler

import android.graphics.drawable.Icon
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.scheduler.model.SchedulableItem
import com.android.systemui.agenticon.domain.scheduler.model.ScheduledEntry
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AvailableUi
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.google.common.truth.Truth.assertThat
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class BucketQueueTest : SysuiTestCase() {

    private val timeSource = TestTimeSource()
    private lateinit var underTest: BucketQueue

    @Before
    fun setUp() {
        underTest = BucketQueue()
    }

    private fun createTaskWhisper(text: String = "Task Whisper"): ScheduledEntry =
        createEntry(
            SchedulableItem.TaskWhisper(
                AgentTaskEventModel(mainContent = EventMainContentModel(text = text))
            )
        )

    private fun createContextualWhisper(text: String = "Contextual Whisper"): ScheduledEntry =
        createEntry(
            SchedulableItem.ContextualWhisper(
                AgentContextualEventModel(mainContent = EventMainContentModel(text = text))
            )
        )

    private fun createStateIcon(desc: String = "State Icon"): ScheduledEntry =
        createEntry(SchedulableItem.StateIcon(createStateModel(desc)))

    private fun createStateModel(desc: String = "State Icon"): AgentTaskStateModel =
        AgentTaskStateModel(
            icon =
                UntrustedIconModel(
                    icon = Icon.createWithResource("android", android.R.drawable.ic_menu_add),
                    contentDescription = desc,
                    appPackageName = "test.pkg",
                    // Use user 0 for safety. The package name for the app is fake, so this icon is
                    // never loaded
                    userId = 0,
                ),
            clickAction = null,
        )

    private fun createEntry(item: SchedulableItem): ScheduledEntry =
        ScheduledEntry(
            item = item,
            enqueuedAt = timeSource.markNow(),
            result = CompletableDeferred(),
        )

    // =============================================================================================
    // 1. Insertion Positions (atStart = false / true)
    // =============================================================================================

    @Test
    fun enqueue_withAtStartFalse_appendsToTail() {
        val entry1 = createStateIcon("First")
        val entry2 = createStateIcon("Second")

        underTest.enqueue(entry1, atStart = false)
        underTest.enqueue(entry2, atStart = false)

        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(entry1)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(entry2)
    }

    @Test
    fun enqueue_withAtStartTrue_prependsToHead() {
        val entry1 = createStateIcon("First")
        val entry2 = createStateIcon("Second (Prepended)")

        underTest.enqueue(entry1, atStart = false)
        underTest.enqueue(entry2, atStart = true)

        // entry2 was inserted with atStart = true -> polled first
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(entry2)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(entry1)
    }

    @Test
    fun enqueue_mixedAtStartValues_maintainsCorrectRelativeOrder() {
        val end1 = createStateIcon("End 1")
        val start1 = createStateIcon("Start 1")
        val end2 = createStateIcon("End 2")
        val start2 = createStateIcon("Start 2")

        underTest.enqueue(end1, atStart = false) // [End 1]
        underTest.enqueue(start1, atStart = true) // [Start 1, End 1]
        underTest.enqueue(end2, atStart = false) // [Start 1, End 1, End 2]
        underTest.enqueue(start2, atStart = true) // [Start 2, Start 1, End 1, End 2]

        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(start2)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(start1)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(end1)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(end2)
    }

    // =============================================================================================
    // 2. Capacity & Eviction Strategies (QueuePolicy)
    // =============================================================================================

    @Test
    fun enqueue_withinCapacity_doesNotEvict() {
        val entry = createStateIcon("Icon 1")
        var evicted: ScheduledEntry? = null
        underTest.enqueue(entry) { evicted = it }

        assertThat(evicted).isNull()
    }

    @Test
    fun enqueue_capacityOne_evictsPreviousEntry() {
        val whisper1 = createTaskWhisper("Whisper 1")
        val whisper2 = createTaskWhisper("Whisper 2")

        var evicted1: ScheduledEntry? = null
        underTest.enqueue(whisper1) { evicted1 = it }
        assertThat(evicted1).isNull()

        // Capacity is 1 -> whisper1 is evicted via onEvicted callback
        var evicted2: ScheduledEntry? = null
        underTest.enqueue(whisper2) { evicted2 = it }
        assertThat(evicted2).isSameInstanceAs(whisper1)

        // Only whisper2 remains in queue
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(whisper2)
        assertThat(underTest.pollHighestPriority()).isNull()
    }

    @Test
    fun enqueue_exceedsCapacity_dropStart_evictsOldestEntry() {
        // Fill StateIcon bucket (capacity = 9)
        val entries = (1..9).map { createStateIcon("Icon $it") }
        entries.forEach { underTest.enqueue(it) }

        // 10th entry triggers eviction of oldest (Icon 1)
        val entry10 = createStateIcon("Icon 10")
        var evictedViaCallback: ScheduledEntry? = null
        underTest.enqueue(entry10) { evictedViaCallback = it }

        assertThat(evictedViaCallback).isSameInstanceAs(entries[0])

        // Remaining entries: Icon 2..9, then Icon 10
        val remaining = (1..9).mapNotNull { underTest.pollHighestPriority() }
        assertThat(remaining).containsExactlyElementsIn(entries.drop(1) + entry10).inOrder()
    }

    @Test
    fun enqueue_exceedsCapacity_dropStart_withAtStartTrue_evictsHeadAndPrependsNewEntry() {
        // Fill StateIcon bucket (capacity = 9)
        val entries = (1..9).map { createStateIcon("Icon $it") }
        entries.forEach { underTest.enqueue(it) }

        // 10th entry with atStart = true: evicts head (Icon 1) and prepends entry10
        val entry10 = createStateIcon("Icon 10 (Prepended)")
        var evicted: ScheduledEntry? = null
        underTest.enqueue(entry10, atStart = true) { evicted = it }

        assertThat(evicted).isSameInstanceAs(entries[0])

        // Order: Icon 10, Icon 2..9
        val remaining = (1..9).mapNotNull { underTest.pollHighestPriority() }
        assertThat(remaining).containsExactlyElementsIn(listOf(entry10) + entries.drop(1)).inOrder()
    }

    // =============================================================================================
    // 3. Priority Arbitration (peekHighestPriority & pollHighestPriority)
    // =============================================================================================

    @Test
    fun peekHighestPriority_returnsHighestPriorityAcrossBucketsWithoutRemoving() {
        val icon = createStateIcon("State Icon")
        val contextual = createContextualWhisper("Contextual")
        val task = createTaskWhisper("Task")

        underTest.enqueue(icon) // Priority 10
        underTest.enqueue(contextual) // Priority 50
        underTest.enqueue(task) // Priority 100

        // Highest priority is Task (100)
        assertThat(underTest.peekHighestPriority()).isSameInstanceAs(task)
        // Peek does not remove
        assertThat(underTest.peekHighestPriority()).isSameInstanceAs(task)
    }

    @Test
    fun pollHighestPriority_removesAndDrainsInStrictPriorityOrder() {
        val icon1 = createStateIcon("Icon 1")
        val icon2 = createStateIcon("Icon 2")
        val contextual = createContextualWhisper("Contextual")
        val task = createTaskWhisper("Task")

        underTest.enqueue(icon1)
        underTest.enqueue(contextual)
        underTest.enqueue(task)
        underTest.enqueue(icon2)

        // 1. Task Whisper (100)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(task)
        // 2. Contextual Whisper (50)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(contextual)
        // 3. State Icon 1 (10)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(icon1)
        // 4. State Icon 2 (10)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(icon2)
        // 5. Empty -> null
        assertThat(underTest.pollHighestPriority()).isNull()
    }

    @Test
    fun peekAndPoll_whenEmpty_returnsNull() {
        assertThat(underTest.peekHighestPriority()).isNull()
        assertThat(underTest.pollHighestPriority()).isNull()
    }

    @Test
    fun peekHighestPriority_whenAvailableUiIsIcon_skipsWhispersRequiringShortWhisper() {
        val task = createTaskWhisper("Task") // requiredUi = SHORT_WHISPER, priority = 100
        val contextual =
            createContextualWhisper("Contextual") // requiredUi = SHORT_WHISPER, priority = 50
        val icon = createStateIcon("Icon") // requiredUi = ICON, priority = 10

        underTest.enqueue(task)
        underTest.enqueue(contextual)
        underTest.enqueue(icon)

        // When SHORT_WHISPER is available -> Highest is Task (100)
        assertThat(underTest.peekHighestPriority(AvailableUi.SHORT_WHISPER)).isSameInstanceAs(task)

        // When only ICON is available -> Skips Task and Contextual, returns Icon (10)
        assertThat(underTest.peekHighestPriority(AvailableUi.ICON)).isSameInstanceAs(icon)
    }

    @Test
    fun pollHighestPriority_whenAvailableUiIsIcon_returnsOnlyEntriesSatisfyingIcon() {
        val task = createTaskWhisper("Task") // requiredUi = SHORT_WHISPER, priority = 100
        val icon1 = createStateIcon("Icon 1") // requiredUi = ICON, priority = 10
        val icon2 = createStateIcon("Icon 2") // requiredUi = ICON, priority = 10

        underTest.enqueue(task)
        underTest.enqueue(icon1)
        underTest.enqueue(icon2)

        // When only ICON is available -> polls only entries that can display on ICON
        assertThat(underTest.pollHighestPriority(AvailableUi.ICON)).isSameInstanceAs(icon1)
        assertThat(underTest.pollHighestPriority(AvailableUi.ICON)).isSameInstanceAs(icon2)
        assertThat(underTest.pollHighestPriority(AvailableUi.ICON)).isNull()

        // When SHORT_WHISPER is available -> task is still in the queue!
        assertThat(underTest.pollHighestPriority(AvailableUi.SHORT_WHISPER)).isSameInstanceAs(task)
        assertThat(underTest.pollHighestPriority(AvailableUi.SHORT_WHISPER)).isNull()
    }

    @Test
    fun peekAndPoll_whenAvailableUiIsNone_returnsNullAndPreservesQueue() {
        val task = createTaskWhisper("Task")
        val contextual = createContextualWhisper("Contextual")
        val icon = createStateIcon("Icon")

        underTest.enqueue(task)
        underTest.enqueue(contextual)
        underTest.enqueue(icon)

        // When AvailableUi is NONE -> nothing can be displayed
        assertThat(underTest.peekHighestPriority(AvailableUi.NONE)).isNull()
        assertThat(underTest.pollHighestPriority(AvailableUi.NONE)).isNull()

        // All items remain in queue and can be polled when UI becomes available
        assertThat(underTest.pollHighestPriority(AvailableUi.ICON)).isSameInstanceAs(icon)
        assertThat(underTest.pollHighestPriority(AvailableUi.SHORT_WHISPER)).isSameInstanceAs(task)
        assertThat(underTest.pollHighestPriority(AvailableUi.SHORT_WHISPER))
            .isSameInstanceAs(contextual)
        assertThat(underTest.pollHighestPriority(AvailableUi.SHORT_WHISPER)).isNull()
    }

    // =============================================================================================
    // 4. Targeted Entry Removal (remove)
    // =============================================================================================

    @Test
    fun remove_existingEntry_removesFromBucketAndReturnsTrue() {
        val icon1 = createStateIcon("Icon 1")
        val icon2 = createStateIcon("Icon 2")
        val icon3 = createStateIcon("Icon 3")

        underTest.enqueue(icon1)
        underTest.enqueue(icon2)
        underTest.enqueue(icon3)

        val removed = underTest.remove(icon2)

        assertThat(removed).isTrue()
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(icon1)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(icon3)
        assertThat(underTest.pollHighestPriority()).isNull()
    }

    @Test
    fun remove_nonExistentEntry_returnsFalse() {
        val icon1 = createStateIcon("Icon 1")
        val notEnqueued = createStateIcon("Not Enqueued")

        underTest.enqueue(icon1)

        val removed = underTest.remove(notEnqueued)

        assertThat(removed).isFalse()
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(icon1)
    }

    // =============================================================================================
    // 6. Predicate Batch Removal (removeAll)
    // =============================================================================================

    @Test
    fun removeAll_withPredicate_removesOnlyMatchingEntriesAndReturnsList() {
        val task = createTaskWhisper("Task")
        val contextual = createContextualWhisper("Contextual")
        val icon1 = createStateIcon("Icon 1")
        val icon2 = createStateIcon("Icon 2")

        underTest.enqueue(task)
        underTest.enqueue(contextual)
        underTest.enqueue(icon1)
        underTest.enqueue(icon2)

        // Remove only State Icons
        val removed = underTest.removeAll { it is SchedulableItem.StateIcon }

        assertThat(removed).containsExactly(icon1, icon2).inOrder()

        // Whispers remain
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(task)
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(contextual)
        assertThat(underTest.pollHighestPriority()).isNull()
    }

    @Test
    fun removeAll_nullPredicate_removesAllEntriesAcrossAllBuckets() {
        val task = createTaskWhisper("Task")
        val contextual = createContextualWhisper("Contextual")
        val icon = createStateIcon("Icon")

        underTest.enqueue(task)
        underTest.enqueue(contextual)
        underTest.enqueue(icon)

        val removed = underTest.removeAll(predicate = null)

        assertThat(removed).containsExactly(task, contextual, icon)
        assertThat(underTest.peekHighestPriority()).isNull()
        assertThat(underTest.pollHighestPriority()).isNull()
    }

    @Test
    fun removeAll_noMatches_returnsEmptyList() {
        val icon = createStateIcon("Icon")
        underTest.enqueue(icon)

        val removed = underTest.removeAll { it is SchedulableItem.TaskWhisper }

        assertThat(removed).isEmpty()
        assertThat(underTest.pollHighestPriority()).isSameInstanceAs(icon)
    }
}
