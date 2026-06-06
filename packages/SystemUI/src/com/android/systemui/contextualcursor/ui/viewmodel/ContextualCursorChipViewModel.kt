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

package com.android.systemui.contextualcursor.ui.viewmodel

import android.view.Display
import androidx.compose.runtime.getValue
import com.android.hardware.input.Flags.enableContextualCursorDesktopEntrypoints
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorInteractor
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorInteractor.EntryPointType
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorInteractor.StatusIconState
import com.android.systemui.statusbar.quickactions.popups.ui.viewmodel.StatusBarPopupChipViewModel
import com.android.systemui.statusbar.quickactions.shared.model.LaunchChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

/** View model for the contextual cursor chip in the status bar. */
class ContextualCursorChipViewModel
@AssistedInject
constructor(private val optionalContextualCursorInteractor: Optional<ContextualCursorInteractor>) :
    StatusBarPopupChipViewModel {

    override val chip: QuickActionChipModel
        get() =
            if (enableContextualCursorDesktopEntrypoints()) {
                optionalContextualCursorInteractor.getOrNull()?.statusIcon?.toChipModel()
            } else {
                null
            } ?: QuickActionChipModel.Hidden(QuickActionChipId.ContextualCursor)

    private fun StatusIconState.toChipModel() =
        QuickActionChipModel.LaunchChip(
            chipId = QuickActionChipId.ContextualCursor,
            chipContent = LaunchChipContent.IconOnly(icon),
            onClick = { context ->
                optionalContextualCursorInteractor.ifPresent {
                    it.onUserTrigger(
                        EntryPointType.STATUS_BAR_ICON,
                        context?.getDisplayId() ?: Display.DEFAULT_DISPLAY,
                    )
                }
            },
            isSelected = isSelected,
            contentDescription = contentDescription,
        )

    @AssistedFactory
    interface Factory {
        fun create(): ContextualCursorChipViewModel
    }
}
