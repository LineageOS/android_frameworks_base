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

package com.android.systemui.qs.panels.ui.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.vector.ImageVector
import com.android.systemui.common.ui.icons.Dashboard2
import com.android.systemui.common.ui.icons.Dashboard2Edit
import com.android.systemui.res.R

/** Represents a tab from Quick Settings edit mode. */
@Stable
sealed interface EditModeTab {
    /** Icon to use next to the title in the tabs group. */
    val titleIcon: ImageVector

    /** Title to display in the tabs group. */
    @get:StringRes val titleResId: Int

    /** Text to display on top of the edit page. */
    @get:StringRes val headerResId: Int

    /** Whether the top bar remove action is allowed on this tab. */
    val isRemovalAllowed: Boolean

    /** Whether the top bar undo action is allowed on this tab. */
    val isUndoAllowed: Boolean

    /** A tab where tiles can be removed/added/resized. */
    data object EditingTab : EditModeTab {
        override val titleIcon: ImageVector = Dashboard2Edit
        override val titleResId: Int = R.string.qs_edit_edit_tab
        override val headerResId: Int = R.string.select_to_rearrange_tiles
        override val isRemovalAllowed: Boolean = true
        override val isUndoAllowed: Boolean = true
    }

    /** A tab where the QS shade components can be reordered. */
    data object LayoutTab : EditModeTab {
        override val titleIcon: ImageVector = Dashboard2
        override val titleResId: Int = R.string.qs_edit_layout_tab
        override val headerResId: Int = R.string.drag_to_reorder
        override val isRemovalAllowed: Boolean = false
        override val isUndoAllowed: Boolean = false
    }
}
