/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.scene.domain.startable

import android.content.pm.UserInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.policy.IKeyguardStateCallback
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeTrustRepository
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.lockDevice
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.data.repository.unlockDevice
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fakeMobileConnectionsRepository
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class KeyguardStateCallbackStartableTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private val underTest = kosmos.keyguardStateCallbackStartable

    @Test
    fun addCallback_hydratesAllWithCurrentState() = testScope.runTest {
        val testState = setUpTest()
        val callback = FakeKeyguardStateCallback()

        underTest.addCallback(callback)
        runCurrent()

        with(testState) {
            assertThat(callback.state)
                .isEqualTo(
                    FakeKeyguardStateCallback.State(
                        isShowing = isKeyguardShowing,
                        userId = userId,
                        isInputRestricted = isInputRestricted,
                        isSimSecure = isSimSecure,
                        isTrusted = isTrusted,
                    )
                )
        }
    }

    @Test
    fun hydrateKeyguardShowingState() = testScope.runTest {
        setUpTest(isKeyguardShowing = true)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        runCurrent()
        assertThat(callback.state.isShowing).isTrue()

        unlockDevice()
        runCurrent()

        assertThat(callback.state.isShowing).isFalse()
    }

    @Test
    fun hydrateInputRestrictedState() = testScope.runTest {
        setUpTest(isKeyguardShowing = true)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        runCurrent()
        assertThat(callback.state.isInputRestricted).isTrue()

        unlockDevice()
        runCurrent()

        assertThat(callback.state.isInputRestricted).isFalse()
    }

    @Test
    fun hydrateSimSecureState() = testScope.runTest {
        setUpTest(isSimSecure = false)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        runCurrent()
        assertThat(callback.state.isSimSecure).isFalse()

        kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = true
        runCurrent()

        assertThat(callback.state.isSimSecure).isTrue()
    }

    @Test
    fun notifyWhenTrustChanged() = testScope.runTest {
        setUpTest(isTrusted = false)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        runCurrent()
        assertThat(callback.state.isTrusted).isFalse()

        kosmos.fakeTrustRepository.setCurrentUserTrusted(true)
        runCurrent()

        assertThat(callback.state.isTrusted).isTrue()
    }

    private suspend fun TestScope.setUpTest(
        isKeyguardShowing: Boolean = true,
        userId: Int = selectedUser.id,
        isInputRestricted: Boolean = true,
        isSimSecure: Boolean = false,
        isTrusted: Boolean = false,
    ): TestState {
        val testState =
            TestState(
                isKeyguardShowing = isKeyguardShowing,
                userId = userId,
                isInputRestricted = isInputRestricted,
                isSimSecure = isSimSecure,
                isTrusted = isTrusted,
            )

        if (isKeyguardShowing) {
            lockDevice()
        } else {
            unlockDevice()
        }

        kosmos.fakeUserRepository.setUserInfos(listOf(selectedUser))
        kosmos.fakeUserRepository.setSelectedUserInfo(selectedUser)

        if (!isInputRestricted) {
            assertWithMessage(
                    "If isInputRestricted is false, isKeyguardShowing must also be false!"
                )
                .that(isKeyguardShowing)
                .isFalse()
        }

        kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = isSimSecure

        kosmos.fakeTrustRepository.setCurrentUserTrusted(isTrusted)

        runCurrent()

        underTest.start()

        return testState
    }

    private fun lockDevice() {
        kosmos.lockDevice()
        kosmos.setSceneTransition(Idle(Scenes.Lockscreen))
    }

    private fun unlockDevice() {
        kosmos.unlockDevice()
        kosmos.setSceneTransition(Idle(Scenes.Gone))
    }

    private class FakeKeyguardStateCallback : IKeyguardStateCallback.Stub() {
        data class State(
            val isShowing: Boolean = false,
            val userId: Int = -1,
            val isInputRestricted: Boolean = false,
            val isSimSecure: Boolean = false,
            val isTrusted: Boolean = false,
        )

        var state = State()
            private set

        override fun onShowingStateChanged(isShowing: Boolean, userId: Int) {
            state = state.copy(isShowing = isShowing, userId = userId)
        }

        override fun onInputRestrictedStateChanged(isInputRestricted: Boolean) {
            state = state.copy(isInputRestricted = isInputRestricted)
        }

        override fun onSimSecureStateChanged(isSimSecure: Boolean) {
            state = state.copy(isSimSecure = isSimSecure)
        }

        override fun onTrustedChanged(isTrusted: Boolean) {
            state = state.copy(isTrusted = isTrusted)
        }
    }

    private data class TestState(
        val isKeyguardShowing: Boolean,
        val userId: Int,
        val isInputRestricted: Boolean,
        val isSimSecure: Boolean,
        val isTrusted: Boolean,
    )

    companion object {
        private val selectedUser = UserInfo(/* id= */ 100, /* name= */ "First user", /* flags= */ 0)
    }
}
