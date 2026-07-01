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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.compose.modifiers.resIdToTestTag
import com.android.systemui.desktop.domain.interactor.disableDesktopStatusBar
import com.android.systemui.desktop.domain.interactor.enableUsingDesktopStatusBar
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
        val underTest =
            kosmos.editModeButtonViewModelFactory.create(ignoreTestHarness = true).apply {
                activateIn(kosmos.testScope)
            }
        kosmos.qsPreferencesRepository.writeEditTooltipShown(false)

        composeTestRule.setContent { EditModeButton(viewModel = underTest) }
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
        val underTest =
            kosmos.editModeButtonViewModelFactory.create(ignoreTestHarness = true).apply {
                activateIn(kosmos.testScope)
            }
        kosmos.qsPreferencesRepository.writeEditTooltipShown(false)

        composeTestRule.setContent { EditModeButton(viewModel = underTest) }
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

    @Test
    @EnableFlags(Flags.FLAG_QS_EDIT_MODE_TOOLTIP_HOVER_DISMISS)
    fun editModeButton_hoverExitDismissesTooltip_whenConfigAndFlagEnabled() {
        runHoverExitTest(configDismissEnabled = true, expectDismissed = true)
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_EDIT_MODE_TOOLTIP_HOVER_DISMISS)
    fun editModeButton_hoverExitDoesNotDismissTooltip_whenConfigDisabled() {
        runHoverExitTest(configDismissEnabled = false, expectDismissed = false)
    }

    @Test
    @DisableFlags(Flags.FLAG_QS_EDIT_MODE_TOOLTIP_HOVER_DISMISS)
    fun editModeButton_hoverExitDoesNotDismissTooltip_whenFlagDisabled() {
        runHoverExitTest(configDismissEnabled = true, expectDismissed = false)
    }

    private fun runHoverExitTest(configDismissEnabled: Boolean, expectDismissed: Boolean) {
        composeTestRule.mainClock.autoAdvance = false

        mContext.orCreateTestableResources.addOverride(
            R.bool.config_editModeTooltipDismissOnHoverExit,
            configDismissEnabled,
        )

        kosmos.fakeUserRepository.setIsCurrentUserHeadlessSystemUser(false)
        val underTest =
            kosmos.editModeButtonViewModelFactory.create(ignoreTestHarness = true).apply {
                activateIn(kosmos.testScope)
            }
        kosmos.qsPreferencesRepository.writeEditTooltipShown(true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalContext provides mContext) {
                EditModeButton(viewModel = underTest)
            }
        }
        composeTestRule.waitForIdle()

        val tooltipText = mContext.getString(R.string.qs_edit_mode_tooltip)
        val buttonTag = resIdToTestTag("qs_edit_mode_button")

        composeTestRule.onNodeWithText(tooltipText).assertDoesNotExist()

        composeTestRule.onNodeWithTag(buttonTag).performMouseInput { enter(center) }
        composeTestRule.waitForIdle()

        composeTestRule.mainClock.advanceTimeBy(1000L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(tooltipText).assertIsDisplayed()

        composeTestRule.onNodeWithTag(buttonTag).performMouseInput { exit(Offset(-1f, -1f)) }
        composeTestRule.waitForIdle()

        composeTestRule.mainClock.advanceTimeBy(200L)
        composeTestRule.waitForIdle()

        if (expectDismissed) {
            composeTestRule.onNodeWithText(tooltipText).assertDoesNotExist()
        } else {
            composeTestRule.onNodeWithText(tooltipText).assertIsDisplayed()
        }
    }
}
