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

package com.android.systemui.notifications.visualalerts.briefs.domain.interactor

import android.annotation.SuppressLint
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.notifications.data.repository.ActiveNotificationListRepository
import com.android.systemui.notifications.data.repository.ActiveNotificationsStore
import com.android.systemui.notifications.data.repository.ActiveNotificationsStore.Key
import com.android.systemui.notifications.visualalerts.briefs.domain.model.NotificationBriefModel
import com.android.systemui.notifications.visualalerts.briefs.shared.NotificationBriefs
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRepository
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@SysUISingleton
class NotificationBriefsInteractorImpl
@Inject
constructor(hunRepo: HeadsUpRepository, listRepo: ActiveNotificationListRepository) :
    NotificationBriefsInteractor {

    @SuppressLint("SharedFlowCreation") private val _briefClicked = MutableSharedFlow<String>()
    override val briefClicked: SharedFlow<String> = _briefClicked.asSharedFlow()

    override val currentBrief: Flow<NotificationBriefModel?> =
        if (NotificationBriefs.isEnabled) {
            hunRepo.activeHeadsUpRows
                .flatMapLatestConflated { rows ->
                    if (rows.isEmpty()) {
                        flowOf(null)
                    } else {
                        combine(rows.map { r -> r.pinnedStatus.map { s -> s to r } }) { sAndRs ->
                            sAndRs
                                .firstOrNull { (pinnedStatus, row) ->
                                    pinnedStatus == PinnedStatus.Briefing
                                }
                                ?.second
                                ?.key
                        }
                    }
                }
                .distinctUntilChanged()
                .flatMapLatestConflated { topKey ->
                    if (topKey == null) {
                        flowOf(null)
                    } else {
                        listRepo.activeNotifications.map { store: ActiveNotificationsStore ->
                            // topKey will only ever be an individual entry. If a group is
                            // alerting, then topKey points to the group's summary.
                            store.individuals[topKey]?.briefContent?.let {
                                NotificationBriefModel(it, Key.Individual(topKey))
                            }
                        }
                    }
                }
                .distinctUntilChanged()
        } else {
            flowOf(null)
        }

    override suspend fun requestBriefToHeadsUp(key: Key.Individual) {
        if (NotificationBriefs.isUnexpectedlyInLegacyMode()) {
            return
        }
        _briefClicked.emit(key.key)
    }
}
