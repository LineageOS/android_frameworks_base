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

package com.android.systemui.qs.tiles.impl.ime.domain.interactor

import android.content.Context
import android.view.inputmethod.InputMethodManager
import com.android.systemui.inputmethod.data.repository.InputMethodRepository
import com.android.systemui.qs.pipeline.domain.interactor.PanelInteractor
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileUserActionInteractor
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.ime.domain.model.ImeTileModel
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject

class ImeTileUserActionInteractor
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val inputMethodRepository: InputMethodRepository,
    private val panelInteractor: PanelInteractor,
) : QSTileUserActionInteractor<ImeTileModel> {
    override suspend fun handleInput(input: QSTileInput<ImeTileModel>) {
        when (input.action) {
            is QSTileUserAction.Click -> handleClick()
            is QSTileUserAction.LongClick -> {
                // TODO(b/501281399): Implement long-click behaviours.
            }
            is QSTileUserAction.ToggleClick -> {}
        }
    }

    suspend fun handleClick() {
        // TODO: b/498806159 - Embed InputMethodPicker's composables as ImeTile's detail view in
        // QuickSettings, instead of showing it as a separate SystemUI Dialog.
        inputMethodRepository.showInputMethodPicker(
            /* showAuxiliarySubtypes= */ true,
            InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS,
            context.displayId,
        )
        panelInteractor.collapsePanels()
    }
}
