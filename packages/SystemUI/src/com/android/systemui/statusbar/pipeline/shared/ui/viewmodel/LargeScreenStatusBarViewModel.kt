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

import android.graphics.RectF
import android.view.Display.DEFAULT_DISPLAY
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.DisplayAwareShadeElementToggleInteractor
import com.android.systemui.shade.domain.interactor.QuickActionsShadeElement
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarVisibilityInteractor
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.statusbar.quickactions.calendar.ui.viewmodel.CalendarPopupViewModel
import com.android.systemui.statusbar.quickactions.domain.interactor.QuickActionsInteractor
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionPanelModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class LargeScreenStatusBarViewModel
@AssistedInject
constructor(
    @Assisted val displayId: Int,
    private val sceneInteractor: SceneInteractor,
    private val displayAwareShadeElementToggleInteractor: DisplayAwareShadeElementToggleInteractor,
    private val quickActionsInteractor: QuickActionsInteractor,
    private val calendarPopupViewModelFactory: CalendarPopupViewModel.Factory,
    @DisplayAware private val homeStatusBarVisibilityInteractor: HomeStatusBarVisibilityInteractor,
    private val deviceProvisioningInteractor: DeviceProvisioningInteractor,
) : HydratedActivatable(enableEnqueuedActivations = true) {

    /**
     * True if the DesktopStatusBar should be visible.
     *
     * The status bar is hidden on secondary displays when on the lock screen. Otherwise, it is
     * visible as long as the bouncer overlay is not showing.
     */
    val isVisible: Boolean by derivedStateOf {
        if (
            displayId != DEFAULT_DISPLAY && sceneInteractor.currentSceneAsState == Scenes.Lockscreen
        ) {
            return@derivedStateOf false
        }

        Overlays.Bouncer !in sceneInteractor.currentOverlaysAsState
    }

    // TODO(b/514840286): Create Snapshot State for
    // homeStatusBarVisibilityInteractor.isShadeWindowOnThisDisplay
    private val isShadeWindowOnThisDisplay: Boolean by
        homeStatusBarVisibilityInteractor.isShadeWindowOnThisDisplay.hydratedStateOf(
            initialValue = false
        )

    /** Whether the date time chip should be highlighted. */
    val isDateTimeChipHighlighted: Boolean by derivedStateOf {
        quickActionsInteractor.activePanel?.chipId == QuickActionChipId.Calendar &&
            isShadeWindowOnThisDisplay
    }

    /** True if the user can click on the calendar chip. */
    val isCalendarChipClickable: Boolean by
        deviceProvisioningInteractor.isDeviceProvisioned.hydratedStateOf(initialValue = false)

    /** Notifies that the date time chip was clicked. */
    fun onDateTimeChipClicked(anchorBounds: RectF) {
        val panel =
            QuickActionPanelModel(
                chipId = QuickActionChipId.Calendar,
                anchorBounds = anchorBounds,
                panelContentViewModelFactory = calendarPopupViewModelFactory,
            )
        val element = QuickActionsShadeElement(panel, sceneInteractor)
        displayAwareShadeElementToggleInteractor.toggleShadeElement(element, displayId)
    }

    /** Inject this to create the display-dependent view model */
    @AssistedFactory
    interface Factory {
        fun create(displayId: Int): LargeScreenStatusBarViewModel
    }
}
