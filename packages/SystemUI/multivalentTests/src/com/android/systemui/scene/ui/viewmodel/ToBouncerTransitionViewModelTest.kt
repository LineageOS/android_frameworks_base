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

package com.android.systemui.scene.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.keyguard.data.repository.fakeDeviceEntryFaceAuthRepository
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class ToBouncerTransitionViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest = kosmos.toBouncerTransitionViewModel

    @Test
    fun shouldDelayBouncerContent_default_false() = kosmos.runTest {
        assertThat(underTest.shouldDelayBouncerContent()).isFalse()
    }

    @Test
    fun shouldDelayBouncerContent_withPassiveAuth_true() = kosmos.runTest {
        fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
        fakeDeviceEntryFaceAuthRepository.canRunFaceAuth.value = true

        assertThat(underTest.shouldDelayBouncerContent()).isTrue()
    }

    @Test
    fun shouldDelayBouncerContent_withUserSwitch_true() = kosmos.runTest {
        fakeUserRepository.setMainUserIsUserSwitching()
        runCurrent()

        assertThat(underTest.shouldDelayBouncerContent()).isTrue()
    }

    @Test
    fun shouldDelayBouncerContainerWithContent_default_true() = kosmos.runTest {
        assertThat(underTest.shouldDelayBouncerContainerWithContent()).isTrue()
    }

    @Test
    fun shouldDelayBouncerContainerWithContent_withUserSwitch_false() = kosmos.runTest {
        fakeUserRepository.setMainUserIsUserSwitching()
        runCurrent()

        assertThat(underTest.shouldDelayBouncerContainerWithContent()).isFalse()
    }

    @Test
    fun awaitShowBouncerContents_noDelay_completesImmediately() = kosmos.runTest {
        val job = testScope.launch { underTest.awaitShowBouncerContents() }

        runCurrent()
        assertThat(job.isCompleted).isTrue()
        job.cancel()
    }

    @Test
    fun awaitShowBouncerContents_withPassiveAuth_delaysCompletion() = kosmos.runTest {
        fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
        fakeDeviceEntryFaceAuthRepository.canRunFaceAuth.value = true

        val job = testScope.launch { underTest.awaitShowBouncerContents() }

        // Face auth delays bouncer content by 500ms.
        runCurrent()
        assertThat(job.isCompleted).isFalse()

        testScope.advanceTimeBy(400)
        runCurrent()
        assertThat(job.isCompleted).isFalse()

        testScope.advanceTimeBy(100)
        runCurrent()
        assertThat(job.isCompleted).isTrue()

        job.cancel()
    }

    @Test
    fun awaitShowBouncerContents_withUserSwitch_waitsForSwitchToComplete() = kosmos.runTest {
        fakeUserRepository.setMainUserIsUserSwitching()
        runCurrent()

        val job = testScope.launch { underTest.awaitShowBouncerContents() }

        // User switching delays bouncer content until it's finished.
        runCurrent()
        assertThat(job.isCompleted).isFalse()

        testScope.advanceTimeBy(1000)
        runCurrent()
        assertThat(job.isCompleted).isFalse()

        fakeUserRepository.completeUserSwitch()
        runCurrent()
        assertThat(job.isCompleted).isTrue()

        job.cancel()
    }
}
