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

package com.android.systemui.qs.panels.ui.compose

import android.platform.test.annotations.EnableFlags
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.desktop.domain.interactor.disableDesktopStatusBar
import com.android.systemui.desktop.domain.interactor.enableUsingDesktopStatusBar
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.qs.panels.data.repository.qsPreferencesRepository
import com.android.systemui.qs.panels.ui.compose.toolbar.EditModeButton
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.EditModeButtonViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.editModeButtonViewModelFactory
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class EditModeButtonTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    @get:Rule
    val composeTestRule =
        createComposeRule(
            effectContext = kosmos.testScope.coroutineContext[TestCoroutineScheduler]!!
        )

    @Test
    @EnableFlags(Flags.FLAG_STATUS_BAR_FOR_DESKTOP)
    fun editModeButton_tooltipAppearsAndAutoDismissesAfter5Seconds() {
        // Stop auto-advancing to control time manually
        composeTestRule.mainClock.autoAdvance = false

        kosmos.enableUsingDesktopStatusBar()
        kosmos.fakeUserRepository.setIsCurrentUserHeadlessSystemUser(false)
        val underTest = kosmos.editModeButtonViewModelFactory.create(ignoreTestHarness = true).apply {
            activateIn(kosmos.testScope)
        }
        kosmos.qsPreferencesRepository.writeEditTooltipShown(false)

        composeTestRule.setContent {
            EditModeButton(viewModel = underTest)
        }
        composeTestRule.waitForIdle()

        val tooltipText = mContext.getString(R.string.qs_edit_mode_tooltip)

        // Initially, the tooltip is not shown
        composeTestRule.onNodeWithText(tooltipText).assertDoesNotExist()

        // Advance clock to trigger tooltip appearance (delay is 2000ms)
        composeTestRule.mainClock.advanceTimeBy(EditModeButtonViewModel.TOOLTIP_APPEARANCE_DELAY_MS)
        composeTestRule.waitForIdle()

        // Let enter animation finish
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        // Now the tooltip should be displayed
        composeTestRule.onNodeWithText(tooltipText).assertIsDisplayed()

        // Advance clock by 5 seconds (5000ms) to trigger auto-dismissal
        composeTestRule.mainClock.advanceTimeBy(EditModeButtonViewModel.TOOLTIP_DISMISS_DELAY_MS)
        composeTestRule.waitForIdle()

        // Let exit animation finish
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        // The tooltip should now be dismissed
        composeTestRule.onNodeWithText(tooltipText).assertDoesNotExist()

        // The View Model should also be updated to showTooltip = false
        assertThat(underTest.showTooltip).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_STATUS_BAR_FOR_DESKTOP)
    fun editModeButton_desktopStatusBarConfigDisabled_tooltipDoesNotAutoDismiss() {
        // Stop auto-advancing to control time manually
        composeTestRule.mainClock.autoAdvance = false

        kosmos.disableDesktopStatusBar()
        kosmos.fakeUserRepository.setIsCurrentUserHeadlessSystemUser(false)
        val underTest = kosmos.editModeButtonViewModelFactory.create(ignoreTestHarness = true).apply {
            activateIn(kosmos.testScope)
        }
        kosmos.qsPreferencesRepository.writeEditTooltipShown(false)

        composeTestRule.setContent {
            EditModeButton(viewModel = underTest)
        }
        composeTestRule.waitForIdle()

        val tooltipText = mContext.getString(R.string.qs_edit_mode_tooltip)

        // Advance clock to trigger tooltip appearance (delay is 2000ms)
        composeTestRule.mainClock.advanceTimeBy(EditModeButtonViewModel.TOOLTIP_APPEARANCE_DELAY_MS)
        composeTestRule.waitForIdle()

        // Let enter animation finish
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        // Now the tooltip should be displayed
        composeTestRule.onNodeWithText(tooltipText).assertIsDisplayed()

        // Advance clock by 5 seconds (5000ms)
        composeTestRule.mainClock.advanceTimeBy(EditModeButtonViewModel.TOOLTIP_DISMISS_DELAY_MS)
        composeTestRule.waitForIdle()

        // The tooltip should STILL be displayed (does not auto-dismiss)
        composeTestRule.onNodeWithText(tooltipText).assertIsDisplayed()
    }
}
