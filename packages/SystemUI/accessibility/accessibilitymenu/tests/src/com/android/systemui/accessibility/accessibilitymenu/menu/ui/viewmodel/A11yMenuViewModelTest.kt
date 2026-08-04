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
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.interactor.SystemActions
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.A11yMenuSettingsActivity
import com.google.common.truth.Truth.assertThat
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
    private lateinit var viewModel: A11yMenuViewModel
    private var fakeUptimeMillis = 0L

    @Before
    fun setUp() {
        fakeSystemActions = FakeSystemActions()
        fakeUptimeMillis = 0L
        viewModel =
            A11yMenuViewModel(
                systemActions = fakeSystemActions,
                uptimeMillisProvider = { fakeUptimeMillis },
            )
    }

    @Test
    fun toggleMenu_whenHidden_showsMenuAndDismissesNotificationShade() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isVisible).isTrue()
        assertThat(fakeSystemActions.lastGlobalAction)
            .isEqualTo(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    }

    @Test
    fun hideMenu_whenVisible_hidesMenu() {
        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        viewModel.handleEvent(A11yMenuUiEvent.HideMenu)

        assertThat(viewModel.uiState.value.isVisible).isFalse()
    }

    @Test
    fun toggleMenu_whenKeyguardLocked_doesNotShowMenu() {
        fakeSystemActions.keyguardLocked = true

        viewModel.handleEvent(A11yMenuUiEvent.ToggleMenu)

        assertThat(viewModel.uiState.value.isVisible).isFalse()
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
            lastStartedIntent = intent
            return true
        }

        override fun sendBroadcast(intent: Intent) {}

        override val isKeyguardLocked: Boolean
            get() = keyguardLocked

        override fun isUserRestrictionActive(restriction: String): Boolean =
            restrictedList.contains(restriction)

        override val userId: Int = 0
    }
}
