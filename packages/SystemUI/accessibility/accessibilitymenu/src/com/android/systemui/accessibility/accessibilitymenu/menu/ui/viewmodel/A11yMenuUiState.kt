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

/** Represents the UI state of the Accessibility Menu. */
data class A11yMenuUiState(val isVisible: Boolean = false, val snackbarText: String? = null)

/** Represents user interactions or system events that affect the UI. */
sealed interface A11yMenuUiEvent {
    data object ToggleMenu : A11yMenuUiEvent

    data object HideMenu : A11yMenuUiEvent

    data object TouchOutside : A11yMenuUiEvent

    data object SettingsClicked : A11yMenuUiEvent

    data object SnackbarDismissed : A11yMenuUiEvent
}
