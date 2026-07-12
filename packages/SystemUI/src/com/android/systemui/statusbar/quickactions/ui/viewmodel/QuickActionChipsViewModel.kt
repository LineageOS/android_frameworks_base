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

package com.android.systemui.statusbar.quickactions.ui.viewmodel

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.contextualcursor.ui.viewmodel.ContextualCursorChipViewModel
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.shade.domain.interactor.DisplayAwareShadeElementToggleInteractor
import com.android.systemui.shade.domain.interactor.QuickActionsShadeElement
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarVisibilityInteractor
import com.android.systemui.statusbar.quickactions.StatusBarQuickActionChips
import com.android.systemui.statusbar.quickactions.assistant.StatusBarAssistantIcon
import com.android.systemui.statusbar.quickactions.assistant.ui.viewmodel.AssistantIconViewModel
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.AvControlsChipViewModel
import com.android.systemui.statusbar.quickactions.domain.interactor.QuickActionsInteractor
import com.android.systemui.statusbar.quickactions.ime.ui.viewmodel.ImeIndicatorChipViewModel
import com.android.systemui.statusbar.quickactions.media.ui.viewmodel.MediaControlChipViewModel
import com.android.systemui.statusbar.quickactions.screenrecord.ui.viewmodel.LargeScreenRecordingChipViewModel
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionPanelModel
import com.android.systemui.statusbar.quickactions.sharescreen.ui.viewmodel.ShareScreenPrivacyIndicatorViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * View model deciding which system process chips to show in the status bar. Emits a list of
 * [QuickActionChipModel]s.
 */
class QuickActionChipsViewModel
@AssistedInject
constructor(
    @Assisted private val displayId: Int,
    private val displayAwareShadeElementToggleInteractor: DisplayAwareShadeElementToggleInteractor,
    private val sceneInteractor: SceneInteractor,
    private val quickActionsInteractor: QuickActionsInteractor,
    private val homeStatusBarVisibilityInteractor: HomeStatusBarVisibilityInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    mediaControlChipFactory: MediaControlChipViewModel.Factory,
    avControlsChipFactory: AvControlsChipViewModel.Factory,
    shareScreenPrivacyIndicatorFactory: ShareScreenPrivacyIndicatorViewModel.Factory,
    assistantIconFactory: AssistantIconViewModel.Factory,
    imeIndicatorChipFactory: ImeIndicatorChipViewModel.Factory,
    largeScreenRecordingChipViewModelFactory: LargeScreenRecordingChipViewModel.Factory,
    contextualCursorChipFactory: ContextualCursorChipViewModel.Factory,
) : HydratedActivatable() {

    private val mediaControlChip by lazy { mediaControlChipFactory.create() }
    private val avControlsChip by lazy { avControlsChipFactory.create() }
    private val shareScreenPrivacyIndicator by lazy { shareScreenPrivacyIndicatorFactory.create() }
    private val assistantIcon by lazy { assistantIconFactory.create() }
    private val imeIndicatorChip by lazy { imeIndicatorChipFactory.create(displayId) }
    private val largeScreenRecordingChip by lazy {
        largeScreenRecordingChipViewModelFactory.create(displayId)
    }
    private val contextualCursorChip by lazy { contextualCursorChipFactory.create() }

    /** The ID of the current chip that is currently active, or `null` if no chip is active. */
    private val currentActiveQuickActionId: QuickActionChipId?
        get() = quickActionsInteractor.activePanel?.chipId.takeIf { isShadeWindowOnThisDisplay }

    private val isShadeWindowOnThisDisplay by
        homeStatusBarVisibilityInteractor.isShadeWindowOnThisDisplay.hydratedStateOf(
            traceName = "isShadeWindowOnThisDisplay"
        )

    private val isKeyguardShowing by
        keyguardInteractor.isKeyguardShowing.hydratedStateOf(traceName = "isKeyguardShowing")

    private val incomingQuickActionChipBundle: QuickActionChipBundle by derivedStateOf {
        QuickActionChipBundle(
            media = mediaControlChip.chip,
            privacy = avControlsChip.chip,
            shareScreen = shareScreenPrivacyIndicator.chip,
            assistant = assistantIcon.chip,
            ime = imeIndicatorChip.chip,
            largeScreenRecording = largeScreenRecordingChip.chip,
            contextualCursor = contextualCursorChip.chip,
        )
    }

    val shownQuickActionChips: List<QuickActionChipModel> by derivedStateOf {
        if (StatusBarQuickActionChips.isEnabled) {
            val bundle = incomingQuickActionChipBundle
            val mediaChip = bundle.media.takeIf { !isKeyguardShowing }

            listOfNotNull(
                    mediaChip,
                    bundle.privacy,
                    bundle.shareScreen,
                    bundle.largeScreenRecording,
                )
                .filterIsInstance<QuickActionChipModel.PopupChip>()
                .map { chip ->
                    chip.copy(
                        isPopupShown = chip.chipId == currentActiveQuickActionId,
                        togglePopup = { anchorBounds ->
                            val panel =
                                QuickActionPanelModel(
                                    chipId = chip.chipId,
                                    anchorBounds = anchorBounds,
                                    panelContentViewModelFactory = chip.popupViewModelFactory!!,
                                )
                            val element = QuickActionsShadeElement(panel, sceneInteractor)
                            displayAwareShadeElementToggleInteractor.toggleShadeElement(
                                element,
                                displayId,
                            )
                        },
                    )
                } +
                listOfNotNull(bundle.assistant, bundle.ime, bundle.contextualCursor).filter {
                    it !is QuickActionChipModel.Hidden
                }
        } else {
            emptyList()
        }
    }

    override suspend fun onActivated() {
        coroutineScope {
            launch { avControlsChip.activate() }
            launch { mediaControlChip.activate() }
            launch { shareScreenPrivacyIndicator.activate() }
            launch { largeScreenRecordingChip.activate() }
            if (StatusBarAssistantIcon.isEnabled) {
                launch { assistantIcon.activate() }
            }
            launch { imeIndicatorChip.activate() }

            launch {
                snapshotFlow {
                        val activeId = currentActiveQuickActionId ?: return@snapshotFlow false
                        val bundle = incomingQuickActionChipBundle

                        bundle.asList.find { it.chipId == activeId } is QuickActionChipModel.Hidden
                    }
                    .filter { isHidden -> isHidden }
                    .collect { quickActionsInteractor.close() }
            }
        }
    }

    private data class QuickActionChipBundle(
        val media: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.MediaControl),
        val privacy: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.AvControlsIndicator),
        val shareScreen: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ShareScreenPrivacyIndicator),
        val assistant: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.AssistantIcon),
        val ime: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ImeIndicator),
        val largeScreenRecording: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ScreenRecording),
        val contextualCursor: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ContextualCursor),
    ) {
        val asList: List<QuickActionChipModel>
            get() =
                listOf(
                    media,
                    privacy,
                    shareScreen,
                    assistant,
                    ime,
                    largeScreenRecording,
                    contextualCursor,
                )
    }

    @AssistedFactory
    interface Factory {
        fun create(displayId: Int): QuickActionChipsViewModel
    }
}
