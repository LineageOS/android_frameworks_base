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

package com.android.systemui.notifications.intelligence.rules.domain.interactor

import android.app.NotificationRule
import android.content.pm.UserInfo
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.notifications.intelligence.rules.data.repository.fakeNotificationRulesRepository
import com.android.systemui.notifications.intelligence.rules.shared.DisableNotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.shared.EnableNotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.shared.model.ActionModel
import com.android.systemui.notifications.intelligence.rules.shared.model.RuleModel
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.model.SelectedUserModel
import com.android.systemui.user.data.model.SelectionStatus
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationRulesInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { kosmos.notificationRulesInteractor }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun selectedUserId_updatesWithRepo() =
        kosmos.runTest {
            underTest.start()

            fakeUserRepository.selectedUser.value =
                SelectedUserModel(
                    UserInfo(12, "selected user", 0),
                    SelectionStatus.SELECTION_COMPLETE,
                )

            assertThat(underTest.selectedUserId).isEqualTo(12)

            fakeUserRepository.selectedUser.value =
                SelectedUserModel(
                    UserInfo(13, "selected user 2", 0),
                    SelectionStatus.SELECTION_COMPLETE,
                )

            assertThat(underTest.selectedUserId).isEqualTo(13)
        }

    @Test
    @DisableNotificationRulesUi
    fun customRules_flagOff_isEmpty() =
        kosmos.runTest {
            val rule =
                RuleModel(id = 100, action = ActionModel.Block, filter = null, isSystemRule = false)
            kosmos.fakeNotificationRulesRepository.rules.addAll(listOf(rule))

            val result = underTest.customRules

            assertThat(result).isEmpty()
        }

    @Test
    @EnableNotificationRulesUi
    fun customRules_filtersOutSystemRules() =
        kosmos.runTest {
            val userRule =
                RuleModel(id = 100, action = ActionModel.Block, filter = null, isSystemRule = false)
            val systemRule =
                RuleModel(
                    id = NotificationRule.RESERVED_ID_PROMOTED,
                    action = ActionModel.Block,
                    filter = null,
                    isSystemRule = true,
                )
            kosmos.fakeNotificationRulesRepository.rules.addAll(listOf(userRule, systemRule))

            val result = underTest.customRules

            assertThat(result).containsExactly(userRule)
        }

    @Test
    @EnableNotificationRulesUi
    fun customRules_emptyIfAllSystemRules() =
        kosmos.runTest {
            val systemRule1 =
                RuleModel(
                    id = NotificationRule.RESERVED_ID_PROMOTED,
                    action = ActionModel.Block,
                    filter = null,
                    isSystemRule = true,
                )
            val systemRule2 =
                RuleModel(
                    id = NotificationRule.RESERVED_ID_PRIORITY_CONVERSATIONS,
                    action = ActionModel.Block,
                    filter = null,
                    isSystemRule = true,
                )
            kosmos.fakeNotificationRulesRepository.rules.addAll(listOf(systemRule1, systemRule2))

            val result = underTest.customRules

            assertThat(result).isEmpty()
        }

    @Test
    @DisableNotificationRulesUi
    fun bundleRules_flagOff_isEmpty() =
        kosmos.runTest {
            val bundleRule =
                RuleModel(
                    id = 103,
                    action =
                        ActionModel.Bundle(name = "Test System Bundle", emojiIcon = "\uD83D\uDCE6"),
                    filter = null,
                    isSystemRule = false,
                )
            fakeNotificationRulesRepository.rules.addAll(listOf(bundleRule))

            val result = underTest.bundleRules

            assertThat(result).isEmpty()
        }

    @Test
    @EnableNotificationRulesUi
    fun bundleRules_filtersOutSystemRules() =
        kosmos.runTest {
            val userRule =
                RuleModel(
                    id = 100,
                    action = ActionModel.Bundle(name = "Test Bundle", emojiIcon = "\uD83D\uDCE6"),
                    filter = null,
                    isSystemRule = false,
                )
            val systemRule =
                RuleModel(
                    id = NotificationRule.RESERVED_ID_PROMOTED,
                    action =
                        ActionModel.Bundle(name = "Test System Bundle", emojiIcon = "\uD83D\uDCE6"),
                    filter = null,
                    isSystemRule = true,
                )
            fakeNotificationRulesRepository.rules.addAll(listOf(userRule, systemRule))

            val result = underTest.bundleRules

            assertThat(result).containsExactly(userRule)
        }

    @Test
    @EnableNotificationRulesUi
    fun bundleRules_onlyIncludesBundleAction() =
        kosmos.runTest {
            val highlightAndAlertRule =
                RuleModel(
                    id = 100,
                    action = ActionModel.HighlightAndAlert,
                    filter = null,
                    isSystemRule = false,
                )
            val highlightRule =
                RuleModel(
                    id = 101,
                    action = ActionModel.Highlight,
                    filter = null,
                    isSystemRule = false,
                )
            val silenceRule =
                RuleModel(
                    id = 102,
                    action = ActionModel.Silence,
                    filter = null,
                    isSystemRule = false,
                )
            val bundleRule =
                RuleModel(
                    id = 103,
                    action =
                        ActionModel.Bundle(name = "Test System Bundle", emojiIcon = "\uD83D\uDCE6"),
                    filter = null,
                    isSystemRule = false,
                )
            val blockRule =
                RuleModel(id = 104, action = ActionModel.Block, filter = null, isSystemRule = false)

            fakeNotificationRulesRepository.rules.addAll(
                listOf(highlightAndAlertRule, highlightRule, silenceRule, bundleRule, blockRule)
            )

            val result = underTest.bundleRules

            assertThat(result).containsExactly(bundleRule)
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun findRule_noRuleWithId() =
        kosmos.runTest {
            val rule =
                RuleModel(id = 100, action = ActionModel.Block, filter = null, isSystemRule = false)
            kosmos.fakeNotificationRulesRepository.rules.addAll(listOf(rule))

            val result = underTest.findRule(101)
            assertThat(result).isNull()
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun findRule_findsSystemAndNonSystemRules() =
        kosmos.runTest {
            val blockRule =
                RuleModel(id = 100, action = ActionModel.Block, filter = null, isSystemRule = false)
            val systemRule =
                RuleModel(
                    id = NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS,
                    action = ActionModel.Highlight,
                    filter = null,
                    isSystemRule = true,
                )

            kosmos.fakeNotificationRulesRepository.rules.addAll(listOf(blockRule, systemRule))

            val blockResult = underTest.findRule(100)
            assertThat(blockResult).isEqualTo(blockRule)

            val systemResult =
                underTest.findRule(NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS)
            assertThat(systemResult).isEqualTo(systemRule)
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun start_currentUserBecomesUnlocked_notifiesRepository() =
        kosmos.runTest {
            underTest.start()

            fakeUserRepository.setUserUnlocked(USER_HANDLE, false)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(USER_INFO, SelectionStatus.SELECTION_COMPLETE)

            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isFalse()

            fakeUserRepository.setUserUnlocked(USER_HANDLE, true)

            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isTrue()
        }

    @Test
    @DisableFlags(NmContextualDisplayLaunch.FLAG_NAME, NotificationRulesUi.FLAG_NAME)
    fun start_currentUserBecomesUnlocked_flagsOff_repositoryNotNotified() =
        kosmos.runTest {
            underTest.start()

            fakeUserRepository.setUserUnlocked(USER_HANDLE, false)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(USER_INFO, SelectionStatus.SELECTION_COMPLETE)

            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isFalse()

            fakeUserRepository.setUserUnlocked(USER_HANDLE, true)

            // The repository isn't notified because the flag is off
            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isFalse()
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun start_userIsUnlockedBeforeStart_repositoryNotified() =
        kosmos.runTest {
            fakeUserRepository.setUserUnlocked(USER_HANDLE, true)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(USER_INFO, SelectionStatus.SELECTION_COMPLETE)

            underTest.start()

            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isTrue()
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun start_userIsUnlockedOnSelection_repositoryNotified() =
        kosmos.runTest {
            underTest.start()

            fakeUserRepository.setUserUnlocked(USER_HANDLE, true)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(USER_INFO, SelectionStatus.SELECTION_COMPLETE)

            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isTrue()
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun start_userSwitch_newUserLocked_repositoryNotNotified() =
        kosmos.runTest {
            underTest.start()

            fakeUserRepository.setUserUnlocked(USER_HANDLE, true)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(USER_INFO, SelectionStatus.SELECTION_COMPLETE)
            // True for the first user
            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isTrue()

            fakeNotificationRulesRepository.fetchCurrentRulesInvoked = false

            // WHEN we switch users but that user isn't unlocked
            fakeUserRepository.setUserUnlocked(OTHER_USER_HANDLE, false)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(OTHER_USER_INFO, SelectionStatus.SELECTION_COMPLETE)

            // THEN the repository isn't notified
            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isFalse()
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun start_userSwitch_andNewUserUnlocked_repositoryNotified() =
        kosmos.runTest {
            underTest.start()

            fakeUserRepository.setUserUnlocked(USER_HANDLE, true)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(USER_INFO, SelectionStatus.SELECTION_COMPLETE)
            // True for the first user
            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isTrue()

            fakeNotificationRulesRepository.fetchCurrentRulesInvoked = false

            // WHEN we switch users
            fakeUserRepository.setUserUnlocked(OTHER_USER_HANDLE, false)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(OTHER_USER_INFO, SelectionStatus.SELECTION_COMPLETE)

            // AND the user becomes unlocked
            fakeUserRepository.setUserUnlocked(OTHER_USER_HANDLE, true)

            // THEN the repository is notified
            assertThat(fakeNotificationRulesRepository.fetchCurrentRulesInvoked).isTrue()
        }

    companion object {
        private const val USER_ID = 12
        private val USER_HANDLE = UserHandle.of(USER_ID)
        private val USER_INFO = UserInfo(USER_ID, "selected user", 0)
        private const val OTHER_USER_ID = USER_ID + 2
        private val OTHER_USER_HANDLE = UserHandle.of(OTHER_USER_ID)
        private val OTHER_USER_INFO = UserInfo(OTHER_USER_ID, "other user", 0)
    }
}
