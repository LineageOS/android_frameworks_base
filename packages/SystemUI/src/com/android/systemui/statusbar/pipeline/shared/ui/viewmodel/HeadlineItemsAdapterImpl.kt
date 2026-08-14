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

import com.android.internal.logging.InstanceId
import com.android.systemui.activity.data.repository.ActivityManagerRepository
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Text
import com.android.systemui.common.shared.model.copy
import com.android.systemui.display.dagger.DisplayAware
import com.android.systemui.dump.DumpManager
import com.android.systemui.headline.shared.HeadlineLog
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.model.HeadlineIconBackgroundModel
import com.android.systemui.headline.ui.viewmodel.HeadlineFormatModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemsAdapter
import com.android.systemui.kairos.BuildScope
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.KairosNetwork
import com.android.systemui.kairos.State
import com.android.systemui.kairos.buildSpec
import com.android.systemui.kairos.combine
import com.android.systemui.kairos.flatMap
import com.android.systemui.kairos.map
import com.android.systemui.kairos.mapCheapUnsafe
import com.android.systemui.kairos.mapIncrementalState
import com.android.systemui.kairos.not
import com.android.systemui.kairos.stateOf
import com.android.systemui.kairos.toColdConflatedFlow
import com.android.systemui.kairos.util.maybeOf
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.media.domain.interactor.HeadlineMediaChipsInteractor
import com.android.systemui.statusbar.chips.media.domain.interactor.HeadlineMediaChipsInteractor.MediaChipInteractor
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Active as ActiveChipModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ChipIcon
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ClickBehavior
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Content
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsViewModel
import com.android.systemui.statusbar.notification.collection.notifcollection.CommonNotifCollection
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarVisibilityInteractor
import com.android.systemui.util.kotlin.FlowDumperImpl
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class HeadlineItemsAdapterImpl
@Inject
constructor(
    private val activityManagerRepo: ActivityManagerRepository,
    @DisplayAware homeStatusBarVisibilityInteractor: HomeStatusBarVisibilityInteractor,
    @DisplayAware ongoingActivityChipsViewModel: OngoingActivityChipsViewModel,
    @DisplayAware headlineFormat: HeadlineFormatModel,
    mediaChipsInteractor: HeadlineMediaChipsInteractor,
    headsUpNotificationInteractor: HeadsUpNotificationInteractor,
    kairosNetwork: KairosNetwork,
    notifCollection: CommonNotifCollection,
    activityStarter: ActivityStarter,
    dumpManager: DumpManager,
    @HeadlineLog logBuffer: LogBuffer,
) : HeadlineItemsAdapter, FlowDumperImpl(dumpManager) {

    private val logger = Logger(logBuffer, TAG)

    private val ongoingChips: Flow<List<HeadlineChipItemViewModel>> =
        combine(headlineFormat.formatFlow, ongoingActivityChipsViewModel.chips) { format, chips ->
            chips.active
                .filterNot { it.shouldHide(format) }
                .map { ongoingActivityChip(it, notifCollection, activityStarter) }
        }

    private fun ActiveChipModel.shouldHide(format: HeadlineFormat): Boolean =
        isHidden || (format == HeadlineFormat.EXPANDED && isShowingHeadsUp)

    private val mediaChips: Flow<List<HeadlineChipItemViewModel>> =
        buildSpec {
                val chipsById: Incremental<InstanceId, HeadlineChipItemViewModel> =
                    mediaChipsInteractor.chipsById
                        .mapLatestBuildForKey { _, chip ->
                            object {
                                val chipInteractor: State<MediaChipInteractor> = chip
                                val isHeadsUpShowing: State<Boolean> = chip.flatMapLatestBuild {
                                    stateOf(it.headsUpShowing)
                                }
                                val isAppVisibleInForeground: State<Boolean> =
                                    chip.flatMapLatestBuild {
                                        isAppVisibleInForeground(it)
                                    }
                            }
                        }
                        // Show only if not heads-up alerting, and app is not in foreground.
                        .mapIncrementalState { (_, chipData) ->
                            val mediaChip = mediaChip(chipData.chipInteractor)
                            val showChip =
                                combine(
                                    chipData.isHeadsUpShowing,
                                    chipData.isAppVisibleInForeground,
                                ) { showing, visible ->
                                    !showing && !visible
                                }
                            showChip.flatMap {
                                if (it) mediaChip.mapCheapUnsafe { maybeOf(it) }
                                else stateOf(maybeOf())
                            }
                        }
                // use ordering provided by the interactor
                combine(mediaChipsInteractor.orderedChipIds, chipsById) { ids, chips ->
                    ids.mapNotNull { chips[it] }
                }
            }
            .toColdConflatedFlow(kairosNetwork)
            .dumpWhileCollecting("mediaChips")

    private val activeChips: Flow<List<HeadlineChipItemViewModel>> =
        combine(ongoingChips, mediaChips) { ongoing, media -> (ongoing + media).toList() }

    override val chips: Flow<List<HeadlineChipItemViewModel>> =
        homeStatusBarVisibilityInteractor.canShowHeadline
            .dumpWhileCollecting("canShowHeadline")
            .flatMapLatestConflated { canShowHeadline ->
                if (canShowHeadline) activeChips else flowOf(emptyList())
            }
            .dumpWhileCollecting("chips")

    override val hasVisibleHun: Flow<Boolean> =
        if (StatusBarHeadline.isEnabled) {
            combine(activeChips, headsUpNotificationInteractor.visibleHuns) {
                activeChips,
                visibleHuns ->
                activeChips.any { it.key.key in visibleHuns }
            }
        } else {
            flowOf(false)
        }

    private fun BuildScope.isAppVisibleInForeground(chip: MediaChipInteractor): State<Boolean> =
        activityManagerRepo
            .createIsAppVisibleFlow(chip.uid, logger, TAG)
            .toState(activityManagerRepo.isAppVisible(chip.uid))
}

private const val TAG = "HeadlineItemsAdapterImpl"

private fun ongoingActivityChip(
    chip: ActiveChipModel,
    notifCollection: CommonNotifCollection,
    activityStarter: ActivityStarter,
): HeadlineChipItemViewModel =
    HeadlineChipItemViewModel(
        key =
            HeadlineItemKey.HeadlineChipItemKey(
                key = chip.notificationKey ?: chip.key,
                cujTag =
                    if (chip.notificationKey != null) {
                        "notif:${chip.managingPackageName ?: "unknown"}"
                    } else {
                        chip.key
                    },
            ),
        startContents = chip.startContents(),
        endContents = chip.endContents(),
        expandable = chip.expandable ?: Expandable.empty(),
        clickBehavior = chip.clickBehavior,
        longClickBehavior = chip.longClickBehavior(notifCollection, activityStarter),
        isImportantForPrivacy = chip.isImportantForPrivacy,
    )

private fun mediaChip(interactor: State<MediaChipInteractor>): State<HeadlineChipItemViewModel> {
    val expandable = Expandable.empty()
    // Construct a media chip that tracks [interactor]
    return interactor.map { interactor ->
        mediaChip(
            interactor,
            expandable,
            clickBehavior =
                ClickBehavior.ExpandAction { expandable ->
                    if (UmoHeadsUp.isEnabled) {
                        interactor.showMediaAlert(expandable)
                    } else {
                        interactor.showApplication(expandable)
                    }
                },
            longClickBehavior =
                ClickBehavior.ExpandAction { expandable -> interactor.showApplication(expandable) },
        )
    }
}

private fun mediaChip(
    interactor: MediaChipInteractor,
    expandable: Expandable,
    clickBehavior: ClickBehavior,
    longClickBehavior: ClickBehavior,
): HeadlineChipItemViewModel {
    val contentDescription = ContentDescription.Loaded(interactor.contentDescription)
    val startContent =
        interactor.background?.let { artwork ->
            IconBasedContent.ClippedIconItem(
                icon = artwork.copy(contentDescription = contentDescription)
            )
        }
            ?: IconBasedContent.IconItem(
                interactor.appIconModel.appIcon.copy(contentDescription = contentDescription)
            )
    val endContent =
        IconBasedContent.AnimatedIconItem(
            playingRes = R.raw.audio_bars_playing_small,
            inRes = R.raw.audio_bars_in_small,
            outRes = R.raw.audio_bars_out_small,
            idleRes = R.drawable.audio_bars_idle,
            isPlaying = interactor.state == MediaSessionState.Playing,
        )
    return HeadlineChipItemViewModel(
        key = HeadlineItemKey.HeadlineChipItemKey(interactor.sessionId, cujTag = "media"),
        startContents = listOf(startContent),
        endContents = listOf(endContent),
        expandable = expandable,
        clickBehavior = clickBehavior,
        longClickBehavior = longClickBehavior,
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
    icon?.toHeadlineIcon(colors.toHeadlineIconBackgroundModel())?.let { listOf(it) } ?: emptyList()

/** Returns the decorative icon if present, or the text based content otherwise. */
private fun ActiveChipModel.endContents(): List<HeadlineItemContent> {
    return if (decorativeIcon != null) {
        decorativeIcon?.toHeadlineIcon()?.let { listOf(it) } ?: emptyList()
    } else {
        content.toHeadlineContent()?.let { listOf(it) } ?: emptyList()
    }
}

private fun ChipIcon.toHeadlineIcon(colors: HeadlineIconBackgroundModel): IconBasedContent =
    when (this) {
        is ChipIcon.SingleColorIcon -> IconBasedContent.IconItem(impl, colors)

        is ChipIcon.StatusBarNotificationIcon ->
            IconBasedContent.ImageViewItem(notificationKey, contentDescription, colors)

        is ChipIcon.AppIcon -> IconBasedContent.DrawableItem(drawable, contentDescription, colors)
    }

private fun OngoingActivityChipModel.DecorativeIcon.toHeadlineIcon(): IconBasedContent {
    return IconBasedContent.IconItem(icon, colors.toHeadlineIconBackgroundModel())
}

private fun ColorsModel.toHeadlineIconBackgroundModel(): HeadlineIconBackgroundModel {
    return when (this) {
        is ColorsModel.Custom ->
            HeadlineIconBackgroundModel.Custom(backgroundColorInt = backgroundColorInt)
        ColorsModel.Red -> HeadlineIconBackgroundModel.Red
        else -> HeadlineIconBackgroundModel.Default
    }
}

private fun Content.toHeadlineContent(): HeadlineItemContent? =
    when (this) {
        is Content.Countdown -> TextBasedContent.CountdownItem(secondsUntilStarted)

        is Content.ShortTimeDelta -> TextBasedContent.ShortTimeDelta(time, timeSource)

        is Content.Timer -> TextBasedContent.TimerItem(this)

        is Content.Text -> TextBasedContent.TextItem(Text.Loaded(text))

        is Content.TextVariants ->
            // TODO(b/491453334): Support TextVariants
            textVariants.firstOrNull()?.let { TextBasedContent.TextItem(Text.Loaded(it)) }

        Content.IconOnly -> null
    }
