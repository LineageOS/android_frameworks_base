/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 *
 */

package com.android.systemui.statusbar.notification.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.notifications.data.model.ActiveBundleModel
import com.android.systemui.notifications.data.model.ActiveNotificationGroupModel
import com.android.systemui.notifications.data.model.ActiveNotificationModel
import com.android.systemui.notifications.data.model.ActivePipelineEntryModel
import com.android.systemui.notifications.data.model.CallType
import com.android.systemui.notifications.data.model.NotifStats
import com.android.systemui.notifications.data.repository.ActiveNotificationListRepository
import com.android.systemui.notifications.data.repository.ActiveNotificationsStore
import com.android.systemui.notifications.data.repository.get
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

@SysUISingleton
class ActiveNotificationsInteractor
@Inject
constructor(
    private val repository: ActiveNotificationListRepository,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    /**
     * List of top-level entries in the notification stack that are backed by a notification.
     *
     * This omits bundles and bundled notifications; the bundle is top-level, and it is not backed
     * by a notification.
     */
    val topLevelRepresentativeNotifications: Flow<List<ActiveNotificationModel>> =
        repository.activeNotifications
            .map { store -> topLevelRepresentativeModels(store) }
            .flowOn(backgroundDispatcher)

    /**
     * Flattened list of Notifications actively presented to the user in the notification stack, in
     * order.
     */
    val allRepresentativeNotifications: Flow<Map<String, ActiveNotificationModel>> =
        repository.activeNotifications.map { store -> store.individuals }

    /** Size of the flattened list of Notifications actively presented in the stack. */
    val allNotificationsCount: Flow<Int> =
        repository.activeNotifications.map { store -> store.individuals.size }

    /**
     * The same as [allNotificationsCount], but without flows, for easy access in synchronous code.
     */
    val allNotificationsCountValue: Int
        get() = repository.activeNotifications.value.individuals.size

    /**
     * The notifications that are promoted and ongoing.
     *
     * This *may* include ongoing call notifications if the call notification also meets promotion
     * criteria.
     */
    val promotedOngoingNotifications: Flow<List<ActiveNotificationModel>> =
        topLevelRepresentativeNotifications
            .map { notifs -> notifs.filter { it.promotedContent != null } }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    /**
     * The priority ongoing call notification, or null if there is no ongoing call.
     *
     * The output model is guaranteed to have [ActiveNotificationModel.callType] to be equal to
     * [CallType.Ongoing].
     *
     * TODO(b/405980327): Update this flow to allow multiple calls at the same time (at which point
     *   we may just merge this with [promotedOngoingNotifications]).
     */
    val ongoingCallNotification: Flow<ActiveNotificationModel?> =
        allRepresentativeNotifications
            .map { notifMap ->
                notifMap.values
                    .filter { it.isOngoingCallNotification() }
                    // Once a call has started, its `whenTime` should stay the same, so we can use
                    // it as a stable sort value.
                    .minByOrNull { it.whenTime }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    /** Are any notifications being actively presented in the notification stack? */
    val areAnyNotificationsPresent: Flow<Boolean> =
        repository.activeNotifications
            .map { it.renderList.isNotEmpty() }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    /**
     * The same as [areAnyNotificationsPresent], but without flows, for easy access in synchronous
     * code.
     */
    val areAnyNotificationsPresentValue: Boolean
        get() = repository.activeNotifications.value.renderList.isNotEmpty()

    /**
     * Map of notification key to rank, where rank is the 0-based index of the notification in the
     * system server, meaning that in the unfiltered flattened list of notification entries. Used
     * for logging purposes.
     *
     * @see [com.android.systemui.statusbar.notification.stack.ui.view.NotificationStatsLogger].
     */
    val activeNotificationRanks: Flow<Map<String, Int>> =
        repository.activeNotifications.map { store -> store.rankingsMap }

    /** Are there are any notifications that can be cleared by the "Clear all" button? */
    val hasClearableNotifications: Flow<Boolean> =
        repository.notifStats
            .map { it.hasClearableAlertingNotifs || it.hasClearableSilentNotifs }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    val hasClearableAlertingNotifications: Flow<Boolean> =
        repository.notifStats
            .map { it.hasClearableAlertingNotifs }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    val hasNonClearableSilentNotifications: Flow<Boolean> =
        repository.notifStats
            .map { it.hasNonClearableSilentNotifs }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    fun setNotifStats(notifStats: NotifStats) {
        repository.notifStats.value = notifStats
    }

    /**
     * Returns the representative model for each top-level entry in the [store]. By definition, this
     * will omit bundles, which are always top-level and do not have a representative entry.
     */
    private fun topLevelRepresentativeModels(
        store: ActiveNotificationsStore
    ): List<ActiveNotificationModel> =
        store.renderList.mapNotNull { key -> representativeModelForKey(store, key) }

    private fun representativeModelForKey(
        store: ActiveNotificationsStore,
        key: ActiveNotificationsStore.Key,
    ): ActiveNotificationModel? {
        val entry: ActivePipelineEntryModel =
            store[key] ?: error("Could not find entry with key=$key in active notif store.")
        return when (entry) {
            is ActiveNotificationGroupModel -> entry.summary
            is ActiveNotificationModel -> entry
            is ActiveBundleModel -> null
        }
    }

    companion object {
        fun ActiveNotificationModel.isOngoingCallNotification() = this.callType == CallType.Ongoing
    }
}
