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
@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.android.systemui.accessibility.accessibilitymenu.menu.ui.viewmodel

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.UserManager
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.accessibility.accessibilitymenu.R
import com.android.systemui.accessibility.accessibilitymenu.menu.data.model.A11yMenuShortcut.ShortcutId
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.interactor.SystemActions
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository.MenuSettingsRepository
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository.ShortcutRepositoryImpl
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.A11yMenuSettingsActivity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Unit tests for [A11yMenuViewModel]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class A11yMenuViewModelTest {
    @get:Rule val setFlagsRule = SetFlagsRule()

    private lateinit var fakeSystemActions: FakeSystemActions
    private lateinit var fakeSettingsRepository: FakeMenuSettingsRepository
    private lateinit var testScope: TestScope
    private lateinit var viewModel: A11yMenuViewModel
    private var fakeUptimeMillis = 0L

    @Before
    fun setUp() {
        fakeSystemActions = FakeSystemActions()
        fakeSettingsRepository = FakeMenuSettingsRepository()
        val testDispatcher = UnconfinedTestDispatcher()
        testScope = TestScope(testDispatcher)
        fakeUptimeMillis = 0L

        viewModel =
            A11yMenuViewModel(
                systemActions = fakeSystemActions,
                settingsRepository = fakeSettingsRepository,
                shortcutRepository = ShortcutRepositoryImpl(),
                scope = testScope,
                backgroundScope = testScope,
                backgroundDispatcher = testDispatcher,
                uptimeMillisProvider = { fakeUptimeMillis },
            )
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun toggleMenu_whenHidden_showsMenuAndDismissesNotificationShade() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isVisible).isTrue()
        assertThat(viewModel.uiState.value.shortcuts).isNotEmpty()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    }

    @Test
    fun hideMenu_whenVisible_hidesMenu() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.HideMenu)

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(viewModel.uiState.value.shortcuts).isEmpty()
    }

    @Test
    fun shortcutClicked_power_hidesMenuAndPerformsAction() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_POWER_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
    }

    @Test
    fun shortcutClicked_recent_hidesMenuAndPerformsAction() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_RECENT_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_RECENTS)
    }

    @Test
    fun shortcutClicked_quickSetting_hidesMenuAndPerformsAction() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_QUICKSETTING_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
    }

    @Test
    fun shortcutClicked_notification_hidesMenuAndPerformsAction() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_NOTIFICATION_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
    }

    @Test
    fun shortcutClicked_brightnessUp_showsSnackbarAndDoesNotHideMenu() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_BRIGHTNESS_UP_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isTrue()
        val snackbarText = viewModel.uiState.value.snackbarText as? TextResource.Resource
        assertThat(snackbarText).isNotNull()
        assertThat(snackbarText?.resId).isEqualTo(R.string.brightness_percentage_label)
        assertThat(snackbarText?.args).isNotEmpty()
    }

    @Test
    fun shortcutClicked_brightnessDown_showsSnackbarAndDoesNotHideMenu() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_BRIGHTNESS_DOWN_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isTrue()
        val snackbarText = viewModel.uiState.value.snackbarText as? TextResource.Resource
        assertThat(snackbarText).isNotNull()
        assertThat(snackbarText?.resId).isEqualTo(R.string.brightness_percentage_label)
        assertThat(snackbarText?.args).isNotEmpty()
    }

    @Test
    fun shortcutClicked_volumeUp_showsSnackbarAndDoesNotHideMenu() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_VOLUME_UP_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isTrue()
        val snackbarText = viewModel.uiState.value.snackbarText as? TextResource.Resource
        assertThat(snackbarText).isNotNull()
        assertThat(snackbarText?.resId).isEqualTo(R.string.music_volume_percentage_label)
        assertThat(snackbarText?.args).isNotEmpty()
    }

    @Test
    fun shortcutClicked_volumeDown_showsSnackbarAndDoesNotHideMenu() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_VOLUME_DOWN_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isTrue()
        val snackbarText = viewModel.uiState.value.snackbarText as? TextResource.Resource
        assertThat(snackbarText).isNotNull()
        assertThat(snackbarText?.resId).isEqualTo(R.string.music_volume_percentage_label)
        assertThat(snackbarText?.args).isNotEmpty()
    }

    @Test
    fun shortcutClicked_assistant_hidesMenuAndStartsActivity() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_ASSISTANT_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastStartedIntent?.action)
            .isEqualTo(Intent.ACTION_VOICE_COMMAND)
        assertThat(fakeSystemActions.lastStartedIntent?.flags)
            .isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    @Test
    fun shortcutClicked_a11ySetting_hidesMenuAndStartsActivity() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_A11YSETTING_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastStartedIntent?.action)
            .isEqualTo(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
        assertThat(fakeSystemActions.lastStartedIntent?.flags)
            .isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    @Test
    fun shortcutClicked_lockScreen_hidesMenuAndPerformsActionAfterDelay() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)
        // Reset after ToggleMenu because opening the menu triggers
        // GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
        fakeSystemActions.lastGlobalAction = -1

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_LOCKSCREEN_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastGlobalAction).isEqualTo(-1)
        testScope.advanceUntilIdle()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
    }

    @Test
    fun shortcutClicked_screenshot_hidesMenuAndPerformsActionAfterDelay() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)
        // Reset after ToggleMenu because opening the menu triggers
        // GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
        fakeSystemActions.lastGlobalAction = -1

        viewModel.handleEvent(A11yMenuUiEvent.ShortcutClicked(ShortcutId.ID_SCREENSHOT_VALUE))

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastGlobalAction).isEqualTo(-1)
        testScope.advanceUntilIdle()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
    }

    @Test
    fun nextPage_whenOnFirstPage_navigatesToNextPage() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.NextPage)

        assertThat(viewModel.uiState.value.currentPageIndex).isEqualTo(1)
    }

    @Test
    fun previousPage_whenOnSecondPage_navigatesToPreviousPage() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)
        viewModel.handleEvent(A11yMenuUiEvent.NextPage)

        viewModel.handleEvent(A11yMenuUiEvent.PreviousPage)

        assertThat(viewModel.uiState.value.currentPageIndex).isEqualTo(0)
    }

    @Test
    fun toggleMenu_whenKeyguardLocked_doesNotShowMenu() {
        fakeSystemActions.keyguardLocked = true

        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isVisible).isFalse()
    }

    @Test
    fun toggleMenu_whenShortcutIsRestricted_filtersRestrictedShortcuts() {
        fakeSystemActions.restrictedList.add(UserManager.DISALLOW_ADJUST_VOLUME)

        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        val shortcuts = viewModel.uiState.value.shortcuts
        val volumeShortcutIds =
            setOf(ShortcutId.ID_VOLUME_DOWN_VALUE, ShortcutId.ID_VOLUME_UP_VALUE)
        val hasVolumeShortcuts = shortcuts.any { it.shortcutId in volumeShortcutIds }
        assertThat(hasVolumeShortcuts).isFalse()
    }

    @Test
    fun settingsClicked_whenMenuVisible_hidesMenuAndStartsActivity() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.SettingsClicked)

        assertThat(viewModel.uiState.value.isVisible).isFalse()
        assertThat(fakeSystemActions.lastStartedIntent).isNotNull()
        assertThat(fakeSystemActions.lastStartedIntent?.component?.className)
            .isEqualTo(A11yMenuSettingsActivity::class.java.name)
        assertThat(fakeSystemActions.lastStartedIntent?.flags)
            .isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    @Test
    fun touchOutside_whenMenuVisible_hidesMenu() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.TouchOutside)

        assertThat(viewModel.uiState.value.isVisible).isFalse()
    }

    @Test
    fun toggleMenu_withinDebounceTimeoutAfterTouchOutside_doesNotShowMenu() {
        fakeUptimeMillis = 1000L
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)
        viewModel.handleEvent(A11yMenuUiEvent.TouchOutside)
        fakeUptimeMillis = 1100L // 100ms later (<= BUTTON_CLICK_TIMEOUT 200ms)

        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isVisible).isFalse()
    }

    @Test
    fun toggleMenu_afterDebounceTimeoutAfterTouchOutside_showsMenu() {
        fakeUptimeMillis = 1000L
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)
        viewModel.handleEvent(A11yMenuUiEvent.TouchOutside)
        fakeUptimeMillis = 1250L // 250ms later (> BUTTON_CLICK_TIMEOUT 200ms)

        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isVisible).isTrue()
    }

    @Test
    fun toggleMenu_whenLastTimeTouchedOutsideIsZero_showsMenu() {
        fakeUptimeMillis = 100L

        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isVisible).isTrue()
    }

    @Test
    fun snackbarDismissed_whenShowing_clearsSnackbarText() {
        viewModel.setSnackbarTextForTest("Test Message")

        viewModel.handleEvent(A11yMenuUiEvent.SnackbarDismissed)

        assertThat(viewModel.uiState.value.snackbarText).isNull()
    }

    @Test
    fun pageChanged_withNegativeIndex_coercesToFirstPage() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        // Negative test
        viewModel.handleEvent(A11yMenuUiEvent.PageChanged(-5))

        assertThat(viewModel.uiState.value.currentPageIndex).isEqualTo(0)
    }

    @Test
    fun pageChanged_withOutOfBoundsIndex_coercesToMaxPage() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        // Out of bound test (12 items, 9 per page -> 2 pages -> max index 1)
        viewModel.handleEvent(A11yMenuUiEvent.PageChanged(999))

        assertThat(viewModel.uiState.value.currentPageIndex).isEqualTo(1)
    }

    @Test
    fun nextPage_whenLargeButtonsEnabled_limitsPaginationCorrectly() {
        // Enact large buttons mode
        fakeSettingsRepository.isLargeButtonsEnabled.value = true
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        // 12 shortcuts, 4 per page with large buttons -> 3 pages (indices 0, 1, 2)
        viewModel.handleEvent(A11yMenuUiEvent.NextPage)
        viewModel.handleEvent(A11yMenuUiEvent.NextPage)
        viewModel.handleEvent(A11yMenuUiEvent.NextPage)

        // Should not exceed 2
        assertThat(viewModel.uiState.value.currentPageIndex).isEqualTo(2)
    }

    @Test
    fun toggleMenu_whenMultipleRestrictionsActive_filtersCombinedShortcuts() {
        fakeSystemActions.restrictedList.add(UserManager.DISALLOW_CONFIG_BRIGHTNESS)
        fakeSystemActions.restrictedList.add(UserManager.DISALLOW_ADJUST_VOLUME)

        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        val shortcuts = viewModel.uiState.value.shortcuts
        val volumeShortcutIds =
            setOf(ShortcutId.ID_VOLUME_DOWN_VALUE, ShortcutId.ID_VOLUME_UP_VALUE)
        val brightnessShortcutIds =
            setOf(ShortcutId.ID_BRIGHTNESS_DOWN_VALUE, ShortcutId.ID_BRIGHTNESS_UP_VALUE)
        val hasVolumeShortcuts = shortcuts.any { it.shortcutId in volumeShortcutIds }
        val hasBrightnessShortcuts = shortcuts.any { it.shortcutId in brightnessShortcutIds }
        assertThat(hasVolumeShortcuts).isFalse()
        assertThat(hasBrightnessShortcuts).isFalse()
    }

    @Test
    fun toggleMenu_isLargeButtonsDisabledByDefault() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isLargeButtonsEnabled).isFalse()
    }

    @Test
    fun dynamicSettings_changingLargeButtonsSetting_updatesUiState() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        fakeSettingsRepository.isLargeButtonsEnabled.value = true

        assertThat(viewModel.uiState.value.isLargeButtonsEnabled).isTrue()
    }

    @Test
    fun dynamicSettings_changingLargeButtonsSetting_updatesPaginationRule() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)
        fakeSettingsRepository.isLargeButtonsEnabled.value = true

        viewModel.handleEvent(A11yMenuUiEvent.PageChanged(999))

        assertThat(viewModel.uiState.value.currentPageIndex).isEqualTo(2)
    }

    private class FakeSystemActions : SystemActions {
        var lastGlobalAction = -1
        var brightness = 50
        var volume = 50
        var lastStartedIntent: Intent? = null
        val restrictedList = mutableListOf<String>()
        var keyguardLocked = false

        override fun performGlobalAction(action: Int): Boolean {
            lastGlobalAction = action
            return true
        }

        override fun adjustBrightness(increment: Int, displayId: Int): Int? {
            val step = if (increment > 0) 10 else -10
            brightness = (brightness + step).coerceIn(0, 100)
            return brightness
        }

        override fun adjustVolume(direction: Int, streamType: Int): Int? {
            volume = (volume + if (direction > 0) 10 else -10).coerceIn(0, 100)
            return volume
        }

        override fun startActivity(intent: Intent, flags: Int): Boolean {
            lastStartedIntent = Intent(intent).apply { addFlags(flags) }
            return true
        }

        override fun sendBroadcast(intent: Intent) {}

        override val isKeyguardLocked: Boolean
            get() = keyguardLocked

        override fun isUserRestrictionActive(restriction: String): Boolean =
            restrictedList.contains(restriction)

        override val userId: Int = 0
    }

    private class FakeMenuSettingsRepository : MenuSettingsRepository {
        override val isLargeButtonsEnabled = MutableStateFlow(false)
    }
}
