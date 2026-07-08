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

package com.android.systemui.statusbar.notification

import androidx.annotation.VisibleForTesting
import com.android.systemui.shade.ShadeViewController
import com.android.systemui.statusbar.notification.headsup.AlertModel
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager
import com.android.systemui.statusbar.notification.headsup.OnHeadsUpChangedListener
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.stack.NotificationRoundnessManager
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayoutController
import com.android.systemui.lifecycle.ExclusiveActivatable
import java.util.function.BiConsumer
import javax.inject.Inject

/**
 * Desktop-specific controller that manages heads-up notification presentation, including roundness
 * and header visibility, without status bar views.
 *
 * This class largely reuses the presentation logic of `HeadsUpAppearanceController` but decouples
 * it from phone-specific status bar components to allow reuse on desktop form factors. This serves
 * as a tactical fix to address missing heads-up notification appearance management on desktop
 * devices, where the standard `HeadsUpAppearanceController` is not instantiated (see b/525459600).
 *
 * TODO(b/529505973): Refactor HeadsUpAppearanceController to support reuse on desktop form factors
 *   and remove this duplicate controller.
 */
class DesktopHeadsUpAppearanceController
@Inject
constructor(
    private val headsUpManager: HeadsUpManager,
    private val stackScrollerController: NotificationStackScrollLayoutController,
    private val shadeViewController: ShadeViewController,
    private val notificationRoundnessManager: NotificationRoundnessManager,
) : ExclusiveActivatable(), OnHeadsUpChangedListener {

    private val headsUpSource = SourceType.from("HeadsUp")
    private val pulsingSource = SourceType.from("Pulsing")

    private val setTrackingHeadsUp =
        BiConsumer<ExpandableNotificationRow, String> { row, _ -> setTrackingHeadsUp(row) }

    private val setExpandedHeight =
        BiConsumer<Float, Float> { height, fraction -> setAppearFraction(height, fraction) }

    @VisibleForTesting var expandedHeight = stackScrollerController.expandedHeight

    @VisibleForTesting var appearFraction = stackScrollerController.appearFraction

    private var trackedChild: ExpandableNotificationRow? =
        shadeViewController.shadeHeadsUpTracker.trackedHeadsUpNotification

    override suspend fun onActivated() {
        headsUpManager.addListener(this)
        shadeViewController.shadeHeadsUpTracker.addTrackingHeadsUpListener(setTrackingHeadsUp)
        with(stackScrollerController) {
            addOnExpandedHeightChangedListener(setExpandedHeight)
        }
    }

    override suspend fun onDeactivated() {
        headsUpManager.removeListener(this)
        shadeViewController.shadeHeadsUpTracker.removeTrackingHeadsUpListener(setTrackingHeadsUp)
        with(stackScrollerController) {
            removeOnExpandedHeightChangedListener(setExpandedHeight)
        }
    }

    override fun onHeadsUpPinned(alert: AlertModel) {
        val entry = alert.entry ?: return
        updateHeader(entry.row)
        updateHeadsUpAndPulsingRoundness(entry.row)
    }

    override fun onHeadsUpStateChanged(alert: AlertModel, isHeadsUp: Boolean) {
        val entry = alert.entry ?: return
        updateHeadsUpAndPulsingRoundness(entry.row)
    }

    override fun onHeadsUpAnimatingAwayChanged(alert: AlertModel) {
        val entry = alert.entry ?: return
        val row = entry.row ?: return
        updateHeader(row)
        updateHeadsUpAndPulsingRoundness(row)
    }

    override fun onHeadsUpUnPinned(alert: AlertModel) {
        val entry = alert.entry ?: return
        updateHeader(entry.row)
        updateHeadsUpAndPulsingRoundness(entry.row)
    }

    fun setAppearFraction(expandedHeight: Float, appearFraction: Float) {
        val changed = expandedHeight != this.expandedHeight
        this.expandedHeight = expandedHeight
        this.appearFraction = appearFraction
        // We only notify if the expandedHeight changed and not on the appearFraction, since
        // otherwise we may run into an infinite loop where the panel and this are constantly
        // updating themselves over just a small fraction
        if (changed) {
            updateHeadsUpHeaders()
        }
    }

    /**
     * Set a headsUp to be tracked, meaning that it is currently being pulled down after being
     * in a pinned state on the top. The expand animation is different in that case and we need
     * to update the header constantly afterwards.
     *
     * @param trackedChild the tracked headsUp or null if it's not tracking anymore.
     */
    fun setTrackingHeadsUp(trackedChild: ExpandableNotificationRow?) {
        val previousTracked = this.trackedChild
        this.trackedChild = trackedChild
        if (previousTracked != null) {
            updateHeader(previousTracked)
            updateHeadsUpAndPulsingRoundness(previousTracked)
        }
    }

    private fun updateHeadsUpHeaders() {
        headsUpManager.allEntries.forEach { adapter ->
            val entry = adapter.entry ?: return@forEach
            updateHeader(entry.row)
            updateHeadsUpAndPulsingRoundness(entry.row)
        }
    }

    fun updateHeader(row: ExpandableNotificationRow) {
        row.setHeaderVisibleAmount(1.0f)
    }

    /**
     * Update the HeadsUp and the Pulsing roundness based on current state
     *
     * @param row target notification row
     */
    fun updateHeadsUpAndPulsingRoundness(row: ExpandableNotificationRow) {
        if (row.isPinned || row.isHeadsUpAnimatingAway || row == trackedChild) {
            row.requestRoundness(/* top= */ 1f, /* bottom= */ 1f, headsUpSource)
        } else {
            row.requestRoundnessReset(headsUpSource)
        }

        if (notificationRoundnessManager.shouldRoundNotificationPulsing()) {
            if (row.showingPulsing()) {
                row.requestRoundness(/* top= */ 1f, /* bottom= */ 1f, pulsingSource)
            } else {
                row.requestRoundnessReset(pulsingSource)
            }
        }
    }
}
