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
import android.os.UserManager
import androidx.annotation.VisibleForTesting
import com.android.systemui.accessibility.accessibilitymenu.AccessibilityMenuService
import com.android.systemui.accessibility.accessibilitymenu.menu.data.model.A11yMenuShortcut.ShortcutId
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.interactor.SystemActions
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository.MenuSettingsRepository
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository.ShortcutRepository
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.A11yMenuSettingsActivity
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State holder that manages the UI state and business logic of the Accessibility Menu. */
@OptIn(ExperimentalCoroutinesApi::class)
class A11yMenuViewModel(
    private val systemActions: SystemActions,
    private val settingsRepository: MenuSettingsRepository,
    private val shortcutRepository: ShortcutRepository,
    private val scope: CoroutineScope,
    private val backgroundDispatcher: CoroutineDispatcher,
    private val uptimeMillisProvider: () -> Long = { SystemClock.uptimeMillis() },
) {
    private val _uiState = MutableStateFlow(A11yMenuUiState(isLargeButtonsEnabled = false))
    val uiState: StateFlow<A11yMenuUiState> = _uiState.asStateFlow()

    @Volatile private var lastTimeTouchedOutside = 0L
    private var toggleJob: Job? = null

    init {
        scope.launch {
            combine(settingsRepository.isLargeButtonsEnabled, shortcutRepository.getShortcuts()) {
                    isLarge,
                    shortcuts ->
                    isLarge to shortcuts
                }
                .collect { (isLarge, shortcuts) ->
                    val filteredShortcuts =
                        withContext(backgroundDispatcher) {
                            shortcuts.filter { !isShortcutRestricted(it.shortcutId) }
                        }
                    _uiState.update { state ->
                        if (!state.isVisible) {
                            state.copy(isLargeButtonsEnabled = isLarge)
                        } else {
                            val safeIndex =
                                coercePageIndex(
                                    state.currentPageIndex,
                                    filteredShortcuts.size,
                                    isLarge,
                                )
                            state.copy(
                                isLargeButtonsEnabled = isLarge,
                                shortcuts = filteredShortcuts,
                                currentPageIndex = safeIndex,
                            )
                        }
                    }
                }
        }
    }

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
            is A11yMenuUiEvent.PageChanged -> {
                _uiState.update { s ->
                    val safeIndex =
                        coercePageIndex(event.pageIndex, s.shortcuts.size, s.isLargeButtonsEnabled)
                    s.copy(currentPageIndex = safeIndex)
                }
            }
            is A11yMenuUiEvent.PreviousPage -> navigatePage(-1)
            is A11yMenuUiEvent.NextPage -> navigatePage(1)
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

        if (_uiState.value.isVisible) {
            hideMenu()
        } else {
            if (toggleJob?.isActive == true) return
            toggleJob = scope.launch {
                val filteredShortcuts =
                    withContext(backgroundDispatcher) {
                        val allShortcuts = shortcutRepository.getShortcuts().first()
                        allShortcuts.filter { !isShortcutRestricted(it.shortcutId) }
                    }

                _uiState.update { state ->
                    state.copy(
                        isVisible = true,
                        shortcuts = filteredShortcuts,
                        currentPageIndex = 0,
                    )
                }

                systemActions.performGlobalAction(
                    AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
                )
            }
        }
    }

    private fun hideMenu(): Boolean {
        toggleJob?.cancel()
        val prevState = _uiState.getAndUpdate {
            if (it.isVisible) {
                it.copy(isVisible = false, shortcuts = emptyList(), currentPageIndex = 0)
            } else {
                it
            }
        }
        return prevState.isVisible
    }

    private fun navigatePage(direction: Int) {
        _uiState.update { s ->
            val shortcuts = s.shortcuts
            if (shortcuts.isEmpty()) return@update s

            val nextPage =
                coercePageIndex(
                    s.currentPageIndex + direction,
                    shortcuts.size,
                    s.isLargeButtonsEnabled,
                )
            s.copy(currentPageIndex = nextPage)
        }
    }

    private fun coercePageIndex(
        targetIndex: Int,
        itemCount: Int,
        isLargeButtonsEnabled: Boolean,
    ): Int {
        val pageCount = getPageCount(itemCount, isLargeButtonsEnabled)
        return targetIndex.coerceIn(0, maxOf(0, pageCount - 1))
    }

    private fun getPageCount(itemCount: Int, isLargeButtonsEnabled: Boolean): Int {
        val itemPerPage = getGridItemCount(isLargeButtonsEnabled)
        return maxOf(1, ceil(itemCount.toDouble() / itemPerPage).toInt())
    }

    private fun getGridItemCount(isLargeButtonsEnabled: Boolean): Int {
        return if (isLargeButtonsEnabled) {
            LARGE_GRID_ITEM_COUNT
        } else {
            GRID_ITEM_COUNT
        }
    }

    private fun isShortcutRestricted(shortcutId: ShortcutId): Boolean =
        when (shortcutId) {
            ShortcutId.ID_BRIGHTNESS_DOWN_VALUE,
            ShortcutId.ID_BRIGHTNESS_UP_VALUE ->
                systemActions.isUserRestrictionActive(UserManager.DISALLOW_CONFIG_BRIGHTNESS)
            ShortcutId.ID_VOLUME_DOWN_VALUE,
            ShortcutId.ID_VOLUME_UP_VALUE ->
                systemActions.isUserRestrictionActive(UserManager.DISALLOW_ADJUST_VOLUME)
            else -> false
        }

    companion object {
        private const val BUTTON_CLICK_TIMEOUT: Long = 200

        /** Standard 3x3 grid layout for normal icons. */
        private const val GRID_ITEM_COUNT = 9
        /** 2x2 grid layout for large icons. */
        private const val LARGE_GRID_ITEM_COUNT = 4
    }

    @VisibleForTesting
    fun setSnackbarTextForTest(text: String?) {
        _uiState.update { it.copy(snackbarText = text) }
    }
}
