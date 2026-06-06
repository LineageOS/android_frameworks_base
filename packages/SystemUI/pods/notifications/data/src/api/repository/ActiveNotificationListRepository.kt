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

package com.android.systemui.notifications.data.repository

import com.android.systemui.notifications.data.model.ActiveBundleModel
import com.android.systemui.notifications.data.model.ActiveNotificationEntryModel
import com.android.systemui.notifications.data.model.ActiveNotificationGroupModel
import com.android.systemui.notifications.data.model.ActiveNotificationModel
import com.android.systemui.notifications.data.model.ActivePipelineEntryModel
import com.android.systemui.notifications.data.model.NotifStats
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Repository of "active" notifications in the notification list.
 *
 * This repository serves as the boundary between the
 * [com.android.systemui.statusbar.notification.collection.NotifPipeline] and the modern
 * notifications presentation codebase.
 */
interface ActiveNotificationListRepository {
    /** Notifications actively presented to the user in the notification list. */
    val activeNotifications: MutableStateFlow<ActiveNotificationsStore>

    /** Are any already-seen notifications currently filtered out of the active list? */
    val hasFilteredOutSeenNotifications: MutableStateFlow<Boolean>

    /** Stats about the list of notifications attached to the shade */
    val notifStats: MutableStateFlow<NotifStats>

    /** The key of the top ongoing notification */
    val topOngoingNotificationKey: MutableStateFlow<String?>

    /** The key of the top unseen notification */
    val topUnseenNotificationKey: MutableStateFlow<String?>
}

/** Represents the notification list, comprised of groups and individual notifications. */
interface ActiveNotificationsStore {
    /** Notification bundles, stored by key. */
    val bundles: Map<String, ActiveBundleModel>

    /** Notification groups, stored by key. */
    val groups: Map<String, ActiveNotificationGroupModel>

    /** All individual notifications, including top-level and group children, stored by key. */
    val individuals: Map<String, ActiveNotificationModel>

    /**
     * Ordered top-level list of entries in the notification list (either groups or individual),
     * represented as [Key]s. The associated [ActivePipelineEntryModel] can be retrieved by invoking
     * [get].
     */
    val renderList: List<Key>

    /**
     * Map of notification key to rank, where rank is the 0-based index of the notification on the
     * system server, meaning that in the unfiltered flattened list of notification entries.
     */
    val rankingsMap: Map<String, Int>

    /** Unique key identifying an [ActivePipelineEntryModel] in the store. */
    sealed class Key {
        data class Individual(val key: String) : Key()

        data class Group(val key: String) : Key()

        data class Bundle(val key: String) : Key()
    }
}

operator fun ActiveNotificationsStore.get(
    key: ActiveNotificationsStore.Key
): ActivePipelineEntryModel? {
    return when (key) {
        is ActiveNotificationsStore.Key.Bundle -> bundles[key.key]
        is ActiveNotificationsStore.Key.Group -> groups[key.key]
        is ActiveNotificationsStore.Key.Individual -> individuals[key.key]
    }
}

data class ActiveNotificationsStoreImpl(
    override val bundles: Map<String, ActiveBundleModel> = emptyMap(),
    override val groups: Map<String, ActiveNotificationGroupModel> = emptyMap(),
    override val individuals: Map<String, ActiveNotificationModel> = emptyMap(),
    override val renderList: List<ActiveNotificationsStore.Key> = emptyList(),
    override val rankingsMap: Map<String, Int> = emptyMap(),
) : ActiveNotificationsStore {

    /** Mutable builder for an [ActiveNotificationsStore]. */
    class Builder {
        private val bundles = mutableMapOf<String, ActiveBundleModel>()
        private val groups = mutableMapOf<String, ActiveNotificationGroupModel>()
        private val individuals = mutableMapOf<String, ActiveNotificationModel>()
        private val renderList = mutableListOf<ActiveNotificationsStore.Key>()
        private var rankingsMap: Map<String, Int> = emptyMap()

        fun build() =
            ActiveNotificationsStoreImpl(bundles, groups, individuals, renderList, rankingsMap)

        fun addNotifEntry(entry: ActivePipelineEntryModel) {
            when (entry) {
                is ActiveBundleModel -> addBundle(entry)
                is ActiveNotificationEntryModel -> addNotifEntry(entry)
            }
        }

        fun addNotifEntry(entry: ActiveNotificationEntryModel) {
            when (entry) {
                is ActiveNotificationModel -> addIndividualNotif(entry)
                is ActiveNotificationGroupModel -> addNotifGroup(entry)
            }
        }

        fun addIndividualNotif(notif: ActiveNotificationModel) {
            renderList.add(ActiveNotificationsStore.Key.Individual(notif.key))
            trackIndividualNotif(notif)
        }

        fun addNotifGroup(group: ActiveNotificationGroupModel) {
            renderList.add(ActiveNotificationsStore.Key.Group(group.key))
            trackNotifGroup(group)
        }

        fun addBundle(bundle: ActiveBundleModel) {
            renderList.add(ActiveNotificationsStore.Key.Bundle(bundle.key))
            trackBundle(bundle)
        }

        private fun trackNotifEntry(entry: ActiveNotificationEntryModel) {
            when (entry) {
                is ActiveNotificationGroupModel -> trackNotifGroup(entry)
                is ActiveNotificationModel -> trackIndividualNotif(entry)
            }
        }

        private fun trackIndividualNotif(notif: ActiveNotificationModel) {
            individuals[notif.key] = notif
        }

        private fun trackNotifGroup(group: ActiveNotificationGroupModel) {
            groups[group.key] = group
            individuals[group.summary.key] = group.summary
            group.children.forEach { trackIndividualNotif(it) }
        }

        private fun trackBundle(bundle: ActiveBundleModel) {
            bundles[bundle.key] = bundle
            bundle.children.forEach { child -> trackNotifEntry(child) }
        }

        fun setRankingsMap(map: Map<String, Int>) {
            rankingsMap = map.toMap()
        }
    }
}
