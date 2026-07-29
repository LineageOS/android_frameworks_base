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

package com.android.settingslib.spaprivileged.template.preference

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.spa.widget.preference.ListPreferenceModel
import com.android.settingslib.spa.widget.preference.ListPreferenceOption
import com.android.settingslib.spaprivileged.model.enterprise.BaseUserRestricted
import com.android.settingslib.spaprivileged.model.enterprise.NoRestricted
import com.android.settingslib.spaprivileged.model.enterprise.Restrictions
import com.android.settingslib.spaprivileged.tests.testutils.FakeBlockedByAdmin
import com.android.settingslib.spaprivileged.tests.testutils.FakeBlockedByEcm
import com.android.settingslib.spaprivileged.tests.testutils.FakeRestrictionsProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestrictedRadioPreferenceTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val fakeBlockedByAdmin = FakeBlockedByAdmin()
    private val fakeBlockedByEcm = FakeBlockedByEcm()

    private val fakeRestrictionsProvider = FakeRestrictionsProvider()

    private val listPreferenceModel = object : ListPreferenceModel {
        override val title = TITLE
        override val options = listOf(
            ListPreferenceOption(id = 1, text = "Option1"),
            ListPreferenceOption(id = 2, text = "Option2")
        )
        private val selectedIdState = mutableIntStateOf(1)
        override val selectedId = selectedIdState
        override val onIdSelected: (Int) -> Unit = { selectedIdState.intValue = it }
    }

    @Test
    fun whenRestrictionsKeysIsEmpty_enabled() {
        val restrictions = Restrictions(userId = USER_ID, keys = emptyList())

        setContent(restrictions)

        composeTestRule.onNodeWithText(TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText("Option1").assertIsDisplayed().assertIsEnabled().assertIsSelected()
        composeTestRule.onNodeWithText("Option2").assertIsDisplayed().assertIsEnabled().assertIsNotSelected()
    }

    @Test
    fun whenRestrictionsKeysIsEmpty_selectable() {
        val restrictions = Restrictions(userId = USER_ID, keys = emptyList())

        setContent(restrictions)
        composeTestRule.onNodeWithText("Option2").performClick()

        composeTestRule.onNodeWithText("Option2").assertIsSelected()
        composeTestRule.onNodeWithText("Option1").assertIsNotSelected()
    }

    @Test
    fun whenNoRestricted_enabled() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = NoRestricted

        setContent(restrictions)

        composeTestRule.onNodeWithText(TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText("Option1").assertIsDisplayed().assertIsEnabled().assertIsSelected()
    }

    @Test
    fun whenNoRestricted_selectable() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = NoRestricted

        setContent(restrictions)
        composeTestRule.onNodeWithText("Option2").performClick()

        composeTestRule.onNodeWithText("Option2").assertIsSelected()
        composeTestRule.onNodeWithText("Option1").assertIsNotSelected()
    }

    @Test
    fun whenBaseUserRestricted_disabled() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = BaseUserRestricted

        setContent(restrictions)

        composeTestRule.onNodeWithText(TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText("Option1").assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Option2").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun whenBaseUserRestricted_notSelectable() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = BaseUserRestricted

        setContent(restrictions)
        composeTestRule.onNodeWithText("Option2").performClick()

        composeTestRule.onNodeWithText("Option1").assertIsSelected()
        composeTestRule.onNodeWithText("Option2").assertIsNotSelected()
    }

    @Test
    fun whenBlockedByAdmin_disabled() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = fakeBlockedByAdmin

        setContent(restrictions)

        composeTestRule.onNodeWithText(TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText("Option1").assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Option2").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun whenBlockedByAdmin_click() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = fakeBlockedByAdmin

        setContent(restrictions)
        composeTestRule.onNodeWithText("Option1").performClick() // Clicks the box wrapping it

        assertThat(fakeBlockedByAdmin.sendShowAdminSupportDetailsIntentIsCalled).isTrue()
    }

    @Test
    fun whenBlockedByEcm_disabled() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = fakeBlockedByEcm

        setContent(restrictions)

        composeTestRule.onNodeWithText(TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText("Option1").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun whenBlockedByEcm_click() {
        val restrictions = Restrictions(userId = USER_ID, keys = listOf(RESTRICTION_KEY))
        fakeRestrictionsProvider.restrictedMode = fakeBlockedByEcm

        setContent(restrictions)
        composeTestRule.onNodeWithText("Option2").performClick() // Clicks the box wrapping it

        assertThat(fakeBlockedByEcm.showRestrictedSettingsDetailsIsCalled).isTrue()
    }

    private fun setContent(
        restrictions: Restrictions,
        ifBlockedByAdminOverrideSelectedIdTo: Int? = null,

    ) {
        composeTestRule.setContent {
            RestrictedRadioPreference(
                model = listPreferenceModel,
                restrictions = restrictions,
                ifBlockedByAdminOverrideSelectedIdTo =
                    ifBlockedByAdminOverrideSelectedIdTo
            ) { _, _ ->
                fakeRestrictionsProvider
            }
        }
    }

    private companion object {
        const val TITLE = "Title"
        const val USER_ID = 0
        const val RESTRICTION_KEY = "restriction_key"
    }
}
