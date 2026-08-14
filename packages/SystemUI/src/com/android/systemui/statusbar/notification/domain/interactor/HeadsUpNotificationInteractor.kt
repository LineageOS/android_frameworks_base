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

package com.android.systemui.statusbar.notification.domain.interactor

import androidx.compose.ui.geometry.Rect
import com.android.internal.logging.InstanceId
import com.android.systemui.animation.Expandable
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryFaceAuthInteractor
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.media.remedia.domain.interactor.MediaInteractor
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRepository
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.headsup.shared.HeadsUpRowKey
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.notification.domain.model.TopPinnedState
import com.android.systemui.statusbar.notification.headsup.AlertingMediaEntryImpl
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class HeadsUpNotificationInteractor
@Inject
constructor(
    private val headsUpRepository: HeadsUpRepository,
    faceAuthInteractor: DeviceEntryFaceAuthInteractor,
    keyguardTransitionInteractor: KeyguardTransitionInteractor,
    notificationsKeyguardInteractor: NotificationsKeyguardInteractor,
    shadeInteractor: ShadeInteractor,
    private val mediaInteractorLazy: Lazy<MediaInteractor>,
) {

    /** The top-ranked heads up row, regardless of pinned state */
    val topHeadsUpRow: Flow<HeadsUpRowKey?> = headsUpRepository.topHeadsUpRow

    /** The top-ranked heads up row, if that row is pinned */
    val topHeadsUpRowIfPinned: Flow<HeadsUpRowKey?> =
        headsUpRepository.topHeadsUpRow
            .flatMapLatest { repository ->
                repository?.pinnedStatus?.map { pinnedStatus ->
                    repository.takeIf { pinnedStatus.isPinned }
                } ?: flowOf(null)
            }
            .distinctUntilChanged()

    private val activeHeadsUpRows: Flow<Set<Pair<HeadsUpRowKey, Boolean>>> by lazy {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            flowOf(emptySet())
        } else {
            headsUpRepository.activeHeadsUpRows.flatMapLatest { repositories ->
                if (repositories.isNotEmpty()) {
                    val toCombine: List<Flow<Pair<HeadsUpRowRepository, Boolean>>> =
                        repositories.map { repo ->
                            repo.pinnedStatus.map { pinnedStatus -> repo to pinnedStatus.isPinned }
                        }
                    combine(toCombine) { pairs -> pairs.toSet() }
                } else {
                    // if the set is empty, there are no flows to combine
                    flowOf(emptySet())
                }
            }
        }
    }

    /** Set of currently active top-level heads up rows to be displayed. */
    val activeHeadsUpRowKeys: Flow<Set<HeadsUpRowKey>> by lazy {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            flowOf(emptySet())
        } else {
            activeHeadsUpRows.map { it.map { (repo, _) -> repo }.toSet() }.distinctUntilChanged()
        }
    }

    /** Set of currently pinned top-level heads up rows to be displayed. */
    val pinnedHeadsUpRowKeys: Flow<Set<HeadsUpRowKey>> by lazy {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            flowOf(emptySet())
        } else {
            activeHeadsUpRows
                .map { it.filter { (_, isPinned) -> isPinned }.map { (repo, _) -> repo }.toSet() }
                .distinctUntilChanged() // TODO(b/402428276) stop sending duplicate updates instead
        }
    }

    /** What [PinnedStatus] and key does the top row have? */
    private val topPinnedState: Flow<TopPinnedState> =
        headsUpRepository.activeHeadsUpRows.flatMapLatest { rows ->
            if (rows.isNotEmpty()) {
                // For each row, emits a (key, pinnedStatus) pair each time any row's
                // `pinnedStatus` changes
                val toCombine: List<Flow<Pair<String, PinnedStatus>>> = rows.map { row ->
                    row.pinnedStatus.map { status -> row.key to status }
                }
                combine(toCombine) { pairs ->
                    val topPinnedRow: Pair<String, PinnedStatus>? = pairs.firstOrNull {
                        it.second.isPinned
                    }
                    if (topPinnedRow != null) {
                        TopPinnedState.Pinned(
                            key = topPinnedRow.first,
                            status = topPinnedRow.second,
                        )
                    } else {
                        TopPinnedState.NothingPinned
                    }
                }
            } else {
                flowOf(TopPinnedState.NothingPinned)
            }
        }

    /** Are there any pinned heads up rows to display? */
    val hasPinnedRows: Flow<Boolean> = topPinnedState.map {
        when (it) {
            is TopPinnedState.Pinned -> it.status.isPinned
            is TopPinnedState.NothingPinned -> false
        }
    }

    val isHeadsUpOrAnimatingAway: Flow<Boolean> by lazy {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            flowOf(false)
        } else {
            combine(hasPinnedRows, headsUpRepository.isHeadsUpAnimatingAway) {
                hasPinnedRows,
                animatingAway ->
                hasPinnedRows || animatingAway
            }
        }
    }

    private val canShowHeadsUp: Flow<Boolean> =
        combine(
            faceAuthInteractor.isBypassEnabled,
            shadeInteractor.isShadeFullyCollapsed,
            keyguardTransitionInteractor.currentKeyguardState,
            notificationsKeyguardInteractor.areNotificationsFullyHidden,
        ) { isBypassEnabled, isShadeCollapsed, keyguardState, areNotificationsHidden ->
            val isOnLockScreen = keyguardState == KeyguardState.LOCKSCREEN
            when {
                areNotificationsHidden -> false // don't show when notification are hidden
                !isShadeCollapsed -> false // don't show when the shade is expanded
                isOnLockScreen -> isBypassEnabled // on the lock screen only show for bypass
                else -> true // show otherwise
            }
        }

    /**
     * Emits the pinned notification state as it relates to the status bar. Includes both the pinned
     * status and key of the notification that's pinned (if there is a pinned notification).
     */
    val statusBarHeadsUpState: Flow<TopPinnedState> =
        combine(topPinnedState, canShowHeadsUp) { topPinnedState, canShowHeadsUp ->
                if (canShowHeadsUp) {
                    topPinnedState
                } else {
                    TopPinnedState.NothingPinned
                }
            }
            .distinctUntilChanged()

    /** Emits the pinned notification status as it relates to the status bar. */
    val statusBarHeadsUpStatus: Flow<PinnedStatus> = statusBarHeadsUpState.map {
        when (it) {
            is TopPinnedState.Pinned -> it.status
            is TopPinnedState.NothingPinned -> PinnedStatus.NotPinned
        }
    }

    fun headsUpRow(key: HeadsUpRowKey): HeadsUpRowInteractor =
        HeadsUpRowInteractor(headsUpRepository, key as HeadsUpRowRepository)

    fun headsUpMedia(key: HeadsUpRowKey): HeadsUpMediaAlertInteractor? =
        ((key as HeadsUpRowRepository).elementKey as? AlertingMediaEntryImpl)?.let { umoAlert ->
            HeadsUpMediaAlertInteractor(umoAlert, headsUpRepository, mediaInteractorLazy.get())
        }

    fun elementKeyFor(key: HeadsUpRowKey) = (key as HeadsUpRowRepository).elementKey

    /** Returns the Notification Key (the standard string) of this row. */
    fun notificationKey(key: HeadsUpRowKey): String = (key as HeadsUpRowRepository).key

    fun setHeadsUpAnimatingAway(animatingAway: Boolean) {
        headsUpRepository.setHeadsUpAnimatingAway(animatingAway)
    }

    /** Snooze the currently pinned HUN. */
    fun snooze() {
        headsUpRepository.snooze()
        if (StatusBarHeadline.isEnabled) {
            headsUpRepository.hunExpandables.update { _ -> emptyMap() }
            headsUpRepository.visibleHuns.update { _ -> emptySet() }
        }
    }

    /** Unpin all currently pinned HUNs. */
    fun unpinAll(userUnPinned: Boolean, reason: String) {
        headsUpRepository.unpinAll(userUnPinned, reason)
    }

    /** Notifies that the shade has finished expanding. */
    fun onShadeExpanded() {
        headsUpRepository.releaseAfterExpansion()
    }

    /** Set if heads-up notification is getting tracked. */
    fun setTrackingHeadsUp(isTrackingHeadsUp: Boolean) {
        headsUpRepository.setTrackingHeadsUp(isTrackingHeadsUp)
    }

    val isTrackingHeadsUp: Flow<Boolean> = headsUpRepository.isTrackingHeadsUp

    /** The expandables associated to currently pinned heads up notifications. */
    val hunExpandables: StateFlow<Map<String, Expandable>> =
        headsUpRepository.hunExpandables.asStateFlow()

    /** Updates [hunExpandables] with the new pinned hun notification expandables. */
    fun setHunExpandables(expandables: Map<String, Expandable>) {
        StatusBarHeadline.expectInNewMode()
        headsUpRepository.hunExpandables.update { current ->
            if (expandables == current) {
                current
            } else {
                // Making a copy is necessary to make sure that updates to the map originally passed
                // to this method doesn't directly affect the contents of the map in the flow.
                // Otherwise, the check above might not pass (because _hunExpandables.value has
                // already updated) and the flow might not emit.
                expandables.toMap()
            }
        }
    }

    /**
     * The set of keys for currently visible heads up notifications. This contains entries that have
     * at least started animating in, and not all pinned HUNs.
     */
    val visibleHuns: StateFlow<Set<String>> = headsUpRepository.visibleHuns.asStateFlow()

    fun addVisibleHun(key: String) {
        StatusBarHeadline.expectInNewMode()
        headsUpRepository.visibleHuns.update { current -> current + key }
    }

    fun removeVisibleHun(key: String) {
        StatusBarHeadline.expectInNewMode()
        headsUpRepository.visibleHuns.update { current -> current - key }
    }

    fun showMediaAlert(sessionId: InstanceId): HeadsUpRowInteractor =
        HeadsUpRowInteractor(headsUpRepository, headsUpRepository.showMediaAlert(sessionId))
}

class HeadsUpRowInteractor(
    private val headsUpRepo: HeadsUpRepository,
    val rowRepo: HeadsUpRowRepository,
) {
    val pinnedStatus: StateFlow<PinnedStatus>
        get() = rowRepo.pinnedStatus

    fun dismissImmediately() {
        headsUpRepo.removeAlertImmediately(rowRepo.key)
    }
}

class HeadsUpMediaAlertInteractor(
    private val mediaAlert: AlertingMediaEntryImpl,
    private val headsUpRepository: HeadsUpRepository,
    private val mediaInteractor: MediaInteractor,
) {
    /** Unique id for this media session. */
    val sessionId: InstanceId
        get() = mediaAlert.sessionId

    /** Unique key identifying the media alert entry. */
    val key: String
        get() = mediaAlert.key

    /** Persistent [Expandable] container for shared container transition animations. */
    val expandable: Expandable
        get() = mediaAlert.expandable

    /**
     * Registers [expandable] in [HeadsUpRepository.hunExpandables] when the HUN card enters
     * composition. This exposes the target HUN container to [HeadlineMediaChipsInteractor] so
     * [SharedContainerTransitionAnimator] can locate the target view bounds for transition
     * animations.
     */
    fun registerExpandable() {
        StatusBarHeadline.expectInNewMode()
        headsUpRepository.hunExpandables.update { current -> current + (key to expandable) }
    }

    /**
     * Unregisters [expandable] from [HeadsUpRepository.hunExpandables] when the HUN card leaves
     * composition to clean up repository references and prevent memory leaks.
     */
    fun unregisterExpandable() {
        StatusBarHeadline.expectInNewMode()
        headsUpRepository.hunExpandables.update { current -> current - key }
    }

    /** Called when the user touches down on the media HUN. */
    fun onTouchDown() {
        headsUpRepository.setHeadsUpDismissTimerPaused(mediaAlert.key, /* paused= */ true)
    }

    /** Called when the user lifts finger after touching the media HUN. */
    fun onTouchUp() {
        headsUpRepository.setHeadsUpDismissTimerPaused(mediaAlert.key, /* paused= */ false)
        headsUpRepository.resetTimeout(mediaAlert.key)
    }

    /**
     * Sets the bounds of the UMO alert on-screen, for use in determining the touchable region. A
     * `null` value means that it is not currently laid out on-screen.
     */
    fun setBounds(bounds: Rect?) {
        mediaAlert.setBounds(bounds)
    }

    fun onSwipeUp() {
        if (!UmoHeadsUp.isEnabled) return
        mediaAlert.wasSwipedAway = true
        headsUpRepository.removeNotification(
            key = mediaAlert.key,
            releaseImmediately = true,
            reason = "media hun swipe up",
        )
    }

    fun onSwipeDismiss() {
        if (!UmoHeadsUp.isEnabled) return
        mediaAlert.wasSwipedAway = true
        headsUpRepository.removeNotification(
            key = mediaAlert.key,
            releaseImmediately = true,
            reason = "media hun swipe dismiss",
        )
        mediaInteractor.setInactive(mediaAlert.sessionId)
    }
}
