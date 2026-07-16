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
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconRepository
import com.android.systemui.agenticon.domain.interactor.disableAgentIconSetting
import com.android.systemui.agenticon.domain.interactor.enableAgentIconSetting
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.testKosmosNew
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    @Test
    fun supportsClick_enabled() = kosmos.runTest {
        context.orCreateTestableResources.addOverride(
            R.bool.config_doesAgentTaskFeatureSupportLaunching,
            true,
        )
        assertThat(
                AgentIconRepository(mainResources, fakeSettings, backgroundScope, testDispatcher)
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
                AgentIconRepository(mainResources, fakeSettings, backgroundScope, testDispatcher)
                    .doesAgentIconSupportClicks
            )
            .isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_notSet_repositorySettingValueTrue() = kosmos.runTest {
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

            fakeSettings.putInt(Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED, 1)

            assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_putForUserCurrent_repositorySettingValueTrue() = kosmos.runTest {
        disableAgentIconSetting()

        fakeSettings.putIntForUser(
            Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
            1,
            UserHandle.USER_CURRENT,
        )

        assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconSetting_user1Disabled_user2Enabled_valueReflectsCurrentUserSettings() =
        kosmos.runTest {
            // User 1 has setting disabled.
            fakeSettings.putIntForUser(
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                0,
                UserHandle.USER_CURRENT,
            )
            agentIconRepository.start()

            assertThat(agentIconRepository.isAgentIconSettingEnabled).isFalse()

            // User 2 has setting enabled.
            fakeSettings.putIntForUser(
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                1,
                UserHandle.USER_CURRENT,
            )

            assertThat(agentIconRepository.isAgentIconSettingEnabled).isTrue()
        }
}
