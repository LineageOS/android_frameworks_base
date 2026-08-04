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

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import com.android.systemui.accessibility.accessibilitymenu.AccessibilityMenuService
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.interactor.SystemActions
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.A11yMenuSettingsActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/** State holder that manages the UI state and basic visibility logic of the Accessibility Menu. */
class A11yMenuViewModel(
    private val systemActions: SystemActions,
    private val uptimeMillisProvider: () -> Long = { SystemClock.uptimeMillis() },
) {
    private val _uiState = MutableStateFlow(A11yMenuUiState())
    val uiState: StateFlow<A11yMenuUiState> = _uiState.asStateFlow()

    @Volatile private var lastTimeTouchedOutside = 0L

    fun handleEvent(event: A11yMenuUiEvent) {
        when (event) {
            is A11yMenuUiEvent.ToggleMenu -> toggleVisibility()
            is A11yMenuUiEvent.HideMenu -> hideMenu()
            is A11yMenuUiEvent.TouchOutside -> onTouchOutside()
            is A11yMenuUiEvent.SettingsClicked -> {
                hideMenu()
                val intent =
                    Intent().apply {
                        setClassName(
                            AccessibilityMenuService.PACKAGE_NAME,
                            A11yMenuSettingsActivity::class.java.name,
                        )
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                systemActions.startActivity(
                    intent,
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
                )
            }
            is A11yMenuUiEvent.SnackbarDismissed -> _uiState.update { it.copy(snackbarText = null) }
        }
    }

    /** Handles touch outside events. */
    private fun onTouchOutside() {
        if (hideMenu()) {
            lastTimeTouchedOutside = uptimeMillisProvider()
        }
    }

    private fun toggleVisibility() {
        if (systemActions.isKeyguardLocked) {
            return
        }

        if (
            lastTimeTouchedOutside != 0L &&
                uptimeMillisProvider() - lastTimeTouchedOutside <= BUTTON_CLICK_TIMEOUT
        ) {
            return
        }

        val prevState = _uiState.getAndUpdate { it.copy(isVisible = !it.isVisible) }
        if (!prevState.isVisible) {
            systemActions.performGlobalAction(
                AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
            )
        }
    }

    private fun hideMenu(): Boolean {
        val prevState = _uiState.getAndUpdate {
            if (it.isVisible) it.copy(isVisible = false) else it
        }
        return prevState.isVisible
    }

    companion object {
        private const val BUTTON_CLICK_TIMEOUT: Long = 200
    }

    @VisibleForTesting
    fun setSnackbarTextForTest(text: String?) {
        _uiState.update { it.copy(snackbarText = text) }
    }
}
