/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.settingslib.spaprivileged.template.app

import android.content.Context
import android.content.pm.UserInfo
import android.content.pm.UserProperties
import android.os.UserHandle
import android.os.UserManager
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.spaprivileged.R
import com.android.settingslib.spaprivileged.framework.common.userManager
import com.android.settingslib.spaprivileged.tests.testutils.TestAppListModel
import com.android.settingslib.spaprivileged.tests.testutils.TestAppRecord
import com.google.common.truth.Truth.assertThat
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import com.android.settingslib.R as SettingsLibR

@RunWith(AndroidJUnit4::class)
class AppListPageTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule val mSetFlagsRule = SetFlagsRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun title_isDisplayed() {
        setContent()

        composeTestRule.onNodeWithText(TITLE).assertIsDisplayed()
    }

    @Test
    fun appListState_hideSystemAppsInitially_hasCorrectInitialState() {
        val inputState by setContent(showSystemAppsInitially = false)

        val state = inputState!!.state
        assertThat(state.showSystem()).isFalse()
        assertThat(state.searchQuery()).isEqualTo("")
    }

    @Test
    fun appListState_showSystemAppsInitially_hasCorrectInitialState() {
        val inputState by setContent(showSystemAppsInitially = true)

        val state = inputState!!.state
        assertThat(state.showSystem()).isTrue()
        assertThat(state.searchQuery()).isEqualTo("")
    }

    @Test
    fun hideSystemAppsInitially_canShowSystem() {
        val inputState by setContent(showSystemAppsInitially = false)

        onMoreOptions().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.menu_show_system)).performClick()

        val state = inputState!!.state
        assertThat(state.showSystem()).isTrue()
    }

    @Test
    fun showSystemAppsInitially_canHideSystem() {
        val inputState by setContent(showSystemAppsInitially = true)

        onMoreOptions().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.menu_hide_system)).performClick()

        val state = inputState!!.state
        assertThat(state.showSystem()).isFalse()
    }

    @Test
    fun hideSystemAppsInitially_afterShowSystem_displayHideSystem() {
        setContent(showSystemAppsInitially = false)
        onMoreOptions().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.menu_show_system)).performClick()

        onMoreOptions().performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.menu_hide_system))
            .assertIsDisplayed()
    }

    @Test
    fun showSystemAppsInitially_afterHideSystem_displayShowSystem() {
        setContent(showSystemAppsInitially = true)
        onMoreOptions().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.menu_hide_system)).performClick()

        onMoreOptions().performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.menu_show_system))
            .assertIsDisplayed()
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_HSU_APP_MANAGEMENT)
    fun showSystemAppsInitially_hsum_includesSystemUser() {
        Assume.assumeTrue("Feature supported only on Headless System User Mode devices",
                UserManager.isHeadlessSystemUserMode())
        val inputState by setContent(showSystemAppsInitially = true)

        val config = inputState!!.config
        assertThat(config.userIds).contains(UserHandle.USER_SYSTEM)
    }

    @Test
    fun noMoreOptions_notDisplayMoreOptions() {
        setContent(noMoreOptions = true)

        onMoreOptions().assertDoesNotExist()
    }

    @Test
    fun noMoreOptions_showSystemIsFalse() {
        val inputState by setContent(noMoreOptions = true)

        val state = inputState!!.state
        assertThat(state.showSystem()).isFalse()
    }

    @Test
    fun customAppInfoFlags_isPropagated() {
        val customFlags = 0x300L
        val inputState by setContent(customAppInfoFlags = customFlags)

        val config = inputState!!.config
        assertThat(config.customAppInfoFlags).isEqualTo(customFlags)
    }

    @Test
    fun supportProfiles_false_hasOnlyCurrentUser() {
        Assume.assumeFalse("Skip on HSU devices", UserManager.isHeadlessSystemUserMode())
        val inputState by setContent(supportProfiles = false)

        val config = inputState!!.config
        assertThat(config.userIds).containsExactly(android.os.Process.myUserHandle().identifier)
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_HSU_APP_MANAGEMENT)
    fun supportProfiles_false_hsum_includesSystemUser() {
        Assume.assumeTrue("Feature supported only on Headless System User Mode devices",
            UserManager.isHeadlessSystemUserMode())
        val inputState by setContent(supportProfiles = false)

        val config = inputState!!.config
        assertThat(config.userIds).contains(UserHandle.USER_SYSTEM)
    }

    @Test
    fun supportProfiles_true_withWorkProfile_showsTabs() {
        val personalUser = UserInfo(0, "Personal", 0)
        val workUser = UserInfo(10, "Work", null, 0, UserManager.USER_TYPE_PROFILE_MANAGED)

        val mockUserManager = mock<UserManager> {
            on { getProfiles(any()) } doReturn listOf(personalUser, workUser)
            on { getUserProperties(personalUser.userHandle) } doReturn
                UserProperties.Builder()
                    .setShowInSettings(UserProperties.SHOW_IN_SETTINGS_WITH_PARENT)
                    .build()
            on { getUserProperties(workUser.userHandle) } doReturn
                UserProperties.Builder()
                    .setShowInSettings(UserProperties.SHOW_IN_SETTINGS_SEPARATE)
                    .build()
        }
        val mockContext = spy(ApplicationProvider.getApplicationContext<Context>()) {
            on { userManager } doReturn mockUserManager
        }

        setContent(supportProfiles = true, mockContext = mockContext)

        val personalTitle = context.getString(SettingsLibR.string.category_personal)
        val workTitle = context.getString(SettingsLibR.string.category_work)
        composeTestRule.onNodeWithText(personalTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(workTitle).assertIsDisplayed()
    }

    @Test
    fun supportProfiles_false_withWorkProfile_tabsNotDisplayed() {
        val personalUser = UserInfo(0, "Personal", 0)
        val workUser = UserInfo(10, "Work", null, 0, UserManager.USER_TYPE_PROFILE_MANAGED)

        val mockUserManager = mock<UserManager> {
            on { getProfiles(any()) } doReturn listOf(personalUser, workUser)
            on { getUserProperties(personalUser.userHandle) } doReturn
                UserProperties.Builder()
                    .setShowInSettings(UserProperties.SHOW_IN_SETTINGS_WITH_PARENT)
                    .build()
            on { getUserProperties(workUser.userHandle) } doReturn
                UserProperties.Builder()
                    .setShowInSettings(UserProperties.SHOW_IN_SETTINGS_SEPARATE)
                    .build()
        }
        val mockContext = spy(ApplicationProvider.getApplicationContext<Context>()) {
            on { userManager } doReturn mockUserManager
        }

        setContent(supportProfiles = false, mockContext = mockContext)

        val personalTitle = context.getString(SettingsLibR.string.category_personal)
        val workTitle = context.getString(SettingsLibR.string.category_work)
        composeTestRule.onNodeWithText(personalTitle).assertDoesNotExist()
        composeTestRule.onNodeWithText(workTitle).assertDoesNotExist()
    }

    @Test
    fun supportProfiles_true_withPrivateProfile_showsTabs() {
        val personalUser = UserInfo(0, "Personal", 0)
        val privateUser = UserInfo(11, "Private", null, 0, UserManager.USER_TYPE_PROFILE_PRIVATE)

        val mockUserManager = mock<UserManager> {
            on { getProfiles(any()) } doReturn listOf(personalUser, privateUser)
            on { getUserProperties(personalUser.userHandle) } doReturn
                UserProperties.Builder()
                    .setShowInSettings(UserProperties.SHOW_IN_SETTINGS_WITH_PARENT)
                    .build()
            on { getUserProperties(privateUser.userHandle) } doReturn
                UserProperties.Builder()
                    .setShowInSettings(UserProperties.SHOW_IN_SETTINGS_SEPARATE)
                    .build()
        }
        val mockContext = spy(ApplicationProvider.getApplicationContext<Context>()) {
            on { userManager } doReturn mockUserManager
        }

        setContent(supportProfiles = true, mockContext = mockContext)

        val personalTitle = context.getString(SettingsLibR.string.category_personal)
        val privateTitle = context.getString(SettingsLibR.string.category_private)
        composeTestRule.onNodeWithText(personalTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(privateTitle).assertIsDisplayed()
    }

    private fun setContent(
        showSystemAppsInitially: Boolean = false,
        noMoreOptions: Boolean = false,
        supportProfiles: Boolean = true,
        customAppInfoFlags: Long = 0L,
        mockContext: Context? = null,
        header: @Composable () -> Unit = {},
    ): State<AppListInput<TestAppRecord>?> {
        val appListState = mutableStateOf<AppListInput<TestAppRecord>?>(null)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalContext provides (mockContext ?: context)) {
                AppListPage(
                    title = TITLE,
                    listModel = TestAppListModel(),
                    showSystemAppsInitially = showSystemAppsInitially,
                    noMoreOptions = noMoreOptions,
                    header = header,
                    appList = { appListState.value = this },
                    supportProfiles = supportProfiles,
                    customAppInfoFlags = customAppInfoFlags,
                )
            }
        }
        return appListState
    }

    private fun onMoreOptions() =
        composeTestRule.onNodeWithContentDescription(
            context.getString(androidx.appcompat.R.string.abc_action_menu_overflow_description)
        )

    private companion object {
        const val TITLE = "Title"
    }
}
