/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.shade

import com.android.systemui.log.table.Diffable
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.TableRowLogger
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.StatusBarState

/**
 * Represents state of shade window, used by [NotificationShadeWindowControllerImpl]. Implements
 * [Diffable] for state tracking and logging in [TableLogBuffer].
 */
data class NotificationShadeWindowState(
    @JvmField val keyguardShowing: Boolean = false,
    @JvmField val keyguardOccluded: Boolean = false,
    @JvmField val keyguardNeedsInput: Boolean = false,
    @JvmField val panelVisible: Boolean = false,
    /** shade panel is expanded (expansion fraction > 0) */
    @JvmField val shadeOrQsExpanded: Boolean = false,
    @JvmField val notificationShadeFocusable: Boolean = false,
    @JvmField val bouncerShowing: Boolean = false,
    @JvmField val glanceableHubShowing: Boolean = false,
    @JvmField val glanceableHubOrientationAware: Boolean = false,
    @JvmField val keyguardFadingAway: Boolean = false,
    @JvmField val keyguardGoingAway: Boolean = false,
    @JvmField val qsExpanded: Boolean = false,
    @JvmField val headsUpPinnedStatus: PinnedStatus = PinnedStatus.NotPinned,
    @JvmField val lightRevealScrimOpaque: Boolean = false,
    @JvmField val pendingDisplayChange: Boolean = false,
    @JvmField val isSwitchingUsers: Boolean = false,
    @JvmField val forceWindowCollapsed: Boolean = false,
    @JvmField val forceDozeBrightness: Boolean = false,
    @JvmField val forceUserActivity: Boolean = false,
    @JvmField val launchingActivityFromNotification: Boolean = false,
    @JvmField val forceHideAfterActivityLaunch: Boolean = false,
    @JvmField val mediaBackdropShowing: Boolean = false,
    @JvmField val windowNotTouchable: Boolean = false,
    @JvmField val forceOpenTokens: Set<Any> = emptySet(),
    /** one of [StatusBarState] */
    @JvmField val statusBarState: Int = 0,
    @JvmField val remoteInputActive: Boolean = false,
    @JvmField val forcePluginOpen: Boolean = false,
    @JvmField val dozing: Boolean = false,
    @JvmField val dreaming: Boolean = false,
    @JvmField val scrimsVisibility: Int = 0,
    @JvmField val backgroundBlurRadius: Int = 0,
    @JvmField val communalVisible: Boolean = false,
    @JvmField val isOnOrGoingToDream: Boolean = false,
    @JvmField val isAnimatingSurfaceBehind: Boolean = false,
    @JvmField val isAnimatingGoneToAod: Boolean = false,
    @JvmField val launchingActivityFromWidget: Boolean = false,
) : Diffable<NotificationShadeWindowState> {

    override fun logDiffs(prevVal: NotificationShadeWindowState, row: TableRowLogger) =
        logState(row, prevVal)

    override fun logFull(row: TableRowLogger) = logState(row, prev = null)

    @JvmOverloads
    fun logFull(
        tableLogBuffer: TableLogBuffer,
        columnPrefix: String = "",
        isInitial: Boolean = true,
    ) {
        tableLogBuffer.logChange(columnPrefix, isInitial) { row -> logFull(row) }
    }

    private fun logState(row: TableRowLogger, prev: NotificationShadeWindowState?) {
        row.logIfDiff("keyguardShowing", keyguardShowing, prev?.keyguardShowing)
        row.logIfDiff("keyguardOccluded", keyguardOccluded, prev?.keyguardOccluded)
        row.logIfDiff("keyguardNeedsInput", keyguardNeedsInput, prev?.keyguardNeedsInput)
        row.logIfDiff("panelVisible", panelVisible, prev?.panelVisible)
        row.logIfDiff("panelExpanded", shadeOrQsExpanded, prev?.shadeOrQsExpanded)
        row.logIfDiff(
            "notificationShadeFocusable",
            notificationShadeFocusable,
            prev?.notificationShadeFocusable,
        )
        row.logIfDiff("bouncerShowing", bouncerShowing, prev?.bouncerShowing)
        row.logIfDiff("glanceableHubShowing", glanceableHubShowing, prev?.glanceableHubShowing)
        row.logIfDiff(
            "glanceableHubOrientationAware",
            glanceableHubOrientationAware,
            prev?.glanceableHubOrientationAware,
        )
        row.logIfDiff("keyguardFadingAway", keyguardFadingAway, prev?.keyguardFadingAway)
        row.logIfDiff("keyguardGoingAway", keyguardGoingAway, prev?.keyguardGoingAway)
        row.logIfDiff("qsExpanded", qsExpanded, prev?.qsExpanded)
        row.logIfDiff(
            "headsUpPinnedStatus",
            headsUpPinnedStatus.name,
            prev?.headsUpPinnedStatus?.name,
        )
        row.logIfDiff(
            "lightRevealScrimOpaque",
            lightRevealScrimOpaque,
            prev?.lightRevealScrimOpaque,
        )
        row.logIfDiff("pendingDisplayChange", pendingDisplayChange, prev?.pendingDisplayChange)
        row.logIfDiff("isSwitchingUsers", isSwitchingUsers, prev?.isSwitchingUsers)
        row.logIfDiff("forceCollapsed", forceWindowCollapsed, prev?.forceWindowCollapsed)
        row.logIfDiff("forceDozeBrightness", forceDozeBrightness, prev?.forceDozeBrightness)
        row.logIfDiff("forceUserActivity", forceUserActivity, prev?.forceUserActivity)
        row.logIfDiff(
            "launchingActivity",
            launchingActivityFromNotification,
            prev?.launchingActivityFromNotification,
        )
        row.logIfDiff(
            "forceHideAfterActivityLaunch",
            forceHideAfterActivityLaunch,
            prev?.forceHideAfterActivityLaunch,
        )
        row.logIfDiff("backdropShowing", mediaBackdropShowing, prev?.mediaBackdropShowing)
        row.logIfDiff("notTouchable", windowNotTouchable, prev?.windowNotTouchable)
        row.logIfDiff("forceOpenTokens", forceOpenTokens, prev?.forceOpenTokens)
        row.logIfDiff("statusBarState", statusBarState, prev?.statusBarState) {
            StatusBarState.toString(it)
        }
        row.logIfDiff("remoteInputActive", remoteInputActive, prev?.remoteInputActive)
        row.logIfDiff("forcePluginOpen", forcePluginOpen, prev?.forcePluginOpen)
        row.logIfDiff("dozing", dozing, prev?.dozing)
        row.logIfDiff("dreaming", dreaming, prev?.dreaming)
        row.logIfDiff("scrimsVisibility", scrimsVisibility, prev?.scrimsVisibility)
        row.logIfDiff("backgroundBlurRadius", backgroundBlurRadius, prev?.backgroundBlurRadius)
        row.logIfDiff("communalVisible", communalVisible, prev?.communalVisible)
        row.logIfDiff("isOnOrGoingToDream", isOnOrGoingToDream, prev?.isOnOrGoingToDream)
        row.logIfDiff(
            "isAnimatingSurfaceBehind",
            isAnimatingSurfaceBehind,
            prev?.isAnimatingSurfaceBehind,
        )
        row.logIfDiff("isAnimatingGoneToAod", isAnimatingGoneToAod, prev?.isAnimatingGoneToAod)
        row.logIfDiff(
            "launchingActivityFromWidget",
            launchingActivityFromWidget,
            prev?.launchingActivityFromWidget,
        )
    }

    fun isKeyguardShowingAndNotOccluded(): Boolean = keyguardShowing && !keyguardOccluded

    fun isCommunalVisibleAndNotOccluded(): Boolean = communalVisible && !keyguardOccluded

    fun withForceOpenToken(token: Any, forceOpen: Boolean): NotificationShadeWindowState {
        val contains = forceOpenTokens.contains(token)
        if (forceOpen == contains) return this
        val newTokens = if (forceOpen) forceOpenTokens + token else forceOpenTokens - token
        return copy(forceOpenTokens = newTokens, forcePluginOpen = newTokens.isNotEmpty())
    }

    fun withKeyguardShowing(value: Boolean) =
        update(keyguardShowing, value) { copy(keyguardShowing = it) }

    fun withKeyguardOccluded(value: Boolean) =
        update(keyguardOccluded, value) { copy(keyguardOccluded = it) }

    fun withKeyguardNeedsInput(value: Boolean) =
        update(keyguardNeedsInput, value) { copy(keyguardNeedsInput = it) }

    fun withPanelVisible(value: Boolean) = update(panelVisible, value) { copy(panelVisible = it) }

    fun withShadeOrQsExpanded(value: Boolean) =
        update(shadeOrQsExpanded, value) { copy(shadeOrQsExpanded = it) }

    fun withNotificationShadeFocusable(value: Boolean) =
        update(notificationShadeFocusable, value) { copy(notificationShadeFocusable = it) }

    fun withBouncerShowing(value: Boolean) =
        update(bouncerShowing, value) { copy(bouncerShowing = it) }

    fun withGlanceableHubShowing(value: Boolean) =
        update(glanceableHubShowing, value) { copy(glanceableHubShowing = it) }

    fun withGlanceableHubOrientationAware(value: Boolean) =
        update(glanceableHubOrientationAware, value) { copy(glanceableHubOrientationAware = it) }

    fun withKeyguardFadingAway(value: Boolean) =
        update(keyguardFadingAway, value) { copy(keyguardFadingAway = it) }

    fun withKeyguardGoingAway(value: Boolean) =
        update(keyguardGoingAway, value) { copy(keyguardGoingAway = it) }

    fun withQsExpanded(value: Boolean) = update(qsExpanded, value) { copy(qsExpanded = it) }

    fun withHeadsUpPinnedStatus(value: PinnedStatus) =
        update(headsUpPinnedStatus, value) { copy(headsUpPinnedStatus = it) }

    fun withLightRevealScrimOpaque(value: Boolean) =
        update(lightRevealScrimOpaque, value) { copy(lightRevealScrimOpaque = it) }

    fun withPendingDisplayChange(value: Boolean) =
        update(pendingDisplayChange, value) { copy(pendingDisplayChange = it) }

    fun withIsSwitchingUsers(value: Boolean) =
        update(isSwitchingUsers, value) { copy(isSwitchingUsers = it) }

    fun withForceWindowCollapsed(value: Boolean) =
        update(forceWindowCollapsed, value) { copy(forceWindowCollapsed = it) }

    fun withForceDozeBrightness(value: Boolean) =
        update(forceDozeBrightness, value) { copy(forceDozeBrightness = it) }

    fun withForceUserActivity(value: Boolean) =
        update(forceUserActivity, value) { copy(forceUserActivity = it) }

    fun withLaunchingActivityFromNotification(value: Boolean) =
        update(launchingActivityFromNotification, value) {
            copy(launchingActivityFromNotification = it)
        }

    fun withForceHideAfterActivityLaunch(value: Boolean) =
        update(forceHideAfterActivityLaunch, value) { copy(forceHideAfterActivityLaunch = it) }

    fun withMediaBackdropShowing(value: Boolean) =
        update(mediaBackdropShowing, value) { copy(mediaBackdropShowing = it) }

    fun withWindowNotTouchable(value: Boolean) =
        update(windowNotTouchable, value) { copy(windowNotTouchable = it) }

    fun withStatusBarState(value: Int) = update(statusBarState, value) { copy(statusBarState = it) }

    fun withRemoteInputActive(value: Boolean) =
        update(remoteInputActive, value) { copy(remoteInputActive = it) }

    fun withDozing(value: Boolean) = update(dozing, value) { copy(dozing = it) }

    fun withDreaming(value: Boolean) = update(dreaming, value) { copy(dreaming = it) }

    fun withScrimsVisibility(value: Int) =
        update(scrimsVisibility, value) { copy(scrimsVisibility = it) }

    fun withBackgroundBlurRadius(value: Int) =
        update(backgroundBlurRadius, value) { copy(backgroundBlurRadius = it) }

    fun withCommunalVisible(value: Boolean) =
        update(communalVisible, value) { copy(communalVisible = it) }

    fun withIsOnOrGoingToDream(value: Boolean) =
        update(isOnOrGoingToDream, value) { copy(isOnOrGoingToDream = it) }

    fun withIsAnimatingSurfaceBehind(value: Boolean) =
        update(isAnimatingSurfaceBehind, value) { copy(isAnimatingSurfaceBehind = it) }

    fun withIsAnimatingGoneToAod(value: Boolean) =
        update(isAnimatingGoneToAod, value) { copy(isAnimatingGoneToAod = it) }

    fun withLaunchingActivityFromWidget(value: Boolean) =
        update(launchingActivityFromWidget, value) { copy(launchingActivityFromWidget = it) }
}

private fun TableRowLogger.logIfDiff(column: String, curr: Boolean, prev: Boolean?) {
    if (prev == null || prev != curr) {
        logChange(column, curr)
    }
}

private fun TableRowLogger.logIfDiff(column: String, curr: Int, prev: Int?) {
    if (prev == null || prev != curr) {
        logChange(column, curr)
    }
}

private inline fun TableRowLogger.logIfDiff(
    column: String,
    curr: Int,
    prev: Int?,
    stringifier: (Int) -> String,
) {
    if (prev == null || prev != curr) {
        logChange(column, stringifier(curr))
    }
}

private fun TableRowLogger.logIfDiff(column: String, curr: String, prev: String?) {
    if (prev == null || prev != curr) {
        logChange(column, curr)
    }
}

private fun TableRowLogger.logIfDiff(column: String, curr: Set<Any>, prev: Set<Any>?) {
    if (prev == null || prev != curr) {
        logChange(column, curr.toString())
    }
}

private inline fun <T> NotificationShadeWindowState.update(
    current: T,
    new: T,
    crossinline copyBlock: (T) -> NotificationShadeWindowState,
): NotificationShadeWindowState =
    if (current == new) {
        this
    } else {
        copyBlock(new)
    }
