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

package com.android.systemui.fold.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.window.layout.FoldingFeature
import com.android.systemui.SysuiTestCase
import com.android.systemui.fold.domain.interactor.foldPostureInteractor
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.android.systemui.window.layout.FakeWindowInfoTracker.Companion.createWindowLayoutInfo
import com.android.systemui.window.layout.fakeWindowInfoTrackerFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class FoldPostureViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private lateinit var underTest: FoldPostureViewModel

    @Before
    fun setUp() {
        kosmos.foldPostureInteractor.start()
        underTest = kosmos.foldPostureViewModelFactory.create(context.displayId)
    }

    @Test
    fun foldPosture_whenDefault_returnsFolded() =
        kosmos.runTest {
            assertThat(underTest.foldPosture).isEqualTo(FoldPostureViewModel.FoldPosture.Folded)
        }

    @Test
    fun foldPosture_whenHalfOpenHorizontally_returnsTabletop() =
        kosmos.runTest {
            fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                context,
                createWindowLayoutInfo(
                    state = FoldingFeature.State.HALF_OPENED,
                    orientation = FoldingFeature.Orientation.HORIZONTAL,
                ),
            )
            runCurrent()
            assertThat(underTest.foldPosture).isEqualTo(FoldPostureViewModel.FoldPosture.Tabletop)
        }

    @Test
    fun foldPosture_whenHalfOpenVertically_returnsBook() =
        kosmos.runTest {
            fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                context,
                createWindowLayoutInfo(
                    state = FoldingFeature.State.HALF_OPENED,
                    orientation = FoldingFeature.Orientation.VERTICAL,
                ),
            )
            runCurrent()
            assertThat(underTest.foldPosture).isEqualTo(FoldPostureViewModel.FoldPosture.Book)
        }

    @Test
    fun foldPosture_whenFlatAndNotSeparating_returnsFullyUnfolded() =
        kosmos.runTest {
            fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                context,
                createWindowLayoutInfo(
                    state = FoldingFeature.State.FLAT,
                    orientation = FoldingFeature.Orientation.HORIZONTAL,
                ),
            )
            runCurrent()
            assertThat(underTest.foldPosture)
                .isEqualTo(FoldPostureViewModel.FoldPosture.FullyUnfolded)
        }

    @Test
    fun foldPosture_whenFlatAndSeparatingHorizontally_returnsTabletop() =
        kosmos.runTest {
            fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                context,
                createWindowLayoutInfo(
                    state = FoldingFeature.State.FLAT,
                    isSeparating = true,
                    orientation = FoldingFeature.Orientation.HORIZONTAL,
                ),
            )
            runCurrent()
            assertThat(underTest.foldPosture).isEqualTo(FoldPostureViewModel.FoldPosture.Tabletop)
        }

    @Test
    fun foldPosture_whenFlatAndSeparatingVertically_returnsBook() =
        kosmos.runTest {
            fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                context,
                createWindowLayoutInfo(
                    state = FoldingFeature.State.FLAT,
                    isSeparating = true,
                    orientation = FoldingFeature.Orientation.VERTICAL,
                ),
            )
            runCurrent()
            assertThat(underTest.foldPosture).isEqualTo(FoldPostureViewModel.FoldPosture.Book)
        }
}
