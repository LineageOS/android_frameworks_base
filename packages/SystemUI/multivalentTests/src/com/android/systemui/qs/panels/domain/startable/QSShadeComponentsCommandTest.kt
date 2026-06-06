/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.qs.panels.domain.startable

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.qs.panels.data.repository.defaultQsShadeComponentsRepository
import com.android.systemui.qs.panels.domain.interactor.qsPreferencesInteractor
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.statusbar.commandline.commandRegistry
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
import java.io.StringWriter
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class QSShadeComponentsCommandTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { qsShadeComponentsCommand }

    @Before fun setUp() = kosmos.run { underTest.start() }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun commandRestoreQsShadeComponents_restoresBoth() =
        kosmos.runTest {
            val singleSpecs by collectLastValue(qsPreferencesInteractor.qsSingleShadeComponents)
            val dualSpecs by collectLastValue(qsPreferencesInteractor.qsDualShadeComponents)

            // Change the order for both shades
            val newSingleShadeOrder = QsShadeComponentOrdering(MEDIA, BRIGHTNESS, TILES_GRID)
            qsPreferencesInteractor.setQsSingleShadeComponents(newSingleShadeOrder)
            val newDualShadeOrder = QsShadeComponentOrdering(TILES_GRID, MEDIA, BRIGHTNESS)
            qsPreferencesInteractor.setQsDualShadeComponents(newDualShadeOrder)

            assertThat(singleSpecs).isEqualTo(newSingleShadeOrder)
            assertThat(dualSpecs).isEqualTo(newDualShadeOrder)

            // Then restore
            commandRegistry.onShellCommand(
                PrintWriter(StringWriter()),
                arrayOf(RestoreQsShadeComponentsCommand.COMMAND),
            )

            // Check if both are back to default
            assertThat(singleSpecs)
                .isEqualTo(defaultQsShadeComponentsRepository.defaultSingleShadeComponents)
            assertThat(dualSpecs)
                .isEqualTo(defaultQsShadeComponentsRepository.defaultDualShadeComponents)
        }
}
