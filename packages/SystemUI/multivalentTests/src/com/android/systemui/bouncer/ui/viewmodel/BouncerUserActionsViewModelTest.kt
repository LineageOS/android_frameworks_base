/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.bouncer.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.Back
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.fakeSceneDataSource
import com.android.systemui.statusbar.policy.data.repository.fakeDeviceProvisioningRepository
import com.android.systemui.testKosmos
import com.android.systemui.truth.containsEntriesExactly
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@OptIn(ExperimentalCoroutinesApi::class)
class BouncerUserActionsViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private lateinit var underTest: BouncerUserActionsViewModel

    @Before
    fun setUp() {
        kosmos.sceneContainerStartable.start()
        underTest = kosmos.bouncerUserActionsViewModel
        underTest.activateIn(testScope)
    }

    private fun prepareState(
        userManagerLogoutEnabled: Boolean,
        currentUserIsUnlocked: Boolean,
        deviceIsProvisioned: Boolean,
    ) {
        kosmos.fakeUserRepository.setUserManagerLogoutEnabled(userManagerLogoutEnabled)
        val currentUserId = kosmos.fakeUserRepository.getSelectedUserInfo().id
        kosmos.fakeUserRepository.setUserUnlocked(
            currentUserId,
            currentUserIsUnlocked,
        )
        kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(deviceIsProvisioned)
    }

    /**
     * Verifies that if the user does not need to sign out on back, the Back action
     * is mapped to hiding the bouncer overlay.
     */
    @Test
    fun actions_whenShouldNotSignOut_containsBack() =
        testScope.runTest {
            prepareState(
                userManagerLogoutEnabled = true,
                currentUserIsUnlocked = true,
                deviceIsProvisioned = true,
            )

            val actions by collectLastValue(underTest.actions)
            kosmos.fakeSceneDataSource.changeScene(Scenes.Lockscreen)
            runCurrent()

            kosmos.fakeSceneDataSource.showOverlay(Overlays.Bouncer)
            runCurrent()

            assertThat(actions)
                .containsEntriesExactly(
                    Back to UserActionResult.HideOverlay(Overlays.Bouncer),
                    Swipe.Down to UserActionResult.HideOverlay(Overlays.Bouncer),
                )
        }

    /**
     * Verifies that if the user needs to sign out on back, both Back and Swipe.Down actions
     * are omitted from the actions map. This prevents swiping down to the lockscreen and allows
     * the UI back handler to intercept back gestures.
     */
    @Test
    fun actions_whenShouldSignOut_isEmpty() =
        testScope.runTest {
            prepareState(
                userManagerLogoutEnabled = true,
                currentUserIsUnlocked = false,
                deviceIsProvisioned = true,
            )

            val actions by collectLastValue(underTest.actions)
            kosmos.fakeSceneDataSource.changeScene(Scenes.Lockscreen)
            runCurrent()

            kosmos.fakeSceneDataSource.showOverlay(Overlays.Bouncer)
            runCurrent()

            assertThat(actions).isEmpty()
        }

    /**
     * Verifies that on non-desktop devices (e.g. phones where logout is disabled), even if the user
     * is locked after a reboot, the Back action is still mapped to hiding the bouncer overlay.
     */
    @Test
    fun actions_whenLogoutDisabledAndLocked_containsBack() =
        testScope.runTest {
            prepareState(
                userManagerLogoutEnabled = false,
                currentUserIsUnlocked = false,
                deviceIsProvisioned = true,
            )

            val actions by collectLastValue(underTest.actions)
            kosmos.fakeSceneDataSource.changeScene(Scenes.Lockscreen)
            runCurrent()

            kosmos.fakeSceneDataSource.showOverlay(Overlays.Bouncer)
            runCurrent()

            assertThat(actions)
                .containsEntriesExactly(
                    Back to UserActionResult.HideOverlay(Overlays.Bouncer),
                    Swipe.Down to UserActionResult.HideOverlay(Overlays.Bouncer),
                )
        }
}
