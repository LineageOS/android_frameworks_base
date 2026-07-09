/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 *
 */

package com.android.systemui.statusbar.notification.icon.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.notifications.data.model.ActiveBundleModel
import com.android.systemui.notifications.data.model.ActiveNotificationModel
import com.android.systemui.notifications.data.model.ActivePipelineEntryModel
import com.android.systemui.notifications.data.repository.ActiveNotificationsStoreImpl
import com.android.systemui.qs.flags.StatusBarSettings
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.statusbar.data.repository.notificationListenerSettingsRepository
import com.android.systemui.statusbar.notification.data.model.activeNotificationModel
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.getPipelineModels
import com.android.systemui.statusbar.notification.data.repository.getPopulatedActiveNotificationsStore
import com.android.systemui.statusbar.notification.shared.byAssociatedNotifModel
import com.android.systemui.statusbar.notification.shared.byIconIsAmbient
import com.android.systemui.statusbar.notification.shared.byIconNotifKey
import com.android.systemui.testKosmos
import com.android.wm.shell.bubbles.bubbles
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class StatusBarNotificationIconsInteractorTest : SysuiTestCase() {
    @get:Rule val setFlagsRule = SetFlagsRule()

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private lateinit var underTest: StatusBarNotificationIconsInteractor

    private val activeNotificationListRepository
        get() = kosmos.activeNotificationListRepository

    private lateinit var testIcons: List<ActivePipelineEntryModel>

    @Before
    fun setup() {
        testScope.apply {
            activeNotificationListRepository.activeNotifications.value =
                kosmos.getPopulatedActiveNotificationsStore()
            testIcons =
                activeNotificationListRepository.activeNotifications.value.getPipelineModels()
        }
        underTest =
            StatusBarNotificationIconsInteractor(
                kosmos.testDispatcher,
                kosmos.notificationIconsInteractor,
                kosmos.notificationListenerSettingsRepository,
            )
    }

    @Test
    fun filteredEntrySet_noExpandedBubbles() =
        testScope.runTest {
            whenever(kosmos.bubbles.isBubbleExpanded("notif1")).thenReturn(true)
            val filteredSet by collectLastValue(underTest.statusBarNotifs)
            assertThat(filteredSet).comparingElementsUsing(byIconNotifKey).doesNotContain("notif1")
        }

    @Test
    fun filteredEntrySet_noAmbient() =
        testScope.runTest {
            val filteredSet by collectLastValue(underTest.statusBarNotifs)
            assertThat(filteredSet).comparingElementsUsing(byIconIsAmbient).doesNotContain(true)
            assertThat(filteredSet)
                .comparingElementsUsing(byAssociatedNotifModel)
                .containsNoneIn(
                    testIcons.filter {
                        (it is ActiveNotificationModel && it.isSuppressedFromStatusBar) ||
                            (it is ActiveBundleModel && it.key == "bundle2")
                    }
                )
        }

    @Test
    @DisableFlags(StatusBarSettings.FLAG_NAME)
    fun filteredEntrySet_noLowPriority_whenDontShowSilentIcons() =
        testScope.runTest {
            val filteredSet by collectLastValue(underTest.statusBarNotifs)
            kosmos.notificationListenerSettingsRepository.showSilentStatusIcons.value = false
            assertThat(filteredSet)
                .comparingElementsUsing(byAssociatedNotifModel)
                .containsNoneIn(
                    testIcons.filter {
                        (it is ActiveNotificationModel && it.isSilent) || (it is ActiveBundleModel)
                    }
                )
        }

    @Test
    @DisableFlags(StatusBarSettings.FLAG_NAME)
    fun filteredEntrySet_showLowPriority_whenShowSilentIcons() =
        testScope.runTest {
            val filteredSet by collectLastValue(underTest.statusBarNotifs)
            kosmos.notificationListenerSettingsRepository.showSilentStatusIcons.value = true
            assertThat(filteredSet)
                .comparingElementsUsing(byAssociatedNotifModel)
                .containsAnyIn(
                    testIcons.filter {
                        (it is ActiveNotificationModel && it.isSilent) || (it is ActiveBundleModel)
                    }
                )
        }

    @Test
    fun filteredEntrySet_noDismissed() =
        testScope.runTest {
            val filteredSet by collectLastValue(underTest.statusBarNotifs)
            assertThat(filteredSet)
                .comparingElementsUsing(byAssociatedNotifModel)
                .containsNoneIn(
                    testIcons.filter { it is ActiveNotificationModel && it.isRowDismissed }
                )
        }

    @Test
    fun filteredEntrySet_noRepliedMessages() =
        testScope.runTest {
            val filteredSet by collectLastValue(underTest.statusBarNotifs)
            assertThat(filteredSet)
                .comparingElementsUsing(byAssociatedNotifModel)
                .containsNoneIn(
                    testIcons.filter { it is ActiveNotificationModel && it.isLastMessageFromReply }
                )
        }

    @Test
    fun hasStatusBarNotifications_isFalse_whenRepoIsEmpty() =
        testScope.runTest {
            // GIVEN the repo is empty
            activeNotificationListRepository.activeNotifications.value =
                ActiveNotificationsStoreImpl()

            // WHEN the flow is collected
            val value by collectLastValue(underTest.hasStatusBarNotifications)

            // THEN the value is false
            assertThat(value).isFalse()
        }

    @Test
    fun hasStatusBarNotifications_isTrue_whenRepoIsPopulated() =
        testScope.runTest {
            // GIVEN the repo is populated (from @Before)
            // AND silent icons are visible (to ensure a non-empty set)
            kosmos.notificationListenerSettingsRepository.showSilentStatusIcons.value = true

            // WHEN the flow is collected
            val value by collectLastValue(underTest.hasStatusBarNotifications)

            // THEN the value is true
            assertThat(value).isTrue()
        }

    @Test
    fun hasStatusBarNotifications_transitionsToFalse_whenRepoIsCleared() =
        testScope.runTest {
            // GIVEN the repo is populated and value is true
            kosmos.notificationListenerSettingsRepository.showSilentStatusIcons.value = true
            val value by collectLastValue(underTest.hasStatusBarNotifications)
            assertThat(value).isTrue()

            // WHEN the repo is cleared
            activeNotificationListRepository.activeNotifications.value =
                ActiveNotificationsStoreImpl()

            // THEN the value transitions to false
            assertThat(value).isFalse()
        }

    @Test
    fun hasStatusBarNotifications_transitionsToTrue_whenRepoIsPopulated() =
        testScope.runTest {
            // GIVEN the repo is empty and value is false
            activeNotificationListRepository.activeNotifications.value =
                ActiveNotificationsStoreImpl()
            val value by collectLastValue(underTest.hasStatusBarNotifications)

            assertThat(value).isFalse()

            // WHEN the repo is populated
            kosmos.notificationListenerSettingsRepository.showSilentStatusIcons.value = true
            activeNotificationListRepository.activeNotifications.value =
                kosmos.getPopulatedActiveNotificationsStore()

            // THEN the value transitions to true
            assertThat(value).isTrue()
        }

    @Test
    fun hasStatusBarNotifications_isFalse_whenOnlyAmbientNotifsArePresent() =
        testScope.runTest {
            // GIVEN the store *only* contains an ambient notification
            val ambientNotifKey = "ambient_notif_1"
            val ambientNotif = activeNotificationModel(key = ambientNotifKey, isAmbient = true)
            val ambientNotifMap = mapOf(ambientNotifKey to ambientNotif)

            val ambientOnlyStore = ActiveNotificationsStoreImpl(individuals = ambientNotifMap)
            assertThat(ambientOnlyStore.individuals).isNotEmpty()
            activeNotificationListRepository.activeNotifications.value = ambientOnlyStore

            // WHEN the flow is collected
            val value by collectLastValue(underTest.hasStatusBarNotifications)

            // THEN the value is false, as ambient notifs are filtered
            assertThat(value).isFalse()
        }

    @Test
    fun hasStatusBarNotifications_isFalse_whenOnlyBubbleNotifsArePresent() =
        testScope.runTest {
            // GIVEN the store *only* contains a notification that is an expanded bubble
            val bubbleNotifKey = "bubble_notif_1"
            val bubbleNotif = activeNotificationModel(key = bubbleNotifKey)
            val bubbleNotifMap = mapOf(bubbleNotifKey to bubbleNotif)

            // Mock that this specific key *is* an expanded bubble
            whenever(kosmos.bubbles.isBubbleExpanded(bubbleNotifKey)).thenReturn(true)

            val bubbleOnlyStore = ActiveNotificationsStoreImpl(individuals = bubbleNotifMap)

            assertThat(bubbleOnlyStore.individuals).isNotEmpty()
            activeNotificationListRepository.activeNotifications.value = bubbleOnlyStore

            // WHEN the flow is collected
            val value by collectLastValue(underTest.hasStatusBarNotifications)

            // THEN the value is false, as expanded bubbles are filtered
            assertThat(value).isFalse()
        }

    @Test
    @EnableFlags(StatusBarSettings.FLAG_NAME)
    fun statusBarNotifs_flagEnabled_showAll_emitsAll() =
        testScope.runTest {
            // GIVEN status is ShowAll
            kosmos.secureSettingsRepository.setInt(
                android.provider.Settings.Secure.NOTIFICATION_ICONS_STATUS,
                0,
            )

            val filteredSet by collectLastValue(underTest.statusBarNotifs)

            // THEN it contains low priority icons (silent/bundles)
            assertThat(filteredSet)
                .comparingElementsUsing(byAssociatedNotifModel)
                .containsAnyIn(
                    testIcons.filter {
                        (it is ActiveNotificationModel && it.isSilent) || (it is ActiveBundleModel)
                    }
                )
        }

    @Test
    @EnableFlags(StatusBarSettings.FLAG_NAME)
    fun statusBarNotifs_flagEnabled_hideSilent_emitsFiltered() =
        testScope.runTest {
            // GIVEN status is HideSilent
            kosmos.secureSettingsRepository.setInt(
                android.provider.Settings.Secure.NOTIFICATION_ICONS_STATUS,
                1,
            )

            val filteredSet by collectLastValue(underTest.statusBarNotifs)

            // THEN it does NOT contain low priority icons
            assertThat(filteredSet)
                .comparingElementsUsing(byAssociatedNotifModel)
                .containsNoneIn(
                    testIcons.filter {
                        (it is ActiveNotificationModel && it.isSilent) || (it is ActiveBundleModel)
                    }
                )
        }

    @Test
    @EnableFlags(StatusBarSettings.FLAG_NAME)
    fun statusBarNotifs_flagEnabled_showNone_emitsEmpty() =
        testScope.runTest {
            // GIVEN status is ShowNone
            kosmos.secureSettingsRepository.setInt(
                android.provider.Settings.Secure.NOTIFICATION_ICONS_STATUS,
                2,
            )

            val filteredSet by collectLastValue(underTest.statusBarNotifs)

            // THEN it is empty
            assertThat(filteredSet).isEmpty()
        }

    @Test
    @DisableFlags(StatusBarSettings.FLAG_NAME)
    fun statusBarNotifs_flagDisabled_ignoresNewSetting() =
        testScope.runTest {
            // GIVEN status is ShowNone (which should hide all if flag was enabled)
            kosmos.secureSettingsRepository.setInt(
                android.provider.Settings.Secure.NOTIFICATION_ICONS_STATUS,
                2,
            )
            // AND legacy setting is showSilentStatusIcons = true
            kosmos.notificationListenerSettingsRepository.showSilentStatusIcons.value = true

            val filteredSet by collectLastValue(underTest.statusBarNotifs)

            // THEN it still contains icons (not empty)
            assertThat(filteredSet).isNotEmpty()
        }

    @Test
    fun filteredEntrySet_noAgentTask() =
        testScope.runTest {
            // GIVEN one notification is suppressed due to agent task
            val suppressedKey = "suppressed_agent_task"
            val suppressedNotif =
                activeNotificationModel(
                    key = suppressedKey,
                    isSuppressedFromStatusBarForAgentTask = true,
                )

            activeNotificationListRepository.activeNotifications.value =
                ActiveNotificationsStoreImpl(individuals = mapOf(suppressedKey to suppressedNotif))

            // WHEN we collect statusBarNotifs
            val value by collectLastValue(underTest.hasStatusBarNotifications)

            // THEN the suppressed notification is filtered
            assertThat(value).isFalse()
        }
}
