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

package com.android.systemui.statusbar.notification.headsup

import android.app.Notification
import android.graphics.Region
import com.android.internal.logging.UiEventLogger
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.logKey
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow

/** Implementation of [AlertingAdapter] that delegates to a [NotificationEntry]. */
class AlertingNotificationEntryImpl(override val entry: NotificationEntry) : AlertingAdapter {

    override val key: String
        get() = entry.key

    override val logKey: String
        get() = entry.logKey

    override val elementKey: Any
        get() = entry.row

    override val hasFullScreenIntent: Boolean
        get() = entry.sbn.notification?.fullScreenIntent != null

    override val isExpandAnimationRunning: Boolean
        get() = entry.isExpandAnimationRunning

    override val mustStayOnScreen: Boolean
        get() = entry.mustStayOnScreen()

    override val isRowDismissed: Boolean
        get() = entry.isRowDismissed

    override val isBubble: Boolean
        get() = entry.isBubble

    override val isShowingPulsing: Boolean
        get() = entry.showingPulsing()

    override val isPromotedOngoing: Boolean
        get() = entry.isPromotedOngoing

    override val isStickyAndNotDemoted: Boolean
        get() = entry.isStickyAndNotDemoted

    override val isCriticalCallNotif: Boolean
        get() = isCriticalCallNotif(entry)

    override var pinnedStatus: PinnedStatus
        get() = entry.pinnedStatus
        set(value) = entry.setRowPinnedStatus(value)

    override fun getSnoozeKey(userId: Int): String = "$userId,${entry.sbn.packageName}"

    override fun hasMismatchedEntry(other: AlertingAdapter): Boolean =
        other.hasMismatchedEntry(entry)

    override fun hasMismatchedEntry(entry: NotificationEntry): Boolean = this.entry !== entry

    override fun setInterruption() {
        entry.setInterruption()
    }

    override fun setSeenInShade(seenInShade: Boolean) {
        entry.isSeenInShade = seenInShade
    }

    override fun setHeadsUp(headsUp: Boolean) {
        entry.setHeadsUp(headsUp)
    }

    override fun demoteStickyHun() {
        entry.demoteStickyHun()
    }

    override fun writeTouchableRegion(touchableRegion: Region, headsUpInset: Int) {
        entry.row
            // If the row is a group child, take the parent if it exists, otherwise use the row
            // directly.
            ?.let { row -> row.notificationParent.takeIf { entry.rowIsChildInGroup() } ?: row }
            ?.let { row: ExpandableNotificationRow ->
                val tmpArray = IntArray(2)
                row.getLocationOnScreen(tmpArray)
                val minX = tmpArray[0]
                val maxX = minX + row.width
                val height = row.intrinsicHeight
                if (SceneContainerFlag.isEnabled) {
                    // Don't stretch touchable region of HUN to screen top, because in flexi, the
                    // touchable region is the key to avoid the Notification to consume touches
                    // that's supposed to be dispatched to the StatusBar.
                    touchableRegion.set(minX, tmpArray[1], maxX, tmpArray[1] + height)
                } else {
                    val stretchToTop = tmpArray[1] <= headsUpInset
                    touchableRegion.set(
                        minX,
                        if (stretchToTop) 0 else tmpArray[1],
                        maxX,
                        tmpArray[1] + height,
                    )
                }
            }
    }

    override fun setHeadsUpIsVisible() {
        entry.setHeadsUpIsVisible()
    }

    override fun logPeekEvent(eventLogger: UiEventLogger) {
        eventLogger.logWithInstanceId(
            HeadsUpManagerImpl.NotificationPeekEvent.NOTIFICATION_PEEK,
            entry.sbn.uid,
            entry.sbn.packageName,
            entry.sbn.instanceId,
        )
    }
}

/**
 * Determines if the notification is for a critical call that must display on top of an active input
 * notification. The call isOngoing check is for a special case of incoming calls where the call is
 * not yet answered(see b/164291424).
 */
private fun isCriticalCallNotif(entry: NotificationEntry): Boolean {
    val n = entry.sbn.notification
    val isIncomingCall =
        n.isStyle(Notification.CallStyle::class.java) &&
            n.extras.getInt(Notification.EXTRA_CALL_TYPE) ==
                Notification.CallStyle.CALL_TYPE_INCOMING
    return isIncomingCall || (entry.sbn.isOngoing && Notification.CATEGORY_CALL == n.category)
}
