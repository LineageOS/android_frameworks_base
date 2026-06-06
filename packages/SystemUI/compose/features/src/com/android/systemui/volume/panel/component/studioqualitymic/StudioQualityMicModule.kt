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

package com.android.systemui.volume.panel.component.studioqualitymic

import com.android.systemui.volume.panel.component.button.ui.composable.ToggleButtonComponent
import com.android.systemui.volume.panel.component.shared.model.VolumePanelComponents
import com.android.systemui.volume.panel.component.studioqualitymic.domain.StudioQualityMicAvailabilityCriteria
import com.android.systemui.volume.panel.component.studioqualitymic.ui.viewmodel.StudioQualityMicViewModel
import com.android.systemui.volume.panel.domain.ComponentAvailabilityCriteria
import com.android.systemui.volume.panel.shared.model.VolumePanelUiComponent
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey

/** Dagger module, that provides Studio Quality Mic Volume Panel UI functionality. */
@Module
interface StudioQualityMicModule {

    @Binds
    @IntoMap
    @StringKey(VolumePanelComponents.STUDIO_QUALITY_MIC)
    fun bindComponentAvailabilityCriteria(
        criteria: StudioQualityMicAvailabilityCriteria
    ): ComponentAvailabilityCriteria

    companion object {
        @Provides
        @IntoMap
        @StringKey(VolumePanelComponents.STUDIO_QUALITY_MIC)
        fun provideVolumePanelUiComponent(
            viewModel: StudioQualityMicViewModel
        ): VolumePanelUiComponent =
            ToggleButtonComponent(
                viewModel.buttonViewModel,
                viewModel::setIsStudioQualityMicEnabled,
            )
    }
}
