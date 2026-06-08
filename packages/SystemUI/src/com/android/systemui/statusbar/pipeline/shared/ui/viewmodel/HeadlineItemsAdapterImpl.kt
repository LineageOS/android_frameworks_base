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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import androidx.compose.runtime.snapshotFlow
import com.android.internal.logging.InstanceId
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Text
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemsAdapter
import com.android.systemui.media.remedia.domain.interactor.MediaInteractor
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Active
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ChipIcon
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Content
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsViewModel
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.domain.interactor.MediaHeadlineChipInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarVisibilityInteractor
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import java.text.NumberFormat
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class HeadlineItemsAdapterImpl
@Inject
constructor(
    @DisplayAware homeStatusBarVisibilityInteractor: HomeStatusBarVisibilityInteractor,
    @param:DisplayAware private val ongoingActivityChipsViewModel: OngoingActivityChipsViewModel,
    private val mediaInteractor: MediaInteractor,
    private val mediaChipInteractor: MediaHeadlineChipInteractor,
    private val headsUpNotificationInteractor: HeadsUpNotificationInteractor,
) : HeadlineItemsAdapter {
    private val mediaExpandables: MutableMap<InstanceId, Expandable> = mutableMapOf()

    private val mediaSessions: Flow<List<MediaSessionModel>> =
        if (HeadlineUmo.isEnabled) {
            snapshotFlow { mediaInteractor.sessions.filter { it.isActive } }
        } else {
            flowOf(emptyList())
        }

    override val chips: Flow<List<HeadlineChipItemViewModel>> =
        homeStatusBarVisibilityInteractor.canShowHeadline.flatMapLatestConflated { canShowHeadline
            ->
            if (!canShowHeadline) return@flatMapLatestConflated flowOf(emptyList())
            combine(
                    ongoingActivityChipsViewModel.chips,
                    mediaSessions,
                    headsUpNotificationInteractor.visibleHuns,
                    ::Triple,
                )
                .map { (chips, mediaSessions, visibleHuns) ->
                    buildList {
                        for (chip in
                            chips.active.filterNot {
                                it.isHidden || visibleHuns.contains(it.key)
                            }) {
                            add(
                                HeadlineChipItemViewModel(
                                    key = HeadlineItemKey.HeadlineChipItemKey(chip.key),
                                    startContents = chip.startContents(),
                                    endContents = chip.endContents(),
                                    expandable = chip.expandable ?: Expandable.empty(),
                                    clickBehavior = chip.clickBehavior,
                                )
                            )
                        }

                        val mediaExpandablesToRemove = mediaExpandables.keys.toMutableSet()
                        // TODO(512827918): Define ordering of media within the carousel
                        for (session in mediaSessions) {
                            mediaExpandablesToRemove.remove(session.key)
                            val expandable =
                                mediaExpandables[session.key]
                                    ?: run {
                                        val newExpandable = Expandable.empty()
                                        mediaExpandables[session.key] = newExpandable
                                        newExpandable
                                    }
                            add(mediaChip(session, expandable))
                        }
                        mediaExpandablesToRemove.forEach { mediaExpandables.remove(it) }
                    }
                }
        }

    private fun mediaChip(
        session: MediaSessionModel,
        expandable: Expandable,
    ): HeadlineChipItemViewModel =
        HeadlineChipItemViewModel(
            key = HeadlineItemKey.HeadlineChipItemKey(session.key),
            startContents = listOf(TextBasedContent.TextItem(Text.Loaded(session.appName))),
            endContents = listOf(TextBasedContent.TextItem(Text.Loaded(session.title))),
            expandable = expandable,
            clickBehavior =
                OngoingActivityChipModel.ClickBehavior.ExpandAction { expandable ->
                    if (UmoHeadsUp.isEnabled) {
                        mediaChipInteractor.onClicked(session)
                    } else {
                        session.onClick(expandable)
                    }
                },
        )

    private companion object {
        fun Active.startContents(): List<HeadlineItemContent> {
            return icon?.toHeadlineIcon()?.let { listOf(it) } ?: emptyList()
        }

        fun Active.endContents(): List<HeadlineItemContent> {
            return content.toHeadlineContent()?.let { listOf(it) } ?: emptyList()
        }

        fun ChipIcon.toHeadlineIcon(): HeadlineItemContent {
            return when (this) {
                is ChipIcon.SingleColorIcon -> {
                    HeadlineItemContent.IconItem(impl)
                }

                is ChipIcon.StatusBarNotificationIcon -> {
                    HeadlineItemContent.ImageViewItem(notificationKey, contentDescription)
                }

                is ChipIcon.AppIcon -> {
                    HeadlineItemContent.DrawableItem(drawable, contentDescription)
                }
            }
        }

        fun Content.toHeadlineContent(): HeadlineItemContent? {
            return when (this) {
                is Content.Countdown -> {
                    TextBasedContent.TextItem(
                        Text.Loaded(NumberFormat.getIntegerInstance().format(secondsUntilStarted))
                    )
                }

                is Content.ShortTimeDelta -> {
                    TextBasedContent.ShortTimeDelta(time, timeSource)
                }

                is Content.Timer -> {
                    TextBasedContent.TimerItem(this)
                }

                is Content.Text -> {
                    TextBasedContent.TextItem(Text.Loaded(text))
                }

                is Content.TextVariants -> {
                    // TODO(b/491453334): Support TextVariants
                    textVariants.firstOrNull()?.let { TextBasedContent.TextItem(Text.Loaded(it)) }
                }

                Content.IconOnly -> null
            }
        }
    }
}
