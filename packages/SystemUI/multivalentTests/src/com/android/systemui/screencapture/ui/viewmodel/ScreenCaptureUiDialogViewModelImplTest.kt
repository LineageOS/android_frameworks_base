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

package com.android.systemui.screencapture.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.screencapture.common.domain.interactor.screenCaptureMarkupInteractor
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.common.shared.model.screenCaptureUiParameters
import com.android.systemui.screencapture.data.repository.fakeScreenCaptureDeviceStateRepository
import com.android.systemui.screencapture.domain.interactor.screenCaptureUiInteractor
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureUiDialogViewModelImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val underTest by lazy {
        kosmos.screenCaptureUiDialogViewModelFactory.create(ScreenCaptureType.RECORD)
    }

    @Test
    fun initialState_isNotDismissed_andInvisible() = kosmos.runTest {
        assertThat(underTest.isDismissed).isFalse()
        assertThat(underTest.visibleTransitionState.targetState)
            .isEqualTo(ScreenCaptureUiDialogVisibilityState.invisible)
    }

    @Test
    fun isLargeScreen_reflectsDeviceStateRepository() = kosmos.runTest {
        underTest.activateIn(testScope)

        kosmos.fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)
        assertThat(underTest.isLargeScreen).isTrue()

        kosmos.fakeScreenCaptureDeviceStateRepository.setLargeScreen(false)
        assertThat(underTest.isLargeScreen).isFalse()
    }

    @Test
    fun onActivated_toolbarVisibilityUpdatesFromUiState() = kosmos.runTest {
        underTest.activateIn(testScope)

        kosmos.screenCaptureUiInteractor.show(kosmos.screenCaptureUiParameters)
        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isTrue()

        kosmos.screenCaptureUiInteractor.hide(ScreenCaptureType.RECORD)
        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isFalse()
    }

    @Test
    fun onActivated_overlayVisibilityUpdatesFromOverlayInteractor() = kosmos.runTest {
        underTest.activateIn(testScope)

        kosmos.screenCaptureMarkupInteractor.setEnabled(true)
        assertThat(underTest.visibleTransitionState.targetState.shouldShowOverlay).isTrue()

        kosmos.screenCaptureMarkupInteractor.setEnabled(false)
        assertThat(underTest.visibleTransitionState.targetState.shouldShowOverlay).isFalse()
    }

    @Test
    fun show_resetsIsDismissed_andShowsToolbar() = kosmos.runTest {
        underTest.activateIn(testScope)
        underTest.dismiss()
        assertThat(underTest.isDismissed).isTrue()

        underTest.show()

        assertThat(underTest.isDismissed).isFalse()
        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isTrue()
    }

    @Test
    fun dismiss_setsIsDismissed_andHidesToolbar() = kosmos.runTest {
        underTest.activateIn(testScope)
        kosmos.screenCaptureUiInteractor.show(kosmos.screenCaptureUiParameters)
        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isTrue()

        underTest.dismiss()

        assertThat(underTest.isDismissed).isTrue()
        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isFalse()
    }

    @Test
    fun dismissed_ignoresStateUpdatesUntilShown() = kosmos.runTest {
        underTest.activateIn(testScope)
        underTest.dismiss()

        kosmos.screenCaptureUiInteractor.show(kosmos.screenCaptureUiParameters)
        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isFalse()

        kosmos.screenCaptureMarkupInteractor.setEnabled(true)
        assertThat(underTest.visibleTransitionState.targetState.shouldShowOverlay).isFalse()

        underTest.show()
        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isTrue()
    }

    @Test
    fun uiStateForDifferentType_ignored() = kosmos.runTest {
        underTest.activateIn(testScope)

        kosmos.screenCaptureUiInteractor.show(ScreenCaptureUiParameters.Cast)

        assertThat(underTest.visibleTransitionState.targetState.shouldShowToolbar).isFalse()
    }
}
