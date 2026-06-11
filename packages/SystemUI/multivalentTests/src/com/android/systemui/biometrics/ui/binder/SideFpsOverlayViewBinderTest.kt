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

package com.android.systemui.biometrics.ui.binder

import android.testing.TestableLooper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.layoutInflater
import android.view.windowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.airbnb.lottie.LottieAnimationView
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.biometricStatusRepository
import com.android.systemui.biometrics.data.repository.fingerprintPropertyRepository
import com.android.systemui.biometrics.shared.model.AuthenticationReason
import com.android.systemui.biometrics.shared.model.AuthenticationReason.SettingsOperations
import com.android.systemui.biometrics.shared.model.FingerprintSensorType
import com.android.systemui.biometrics.shared.model.SensorStrength
import com.android.systemui.biometrics.updateSfpsIndicatorRequests
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.display.data.repository.displayStateRepository
import com.android.systemui.display.shared.model.DisplayRotation
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.power.data.repository.fakePowerRepository
import com.android.systemui.power.shared.model.WakeSleepReason
import com.android.systemui.power.shared.model.WakefulnessState
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class SideFpsOverlayViewBinderTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    @JvmField @Rule var mockitoRule: MockitoRule = MockitoJUnit.rule()
    @Mock private lateinit var layoutInflater: LayoutInflater
    @Mock private lateinit var sideFpsView: View
    @Mock private lateinit var lottieAnimationView: LottieAnimationView
    @Captor private lateinit var viewCaptor: ArgumentCaptor<View>

    @Before
    fun setup() {
        allowTestableLooperAsMainThread() // repeatWhenAttached requires the main thread
        kosmos.layoutInflater = layoutInflater
        context.addMockSystemService(WindowManager::class.java, kosmos.windowManager)
        whenever(layoutInflater.inflate(R.layout.sidefps_view, null, false)).thenReturn(sideFpsView)
        whenever(sideFpsView.requireViewById<LottieAnimationView>(eq(R.id.sidefps_animation)))
            .thenReturn(lottieAnimationView)
    }

    @Test
    fun verifyIndicatorNotAdded_whenInRearDisplayMode() {
        kosmos.runTest {
            setupTestConfiguration(isInRearDisplayMode = true)
            updateSfpsIndicatorRequests(mContext, primaryBouncerRequest = true)
            verify(windowManager, never()).addView(any(), any())
        }
    }

    @Test
    fun verifyIndicatorNotAdded_whenAsleep() {
        kosmos.runTest {
            setupTestConfiguration(asleep = true)
            updateSfpsIndicatorRequests(mContext, primaryBouncerRequest = true)
            verify(windowManager, never()).addView(any(), any())
        }
    }

    @Test
    fun verifyIndicatorShowAndHide_onPrimaryBouncerShowAndHide() {
        kosmos.runTest {
            setupTestConfiguration(isInRearDisplayMode = false)
            updateSfpsIndicatorRequests(mContext, primaryBouncerRequest = true)
            runCurrent()

            verify(windowManager).addView(any(), any())

            // Hide primary bouncer
            updateSfpsIndicatorRequests(mContext, primaryBouncerRequest = false)
            runCurrent()

            verify(windowManager).removeView(any())
        }
    }

    @Test
    fun verifyDoubleShow_doesNotAddDuplicateView() {
        kosmos.testScope.runTest {
            setupTestConfiguration(isInRearDisplayMode = false)
            updateSfpsIndicatorRequests(kosmos, mContext, primaryBouncerRequest = true)
            runCurrent()

            updateSfpsIndicatorRequests(kosmos, mContext, primaryBouncerRequest = true)
            runCurrent()

            verify(kosmos.windowManager).addView(any(), any())
        }
    }

    @Test
    fun verifyIndicatorShowAndHide_onAlternateBouncerShowAndHide() {
        kosmos.runTest {
            setupTestConfiguration(isInRearDisplayMode = false)
            updateSfpsIndicatorRequests(mContext, alternateBouncerRequest = true)
            runCurrent()

            verify(windowManager).addView(any(), any())
            verify(windowManager).addView(viewCaptor.capture(), any())

            updateSfpsIndicatorRequests(mContext, alternateBouncerRequest = false)
            runCurrent()

            verify(windowManager).removeView(any())
        }
    }

    @Test
    fun verifyIndicatorShownAndHidden_onSystemServerAuthenticationStartedAndStopped() {
        kosmos.runTest {
            setupTestConfiguration(isInRearDisplayMode = false)
            updateSfpsIndicatorRequests(mContext, biometricPromptRequest = true)
            runCurrent()

            verify(windowManager).addView(any(), any())

            // System server authentication stopped
            updateSfpsIndicatorRequests(mContext, biometricPromptRequest = false)
            runCurrent()

            verify(windowManager).removeView(any())
        }
    }

    // On progress bar shown - hide indicator
    // On progress bar hidden - show indicator
    // TODO(b/365182034): update + enable when rest to unlock feature is implemented
    @Ignore("b/365182034")
    @Test
    fun verifyIndicatorProgressBarInteraction() {
        kosmos.runTest {
            // Pre-auth conditions
            setupTestConfiguration(isInRearDisplayMode = false)
            updateSfpsIndicatorRequests(mContext, primaryBouncerRequest = true)
            runCurrent()

            val inOrder = inOrder(windowManager)
            // Verify indicator shown
            inOrder.verify(windowManager).addView(any(), any())

            // Set progress bar visible
            updateSfpsIndicatorRequests(
                mContext,
                primaryBouncerRequest = true,
            ) // , progressBarShowing = true)
            runCurrent()

            // Verify indicator hidden
            inOrder.verify(windowManager).removeView(any())

            // Set progress bar invisible
            updateSfpsIndicatorRequests(
                mContext,
                primaryBouncerRequest = true,
            ) // , progressBarShowing = false)
            runCurrent()

            // Verify indicator shown
            inOrder.verify(windowManager).addView(any(), any())
        }
    }

    @Test
    fun verifyToggleAnimation_onSideFpsIndicatorViewClickedWhileEnrolling() {
        kosmos.runTest {
            biometricStatusRepository.setFingerprintAuthenticationReason(
                AuthenticationReason.SettingsAuthentication(SettingsOperations.ENROLL_ENROLLING)
            )
            setupTestConfiguration(isInRearDisplayMode = false)
            val clickListenerCaptor = ArgumentCaptor.forClass(View.OnClickListener::class.java)
            verify(sideFpsView).setOnClickListener(clickListenerCaptor.capture())
            clickListenerCaptor.value.onClick(sideFpsView)
        }
    }

    private suspend fun Kosmos.setupTestConfiguration(
        isInRearDisplayMode: Boolean = false,
        asleep: Boolean = false,
    ) {
        fingerprintPropertyRepository.setProperties(
            sensorId = 1,
            strength = SensorStrength.STRONG,
            sensorType = FingerprintSensorType.POWER_BUTTON,
            sensorLocations = emptyMap(),
        )

        displayStateRepository.setIsInRearDisplayMode(isInRearDisplayMode)
        displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_0)
        displayRepository.emitDisplayChangeEvent(0)
        fakePowerRepository.updateWakefulness(
            if (asleep) WakefulnessState.ASLEEP else WakefulnessState.AWAKE,
            WakeSleepReason.POWER_BUTTON,
            WakeSleepReason.POWER_BUTTON,
            false,
        )
        sideFpsOverlayViewBinder.start()
        runCurrent()
    }
}
