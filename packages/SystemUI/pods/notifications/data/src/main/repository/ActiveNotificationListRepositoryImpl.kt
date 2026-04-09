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

import com.android.systemui.Dumpable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dump.DumpManager
import com.android.systemui.dump.util.asIndenting
import com.android.systemui.dump.util.printCollection
import com.android.systemui.dump.util.printSection
import com.android.systemui.dump.util.println
import com.android.systemui.notifications.data.model.NotifStats
import java.io.PrintWriter
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow

@SysUISingleton
class ActiveNotificationListRepositoryImpl @Inject constructor(dumpManager: DumpManager) :
    Dumpable, ActiveNotificationListRepository {
    override val activeNotifications: MutableStateFlow<ActiveNotificationsStore> =
        MutableStateFlow(ActiveNotificationsStoreImpl())
    override val hasFilteredOutSeenNotifications = MutableStateFlow(false)
    override val notifStats = MutableStateFlow(NotifStats.empty)
    override val topOngoingNotificationKey = MutableStateFlow<String?>(null)
    override val topUnseenNotificationKey = MutableStateFlow<String?>(null)

    init {
        dumpManager.registerCriticalDumpable(this)
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.asIndenting().run {
            println("hasFilteredOutSeenNotifications", hasFilteredOutSeenNotifications.value)
            println("topOngoingNotificationKey", topOngoingNotificationKey.value)
            println("topUnseenNotificationKey", topUnseenNotificationKey.value)
            printSection("notifStats") {
                val stats = notifStats.value
                println("hasClearableSilentNotifs", stats.hasClearableSilentNotifs)
                println("hasClearableAlertingNotifs", stats.hasClearableAlertingNotifs)
                println("hasNonClearableSilentNotifs", stats.hasNonClearableSilentNotifs)
                println("hasNonClearableAlertingNotifs", stats.hasNonClearableAlertingNotifs)
            }
            printSection("activeNotifications") {
                val store = activeNotifications.value
                printCollection("bundles", store.bundles.values)
                printCollection("groups", store.groups.values)
                printCollection("individuals", store.individuals.values)
                printCollection("renderList", store.renderList)
                printCollection("rankingsMap", store.rankingsMap.entries) { (key, rank) ->
                    append(key).append("=").println(rank)
                }
            }
        }
    }
}
