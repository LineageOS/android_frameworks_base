/*
 * Copyright (C) 2019 The Android Open Source Project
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
package com.android.systemui.statusbar.notification.collection.coordinator

import android.app.Notification
import android.app.NotificationManager
import android.service.notification.StatusBarNotification
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.notifications.stack.shared.BUCKET_FOREGROUND_SERVICE
import com.android.systemui.statusbar.notification.collection.NotifPipeline
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.PipelineEntry
import com.android.systemui.statusbar.notification.collection.coordinator.dagger.CoordinatorScope
import com.android.systemui.statusbar.notification.collection.coordinator.shared.AnyAnimatedNotificationBackgroundUi
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifComparator
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifPromoter
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifSectioner
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.android.systemui.statusbar.notification.promoted.domain.interactor.PromotedNotificationsInteractor
import com.android.systemui.statusbar.notification.row.NotificationUiEligibilityChecker
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Handles sectioning for various kinds of ongoing notifications. This includes:
 * - Non-min colorized foreground service notifications
 * - Promoted ongoing notifications
 *
 * See [NotifCoordinators] for section ordering priority.
 */
@CoordinatorScope
class OngoingNotifsCoordinator
@Inject
constructor(
    @Application private val mainScope: CoroutineScope,
    private val promotedNotificationsInteractor: PromotedNotificationsInteractor,
    private val eligibilityChecker: NotificationUiEligibilityChecker,
) : Coordinator {
    private var orderedPromotedNotifKeys = emptyList<String>()

    override fun attach(pipeline: NotifPipeline) {
        pipeline.addPromoter(promoter)
        if (AnyAnimatedNotificationBackgroundUi.isEnabled) {
            pipeline.addCollectionListener(animatedBackgroundListener)
        }

        mainScope.launch {
            promotedNotificationsInteractor.orderedChipNotificationKeys.collect { keys ->
                orderedPromotedNotifKeys = keys
                sectioner.invalidateList("updated orderedPromotedNotifKeys")
            }
        }
    }

    private val animatedBackgroundListener =
        object : NotifCollectionListener {
            override fun onEntryBind(entry: NotificationEntry, sbn: StatusBarNotification) {
                if (AnyAnimatedNotificationBackgroundUi.isEnabled) {
                    entry.isEligibleForAnimatedBackground =
                        eligibilityChecker.eligibleForAnimatedBackgroundUi(sbn)
                }
            }
        }

    private val promoter =
        object : NotifPromoter("Ongoing") {
            override fun shouldPromoteToTopLevel(child: NotificationEntry?): Boolean {
                return child?.isPromotedOngoing == true ||
                    child?.isAnimatedBackgroundNotif() == true
            }
        }

    /**
     * Puts foreground service notifications and promoted ongoing notifications into their own
     * section.
     */
    val sectioner =
        object : NotifSectioner("OngoingSectioner", BUCKET_FOREGROUND_SERVICE) {
            override fun isInSection(entry: PipelineEntry): Boolean {
                val notifEntry = entry.asListEntry()?.representativeEntry ?: return false

                if (BundleUtil.isClassified(notifEntry)) {
                    return false
                }
                return notifEntry.isRichOngoing() ||
                    notifEntry.isPromotedNotifChip() ||
                    notifEntry.isAnimatedBackgroundNotif()
            }

            /** get the sort key for any entry in the ongoing section */
            private fun getSortKey(entry: NotificationEntry?): Int {
                if (entry == null) return Int.MAX_VALUE
                // Order all promoted notif keys first, using their order in the list
                val index = orderedPromotedNotifKeys.indexOf(entry.key)
                if (index >= 0) return index
                // Next, prioritize in order:
                return if (entry.isPromotedOngoing) {
                    // 1: Promoted ongoing notifications
                    Int.MAX_VALUE - 2
                } else if (entry.isColorizedForegroundService()) {
                    // 2: Colorized FGS notifications
                    Int.MAX_VALUE - 1
                } else {
                    // 3: Animated background notifications
                    Int.MAX_VALUE
                }
            }

            private fun getSortKey(pipelineEntry: PipelineEntry): Int {
                return getSortKey(pipelineEntry.asListEntry()?.representativeEntry)
            }

            private val ongoingComparator =
                object : NotifComparator("OngoingComparator") {
                    override fun compare(o1: PipelineEntry, o2: PipelineEntry): Int {
                        return getSortKey(o1).compareTo(getSortKey(o2))
                    }
                }

            override fun getComparator(): NotifComparator {
                return ongoingComparator
            }
        }

    private fun NotificationEntry.isPromotedNotifChip(): Boolean {
        return this.importance > NotificationManager.IMPORTANCE_MIN &&
            orderedPromotedNotifKeys.contains(this.key)
    }

    companion object {
        /** Determines if the given notification is an ongoing notification of some sort. */
        fun NotificationEntry.isRichOngoing(): Boolean {
            return this.isPromotedOngoing || isColorizedForegroundService() || isCall()
        }

        private fun NotificationEntry.isColorizedForegroundService(): Boolean {
            val notification = sbn.notification
            return notification.isForegroundService &&
                notification.isColorized &&
                importance > NotificationManager.IMPORTANCE_MIN
        }

        private fun NotificationEntry.isCall(): Boolean {
            val notification = sbn.notification
            return importance > NotificationManager.IMPORTANCE_MIN &&
                notification.isStyle(Notification.CallStyle::class.java)
        }

        private fun NotificationEntry.isAnimatedBackgroundNotif(): Boolean {
            return AnyAnimatedNotificationBackgroundUi.isEnabled &&
                this.isEligibleForAnimatedBackground
        }
    }
}
