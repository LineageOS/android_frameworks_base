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

package com.android.systemui.statusbar.quickactions.av.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.statusbar.quickactions.av.domain.interactor.fakeAvControlsChipInteractor
import com.android.systemui.statusbar.quickactions.av.shared.model.AvControlsChipModel
import com.android.systemui.statusbar.quickactions.av.shared.model.ScreenShareInfo
import com.android.systemui.statusbar.quickactions.sharescreen.domain.interactor.shareScreenPrivacyIndicatorInteractor
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class PrivacyButtonsViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val testScope = kosmos.testScope

    private val underTest by lazy {
        val viewModel =
            PrivacyButtonsViewModel(
                avControlsChipInteractor = kosmos.fakeAvControlsChipInteractor,
                shareScreenPrivacyIndicatorInteractor = kosmos.shareScreenPrivacyIndicatorInteractor,
            )
        viewModel.activateIn(testScope)
        viewModel
    }

    @Test
    fun buttons_emptyWhenNotScreenSharing() =
        kosmos.runTest {
            kosmos.fakeAvControlsChipInteractor.model.value = AvControlsChipModel()

            assertThat(underTest.buttons).isEmpty()
        }

    @Test
    fun buttons_containsStopShareWhenScreenSharing() =
        kosmos.runTest {
            kosmos.fakeAvControlsChipInteractor.model.value =
                AvControlsChipModel(screenShareInfo = ScreenShareInfo("pkg", "app"))

            val buttons = underTest.buttons
            assertThat(buttons).hasSize(1)
            assertThat(buttons[0].icon).isEqualTo(AvControlsChipViewModel.SHARE_SCREEN_DRAWABLE)

            buttons[0].onClick()
            assertThat(kosmos.fakeMediaProjectionRepository.stopProjectingInvoked).isTrue()
        }
}
