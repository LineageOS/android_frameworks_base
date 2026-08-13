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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.displayStateRepository
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DisplayAwareHeadlineFormatModelTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { displayAwareHeadlineFormatModel }

    @Test
    fun formatFlow_whenLargeScreen_returnsExpanded() = kosmos.runTest {
        val format by collectLastValue(underTest.formatFlow)
        val repository = displayStateRepository

        repository.setIsWideScreen(true)

        assertThat(format).isEqualTo(HeadlineFormat.EXPANDED)
    }

    @Test
    fun formatFlow_whenNotLargeScreen_returnsCarousel() = kosmos.runTest {
        val format by collectLastValue(underTest.formatFlow)
        val repository = displayStateRepository

        repository.setIsWideScreen(false)

        assertThat(format).isEqualTo(HeadlineFormat.CAROUSEL)
    }

    @Test
    fun formatValue_whenLargeScreen_returnsExpanded() = kosmos.runTest {
        checkNotNull(underTest) // initialize the fixture
        val repository = displayStateRepository

        repository.setIsWideScreen(true)

        assertThat(underTest.formatValue).isEqualTo(HeadlineFormat.EXPANDED)
    }

    @Test
    fun formatValue_whenNotLargeScreen_returnsCarousel() = kosmos.runTest {
        checkNotNull(underTest) // initialize the fixture
        val repository = displayStateRepository

        repository.setIsWideScreen(false)

        assertThat(underTest.formatValue).isEqualTo(HeadlineFormat.CAROUSEL)
    }
}
