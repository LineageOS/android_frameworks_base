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

package com.android.systemui.qs.panels.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.desktop.domain.interactor.enableUsingDesktopStatusBar
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.qs.panels.data.repository.defaultQsShadeComponentsRepository
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class QsShadeComponentsInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { qsShadeComponentsInteractor }

    @Test
    @DisableFlags(QsLayoutMode.FLAG_NAME)
    fun qsShadeComponents_flagDisabled_returnsDefaultList() = kosmos.runTest {
        val singleLatest by collectLastValue(underTest.qsSingleShadeComponents)
        val dualLatest by collectLastValue(underTest.qsDualShadeComponents)
        assertThat(singleLatest)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultSingleShadeComponents)
        assertThat(dualLatest)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultDualShadeComponents)
    }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun qsShadeComponents_desktopStatusBarEnabled_returnsDefaultList() = kosmos.runTest {
        enableUsingDesktopStatusBar()

        val isEnabled by collectLastValue(underTest.isLayoutModeEnabled)
        assertThat(isEnabled).isFalse()

        val singleLatest by collectLastValue(underTest.qsSingleShadeComponents)
        val dualLatest by collectLastValue(underTest.qsDualShadeComponents)
        assertThat(singleLatest)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultSingleShadeComponents)
        assertThat(dualLatest)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultDualShadeComponents)
    }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun qsSingleShadeComponents_returnsCorrectDefaultList() = kosmos.runTest {
        val latest by collectLastValue(underTest.qsSingleShadeComponents)
        assertThat(latest)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultSingleShadeComponents)
    }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun qsDualShadeComponents_returnsCorrectDefaultList() = kosmos.runTest {
        val latest by collectLastValue(underTest.qsDualShadeComponents)
        assertThat(latest).isEqualTo(defaultQsShadeComponentsRepository.defaultDualShadeComponents)
    }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun setQsSingleShadeComponents_savesToSharedPrefs() = kosmos.runTest {
        val newComponents = QsShadeComponentOrdering(TILES_GRID, MEDIA, BRIGHTNESS)

        underTest.setQsSingleShadeComponents(newComponents)

        val latest by collectLastValue(qsPreferencesInteractor.qsSingleShadeComponents)
        assertThat(latest).isEqualTo(newComponents)

        // Assert dual shade is unchanged
        val dualShadeLatest by collectLastValue(qsPreferencesInteractor.qsDualShadeComponents)
        assertThat(dualShadeLatest)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultDualShadeComponents)
    }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun setQsDualShadeComponents_savesToSharedPrefs() = kosmos.runTest {
        val newComponents = QsShadeComponentOrdering(TILES_GRID, MEDIA, BRIGHTNESS)

        underTest.setQsDualShadeComponents(newComponents)

        val latest by collectLastValue(qsPreferencesInteractor.qsDualShadeComponents)
        assertThat(latest).isEqualTo(newComponents)

        // Assert single shade is unchanged
        val singleShadeLatest by collectLastValue(qsPreferencesInteractor.qsSingleShadeComponents)
        assertThat(singleShadeLatest)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultSingleShadeComponents)
    }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun resetAllToDefault_resetsBoth() = kosmos.runTest {
        val newComponents = QsShadeComponentOrdering(TILES_GRID, MEDIA, BRIGHTNESS)
        qsPreferencesInteractor.setQsSingleShadeComponents(newComponents)
        qsPreferencesInteractor.setQsDualShadeComponents(newComponents)

        val single by collectLastValue(qsPreferencesInteractor.qsSingleShadeComponents)
        val dual by collectLastValue(qsPreferencesInteractor.qsDualShadeComponents)

        // Assert the change was applied
        assertThat(single).isEqualTo(newComponents)
        assertThat(dual).isEqualTo(newComponents)

        // Reset both shades
        underTest.resetAllToDefault()

        // Assert the change was reverted
        assertThat(single)
            .isEqualTo(defaultQsShadeComponentsRepository.defaultSingleShadeComponents)
        assertThat(dual).isEqualTo(defaultQsShadeComponentsRepository.defaultDualShadeComponents)
    }
}
