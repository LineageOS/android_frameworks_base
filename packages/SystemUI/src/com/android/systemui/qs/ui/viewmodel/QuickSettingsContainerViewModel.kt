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

package com.android.systemui.qs.ui.viewmodel

import android.view.Display
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.display.data.repository.DisplayTypeRepository
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.media.controls.domain.pipeline.interactor.MediaCarouselInteractor
import com.android.systemui.media.controls.ui.controller.MediaHierarchyManager.Companion.LOCATION_QS
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaCarouselVisibility
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.notifications.ui.viewmodel.NotificationScrimViewModel
import com.android.systemui.qs.panels.data.repository.QSBrightnessSliderSettingsRepository
import com.android.systemui.qs.panels.shared.model.BrightnessSliderPosition
import com.android.systemui.qs.panels.shared.model.BrightnessSliderVisibility
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.EditModeViewModel
import com.android.systemui.qs.panels.ui.viewmodel.MediaInRowInLandscapeViewModel
import com.android.systemui.qs.panels.ui.viewmodel.QsShadeComponentsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileGridViewModel
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class QuickSettingsContainerViewModel
@AssistedInject
constructor(
    brightnessSliderViewModelFactory: BrightnessSliderViewModel.Factory,
    shadeHeaderViewModelFactory: ShadeHeaderViewModel.Factory,
    tileGridViewModelFactory: TileGridViewModel.Factory,
    @Assisted private val supportsBrightnessMirroring: Boolean,
    val editModeViewModel: EditModeViewModel,
    val detailsViewModel: DetailsViewModel,
    private val mediaCarouselInteractor: MediaCarouselInteractor,
    val mediaViewModelFactory: MediaViewModel.Factory,
    mediaInRowInLandscapeViewModelFactory: MediaInRowInLandscapeViewModel.Factory,
    @ShadeDisplayAware shadeDisplayTypeRepository: DisplayTypeRepository,
    val shadeComponentsViewModelFactory: QsShadeComponentsViewModel.Factory,
    val scrimViewModel: NotificationScrimViewModel,
    private val desktopInteractor: DesktopInteractor,
    brightnessSliderSettingsRepository: QSBrightnessSliderSettingsRepository,
) : HydratedActivatable() {

    private val isBrightnessSliderSupportedOnDisplay by
        shadeDisplayTypeRepository.displayType
            // The shade could be on an external display: in that case the slider shouldn't be
            // visible.
            .map { it == Display.TYPE_INTERNAL }
            .hydratedStateOf(
                initialValue = shadeDisplayTypeRepository.displayType.value == Display.TYPE_INTERNAL
            )

    private val isBrightnessSliderEnabled by
        brightnessSliderSettingsRepository.visibility
            .map { it != BrightnessSliderVisibility.HIDDEN }
            .hydratedStateOf(initialValue = true)

    val isBrightnessSliderVisible: Boolean
        get() = isBrightnessSliderSupportedOnDisplay && isBrightnessSliderEnabled

    val isBrightnessSliderAtBottom by
        brightnessSliderSettingsRepository.position
            .map { it == BrightnessSliderPosition.BOTTOM }
            .hydratedStateOf(initialValue = false)

    val isEditing: Boolean
        get() = editModeViewModel.isEditing

    val brightnessSliderViewModel =
        brightnessSliderViewModelFactory.create(supportsBrightnessMirroring)

    val shadeHeaderViewModel = shadeHeaderViewModelFactory.create()

    val tileGridViewModel = tileGridViewModelFactory.create()

    private val isMediaVisible by mediaCarouselInteractor.hasAnyMedia.hydratedStateOf()
    private val desktopStatusBar by desktopInteractor.useDesktopStatusBar.hydratedStateOf()

    // Gated by useDesktopStatusBar: on desktop builds, we remove the media UMO from Quick Settings.
    // By placing !desktopStatusBar first, we short-circuit the evaluation on desktop builds,
    // preventing Compose from registering a read dependency on isMediaVisible when media is hidden.
    val showMedia: Boolean
        get() = !desktopStatusBar && isMediaVisible

    val showMediaInRow: Boolean
        get() = showMedia && qsMediaInRowViewModel.shouldMediaShowInRow

    fun onMediaSwipeToDismiss() = mediaCarouselInteractor.onSwipeToDismiss()

    private val qsMediaInRowViewModel =
        mediaInRowInLandscapeViewModelFactory.create(LOCATION_QS, mediaUiBehavior)

    override suspend fun onActivated() {
        coroutineScope {
            launch { brightnessSliderViewModel.activate() }
            launch { shadeHeaderViewModel.activate() }
            launch { tileGridViewModel.activate() }
            launch { qsMediaInRowViewModel.activate() }
        }
    }

    companion object {

        /** Behavior of the media carousel in quick settings */
        val mediaUiBehavior =
            MediaUiBehavior(
                isCarouselDismissible = false,
                carouselVisibility = MediaCarouselVisibility.WhenNotEmpty,
            )
    }

    @AssistedFactory
    interface Factory {
        fun create(supportsBrightnessMirroring: Boolean): QuickSettingsContainerViewModel
    }
}
