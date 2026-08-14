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

import android.graphics.Region
import androidx.compose.ui.geometry.Rect
import com.android.internal.logging.InstanceId
import com.android.internal.logging.UiEventLogger
import com.android.systemui.animation.Expandable
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.collection.NotificationEntry

/** An alert for media controls, backed by a [MediaSessionModel]. */
class AlertingMediaEntryImpl(val sessionId: InstanceId) : AlertingAdapter {

    private var bounds: Rect? = null

    /** The persistent [Expandable] container used for shared container transition animations. */
    val expandable: Expandable = Expandable.empty()

    /** Whether the user dismissed this HUN via gesture (swipe left/right or swipe up). */
    var wasSwipedAway: Boolean = false

    override val key: String = sessionId.toString()

    override val logKey: String
        get() = key

    override val elementKey: Any
        get() = this

    override val hasFullScreenIntent: Boolean
        get() = false

    override val isExpandAnimationRunning: Boolean
        get() = false

    override val mustStayOnScreen: Boolean
        get() = false

    override val isRowDismissed: Boolean
        get() = false

    override val isBubble: Boolean
        get() = false

    override val isShowingPulsing: Boolean
        get() = false

    override val isPromotedOngoing: Boolean
        get() = true

    override val isStickyAndNotDemoted: Boolean
        get() = false

    override val isCriticalCallNotif: Boolean
        get() = false

    override var pinnedStatus: PinnedStatus = PinnedStatus.NotPinned

    // Always returns `null`; we never need to snooze UMO because it never HUNs without user
    // interaction, and the concept of snoozing does not apply.
    override fun getSnoozeKey(userId: Int): String? = null

    override fun hasMismatchedEntry(other: AlertingAdapter): Boolean =
        other !is AlertingMediaEntryImpl || other.sessionId != sessionId

    override fun hasMismatchedEntry(entry: NotificationEntry): Boolean = true

    override fun setInterruption() {
        // no-op
    }

    override fun setSeenInShade(seenInShade: Boolean) {
        // no-op
    }

    override fun setHeadsUp(headsUp: Boolean) {
        // no-op
    }

    override fun demoteStickyHun() {
        // no-op
    }

    override fun writeTouchableRegion(touchableRegion: Region, headsUpInset: Int) {
        touchableRegion.set(
            bounds?.left?.toInt() ?: 0,
            bounds?.top?.toInt() ?: 0,
            bounds?.right?.toInt() ?: 0,
            bounds?.bottom?.toInt() ?: 0,
        )
    }

    override fun setHeadsUpIsVisible() {
        // no-op
    }

    override fun logPeekEvent(eventLogger: UiEventLogger) {
        // no-op
    }

    /**
     * Sets the bounds of the UMO alert on-screen, for use in determining the
     * [touchable region][writeTouchableRegion].
     */
    fun setBounds(rawBounds: Rect?) {
        bounds = rawBounds
    }
}
