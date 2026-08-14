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

package com.android.systemui.statusbar.notification.stack.data.repository

import com.android.internal.logging.InstanceId
import com.android.systemui.animation.Expandable
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRepository
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.headsup.AlertingMediaEntryImpl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

val Kosmos.headsUpNotificationRepository by Fixture { FakeHeadsUpNotificationRepository() }

class FakeHeadsUpNotificationRepository : HeadsUpRepository {
    override val isHeadsUpAnimatingAway: MutableStateFlow<Boolean> = MutableStateFlow(false)

    val orderedHeadsUpRows = MutableStateFlow(emptyList<HeadsUpRowRepository>())
    override val topHeadsUpRow: Flow<HeadsUpRowRepository?> =
        orderedHeadsUpRows.map { it.firstOrNull() }.distinctUntilChanged()
    override val activeHeadsUpRows: Flow<Set<HeadsUpRowRepository>> =
        orderedHeadsUpRows.map { it.toSet() }.distinctUntilChanged()
    override val isTrackingHeadsUp: MutableStateFlow<Boolean> = MutableStateFlow(false)

    override val hunExpandables: MutableStateFlow<Map<String, Expandable>> =
        MutableStateFlow(mapOf())

    override val visibleHuns: MutableStateFlow<Set<String>> = MutableStateFlow(setOf())

    override fun isHeadsUpEntry(key: String): Boolean =
        orderedHeadsUpRows.value.any { it.key == key }

    override fun setHeadsUpAnimatingAway(animatingAway: Boolean) {
        isHeadsUpAnimatingAway.value = animatingAway
    }

    var snoozeCalled = false

    override fun snooze() {
        snoozeCalled = true
    }

    override fun unpinAll(userUnPinned: Boolean, reason: String) {
        orderedHeadsUpRows.value.forEach { row ->
            (row.pinnedStatus as? MutableStateFlow<PinnedStatus>)?.value = PinnedStatus.NotPinned
        }
    }

    override fun releaseAfterExpansion() {
        // do nothing
    }

    override fun setTrackingHeadsUp(isTrackingHeadsUp: Boolean) {
        this.isTrackingHeadsUp.value = isTrackingHeadsUp
    }

    data class RemovedNotification(
        val key: String,
        val releaseImmediately: Boolean,
        val reason: String,
    )

    val removedNotifications = mutableListOf<RemovedNotification>()
    val removedAlerts = mutableListOf<String>()

    override fun removeNotification(
        key: String,
        releaseImmediately: Boolean,
        reason: String,
    ): Boolean {
        removedNotifications.add(RemovedNotification(key, releaseImmediately, reason))
        return true
    }

    override fun removeAlertImmediately(key: String) {
        removedAlerts.add(key)
    }

    fun setNotifications(notifications: List<HeadsUpRowRepository>) {
        this.orderedHeadsUpRows.value = notifications.toList()
    }

    fun setNotifications(vararg notifications: HeadsUpRowRepository) {
        this.orderedHeadsUpRows.value = notifications.toList()
    }

    override fun showMediaAlert(sessionId: InstanceId): HeadsUpRowRepository {
        val entry = AlertingMediaEntryImpl(sessionId)
        if (StatusBarHeadline.isEnabled) {
            entry.expandable.markWaitingToAnimateIn()
        }
        val showMediaAlertRow = FakeHeadsUpRowRepository(key = entry.key, elementKey = entry)
        orderedHeadsUpRows.value += showMediaAlertRow
        return showMediaAlertRow
    }

    val pausedTimers = mutableMapOf<String, Boolean>()
    val resetTimeoutKeys = mutableListOf<String>()

    override fun setHeadsUpDismissTimerPaused(key: String, paused: Boolean) {
        pausedTimers[key] = paused
    }

    override fun resetTimeout(key: String) {
        resetTimeoutKeys.add(key)
    }
}

class FakeHeadsUpRowRepository(
    override val key: String = "fake_key",
    override val elementKey: Any = "fake_element_key",
    override val pinnedStatus: MutableStateFlow<PinnedStatus> =
        MutableStateFlow(PinnedStatus.NotPinned),
) : HeadsUpRowRepository
