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
import android.content.Intent
import android.os.UserHandle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.android.systemui.animation.Expandable
import com.android.systemui.inputmethod.data.repository.InputMethodRepository
import com.android.systemui.qs.pipeline.domain.interactor.PanelInteractor
import com.android.systemui.qs.tiles.base.domain.actions.QSTileIntentUserInputHandler
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileUserActionInteractor
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.ime.domain.model.ImeTileModel
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject

class ImeTileUserActionInteractor
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val inputMethodRepository: InputMethodRepository,
    private val panelInteractor: PanelInteractor,
    private val qsTileIntentUserActionHandler: QSTileIntentUserInputHandler,
) : QSTileUserActionInteractor<ImeTileModel> {
    override suspend fun handleInput(input: QSTileInput<ImeTileModel>) {
        when (val action = input.action) {
            // TODO(b/501278779): Investigate & potentially improve user-profile handlings to
            // address potential issues when there's work vs personal profiles.
            is QSTileUserAction.Click -> handleClick(action.expandable, input.user)
            is QSTileUserAction.LongClick -> handleLongClick(action.expandable)
            is QSTileUserAction.ToggleClick -> {}
        }
    }

    suspend fun handleClick(expandable: Expandable?, user: UserHandle) {
        val shouldOpenSettingsInstead =
            context.resources.getBoolean(R.bool.config_openSettingsOnImeQuickSettingsTileActivation)

        if (shouldOpenSettingsInstead) {
            // Try to open the language settings page for the currently selected IME. Otherwise,
            // fall back to the overall IME settings page.
            val intent =
                inputMethodRepository.getCurrentImeLanguageSettingsIntent(user)
                    ?: OVERALL_IME_SETTINGS_INTENT
            qsTileIntentUserActionHandler.handle(expandable, intent)
            return
        }

        // TODO: b/498806159 - Embed InputMethodPicker's composables as ImeTile's detail view in
        // QuickSettings, instead of showing it as a separate SystemUI Dialog.
        inputMethodRepository.showInputMethodPicker(
            /* showAuxiliarySubtypes= */ true,
            InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS,
            context.displayId,
        )
        panelInteractor.collapsePanels()
    }

    private suspend fun handleLongClick(expandable: Expandable?) {
        // TODO(b/501281399): Try to open the language settings page for the currently selected IME
        // (before fallback to the overall IME settings page here), once potential user-profile
        // issues have been investigated and addressed (b/501278779).
        qsTileIntentUserActionHandler.handle(expandable, OVERALL_IME_SETTINGS_INTENT)
    }

    companion object {
        val OVERALL_IME_SETTINGS_INTENT = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
    }
}
