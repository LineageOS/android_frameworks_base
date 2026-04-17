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

package com.android.systemui.fold.domain.interactor

import android.content.testableContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.window.layout.FoldingFeature
import com.android.systemui.SysuiTestCase
import com.android.systemui.fold.data.repository.foldPostureRepository
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.android.systemui.window.layout.FakeWindowInfoTracker
import com.android.systemui.window.layout.fakeWindowInfoTrackerFactory
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.plus
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class FoldPostureInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val job = Job()
    private val underTest =
        with(kosmos) {
            FoldPostureInteractor(
                context = testableContext,
                displayAwareScope = testScope.backgroundScope + job,
                backgroundContext = backgroundCoroutineContext,
                repository = foldPostureRepository,
                windowInfoTrackerFactory = fakeWindowInfoTrackerFactory,
            )
        }

    @Test
    fun start_keeps_layoutInfo_upToDate() =
        kosmos.runTest {
            val layoutInfo1 =
                FakeWindowInfoTracker.createWindowLayoutInfo(
                        orientation = FoldingFeature.Orientation.HORIZONTAL
                    )
                    .also {
                        fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                            context = testableContext,
                            layoutInfo = it,
                        )
                    }
            assertThat(underTest.layoutInfo).isNull()

            underTest.start()
            runCurrent()
            assertThat(underTest.layoutInfo).isEqualTo(layoutInfo1)

            val layoutInfo2 =
                FakeWindowInfoTracker.createWindowLayoutInfo(
                        orientation = FoldingFeature.Orientation.VERTICAL
                    )
                    .also {
                        fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                            context = testableContext,
                            layoutInfo = it,
                        )
                    }
            runCurrent()
            assertThat(underTest.layoutInfo).isEqualTo(layoutInfo2)
        }

    @Test
    fun stop_layoutInfo_noLongerUpdates() =
        kosmos.runTest {
            val layoutInfo1 =
                FakeWindowInfoTracker.createWindowLayoutInfo(
                        orientation = FoldingFeature.Orientation.HORIZONTAL
                    )
                    .also {
                        fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                            context = testableContext,
                            layoutInfo = it,
                        )
                    }
            assertThat(underTest.layoutInfo).isNull()
            underTest.start()
            runCurrent()
            assertThat(underTest.layoutInfo).isEqualTo(layoutInfo1)

            job.cancelAndJoin()
            runCurrent()

            FakeWindowInfoTracker.createWindowLayoutInfo(
                    orientation = FoldingFeature.Orientation.VERTICAL
                )
                .also {
                    fakeWindowInfoTrackerFactory.setWindowLayoutInfo(
                        context = testableContext,
                        layoutInfo = it,
                    )
                }
            runCurrent()
            assertThat(underTest.layoutInfo).isEqualTo(layoutInfo1)
        }
}
