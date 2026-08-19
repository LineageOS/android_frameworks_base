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

package com.android.systemui.agenticon.shared.metrics

import android.app.StatsManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.util.StatsEvent
import android.util.StatsEventTestUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.mockStatsManager
import com.android.os.sysui.SysuiExtensionAtoms
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.repository.agentIconRepository
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.domain.interactor.disableAgentIconSetting
import com.android.systemui.agenticon.domain.interactor.enableAgentIconSetting
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.agentIconLogger
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.shared.system.SysUiStatsLog
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import com.google.protobuf.ExtensionRegistryLite
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconConfigLoggerTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val registry = ExtensionRegistryLite.newInstance()

    private val Kosmos.underTest by Kosmos.Fixture {
        AgentIconConfigLogger(agentIconRepository, mockStatsManager, agentIconLogger, fakeExecutor)
    }

    @Before
    fun setUp() {
        registry.add(SysuiExtensionAtoms.agentIconDeviceConfig)
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onStart_flagOff_doesNothing() = kosmos.runTest {
        underTest.start()
        verify(mockStatsManager, never())
            .setPullAtomCallback(anyOrNull(), anyOrNull(), anyOrNull(), anyOrNull())
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onStart_registersCallback() = kosmos.runTest {
        underTest.start()
        verify(mockStatsManager)
            .setPullAtomCallback(
                eq(SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG),
                anyOrNull(),
                eq(fakeExecutor),
                any(),
            )
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onPullAtom_wrongAtomTag_skips() = kosmos.runTest {
        val data = mutableListOf<StatsEvent>()
        assertThat(underTest.pullAtomCallback.onPullAtom(111, data))
            .isEqualTo(StatsManager.PULL_SKIP)
        assertThat(data).isEmpty()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onPullAtom_featureNotSupported() = kosmos.runTest {
        setAgentIconSupported(false)
        val data = mutableListOf<StatsEvent>()
        assertThat(
                underTest.pullAtomCallback.onPullAtom(SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG, data)
            )
            .isEqualTo(StatsManager.PULL_SUCCESS)
        assertThat(data).hasSize(1)

        val atom = StatsEventTestUtils.convertToAtom(data[0], registry)
        assertThat(atom.hasExtension(SysuiExtensionAtoms.agentIconDeviceConfig)).isTrue()
        assertThat(atom.getExtension(SysuiExtensionAtoms.agentIconDeviceConfig).deviceEligible)
            .isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onPullAtom_featureSupported_assistantNotSupported() = kosmos.runTest {
        setAgentIconSupported(true)
        agentIconInteractor.setDefaultAgentState(null)

        val data = mutableListOf<StatsEvent>()
        assertThat(
                underTest.pullAtomCallback.onPullAtom(SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG, data)
            )
            .isEqualTo(StatsManager.PULL_SUCCESS)
        assertThat(data).hasSize(1)

        val atom = StatsEventTestUtils.convertToAtom(data[0], registry)
        assertThat(atom.hasExtension(SysuiExtensionAtoms.agentIconDeviceConfig)).isTrue()

        val configData = atom.getExtension(SysuiExtensionAtoms.agentIconDeviceConfig)
        assertThat(configData.deviceEligible).isTrue()
        assertThat(configData.supportedByAssistant).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onPullAtom_featureSupported_settingDisabled() = kosmos.runTest {
        setAgentIconSupported(true)
        agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        disableAgentIconSetting()

        val data = mutableListOf<StatsEvent>()
        assertThat(
                underTest.pullAtomCallback.onPullAtom(SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG, data)
            )
            .isEqualTo(StatsManager.PULL_SUCCESS)
        assertThat(data).hasSize(1)

        val atom = StatsEventTestUtils.convertToAtom(data[0], registry)
        assertThat(atom.hasExtension(SysuiExtensionAtoms.agentIconDeviceConfig)).isTrue()

        val configData = atom.getExtension(SysuiExtensionAtoms.agentIconDeviceConfig)
        assertThat(configData.deviceEligible).isTrue()
        assertThat(configData.supportedByAssistant).isTrue()
        assertThat(configData.enabledByUser).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onPullAtom_allEnabled() = kosmos.runTest {
        setAgentIconSupported(true)
        agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        enableAgentIconSetting()

        val data = mutableListOf<StatsEvent>()
        assertThat(
                underTest.pullAtomCallback.onPullAtom(SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG, data)
            )
            .isEqualTo(StatsManager.PULL_SUCCESS)
        assertThat(data).hasSize(1)

        val atom = StatsEventTestUtils.convertToAtom(data[0], registry)
        assertThat(atom.hasExtension(SysuiExtensionAtoms.agentIconDeviceConfig)).isTrue()

        val configData = atom.getExtension(SysuiExtensionAtoms.agentIconDeviceConfig)
        assertThat(configData.deviceEligible).isTrue()
        assertThat(configData.supportedByAssistant).isTrue()
        assertThat(configData.enabledByUser).isTrue()
    }
}
