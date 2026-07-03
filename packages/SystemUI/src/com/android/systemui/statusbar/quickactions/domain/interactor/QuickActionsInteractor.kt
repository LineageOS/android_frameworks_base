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

package com.android.systemui.statusbar.quickactions.domain.interactor

import com.android.systemui.common.domain.interactor.SysUIStateDisplaysInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.model.StateChange
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.shade.display.domain.interactor.ShadeExpansionTargetDisplayInteractor
import com.android.systemui.shade.domain.interactor.ShadeDisplaysInteractor
import com.android.systemui.shared.system.QuickStepContract
import com.android.systemui.statusbar.CommandQueue
import com.android.systemui.statusbar.quickactions.data.repository.QuickActionChipsRepository
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionPanelModel
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

@SysUISingleton
class QuickActionsInteractor
@Inject
constructor(
    private val repository: QuickActionChipsRepository,
    private val sceneInteractor: SceneInteractor,
    private val commandQueue: CommandQueue,
    @Application private val applicationScope: CoroutineScope,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @Main private val snapshotFlowBuilder: SnapshotFlowBuilder,
    private val sysuiStateInteractor: SysUIStateDisplaysInteractor,
    private val shadeDisplaysInteractor: Lazy<ShadeDisplaysInteractor>,
    private val shadeExpansionTargetDisplayInteractor: Lazy<ShadeExpansionTargetDisplayInteractor>,
) {
    // TODO: b/521130622 - Get proper fix of the quick action dismissal issue and remove this
    // workaround
    private val commandQueueCallback =
        object : CommandQueue.Callbacks {
            override fun animateCollapsePanels(flags: Int, force: Boolean) {
                close()
            }
        }

    init {
        commandQueue.addCallback(commandQueueCallback)

        // TODO: b/521130622 - Get proper fix of the quick action dismissal issue and remove this
        // workaround
        applicationScope.launch(mainDispatcher) {
            snapshotFlowBuilder
                .snapshotFlow { Overlays.Bouncer in sceneInteractor.currentOverlaysAsState }
                .distinctUntilChanged()
                .filter { isBouncerShowing -> isBouncerShowing }
                .collect { close() }
        }
    }

    /** The previously active QuickActionPanel. */
    private var lastActivePanel: QuickActionPanelModel? = null

    /**
     * The currently active QuickActionPanel. The panel is only considered active if the
     * Overlays.QuickAction is present in currentOverlays or if it is transitioning in or out.
     */
    val activePanel: QuickActionPanelModel?
        get() = repository.activePanel.value.takeIf { isOverlayActive() }

    /** Sets the active panel. */
    fun setActivePanel(panel: QuickActionPanelModel) {
        repository.setActivePanel(panel)
    }

    /** Expands a QuickActionPanel if it isn't currently open. Closes it otherwise. */
    fun toggle(panel: QuickActionPanelModel) {
        if (isOverlayActive() && panel.chipId == lastActivePanel?.chipId) {
            close()
        } else {
            expand(panel)
        }
    }

    /**
     * Closes any other overlays and then displays the provided panel in the QuickActions Overlay.
     */
    fun expand(panel: QuickActionPanelModel) {
        val currentOverlays = sceneInteractor.currentOverlaysAsState

        currentOverlays
            .filter { it in MUTUALLY_EXCLUSIVE_OVERLAYS }
            .forEach { overlay ->
                sceneInteractor.hideOverlay(
                    overlay = overlay,
                    loggingReason = "Expanding QuickAction Overlay",
                )
            }

        // TODO(b/494657434): Exempt QuickActionChips from Shade window dismissal logic.
        // Currently, clicking a chip registers as an out-of-bounds click, which dismisses
        // the Shade. Because the Shade is transitioning out, subsequent showOverlay()
        // calls for the chip's new content are rejected.
        if (Overlays.QuickAction in currentOverlays) {
            sceneInteractor.instantlyHideOverlay(
                overlay = Overlays.QuickAction,
                loggingReason = "Switching to different panel in the QuickAction Overlay",
            )
        }

        repository.setActivePanel(panel)
        lastActivePanel = panel

        sceneInteractor.showOverlay(
            overlay = Overlays.QuickAction,
            loggingReason = "QuickActionChipsInteractor.expand",
        )
        setSysUiStateFlagEnabled(true)
    }

    /** Clears the active panel state and hides the overlay. */
    fun close() {
        repository.setActivePanel(null)
        sceneInteractor.hideOverlay(Overlays.QuickAction, "QuickActionChipsInteractor.close")
        setSysUiStateFlagEnabled(false)
    }

    /**
     * True if actively animating in/out, preventing double-toggles during the animation gap.
     * Otherwise, fallback to the current overlay state.
     */
    private fun isOverlayActive(): Boolean {
        return with(sceneInteractor.transitionState) {
            isTransitioningFromOrTo(Overlays.QuickAction) || Overlays.QuickAction in currentOverlays
        }
    }

    private fun setSysUiStateFlagEnabled(enabled: Boolean) {
        sysuiStateInteractor.setFlags(
            shadeDisplaysInteractor.get().displayId.value,
            StateChange().setFlag(QuickStepContract.SYSUI_STATE_QUICK_ACTIONS_SHOWING, enabled),
        )
    }

    companion object {
        private val MUTUALLY_EXCLUSIVE_OVERLAYS =
            setOf(Overlays.QuickSettingsShade, Overlays.NotificationsShade)
    }
}
