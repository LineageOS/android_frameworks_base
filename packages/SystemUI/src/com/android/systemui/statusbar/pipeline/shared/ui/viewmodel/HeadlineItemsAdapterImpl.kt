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

import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Text
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemsAdapter
import com.android.systemui.kairos.BuildScope
import com.android.systemui.kairos.ConflatedMutableEvents
import com.android.systemui.kairos.EventsLoop
import com.android.systemui.kairos.KairosNetwork
import com.android.systemui.kairos.State
import com.android.systemui.kairos.asyncEvent
import com.android.systemui.kairos.buildSpec
import com.android.systemui.kairos.combine
import com.android.systemui.kairos.emptyEvents
import com.android.systemui.kairos.flatMap
import com.android.systemui.kairos.map
import com.android.systemui.kairos.mapCheap
import com.android.systemui.kairos.mergeWith
import com.android.systemui.kairos.switchEvents
import com.android.systemui.kairos.toColdConflatedFlow
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.media.domain.interactor.HeadlineMediaChipsInteractor
import com.android.systemui.statusbar.chips.media.domain.interactor.HeadlineMediaChipsInteractor.MediaChipInteractor
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Active as ActiveChipModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ChipIcon
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ClickBehavior
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Content
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsViewModel
import com.android.systemui.statusbar.notification.collection.notifcollection.CommonNotifCollection
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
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
    private val mediaChipsInteractor: HeadlineMediaChipsInteractor,
    headsUpNotificationInteractor: HeadsUpNotificationInteractor,
    kairosNetwork: KairosNetwork,
    private val notifCollection: CommonNotifCollection,
    private val activityStarter: ActivityStarter,
) : HeadlineItemsAdapter {

    private val ongoingChips: Flow<Sequence<HeadlineChipItemViewModel>> =
        combine(
            ongoingActivityChipsViewModel.chips.map { it.active },
            headsUpNotificationInteractor.visibleHuns,
        ) { activeChips, visibleHuns ->
            activeChips
                .asSequence()
                .filterNot { it.isHidden || it.key in visibleHuns }
                .map { ongoingActivityChip(it, notifCollection, activityStarter) }
        }

    private val mediaChips: Flow<List<HeadlineChipItemViewModel>> =
        buildSpec {
                mediaChipsInteractor.chipsById
                    // use mapLatest so that the chip is torn down when the session ends
                    .mapLatestBuildForKey { _, session -> mediaChip(session) }
                    .flatMap { it.values.combine() }
            }
            .toColdConflatedFlow(kairosNetwork)

    private val activeChips: Flow<List<HeadlineChipItemViewModel>> =
        combine(ongoingChips, mediaChips) { ongoing, media -> (ongoing + media).toList() }

    override val chips: Flow<List<HeadlineChipItemViewModel>> =
        homeStatusBarVisibilityInteractor.canShowHeadline.flatMapLatestConflated { canShowHeadline
            ->
            if (canShowHeadline) activeChips else flowOf(emptyList())
        }
}

private fun ongoingActivityChip(
    chip: ActiveChipModel,
    notifCollection: CommonNotifCollection,
    activityStarter: ActivityStarter,
): HeadlineChipItemViewModel =
    HeadlineChipItemViewModel(
        key = HeadlineItemKey.HeadlineChipItemKey(chip.key),
        startContents = chip.startContents(),
        endContents = chip.endContents(),
        expandable = chip.expandable ?: Expandable.empty(),
        clickBehavior = chip.clickBehavior,
        longClickBehavior = chip.longClickBehavior(notifCollection, activityStarter),
    )

private fun BuildScope.mediaChip(
    interactor: State<MediaChipInteractor>
): State<HeadlineChipItemViewModel> {
    // Emits when the chip is clicked.
    val clickEvents = ConflatedMutableEvents<Unit>()
    // Emits when the heads-up alert disappears (see below).
    var hunDisappearEvents by EventsLoop<Unit>()
    // Tracks whether the heads-up alert is visible, based on the appear/disappear events above.
    val hunVisible: State<Boolean> =
        clickEvents
            .mapCheap { true }
            .mergeWith(hunDisappearEvents.mapCheap { false })
            .holdState(false)
    hunDisappearEvents =
        hunVisible
            .mapLatestBuild { visible ->
                // when the heads-up alert is visible, show the media alert and return its
                // completion event.
                if (visible) interactor.sample().let { asyncEvent { it.showMediaAlert() } }
                else emptyEvents
            }
            // switch-in the completion event for the current alert, if present
            .switchEvents()
    val expandable = Expandable.empty()
    // Construct a media chip that tracks [interactor]
    return interactor.map { interactor ->
        mediaChip(
            interactor,
            expandable,
            clickBehavior =
                ClickBehavior.ExpandAction { expandable ->
                    if (UmoHeadsUp.isEnabled) {
                        clickEvents.emit(Unit)
                    } else {
                        interactor.showApplication(expandable)
                    }
                },
        )
    }
}

private fun mediaChip(
    interactor: MediaChipInteractor,
    expandable: Expandable,
    clickBehavior: ClickBehavior,
): HeadlineChipItemViewModel {
    val startContent =
        interactor.background?.let { artwork -> HeadlineItemContent.ClippedIconItem(icon = artwork) }
            ?: HeadlineItemContent.IconItem(interactor.appIconModel.appIcon)
    val endContent =
        HeadlineItemContent.AnimatedIconItem(
            playingRes = R.raw.audio_bars_playing_small,
            inRes = R.raw.audio_bars_in_small,
            outRes = R.raw.audio_bars_out_small,
            idleRes = R.drawable.audio_bars_idle,
            isPlaying = interactor.state == MediaSessionState.Playing,
        )
    return HeadlineChipItemViewModel(
        key = HeadlineItemKey.HeadlineChipItemKey(interactor.sessionId),
        startContents = listOf(startContent),
        endContents = listOf(endContent),
        expandable = expandable,
        clickBehavior = clickBehavior,
    )
}

private fun ActiveChipModel.longClickBehavior(
    notifCollection: CommonNotifCollection,
    activityStarter: ActivityStarter,
): ClickBehavior {
    return notificationKey?.let { notifKey ->
        val entry = notifCollection.getEntry(notifKey)
        val pendingIntent = entry?.sbn?.notification?.contentIntent
        if (pendingIntent != null) {
            ClickBehavior.ExpandAction {
                activityStarter.postStartActivityDismissingKeyguard(pendingIntent)
            }
        } else {
            ClickBehavior.None
        }
    } ?: ClickBehavior.None
}

private fun ActiveChipModel.startContents(): List<HeadlineItemContent> =
    icon?.toHeadlineIcon()?.let { listOf(it) } ?: emptyList()

private fun ActiveChipModel.endContents(): List<HeadlineItemContent> =
    content.toHeadlineContent()?.let { listOf(it) } ?: emptyList()

private fun ChipIcon.toHeadlineIcon(): HeadlineItemContent =
    when (this) {
        is ChipIcon.SingleColorIcon -> HeadlineItemContent.IconItem(impl)

        is ChipIcon.StatusBarNotificationIcon ->
            HeadlineItemContent.ImageViewItem(notificationKey, contentDescription)

        is ChipIcon.AppIcon -> HeadlineItemContent.DrawableItem(drawable, contentDescription)
    }

private fun Content.toHeadlineContent(): HeadlineItemContent? =
    when (this) {
        is Content.Countdown ->
            TextBasedContent.TextItem(
                Text.Loaded(NumberFormat.getIntegerInstance().format(secondsUntilStarted))
            )

        is Content.ShortTimeDelta -> TextBasedContent.ShortTimeDelta(time, timeSource)

        is Content.Timer -> TextBasedContent.TimerItem(this)

        is Content.Text -> TextBasedContent.TextItem(Text.Loaded(text))

        is Content.TextVariants ->
            // TODO(b/491453334): Support TextVariants
            textVariants.firstOrNull()?.let { TextBasedContent.TextItem(Text.Loaded(it)) }

        Content.IconOnly -> null
    }
