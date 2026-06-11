/*
 * Copyright 2023 The Android Open Source Project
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

package com.android.systemui.authentication.data.repository

import android.app.admin.DevicePolicyManager
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.UserInfo
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.security.Flags.FLAG_SECURE_LOCK_DEVICE
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.widget.LockPatternUtils
import com.android.internal.widget.LockPatternUtils.StrongAuthTracker.STRONG_BIOMETRIC_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE
import com.android.keyguard.KeyguardSecurityModel
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.authentication.shared.model.AuthenticationResult
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.coroutines.collectValues
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.securelockdevice.data.repository.fakeSecureLockDeviceRepository
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fake
import com.android.systemui.statusbar.pipeline.mobile.data.repository.mobileConnectionsRepository
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.util.mockito.whenever
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import java.util.function.Function
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.never

@SmallTest
@RunWith(AndroidJUnit4::class)
class AuthenticationRepositoryTest : SysuiTestCase() {

    @Mock private lateinit var lockPatternUtils: LockPatternUtils
    @Mock private lateinit var getSecurityMode: Function<Int, KeyguardSecurityModel.SecurityMode>
    @Mock private lateinit var devicePolicyManager: DevicePolicyManager

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val clock = FakeSystemClock()
    private val userRepository = kosmos.fakeUserRepository
    private val mobileConnectionsRepository = kosmos.mobileConnectionsRepository

    private lateinit var underTest: AuthenticationRepository

    private var currentSecurityMode: KeyguardSecurityModel.SecurityMode =
        KeyguardSecurityModel.SecurityMode.PIN

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        userRepository.setUserInfos(USER_INFOS)
        runBlocking { userRepository.setSelectedUserInfo(USER_INFOS[0]) }
        whenever(getSecurityMode.apply(anyInt())).thenAnswer { currentSecurityMode }

        USER_INFOS.forEach { userInfo ->
            val userHandle = UserHandle.of(userInfo.id)
            context.prepareCreateContextAsUser(
                userHandle,
                object : ContextWrapper(context) {
                    override fun getUserId(): Int = userInfo.id

                    override fun getUser(): UserHandle = userHandle
                },
            )
        }

        underTest =
            AuthenticationRepositoryImpl(
                applicationScope = testScope.backgroundScope,
                backgroundDispatcher = kosmos.testDispatcher,
                clock = clock,
                getSecurityMode = getSecurityMode,
                userRepository = userRepository,
                lockPatternUtils = lockPatternUtils,
                devicePolicyManager = devicePolicyManager,
                broadcastDispatcher = fakeBroadcastDispatcher,
                mobileConnectionsRepository = mobileConnectionsRepository,
                secureLockDeviceRepository = kosmos.fakeSecureLockDeviceRepository,
                tableLogBuffer = logcatTableLogBuffer(kosmos, "sceneFrameworkTableLogBuffer"),
                context = context,
            )
    }

    @Test
    fun authenticationMethod() =
        testScope.runTest {
            val authMethod by collectLastValue(underTest.authenticationMethod)
            runCurrent()
            dispatchBroadcast()
            assertThat(authMethod).isEqualTo(AuthenticationMethodModel.Pin)

            setSecurityModeAndDispatchBroadcast(KeyguardSecurityModel.SecurityMode.Pattern)
            assertThat(authMethod).isEqualTo(AuthenticationMethodModel.Pattern)

            setSecurityModeAndDispatchBroadcast(KeyguardSecurityModel.SecurityMode.None)
            assertThat(authMethod).isEqualTo(AuthenticationMethodModel.None)

            currentSecurityMode = KeyguardSecurityModel.SecurityMode.SimPin
            mobileConnectionsRepository.fake.isAnySimSecure.value = true
            assertThat(authMethod).isEqualTo(AuthenticationMethodModel.Sim)

            setSecurityModeAndDispatchBroadcast(
                KeyguardSecurityModel.SecurityMode.SecureLockDeviceBiometricAuth
            )
            assertThat(authMethod).isEqualTo(AuthenticationMethodModel.Biometric)
        }

    @EnableFlags(FLAG_SECURE_LOCK_DEVICE)
    @Test
    fun authenticationMethod_reEvaluatesOnSecureLockDeviceStateChange() =
        testScope.runTest {
            val authMethod by collectLastValue(underTest.authenticationMethod)
            runCurrent()
            dispatchBroadcast()
            assertThat(authMethod).isEqualTo(AuthenticationMethodModel.Pin)

            currentSecurityMode = KeyguardSecurityModel.SecurityMode.Pattern

            kosmos.fakeSecureLockDeviceRepository.onSecureLockDeviceEnabled()
            runCurrent()

            assertThat(authMethod).isEqualTo(AuthenticationMethodModel.Pattern)
        }

    @Test
    fun isAutoConfirmFeatureEnabled() =
        testScope.runTest {
            whenever(lockPatternUtils.isAutoPinConfirmEnabled(USER_INFOS[0].id)).thenReturn(true)
            whenever(lockPatternUtils.isAutoPinConfirmEnabled(USER_INFOS[1].id)).thenReturn(false)

            val values by collectValues(underTest.isAutoConfirmFeatureEnabled)
            assertThat(values.first()).isFalse()
            assertThat(values.last()).isTrue()

            userRepository.setSelectedUserInfo(USER_INFOS[1])
            assertThat(values.last()).isFalse()
        }

    @Test
    fun isPatternVisible() =
        testScope.runTest {
            whenever(lockPatternUtils.isVisiblePatternEnabled(USER_INFOS[0].id)).thenReturn(false)
            whenever(lockPatternUtils.isVisiblePatternEnabled(USER_INFOS[1].id)).thenReturn(true)

            val values by collectValues(underTest.isPatternVisible)
            assertThat(values.first()).isTrue()
            assertThat(values.last()).isFalse()

            userRepository.setSelectedUserInfo(USER_INFOS[1])
            assertThat(values.last()).isTrue()
        }

    @Test
    fun isPinEnhancedPrivacyEnabled() =
        testScope.runTest {
            whenever(lockPatternUtils.isPinEnhancedPrivacyEnabled(USER_INFOS[0].id))
                .thenReturn(false)
            whenever(lockPatternUtils.isPinEnhancedPrivacyEnabled(USER_INFOS[1].id))
                .thenReturn(true)

            val values by collectValues(underTest.isPinEnhancedPrivacyEnabled)
            assertThat(values.first()).isTrue()
            assertThat(values.last()).isFalse()

            userRepository.setSelectedUserInfo(USER_INFOS[1])
            assertThat(values.last()).isTrue()
        }

    @Test
    fun lockoutEndTime() =
        testScope.runTest {
            val lockoutEnd = clock.elapsedRealtime().milliseconds + 30.seconds
            whenever(lockPatternUtils.getLockoutEndTime(USER_INFOS[0].id))
                .thenReturn(lockoutEnd.toJavaDuration())
            whenever(lockPatternUtils.getLockoutEndTime(USER_INFOS[1].id))
                .thenReturn(0.seconds.toJavaDuration())

            // Switch to a user who is not locked-out.
            userRepository.setSelectedUserInfo(USER_INFOS[1])
            assertThat(underTest.lockoutEndTime).isNull()

            // Switch back to the locked-out user, verify the time is up-to-date.
            userRepository.setSelectedUserInfo(USER_INFOS[0])
            assertThat(underTest.lockoutEndTime).isEqualTo(lockoutEnd)

            // After the lockout expires, null is returned.
            clock.setElapsedRealtime(lockoutEnd)
            assertThat(underTest.lockoutEndTime).isNull()
        }

    private fun FakeSystemClock.setElapsedRealtime(duration: Duration) {
        setElapsedRealtime(duration.inWholeMilliseconds)
    }

    @Test
    fun hasLockoutOccurred() =
        testScope.runTest {
            val hasLockoutOccurred by collectLastValue(underTest.hasLockoutOccurred)
            assertThat(hasLockoutOccurred).isFalse()

            underTest.reportLockoutStarted(1.seconds, userId1)
            assertThat(hasLockoutOccurred).isTrue()

            clock.setElapsedRealtime(clock.elapsedRealtime() + 60.seconds.inWholeMilliseconds)

            underTest.reportAuthenticationAttempt(AuthenticationResult.FAILED, userId1)
            assertThat(hasLockoutOccurred).isTrue()

            underTest.reportAuthenticationAttempt(AuthenticationResult.SUCCEEDED, userId1)
            assertThat(hasLockoutOccurred).isFalse()
        }

    @EnableSceneContainer
    @EnableFlags(FLAG_SECURE_LOCK_DEVICE)
    @Test
    fun doesNotReportUnlock_afterPrimaryAuthInSecureLockDevice() =
        testScope.runTest {
            whenever(lockPatternUtils.getStrongAuthForUser(anyInt()))
                .thenReturn(STRONG_BIOMETRIC_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE)

            underTest.reportAuthenticationAttempt(AuthenticationResult.SUCCEEDED, userId1)
            verify(lockPatternUtils, never()).userPresent(anyInt())
            verify(lockPatternUtils, never()).reportSuccessfulPasswordAttempt(anyInt())
        }

    @Test
    fun reportSuccessfulPasswordAttemptForUser() =
        testScope.runTest {
            for (userId in 0..5) {
                underTest.reportAuthenticationAttempt(AuthenticationResult.SUCCEEDED, userId)
                verify(lockPatternUtils).reportSuccessfulPasswordAttempt(eq(userId))
            }
        }

    @Test
    fun isShowPasswordsTouchEnabled_emitsSafeDefaultFirst() =
        testScope.runTest {
            val values by collectValues(underTest.isShowPasswordsTouchEnabled)
            assertThat(values.first()).isFalse()
        }

    @Test
    fun isShowPasswordsPhysicalEnabled_emitsSafeDefaultFirst() =
        testScope.runTest {
            val values by collectValues(underTest.isShowPasswordsPhysicalEnabled)
            assertThat(values.first()).isFalse()
        }

    private fun setSecurityModeAndDispatchBroadcast(
        securityMode: KeyguardSecurityModel.SecurityMode
    ) {
        currentSecurityMode = securityMode
        dispatchBroadcast()
    }

    private fun dispatchBroadcast() {
        fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(
            context,
            Intent(
                if (android.security.Flags.userLockscreenKnowledgeFactorChangedBroadcast()) {
                    Intent.ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED
                } else {
                    DevicePolicyManager.ACTION_DEVICE_POLICY_MANAGER_STATE_CHANGED
                }
            ),
        )
    }

    companion object {
        private val userId1 = 100

        private val USER_INFOS =
            listOf(
                UserInfo(/* id= */ userId1, /* name= */ "First user", /* flags= */ 0),
                UserInfo(/* id= */ 101, /* name= */ "Second user", /* flags= */ 0),
            )
    }
}
