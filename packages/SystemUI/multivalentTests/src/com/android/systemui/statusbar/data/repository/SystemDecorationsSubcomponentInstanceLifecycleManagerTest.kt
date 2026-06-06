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

package com.android.systemui.statusbar.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.decor.dagger.SystemDecorationsSubcomponentInstanceLifecycleManager
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class SystemDecorationsSubcomponentInstanceLifecycleManagerTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val Kosmos.underTest by
        Kosmos.Fixture {
            SystemDecorationsSubcomponentInstanceLifecycleManager(
                UNDER_TEST_DISPLAY_ID,
                displayRepository,
                applicationCoroutineScope,
            )
        }

    @Before
    fun addDisplays() = runBlocking {
        kosmos.displayRepository.addDisplay(UNDER_TEST_DISPLAY_ID)
        kosmos.displayRepository.addDisplay(OTHER_DISPLAY_ID)
    }

    @Test
    fun displayIds_allDisplaysHaveSystemDecorations_returnsUnderTestDisplayIdOnly() =
        kosmos.runTest {
            displayRepository.triggerAddDisplaySystemDecorationEvent(UNDER_TEST_DISPLAY_ID)
            displayRepository.triggerAddDisplaySystemDecorationEvent(OTHER_DISPLAY_ID)

            val allowedDisplayIds by collectLastValue(underTest.displayIds)

            assertThat(allowedDisplayIds).containsExactly(UNDER_TEST_DISPLAY_ID)
        }

    @Test
    fun displayIds_underTestDisplayDoesNotHaveDecorations_returnsEmpty() =
        kosmos.runTest {
            displayRepository.triggerRemoveSystemDecorationEvent(UNDER_TEST_DISPLAY_ID)
            displayRepository.triggerAddDisplaySystemDecorationEvent(OTHER_DISPLAY_ID)

            val allowedDisplayIds by collectLastValue(underTest.displayIds)

            assertThat(allowedDisplayIds).isEmpty()
        }

    @Test
    fun displayIds_afterSystemDecorationsAddedEvent_returnsUnderTestDisplayIdOnly() =
        kosmos.runTest {
            displayRepository.triggerRemoveSystemDecorationEvent(UNDER_TEST_DISPLAY_ID)
            displayRepository.triggerRemoveSystemDecorationEvent(OTHER_DISPLAY_ID)

            val allowedDisplayIds by collectLastValue(underTest.displayIds)

            displayRepository.triggerAddDisplaySystemDecorationEvent(UNDER_TEST_DISPLAY_ID)

            assertThat(allowedDisplayIds).containsExactly(UNDER_TEST_DISPLAY_ID)
        }

    @Test
    fun displayIds_afterSystemDecorationsRemovedEvent_returnsEmpty() =
        kosmos.runTest {
            displayRepository.triggerAddDisplaySystemDecorationEvent(UNDER_TEST_DISPLAY_ID)
            displayRepository.triggerAddDisplaySystemDecorationEvent(OTHER_DISPLAY_ID)

            val allowedDisplayIds by collectLastValue(underTest.displayIds)

            displayRepository.triggerRemoveSystemDecorationEvent(UNDER_TEST_DISPLAY_ID)

            assertThat(allowedDisplayIds).isEmpty()
        }

    private companion object {
        const val UNDER_TEST_DISPLAY_ID = 1234
        const val OTHER_DISPLAY_ID = 4321
    }
}
