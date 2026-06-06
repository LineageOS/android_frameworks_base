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

package com.android.systemui.statusbar.notification.headsup

import android.graphics.Region
import com.android.systemui.Dumpable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import dagger.Binds
import dagger.Module
import java.io.PrintWriter
import java.util.stream.Stream
import javax.inject.Inject
import kotlin.streams.asSequence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A manager which handles heads up notifications which is a special mode where they simply peek
 * from the top of the screen.
 */
interface HeadsUpManager : Dumpable {
    /** The stream of all current alerts managed by this manager. */
    val allEntries: Stream<AlertModel>

    /** Add a listener to receive callbacks onHeadsUpGoingAway. */
    fun addHeadsUpPhoneListener(listener: OnHeadsUpPhoneListenerChange)

    /** Adds an OnHeadUpChangedListener to observe events. */
    fun addListener(listener: OnHeadsUpChangedListener)

    fun addSwipedOutNotification(key: String)

    /**
     * Whether or not the alert can be removed currently. If it hasn't been on screen long enough it
     * should not be removed unless forced
     *
     * @param key the key to check if removable
     * @return true if the alert entry can be removed
     */
    fun canRemoveImmediately(key: String): Boolean

    /**
     * Compare two entries and decide how they should be ranked.
     *
     * @return -1 if the first argument should be ranked higher than the second, 1 if the second one
     *   should be ranked higher and 0 if they are equal.
     */
    fun compare(a: NotificationEntry?, b: NotificationEntry?): Int

    /**
     * Extends the lifetime of the currently showing pulsing notification so that the pulse lasts
     * longer.
     */
    fun extendHeadsUp()

    /** Returns when a HUN entry should be removed in milliseconds from now. */
    fun getEarliestRemovalTime(key: String?): Long

    /** Returns the top Heads Up Notification, which appears to show at first. */
    fun getTopEntry(): AlertModel?

    /**
     * Gets the touchable region needed for heads up notifications. Returns null if no touchable
     * region is required (ie: no heads up notification currently exists).
     */
    // TODO(b/347007367): With scene container enabled this method may report outdated regions
    fun getTouchableRegion(): Region?

    /**
     * Whether or not there are any entries managed by HeadsUpManager.
     *
     * @return true if there is a heads up entry, false otherwise
     */
    fun hasNotifications(): Boolean = false

    /** Returns if HeadsUpManager tracks a different AlertingAdapter instance for same key. */
    fun hasMismatchedEntry(entry: NotificationEntry): Boolean

    /** Returns whether there are any pinned Heads Up Notifications or not. */
    fun hasPinnedHeadsUp(): Boolean

    /**
     * Returns the status of the top Heads Up Notification, or returns [PinnedStatus.NotPinned] if
     * there is no pinned HUN.
     */
    fun pinnedHeadsUpStatus(): PinnedStatus

    /** Returns whether or not the given notification is managed by this manager. */
    fun isHeadsUpEntry(key: String): Boolean

    /** Returns whether or not the given notification was pinned by the user. */
    fun isPinnedByUser(key: String): Boolean

    /** @see setHeadsUpAnimatingAway */
    fun isHeadsUpAnimatingAwayValue(): Boolean

    /** Returns if the given notification is snoozed or not. */
    fun isSnoozed(packageName: String): Boolean

    /** Returns whether the entry is (pinned and expanded) or (has an active remote input). */
    fun isSticky(key: String?): Boolean

    /**
     * Returns the value of the tracking-heads-up flag. See the doc of {@code setTrackingHeadsUp} as
     * well.
     */
    fun isTrackingHeadsUp(): StateFlow<Boolean>

    fun onExpandingFinished()

    /** Removes the OnHeadUpChangedListener from the observer list. */
    fun removeListener(listener: OnHeadsUpChangedListener)

    /**
     * Try to remove the notification. May not succeed if the notification has not been shown long
     * enough and needs to be kept around.
     *
     * @param key the key of the notification to remove
     * @param releaseImmediately force a remove regardless of earliest removal time
     * @param reason reason for removing the notification
     * @return true if notification is removed, false otherwise
     */
    fun removeNotification(key: String, releaseImmediately: Boolean, reason: String): Boolean

    /**
     * Try to remove the notification. May not succeed if the notification has not been shown long
     * enough and needs to be kept around.
     *
     * @param key the key of the notification to remove
     * @param releaseImmediately force a remove regardless of earliest removal time
     * @param animate if true, animate the removal
     * @param reason reason for removing the notification
     * @return true if notification is removed, false otherwise
     */
    fun removeNotification(
        key: String,
        releaseImmediately: Boolean,
        animate: Boolean,
        reason: String,
    ): Boolean

    /** Clears all managed notifications. */
    fun releaseAllImmediately(reason: String)

    fun setAnimationStateHandler(handler: AnimationStateHandler)

    /**
     * Set an entry to be expanded and therefore stick in the heads up area if it's pinned until
     * it's collapsed again.
     */
    fun setExpanded(key: String, row: ExpandableNotificationRow, expanded: Boolean)

    /**
     * Sets whether an entry's guts are exposed and therefore it should stick in the heads up area
     * if it's pinned until it's hidden again.
     */
    fun setGutsShown(key: String, gutsShown: Boolean)

    /** Sets whether the auto-dismiss timer for a heads-up notification is paused. */
    fun setHeadsUpDismissTimerPaused(entryKey: String, paused: Boolean)

    /**
     * Set that we are exiting the headsUp pinned mode, but some notifications might still be
     * animating out. This is used to keep the touchable regions in a reasonable state.
     */
    fun setHeadsUpAnimatingAway(headsUpAnimatingAway: Boolean)

    /**
     * Notifies that a remote input textbox in notification gets active or inactive.
     *
     * @param key Key for the alerting notification.
     * @param remoteInputActive True to notify active, False to notify inactive.
     */
    fun setRemoteInputActive(key: String, remoteInputActive: Boolean)

    /**
     * Sets the tracking-heads-up flag. If the flag is true, HeadsUpManager doesn't remove the entry
     * from the list even after a Heads Up Notification is gone.
     */
    fun setTrackingHeadsUp(tracking: Boolean)

    /** Sets the current user. */
    fun setUser(user: Int)

    /**
     * Notes that the user took an action on an entry that might indirectly cause the system or the
     * app to remove the notification.
     *
     * @param entryKey the key of the entry that might be indirectly removed by the user's action
     * @see
     *   com.android.systemui.statusbar.notification.collection.coordinator.HeadsUpCoordinator.mActionPressListener
     * @see .canRemoveImmediately
     */
    fun setUserActionMayIndirectlyRemove(entryKey: String)

    /**
     * Decides whether a click is invalid for a notification, i.e. it has not been shown long enough
     * that a user might have consciously clicked on it.
     *
     * @param key the key of the touched notification
     * @return whether the touch is invalid and should be discarded
     */
    fun shouldSwallowClick(key: String): Boolean

    /**
     * Called when posting a new notification that should alert the user and appear on screen. Adds
     * the notification to be managed.
     *
     * @param isFromUserOpenAction true if the notification being pinned is a request from the user
     *   or false if it's a result of the system handling some notification update.
     */
    fun showNotification(entry: NotificationEntry, isFromUserOpenAction: Boolean = false)

    /** Shows the UMO as a heads-up alert. */
    fun showUmoAlert(session: MediaSessionModel)

    fun snooze()

    /**
     * Unpins all pinned Heads Up Notifications.
     *
     * @param userUnPinned The unpinned action is trigger by user real operation.
     */
    fun unpinAll(userUnPinned: Boolean, reason: String)

    /**
     * Called when the notification state has been updated.
     *
     * @param key the key of the entry that was updated
     * @param requestedPinnedStatus whether and how the notification should be pinned. If equal to
     *   [PinnedStatus.NotPinned], the notification won't show again. Otherwise, the notification
     *   should show again and will force reevaluation of removal time.
     */
    fun updateNotification(key: String, requestedPinnedStatus: PinnedStatus)

    fun onAlertAnimatingAwayEnded(entry: NotificationEntry)
}

/** All current notification-backed alerts. */
val HeadsUpManager.allNotificationAlerts: Sequence<AlertingAdapter>
    get() = allEntries.asSequence().filterIsInstance<AlertingNotificationEntryImpl>()

/** Sets the animation state of the HeadsUpManager. */
interface AnimationStateHandler {
    fun setHeadsUpGoingAwayAnimationsAllowed(allowed: Boolean)
}

/** Listener to register for HeadsUpNotification Phone changes. */
interface OnHeadsUpPhoneListenerChange {
    /**
     * Called when a heads up notification is 'going away' or no longer 'going away'. See
     * [HeadsUpManager.setHeadsUpAnimatingAway].
     */
    // TODO(b/325936094) delete this callback, and listen to the flow instead
    fun onHeadsUpAnimatingAwayStateChanged(headsUpAnimatingAway: Boolean)
}

/* No op impl of HeadsUpManager. */
class HeadsUpManagerEmptyImpl @Inject constructor() : HeadsUpManager {
    override val allEntries: Stream<AlertModel> = Stream.empty()

    override fun addHeadsUpPhoneListener(listener: OnHeadsUpPhoneListenerChange) {}

    override fun addListener(listener: OnHeadsUpChangedListener) {}

    override fun addSwipedOutNotification(key: String) {}

    override fun canRemoveImmediately(key: String) = false

    override fun compare(a: NotificationEntry?, b: NotificationEntry?) = 0

    override fun dump(pw: PrintWriter, args: Array<out String>) {}

    override fun extendHeadsUp() {}

    override fun getEarliestRemovalTime(key: String?) = 0L

    override fun getTouchableRegion(): Region? = null

    override fun getTopEntry() = null

    override fun hasMismatchedEntry(entry: NotificationEntry) = false

    override fun hasPinnedHeadsUp() = false

    override fun pinnedHeadsUpStatus() = PinnedStatus.NotPinned

    override fun isHeadsUpEntry(key: String) = false

    override fun isPinnedByUser(key: String) = false

    override fun isHeadsUpAnimatingAwayValue() = false

    override fun isTrackingHeadsUp(): StateFlow<Boolean> = MutableStateFlow(false)

    override fun isSnoozed(packageName: String) = false

    override fun isSticky(key: String?) = false

    override fun onExpandingFinished() {}

    override fun releaseAllImmediately(reason: String) {}

    override fun removeListener(listener: OnHeadsUpChangedListener) {}

    override fun removeNotification(key: String, releaseImmediately: Boolean, reason: String) =
        false

    override fun removeNotification(
        key: String,
        releaseImmediately: Boolean,
        animate: Boolean,
        reason: String,
    ) = false

    override fun setAnimationStateHandler(handler: AnimationStateHandler) {}

    override fun setExpanded(key: String, row: ExpandableNotificationRow, expanded: Boolean) {}

    override fun setGutsShown(key: String, gutsShown: Boolean) {}

    override fun setHeadsUpDismissTimerPaused(entryKey: String, paused: Boolean) {}

    override fun setHeadsUpAnimatingAway(headsUpAnimatingAway: Boolean) {}

    override fun setRemoteInputActive(key: String, remoteInputActive: Boolean) {}

    override fun setTrackingHeadsUp(tracking: Boolean) {}

    override fun setUser(user: Int) {}

    override fun setUserActionMayIndirectlyRemove(entryKey: String) {}

    override fun shouldSwallowClick(key: String): Boolean = false

    override fun showNotification(entry: NotificationEntry, isFromUserOpenAction: Boolean) {}

    override fun showUmoAlert(session: MediaSessionModel) {}

    override fun snooze() {}

    override fun unpinAll(userUnPinned: Boolean, reason: String) {}

    override fun updateNotification(key: String, requestedPinnedStatus: PinnedStatus) {}

    override fun onAlertAnimatingAwayEnded(entry: NotificationEntry) {}
}

@Module
interface HeadsUpEmptyImplModule {
    @Binds @SysUISingleton fun bindsHeadsUpManager(noOpHum: HeadsUpManagerEmptyImpl): HeadsUpManager
}
