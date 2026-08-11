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
import android.os.DeadObjectException
import android.platform.test.flag.junit.FlagsParameterization
import androidx.test.filters.SmallTest
import com.android.internal.policy.IKeyguardDismissCallback
import com.android.internal.policy.IKeyguardStateCallback
import com.android.systemui.Flags.FLAG_KEYGUARD_STATE_CALLBACK_STARTABLE_REFACTOR
import com.android.systemui.Flags.keyguardStateCallbackStartableRefactor
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeTrustRepository
import com.android.systemui.keyguard.dismissCallbackRegistry
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.lockDevice as kosmosLockDevice
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.data.repository.unlockDevice as kosmosUnlockDevice
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fakeMobileConnectionsRepository
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@EnableSceneContainer
class KeyguardStateCallbackStartableTest(flags: FlagsParameterization) : SysuiTestCase() {

    companion object {
        private val selectedUser = UserInfo(/* id= */ 100, /* name= */ "First user", /* flags= */ 0)

        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf(
                FLAG_KEYGUARD_STATE_CALLBACK_STARTABLE_REFACTOR
            )
        }
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val underTest = kosmos.keyguardStateCallbackStartable

    @Test
    fun addCallback_hydratesAllWithCurrentState() = kosmos.runTest {
        val testState = setUpTest()
        val callback = FakeKeyguardStateCallback()

        underTest.addCallback(callback)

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
    fun hydrateKeyguardShowingState() = kosmos.runTest {
        setUpTest(isKeyguardShowing = true)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        assertThat(callback.state.isShowing).isTrue()

        unlockDevice()

        assertThat(callback.state.isShowing).isFalse()
    }

    @Test
    fun hydrateInputRestrictedState() = kosmos.runTest {
        setUpTest(isKeyguardShowing = true)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        assertThat(callback.state.isInputRestricted).isTrue()

        unlockDevice()

        assertThat(callback.state.isInputRestricted).isFalse()
    }

    @Test
    fun hydrateSimSecureState() = kosmos.runTest {
        setUpTest(isSimSecure = false)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        assertThat(callback.state.isSimSecure).isFalse()

        fakeMobileConnectionsRepository.isAnySimSecure.value = true

        assertThat(callback.state.isSimSecure).isTrue()
    }

    @Test
    fun notifyWhenTrustChanged() = kosmos.runTest {
        setUpTest(isTrusted = false)
        val callback = FakeKeyguardStateCallback()
        underTest.addCallback(callback)
        assertThat(callback.state.isTrusted).isFalse()

        fakeTrustRepository.setCurrentUserTrusted(true)

        assertThat(callback.state.isTrusted).isTrue()
    }

    @Test
    fun unlockDevice_notifiesDismissSucceeded() = kosmos.runTest {
        setUpTest(isKeyguardShowing = true)
        val dismissCallback = mock<IKeyguardDismissCallback>()
        dismissCallbackRegistry.addCallback(dismissCallback)

        unlockDevice()
        fakeExecutor.runAllReady()

        if (keyguardStateCallbackStartableRefactor()) {
            verify(dismissCallback).onDismissSucceeded()
        } else {
            verify(dismissCallback, never()).onDismissSucceeded()
        }
    }

    @Test
    fun startUnlocked_doesNotNotifyDismissSucceeded() = kosmos.runTest {
        setUpTest(isKeyguardShowing = false)
        val dismissCallback = mock<IKeyguardDismissCallback>()
        dismissCallbackRegistry.addCallback(dismissCallback)

        fakeExecutor.runAllReady()
        verify(dismissCallback, never()).onDismissSucceeded()
    }

    @Test
    fun userSwitchWhileUnlocked_doesNotNotifyDismissSucceeded() = kosmos.runTest {
        setUpTest(isKeyguardShowing = false)
        val dismissCallback = mock<IKeyguardDismissCallback>()
        dismissCallbackRegistry.addCallback(dismissCallback)

        val secondUser = UserInfo(/* id= */ 101, /* name= */ "Second user", /* flags= */ 0)
        fakeUserRepository.setUserInfos(listOf(selectedUser, secondUser))
        fakeUserRepository.setSelectedUserInfo(secondUser)
        fakeExecutor.runAllReady()

        verify(dismissCallback, never()).onDismissSucceeded()
    }

    @Test
    fun remoteException_doesNotThrowOrDisruptOtherCallbacks() = kosmos.runTest {
        setUpTest(isKeyguardShowing = true)
        val failingCallback =
            object : IKeyguardStateCallback.Stub() {
                override fun onShowingStateChanged(isShowing: Boolean, userId: Int) {
                    throw DeadObjectException()
                }

                override fun onInputRestrictedStateChanged(isInputRestricted: Boolean) {}

                override fun onSimSecureStateChanged(isSimSecure: Boolean) {}

                override fun onTrustedChanged(isTrusted: Boolean) {}
            }
        val liveCallback = FakeKeyguardStateCallback()

        underTest.addCallback(failingCallback)
        underTest.addCallback(liveCallback)

        unlockDevice()

        assertThat(liveCallback.state.isShowing).isFalse()
    }

    private suspend fun Kosmos.setUpTest(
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

        fakeUserRepository.setUserInfos(listOf(selectedUser))
        fakeUserRepository.setSelectedUserInfo(selectedUser)

        if (!isInputRestricted) {
            assertWithMessage(
                    "If isInputRestricted is false, isKeyguardShowing must also be false!"
                )
                .that(isKeyguardShowing)
                .isFalse()
        }

        fakeMobileConnectionsRepository.isAnySimSecure.value = isSimSecure
        fakeTrustRepository.setCurrentUserTrusted(isTrusted)

        underTest.start()

        return testState
    }

    private fun Kosmos.lockDevice() {
        kosmosLockDevice()
        setSceneTransition(Idle(Scenes.Lockscreen))
    }

    private fun Kosmos.unlockDevice() {
        kosmosUnlockDevice()
        setSceneTransition(Idle(Scenes.Gone))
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
}
