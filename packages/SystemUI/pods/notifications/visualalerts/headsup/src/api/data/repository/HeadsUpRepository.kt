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

package com.android.systemui.notifications.visualalerts.headsup.data.repository

import com.android.internal.logging.InstanceId
import com.android.systemui.animation.Expandable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A repository of currently displayed heads up notifications.
 *
 * This repository serves as a boundary between the
 * [com.android.systemui.statusbar.policy.HeadsUpManager] and the modern notifications presentation
 * codebase.
 */
interface HeadsUpRepository {

    /**
     * True if we are exiting the headsUp pinned mode, and some notifications might still be
     * animating out. This is used to keep their view container visible.
     */
    val isHeadsUpAnimatingAway: StateFlow<Boolean>

    /** The heads up row that should be displayed on top. */
    val topHeadsUpRow: Flow<HeadsUpRowRepository?>

    /** Set of currently active top-level heads up rows to be displayed. */
    val activeHeadsUpRows: Flow<Set<HeadsUpRowRepository>>

    /** Whether the user is swiping on a heads up row */
    val isTrackingHeadsUp: Flow<Boolean>

    /** The expandables controlling currently active HUNs, indexed by the notification key. */
    val hunExpandables: MutableStateFlow<Map<String, Expandable>>

    /**
     * The set of keys for currently visible heads up notifications. This contains entries that have
     * at least started animating in, and not all pinned HUNs.
     */
    val visibleHuns: MutableStateFlow<Set<String>>

    /** @return true if the actively managed heads up notifications contain an entry for this key */
    fun isHeadsUpEntry(key: String): Boolean

    /**
     * set whether a HUN is currently animation out, to keep its view container visible during the
     * animation
     */
    fun setHeadsUpAnimatingAway(animatingAway: Boolean)

    /** Snooze the currently pinned HUN. */
    fun snooze()

    /** Unpin all currently pinned HUNs. */
    fun unpinAll(userUnPinned: Boolean, reason: String)

    /** Release entries that were waiting for a shade expansion to complete. */
    fun releaseAfterExpansion()

    /** Set if heads-up notification is getting tracked. */
    fun setTrackingHeadsUp(isTrackingHeadsUp: Boolean)

    /** Remove notification by key. */
    fun removeNotification(key: String, releaseImmediately: Boolean, reason: String): Boolean

    /** Shows media controls as a heads-up alert. */
    fun showMediaAlert(sessionId: InstanceId): HeadsUpRowRepository

    /** Immediately removes the alert associated with [key]. */
    fun removeAlertImmediately(key: String)

    /** Pauses or resumes the auto-dismiss timer for the HUN with the given [key]. */
    fun setHeadsUpDismissTimerPaused(key: String, paused: Boolean)

    /** Resets the timeout for a heads-up notification back to full duration. */
    fun resetTimeout(key: String)
}
