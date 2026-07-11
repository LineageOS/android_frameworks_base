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

package com.android.systemui.statusbar.notification.emptyshade.ui.viewmodel

import android.content.res.Configuration
import android.content.testableContext
import android.graphics.drawable.TestStubDrawable
import android.os.LocaleList
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import android.service.notification.ZenPolicy.VISUAL_EFFECT_NOTIFICATION_LIST
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R as internalR
import com.android.settingslib.notification.modes.TestModeBuilder
import com.android.settingslib.notification.modes.ZenMode
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Text.Companion.loadText
import com.android.systemui.common.ui.data.repository.fakeConfigurationRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.res.R
import com.android.systemui.shared.settings.data.repository.fakeSecureSettingsRepository
import com.android.systemui.statusbar.notification.NotificationActivityStarter.SettingsIntent
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.mockNotificationActivityStarter
import com.android.systemui.statusbar.policy.data.repository.zenModeRepository
import com.android.systemui.testKosmos
import com.android.systemui.user.domain.interactor.fakeSelectedUserInteractor
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@SmallTest
@EnableFlags(
    Flags.FLAG_NOTIFICATION_EMPTY_SHADE_IN_COMPOSE,
    Flags.FLAG_SHOW_ICON_IN_EMPTY_SHADE,
    Flags.FLAG_SCENE_CONTAINER,
)
class EmptyShadeViewModelImplTest : SysuiTestCase() {

    private val kosmos =
        testKosmos().apply {
            useUnconfinedTestDispatcher()

            testableContext.orCreateTestableResources.apply {
                addOverride(DND_DRAWABLE_ID, TestStubDrawable("dnd"))
                addOverride(BEDTIME_DRAWABLE_ID, TestStubDrawable("bedtime"))
                addOverride(THEATER_DRAWABLE_ID, TestStubDrawable("theater"))
            }
            whenever(fakeSelectedUserInteractor.isCurrentUserHeadlessSystemUser)
                .thenReturn(MutableStateFlow(false))
        }

    /** Backup of the current locales, to be restored at the end of the test if they are changed. */
    private lateinit var originalLocales: LocaleList
    private lateinit var target: Expandable

    private val Kosmos.underTest: EmptyShadeViewModelImpl by
        Kosmos.Fixture { emptyShadeViewModelFactory.create() }

    companion object {
        const val DND_DRAWABLE_ID = internalR.drawable.ic_zen_mode_type_special_dnd
        const val BEDTIME_DRAWABLE_ID = internalR.drawable.ic_zen_mode_type_bedtime
        const val THEATER_DRAWABLE_ID = internalR.drawable.ic_zen_mode_type_theater
    }

    @Before
    fun setUp() {
        originalLocales = context.resources.configuration.locales
        updateLocales(LocaleList(Locale.US))
        target = Expandable.empty()
        // Activate the ViewModel before mutating its state.
        kosmos.underTest.activateIn(kosmos.testScope)
    }

    @After
    fun tearDown() {
        updateLocales(originalLocales)
    }

    @Test
    fun activateAnotherInstance_doesNotCrash() =
        kosmos.runTest {
            val anotherInstance = emptyShadeViewModelFactory.create()
            assertThat(anotherInstance).isNotSameInstanceAs(underTest)

            anotherInstance.activateIn(testScope)

            // No assertion; if no exception was thrown, the test passed.
        }

    @Test
    fun uiState_reflectsFilteredOutSeenNotifications() =
        kosmos.runTest {
            activeNotificationListRepository.hasFilteredOutSeenNotifications.value = true

            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("Unlock to see older notifications")
            assertThat(underTest.uiState.icon.resId).isEqualTo(R.drawable.ic_friction_lock_closed)
        }

    @Test
    fun uiState_reflectsModesHidingNotifications() =
        kosmos.runTest {
            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("You're all caught up")
            assertThat(underTest.uiState.icon.resId).isEqualTo(R.drawable.ic_trophy)

            zenModeRepository.updateMode(ZenMode.MANUAL_DND_MODE_ID) {
                TestModeBuilder(it)
                    .setIconResId(DND_DRAWABLE_ID)
                    .setActive(true)
                    .setVisualEffect(VISUAL_EFFECT_NOTIFICATION_LIST, /* allowed= */ false)
                    .build()
            }
            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("Notifications paused by Do Not Disturb")
            assertThat(underTest.uiState.icon.resId).isEqualTo(DND_DRAWABLE_ID)

            zenModeRepository.addMode(
                TestModeBuilder()
                    .setPackage("android")
                    .setId("Bedtime")
                    .setName("Bedtime")
                    .setIconResId(BEDTIME_DRAWABLE_ID)
                    .setActive(true)
                    .setVisualEffect(VISUAL_EFFECT_NOTIFICATION_LIST, /* allowed= */ false)
                    .build()
            )
            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("Notifications paused by Do Not Disturb and one other mode")
            assertThat(underTest.uiState.icon.resId).isEqualTo(DND_DRAWABLE_ID)

            zenModeRepository.addMode(
                TestModeBuilder()
                    .setPackage("android")
                    .setId("Theater")
                    .setName("Theater")
                    .setIconResId(THEATER_DRAWABLE_ID)
                    .setActive(true)
                    .setVisualEffect(VISUAL_EFFECT_NOTIFICATION_LIST, /* allowed= */ false)
                    .build()
            )
            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("Notifications paused by Do Not Disturb and 2 other modes")
            assertThat(underTest.uiState.icon.resId).isEqualTo(DND_DRAWABLE_ID)

            zenModeRepository.deactivateMode(ZenMode.MANUAL_DND_MODE_ID)
            zenModeRepository.deactivateMode("Bedtime")
            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("Notifications paused by Theater")
            assertThat(underTest.uiState.icon.resId).isEqualTo(THEATER_DRAWABLE_ID)
        }

    @Test
    fun uiState_dynamicText_resolvesCorrectlyWhenLocaleChanges() =
        kosmos.runTest {
            zenModeRepository.updateMode(ZenMode.MANUAL_DND_MODE_ID) {
                TestModeBuilder(it)
                    .setActive(true)
                    .setVisualEffect(VISUAL_EFFECT_NOTIFICATION_LIST, /* allowed= */ false)
                    .build()
            }

            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("Notifications paused by Do Not Disturb")

            updateLocales(LocaleList(Locale.GERMAN))

            // Resolve again, re-evaluates the format lambda with the new locale
            assertThat(underTest.uiState.message.loadText(context))
                .isEqualTo("Benachrichtigungen durch Do Not Disturb pausiert")
        }

    @Test
    fun onClick_whenHistoryDisabled_leadsToSettingsPage() =
        kosmos.runTest {
            fakeSecureSettingsRepository.setInt(Settings.Secure.NOTIFICATION_HISTORY_ENABLED, 0)

            underTest.onEmptyShadeClicked(target)

            verify(mockNotificationActivityStarter)
                .startSettingsIntent(any<Expandable>(), any<SettingsIntent>())
            assertThat(underTest.onClick.targetIntent.action)
                .isEqualTo(Settings.ACTION_NOTIFICATION_SETTINGS)
            assertThat(underTest.onClick.backStack).isEmpty()
        }

    @Test
    fun onClick_whenHistoryEnabled_leadsToHistoryPage() =
        kosmos.runTest {
            fakeSecureSettingsRepository.setInt(Settings.Secure.NOTIFICATION_HISTORY_ENABLED, 1)

            underTest.onEmptyShadeClicked(target)

            verify(mockNotificationActivityStarter)
                .startSettingsIntent(any<Expandable>(), any<SettingsIntent>())
            assertThat(underTest.onClick.targetIntent.action)
                .isEqualTo(Settings.ACTION_NOTIFICATION_HISTORY)
            assertThat(underTest.onClick.backStack.map { it.action })
                .containsExactly(Settings.ACTION_NOTIFICATION_SETTINGS)
        }

    @Test
    fun onClick_whenOneModeHidingNotifications_leadsToModeSettings() =
        kosmos.runTest {
            zenModeRepository.addMode(
                TestModeBuilder()
                    .setId("ID")
                    .setActive(true)
                    .setVisualEffect(VISUAL_EFFECT_NOTIFICATION_LIST, /* allowed= */ false)
                    .build()
            )

            underTest.onEmptyShadeClicked(target)

            verify(mockNotificationActivityStarter)
                .startSettingsIntent(any<Expandable>(), any<SettingsIntent>())
            assertThat(underTest.onClick.targetIntent.action)
                .isEqualTo(Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS)
            assertThat(
                    underTest.onClick.targetIntent.getStringExtra(
                        Settings.EXTRA_AUTOMATIC_ZEN_RULE_ID
                    )
                )
                .isEqualTo("ID")
            assertThat(underTest.onClick.backStack.map { it.action })
                .containsExactly(Settings.ACTION_ZEN_MODE_SETTINGS)
        }

    @Test
    fun onClick_whenMultipleModesHidingNotifications_leadsToGeneralModesSettings() =
        kosmos.runTest {
            zenModeRepository.addMode(
                TestModeBuilder()
                    .setActive(true)
                    .setVisualEffect(VISUAL_EFFECT_NOTIFICATION_LIST, /* allowed= */ false)
                    .build()
            )
            zenModeRepository.addMode(
                TestModeBuilder()
                    .setActive(true)
                    .setVisualEffect(VISUAL_EFFECT_NOTIFICATION_LIST, /* allowed= */ false)
                    .build()
            )

            underTest.onEmptyShadeClicked(target)

            verify(mockNotificationActivityStarter)
                .startSettingsIntent(any<Expandable>(), any<SettingsIntent>())
            assertThat(underTest.onClick.targetIntent.action)
                .isEqualTo(Settings.ACTION_ZEN_MODE_SETTINGS)
            assertThat(underTest.onClick.backStack).isEmpty()
        }

    @Test
    fun onClick_whenHeadlessSystemUser_doesNothing() =
        kosmos.runTest {
            whenever(fakeSelectedUserInteractor.isCurrentUserHeadlessSystemUser)
                .thenReturn(MutableStateFlow(true))
            underTest.onEmptyShadeClicked(target)
            verify(mockNotificationActivityStarter, never())
                .startSettingsIntent(any<Expandable>(), any<SettingsIntent>())
        }

    private fun updateLocales(locales: LocaleList) {
        val configuration = Configuration()
        configuration.setLocales(locales)
        context.resources.updateConfiguration(configuration, context.resources.displayMetrics)
        kosmos.fakeConfigurationRepository.onConfigurationChange(configuration)
    }
}
