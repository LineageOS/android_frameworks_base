/*
 * Copyright (C) 2023 The Android Open Source Project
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
package com.android.systemui.statusbar.notification.domain.interactor

import android.app.Notification
import android.app.Notification.CallStyle.CALL_TYPE_INCOMING
import android.app.Notification.CallStyle.CALL_TYPE_ONGOING
import android.app.Notification.CallStyle.CALL_TYPE_SCREENING
import android.app.Notification.CallStyle.CALL_TYPE_UNKNOWN
import android.app.Notification.EXTRA_CALL_TYPE
import android.app.Notification.FLAG_AGENT_TASK_INTERACTION_HIDE_STATUS_BAR_ICON
import android.app.Notification.FLAG_ONGOING_EVENT
import android.app.Notification.MessagingStyle
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.service.notification.StatusBarNotification
import android.util.ArrayMap
import androidx.annotation.VisibleForTesting
import com.android.app.tracing.traceSection
import com.android.internal.logging.InstanceId
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.notifications.content.shared.model.NotificationBriefContentModel
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModels
import com.android.systemui.notifications.data.model.ActiveBundleModel
import com.android.systemui.notifications.data.model.ActiveNotificationEntryModel
import com.android.systemui.notifications.data.model.ActiveNotificationGroupModel
import com.android.systemui.notifications.data.model.ActiveNotificationModel
import com.android.systemui.notifications.data.model.CallType
import com.android.systemui.notifications.data.model.NotifStyle
import com.android.systemui.notifications.data.repository.ActiveNotificationListRepository
import com.android.systemui.notifications.data.repository.ActiveNotificationsStore
import com.android.systemui.notifications.data.repository.ActiveNotificationsStoreImpl
import com.android.systemui.statusbar.StatusBarIconView
import com.android.systemui.statusbar.notification.collection.BundleEntry
import com.android.systemui.statusbar.notification.collection.GroupEntry
import com.android.systemui.statusbar.notification.collection.ListEntry
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.PipelineEntry
import com.android.systemui.statusbar.notification.collection.provider.SectionStyleProvider
import com.android.systemui.statusbar.notification.domain.interactor.RenderNotificationListInteractor.Companion.IS_SCREEN_SHARE_NOTIFICATION
import javax.inject.Inject
import kotlinx.coroutines.flow.update

/**
 * Logic for passing information from the
 * [com.android.systemui.statusbar.notification.collection.NotifPipeline] to the presentation
 * layers.
 */
class RenderNotificationListInteractor
@Inject
constructor(
    private val repository: ActiveNotificationListRepository,
    private val sectionStyleProvider: SectionStyleProvider,
    @param:Main private val context: Context,
) {
    /**
     * Sets the current list of rendered notification entries as displayed in the notification list.
     */
    fun setRenderedList(entries: List<PipelineEntry>) {
        traceSection("RenderNotificationListInteractor.setRenderedList") {
            repository.activeNotifications.update { existingModels ->
                buildActiveNotificationsStore(existingModels, sectionStyleProvider, context) {
                    entries.forEach(::addPipelineEntry)
                    setRankingsMap(entries)
                }
            }
        }
    }

    companion object {
        @VisibleForTesting
        const val IS_SCREEN_SHARE_NOTIFICATION = "android.isScreenShareLiveUpdate"
    }
}

private fun buildActiveNotificationsStore(
    existingModels: ActiveNotificationsStore,
    sectionStyleProvider: SectionStyleProvider,
    context: Context,
    block: ActiveNotificationsStoreBuilder.() -> Unit,
): ActiveNotificationsStore =
    ActiveNotificationsStoreBuilder(existingModels, sectionStyleProvider, context)
        .apply(block)
        .build()

private class ActiveNotificationsStoreBuilder(
    private val existingModels: ActiveNotificationsStore,
    private val sectionStyleProvider: SectionStyleProvider,
    private val context: Context,
) {
    private val builder = ActiveNotificationsStoreImpl.Builder()

    fun build(): ActiveNotificationsStore = builder.build()

    /**
     * Convert a [PipelineEntry] into [ActiveNotificationEntryModel]s, and add them to the
     * [ActiveNotificationsStore]. Special care is taken to avoid re-allocating models if the result
     * would be identical to an existing model (at the expense of additional computations).
     */
    fun addPipelineEntry(entry: PipelineEntry) {
        when (entry) {
            is BundleEntry -> addBundleEntry(entry)
            is ListEntry -> addListEntry(entry)
        }
    }

    private fun addListEntry(entry: ListEntry) {
        when (entry) {
            is GroupEntry -> addGroupEntry(entry)
            is NotificationEntry -> addNotificationEntry(entry)
        }
    }

    private fun addBundleEntry(entry: BundleEntry) {
        val childModels = entry.children.mapNotNull { it.toModel() }
        builder.addBundle(
            existingModels.createOrReuseBundle(
                key = entry.key,
                icon = entry.bundleRepository.bundleIcon.getIcon(context),
                children = childModels,
            )
        )
    }

    private fun addGroupEntry(entry: GroupEntry) {
        entry.toModel()?.let { builder.addNotifGroup(it) }
    }

    private fun addNotificationEntry(entry: NotificationEntry) {
        builder.addIndividualNotif(entry.toModel())
    }

    fun setRankingsMap(entries: List<PipelineEntry>) {
        builder.setRankingsMap(flatMapToRankingsMap(entries))
    }

    private fun flatMapToRankingsMap(entries: List<PipelineEntry>): Map<String, Int> {
        val result = ArrayMap<String, Int>()
        for (entry in entries) {
            when (entry) {
                is BundleEntry -> flatMapToRankingsMap(entry, result)
                is ListEntry -> flatMapToRankingsMap(entry, result)
            }
        }
        return result
    }

    private fun flatMapToRankingsMap(entry: BundleEntry, result: ArrayMap<String, Int>) {
        for (child in entry.children) {
            flatMapToRankingsMap(child, result)
        }
    }

    private fun flatMapToRankingsMap(entry: ListEntry, result: ArrayMap<String, Int>) {
        when (entry) {
            is NotificationEntry -> {
                result[entry.key] = entry.ranking.rank
            }

            is GroupEntry -> {
                entry.summary?.let { summary -> result[summary.key] = summary.ranking.rank }
                for (child in entry.children) {
                    result[child.key] = child.ranking.rank
                }
            }
        }
    }

    private fun ListEntry.toModel(): ActiveNotificationEntryModel? =
        when (this) {
            is GroupEntry -> toModel()
            is NotificationEntry -> toModel()
            else -> null
        }

    private fun GroupEntry.toModel(): ActiveNotificationGroupModel? =
        summary?.let { summary ->
            val summaryModel = summary.toModel()
            val childModels = children.map { it.toModel() }
            existingModels.createOrReuseGroup(
                key = key,
                summary = summaryModel,
                children = childModels,
            )
        }

    private fun NotificationEntry.toModel(): ActiveNotificationModel {
        return existingModels.createOrReuseNotif(
            key = key,
            groupKey = sbn.groupKey,
            whenTime = sbn.notification.`when`,
            isForegroundService = sbn.notification.isForegroundService,
            isOngoingEvent = (sbn.notification.flags and FLAG_ONGOING_EVENT) != 0,
            isAmbient = sectionStyleProvider.isMinimized(this),
            isRowDismissed = isRowDismissed,
            isSilent = sectionStyleProvider.isSilent(this),
            isLastMessageFromReply = isLastMessageFromReply,
            isSuppressedFromStatusBar = shouldSuppressStatusBar(),
            isPulsing = showingPulsing(),
            aodIcon = icons.aodIcon?.sourceIcon,
            shelfIcon = icons.shelfIcon?.sourceIcon,
            statusBarIcon = icons.statusBarIcon?.sourceIcon,
            statusBarChipIconView = icons.statusBarChipIcon,
            uid = sbn.uid,
            packageName = sbn.packageName,
            appName = sbn.notification.loadHeaderAppName(context) ?: "",
            contentIntent = sbn.notification.contentIntent,
            instanceId = sbn.instanceId,
            isGroupSummary = sbn.notification.isGroupSummary,
            bucket = bucket,
            callType = sbn.toCallType(),
            promotedContent = promotedNotificationContentModels,
            briefContent = notificationBriefContentModel,
            requestedPromotion = sbn.notification.isRequestPromotedOngoing,
            isScreenShareNotification = sbn.notification.isScreenShareNotification(),
            isAgentTaskHidingStatusBarIcon = sbn.notification.isAgentTaskHidingStatusBarIcon(),
            notifStyle = notifStyle(sbn.notification),
        )
    }
}

private fun Notification.isAgentTaskHidingStatusBarIcon(): Boolean {
    return (agentInteractionFlags and FLAG_AGENT_TASK_INTERACTION_HIDE_STATUS_BAR_ICON) != 0
}

private fun Notification.isScreenShareNotification(): Boolean {
    return extras.getBoolean(IS_SCREEN_SHARE_NOTIFICATION, false)
}

private fun ActiveNotificationsStore.createOrReuseNotif(
    key: String,
    groupKey: String?,
    whenTime: Long,
    isForegroundService: Boolean,
    isOngoingEvent: Boolean,
    isAmbient: Boolean,
    isRowDismissed: Boolean,
    isSilent: Boolean,
    isLastMessageFromReply: Boolean,
    isSuppressedFromStatusBar: Boolean,
    isPulsing: Boolean,
    aodIcon: Icon?,
    shelfIcon: Icon?,
    statusBarIcon: Icon?,
    statusBarChipIconView: StatusBarIconView?,
    uid: Int,
    packageName: String,
    appName: String,
    contentIntent: PendingIntent?,
    instanceId: InstanceId?,
    isGroupSummary: Boolean,
    bucket: Int,
    callType: CallType,
    promotedContent: PromotedNotificationContentModels?,
    briefContent: NotificationBriefContentModel?,
    requestedPromotion: Boolean,
    isScreenShareNotification: Boolean,
    isAgentTaskHidingStatusBarIcon: Boolean,
    notifStyle: NotifStyle?,
): ActiveNotificationModel {
    return individuals[key]?.takeIf {
        it.isCurrent(
            key = key,
            groupKey = groupKey,
            whenTime = whenTime,
            isForegroundService = isForegroundService,
            isOngoingEvent = isOngoingEvent,
            isAmbient = isAmbient,
            isRowDismissed = isRowDismissed,
            isSilent = isSilent,
            isLastMessageFromReply = isLastMessageFromReply,
            isSuppressedFromStatusBar = isSuppressedFromStatusBar,
            isPulsing = isPulsing,
            aodIcon = aodIcon,
            shelfIcon = shelfIcon,
            statusBarIcon = statusBarIcon,
            statusBarChipIconView = statusBarChipIconView,
            uid = uid,
            instanceId = instanceId,
            isGroupSummary = isGroupSummary,
            packageName = packageName,
            appName = appName,
            contentIntent = contentIntent,
            bucket = bucket,
            callType = callType,
            promotedContent = promotedContent,
            briefContent = briefContent,
            requestedPromotion = requestedPromotion,
            isScreenShareNotification = isScreenShareNotification,
            isAgentTaskHidingStatusBarIcon = isAgentTaskHidingStatusBarIcon,
            style = notifStyle,
        )
    }
        ?: ActiveNotificationModel(
            key = key,
            groupKey = groupKey,
            whenTime = whenTime,
            isForegroundService = isForegroundService,
            isOngoingEvent = isOngoingEvent,
            isAmbient = isAmbient,
            isRowDismissed = isRowDismissed,
            isSilent = isSilent,
            isLastMessageFromReply = isLastMessageFromReply,
            isSuppressedFromStatusBar = isSuppressedFromStatusBar,
            isPulsing = isPulsing,
            aodIcon = aodIcon,
            shelfIcon = shelfIcon,
            statusBarIcon = statusBarIcon,
            statusBarChipIconViewProxy = statusBarChipIconView,
            uid = uid,
            instanceId = instanceId,
            isGroupSummary = isGroupSummary,
            packageName = packageName,
            appName = appName,
            contentIntent = contentIntent,
            bucket = bucket,
            callType = callType,
            promotedContent = promotedContent,
            briefContent = briefContent,
            requestedPromotion = requestedPromotion,
            isScreenShareNotification = isScreenShareNotification,
            isAgentTaskHidingStatusBarIcon = isAgentTaskHidingStatusBarIcon,
            style = notifStyle,
        )
}

private fun ActiveNotificationModel.isCurrent(
    key: String,
    groupKey: String?,
    whenTime: Long,
    isForegroundService: Boolean,
    isOngoingEvent: Boolean,
    isAmbient: Boolean,
    isRowDismissed: Boolean,
    isSilent: Boolean,
    isLastMessageFromReply: Boolean,
    isSuppressedFromStatusBar: Boolean,
    isPulsing: Boolean,
    aodIcon: Icon?,
    shelfIcon: Icon?,
    statusBarIcon: Icon?,
    statusBarChipIconView: StatusBarIconView?,
    uid: Int,
    packageName: String,
    appName: String,
    contentIntent: PendingIntent?,
    instanceId: InstanceId?,
    isGroupSummary: Boolean,
    bucket: Int,
    callType: CallType,
    promotedContent: PromotedNotificationContentModels?,
    briefContent: NotificationBriefContentModel?,
    requestedPromotion: Boolean,
    isScreenShareNotification: Boolean,
    isAgentTaskHidingStatusBarIcon: Boolean,
    style: NotifStyle?,
): Boolean {
    return when {
        key != this.key -> false
        groupKey != this.groupKey -> false
        whenTime != this.whenTime -> false
        isForegroundService != this.isForegroundService -> false
        isOngoingEvent != this.isOngoingEvent -> false
        isAmbient != this.isAmbient -> false
        isRowDismissed != this.isRowDismissed -> false
        isSilent != this.isSilent -> false
        isLastMessageFromReply != this.isLastMessageFromReply -> false
        isSuppressedFromStatusBar != this.isSuppressedFromStatusBar -> false
        isPulsing != this.isPulsing -> false
        aodIcon != this.aodIcon -> false
        shelfIcon != this.shelfIcon -> false
        statusBarIcon != this.statusBarIcon -> false
        statusBarChipIconView != this.statusBarChipIconViewProxy -> false
        uid != this.uid -> false
        instanceId != this.instanceId -> false
        isGroupSummary != this.isGroupSummary -> false
        packageName != this.packageName -> false
        appName != this.appName -> false
        contentIntent != this.contentIntent -> false
        bucket != this.bucket -> false
        callType != this.callType -> false
        // QQQ: Do we need to do the same `isCurrent` thing within the content model to avoid
        // recreating the active notification model constantly?
        promotedContent != this.promotedContent -> false
        briefContent != this.briefContent -> false
        requestedPromotion != this.requestedPromotion -> false
        isScreenShareNotification != this.isScreenShareNotification -> false
        isAgentTaskHidingStatusBarIcon != this.isAgentTaskHidingStatusBarIcon -> false
        style != this.style -> false
        else -> true
    }
}

private fun ActiveNotificationsStore.createOrReuseGroup(
    key: String,
    summary: ActiveNotificationModel,
    children: List<ActiveNotificationModel>,
): ActiveNotificationGroupModel {
    return groups[key]?.takeIf { it.isCurrent(key, summary, children) }
        ?: ActiveNotificationGroupModel(key, summary, children)
}

private fun ActiveNotificationGroupModel.isCurrent(
    key: String,
    summary: ActiveNotificationModel,
    children: List<ActiveNotificationModel>,
): Boolean {
    return when {
        key != this.key -> false
        summary != this.summary -> false
        children != this.children -> false
        else -> true
    }
}

private fun StatusBarNotification.toCallType(): CallType =
    when (this.notification.extras.getInt(EXTRA_CALL_TYPE, -1)) {
        -1 -> CallType.None
        CALL_TYPE_INCOMING -> CallType.Incoming
        CALL_TYPE_ONGOING -> CallType.Ongoing
        CALL_TYPE_SCREENING -> CallType.Screening
        CALL_TYPE_UNKNOWN -> CallType.Unknown
        else -> CallType.Unknown
    }

private fun ActiveNotificationsStore.createOrReuseBundle(
    key: String,
    icon: Icon,
    children: List<ActiveNotificationEntryModel>,
): ActiveBundleModel {
    return bundles[key]?.takeIf { it.isCurrent(key, icon, children) }
        ?: ActiveBundleModel(key, icon, children)
}

private fun ActiveBundleModel.isCurrent(
    key: String,
    icon: Icon,
    children: List<ActiveNotificationEntryModel>,
): Boolean {
    return when {
        key != this.key -> false
        icon.resId != this.icon.resId -> false
        !hasSameInstances(children, this.children) -> false
        else -> true
    }
}

private fun hasSameInstances(list1: List<*>, list2: List<*>): Boolean {
    if (list1.size != list2.size) {
        return false
    }
    for (i in list1.indices) {
        if (list1[i] !== list2[i]) {
            return false
        }
    }
    return true
}

private fun notifStyle(notif: Notification): NotifStyle? =
    when {
        notif.isStyle(MessagingStyle::class.java) -> NotifStyle.Messaging()
        else -> null
    }
