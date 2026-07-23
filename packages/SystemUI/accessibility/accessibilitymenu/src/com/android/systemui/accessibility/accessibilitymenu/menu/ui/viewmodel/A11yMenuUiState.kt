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

package com.android.systemui.accessibility.accessibilitymenu.menu.ui.viewmodel

import androidx.annotation.StringRes
import com.android.systemui.accessibility.accessibilitymenu.menu.data.model.A11yMenuShortcut

sealed interface TextResource {
    data class Resource(@StringRes val resId: Int, val args: List<Any> = emptyList()) : TextResource

    data class SimpleText(val text: String) : TextResource
}

/** Represents the UI state of the Accessibility Menu. */
data class A11yMenuUiState(
    val isVisible: Boolean = false,
    val shortcuts: List<A11yMenuShortcut> = emptyList(),
    val currentPageIndex: Int = 0,
    val snackbarText: TextResource? = null,
    val isLargeButtonsEnabled: Boolean = false,
)

/** Represents user interactions or system events that affect the UI. */
sealed interface A11yMenuUiEvent {
    // Menu Visibility & Actions
    data object HideMenu : A11yMenuUiEvent

    data object SettingsClicked : A11yMenuUiEvent

    data class ShortcutClicked(val shortcutId: A11yMenuShortcut.ShortcutId) : A11yMenuUiEvent

    data object SnackbarDismissed : A11yMenuUiEvent

    data object ToggleMenu : A11yMenuUiEvent

    data object TouchOutside : A11yMenuUiEvent

    // Pagination Events
    data class PageChanged(val pageIndex: Int) : A11yMenuUiEvent

    data object NextPage : A11yMenuUiEvent

    data object PreviousPage : A11yMenuUiEvent
}
