/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.shared.model

import android.content.Context
import android.graphics.RectF
import androidx.compose.ui.unit.Dp
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.quickactions.ui.compose.ChipColors
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionPopupViewModel
import com.android.systemui.util.time.SystemClock

/**
 * Ids used to track different types of popup chips. Will be used to ensure only one chip is
 * displaying its popup at a time.
 */
sealed class QuickActionChipId(val value: String) {
    data object MediaControl : QuickActionChipId("MediaControl")

    data object AvControlsIndicator : QuickActionChipId("AvControlsIndicator")

    data object ShareScreenPrivacyIndicator : QuickActionChipId("ShareScreenPrivacyIndicator")

    data object AssistantIcon : QuickActionChipId("AssistantIcon")

    data object ImeIndicator : QuickActionChipId("ImeIndicator")

    data object ScreenRecording : QuickActionChipId("ScreenRecording")

    data object ContextualCursor : QuickActionChipId("ContextualCursor")

    data object Calendar : QuickActionChipId("Calendar")
}

/**
 * Model for an optionally clickable icon that is displayed on the chip.
 *
 * @param isHighlighted shows a highlighted background around this icon
 */
data class ChipIcon(
    val icon: Icon,
    val onClick: (() -> Unit)? = null,
    val isHighlighted: Boolean = false,
)

/** Content displayed in the LaunchChip. */
sealed class LaunchChipContent {
    data class TextAsIcon(val text: String) : LaunchChipContent()

    data class IconOnly(val icon: Icon) : LaunchChipContent()
}

/** Content displayed to the right of the PopupChip icons. */
sealed class PopupChipContent {
    data class Text(val text: String, val useTabularDigits: Boolean = false) : PopupChipContent()

    data class IconOnly(val icon: Icon) : PopupChipContent()

    data class Timer(val chronometer: Chronometer, val timeSource: SystemClock) : PopupChipContent()
}

/** Model for individual status bar quick action chips. */
sealed class QuickActionChipModel {
    abstract val logName: String
    abstract val chipId: QuickActionChipId

    data class Hidden(override val chipId: QuickActionChipId, val shouldAnimate: Boolean = true) :
        QuickActionChipModel() {
        override val logName = "Hidden(id=$chipId, anim=$shouldAnimate)"
    }

    data class LaunchChip(
        override val chipId: QuickActionChipId,
        val chipContent: LaunchChipContent,
        val onClick: (Context?) -> Unit = {},
        val isSelected: Boolean = false,
        val contentDescription: ContentDescription? = null,
    ) : QuickActionChipModel() {
        override val logName = "Launch(id=$chipId, selected=$isSelected)"
    }

    data class PopupChip(
        override val chipId: QuickActionChipId,
        val chipResId: String = chipId.value,
        /** Icons shown on the chip when no specific hover behavior. */
        val icons: List<ChipIcon>,
        val chipContent: PopupChipContent? = null,
        /** Determines the colors used for the chip. Defaults to system themed colors. */
        val colors: ChipColors = ChipColors.SystemTheme,
        val isPopupShown: Boolean = false,
        val togglePopup: (RectF) -> Unit = { _ -> },
        val contentDescription: ContentDescription? = null,
        val popupViewModelFactory: QuickActionPopupViewModel.Factory? = null,
        val hoverIcons: List<ChipIcon>? = null,
        val style: QuickActionChipStyle = QuickActionChipStyle.Default,
        val startPadding: Dp? = null,
        val endPadding: Dp? = null,
    ) : QuickActionChipModel() {
        override val logName = "Shown(id=$chipId, toggled=$isPopupShown)"
    }
}

enum class QuickActionChipStyle {
    Default,
    DynamicHover,
}
