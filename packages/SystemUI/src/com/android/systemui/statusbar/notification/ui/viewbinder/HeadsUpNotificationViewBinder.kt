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

package com.android.systemui.statusbar.notification.ui.viewbinder

import android.graphics.RectF
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.notifications.visualalerts.headsup.shared.HeadsUpRowKey
import com.android.systemui.shade.domain.interactor.ShadeStatusBarComponentsInteractor
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationListViewModel
import com.android.systemui.util.kotlin.sample
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest

class HeadsUpNotificationViewBinder
@Inject
constructor(
    private val viewModel: NotificationListViewModel,
    private val shadeStatusBarComponentsInteractor: ShadeStatusBarComponentsInteractor,
) {
    suspend fun bindHeadsUpNotifications(parentView: NotificationStackScrollLayout): Unit =
        coroutineScope {
            launch {
                var previousKeys = emptySet<HeadsUpRowKey>()
                combine(
                        viewModel.pinnedHeadsUpRowKeys,
                        viewModel.activeHeadsUpRowKeys,
                        visibleNotificationChipsWithBounds(),
                    ) { pinned, active, chips ->
                        Triple(pinned, active, chips)
                    }
                    .sample(viewModel.headsUpAnimationsEnabled, ::Pair)
                    .collect { (data, animationsEnabled) ->
                        val (pinned, all, statusBarChips) = data

                        val added =
                            if (HeadlineHunAnimation.isEnabled) {
                                pinned - previousKeys
                            } else {
                                all.union(pinned) - previousKeys
                            }
                        val removed = previousKeys - pinned
                        previousKeys = pinned

                        if (animationsEnabled) {
                            for (key in added) {
                                val row = obtainView(key) ?: continue
                                val statusBarChipBounds: RectF? = statusBarChips[row.key]
                                parentView.generateHeadsUpAnimation(
                                    row,
                                    /* isHeadsUp = */ true,
                                    statusBarChipBounds,
                                )
                            }
                            for (key in removed) {
                                if (!parentView.isBeingDragged && !parentView.isTrackingHeadsUp) {
                                    val row = obtainView(key) ?: continue
                                    val statusBarChipBounds: RectF? = statusBarChips[row.key]
                                    parentView.generateHeadsUpAnimation(
                                        row,
                                        /* isHeadsUp= */ false,
                                        statusBarChipBounds,
                                    )
                                    row.markHeadsUpSeen()
                                } else if (HeadlineHunAnimation.isEnabled) {
                                    parentView.removeHeadsUpWithoutAnimation(
                                        obtainNotificationKey(key)
                                    )
                                    obtainView(key)?.markHeadsUpSeen()
                                }
                            }
                        }
                    }
            }
            launch {
                viewModel.topHeadsUpRow.collect { key ->
                    parentView.setTopHeadsUpRow(key?.let(::obtainView))
                }
            }
            launch {
                viewModel.hasPinnedHeadsUpRow.collect { parentView.setInHeadsUpPinnedMode(it) }
            }
            launch {
                parentView.isHeadsUpAnimatingAway.collect { viewModel.setHeadsUpAnimatingAway(it) }
            }
            launch {
                combine(viewModel.isTrackingHeadsUp, viewModel.topHeadsUpRow, ::Pair).collect {
                    (isTracking, topRow) ->
                    parentView.setTrackingHeadsUp(
                        if (isTracking) topRow?.let(::obtainView) else null
                    )
                }
            }
            launch {
                viewModel.topHeadsUpRowIfPinned.collect { key ->
                    parentView.setTopHeadsUpRowIfPinned(key?.let(::obtainView))
                }
            }
        }

    private fun obtainNotificationKey(key: HeadsUpRowKey): String {
        return viewModel.notificationKey(key) as String
    }

    private fun obtainView(key: HeadsUpRowKey): ExpandableNotificationRow? {
        return viewModel.elementKeyFor(key) as? ExpandableNotificationRow
    }

    private fun visibleNotificationChipsWithBounds(): Flow<Map<String, RectF>> =
        shadeStatusBarComponentsInteractor.ongoingActivityChipsViewModel.flatMapLatest {
            it.visibleNotificationChipsWithBounds
        }
}

private val NotificationStackScrollLayout.isHeadsUpAnimatingAway: Flow<Boolean>
    get() = conflatedCallbackFlow {
        setHeadsUpAnimatingAwayListener { animatingAway -> trySend(animatingAway) }
        awaitClose { setHeadsUpAnimatingAwayListener(null) }
    }
