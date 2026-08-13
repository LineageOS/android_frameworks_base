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
package com.android.systemui.supervision.ui.viewmodel

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_SUPERVISION_LOCKSCREEN_SCENE
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.FakeAuthenticationRepository
import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.supervision.domain.interactor.supervisionInteractor
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.shared.model.RestrictionMode
import com.android.systemui.supervision.ui.composable.supervisionViewModelFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class SupervisionViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest = kosmos.supervisionViewModelFactory.create()

    @Before
    fun setUp() {
        kosmos.sceneContainerStartable.start()
    }

    @Test
    fun lockMode_exposesInteractorState() {
        // Default is HARD_LOCK
        assertThat(underTest.lockMode).isEqualTo(LockMode.HARD_LOCK)

        // Updates when interactor updates
        kosmos.supervisionInteractor.lockMode = LockMode.SOFT_LOCK
        assertThat(underTest.lockMode).isEqualTo(LockMode.SOFT_LOCK)
    }

    @Test
    fun restrictedMode_exposesInteractorState() {
        // Default is NONE
        assertThat(underTest.restrictedMode).isEqualTo(RestrictionMode.NONE)

        // Updates when interactor updates
        kosmos.supervisionInteractor.restrictionMode = RestrictionMode.DAILY_LIMIT
        assertThat(underTest.restrictedMode).isEqualTo(RestrictionMode.DAILY_LIMIT)
    }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun onUnlockClicked_dismissesRestriction_andAttemptsDeviceEntry() = kosmos.runTest {
        // Setup to start on Lockscreen and set restriction mode
        kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
        kosmos.supervisionInteractor.restrictionMode = RestrictionMode.DAILY_LIMIT
        val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        // Authenticate to dismiss the lockscreen and get to the Supervision scene
        authenticationInteractor.authenticate(FakeAuthenticationRepository.DEFAULT_PIN)

        assertThat(currentScene).isEqualTo(Scenes.Supervision)

        // Click the bonus time button and go to Gone (attemptDeviceEntry)
        underTest.onUnlockClicked()

        assertThat(currentScene).isEqualTo(Scenes.Gone)
        assertThat(kosmos.supervisionInteractor.restrictionMode).isEqualTo(RestrictionMode.NONE)
        assertThat(kosmos.deviceEntryInteractor.isDeviceEntered.value).isTrue()
    }
}
