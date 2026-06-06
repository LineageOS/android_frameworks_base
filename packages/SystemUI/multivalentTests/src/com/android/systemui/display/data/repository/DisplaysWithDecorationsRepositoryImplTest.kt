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

package com.android.systemui.display.data.repository

import android.platform.test.annotations.EnableFlags
import android.view.mockIWindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.repository.fakeCommandQueue
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
class DisplaysWithDecorationsRepositoryImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by
        Kosmos.Fixture {
            DisplaysWithDecorationsRepositoryImpl(
                fakeCommandQueue,
                mockIWindowManager,
                testScope.backgroundScope,
                displayRepository,
            )
        }

    @Test
    fun displayIdsWithSystemDecorations_initialDisplayHasDecorations_containsDisplay() =
        kosmos.runTest {
            displayRepository.addDisplay(displayId = 2)
            whenever(mockIWindowManager.shouldShowSystemDecors(/* displayId= */ 2)).thenReturn(true)

            val displayIdsWithDecors by collectLastValue(underTest.displayIdsWithSystemDecorations)

            assertThat(displayIdsWithDecors).contains(2)
        }

    @Test
    fun displayIdsWithSystemDecorations_initialDisplayHasNoDecorations_doesNotContainDisplay() =
        kosmos.runTest {
            displayRepository.addDisplay(displayId = 2)
            whenever(mockIWindowManager.shouldShowSystemDecors(/* displayId= */ 2))
                .thenReturn(false)

            val displayIdsWithDecors by collectLastValue(underTest.displayIdsWithSystemDecorations)

            assertThat(displayIdsWithDecors).doesNotContain(2)
        }

    @Test
    fun displayIdsWithSystemDecorations_displayAddedToDecorationsButNotDisplayRepository_isEmpty() =
        kosmos.runTest {
            val displayIdsWithDecors by collectLastValue(underTest.displayIdsWithSystemDecorations)

            fakeCommandQueue.doForEachCallback { it.onDisplayAddSystemDecorations(2) }

            assertThat(displayIdsWithDecors).isEmpty()
        }

    @Test
    fun displayIdsWithSystemDecorations_displayAddedToDecorationsAndDisplayRepository_containsDisplay() =
        kosmos.runTest {
            val displayIdsWithDecors by collectLastValue(underTest.displayIdsWithSystemDecorations)

            displayRepository.addDisplay(2)
            fakeCommandQueue.doForEachCallback { it.onDisplayAddSystemDecorations(2) }

            assertThat(displayIdsWithDecors).containsExactly(2)
        }

    @Test
    fun displayIdsWithSystemDecorations_displayRemovedFromDisplayRepository_isEmpty() =
        kosmos.runTest {
            val displayIdsWithDecors by collectLastValue(underTest.displayIdsWithSystemDecorations)

            displayRepository.addDisplay(2)
            fakeCommandQueue.doForEachCallback { it.onDisplayAddSystemDecorations(2) }

            displayRepository.removeDisplay(2)

            assertThat(displayIdsWithDecors).isEmpty()
        }

    @Test
    fun displayIdsWithSystemDecorations_displayRemovedFromDecorations_isEmpty() =
        kosmos.runTest {
            val displayIdsWithDecors by collectLastValue(underTest.displayIdsWithSystemDecorations)

            displayRepository.addDisplay(2)
            fakeCommandQueue.doForEachCallback { it.onDisplayAddSystemDecorations(2) }

            fakeCommandQueue.doForEachCallback { it.onDisplayRemoveSystemDecorations(2) }

            assertThat(displayIdsWithDecors).isEmpty()
        }
}
