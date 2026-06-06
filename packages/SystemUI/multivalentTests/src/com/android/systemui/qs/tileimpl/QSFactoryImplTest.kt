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

package com.android.systemui.qs.tileimpl

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.pipeline.shared.QSPipelineFlagsRepository
import com.android.systemui.qs.tiles.base.ui.model.NewQSTileFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations

@RunWith(AndroidJUnit4::class)
@SmallTest
class QSFactoryImplTest : SysuiTestCase() {

    @Mock private lateinit var newFactory: NewQSTileFactory
    @Mock private lateinit var legacyFactory: LegacyQSFactoryImpl
    @Mock private lateinit var featureFlags: QSPipelineFlagsRepository
    @Mock private lateinit var tile: QSTile

    private lateinit var factory: QSFactoryImpl

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        factory = QSFactoryImpl({ newFactory }, legacyFactory, featureFlags)
    }

    @Test
    fun testFlagOn_newFactoryReturnsTile() {
        whenever(featureFlags.tilesEnabled).thenReturn(true)
        whenever(newFactory.createTile("spec")).thenReturn(tile)

        val result = factory.createTile("spec")

        assertThat(result).isEqualTo(tile)
        verify(newFactory).createTile("spec")
        verify(legacyFactory, never()).createTile(anyString())
    }

    @Test
    fun testFlagOn_newFactoryReturnsNull_delegatesToLegacy() {
        whenever(featureFlags.tilesEnabled).thenReturn(true)
        whenever(newFactory.createTile("spec")).thenReturn(null)
        whenever(legacyFactory.createTile("spec")).thenReturn(tile)

        val result = factory.createTile("spec")

        assertThat(result).isEqualTo(tile)
        verify(newFactory).createTile("spec")
        verify(legacyFactory).createTile("spec")
    }

    @Test
    fun testFlagOff_delegatesToLegacy() {
        whenever(featureFlags.tilesEnabled).thenReturn(false)
        whenever(legacyFactory.createTile("spec")).thenReturn(tile)

        val result = factory.createTile("spec")

        assertThat(result).isEqualTo(tile)
        verify(newFactory, never()).createTile(anyString())
        verify(legacyFactory).createTile("spec")
    }
}
