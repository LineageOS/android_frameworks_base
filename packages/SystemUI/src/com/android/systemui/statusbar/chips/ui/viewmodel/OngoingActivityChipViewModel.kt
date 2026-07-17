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

package com.android.systemui.statusbar.chips.ui.viewmodel

import android.content.Context
import com.android.internal.logging.InstanceId
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.SharedContainerTransitionAnimator
import com.android.systemui.animation.TransitionAnimator
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.core.Logger
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.chips.StatusBarChipsLog
import com.android.systemui.statusbar.chips.notification.domain.interactor.StatusBarNotificationChipsInteractor
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.uievents.StatusBarChipsUiEventLogger
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.domain.model.TopPinnedState
import com.android.systemui.statusbar.phone.SystemUIDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Interface for a view model that knows the display requirements for a single type of ongoing
 * activity chip.
 */
interface OngoingActivityChipViewModel {
    /** A flow modeling the chip that should be shown (or not shown). */
    val chip: StateFlow<OngoingActivityChipModel>

    companion object {
        /**
         * Creates a chip click callback with an [Expandable] parameter that launches a dialog
         * created by [dialogDelegate].
         */
        fun createDialogLaunchOnClickCallback(
            dialogDelegateCreator: (Context) -> SystemUIDialog.Delegate,
            dialogTransitionAnimator: DialogTransitionAnimator,
            cuj: DialogCuj,
            key: String,
            instanceId: InstanceId,
            uiEventLogger: StatusBarChipsUiEventLogger,
            @StatusBarChipsLog logger: LogBuffer,
            tag: String,
        ): (Expandable?) -> Unit {
            return { expandable ->
                logger.log(tag, LogLevel.INFO, {}, { "Chip clicked" })
                uiEventLogger.logChipTapToShow(key, instanceId)

                val controller = expandable?.dialogTransitionController(cuj)
                val viewContext = controller?.viewRoot?.view?.context
                if (viewContext != null) {
                    val dialog = dialogDelegateCreator(viewContext).createDialog()
                    if (TransitionAnimator.dynamicTargetResolutionEnabled()) {
                        dialogTransitionAnimator.show(
                            dialog,
                            expandable::dialogTransitionController,
                            controller.cuj,
                        )
                    } else {
                        dialogTransitionAnimator.show(dialog, controller)
                    }
                }
            }
        }

        private fun createNotificationToggleClickListener(
            @Application applicationScope: CoroutineScope,
            notifChipsInteractor: StatusBarNotificationChipsInteractor,
            headsUpNotificationInteractor: HeadsUpNotificationInteractor,
            sharedContainerTransitionAnimator: SharedContainerTransitionAnimator,
            logger: Logger,
            notificationKey: String,
        ): (Expandable?, Expandable?) -> Unit {
            return { from, to ->
                logger.i({ "Chip clicked: $str1" }) { str1 = notificationKey }
                // The notification pipeline needs everything to run on the main thread, so keep
                // these events on the main thread.
                applicationScope.launch {
                    notifChipsInteractor.onPromotedNotificationChipTapped(notificationKey)

                    // Only run the origin transition if the chip expandable is provided.
                    if (HeadlineHunAnimation.isEnabled && (from != null || to != null)) {
                        val hun =
                            headsUpNotificationInteractor.hunExpandables
                                .first { it.contains(notificationKey) }
                                .getValue(notificationKey)
                        // TODO(b/515411162): add error handling for timeouts / exceptions.
                        sharedContainerTransitionAnimator.runAnimation(
                            from = from ?: hun,
                            to = to ?: hun,
                            onStart = {
                                headsUpNotificationInteractor.addVisibleHun(notificationKey)
                            },
                        )
                    }
                }
            }
        }

        /**
         * Creates a click listener that will show or hide this chip's HUN depending on the current
         * state.
         */
        fun createNotificationToggleClickBehavior(
            @Application applicationScope: CoroutineScope,
            notifChipsInteractor: StatusBarNotificationChipsInteractor,
            headsUpNotificationInteractor: HeadsUpNotificationInteractor,
            sharedContainerTransitionAnimator: SharedContainerTransitionAnimator,
            logger: Logger,
            notificationKey: String,
            isShowingHeadsUpFromChipTap: Boolean,
        ): OngoingActivityChipModel.ClickBehavior {
            val clickListener =
                createNotificationToggleClickListener(
                    applicationScope = applicationScope,
                    notifChipsInteractor = notifChipsInteractor,
                    headsUpNotificationInteractor = headsUpNotificationInteractor,
                    sharedContainerTransitionAnimator = sharedContainerTransitionAnimator,
                    logger = logger,
                    notificationKey = notificationKey,
                )
            // Using the correct model here ensures that our custom content descriptions in
            // [OngoingActivityChip] work correctly.
            return if (isShowingHeadsUpFromChipTap) {
                OngoingActivityChipModel.ClickBehavior.HideHeadsUpNotification { expandable ->
                    clickListener.invoke(null, expandable)
                }
            } else {
                OngoingActivityChipModel.ClickBehavior.ShowHeadsUpNotification { expandable ->
                    clickListener.invoke(expandable, null)
                }
            }
        }

        /**
         * Returns true if this [TopPinnedState] means that the notification with the given key is
         * currently pinned because the user tapped the status bar chip for it.
         */
        fun TopPinnedState.isShowingHeadsUpFromChipTap(notificationKey: String): Boolean {
            return this is TopPinnedState.Pinned &&
                this.status == PinnedStatus.PinnedByUser &&
                this.key == notificationKey
        }
    }
}
