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

package com.android.systemui.qs.panels.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.Activatable
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.qs.panels.data.repository.defaultQsShadeComponentsRepository
import com.android.systemui.qs.panels.domain.interactor.qsShadeComponentsInteractor
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class QsShadeComponentsViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.sharedQsShadeComponentsInteractor by
        Kosmos.Fixture { qsShadeComponentsInteractor }

    @Before
    fun setUp() =
        kosmos.run {
            qsShadeComponentsViewModelFactory =
                object : QsShadeComponentsViewModel.Factory {
                    override fun create(isDualShade: Boolean): QsShadeComponentsViewModel =
                        QsShadeComponentsViewModelImpl(
                            sharedQsShadeComponentsInteractor,
                            isDualShade,
                        )
                }
        }

    @Test
    @DisableFlags(QsLayoutMode.FLAG_NAME)
    fun qsShadeComponents_flagDisabled_returnsDefaultList() =
        kosmos.runTest {
            val viewModelSingle = qsShadeComponentsViewModelFactory.create(isDualShade = false)
            val viewModelDual = qsShadeComponentsViewModelFactory.create(isDualShade = true)
            (sharedQsShadeComponentsInteractor as Activatable).activateIn(testScope)

            assertThat(viewModelSingle.qsShadeComponents)
                .isEqualTo(defaultQsShadeComponentsRepository.defaultSingleShadeComponents)
            assertThat(viewModelDual.qsShadeComponents)
                .isEqualTo(defaultQsShadeComponentsRepository.defaultDualShadeComponents)
        }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun qsShadeComponents_dualShade_returnsDualComponents() =
        kosmos.runTest {
            val underTest = qsShadeComponentsViewModelFactory.create(isDualShade = true)
            (underTest as Activatable).activateIn(testScope)

            val components = QsShadeComponentOrdering(listOf(TILES_GRID, MEDIA, BRIGHTNESS))
            sharedQsShadeComponentsInteractor.setQsDualShadeComponents(components)

            assertThat(underTest.qsShadeComponents).isEqualTo(components)
        }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun qsShadeComponents_singleShade_returnsSingleComponents() =
        kosmos.runTest {
            val underTest = qsShadeComponentsViewModelFactory.create(isDualShade = false)
            (underTest as Activatable).activateIn(testScope)

            val components = QsShadeComponentOrdering(listOf(TILES_GRID, MEDIA, BRIGHTNESS))
            sharedQsShadeComponentsInteractor.setQsSingleShadeComponents(components)

            assertThat(underTest.qsShadeComponents).isEqualTo(components)
        }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun setQsShadeComponents_dualShade_updatesDualComponents() =
        kosmos.runTest {
            val underTest = qsShadeComponentsViewModelFactory.create(isDualShade = true)
            (underTest as Activatable).activateIn(testScope)

            val components = QsShadeComponentOrdering(listOf(TILES_GRID, MEDIA, BRIGHTNESS))
            underTest.setQsShadeComponents(components)

            assertThat(sharedQsShadeComponentsInteractor.qsDualShadeComponents)
                .isEqualTo(components)
        }

    @Test
    @EnableFlags(QsLayoutMode.FLAG_NAME)
    fun setQsShadeComponents_singleShade_updatesSingleComponents() =
        kosmos.runTest {
            val underTest = qsShadeComponentsViewModelFactory.create(isDualShade = false)
            (underTest as Activatable).activateIn(testScope)

            val components = QsShadeComponentOrdering(listOf(TILES_GRID, MEDIA, BRIGHTNESS))
            underTest.setQsShadeComponents(components)

            assertThat(sharedQsShadeComponentsInteractor.qsSingleShadeComponents)
                .isEqualTo(components)
        }
}
