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

package com.android.systemui.agenticon.data.repository

import android.content.res.mainResources
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.disableAgentIconSetting
import com.android.systemui.agenticon.domain.interactor.enableAgentIconSetting
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.user.data.repository.userRepository
import com.android.systemui.util.settings.fakeSettings
import com.android.systemui.util.time.timeSource
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmosNew().apply { setAgentIconSupported(true) }

    @Test
    fun supportsClick_enabled() = kosmos.runTest {
        context.orCreateTestableResources.addOverride(
            R.bool.config_doesAgentTaskFeatureSupportLaunching,
            true,
        )
        assertThat(
                AgentIconRepository(
                        mainResources,
                        fakeSettings,
                        timeSource,
                        backgroundScope,
                        testDispatcher,
                        userRepository,
                    )
                    .doesAgentIconSupportClicks
            )
            .isTrue()
    }

    @Test
    fun supportsClick_disabled() = kosmos.runTest {
        context.orCreateTestableResources.addOverride(
            R.bool.config_doesAgentTaskFeatureSupportLaunching,
            false,
        )
        assertThat(
                AgentIconRepository(
                        mainResources,
                        fakeSettings,
                        timeSource,
                        backgroundScope,
                        testDispatcher,
                        userRepository,
                    )
                    .doesAgentIconSupportClicks
            )
            .isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_notSet_usesDefault_false() = kosmos.runTest {
        context.orCreateTestableResources.addOverride(
            R.bool.config_isAgentTaskSettingEnabledDefault,
            false,
        )

        agentIconRepository.start()

        assertThat(agentIconRepository.isAgentIconSettingEnabled).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_notSet_usesDefault_true() = kosmos.runTest {
        context.orCreateTestableResources.addOverride(
            R.bool.config_isAgentTaskSettingEnabledDefault,
            true,
        )

        agentIconRepository.start()

        assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_enabled_repositorySettingValueTrue() = kosmos.runTest {
        enableAgentIconSetting()

        assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_disabled_repositorySettingValueFalse() = kosmos.runTest {
        disableAgentIconSetting()

        assertThat(agentIconRepository.isAgentIconSettingEnabled).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_enabledAfterRepositoryStarts_repositorySettingValueTrue() =
        kosmos.runTest {
            disableAgentIconSetting()

            fakeSettings.putIntForUser(
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                1,
                userRepository.getSelectedUserInfo().id,
            )

            assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_putForUserCurrent_repositorySettingValueTrue() = kosmos.runTest {
        disableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().id

        fakeSettings.putIntForUser(Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED, 1, user)

        assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_user1Disabled_user2Enabled_valueReflectsCurrentUserSettings() =
        kosmos.runTest {
            val defaultUser = fakeUserRepository.asDefaultUser().userHandle
            val mainUserId = fakeUserRepository.mainUserId

            // defaultUser has setting disabled.
            fakeSettings.putIntForUser(
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                0,
                defaultUser.identifier,
            )
            agentIconRepository.start()

            assertThat(agentIconRepository.isAgentIconSettingEnabled).isFalse()

            // Main user has setting enabled.
            fakeSettings.putIntForUser(Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED, 1, mainUserId)

            assertThat(agentIconRepository.isAgentIconSettingEnabled).isFalse()

            fakeUserRepository.asMainUser()

            assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
        }
}
