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

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.iconSceneRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class IconSceneRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { iconSceneRepository }

    @Test
    fun updateAgentIconBounds_addsNewBounds() =
        kosmos.runTest {
            val bounds = Rect(0, 0, 100, 100)

            underTest.updateAgentIconBounds(displayId = 0, bounds = bounds)

            assertThat(underTest.iconBounds).isEqualTo(mapOf(0 to bounds))
        }

    @Test
    fun updateAgentIconBounds_updatesExistingBounds() =
        kosmos.runTest {
            val initialBounds = Rect(0, 0, 100, 100)
            val updatedBounds = Rect(10, 20, 30, 40)
            underTest.updateAgentIconBounds(displayId = 0, bounds = initialBounds)

            underTest.updateAgentIconBounds(displayId = 0, bounds = updatedBounds)

            assertThat(underTest.iconBounds).isEqualTo(mapOf(0 to updatedBounds))
        }

    @Test
    fun updateAgentIconBounds_multipleDisplays() =
        kosmos.runTest {
            val primaryBounds = Rect(0, 0, 100, 100)
            val secondaryBounds = Rect(200, 200, 300, 300)

            underTest.updateAgentIconBounds(displayId = 0, bounds = primaryBounds)
            underTest.updateAgentIconBounds(displayId = 2, bounds = secondaryBounds)

            assertThat(underTest.iconBounds)
                .isEqualTo(mapOf(0 to primaryBounds, 2 to secondaryBounds))
        }

    @Test
    fun updateAgentIconBounds_nullBounds_removesDisplay() =
        kosmos.runTest {
            val primaryBounds = Rect(0, 0, 100, 100)
            val secondaryBounds = Rect(200, 200, 300, 300)
            underTest.updateAgentIconBounds(displayId = 0, bounds = primaryBounds)
            underTest.updateAgentIconBounds(displayId = 2, bounds = secondaryBounds)

            underTest.updateAgentIconBounds(displayId = 0, bounds = null)

            assertThat(underTest.iconBounds).isEqualTo(mapOf(2 to secondaryBounds))
        }

    @Test
    fun updateAgentIconBounds_nullBoundsForNonExistentDisplay_doesNothing() =
        kosmos.runTest {
            val primaryBounds = Rect(0, 0, 100, 100)
            underTest.updateAgentIconBounds(displayId = 0, bounds = primaryBounds)

            underTest.updateAgentIconBounds(displayId = 2, bounds = null)

            assertThat(underTest.iconBounds).isEqualTo(mapOf(0 to primaryBounds))
        }
}
