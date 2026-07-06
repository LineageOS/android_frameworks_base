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

package com.android.systemui.shade

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.data.repository.dualShadeEducationRepository
import com.android.systemui.shade.DualShadeEducationCommand.Companion.COMMAND_ROOT
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.statusbar.commandline.commandRegistry
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.Test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@EnableSceneContainer
@EnableFlags(FLAG_DUAL_SHADE)
@RunWith(AndroidJUnit4::class)
class DualShadeEducationCommandTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val Kosmos.underTest: DualShadeEducationCommand by
        Kosmos.Fixture { dualShadeEducationCommand }

    @Before
    fun setUp() {
        with(kosmos) {
            enableDualShade()
            underTest.start()
        }
    }

    @Test
    fun execute_reset_resetsAllFlags() =
        kosmos.runTest {
            with(dualShadeEducationRepository) {
                activateFor(selectedUserId = 0)
                setEverShownNotificationsShade(true)
                setEverShownQuickSettingsShade(true)
                assertThat(impressions.everShownNotificationsShade).isTrue()

                issueCommand("reset")

                assertThat(impressions.everShownNotificationsShade).isFalse()
                assertThat(impressions.everShownQuickSettingsShade).isFalse()
            }
        }

    @Test
    fun execute_status_printsFlags() =
        kosmos.runTest {
            with(dualShadeEducationRepository) {
                activateFor(selectedUserId = 0)
                setEverShownNotificationsShade(true)

                val output = issueCommand("status")

                assertThat(output).contains("everShownNotificationsShade: true")
                assertThat(output).contains("everShownQuickSettingsShade: false")
            }
        }

    @Test
    fun execute_setShown_updatesFlag() =
        kosmos.runTest {
            with(dualShadeEducationRepository) {
                activateFor(selectedUserId = 0)

                issueCommand("set-shown", "notifications-shade", "true")

                assertThat(impressions.everShownNotificationsShade).isTrue()
            }
        }

    @Test
    fun execute_invalidArgs_printsHelp() =
        kosmos.runTest {
            dualShadeEducationRepository.activateFor(selectedUserId = 0)

            val output = issueCommand("invalid")

            assertThat(output).contains("Usage: adb shell cmd statusbar dual-shade-education")
        }

    private fun issueCommand(vararg args: String): String {
        val stringWriter = StringWriter()
        kosmos.commandRegistry.onShellCommand(
            PrintWriter(stringWriter),
            arrayOf(COMMAND_ROOT, *args),
        )
        return stringWriter.toString()
    }
}
