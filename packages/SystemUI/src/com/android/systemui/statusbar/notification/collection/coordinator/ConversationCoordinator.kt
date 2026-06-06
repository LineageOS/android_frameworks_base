/*
 * Copyright (C) 2020 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.collection.coordinator

import com.android.systemui.notifications.stack.shared.BUCKET_PEOPLE
import com.android.systemui.notifications.stack.shared.BUCKET_PRIORITY_PEOPLE
import com.android.systemui.statusbar.notification.collection.GroupEntry
import com.android.systemui.statusbar.notification.collection.NotifPipeline
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.PipelineEntry
import com.android.systemui.statusbar.notification.collection.coordinator.dagger.CoordinatorScope
import com.android.systemui.statusbar.notification.collection.listbuilder.OnBeforeRenderListListener
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifComparator
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifPromoter
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifSectioner
import com.android.systemui.statusbar.notification.collection.provider.HighPriorityProvider
import com.android.systemui.statusbar.notification.collection.render.NodeController
import com.android.systemui.statusbar.notification.dagger.PeopleHeader
import com.android.systemui.statusbar.notification.icon.ConversationIconManager
import com.android.systemui.statusbar.notification.people.PeopleNotificationIdentifier
import com.android.systemui.statusbar.notification.people.PeopleNotificationIdentifier.Companion.PeopleNotificationType
import com.android.systemui.statusbar.notification.people.PeopleNotificationIdentifier.Companion.TYPE_IMPORTANT_PERSON
import com.android.systemui.statusbar.notification.people.PeopleNotificationIdentifier.Companion.TYPE_NON_PERSON
import javax.inject.Inject

/**
 * A Conversation/People Coordinator that:
 * - Elevates important conversation notifications
 * - Puts conversations into its own people section. @see [NotifCoordinators] for section ordering.
 */
@CoordinatorScope
class ConversationCoordinator
@Inject
constructor(
    private val peopleNotificationIdentifier: PeopleNotificationIdentifier,
    private val conversationIconManager: ConversationIconManager,
    private val highPriorityProvider: HighPriorityProvider,
    @PeopleHeader private val peopleHeaderController: NodeController,
) : Coordinator {

    private val promotedEntriesToSummaryOfSameChannel =
        mutableMapOf<NotificationEntry, NotificationEntry>()

    private val onBeforeRenderListListener = OnBeforeRenderListListener { _ ->
        val unimportantSummaries =
            promotedEntriesToSummaryOfSameChannel.mapNotNull { (promoted, summary) ->
                val originalGroup = summary.parent
                when {
                    originalGroup == null -> null
                    originalGroup == promoted.parent -> null
                    originalGroup.parent == null -> null
                    originalGroup !is GroupEntry -> summary.key
                    originalGroup.summary != summary -> null
                    originalGroup.children.any { it.channel == summary.channel } -> null
                    else -> summary.key
                }
            }
        conversationIconManager.setUnimportantConversations(unimportantSummaries)
        promotedEntriesToSummaryOfSameChannel.clear()
    }

    private val notificationPromoter =
        object : NotifPromoter(TAG) {
            override fun shouldPromoteToTopLevel(entry: NotificationEntry): Boolean {
                val shouldPromote = entry.channel?.isImportantConversation == true
                if (shouldPromote) {
                    val summary = (entry.parent as? GroupEntry)?.summary
                    if (summary != null && entry.channel == summary.channel) {
                        promotedEntriesToSummaryOfSameChannel[entry] = summary
                    }
                }
                return shouldPromote
            }
        }

    val priorityPeopleSectioner =
        object : NotifSectioner("Priority People", BUCKET_PRIORITY_PEOPLE) {
            override fun isInSection(entry: PipelineEntry): Boolean {
                if (BundleUtil.isClassified(entry)) {
                    return false
                }
                return getPeopleType(entry) == TYPE_IMPORTANT_PERSON
            }
        }

    // TODO(b/330193582): Rename to just "People"
    val peopleAlertingSectioner =
        object : NotifSectioner("People(alerting)", BUCKET_PEOPLE) {
            override fun isInSection(entry: PipelineEntry): Boolean {
                if (BundleUtil.isClassified(entry)) {
                    return false
                }
                return (highPriorityProvider.isHighPriorityConversation(entry) ||
                    isConversation(entry))
            }

            override fun getComparator(): NotifComparator? {
                return null
            }

            override fun getHeaderNodeController(): NodeController? =
                conversationHeaderNodeController
        }

    override fun attach(pipeline: NotifPipeline) {
        pipeline.addPromoter(notificationPromoter)
        pipeline.addOnBeforeRenderListListener(onBeforeRenderListListener)
    }

    private fun isConversation(entry: PipelineEntry): Boolean =
        getPeopleType(entry) != TYPE_NON_PERSON

    @PeopleNotificationType
    private fun getPeopleType(entry: PipelineEntry): Int =
        entry.asListEntry()?.representativeEntry?.let {
            peopleNotificationIdentifier.getPeopleNotificationType(it)
        } ?: TYPE_NON_PERSON

    private val notifComparator: NotifComparator =
        object : NotifComparator("People") {
            override fun compare(entry1: PipelineEntry, entry2: PipelineEntry): Int {
                val type1 = getPeopleType(entry1)
                val type2 = getPeopleType(entry2)
                return type2.compareTo(type1)
            }
        }

    // TODO: remove SHOW_ALL_SECTIONS, this redundant method, and peopleHeaderController
    private val conversationHeaderNodeController: NodeController? =
        if (RankingCoordinator.SHOW_ALL_SECTIONS) peopleHeaderController else null

    private companion object {
        private const val TAG = "ConversationCoordinator"
    }
}
