/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the \"License\");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an \"AS IS\" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.brightness.dialog.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.brightness.dialog.domain.interactor.brightnessDialogVisibilityInteractor
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class BrightnessDialogViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.brightnessDialogViewModel

    @Before
    fun setUp() {
        kosmos.fakeAccessibilityRepository.setRecommendedTimeout(3.seconds)
        kosmos.shadeTestUtil.setQsExpansion(0f)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun onUserInteraction_isPressed_resetsTimeout() =
        kosmos.runTest {
            val interactor = kosmos.brightnessDialogVisibilityInteractor
            interactor.show(triggeredByBrightnessKey = true, triggerWindowToken = null)

            testScope.testScheduler.advanceTimeBy(2000)
            underTest.onUserInteraction(isPressed = true)

            testScope.testScheduler.advanceTimeBy(2000)
            assertThat(interactor.state)
                .isInstanceOf(BrightnessDialogVisibilityModel.Visible::class.java)

            underTest.onUserInteraction(isPressed = false)
            testScope.testScheduler.advanceTimeBy(3001)
            assertThat(interactor.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }
}
