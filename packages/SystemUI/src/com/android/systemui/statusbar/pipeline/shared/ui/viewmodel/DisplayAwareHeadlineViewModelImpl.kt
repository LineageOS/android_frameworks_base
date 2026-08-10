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

import android.content.Context
import android.view.Display
import android.widget.ImageView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.animation.Expandable
import com.android.systemui.camera.domain.interactor.CameraProtectionInteractor
import com.android.systemui.common.shared.model.Text.Loaded
import com.android.systemui.common.shared.model.asIcon
import com.android.systemui.display.dagger.DisplayAware
import com.android.systemui.display.dagger.DisplayId
import com.android.systemui.display.domain.interactor.DisplayStateInteractor
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent.IconItem
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent.TextItem
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineBriefItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemsAdapter
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import com.android.systemui.headline.ui.viewmodel.MutableHeadlineViewModel
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.notifications.data.repository.ActiveNotificationsStore
import com.android.systemui.notifications.visualalerts.briefs.domain.interactor.NotificationBriefsInteractor
import com.android.systemui.notifications.visualalerts.briefs.domain.model.NotificationBriefModel
import com.android.systemui.notifications.visualalerts.briefs.shared.NotificationBriefs
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.ConnectedDisplaysStatusBarNotificationIconViewStore
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class DisplayAwareHeadlineViewModelImpl
@AssistedInject
constructor(
    @DisplayAware private val context: Context,
    @field:DisplayId @DisplayAware private val thisDisplayId: Int,
    @DisplayAware private val adapter: HeadlineItemsAdapter,
    @DisplayAware private val displayStateInteractor: DisplayStateInteractor,
    iconViewStoreFactory: ConnectedDisplaysStatusBarNotificationIconViewStore.Factory,
    private val delegateViewModel: MutableHeadlineViewModel,
    private val briefsInteractor: NotificationBriefsInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val cameraProtectionInteractor: CameraProtectionInteractor,
    private val agentIconInteractor: AgentIconInteractor,
) : HeadlineViewModel by delegateViewModel, HydratedActivatable(enableEnqueuedActivations = true) {

    override val format: HeadlineFormat by
        displayStateInteractor.isWideScreen
            .map(::headlineFormat)
            .hydratedStateOf("format", headlineFormat(displayStateInteractor.isWideScreen.value))

    override val cameraProtectionBounds: android.graphics.Rect? by
        cameraProtectionInteractor.activeProtectionInfo
            .map { info ->
                if (info?.displayUniqueId == context.display.uniqueId) info?.bounds else null
            }
            .hydratedStateOf("cameraProtectionBounds", null)

    private val iconViewStore: ConnectedDisplaysStatusBarNotificationIconViewStore =
        iconViewStoreFactory.create(thisDisplayId)

    private var briefExpandable: Pair<ActiveNotificationsStore.Key.Individual, Expandable>? = null

    private fun headlineFormat(largeScreen: Boolean): HeadlineFormat {
        return if (largeScreen) HeadlineFormat.EXPANDED else HeadlineFormat.CAROUSEL
    }

    override fun iconView(key: String): ImageView? {
        return iconViewStore.iconView(key)
    }

    override fun onOverflowDotClicked() {
        shadeInteractor.expandNotificationsShade(
            loggingReason = "HeadlineViewModel.onOverflowDotClicked"
        )
    }

    override suspend fun onActivated() {
        coroutineScope {
            launch { iconViewStore.activate() }

            // TODO(b/545155922): Move the suppression logic to other class?
            val isSuppressedFlow =
                if (thisDisplayId == Display.DEFAULT_DISPLAY) {
                    snapshotFlow { agentIconInteractor.isAgentWhispering }
                } else {
                    flowOf(false)
                }

            launch {
                combine(adapter.chips, isSuppressedFlow) { chips, isSuppressed ->
                        if (isSuppressed) emptyList() else chips
                    }
                    .collect { delegateViewModel.updateChips(it) }
            }
            if (NotificationBriefs.isEnabled) {
                launch {
                    combine(briefsInteractor.currentBrief, isSuppressedFlow) { brief, isSuppressed
                            ->
                            if (isSuppressed) null else brief
                        }
                        .collect { brief ->
                            delegateViewModel.updateBriefs(
                                brief?.let {
                                    val cachedExpandable = briefExpandable
                                    val expandable =
                                        if (cachedExpandable?.first != it.key) {
                                            val newExpandable = Expandable.empty()
                                            briefExpandable = Pair(it.key, newExpandable)
                                            newExpandable
                                        } else {
                                            cachedExpandable.second
                                        }
                                    listOf(briefItem(brief, expandable))
                                } ?: emptyList()
                            )
                        }
                }
            }
            launch { adapter.hasVisibleHun.collect { delegateViewModel.updateHasVisibleHun(it) } }
        }
    }

    private fun briefItem(brief: NotificationBriefModel, expandable: Expandable) =
        HeadlineBriefItemViewModel(
            key = HeadlineBriefItemKey(brief.key),
            startContents =
                buildList {
                    brief.model.icon?.drawable?.also { add(IconItem(it.asIcon())) }
                    brief.model.title?.also { add(TextItem(Loaded(it.toString()))) }
                },
            endContents =
                brief.model.text?.let { listOf(TextItem(Loaded(it.toString()))) } ?: emptyList(),
            expandable = expandable,
            clickBehavior =
                OngoingActivityChipModel.ClickBehavior.ShowHeadsUpNotification {
                    enqueueOnActivatedScope { briefsInteractor.requestBriefToHeadsUp(brief.key) }
                },
        )

    @AssistedFactory
    interface Factory : HeadlineViewModel.Factory {
        override fun create(): DisplayAwareHeadlineViewModelImpl
    }
}
