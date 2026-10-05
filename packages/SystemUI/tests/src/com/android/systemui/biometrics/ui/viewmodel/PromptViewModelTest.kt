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

package com.android.systemui.biometrics.ui.viewmodel

import android.app.ActivityManager.RunningTaskInfo
import android.content.ComponentName
import android.content.applicationContext
import android.content.packageManager
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.NameNotFoundException
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.hardware.biometrics.BiometricFingerprintConstants
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.biometrics.EmbeddedBiometricPrompt
import android.hardware.biometrics.FallbackOption
import android.hardware.biometrics.PromptContentItemBulletedText
import android.hardware.biometrics.PromptContentView
import android.hardware.biometrics.PromptContentViewWithMoreOptionsButton
import android.hardware.biometrics.PromptInfo
import android.hardware.biometrics.PromptVerticalListContentView
import android.hardware.face.FaceSensorPropertiesInternal
import android.hardware.fingerprint.FingerprintSensorProperties
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal
import android.os.UserHandle
import android.os.VibrationAttributes
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceControlViewHost
import android.view.accessibility.accessibilityManager
import androidx.test.filters.SmallTest
import com.android.app.activityTaskManager
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.AuthController
import com.android.systemui.biometrics.Utils.toBitmap
import com.android.systemui.biometrics.authController
import com.android.systemui.biometrics.data.repository.biometricStatusRepository
import com.android.systemui.biometrics.data.repository.fakeFingerprintPropertyRepository
import com.android.systemui.biometrics.domain.interactor.PromptSelectorInteractor
import com.android.systemui.biometrics.domain.interactor.promptSelectorInteractor
import com.android.systemui.biometrics.domain.interactor.udfpsOverlayInteractor
import com.android.systemui.biometrics.extractAuthenticatorTypes
import com.android.systemui.biometrics.faceSensorPropertiesInternal
import com.android.systemui.biometrics.fingerprintSensorPropertiesInternal
import com.android.systemui.biometrics.shared.model.AuthenticationReason
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.BiometricModality
import com.android.systemui.biometrics.shared.model.UdfpsOverlayParams
import com.android.systemui.biometrics.shared.model.toFaceSensorInfo
import com.android.systemui.biometrics.shared.model.toFingerprintSensorInfo
import com.android.systemui.biometrics.shared.model.toSensorStrength
import com.android.systemui.biometrics.shared.model.toSensorType
import com.android.systemui.biometrics.ui.NegativeButtonState
import com.android.systemui.biometrics.ui.PositiveButtonState
import com.android.systemui.biometrics.ui.PromptPosition
import com.android.systemui.biometrics.ui.PromptSize
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.coroutines.collectValues
import com.android.systemui.display.data.repository.displayStateRepository
import com.android.systemui.display.shared.model.DisplayRotation
import com.android.systemui.keyguard.shared.model.AcquiredFingerprintAuthenticationStatus
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.withArgCaptor
import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.InteractionProperties
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.junit.MockitoJUnit
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

private const val USER_ID = 4
private const val WORK_USER_ID = 100
private const val REQUEST_ID = 4L
private const val CHALLENGE = 2L
private const val DELAY = 1000L
private const val OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO = "should.use.activiy.logo"
private const val OP_PACKAGE_NAME_WITH_APP_LOGO = "biometric.testapp"
private const val OP_PACKAGE_NAME_NO_LOGO_INFO = "biometric.testapp.nologoinfo"
private const val OP_PACKAGE_NAME_CAN_NOT_BE_FOUND = "can.not.be.found"

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
internal class PromptViewModelTest(private val testCase: TestCase) : SysuiTestCase() {

    @JvmField @Rule var mockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var authController: AuthController
    @Mock private lateinit var applicationInfoWithIconAndDescription: ApplicationInfo
    @Mock private lateinit var applicationInfoNoIconOrDescription: ApplicationInfo
    @Mock private lateinit var activityInfo: ActivityInfo
    @Mock private lateinit var runningTaskInfo: RunningTaskInfo

    private val defaultLogoIcon = context.getDrawable(R.drawable.ic_android)
    private val defaultLogoIconFromAppInfo = context.getDrawable(R.drawable.ic_gift)
    private val defaultLogoIconFromActivityInfo = context.getDrawable(R.drawable.ic_add)
    private val defaultLogoIconWithBadge = context.getDrawable(R.drawable.ic_alarm)
    private val logoResFromApp = R.drawable.ic_cake
    private val logoDrawableFromAppRes = context.getDrawable(logoResFromApp)
    private val logoBitmapFromApp = Bitmap.createBitmap(400, 400, Bitmap.Config.RGB_565)
    private val defaultLogoDescriptionFromAppInfo = "Test Android App"
    private val defaultLogoDescriptionFromActivityInfo = "Test Coke App"
    private val defaultLogoDescriptionWithBadge = "Work app"
    private val logoDescriptionFromApp = "Test Cake App"

    private val authInteractionProperties =
        InteractionProperties.SoundControlProperties(
            playAudio = false,
            vibrationAttributes =
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK),
        )

    /** Prompt panel size padding */
    private val smallHorizontalGuidelinePadding =
        context.resources.getDimensionPixelSize(
            R.dimen.biometric_prompt_land_small_horizontal_guideline_padding
        )
    private val udfpsHorizontalGuidelinePadding =
        context.resources.getDimensionPixelSize(
            R.dimen.biometric_prompt_two_pane_udfps_horizontal_guideline_padding
        )
    private val udfpsHorizontalShorterGuidelinePadding =
        context.resources.getDimensionPixelSize(
            R.dimen.biometric_prompt_two_pane_udfps_shorter_horizontal_guideline_padding
        )
    private val mediumHorizontalGuidelinePadding =
        context.resources.getDimensionPixelSize(
            R.dimen.biometric_prompt_two_pane_medium_horizontal_guideline_padding
        )
    private val mockFaceIconSize = 200
    private val mockFingerprintIconWidth = 300
    private val mockFingerprintIconHeight = 300

    private val faceIconAuthingDescription =
        R.string.biometric_dialog_face_icon_description_authenticating
    private val faceIconAuthedDescription =
        R.string.biometric_dialog_face_icon_description_authenticated
    private val faceIconConfirmedDescription =
        R.string.biometric_dialog_face_icon_description_confirmed
    private val faceIconIdleDescription = R.string.biometric_dialog_face_icon_description_idle
    private val sfpsFindSensorDescription =
        R.string.security_settings_sfps_enroll_find_sensor_message
    private val udfpsIconDescription = R.string.accessibility_fingerprint_label
    private val faceFailedDescription = R.string.keyguard_face_failed
    private val bpTryAgainDescription = R.string.biometric_dialog_try_again
    private val bpConfirmDescription = R.string.biometric_dialog_confirm
    private val fingerprintIconAuthenticatedDescription =
        R.string.fingerprint_dialog_authenticated_confirmation

    /** Mock [UdfpsOverlayParams] for a test. */
    private fun mockUdfpsOverlayParams(isLandscape: Boolean = false): UdfpsOverlayParams =
        UdfpsOverlayParams(
            sensorBounds = Rect(400, 1600, 600, 1800),
            overlayBounds = Rect(0, 1200, 1000, 2400),
            naturalDisplayWidth = 1000,
            naturalDisplayHeight = 3000,
            scaleFactor = 1f,
            rotation = if (isLandscape) Surface.ROTATION_90 else Surface.ROTATION_0,
        )

    private lateinit var promptContentView: PromptContentView
    private lateinit var promptContentViewWithMoreOptionsButton:
        PromptContentViewWithMoreOptionsButton

    private val kosmos = testKosmos()

    private lateinit var underTest: PromptViewModel

    @Before
    fun setup() {
        setupLogo()
        overrideResource(R.dimen.biometric_dialog_fingerprint_icon_width, mockFingerprintIconWidth)
        overrideResource(
            R.dimen.biometric_dialog_fingerprint_icon_height,
            mockFingerprintIconHeight,
        )
        overrideResource(R.dimen.biometric_dialog_face_icon_size, mockFaceIconSize)

        kosmos.applicationContext = context
        whenever(kosmos.accessibilityManager.getRecommendedTimeoutMillis(anyInt(), anyInt()))
            .thenReturn(BiometricPrompt.HIDE_DIALOG_DELAY)

        if (testCase.fingerprint?.isAnyUdfpsType == true) {
            kosmos.authController = authController
        }

        testCase.fingerprint?.let {
            kosmos.fakeFingerprintPropertyRepository.setProperties(
                it.sensorId,
                it.sensorStrength.toSensorStrength(),
                it.sensorType.toSensorType(),
                it.allLocations.associateBy { sensorLocationInternal ->
                    sensorLocationInternal.displayId
                },
            )
        }

        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_0)
        testCase.fingerprint?.isAnySidefpsType.let {
            kosmos.displayStateRepository.setIsInRearDisplayMode(testCase.isInRearDisplayMode)
        }

        promptContentView =
            PromptVerticalListContentView.Builder()
                .addListItem(PromptContentItemBulletedText("content item 1"))
                .addListItem(PromptContentItemBulletedText("content item 2"), 1)
                .build()

        promptContentViewWithMoreOptionsButton =
            PromptContentViewWithMoreOptionsButton.Builder()
                .setDescription("test")
                .setMoreOptionsButtonListener(kosmos.fakeExecutor) { _, _ -> }
                .build()
        underTest = kosmos.promptViewModel
        underTest.iconViewModel.internal.activateIn(kosmos.testScope)
    }

    private fun setupLogo() {
        // Set up app customized logo
        overrideResource(logoResFromApp, logoDrawableFromAppRes)

        // Set up when activity info should be used
        overrideResource(
            R.array.config_useActivityLogoForBiometricPrompt,
            arrayOf(OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO),
        )
        whenever(kosmos.packageManager.getActivityInfo(any(), anyInt())).thenReturn(activityInfo)
        whenever(kosmos.iconProvider.getIcon(activityInfo))
            .thenReturn(defaultLogoIconFromActivityInfo)
        whenever(activityInfo.loadLabel(kosmos.packageManager))
            .thenReturn(defaultLogoDescriptionFromActivityInfo)

        // Set up when application info should be used for default logo
        whenever(
                kosmos.packageManager.getApplicationInfo(
                    eq(OP_PACKAGE_NAME_WITH_APP_LOGO),
                    anyInt(),
                )
            )
            .thenReturn(applicationInfoWithIconAndDescription)
        whenever(
                kosmos.packageManager.getApplicationInfo(
                    eq(OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO),
                    anyInt(),
                )
            )
            .thenReturn(applicationInfoWithIconAndDescription)
        whenever(kosmos.packageManager.getApplicationIcon(applicationInfoWithIconAndDescription))
            .thenReturn(defaultLogoIconFromAppInfo)
        whenever(kosmos.packageManager.getApplicationLabel(applicationInfoWithIconAndDescription))
            .thenReturn(defaultLogoDescriptionFromAppInfo)

        // Set up when package name cannot but found
        whenever(
                kosmos.packageManager.getApplicationInfo(
                    eq(OP_PACKAGE_NAME_CAN_NOT_BE_FOUND),
                    anyInt(),
                )
            )
            .thenThrow(NameNotFoundException())

        // Set up when no default logo from application info
        whenever(
                kosmos.packageManager.getApplicationInfo(eq(OP_PACKAGE_NAME_NO_LOGO_INFO), anyInt())
            )
            .thenReturn(applicationInfoNoIconOrDescription)
        whenever(kosmos.packageManager.getApplicationIcon(applicationInfoNoIconOrDescription))
            .thenReturn(defaultLogoIcon)
        whenever(kosmos.packageManager.getApplicationLabel(applicationInfoNoIconOrDescription))
            .thenReturn("")

        // Set up work badge
        whenever(kosmos.packageManager.getUserBadgedIcon(any(), eq(UserHandle.of(USER_ID)))).then {
            it.getArgument(0)
        }
        whenever(kosmos.packageManager.getUserBadgedLabel(any(), eq(UserHandle.of(USER_ID)))).then {
            it.getArgument(0)
        }
        whenever(kosmos.packageManager.getUserBadgedIcon(any(), eq(UserHandle.of(WORK_USER_ID))))
            .then { defaultLogoIconWithBadge }
        whenever(kosmos.packageManager.getUserBadgedLabel(any(), eq(UserHandle.of(WORK_USER_ID))))
            .then { defaultLogoDescriptionWithBadge }
        context.setMockPackageManager(kosmos.packageManager)
    }

    @Test
    fun start_idle_and_show_authenticating() =
        runGenericTest(doNotStart = true) {
            var expectedPromptSize =
                if (testCase.shouldStartAsImplicitFlow) PromptSize.SMALL else PromptSize.MEDIUM
            val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
            val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
            val modalities by collectLastValue(kosmos.promptViewModel.modalities)
            val iconAsset by
                collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)
            val shouldAnimateIconView by
                collectLastValue(
                    flow = kosmos.promptViewModel.iconViewModel.internal.shouldAnimateIconView
                )
            val iconContentDescriptionId by
                collectLastValue(kosmos.promptViewModel.iconViewModel.internal.contentDescriptionId)
            val message by collectLastValue(kosmos.promptViewModel.message)
            val size by collectLastValue(kosmos.promptViewModel.size)

            assertThat(authenticating).isFalse()
            assertThat(authenticated?.isNotAuthenticated).isTrue()
            with(modalities ?: throw Exception("missing modalities")) {
                assertThat(hasFace).isEqualTo(testCase.face != null)
                assertThat(hasFingerprint).isEqualTo(testCase.fingerprint != null)
            }

            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(size).isEqualTo(expectedPromptSize)

            val forceExplicitFlow =
                testCase.isCoex && testCase.confirmationRequested ||
                    testCase.authenticatedByFingerprint

            if ((testCase.isCoex && !forceExplicitFlow) || testCase.isFaceOnly) {
                // Face-only or implicit co-ex auth
                assertThat(iconAsset).isEqualTo(R.raw.face_dialog_idle_static)
                assertThat(shouldAnimateIconView).isEqualTo(false)
            }

            if (forceExplicitFlow) {
                expectedPromptSize = PromptSize.MEDIUM
                kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
            }

            val startMessage = "here we go"
            kosmos.promptViewModel.showAuthenticating(startMessage, isRetry = false)
            verifyIconSize(forceExplicitFlow)

            // Icon asset assertions
            if ((testCase.isCoex && !forceExplicitFlow) || testCase.isFaceOnly) {
                // Face-only or implicit co-ex auth
                assertThat(iconAsset).isEqualTo(R.raw.face_dialog_authenticating)
                assertThat(iconContentDescriptionId).isEqualTo(faceIconAuthingDescription)
                assertThat(shouldAnimateIconView).isEqualTo(true)
            } else if ((testCase.isCoex && forceExplicitFlow) || testCase.isFingerprintOnly) {
                // Fingerprint-only or explicit co-ex auth
                if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
                    assertThat(iconAsset).isEqualTo(getSfpsAsset_fingerprintAuthenticating())
                    assertThat(iconContentDescriptionId).isEqualTo(sfpsFindSensorDescription)
                    assertThat(shouldAnimateIconView).isEqualTo(true)
                } else {
                    assertThat(iconAsset)
                        .isEqualTo(R.raw.fingerprint_dialogue_fingerprint_to_error_lottie)
                    assertThat(iconContentDescriptionId).isEqualTo(udfpsIconDescription)
                    assertThat(shouldAnimateIconView).isEqualTo(false)
                }
            }

            assertThat(message).isEqualTo(PromptMessage.Help(startMessage))
            assertThat(authenticating).isTrue()
            assertThat(authenticated?.isNotAuthenticated).isTrue()
            assertThat(size).isEqualTo(expectedPromptSize)
            assertButtonsVisible(cancel = expectedPromptSize != PromptSize.SMALL)
        }

    @Test
    fun start_authenticating_show_and_clear_error() = runGenericTest {
        val iconAsset by collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)
        val iconContentDescriptionId by
            collectLastValue(kosmos.promptViewModel.iconViewModel.internal.contentDescriptionId)
        val shouldAnimateIconView by
            collectLastValue(kosmos.promptViewModel.iconViewModel.internal.shouldAnimateIconView)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val previousIconWasError by
            collectLastValue(kosmos.promptViewModel.iconViewModel.internal.previousIconWasError)

        var forceExplicitFlow =
            testCase.isCoex && testCase.confirmationRequested || testCase.authenticatedByFingerprint
        if (forceExplicitFlow) {
            kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
        }
        verifyIconSize(forceExplicitFlow)

        val errorJob = launch {
            kosmos.promptViewModel.showTemporaryError(
                "so sad",
                messageAfterError = "",
                authenticateAfterError = testCase.isFingerprintOnly || testCase.isCoex,
            )
            forceExplicitFlow = true
            // Usually done by binder
            kosmos.promptViewModel.iconViewModel.internal.setPreviousIconWasError(true)
        }

        assertThat(message?.isError).isEqualTo(true)
        assertThat(message?.message).isEqualTo("so sad")

        // Icon asset assertions
        if (testCase.isFaceOnly) {
            // Face-only auth
            assertThat(iconAsset).isEqualTo(R.raw.face_dialog_dark_to_error)
            assertThat(iconContentDescriptionId).isEqualTo(faceFailedDescription)
            assertThat(shouldAnimateIconView).isEqualTo(true)

            // Clear error, go to idle
            errorJob.join()

            assertThat(iconAsset).isEqualTo(R.raw.face_dialog_error_to_idle)
            assertThat(iconContentDescriptionId).isEqualTo(faceIconIdleDescription)
            assertThat(shouldAnimateIconView).isEqualTo(true)
        } else if ((testCase.isCoex && forceExplicitFlow) || testCase.isFingerprintOnly) {
            // Fingerprint-only or explicit co-ex auth
            if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
                assertThat(iconAsset).isEqualTo(getSfpsAsset_fingerprintToError())
                assertThat(iconContentDescriptionId).isEqualTo(bpTryAgainDescription)
                assertThat(shouldAnimateIconView).isEqualTo(true)
            } else {
                assertThat(iconAsset)
                    .isEqualTo(R.raw.fingerprint_dialogue_fingerprint_to_error_lottie)
                assertThat(iconContentDescriptionId).isEqualTo(bpTryAgainDescription)
                assertThat(shouldAnimateIconView).isEqualTo(true)
            }

            // Clear error, restart authenticating
            errorJob.join()

            if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
                assertThat(iconAsset).isEqualTo(getSfpsAsset_errorToFingerprint())
                assertThat(iconContentDescriptionId).isEqualTo(sfpsFindSensorDescription)
                assertThat(shouldAnimateIconView).isEqualTo(true)
            } else {
                assertThat(iconAsset)
                    .isEqualTo(R.raw.fingerprint_dialogue_error_to_fingerprint_lottie)
                assertThat(iconContentDescriptionId).isEqualTo(udfpsIconDescription)
                assertThat(shouldAnimateIconView).isEqualTo(true)
            }
        }
    }

    @Test
    fun shows_error_to_unlock_or_success() {
        // Face-only auth does not use error -> unlock or error -> success assets
        if (testCase.isFingerprintOnly || testCase.isCoex) {
            runGenericTest {
                // Distinct asset for error -> success only applicable for fingerprint-only /
                // explicit co-ex auth
                val iconAsset by
                    collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)
                val iconContentDescriptionId by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.contentDescriptionId
                    )
                val shouldAnimateIconView by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.shouldAnimateIconView
                    )

                var forceExplicitFlow =
                    testCase.isCoex && testCase.confirmationRequested ||
                        testCase.authenticatedByFingerprint
                if (forceExplicitFlow) {
                    kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
                }
                verifyIconSize(forceExplicitFlow)

                kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
                kosmos.promptViewModel.iconViewModel.internal.setPreviousIconWasError(true)

                kosmos.promptViewModel.showAuthenticated(
                    modality = testCase.authenticatedModality,
                    dismissAfterDelay = DELAY,
                )

                // SFPS test cases
                if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
                    // Covers (1) fingerprint-only (2) co-ex, authenticated by fingerprint
                    if (testCase.authenticatedByFingerprint) {
                        assertThat(iconAsset).isEqualTo(R.raw.biometricprompt_sfps_error_to_success)
                        assertThat(iconContentDescriptionId).isEqualTo(sfpsFindSensorDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    } else { // Covers co-ex, authenticated by face
                        assertThat(iconAsset).isEqualTo(R.raw.biometricprompt_sfps_error_to_unlock)
                        assertThat(iconContentDescriptionId)
                            .isEqualTo(fingerprintIconAuthenticatedDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)

                        // Confirm authentication
                        kosmos.promptViewModel.confirmAuthenticated()

                        assertThat(iconAsset)
                            .isEqualTo(R.raw.biometricprompt_sfps_unlock_to_success)
                        assertThat(iconContentDescriptionId).isEqualTo(udfpsIconDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    }
                } else { // Non-SFPS (UDFPS / rear-FPS) test cases
                    // Covers (1) fingerprint-only (2) co-ex, authenticated by fingerprint
                    if (testCase.authenticatedByFingerprint) {
                        assertThat(iconAsset)
                            .isEqualTo(R.raw.fingerprint_dialogue_error_to_success_lottie)
                        assertThat(iconContentDescriptionId).isEqualTo(udfpsIconDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    } else { //  co-ex, authenticated by face
                        assertThat(iconAsset)
                            .isEqualTo(R.raw.fingerprint_dialogue_error_to_unlock_lottie)
                        assertThat(iconContentDescriptionId).isEqualTo(bpConfirmDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)

                        // Confirm authentication
                        kosmos.promptViewModel.confirmAuthenticated()

                        assertThat(iconAsset)
                            .isEqualTo(
                                R.raw.fingerprint_dialogue_unlocked_to_checkmark_success_lottie
                            )
                        assertThat(iconContentDescriptionId).isEqualTo(udfpsIconDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    }
                }
            }
        }
    }

    @Test
    fun shows_authenticated_no_errors_no_confirmation_required() {
        if (!testCase.confirmationRequested) {
            runGenericTest {
                val iconAsset by
                    collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)
                val iconContentDescriptionId by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.contentDescriptionId
                    )
                val shouldAnimateIconView by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.shouldAnimateIconView
                    )
                val message by collectLastValue(kosmos.promptViewModel.message)
                verifyIconSize()

                kosmos.promptViewModel.showAuthenticated(
                    modality = testCase.authenticatedModality,
                    dismissAfterDelay = DELAY,
                    "TEST",
                )

                if (testCase.isFingerprintOnly) {
                    // Fingerprint icon asset assertions
                    if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
                        assertThat(iconAsset).isEqualTo(getSfpsAsset_fingerprintToSuccess())
                        assertThat(iconContentDescriptionId).isEqualTo(sfpsFindSensorDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    } else {
                        assertThat(iconAsset)
                            .isEqualTo(R.raw.fingerprint_dialogue_fingerprint_to_success_lottie)
                        assertThat(iconContentDescriptionId).isEqualTo(udfpsIconDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    }
                } else if (testCase.isFaceOnly || testCase.isCoex) {
                    // Face icon asset assertions
                    // If co-ex, use implicit flow (explicit flow always requires confirmation)
                    assertThat(iconAsset).isEqualTo(R.raw.face_dialog_dark_to_checkmark)
                    assertThat(iconContentDescriptionId).isEqualTo(faceIconAuthedDescription)
                    assertThat(shouldAnimateIconView).isEqualTo(true)
                    assertThat(message).isEqualTo(PromptMessage.Empty)
                }
            }
        }
    }

    @Test
    fun shows_pending_confirmation() {
        if (testCase.authenticatedByFace && testCase.confirmationRequested) {
            runGenericTest {
                val iconAsset by
                    collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)
                val iconContentDescriptionId by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.contentDescriptionId
                    )
                val shouldAnimateIconView by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.shouldAnimateIconView
                    )

                val forceExplicitFlow = testCase.isCoex && testCase.confirmationRequested
                verifyIconSize(forceExplicitFlow = forceExplicitFlow)

                kosmos.promptViewModel.showAuthenticated(
                    modality = testCase.authenticatedModality,
                    dismissAfterDelay = DELAY,
                )

                if (testCase.isFaceOnly) {
                    assertThat(iconAsset).isEqualTo(R.raw.face_dialog_wink_from_dark)
                    assertThat(iconContentDescriptionId).isEqualTo(faceIconAuthedDescription)
                    assertThat(shouldAnimateIconView).isEqualTo(true)
                } else if (testCase.isCoex) { // explicit flow, confirmation requested
                    if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
                        assertThat(iconAsset).isEqualTo(getSfpsAsset_fingerprintToUnlock())
                        assertThat(iconContentDescriptionId)
                            .isEqualTo(fingerprintIconAuthenticatedDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    } else {
                        assertThat(iconAsset)
                            .isEqualTo(R.raw.fingerprint_dialogue_fingerprint_to_unlock_lottie)
                        assertThat(iconContentDescriptionId).isEqualTo(bpConfirmDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    }
                }
            }
        }
    }

    @Test
    fun shows_authenticated_explicitly_confirmed() {
        if (testCase.authenticatedByFace && testCase.confirmationRequested) {
            runGenericTest {
                val iconAsset by
                    collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)
                val iconContentDescriptionId by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.contentDescriptionId
                    )
                val shouldAnimateIconView by
                    collectLastValue(
                        kosmos.promptViewModel.iconViewModel.internal.shouldAnimateIconView
                    )
                val forceExplicitFlow = testCase.isCoex && testCase.confirmationRequested
                verifyIconSize(forceExplicitFlow = forceExplicitFlow)

                kosmos.promptViewModel.showAuthenticated(
                    modality = testCase.authenticatedModality,
                    dismissAfterDelay = DELAY,
                )

                kosmos.promptViewModel.confirmAuthenticated()

                if (testCase.isFaceOnly) {
                    assertThat(iconAsset).isEqualTo(R.raw.face_dialog_dark_to_checkmark)
                    assertThat(iconContentDescriptionId).isEqualTo(faceIconConfirmedDescription)
                    assertThat(shouldAnimateIconView).isEqualTo(true)
                }

                // explicit flow because confirmation requested
                if (testCase.isCoex) {
                    if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
                        assertThat(iconAsset)
                            .isEqualTo(R.raw.biometricprompt_sfps_unlock_to_success)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    } else {
                        assertThat(iconAsset)
                            .isEqualTo(
                                R.raw.fingerprint_dialogue_unlocked_to_checkmark_success_lottie
                            )
                        assertThat(iconContentDescriptionId).isEqualTo(udfpsIconDescription)
                        assertThat(shouldAnimateIconView).isEqualTo(true)
                    }
                }
            }
        }
    }

    @Test
    fun testSurfacePackageAndLayoutParams_updatesOnSurfacePackageAvailable() = runGenericTest {
        val surfacePackage by collectLastValue(kosmos.promptViewModel.surfacePackage)
        val surfaceViewLayoutParams by
            collectLastValue(kosmos.promptViewModel.surfaceViewLayoutParams)

        assertThat(surfacePackage).isNull()
        assertThat(surfaceViewLayoutParams).isEqualTo(Pair(0, 0))

        val mockPackage = mock(SurfaceControlViewHost.SurfacePackage::class.java)
        kosmos.promptViewModel.onSurfacePackageAvailable(mockPackage, 525, 1080)

        assertThat(surfacePackage).isEqualTo(mockPackage)
        assertThat(surfaceViewLayoutParams).isEqualTo(Pair(525, 1080))
    }

    private fun getSfpsAsset_fingerprintAuthenticating(): Int =
        if (testCase.isInRearDisplayMode) {
            R.raw.biometricprompt_sfps_rear_display_fingerprint_authenticating
        } else {
            R.raw.biometricprompt_sfps_fingerprint_authenticating
        }

    private fun getSfpsAsset_fingerprintToError(): Int =
        if (testCase.isInRearDisplayMode) {
            R.raw.biometricprompt_sfps_rear_display_fingerprint_to_error
        } else {
            R.raw.biometricprompt_sfps_fingerprint_to_error
        }

    private fun getSfpsAsset_fingerprintToUnlock(): Int =
        if (testCase.isInRearDisplayMode) {
            R.raw.biometricprompt_sfps_rear_display_fingerprint_to_unlock
        } else {
            R.raw.biometricprompt_sfps_fingerprint_to_unlock
        }

    private fun getSfpsAsset_errorToFingerprint(): Int =
        if (testCase.isInRearDisplayMode) {
            R.raw.biometricprompt_sfps_rear_display_error_to_fingerprint
        } else {
            R.raw.biometricprompt_sfps_error_to_fingerprint
        }

    private fun getSfpsAsset_fingerprintToSuccess(): Int =
        if (testCase.isInRearDisplayMode) {
            R.raw.biometricprompt_sfps_rear_display_fingerprint_to_success
        } else {
            R.raw.biometricprompt_sfps_fingerprint_to_success
        }

    @Test
    fun shows_authenticated_with_no_errors() = runGenericTest {
        // this case can't happen until fingerprint is started
        // trigger it now since no error has occurred in this test
        val forceError = testCase.isCoex && testCase.authenticatedByFingerprint

        if (forceError) {
            assertThat(kosmos.promptViewModel.fingerprintStartMode.first())
                .isEqualTo(FingerprintStartMode.Pending)
            kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
        }

        showAuthenticated(
            testCase.authenticatedModality,
            testCase.expectConfirmation(atLeastOneFailure = forceError),
        )
    }

    // Verifies expected icon sizes for all modalities
    private fun TestScope.verifyIconSize(forceExplicitFlow: Boolean = false) {
        val iconSize by collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconSize)
        if ((testCase.isCoex && !forceExplicitFlow) || testCase.isFaceOnly) {
            // Face-only or implicit co-ex auth
            assertThat(iconSize).isEqualTo(Pair(mockFaceIconSize, mockFaceIconSize))
        } else if ((testCase.isCoex && forceExplicitFlow) || testCase.isFingerprintOnly) {
            // Fingerprint-only or explicit co-ex auth
            if (testCase.fingerprint?.isAnyUdfpsType == true) {
                val udfpsOverlayParams by
                    collectLastValue(kosmos.promptViewModel.udfpsOverlayParams)
                val expectedUdfpsOverlayParams = mockUdfpsOverlayParams()
                assertThat(udfpsOverlayParams).isEqualTo(expectedUdfpsOverlayParams)

                assertThat(iconSize)
                    .isEqualTo(
                        Pair(
                            expectedUdfpsOverlayParams.sensorBounds.width(),
                            expectedUdfpsOverlayParams.sensorBounds.height(),
                        )
                    )
            } else {
                assertThat(iconSize)
                    .isEqualTo(Pair(mockFingerprintIconWidth, mockFingerprintIconHeight))
            }
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun set_haptic_on_confirm_when_confirmation_required_otherwise_on_authenticated() =
        runGenericTest {
            val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)

            kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 1_000L)

            val hapticsPreConfirm by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
            if (expectConfirmation) {
                assertThat(hapticsPreConfirm).isEqualTo(PromptViewModel.HapticsToPlay.None)
            } else {
                val confirmHaptics =
                    hapticsPreConfirm as PromptViewModel.HapticsToPlay.HapticConstant
                assertThat(confirmHaptics.constant)
                    .isEqualTo(HapticFeedbackConstants.BIOMETRIC_CONFIRM)
                assertThat(confirmHaptics.flag).isNull()
            }

            if (expectConfirmation) {
                kosmos.promptViewModel.confirmAuthenticated()
            }

            val hapticsPostConfirm by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
            val confirmedHaptics =
                hapticsPostConfirm as PromptViewModel.HapticsToPlay.HapticConstant
            assertThat(confirmedHaptics.constant)
                .isEqualTo(HapticFeedbackConstants.BIOMETRIC_CONFIRM)
            assertThat(confirmedHaptics.flag).isNull()
        }

    @Test
    @EnableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun set_msdl_haptic_on_confirm_when_confirmation_required_otherwise_on_authenticated() =
        runGenericTest {
            val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)

            kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 1_000L)

            val hapticsPreConfirm by collectLastValue(kosmos.promptViewModel.hapticsToPlay)

            if (expectConfirmation) {
                assertThat(hapticsPreConfirm).isEqualTo(PromptViewModel.HapticsToPlay.None)
            } else {
                val confirmHaptics = hapticsPreConfirm as PromptViewModel.HapticsToPlay.MSDL
                assertThat(confirmHaptics.token).isEqualTo(MSDLToken.UNLOCK)
                assertThat(confirmHaptics.properties).isEqualTo(authInteractionProperties)
            }

            if (expectConfirmation) {
                kosmos.promptViewModel.confirmAuthenticated()
            }

            val hapticsPostConfirm by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
            val confirmedHaptics = hapticsPostConfirm as PromptViewModel.HapticsToPlay.MSDL
            assertThat(confirmedHaptics.token).isEqualTo(MSDLToken.UNLOCK)
            assertThat(confirmedHaptics.properties).isEqualTo(authInteractionProperties)
        }

    @Test
    @DisableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun playSuccessHaptic_SetsConfirmConstant() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 1_000L)

        if (expectConfirmation) {
            kosmos.promptViewModel.confirmAuthenticated()
        }

        val haptics by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val currentHaptics = haptics as PromptViewModel.HapticsToPlay.HapticConstant
        assertThat(currentHaptics.constant).isEqualTo(HapticFeedbackConstants.BIOMETRIC_CONFIRM)
        assertThat(currentHaptics.flag).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun playSuccessHaptic_SetsUnlockMSDLFeedback() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 1_000L)

        if (expectConfirmation) {
            kosmos.promptViewModel.confirmAuthenticated()
        }

        val haptics by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val currentHaptics = haptics as PromptViewModel.HapticsToPlay.MSDL
        assertThat(currentHaptics.token).isEqualTo(MSDLToken.UNLOCK)
        assertThat(currentHaptics.properties).isEqualTo(authInteractionProperties)
    }

    @Test
    @DisableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun playErrorHaptic_SetsRejectConstant() = runGenericTest {
        kosmos.promptViewModel.showTemporaryError("test", "messageAfterError", false)

        val haptics by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val currentHaptics = haptics as PromptViewModel.HapticsToPlay.HapticConstant
        assertThat(currentHaptics.constant).isEqualTo(HapticFeedbackConstants.BIOMETRIC_REJECT)
        assertThat(currentHaptics.flag).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun playErrorHaptic_SetsFailureMSDLFeedback() = runGenericTest {
        kosmos.promptViewModel.showTemporaryError("test", "messageAfterError", false)

        val haptics by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val currentHaptics = haptics as PromptViewModel.HapticsToPlay.MSDL
        assertThat(currentHaptics.token).isEqualTo(MSDLToken.FAILURE)
        assertThat(currentHaptics.properties).isEqualTo(authInteractionProperties)
    }

    // biometricprompt_sfps_fingerprint_authenticating reused across rotations
    // Other SFPS assets change across rotations, testing authenticated asset
    @Test
    fun sfpsAuthenticatedIconUpdates_onRotation() {
        if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
            runGenericTest {
                val currentIcon by
                    collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)

                kosmos.promptViewModel.showAuthenticated(
                    modality = testCase.authenticatedModality,
                    dismissAfterDelay = DELAY,
                )

                kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_0)
                val iconRotation0 = currentIcon

                kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)
                val iconRotation90 = currentIcon

                kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_180)
                val iconRotation180 = currentIcon

                kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_270)
                val iconRotation270 = currentIcon

                assertThat(iconRotation0).isNotEqualTo(iconRotation90)
                assertThat(iconRotation0).isNotEqualTo(iconRotation180)
                assertThat(iconRotation0).isNotEqualTo(iconRotation270)
                assertThat(iconRotation90).isNotEqualTo(iconRotation180)
                assertThat(iconRotation90).isNotEqualTo(iconRotation270)
                assertThat(iconRotation180).isNotEqualTo(iconRotation270)
            }
        }
    }

    @Test
    fun sfpsIconUpdates_onRearDisplayMode() {
        if (testCase.sensorType == FingerprintSensorProperties.TYPE_POWER_BUTTON) {
            runGenericTest {
                val currentIcon by
                    collectLastValue(kosmos.promptViewModel.iconViewModel.internal.iconAsset)

                kosmos.displayStateRepository.setIsInRearDisplayMode(false)
                val iconNotRearDisplayMode = currentIcon

                kosmos.displayStateRepository.setIsInRearDisplayMode(true)
                val iconRearDisplayMode = currentIcon

                assertThat(iconNotRearDisplayMode).isNotEqualTo(iconRearDisplayMode)
            }
        }
    }

    private suspend fun TestScope.showAuthenticated(
        authenticatedModality: BiometricModality,
        expectConfirmation: Boolean,
    ) {
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val fpStartMode by collectLastValue(kosmos.promptViewModel.fingerprintStartMode)
        val size by collectLastValue(kosmos.promptViewModel.size)

        val authWithSmallPrompt =
            testCase.shouldStartAsImplicitFlow &&
                (fpStartMode == FingerprintStartMode.Pending || testCase.isFaceOnly)
        assertThat(authenticating).isTrue()
        assertThat(authenticated?.isNotAuthenticated).isTrue()
        assertThat(size).isEqualTo(if (authWithSmallPrompt) PromptSize.SMALL else PromptSize.MEDIUM)
        assertButtonsVisible(cancel = !authWithSmallPrompt)

        kosmos.promptViewModel.showAuthenticated(authenticatedModality, DELAY)

        assertThat(authenticated?.isAuthenticated).isTrue()
        assertThat(authenticated?.delay).isEqualTo(DELAY)
        assertThat(authenticated?.needsUserConfirmation).isEqualTo(expectConfirmation)
        assertThat(size)
            .isEqualTo(
                if (authenticatedModality == BiometricModality.Fingerprint || expectConfirmation) {
                    PromptSize.MEDIUM
                } else {
                    PromptSize.SMALL
                }
            )

        assertButtonsVisible(cancel = expectConfirmation, confirm = expectConfirmation)
    }

    @Test
    fun shows_temporary_errors() = runGenericTest {
        val checkAtEnd = suspend { assertButtonsVisible(cancel = true) }

        showTemporaryErrors(restart = false) { checkAtEnd() }
        showTemporaryErrors(restart = false, helpAfterError = "foo") { checkAtEnd() }
        showTemporaryErrors(restart = true) { checkAtEnd() }
    }

    @Test
    @DisableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun set_haptic_on_errors() = runGenericTest {
        kosmos.promptViewModel.showTemporaryError(
            "so sad",
            messageAfterError = "",
            authenticateAfterError = false,
            hapticFeedback = true,
        )

        val hapticsToPlay by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val haptics = hapticsToPlay as PromptViewModel.HapticsToPlay.HapticConstant
        assertThat(haptics.constant).isEqualTo(HapticFeedbackConstants.BIOMETRIC_REJECT)
        assertThat(haptics.flag).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun set_msdl_haptic_on_errors() = runGenericTest {
        kosmos.promptViewModel.showTemporaryError(
            "so sad",
            messageAfterError = "",
            authenticateAfterError = false,
            hapticFeedback = true,
        )

        val hapticsToPlay by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val haptics = hapticsToPlay as PromptViewModel.HapticsToPlay.MSDL
        assertThat(haptics.token).isEqualTo(MSDLToken.FAILURE)
        assertThat(haptics.properties).isEqualTo(authInteractionProperties)
    }

    @Test
    @DisableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun plays_haptic_on_errors_unless_skipped() = runGenericTest {
        kosmos.promptViewModel.showTemporaryError(
            "still sad",
            messageAfterError = "",
            authenticateAfterError = false,
            hapticFeedback = false,
        )

        val hapticsToPlay by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        assertThat(hapticsToPlay).isEqualTo(PromptViewModel.HapticsToPlay.None)
    }

    @Test
    @EnableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun plays_msdl_haptic_on_errors_unless_skipped() = runGenericTest {
        kosmos.promptViewModel.showTemporaryError(
            "still sad",
            messageAfterError = "",
            authenticateAfterError = false,
            hapticFeedback = false,
        )

        val hapticsToPlay by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        assertThat(hapticsToPlay).isEqualTo(PromptViewModel.HapticsToPlay.None)
    }

    @Test
    @DisableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun plays_haptic_on_error_after_auth_when_confirmation_needed() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        kosmos.promptViewModel.showTemporaryError(
            "still sad",
            messageAfterError = "",
            authenticateAfterError = false,
            hapticFeedback = true,
        )

        val hapticsToPlay by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val haptics = hapticsToPlay as PromptViewModel.HapticsToPlay.HapticConstant
        if (expectConfirmation) {
            assertThat(haptics.constant).isEqualTo(HapticFeedbackConstants.BIOMETRIC_REJECT)
            assertThat(haptics.flag).isNull()
        } else {
            assertThat(haptics.constant).isEqualTo(HapticFeedbackConstants.BIOMETRIC_CONFIRM)
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_MSDL_FEEDBACK)
    fun plays_msdl_haptic_on_error_after_auth_when_confirmation_needed() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        kosmos.promptViewModel.showTemporaryError(
            "still sad",
            messageAfterError = "",
            authenticateAfterError = false,
            hapticFeedback = true,
        )

        val hapticsToPlay by collectLastValue(kosmos.promptViewModel.hapticsToPlay)
        val haptics = hapticsToPlay as PromptViewModel.HapticsToPlay.MSDL
        if (expectConfirmation) {
            assertThat(haptics.token).isEqualTo(MSDLToken.FAILURE)
        } else {
            assertThat(haptics.token).isEqualTo(MSDLToken.UNLOCK)
        }
        assertThat(haptics.properties).isEqualTo(authInteractionProperties)
    }

    private suspend fun TestScope.showTemporaryErrors(
        restart: Boolean,
        helpAfterError: String = "",
        block: suspend TestScope.() -> Unit = {},
    ) {
        val errorMessage = "oh no!"
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)
        val size by collectLastValue(kosmos.promptViewModel.size)
        val canTryAgainNow by collectLastValue(kosmos.promptViewModel.canTryAgainNow)

        val errorJob = launch {
            kosmos.promptViewModel.showTemporaryError(
                errorMessage,
                authenticateAfterError = restart,
                messageAfterError = helpAfterError,
            )
        }

        assertThat(size).isEqualTo(PromptSize.MEDIUM)
        assertThat(message).isEqualTo(PromptMessage.Error(errorMessage))
        assertThat(messageVisible).isTrue()

        // temporary error should disappear after a delay
        errorJob.join()
        if (helpAfterError.isNotBlank()) {
            assertThat(message).isEqualTo(PromptMessage.Help(helpAfterError))
            assertThat(messageVisible).isTrue()
        } else {
            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(messageVisible).isFalse()
        }

        assertThat(authenticating).isEqualTo(restart)
        assertThat(authenticated?.isNotAuthenticated).isTrue()
        assertThat(canTryAgainNow).isFalse()

        block()
    }

    @Test
    fun no_errors_or_temporary_help_after_authenticated() = runGenericTest {
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val messageIsShowing by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)
        val canTryAgain by collectLastValue(kosmos.promptViewModel.canTryAgainNow)

        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        val verifyNoError = {
            assertThat(authenticating).isFalse()
            assertThat(authenticated?.isAuthenticated).isTrue()
            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(canTryAgain).isFalse()
        }

        val errorJob = launch {
            kosmos.promptViewModel.showTemporaryError(
                "error",
                messageAfterError = "",
                authenticateAfterError = false,
            )
        }
        verifyNoError()
        errorJob.join()
        verifyNoError()

        val helpJob = launch { kosmos.promptViewModel.showTemporaryHelp("hi") }
        verifyNoError()
        helpJob.join()
        verifyNoError()

        // persistent help is allowed
        val stickyHelpMessage = "blah"
        kosmos.promptViewModel.showHelp(stickyHelpMessage)
        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()
        assertThat(message).isEqualTo(PromptMessage.Help(stickyHelpMessage))
        assertThat(messageIsShowing).isTrue()
    }

    @Test
    fun suppress_temporary_error() = runGenericTest {
        val messages by collectValues(kosmos.promptViewModel.message)

        for (error in listOf("never", "see", "me")) {
            launch {
                kosmos.promptViewModel.showTemporaryError(
                    error,
                    messageAfterError = "or me",
                    authenticateAfterError = false,
                    suppressIf = { _, _ -> true },
                )
            }
        }

        testScheduler.advanceUntilIdle()
        assertThat(messages).containsExactly(PromptMessage.Empty)
    }

    @Test
    fun suppress_temporary_error_when_already_showing_when_requested() =
        suppress_temporary_error_when_already_showing(suppress = true)

    @Test
    fun do_not_suppress_temporary_error_when_already_showing_when_not_requested() =
        suppress_temporary_error_when_already_showing(suppress = false)

    private fun suppress_temporary_error_when_already_showing(suppress: Boolean) = runGenericTest {
        val errors = listOf("woot", "oh yeah", "nope")
        val afterSuffix = "(after)"
        val expectedErrorMessage = if (suppress) errors.first() else errors.last()
        val messages by collectValues(kosmos.promptViewModel.message)

        for (error in errors) {
            launch {
                kosmos.promptViewModel.showTemporaryError(
                    error,
                    messageAfterError = "$error $afterSuffix",
                    authenticateAfterError = false,
                    suppressIf = { currentMessage, _ -> suppress && currentMessage.isError },
                )
            }
        }

        testScheduler.runCurrent()
        assertThat(messages)
            .containsExactly(PromptMessage.Empty, PromptMessage.Error(expectedErrorMessage))
            .inOrder()

        testScheduler.advanceUntilIdle()
        assertThat(messages)
            .containsExactly(
                PromptMessage.Empty,
                PromptMessage.Error(expectedErrorMessage),
                PromptMessage.Help("$expectedErrorMessage $afterSuffix"),
            )
            .inOrder()
    }

    @Test
    fun authenticated_at_most_once_same_modality() = runGenericTest {
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)

        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()

        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()
    }

    @Test
    fun authenticating_cannot_restart_after_authenticated() = runGenericTest {
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)

        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()

        kosmos.promptViewModel.showAuthenticating("again!")

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()
    }

    @Test
    fun confirm_authentication() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)

        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val size by collectLastValue(kosmos.promptViewModel.size)
        val canTryAgain by collectLastValue(kosmos.promptViewModel.canTryAgainNow)

        assertThat(authenticated?.needsUserConfirmation).isEqualTo(expectConfirmation)
        if (expectConfirmation) {
            assertThat(size).isEqualTo(PromptSize.MEDIUM)
            assertButtonsVisible(cancel = true, confirm = true)

            kosmos.promptViewModel.confirmAuthenticated()
            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertButtonsVisible()
        }

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()
        assertThat(canTryAgain).isFalse()
    }

    @Test
    fun second_authentication_acts_as_confirmation() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)

        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val size by collectLastValue(kosmos.promptViewModel.size)
        val canTryAgain by collectLastValue(kosmos.promptViewModel.canTryAgainNow)

        assertThat(authenticated?.needsUserConfirmation).isEqualTo(expectConfirmation)
        if (expectConfirmation) {
            assertThat(size).isEqualTo(PromptSize.MEDIUM)
            assertButtonsVisible(cancel = true, confirm = true)

            if (testCase.modalities.hasSfps) {
                kosmos.promptViewModel.showAuthenticated(BiometricModality.Fingerprint, 0)
                assertThat(message).isEqualTo(PromptMessage.Empty)
                assertButtonsVisible()
            }
        }

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()
        assertThat(canTryAgain).isFalse()
    }

    @Test
    fun auto_confirm_authentication_when_finger_down() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)

        if (testCase.isCoex) {
            kosmos.promptViewModel.onOverlayTouch(obtainMotionEvent(MotionEvent.ACTION_DOWN))
        }
        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val size by collectLastValue(kosmos.promptViewModel.size)
        val canTryAgain by collectLastValue(kosmos.promptViewModel.canTryAgainNow)

        assertThat(authenticating).isFalse()
        assertThat(canTryAgain).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()

        if (expectConfirmation) {
            if (testCase.isFaceOnly) {
                assertThat(size).isEqualTo(PromptSize.MEDIUM)
                assertButtonsVisible(cancel = true, confirm = true)

                kosmos.promptViewModel.confirmAuthenticated()
            } else if (testCase.isCoex) {
                assertThat(authenticated?.isAuthenticatedAndConfirmed).isTrue()
            }
            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertButtonsVisible()
        }
    }

    @Test
    fun cannot_auto_confirm_authentication_when_finger_up() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)

        if (testCase.isCoex) {
            kosmos.promptViewModel.onOverlayTouch(obtainMotionEvent(MotionEvent.ACTION_DOWN))
            kosmos.promptViewModel.onOverlayTouch(obtainMotionEvent(MotionEvent.ACTION_UP))
        }
        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val size by collectLastValue(kosmos.promptViewModel.size)
        val canTryAgain by collectLastValue(kosmos.promptViewModel.canTryAgainNow)

        assertThat(authenticated?.needsUserConfirmation).isEqualTo(expectConfirmation)
        if (expectConfirmation) {
            assertThat(size).isEqualTo(PromptSize.MEDIUM)
            assertButtonsVisible(cancel = true, confirm = true)

            kosmos.promptViewModel.confirmAuthenticated()
            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertButtonsVisible()
        }

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()
        assertThat(canTryAgain).isFalse()
    }

    @Test
    fun cannot_confirm_unless_authenticated() = runGenericTest {
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)

        kosmos.promptViewModel.confirmAuthenticated()
        assertThat(authenticating).isTrue()
        assertThat(authenticated?.isNotAuthenticated).isTrue()

        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)

        // reconfirm should be a no-op
        kosmos.promptViewModel.confirmAuthenticated()
        kosmos.promptViewModel.confirmAuthenticated()

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isNotAuthenticated).isFalse()
    }

    @Test
    fun shows_help_before_authenticated() = runGenericTest {
        val helpMessage = "please help yourself to some cookies"
        val message by collectLastValue(kosmos.promptViewModel.message)
        val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)
        val size by collectLastValue(kosmos.promptViewModel.size)

        kosmos.promptViewModel.showHelp(helpMessage)

        assertThat(size).isEqualTo(PromptSize.MEDIUM)
        assertThat(message).isEqualTo(PromptMessage.Help(helpMessage))
        assertThat(messageVisible).isTrue()

        assertThat(kosmos.promptViewModel.isAuthenticating.first()).isFalse()
        assertThat(kosmos.promptViewModel.isAuthenticated.first().isNotAuthenticated).isTrue()
    }

    @Test
    fun shows_help_after_authenticated() = runGenericTest {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        val helpMessage = "more cookies please"
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)
        val size by collectLastValue(kosmos.promptViewModel.size)
        val confirmationRequired by collectLastValue(kosmos.promptViewModel.isConfirmationRequired)

        if (testCase.isCoex && testCase.authenticatedByFingerprint) {
            kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
        }
        kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)
        kosmos.promptViewModel.showHelp(helpMessage)

        assertThat(size).isEqualTo(PromptSize.MEDIUM)

        assertThat(message).isEqualTo(PromptMessage.Help(helpMessage))
        assertThat(messageVisible).isTrue()
        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isTrue()
        assertThat(authenticated?.needsUserConfirmation).isEqualTo(expectConfirmation)
        assertButtonsVisible(cancel = expectConfirmation, confirm = expectConfirmation)
    }

    @Test
    fun retries_after_failure() = runGenericTest {
        val errorMessage = "bad"
        val helpMessage = "again?"
        val expectTryAgainButton = testCase.isFaceOnly
        val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)
        val message by collectLastValue(kosmos.promptViewModel.message)
        val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)
        val canTryAgain by collectLastValue(kosmos.promptViewModel.canTryAgainNow)

        kosmos.promptViewModel.showAuthenticating("go")
        val errorJob = launch {
            kosmos.promptViewModel.showTemporaryError(
                errorMessage,
                messageAfterError = helpMessage,
                authenticateAfterError = false,
                failedModality = testCase.authenticatedModality,
            )
        }

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isFalse()
        assertThat(message).isEqualTo(PromptMessage.Error(errorMessage))
        assertThat(messageVisible).isTrue()
        assertThat(canTryAgain).isEqualTo(testCase.authenticatedByFace)
        assertButtonsVisible(cancel = true, tryAgain = expectTryAgainButton)

        errorJob.join()

        assertThat(authenticating).isFalse()
        assertThat(authenticated?.isAuthenticated).isFalse()
        assertThat(message).isEqualTo(PromptMessage.Help(helpMessage))
        assertThat(messageVisible).isTrue()
        assertThat(canTryAgain).isEqualTo(testCase.authenticatedByFace)
        assertButtonsVisible(cancel = true, tryAgain = expectTryAgainButton)

        val helpMessage2 = "foo"
        kosmos.promptViewModel.showAuthenticating(helpMessage2, isRetry = true)
        assertThat(authenticating).isTrue()
        assertThat(authenticated?.isAuthenticated).isFalse()
        assertThat(message).isEqualTo(PromptMessage.Help(helpMessage2))
        assertThat(messageVisible).isTrue()
        assertButtonsVisible(cancel = true)
    }

    @Test
    fun switch_to_credential_fallback() = runGenericTest {
        val size by collectLastValue(kosmos.promptViewModel.size)

        // TODO(b/251476085): remove Spaghetti, migrate logic, and update this test
        kosmos.promptViewModel.onSwitchToCredential()

        assertThat(size).isEqualTo(PromptSize.MEDIUM)
    }

    @Test
    fun descriptionOverriddenByVerticalListContentView() =
        runGenericTest(description = "test description", contentView = promptContentView) {
            val contentView by collectLastValue(kosmos.promptViewModel.contentView)
            val description by collectLastValue(kosmos.promptViewModel.description)

            assertThat(description).isEqualTo("")
            assertThat(contentView).isEqualTo(promptContentView)
        }

    @Test
    fun descriptionOverriddenByContentViewWithMoreOptionsButton() =
        runGenericTest(
            description = "test description",
            contentView = promptContentViewWithMoreOptionsButton,
        ) {
            val contentView by collectLastValue(kosmos.promptViewModel.contentView)
            val description by collectLastValue(kosmos.promptViewModel.description)

            assertThat(description).isEqualTo("")
            assertThat(contentView).isEqualTo(promptContentViewWithMoreOptionsButton)
        }

    @Test
    fun descriptionWithoutContentView() =
        runGenericTest(description = "test description") {
            val contentView by collectLastValue(kosmos.promptViewModel.contentView)
            val description by collectLastValue(kosmos.promptViewModel.description)

            assertThat(description).isEqualTo("test description")
            assertThat(contentView).isNull()
        }

    @Test
    fun logo_nullIfPkgNameNotFound() =
        runGenericTest(packageName = OP_PACKAGE_NAME_CAN_NOT_BE_FOUND) {
            val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)
            assertThat(logoInfo).isNotNull()
            assertThat(logoInfo!!.first).isNull()
            assertThat(logoInfo!!.second).isEqualTo("")
        }

    @Test
    fun logo_defaultIsDefault() =
        runGenericTest(packageName = OP_PACKAGE_NAME_NO_LOGO_INFO) {
            val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)
            assertThat(logoInfo).isNotNull()
            assertThat(logoInfo!!.first).isEqualTo(defaultLogoIcon)
            assertThat(logoInfo!!.second).isEqualTo("")
        }

    @Test
    fun logo_defaultFromActivityInfo() =
        runGenericTest(packageName = OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO) {
            val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)

            assertThat(logoInfo).isNotNull()
            // 1. PM.getApplicationInfo(OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO) is set to return
            // applicationInfoWithIconAndDescription with "defaultLogoIconFromAppInfo",
            // 2. iconProvider.getIcon(activityInfo) is set to return
            // "defaultLogoIconFromActivityInfo"
            // For the apps with OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO, 2 should be called instead of 1
            assertThat(logoInfo!!.first).isEqualTo(defaultLogoIconFromActivityInfo)
            // 1. PM.getApplicationInfo(OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO) is set to return
            // applicationInfoWithIconAndDescription with "defaultLogoDescriptionFromAppInfo",
            // 2. activityInfo.loadLabel() is set to return defaultLogoDescriptionFromActivityInfo
            // For the apps with OP_PACKAGE_NAME_WITH_ACTIVITY_LOGO, 2 should be called instead of 1
            assertThat(logoInfo!!.second).isEqualTo(defaultLogoDescriptionFromActivityInfo)
        }

    @Test
    fun logo_defaultFromApplicationInfo() = runGenericTest {
        val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)
        assertThat(logoInfo).isNotNull()
        assertThat(logoInfo!!.first).isEqualTo(defaultLogoIconFromAppInfo)
        assertThat(logoInfo!!.second).isEqualTo(defaultLogoDescriptionFromAppInfo)
    }

    @Test
    fun logo_defaultWithWorkBadge() =
        runGenericTest(userId = WORK_USER_ID) {
            val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)
            assertThat(logoInfo).isNotNull()
            assertThat(logoInfo!!.first).isEqualTo(defaultLogoIconWithBadge)
            // Logo label does not use badge info.
            assertThat(logoInfo!!.second).isEqualTo(defaultLogoDescriptionFromAppInfo)
        }

    @Test
    fun logoRes_setByApp() =
        runGenericTest(logoRes = logoResFromApp) {
            val expectedBitmap = context.getDrawable(logoResFromApp).toBitmap()
            val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)
            assertThat(logoInfo).isNotNull()
            assertThat((logoInfo!!.first as BitmapDrawable).bitmap.sameAs(expectedBitmap)).isTrue()
        }

    @Test
    fun logoBitmap_setByApp() =
        runGenericTest(logoBitmap = logoBitmapFromApp) {
            val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)
            assertThat((logoInfo!!.first as BitmapDrawable).bitmap).isEqualTo(logoBitmapFromApp)
        }

    @Test
    fun logoDescription_setByApp() =
        runGenericTest(logoDescription = logoDescriptionFromApp) {
            val logoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)
            assertThat(logoInfo!!.second).isEqualTo(logoDescriptionFromApp)
        }

    @Test
    fun position_bottom_rotation0() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_0)
        val position by collectLastValue(kosmos.promptViewModel.position)
        assertThat(position).isEqualTo(PromptPosition.Bottom)
    } // TODO(b/335278136): Add test for no sensor landscape

    @Test
    fun position_bottom_largeScreen() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_270)
        kosmos.displayStateRepository.setIsLargeScreen(true)
        val position by collectLastValue(kosmos.promptViewModel.position)
        assertThat(position).isEqualTo(PromptPosition.Bottom)
    }

    @Test
    fun position_center_extraLargeScreen() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_0)
        kosmos.displayStateRepository.setIsExtraLargeScreen(true)
        val position by collectLastValue(kosmos.promptViewModel.position)
        if (testCase.modalities.hasUdfps) {
            assertThat(position).isEqualTo(PromptPosition.Bottom)
        } else {
            assertThat(position).isEqualTo(PromptPosition.Center)
        }
    }

    @Test
    fun position_right_rotation90() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)
        val position by collectLastValue(kosmos.promptViewModel.position)
        assertThat(position).isEqualTo(PromptPosition.Right)
    }

    @Test
    fun position_left_rotation270() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_270)
        val position by collectLastValue(kosmos.promptViewModel.position)
        assertThat(position).isEqualTo(PromptPosition.Left)
    }

    @Test
    fun position_bottom_fallbackShowing_rotation90() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)
        kosmos.promptSelectorInteractor.onSwitchToFallback()
        val position by collectLastValue(kosmos.promptViewModel.position)
        assertThat(position).isEqualTo(PromptPosition.Bottom)
    }

    @Test
    fun position_bottom_fallbackShowing_rotation270() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_270)
        kosmos.promptSelectorInteractor.onSwitchToFallback()
        val position by collectLastValue(kosmos.promptViewModel.position)
        assertThat(position).isEqualTo(PromptPosition.Bottom)
    }

    @Test
    fun position_fallbackShowing_embeddedLandscape_bottomPosition() =
        runGenericTest(isEmbeddedMode = true) {
            kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)
            kosmos.promptSelectorInteractor.onSwitchToFallback()
            val position by collectLastValue(kosmos.promptViewModel.position)
            assertThat(position).isEqualTo(PromptPosition.Bottom)
        }

    @Test
    fun position_top_rotation180() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_180)
        val position by collectLastValue(kosmos.promptViewModel.position)
        if (testCase.modalities.hasUdfps) {
            assertThat(position).isEqualTo(PromptPosition.Top)
        } else {
            assertThat(position).isEqualTo(PromptPosition.Bottom)
        }
    }

    @Test
    fun position_bottom_onePaneLargeScreenLandscape() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)
        kosmos.displayStateRepository.setIsLargeScreen(true)
        val position by collectLastValue(kosmos.promptViewModel.position)
        assertThat(position).isEqualTo(PromptPosition.Bottom)
    }

    @Test
    fun position_center_desktop() =
        runGenericTest(isDesktop = true) {
            val position by collectLastValue(kosmos.promptViewModel.position)
            assertThat(position).isEqualTo(PromptPosition.Center)
        }

    @Test
    fun position_right_desktopTwoPaneLandscape() {
        val maxHeight =
            mContext.resources.getInteger(R.integer.biometric_prompt_desktop_two_pane_max_height)
        val config =
            Configuration(mContext.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenHeightDp = maxHeight - 100
            }
        mContext.resources.updateConfiguration(config, mContext.resources.displayMetrics)

        runGenericTest(isDesktop = true, isLandscape = true) {
            kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)
            val position by collectLastValue(kosmos.promptViewModel.position)
            assertThat(position).isEqualTo(PromptPosition.Right)
        }
    }

    @Test
    fun size_medium_desktop() =
        runGenericTest(isDesktop = true) {
            val size by collectLastValue(kosmos.promptViewModel.size)
            assertThat(size).isEqualTo(PromptSize.MEDIUM)
        }

    @Test
    fun guideline_bottom() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_0)
        val guidelineBounds by collectLastValue(kosmos.promptViewModel.guidelineBounds)
        assertThat(guidelineBounds).isEqualTo(Rect(0, 0, 0, 0))
    } // TODO(b/335278136): Add test for no sensor landscape

    @Test
    fun guideline_right() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)

        val isSmall = testCase.shouldStartAsImplicitFlow
        val guidelineBounds by collectLastValue(kosmos.promptViewModel.guidelineBounds)

        if (isSmall) {
            assertThat(guidelineBounds).isEqualTo(Rect(-smallHorizontalGuidelinePadding, 0, 0, 0))
        } else if (testCase.modalities.hasUdfps) {
            assertThat(guidelineBounds).isEqualTo(Rect(udfpsHorizontalGuidelinePadding, 0, 0, 0))
        } else {
            assertThat(guidelineBounds).isEqualTo(Rect(-mediumHorizontalGuidelinePadding, 0, 0, 0))
        }
    }

    @Test
    fun guideline_right_onlyShortTitle() =
        runGenericTest(subtitle = "") {
            kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_90)

            val isSmall = testCase.shouldStartAsImplicitFlow
            val guidelineBounds by collectLastValue(kosmos.promptViewModel.guidelineBounds)

            if (!isSmall && testCase.modalities.hasUdfps) {
                assertThat(guidelineBounds)
                    .isEqualTo(Rect(-udfpsHorizontalShorterGuidelinePadding, 0, 0, 0))
            }
        }

    @Test
    fun guideline_left() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_270)

        val isSmall = testCase.shouldStartAsImplicitFlow
        val guidelineBounds by collectLastValue(kosmos.promptViewModel.guidelineBounds)

        if (isSmall) {
            assertThat(guidelineBounds).isEqualTo(Rect(0, 0, -smallHorizontalGuidelinePadding, 0))
        } else if (testCase.modalities.hasUdfps) {
            assertThat(guidelineBounds).isEqualTo(Rect(0, 0, udfpsHorizontalGuidelinePadding, 0))
        } else {
            assertThat(guidelineBounds).isEqualTo(Rect(0, 0, -mediumHorizontalGuidelinePadding, 0))
        }
    }

    @Test
    fun guideline_left_onlyShortTitle() =
        runGenericTest(subtitle = "") {
            kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_270)

            val isSmall = testCase.shouldStartAsImplicitFlow
            val guidelineBounds by collectLastValue(kosmos.promptViewModel.guidelineBounds)

            if (!isSmall && testCase.modalities.hasUdfps) {
                assertThat(guidelineBounds)
                    .isEqualTo(Rect(0, 0, -udfpsHorizontalShorterGuidelinePadding, 0))
            }
        }

    @Test
    fun guideline_top() = runGenericTest {
        kosmos.displayStateRepository.setCurrentRotation(DisplayRotation.ROTATION_180)
        val guidelineBounds by collectLastValue(kosmos.promptViewModel.guidelineBounds)
        if (testCase.modalities.hasUdfps) {
            assertThat(guidelineBounds).isEqualTo(Rect(0, 0, 0, 0))
        }
    }

    @Test
    fun iconViewLoaded() = runGenericTest {
        val isIconViewLoaded by collectLastValue(kosmos.promptViewModel.isIconViewLoaded)
        // TODO(b/328677869): Add test for noIcon logic.
        assertThat(isIconViewLoaded).isFalse()

        kosmos.promptViewModel.setIsIconViewLoaded(true)

        assertThat(isIconViewLoaded).isTrue()
    }

    @Test
    fun show_single_fallback_button() =
        runGenericTest(fallbackOptions = listOf(FallbackOption("Fallback", 0))) {
            if (!testCase.shouldStartAsImplicitFlow) {
                assertButtonsVisible(singleFallback = true)
            } else {
                assertButtonsVisible()
            }
        }

    @Test
    fun show_fallback_options_button() =
        runGenericTest(
            fallbackOptions = listOf(FallbackOption("Fallback1", 0), FallbackOption("Fallback2", 0))
        ) {
            if (!testCase.shouldStartAsImplicitFlow) {
                assertButtonsVisible(fallbackOptions = true)
            } else {
                assertButtonsVisible()
            }
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun promptContentDisplayed_inNonEmbeddedMode() =
        runGenericTest(
            title = "Test Title",
            subtitle = "Test Subtitle",
            description = "Test Description",
            isEmbeddedMode = false,
        ) {
            val promptTitle by collectLastValue(kosmos.promptViewModel.title)
            val promptSubtitle by collectLastValue(kosmos.promptViewModel.subtitle)
            val promptDescription by collectLastValue(kosmos.promptViewModel.description)
            val promptContentView by collectLastValue(kosmos.promptViewModel.contentView)
            val promptLogoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)

            assertThat(promptTitle).isEqualTo("Test Title")
            assertThat(promptSubtitle).isEqualTo("Test Subtitle")
            assertThat(promptDescription).isEqualTo("Test Description")
            assertThat(promptContentView).isEqualTo(promptContentView)
            assertThat(promptLogoInfo).isNotNull()
            assertThat(promptLogoInfo!!.first).isEqualTo(defaultLogoIconFromAppInfo)
            assertThat(promptLogoInfo!!.second).isEqualTo(defaultLogoDescriptionFromAppInfo)
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun promptContentHidden_inEmbeddedMode() =
        runGenericTest(
            title = "Test Title",
            subtitle = "Test Subtitle",
            description = "Test Description",
            contentView = promptContentView,
            isEmbeddedMode = true,
        ) {
            val promptTitle by collectLastValue(kosmos.promptViewModel.title)
            val promptSubtitle by collectLastValue(kosmos.promptViewModel.subtitle)
            val promptDescription by collectLastValue(kosmos.promptViewModel.description)
            val promptContentView by collectLastValue(kosmos.promptViewModel.contentView)
            val promptLogoInfo by collectLastValue(kosmos.promptViewModel.logoInfo)

            assertThat(promptTitle).isEmpty()
            assertThat(promptSubtitle).isEmpty()
            assertThat(promptDescription).isEmpty()
            assertThat(promptContentView).isNull()
            assertThat(promptLogoInfo?.first).isNull()
            assertThat(promptLogoInfo?.second).isEmpty()
        }

    @Test
    @EnableFlags(android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE)
    fun authPurposeAndConfirmButtonText_payment() {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        runGenericTest(authenticationPurpose = BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT) {
            val authenticationPurpose by collectLastValue(underTest.authenticationPurpose)
            assertThat(authenticationPurpose)
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT)

            if (expectConfirmation) {
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, DELAY)
                val positiveButtonState by
                    collectLastValue(kosmos.promptViewModel.positiveButtonState)
                assertThat(positiveButtonState)
                    .isInstanceOf(PositiveButtonState.Confirm::class.java)
                assertThat((positiveButtonState as PositiveButtonState.Confirm).text)
                    .isEqualTo(context.getString(R.string.biometric_dialog_confirm_payment))
            }
        }
    }

    @Test
    @EnableFlags(android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE)
    fun authPurposeAndConfirmButtonText_login() {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        runGenericTest(authenticationPurpose = BiometricManager.AUTHENTICATION_PURPOSE_LOGIN) {
            val authenticationPurpose by collectLastValue(underTest.authenticationPurpose)
            assertThat(authenticationPurpose)
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_LOGIN)

            if (expectConfirmation) {
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, DELAY)
                val positiveButtonState by
                    collectLastValue(kosmos.promptViewModel.positiveButtonState)
                assertThat(positiveButtonState)
                    .isInstanceOf(PositiveButtonState.Confirm::class.java)
                assertThat((positiveButtonState as PositiveButtonState.Confirm).text)
                    .isEqualTo(context.getString(R.string.biometric_dialog_confirm_login))
            }
        }
    }

    @Test
    @EnableFlags(android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE)
    fun authPurposeAndConfirmButtonText_unknown() {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        runGenericTest(authenticationPurpose = BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN) {
            val authenticationPurpose by collectLastValue(underTest.authenticationPurpose)
            assertThat(authenticationPurpose)
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN)

            if (expectConfirmation) {
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, DELAY)
                val positiveButtonState by
                    collectLastValue(kosmos.promptViewModel.positiveButtonState)
                assertThat(positiveButtonState)
                    .isInstanceOf(PositiveButtonState.Confirm::class.java)
                assertThat((positiveButtonState as PositiveButtonState.Confirm).text)
                    .isEqualTo(context.getString(R.string.biometric_dialog_confirm))
            }
        }
    }

    @Test
    @DisableFlags(android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE)
    fun authPurposeAndConfirmButtonText_payment_flagDisabled() {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        runGenericTest(authenticationPurpose = BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT) {
            val authenticationPurpose by collectLastValue(underTest.authenticationPurpose)
            assertThat(authenticationPurpose)
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN)

            if (expectConfirmation) {
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, DELAY)
                val positiveButtonState by
                    collectLastValue(kosmos.promptViewModel.positiveButtonState)
                assertThat(positiveButtonState)
                    .isInstanceOf(PositiveButtonState.Confirm::class.java)
                assertThat((positiveButtonState as PositiveButtonState.Confirm).text)
                    .isEqualTo(context.getString(R.string.biometric_dialog_confirm))
            }
        }
    }

    @Test
    @DisableFlags(android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE)
    fun authPurposeAndConfirmButtonText_login_flagDisabled() {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        runGenericTest(authenticationPurpose = BiometricManager.AUTHENTICATION_PURPOSE_LOGIN) {
            val authenticationPurpose by collectLastValue(underTest.authenticationPurpose)
            assertThat(authenticationPurpose)
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN)

            if (expectConfirmation) {
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, DELAY)
                val positiveButtonState by
                    collectLastValue(kosmos.promptViewModel.positiveButtonState)
                assertThat(positiveButtonState)
                    .isInstanceOf(PositiveButtonState.Confirm::class.java)
                assertThat((positiveButtonState as PositiveButtonState.Confirm).text)
                    .isEqualTo(context.getString(R.string.biometric_dialog_confirm))
            }
        }
    }

    @Test
    @DisableFlags(android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE)
    fun authPurposeAndConfirmButtonText_unknown_flagDisabled() {
        val expectConfirmation = testCase.expectConfirmation(atLeastOneFailure = false)
        runGenericTest(authenticationPurpose = BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN) {
            val authenticationPurpose by collectLastValue(underTest.authenticationPurpose)
            assertThat(authenticationPurpose)
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN)

            if (expectConfirmation) {
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, DELAY)
                val positiveButtonState by
                    collectLastValue(kosmos.promptViewModel.positiveButtonState)
                assertThat(positiveButtonState)
                    .isInstanceOf(PositiveButtonState.Confirm::class.java)
                assertThat((positiveButtonState as PositiveButtonState.Confirm).text)
                    .isEqualTo(context.getString(R.string.biometric_dialog_confirm))
            }
        }
    }

    @Test
    fun standardPrompt_noMessageShownDuringImplicitAuth() =
        runGenericTest(isEmbeddedMode = false) {
            if (!testCase.shouldStartAsImplicitFlow) return@runGenericTest

            val message by collectLastValue(kosmos.promptViewModel.message)
            val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)

            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(messageVisible).isFalse()
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_immediate_noMessageShownDuringImplicitAuth_messageShownOnError() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE,
        ) {
            if (!testCase.shouldStartAsImplicitFlow) return@runGenericTest

            val message by collectLastValue(kosmos.promptViewModel.message)
            val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)

            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(messageVisible).isFalse()

            val errorMessage = "face error"
            kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
            val errorJob = launch {
                kosmos.promptViewModel.showTemporaryError(
                    errorMessage,
                    messageAfterError = kosmos.promptViewModel.getDefaultHelpMessage(),
                    authenticateAfterError = testCase.isCoex,
                    failedModality = BiometricModality.Face,
                )
            }
            assertThat(message).isEqualTo(PromptMessage.Error(errorMessage))
            assertThat(messageVisible).isTrue()

            errorJob.join()

            if (testCase.isCoex) {
                assertThat(message)
                    .isEqualTo(PromptMessage.Help(kosmos.promptViewModel.getDefaultHelpMessage()))
                assertThat(messageVisible).isTrue()
            }
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_immediateUnlessOccluded_whenFits_noMessageShownDuringImplicitAuth_messageShownOnError() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE_UNLESS_OCCLUDED,
        ) {
            if (!testCase.shouldStartAsImplicitFlow) return@runGenericTest

            val message by collectLastValue(kosmos.promptViewModel.message)
            val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)

            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(messageVisible).isFalse()

            val errorMessage = "face error"
            kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
            val errorJob = launch {
                kosmos.promptViewModel.showTemporaryError(
                    errorMessage,
                    messageAfterError = kosmos.promptViewModel.getDefaultHelpMessage(),
                    authenticateAfterError = testCase.isCoex,
                    failedModality = BiometricModality.Face,
                )
            }
            assertThat(message).isEqualTo(PromptMessage.Error(errorMessage))
            assertThat(messageVisible).isTrue()

            errorJob.join()

            if (testCase.isCoex) {
                assertThat(message)
                    .isEqualTo(PromptMessage.Help(kosmos.promptViewModel.getDefaultHelpMessage()))
                assertThat(messageVisible).isTrue()
            }
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_immediateUnlessOccluded_afterResumed_noMessageShownDuringImplicitAuth_messageShownOnError() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE_UNLESS_OCCLUDED,
        ) {
            if (!testCase.shouldStartAsImplicitFlow) return@runGenericTest

            kosmos.promptViewModel.pauseAuthentication()
            kosmos.promptViewModel.resumeAuthentication()

            val message by collectLastValue(kosmos.promptViewModel.message)
            val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)

            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(messageVisible).isFalse()

            val errorMessage = "face error"
            kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
            val errorJob = launch {
                kosmos.promptViewModel.showTemporaryError(
                    errorMessage,
                    messageAfterError = kosmos.promptViewModel.getDefaultHelpMessage(),
                    authenticateAfterError = testCase.isCoex,
                    failedModality = BiometricModality.Face,
                )
            }
            assertThat(message).isEqualTo(PromptMessage.Error(errorMessage))
            assertThat(messageVisible).isTrue()

            errorJob.join()

            if (testCase.isCoex) {
                assertThat(message)
                    .isEqualTo(PromptMessage.Help(kosmos.promptViewModel.getDefaultHelpMessage()))
                assertThat(messageVisible).isTrue()
            }
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_deferred_afterResumed_noMessageShownDuringImplicitAuth_messageShownOnError() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_DEFERRED,
        ) {
            if (!testCase.shouldStartAsImplicitFlow) return@runGenericTest

            kosmos.promptViewModel.resumeAuthentication()

            val message by collectLastValue(kosmos.promptViewModel.message)
            val messageVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)

            assertThat(message).isEqualTo(PromptMessage.Empty)
            assertThat(messageVisible).isFalse()

            val errorMessage = "face error"
            kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = true)
            val errorJob = launch {
                kosmos.promptViewModel.showTemporaryError(
                    errorMessage,
                    messageAfterError = kosmos.promptViewModel.getDefaultHelpMessage(),
                    authenticateAfterError = testCase.isCoex,
                    failedModality = BiometricModality.Face,
                )
            }
            assertThat(message).isEqualTo(PromptMessage.Error(errorMessage))
            assertThat(messageVisible).isTrue()

            errorJob.join()

            if (testCase.isCoex) {
                assertThat(message)
                    .isEqualTo(PromptMessage.Help(kosmos.promptViewModel.getDefaultHelpMessage()))
                assertThat(messageVisible).isTrue()
            }
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_immediate_hidesButtonsOnPause() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE,
            allowCredentialFallback = true,
        ) {
            // Hides try again if was showing error
            if (testCase.isFaceOnly) {
                val errorJob = launch {
                    kosmos.promptViewModel.showTemporaryError(
                        "error",
                        messageAfterError = "",
                        authenticateAfterError = false,
                        failedModality = BiometricModality.Face,
                    )
                }
                assertButtonsVisible(credential = true, tryAgain = true)
                kosmos.promptViewModel.pauseAuthentication()
                assertButtonsVisible()
                errorJob.cancel()
            }

            // Hides cancel/confirm if was pending confirmation
            if (testCase.expectConfirmation(atLeastOneFailure = false)) {
                kosmos.promptViewModel.resumeAuthentication()
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)
                assertButtonsVisible(cancel = true, confirm = true)
                kosmos.promptViewModel.pauseAuthentication()
                assertButtonsVisible()
            }
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_immediateUnlessOccluded_whenFits_hidesButtonsOnPause() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE_UNLESS_OCCLUDED,
            allowCredentialFallback = true,
        ) {
            // Hides try again if was showing error
            if (testCase.isFaceOnly) {
                val errorJob = launch {
                    kosmos.promptViewModel.showTemporaryError(
                        "error",
                        messageAfterError = "",
                        authenticateAfterError = false,
                        failedModality = BiometricModality.Face,
                    )
                }
                assertButtonsVisible(credential = true, tryAgain = true)
                kosmos.promptViewModel.pauseAuthentication()
                assertButtonsVisible()
                errorJob.cancel()
            }

            // Hides cancel/confirm if was pending confirmation
            if (testCase.expectConfirmation(atLeastOneFailure = false)) {
                kosmos.promptViewModel.resumeAuthentication()
                kosmos.promptViewModel.showAuthenticated(testCase.authenticatedModality, 0)
                assertButtonsVisible(cancel = true, confirm = true)
                kosmos.promptViewModel.pauseAuthentication()
                assertButtonsVisible()
            }
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_explicitAuth_pendingConfirm_pauseAndResume_rerequiresAuth() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE,
            allowCredentialFallback = true,
        ) {
            if (!testCase.confirmationRequested || !testCase.authenticatedByFace) {
                return@runGenericTest
            }

            val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
            val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)

            kosmos.promptViewModel.showAuthenticated(BiometricModality.Face, 0)
            assertThat(authenticated?.isAuthenticated).isTrue()
            assertButtonsVisible(cancel = true, confirm = true)

            kosmos.promptViewModel.pauseAuthentication()
            assertThat(authenticating).isFalse()
            assertThat(authenticated?.isAuthenticated).isFalse()
            assertButtonsVisible()

            kosmos.promptViewModel.resumeAuthentication()
            assertThat(authenticating).isTrue()
            assertThat(authenticated?.isAuthenticated).isFalse()
            assertButtonsVisible(credential = true)
        }

    @EnableFlags(android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API)
    @Test
    fun embeddedPrompt_faceOnly_implicitAuth_afterFaceError_pendingConfirm_pauseAndResume() =
        runGenericTest(
            isEmbeddedMode = true,
            embeddedPromptStartMode = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE,
            allowCredentialFallback = true,
        ) {
            if (!testCase.isFaceOnly || testCase.confirmationRequested) {
                return@runGenericTest
            }

            val authenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
            val authenticated by collectLastValue(kosmos.promptViewModel.isAuthenticated)

            val errorJob = launch {
                kosmos.promptViewModel.showTemporaryError(
                    "error",
                    messageAfterError = "",
                    authenticateAfterError = false,
                    failedModality = BiometricModality.Face,
                )
            }
            assertButtonsVisible(credential = true, tryAgain = true)

            kosmos.promptViewModel.showAuthenticated(BiometricModality.Face, 0)
            assertThat(authenticated?.isAuthenticated).isTrue()
            assertThat(authenticated?.needsUserConfirmation).isTrue()
            assertButtonsVisible(cancel = true, confirm = true)

            kosmos.promptViewModel.pauseAuthentication()
            assertThat(authenticating).isFalse()
            assertThat(authenticated?.isAuthenticated).isFalse()
            assertButtonsVisible()

            kosmos.promptViewModel.resumeAuthentication()
            assertThat(authenticating).isTrue()
            assertThat(authenticated?.isAuthenticated).isFalse()
            assertButtonsVisible(credential = true)

            errorJob.cancel()
        }

    @Test
    fun opPackageName_reflectsRequesterPackage() =
        runGenericTest(packageName = "com.test.requester") {
            assertThat(kosmos.promptViewModel.opPackageName.value).isEqualTo("com.test.requester")
        }

    @Test
    fun getDefaultHelpMessage_fingerprint_reflectsPurpose() {
        if (!testCase.isFingerprintOnly) return
        runGenericTest(
            authenticationPurpose =
                android.hardware.biometrics.BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT
        ) {
            val msg = kosmos.promptViewModel.getDefaultHelpMessage()
            assertThat(msg)
                .isEqualTo(context.getString(R.string.fingerprint_dialog_touch_sensor_payment))
        }
    }

    @Test
    fun getDefaultHelpMessage_faceOnly_returnsEmpty() {
        if (!testCase.isFaceOnly) return
        runGenericTest {
            val msg = kosmos.promptViewModel.getDefaultHelpMessage()
            assertThat(msg).isEmpty()
        }
    }

    @Test
    fun setIsAuthenticationDelayed_updatesStateAndClearsMessage() = runGenericTest {
        val isAuthenticating by collectLastValue(kosmos.promptViewModel.isAuthenticating)
        val isDelayed by collectLastValue(kosmos.promptViewModel.isAuthenticationDelayed)
        val message by collectLastValue(kosmos.promptViewModel.message)

        kosmos.promptViewModel.showAuthenticating("test msg")
        assertThat(isAuthenticating).isTrue()

        kosmos.promptViewModel.setIsAuthenticationDelayed(true)
        assertThat(isDelayed).isTrue()
        assertThat(isAuthenticating).isFalse()
        assertThat(message).isEqualTo(PromptMessage.Empty)

        kosmos.promptViewModel.resumeAuthentication("custom resume")
        assertThat(isDelayed).isFalse()
        assertThat(isAuthenticating).isTrue()
        assertThat(message?.message).isEqualTo("custom resume")
    }

    @Test
    fun isIndicatorMessageVisible_falseWhenFallbackShowing() = runGenericTest {
        val isIndicatorVisible by collectLastValue(kosmos.promptViewModel.isIndicatorMessageVisible)
        kosmos.promptViewModel.showAuthenticating("visible help")
        kosmos.promptViewModel.onSwitchToFallback()
        assertThat(isIndicatorVisible).isFalse()
    }

    /** Asserts that the selected buttons are visible now. */
    private suspend fun TestScope.assertButtonsVisible(
        tryAgain: Boolean = false,
        confirm: Boolean = false,
        cancel: Boolean = false,
        negative: Boolean = false,
        credential: Boolean = false,
        singleFallback: Boolean = false,
        fallbackOptions: Boolean = false,
    ) {
        runCurrent()
        val expectedPositiveState =
            when {
                tryAgain -> PositiveButtonState.TryAgain::class
                confirm -> PositiveButtonState.Confirm::class
                else -> PositiveButtonState.Gone::class
            }

        val expectedNegativeState =
            when {
                cancel -> NegativeButtonState.Cancel::class
                negative -> NegativeButtonState.SetNegative::class
                credential -> NegativeButtonState.UseCredential::class
                fallbackOptions -> NegativeButtonState.FallbackOptions::class
                singleFallback -> NegativeButtonState.SingleFallback::class
                else -> NegativeButtonState.Gone::class
            }

        assertThat(kosmos.promptViewModel.positiveButtonState.first())
            .isInstanceOf(expectedPositiveState.java)
        assertThat(kosmos.promptViewModel.negativeButtonState.first())
            .isInstanceOf(expectedNegativeState.java)
    }

    private fun runGenericTest(
        doNotStart: Boolean = false,
        allowCredentialFallback: Boolean = false,
        title: String? = "t",
        subtitle: String? = "s",
        description: String? = null,
        contentView: PromptContentView? = null,
        logoRes: Int = 0,
        logoBitmap: Bitmap? = null,
        logoDescription: String? = null,
        packageName: String = OP_PACKAGE_NAME_WITH_APP_LOGO,
        userId: Int = USER_ID,
        fallbackOptions: List<FallbackOption> = emptyList(),
        isEmbeddedMode: Boolean = false,
        embeddedPromptStartMode: Int = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE,
        authenticationPurpose: Int = BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN,
        isDesktop: Boolean = false,
        isLandscape: Boolean = false,
        block: suspend TestScope.() -> Unit,
    ) {
        if (isDesktop) {
            whenever(kosmos.packageManager.hasSystemFeature(PackageManager.FEATURE_PC))
                .thenReturn(true)
        }
        val topActivity = ComponentName(packageName, "test app")
        runningTaskInfo.topActivity = topActivity
        whenever(kosmos.activityTaskManager.getTasks(1)).thenReturn(listOf(runningTaskInfo))
        kosmos.promptSelectorInteractor.resetPrompt(REQUEST_ID)

        kosmos.promptSelectorInteractor.initializePrompt(
            requireConfirmation = testCase.confirmationRequested,
            allowCredentialFallback = allowCredentialFallback,
            fingerprint = testCase.fingerprint,
            face = testCase.face,
            titleFromApp = title,
            subtitleFromApp = subtitle,
            descriptionFromApp = description,
            contentViewFromApp = contentView,
            logoResFromApp = logoRes,
            logoBitmapFromApp = if (logoRes != 0) logoDrawableFromAppRes.toBitmap() else logoBitmap,
            logoDescriptionFromApp = logoDescription,
            packageName = packageName,
            userId = userId,
            fallbackOptions = fallbackOptions,
            isEmbeddedMode = isEmbeddedMode,
            embeddedPromptStartMode = embeddedPromptStartMode,
            authenticationPurposeFromApp = authenticationPurpose,
            isLandscape = isLandscape,
        )

        kosmos.biometricStatusRepository.setFingerprintAcquiredStatus(
            AcquiredFingerprintAuthenticationStatus(
                AuthenticationReason.BiometricPromptAuthentication,
                BiometricFingerprintConstants.FINGERPRINT_ACQUIRED_UNKNOWN,
            )
        )

        // put the view model in the initial authenticating state, unless explicitly skipped
        val startMode =
            when {
                doNotStart ||
                    embeddedPromptStartMode == EmbeddedBiometricPrompt.START_MODE_DEFERRED -> null
                testCase.isCoex -> FingerprintStartMode.Delayed
                else -> FingerprintStartMode.Normal
            }
        when (startMode) {
            FingerprintStartMode.Normal -> {
                kosmos.promptViewModel.ensureFingerprintHasStarted(isDelayed = false)
                kosmos.promptViewModel.showAuthenticating()
            }
            FingerprintStartMode.Delayed -> {
                kosmos.promptViewModel.showAuthenticating()
            }
            else -> {
                /* skip */
            }
        }

        if (testCase.fingerprint?.isAnyUdfpsType == true) {
            kosmos.testScope.collectLastValue(kosmos.udfpsOverlayInteractor.udfpsOverlayParams)
            kosmos.testScope.runCurrent()
            overrideUdfpsOverlayParams()
        }

        kosmos.testScope.runTest { block() }
    }

    private fun overrideUdfpsOverlayParams(isLandscape: Boolean = false) {
        val authControllerCallback = authController.captureCallback()
        authControllerCallback.onUdfpsLocationChanged(
            mockUdfpsOverlayParams(isLandscape = isLandscape)
        )
    }

    /** Obtain a MotionEvent with the specified MotionEvent action constant */
    private fun obtainMotionEvent(action: Int): MotionEvent =
        MotionEvent.obtain(0, 0, action, 0f, 0f, 0)

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun data(): Collection<TestCase> = singleModalityTestCases + coexTestCases

        private val singleModalityTestCases =
            listOf(
                TestCase(
                    face = faceSensorPropertiesInternal(strong = true).first(),
                    authenticatedModality = BiometricModality.Face,
                ),
                TestCase(
                    fingerprint =
                        fingerprintSensorPropertiesInternal(
                                sensorType = FingerprintSensorProperties.TYPE_REAR
                            )
                            .first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                ),
                TestCase(
                    fingerprint =
                        fingerprintSensorPropertiesInternal(
                                strong = true,
                                sensorType = FingerprintSensorProperties.TYPE_POWER_BUTTON,
                            )
                            .first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                    isInRearDisplayMode = false,
                ),
                TestCase(
                    fingerprint =
                        fingerprintSensorPropertiesInternal(
                                strong = true,
                                sensorType = FingerprintSensorProperties.TYPE_POWER_BUTTON,
                            )
                            .first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                    isInRearDisplayMode = true,
                ),
                TestCase(
                    fingerprint =
                        fingerprintSensorPropertiesInternal(
                                strong = true,
                                sensorType = FingerprintSensorProperties.TYPE_UDFPS_OPTICAL,
                            )
                            .first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                ),
                TestCase(
                    face = faceSensorPropertiesInternal(strong = true).first(),
                    authenticatedModality = BiometricModality.Face,
                    confirmationRequested = true,
                ),
                TestCase(
                    fingerprint = fingerprintSensorPropertiesInternal(strong = true).first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                    confirmationRequested = true,
                ),
                TestCase(
                    fingerprint =
                        fingerprintSensorPropertiesInternal(
                                strong = true,
                                sensorType = FingerprintSensorProperties.TYPE_POWER_BUTTON,
                            )
                            .first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                    confirmationRequested = true,
                ),
            )

        private val coexTestCases =
            listOf(
                TestCase(
                    face = faceSensorPropertiesInternal(strong = true).first(),
                    fingerprint = fingerprintSensorPropertiesInternal(strong = true).first(),
                    authenticatedModality = BiometricModality.Face,
                ),
                TestCase(
                    face = faceSensorPropertiesInternal(strong = true).first(),
                    fingerprint = fingerprintSensorPropertiesInternal(strong = true).first(),
                    authenticatedModality = BiometricModality.Face,
                    confirmationRequested = true,
                ),
                TestCase(
                    face = faceSensorPropertiesInternal(strong = true).first(),
                    fingerprint =
                        fingerprintSensorPropertiesInternal(
                                strong = true,
                                sensorType = FingerprintSensorProperties.TYPE_POWER_BUTTON,
                            )
                            .first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                    confirmationRequested = true,
                ),
                TestCase(
                    face = faceSensorPropertiesInternal(strong = true).first(),
                    fingerprint =
                        fingerprintSensorPropertiesInternal(
                                strong = true,
                                sensorType = FingerprintSensorProperties.TYPE_UDFPS_OPTICAL,
                            )
                            .first(),
                    authenticatedModality = BiometricModality.Fingerprint,
                ),
            )
    }
}

internal data class TestCase(
    val fingerprint: FingerprintSensorPropertiesInternal? = null,
    val face: FaceSensorPropertiesInternal? = null,
    val isInRearDisplayMode: Boolean = false,
    val authenticatedModality: BiometricModality,
    val confirmationRequested: Boolean = false,
) {
    override fun toString(): String {
        val modality =
            when {
                fingerprint != null && face != null -> "coex"
                fingerprint != null && fingerprint.isAnySidefpsType -> "fingerprint only, sideFps"
                fingerprint != null && fingerprint.isAnyUdfpsType -> "fingerprint only, udfps"
                fingerprint != null &&
                    fingerprint.sensorType == FingerprintSensorProperties.TYPE_REAR ->
                    "fingerprint only, rearFps"
                face != null -> "face only"
                else -> "?"
            }
        return "[$modality, isInRearDisplayMode: $isInRearDisplayMode, by: " +
            "$authenticatedModality, confirm: $confirmationRequested]"
    }

    fun expectConfirmation(atLeastOneFailure: Boolean): Boolean =
        when {
            isCoex && authenticatedModality == BiometricModality.Face ->
                atLeastOneFailure || confirmationRequested
            isFaceOnly -> atLeastOneFailure || confirmationRequested
            else -> false
        }

    val modalities: BiometricModalities
        get() =
            BiometricModalities(fingerprint?.toFingerprintSensorInfo(), face?.toFaceSensorInfo())

    val authenticatedByFingerprint: Boolean
        get() = authenticatedModality == BiometricModality.Fingerprint

    val authenticatedByFace: Boolean
        get() = authenticatedModality == BiometricModality.Face

    val isFaceOnly: Boolean
        get() = face != null && fingerprint == null

    val isFingerprintOnly: Boolean
        get() = face == null && fingerprint != null

    val isCoex: Boolean
        get() = face != null && fingerprint != null

    @FingerprintSensorProperties.SensorType val sensorType: Int? = fingerprint?.sensorType

    val shouldStartAsImplicitFlow: Boolean
        get() = (isFaceOnly || isCoex) && !confirmationRequested
}

/** Initialize the test by selecting the give [fingerprint] or [face] configuration(s). */
private fun PromptSelectorInteractor.initializePrompt(
    fingerprint: FingerprintSensorPropertiesInternal? = null,
    face: FaceSensorPropertiesInternal? = null,
    requireConfirmation: Boolean = false,
    allowCredentialFallback: Boolean = false,
    titleFromApp: String? = "t",
    subtitleFromApp: String? = "s",
    descriptionFromApp: String? = null,
    contentViewFromApp: PromptContentView? = null,
    logoResFromApp: Int = 0,
    logoBitmapFromApp: Bitmap? = null,
    logoDescriptionFromApp: String? = null,
    packageName: String = OP_PACKAGE_NAME_WITH_APP_LOGO,
    userId: Int = USER_ID,
    fallbackOptions: List<FallbackOption> = emptyList(),
    isEmbeddedMode: Boolean = false,
    embeddedPromptStartMode: Int = EmbeddedBiometricPrompt.START_MODE_IMMEDIATE,
    authenticationPurposeFromApp: Int = BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN,
    isLandscape: Boolean = false,
) {
    val info =
        PromptInfo().apply {
            logoDescription = logoDescriptionFromApp
            title = titleFromApp
            subtitle = subtitleFromApp
            description = descriptionFromApp
            contentView = contentViewFromApp
            authenticators = listOf(face, fingerprint).extractAuthenticatorTypes()
            isDeviceCredentialAllowed = allowCredentialFallback
            isConfirmationRequested = requireConfirmation
            authenticationPurpose = authenticationPurposeFromApp
            for (option in fallbackOptions) {
                addFallbackOption(option)
            }
            setIsEmbeddedPrompt(isEmbeddedMode)
            setEmbeddedPromptStartMode(embeddedPromptStartMode)
        }
    if (logoBitmapFromApp != null) {
        info.setLogo(logoResFromApp, logoBitmapFromApp)
    }

    setPrompt(
        info,
        userId,
        REQUEST_ID,
        BiometricModalities(
            fingerprintSensorInfo = fingerprint?.toFingerprintSensorInfo(),
            faceSensorInfo = face?.toFaceSensorInfo(),
        ),
        CHALLENGE,
        packageName,
        onSwitchToCredential = false,
        isLandscape = isLandscape,
    )
}

private fun AuthController.captureCallback() =
    withArgCaptor<AuthController.Callback> {
        Mockito.verify(this@captureCallback).addCallback(capture())
    }
