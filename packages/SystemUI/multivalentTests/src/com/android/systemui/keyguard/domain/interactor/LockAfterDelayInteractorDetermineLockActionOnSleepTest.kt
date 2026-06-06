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

package com.android.systemui.keyguard.domain.interactor

import android.content.mockedContext
import android.os.UserHandle
import android.provider.Settings
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.testScope
import com.android.systemui.power.shared.model.WakeSleepReason
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import platform.test.runner.parameterized.Parameter
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@EnableSceneContainer
class LockAfterDelayInteractorDetermineLockActionOnSleepTest : SysuiTestCase() {

    companion object {
        @Parameters(
            name =
                "reason={0}, delay={1}, gesture={2}, instantlyLocks={3}, expectedType={4}, expectedReason={5}"
        )
        @JvmStatic
        fun data() =
            listOf(
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.TIMEOUT,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_AFTER_DELAY,
                    /* expectedReason= */ "screen timeout",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.TIMEOUT,
                    /* delay= */ 0,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "lock instantly",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.POWER_BUTTON,
                    /* delay= */ 2000,
                    /* gesture= */ true,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.DO_NOT_LOCK,
                    /* expectedReason= */ "power button gesture",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.POWER_BUTTON,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ true,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "power button",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.POWER_BUTTON,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_AFTER_DELAY,
                    /* expectedReason= */ "power button",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.POWER_BUTTON,
                    /* delay= */ 0,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "lock instantly",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.POWER_BUTTON,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ false,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "sleep when device wasn't entered",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.SLEEP_BUTTON,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "sleep button",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.FOLD,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "fold",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.LID_CLOSE,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "lid close",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.OTHER,
                    /* delay= */ 2000,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_AFTER_DELAY,
                    /* expectedReason= */ "other sleep reason",
                ),
                arrayOf<Any>(
                    /* reason= */ WakeSleepReason.OTHER,
                    /* delay= */ 0,
                    /* gesture= */ false,
                    /* instantlyLocks= */ false,
                    /* asleepFromPreviouslyEnteredDevice */ true,
                    /* expectedType= */ LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY,
                    /* expectedReason= */ "lock instantly",
                ),
            )
    }

    @JvmField @Parameter(0) var lastSleepReason: WakeSleepReason = WakeSleepReason.OTHER
    @JvmField @Parameter(1) var delayLockSetting: Int = 0
    @JvmField @Parameter(2) var powerButtonLaunchGestureTriggered: Boolean = false
    @JvmField @Parameter(3) var powerButtonInstantlyLocks: Boolean = false
    @JvmField @Parameter(4) var asleepFromPreviouslyEnteredDevice: Boolean = true
    @JvmField
    @Parameter(5)
    var expectedLockType: LockAfterDelayInteractor.LockType =
        LockAfterDelayInteractor.LockType.LOCK_IMMEDIATELY
    @JvmField @Parameter(6) var expectedReasonSubstring: String = ""

    private val kosmos =
        testKosmos().apply {
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            whenever(mockedContext.user).thenReturn(mock<UserHandle>())
        }
    private val testScope = kosmos.testScope
    private val underTest by lazy { kosmos.lockAfterDelayInteractor }
    private val fakeSettings = kosmos.fakeSettings

    @Test
    fun testDetermineLockActionOnSleep() =
        testScope.runTest {
            val user = kosmos.fakeUserRepository.asMainUser()
            fakeSettings.putIntForUser(
                Settings.Secure.LOCK_SCREEN_LOCK_AFTER_TIMEOUT,
                delayLockSetting,
                user.id,
            )
            kosmos.fakeAuthenticationRepository.fakePowerButtonInstantlyLocks =
                powerButtonInstantlyLocks

            runCurrent()

            val action =
                underTest.determineLockActionOnSleep(
                    lastSleepReason = lastSleepReason,
                    powerButtonLaunchGestureTriggered = powerButtonLaunchGestureTriggered,
                    asleepFromPreviouslyEnteredDevice = asleepFromPreviouslyEnteredDevice,
                )

            assertThat(action.type).isEqualTo(expectedLockType)
            assertThat(action.reason).contains(expectedReasonSubstring)
        }
}
