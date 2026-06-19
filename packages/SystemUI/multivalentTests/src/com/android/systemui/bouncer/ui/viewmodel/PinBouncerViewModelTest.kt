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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.KeyEvent.KEYCODE_0
import android.view.KeyEvent.KEYCODE_4
import android.view.KeyEvent.KEYCODE_A
import android.view.KeyEvent.KEYCODE_DEL
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_NUMPAD_0
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.KeyEventType
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.authentication.data.repository.FakeAuthenticationRepository
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.authentication.shared.model.AuthenticationResult
import com.android.systemui.bouncer.data.repository.fakeSimBouncerRepository
import com.android.systemui.haptics.msdl.bouncerHapticPlayer
import com.android.systemui.haptics.msdl.fakeMSDLPlayer
import com.android.systemui.keyboard.data.repository.keyboardRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.testKosmos
import com.google.android.msdl.data.model.MSDLToken
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.map
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class PinBouncerViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val accessibilityRepository by lazy { kosmos.fakeAccessibilityRepository }
    private var isInputEnabled: Boolean by mutableStateOf(true)
    private val onIntentionalUserInputMock: () -> Unit = mock()

    private val underTest by lazy {
        kosmos.pinBouncerViewModelFactory.create(
            isInputEnabled = { isInputEnabled },
            onIntentionalUserInput = onIntentionalUserInputMock,
            authenticationMethod = AuthenticationMethodModel.Pin,
            bouncerHapticPlayer = kosmos.bouncerHapticPlayer,
        )
    }

    @Before
    fun setUp() {
        overrideResource(R.string.keyguard_enter_your_pin, ENTER_YOUR_PIN)
        overrideResource(R.string.kg_wrong_pin, WRONG_PIN)
        underTest.activateIn(kosmos.testScope)
    }

    @Test
    fun onShown() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()

            assertThat(pin).isEmpty()
            assertThat(underTest.authenticationMethod).isEqualTo(AuthenticationMethodModel.Pin)
        }

    @Test
    fun simBouncerViewModel_simAreaIsVisible() =
        kosmos.runTest {
            val underTest =
                pinBouncerViewModelFactory.create(
                    isInputEnabled = { true },
                    onIntentionalUserInput = {},
                    authenticationMethod = AuthenticationMethodModel.Sim,
                    bouncerHapticPlayer = bouncerHapticPlayer,
                )

            assertThat(underTest.isSimAreaVisible).isTrue()
        }

    @Test
    fun onErrorDialogDismissed_clearsDialogMessage() =
        kosmos.runTest {
            val dialogMessage by collectLastValue(underTest.errorDialogMessage)
            fakeSimBouncerRepository.setSimVerificationErrorMessage("abc")
            assertThat(dialogMessage).isEqualTo("abc")

            underTest.onErrorDialogDismissed()

            assertThat(dialogMessage).isNull()
        }

    @Test
    fun simBouncerViewModel_autoConfirmEnabled_hintedPinLengthIsNull() =
        kosmos.runTest {
            val underTest =
                pinBouncerViewModelFactory.create(
                    isInputEnabled = { true },
                    onIntentionalUserInput = {},
                    authenticationMethod = AuthenticationMethodModel.Pin,
                    bouncerHapticPlayer = bouncerHapticPlayer,
                )
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(true)
            val hintedPinLength by collectLastValue(underTest.hintedPinLength)

            assertThat(hintedPinLength).isNull()
        }

    @Test
    fun closingAndReopeningBouncer_clearsSavedSIMPINState() =
        kosmos.runTest {
            val underTest =
                pinBouncerViewModelFactory.create(
                    isInputEnabled = { true },
                    onIntentionalUserInput = {},
                    authenticationMethod = AuthenticationMethodModel.Sim,
                    bouncerHapticPlayer = bouncerHapticPlayer,
                )
            val onActivatedJob = underTest.activateIn(testScope)

            fakeSimBouncerRepository.setSimPukLocked(true)
            runCurrent()

            // step 1: enter PUK code "12345678"
            underTest.inputPin(intArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            runCurrent()

            // step 1: enter PIN code "4567"
            underTest.inputPin(intArrayOf(4, 5, 6, 7))
            runCurrent()

            assertThat(fakeSimBouncerRepository.simPukInputModel.enteredSimPuk)
                .isEqualTo("12345678")
            assertThat(fakeSimBouncerRepository.simPukInputModel.enteredSimPin).isEqualTo("4567")
            // close the bouncer
            onActivatedJob.cancel()
            runCurrent()

            assertThat(fakeSimBouncerRepository.simPukInputModel.enteredSimPuk).isNull()
            assertThat(fakeSimBouncerRepository.simPukInputModel.enteredSimPin).isNull()
        }

    private fun PinBouncerViewModel.inputPin(digits: IntArray) {
        digits.forEach { onPinButtonClicked(it) }
        this.onAuthenticateButtonClicked()
    }

    @Test
    fun onPinButtonClicked() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()

            verify(onIntentionalUserInputMock, never()).invoke()

            underTest.onPinButtonClicked(1)

            verify(onIntentionalUserInputMock, times(1)).invoke()
            assertThat(pin).containsExactly(1)
        }

    @Test
    fun onBackspaceButtonClicked() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()

            underTest.onPinButtonClicked(1)
            assertThat(pin).hasSize(1)

            underTest.onBackspaceButtonClicked()

            assertThat(pin).isEmpty()
        }

    @Test
    fun onPinEdit() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()

            underTest.onPinButtonClicked(1)
            underTest.onPinButtonClicked(2)
            underTest.onPinButtonClicked(3)
            underTest.onBackspaceButtonClicked()
            underTest.onBackspaceButtonClicked()
            underTest.onPinButtonClicked(4)
            underTest.onPinButtonClicked(5)

            assertThat(pin).containsExactly(1, 4, 5).inOrder()
        }

    @Test
    fun onBackspaceButtonLongPressed() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()

            underTest.onPinButtonClicked(1)
            underTest.onPinButtonClicked(2)
            underTest.onPinButtonClicked(3)
            underTest.onPinButtonClicked(4)
            runCurrent()

            underTest.onBackspaceButtonLongPressed()

            assertThat(pin).isEmpty()
            assertThat(currentOverlays).contains(Overlays.Bouncer)
        }

    @Test
    fun onAuthenticateButtonClicked_whenCorrect() =
        kosmos.runTest {
            val authResult by collectLastValue(authenticationInteractor.onAuthenticationResult)
            lockDeviceAndOpenPinBouncer()

            FakeAuthenticationRepository.DEFAULT_PIN.forEach(underTest::onPinButtonClicked)

            underTest.onAuthenticateButtonClicked()

            assertThat(authResult?.isSuccessful).isTrue()
        }

    @Test
    fun onAuthenticateButtonClicked_whenWrong() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()

            underTest.onPinButtonClicked(1)
            underTest.onPinButtonClicked(2)
            underTest.onPinButtonClicked(3)
            underTest.onPinButtonClicked(4)
            underTest.onPinButtonClicked(5) // PIN is now wrong!

            underTest.onAuthenticateButtonClicked()

            assertThat(pin).isEmpty()
            assertThat(currentOverlays).contains(Overlays.Bouncer)
        }

    @Test
    fun onAuthenticateButtonClicked_correctAfterWrong() =
        kosmos.runTest {
            val authResult by collectLastValue(authenticationInteractor.onAuthenticationResult)
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()

            underTest.onPinButtonClicked(1)
            underTest.onPinButtonClicked(2)
            underTest.onPinButtonClicked(3)
            underTest.onPinButtonClicked(4)
            underTest.onPinButtonClicked(5) // PIN is now wrong!
            underTest.onAuthenticateButtonClicked()
            assertThat(pin).isEmpty()
            assertThat(authResult?.isSuccessful).isFalse()

            // Enter the correct PIN:
            FakeAuthenticationRepository.DEFAULT_PIN.forEach(underTest::onPinButtonClicked)

            underTest.onAuthenticateButtonClicked()

            assertThat(authResult?.isSuccessful).isTrue()
        }

    @Test
    fun onAutoConfirm_whenCorrect() =
        kosmos.runTest {
            // TODO(b/332768183) remove this after the bug if fixed.
            // Collect the flow so that it is hot, in the real application this is done by using a
            // refreshingFlow that relies on the UI to make this flow hot.
            val autoConfirmEnabled by
                collectLastValue(authenticationInteractor.isAutoConfirmEnabled)
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(true)

            assertThat(autoConfirmEnabled).isTrue()
            val authResult by collectLastValue(authenticationInteractor.onAuthenticationResult)
            lockDeviceAndOpenPinBouncer()

            FakeAuthenticationRepository.DEFAULT_PIN.forEach(underTest::onPinButtonClicked)

            assertThat(authResult?.isSuccessful).isTrue()
        }

    @Test
    fun onAutoConfirm_whenWrong() =
        kosmos.runTest {
            // TODO(b/332768183) remove this after the bug if fixed.
            // Collect the flow so that it is hot, in the real application this is done by using a
            // refreshingFlow that relies on the UI to make this flow hot.
            val autoConfirmEnabled by
                collectLastValue(authenticationInteractor.isAutoConfirmEnabled)

            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(true)

            assertThat(autoConfirmEnabled).isTrue()
            lockDeviceAndOpenPinBouncer()

            FakeAuthenticationRepository.DEFAULT_PIN.dropLast(1).forEach { digit ->
                underTest.onPinButtonClicked(digit)
            }
            underTest.onPinButtonClicked(
                FakeAuthenticationRepository.DEFAULT_PIN.last() + 1
            ) // PIN is now wrong!

            assertThat(pin).isEmpty()
            assertThat(currentOverlays).contains(Overlays.Bouncer)
        }

    @Test
    fun backspaceButtonAppearance_withoutAutoConfirm_alwaysShown() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)

            assertThat(underTest.backspaceButtonAppearance).isEqualTo(ActionButtonAppearance.Shown)
        }

    @Test
    fun backspaceButtonAppearance_withAutoConfirmButNoInput_isHidden() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(true)
            runCurrent()

            assertThat(underTest.backspaceButtonAppearance).isEqualTo(ActionButtonAppearance.Hidden)
        }

    @Test
    fun backspaceButtonAppearance_withAutoConfirmAndInput_isShownQuiet() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(true)
            runCurrent()

            underTest.onPinButtonClicked(1)
            runCurrent()

            assertThat(underTest.backspaceButtonAppearance).isEqualTo(ActionButtonAppearance.Subtle)
        }

    @Test
    fun confirmButtonAppearance_withoutAutoConfirm_alwaysShown() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            runCurrent()

            assertThat(underTest.confirmButtonAppearance).isEqualTo(ActionButtonAppearance.Shown)
        }

    @Test
    fun confirmButtonAppearance_withAutoConfirm_isHidden() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(true)
            runCurrent()

            assertThat(underTest.confirmButtonAppearance).isEqualTo(ActionButtonAppearance.Hidden)
        }

    @Test
    fun isDigitButtonAnimationEnabled() =
        kosmos.runTest {
            val isAnimationEnabled by collectLastValue(underTest.isDigitButtonAnimationEnabled)

            fakeAuthenticationRepository.setPinEnhancedPrivacyEnabled(true)
            assertThat(isAnimationEnabled).isFalse()

            fakeAuthenticationRepository.setPinEnhancedPrivacyEnabled(false)
            assertThat(isAnimationEnabled).isTrue()
        }

    @Test
    fun onPinButtonClicked_whenInputSameLengthAsHintedPin_ignoresClick() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(true)
            val hintedPinLength by collectLastValue(underTest.hintedPinLength)
            assertThat(hintedPinLength).isEqualTo(FakeAuthenticationRepository.HINTING_PIN_LENGTH)
            lockDeviceAndOpenPinBouncer()

            repeat(FakeAuthenticationRepository.HINTING_PIN_LENGTH - 1) { repetition ->
                underTest.onPinButtonClicked(repetition + 1)
                runCurrent()
            }
            fakeAuthenticationRepository.pauseCredentialChecking()
            // If credential checking were not paused, this would check the credentials and succeed.
            underTest.onPinButtonClicked(FakeAuthenticationRepository.HINTING_PIN_LENGTH)
            runCurrent()

            // This one should be ignored because the user has already entered a number of digits
            // that's equal to the length of the hinting PIN length. It should result in a PIN
            // that's exactly the same length as the hinting PIN length.
            underTest.onPinButtonClicked(FakeAuthenticationRepository.HINTING_PIN_LENGTH + 1)
            runCurrent()

            assertThat(pin)
                .isEqualTo(
                    buildList {
                        repeat(FakeAuthenticationRepository.HINTING_PIN_LENGTH) { index ->
                            add(index + 1)
                        }
                    }
                )

            fakeAuthenticationRepository.unpauseCredentialChecking()
            runCurrent()
            assertThat(pin).isEmpty()
        }

    @Test
    fun onPinButtonClicked_whenPinNotHinted_doesNotIgnoreClick() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(false)
            val hintedPinLength by collectLastValue(underTest.hintedPinLength)
            assertThat(hintedPinLength).isNull()
            lockDeviceAndOpenPinBouncer()

            repeat(FakeAuthenticationRepository.HINTING_PIN_LENGTH + 1) { repetition ->
                underTest.onPinButtonClicked(repetition + 1)
                runCurrent()
            }

            assertThat(pin).hasSize(FakeAuthenticationRepository.HINTING_PIN_LENGTH + 1)
        }

    @Test
    fun onKeyboardInput_pinInput_isUpdated() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            lockDeviceAndOpenPinBouncer()
            val expectedPin = FakeAuthenticationRepository.WRONG_PIN.take(4).toTypedArray()

            // Enter the PIN using NUM pad and normal number keyboard events
            pressKey(KEYCODE_0 + expectedPin[0])
            pressKey(KEYCODE_NUMPAD_0 + expectedPin[1])
            pressKey(KEYCODE_0 + expectedPin[2])

            // Enter an additional digit in between and delete it
            pressKey(KEYCODE_4)
            pressKey(KEYCODE_DEL)

            // Try entering a non digit character, this should be ignored.
            pressKey(KEYCODE_A)

            pressKey(KEYCODE_NUMPAD_0 + expectedPin[3])

            assertThat(pin).containsExactly(*expectedPin).inOrder()
        }

    @Test
    fun onKeyboardInput_submitOnEnter_wrongPin() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            val authResult by collectLastValue(authenticationInteractor.onAuthenticationResult)
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(false)
            lockDeviceAndOpenPinBouncer()

            val wrongPin = FakeAuthenticationRepository.WRONG_PIN.toTypedArray()

            wrongPin.forEach { pressKey(KEYCODE_0 + it) }

            assertThat(pin).containsExactly(*wrongPin).inOrder()

            assertThat(underTest.onKeyEvent(KeyEventType.KeyDown, KEYCODE_ENTER)).isTrue()
            assertThat(underTest.onKeyEvent(KeyEventType.KeyUp, KEYCODE_ENTER)).isTrue()

            assertThat(authResult?.isSuccessful).isFalse()
            assertThat(pin).isEmpty()
        }

    @Test
    fun onKeyboardInput_submitOnEnter_correctPin() =
        kosmos.runTest {
            val pin by collectLastValue(underTest.pinInput.map { it.getPin() })
            val authResult by collectLastValue(authenticationInteractor.onAuthenticationResult)
            fakeAuthenticationRepository.setAutoConfirmFeatureEnabled(false)
            lockDeviceAndOpenPinBouncer()

            val correctPin = FakeAuthenticationRepository.DEFAULT_PIN.toTypedArray()

            correctPin.forEach { pressKey(KEYCODE_0 + it) }

            assertThat(pin).containsExactly(*correctPin).inOrder()

            assertThat(underTest.onKeyEvent(KeyEventType.KeyDown, KEYCODE_ENTER)).isTrue()
            assertThat(underTest.onKeyEvent(KeyEventType.KeyUp, KEYCODE_ENTER)).isTrue()

            assertThat(authResult?.isSuccessful).isTrue()
        }

    @Test
    @EnableFlags(Flags.FLAG_PIN_INPUT_FIELD_STYLED_FOCUS_STATE)
    fun inputFieldStyledEnabled_onKeyboardConnectedTrue_isPinDisplayBorderVisibleTrue() =
        kosmos.runTest {
            keyboardRepository.setIsAnyKeyboardConnected(true)
            val isPinDisplayBorderVisible by collectLastValue(underTest.isPinDisplayBorderVisible)
            assertThat(isPinDisplayBorderVisible).isTrue()
        }

    @Test
    @EnableFlags(Flags.FLAG_PIN_INPUT_FIELD_STYLED_FOCUS_STATE)
    fun inputFieldStyledEnabled_onKeyboardConnectedFalse_isPinDisplayBorderVisibleFalse() =
        kosmos.runTest {
            keyboardRepository.setIsAnyKeyboardConnected(false)
            val isPinDisplayBorderVisible by collectLastValue(underTest.isPinDisplayBorderVisible)
            assertThat(isPinDisplayBorderVisible).isFalse()
        }

    @Test
    @DisableFlags(Flags.FLAG_PIN_INPUT_FIELD_STYLED_FOCUS_STATE)
    fun inputFieldStyledDisabled_onKeyboardConnectedTrue_isPinDisplayBorderVisibleFalse() =
        kosmos.runTest {
            keyboardRepository.setIsAnyKeyboardConnected(true)
            val isPinDisplayBorderVisible by collectLastValue(underTest.isPinDisplayBorderVisible)
            assertThat(isPinDisplayBorderVisible).isFalse()
        }

    @Test
    @DisableFlags(Flags.FLAG_PIN_INPUT_FIELD_STYLED_FOCUS_STATE)
    fun inputFieldStyledDisabled_onKeyboardConnectedFalse_isPinDisplayBorderVisibleFalse() =
        kosmos.runTest {
            keyboardRepository.setIsAnyKeyboardConnected(false)
            val isPinDisplayBorderVisible by collectLastValue(underTest.isPinDisplayBorderVisible)
            assertThat(isPinDisplayBorderVisible).isFalse()
        }

    @Test
    fun readyToTryAuthenticate() =
        kosmos.runTest {
            lockDeviceAndOpenPinBouncer()
            assertThat(underTest.readyToTryAuthenticate).isFalse()

            underTest.onPinButtonClicked(1)
            runCurrent()
            assertThat(underTest.readyToTryAuthenticate).isTrue()

            underTest.onBackspaceButtonClicked()
            runCurrent()
            assertThat(underTest.readyToTryAuthenticate).isFalse()
        }

    @Test
    fun onDigiButtonDown_deliversKeyStandardToken() =
        kosmos.runTest {
            underTest.onDigitButtonDown()

            assertThat(fakeMSDLPlayer.latestTokenPlayed).isEqualTo(MSDLToken.KEYPRESS_STANDARD)
            assertThat(fakeMSDLPlayer.latestPropertiesPlayed).isNull()
        }

    @Test
    fun onBackspaceButtonPressed_deliversKeyDeleteToken() {
        underTest.onBackspaceButtonPressed()

        assertThat(kosmos.fakeMSDLPlayer.latestTokenPlayed).isEqualTo(MSDLToken.KEYPRESS_DELETE)
        assertThat(kosmos.fakeMSDLPlayer.latestPropertiesPlayed).isNull()
    }

    @Test
    fun onBackspaceButtonLongPressed_deliversLongPressToken() {
        underTest.onBackspaceButtonLongPressed()

        assertThat(kosmos.fakeMSDLPlayer.latestTokenPlayed).isEqualTo(MSDLToken.LONG_PRESS)
        assertThat(kosmos.fakeMSDLPlayer.latestPropertiesPlayed).isNull()
    }

    @EnableFlags(Flags.FLAG_FOCUS_ANYTHING_ON_BOUNCER_2)
    @Test
    fun isPinInputFocusRequested_focusGained_becomesFalse_withFocusAnythingOnBouncer() =
        kosmos.runTest {
            underTest.onBouncerContentFocusChanged(hasFocus = true)

            assertThat(underTest.isPinInputFocusRequested).isFalse()
        }

    @EnableFlags(Flags.FLAG_FOCUS_ANYTHING_ON_BOUNCER_2)
    @Test
    fun isPinInputFocusRequested_focusLost_becomesTrue_withFocusAnythingOnBouncer() =
        kosmos.runTest {
            underTest.onBouncerContentFocusChanged(hasFocus = true)

            underTest.onBouncerContentFocusChanged(hasFocus = false)

            assertThat(underTest.isPinInputFocusRequested).isTrue()
        }

    @EnableFlags(Flags.FLAG_FOCUS_ANYTHING_ON_BOUNCER_2)
    @Test
    fun isPinInputFocusRequested_refocusRequested_becomesTrue_withFocusAnythingOnBouncer() =
        kosmos.runTest {
            // WHILE some element on BouncerContent already has focus (which is not the
            // PinInputDisplay)
            underTest.onBouncerContentFocusChanged(hasFocus = true)
            underTest.onPinInputFocusChanged(isFocused = false)
            assertThat(underTest.isPinInputFocusRequested).isFalse()

            // WHEN a "refocus pin input field" request is placed, e.g. by pressing a digit key
            pressKey(KEYCODE_0)

            // THEN focus is requested
            assertThat(underTest.isPinInputFocusRequested).isTrue()

            // WHEN the PinInputDisplay becomes focused
            underTest.onPinInputFocusChanged(isFocused = true)

            // THEN the focus request is cleared
            assertThat(underTest.isPinInputFocusRequested).isFalse()
        }

    @EnableFlags(Flags.FLAG_FOCUS_ANYTHING_ON_BOUNCER_2)
    @Test
    fun isPinInputFocusRequested_focusLost_remainsFalse_whenTouchExplorationEnabled() =
        kosmos.runTest {
            accessibilityRepository.isTouchExplorationEnabled.value = true
            runCurrent()

            // Initially, focus should be requested.
            assertThat(underTest.isPinInputFocusRequested).isTrue()

            // After gaining focus the request should be reset.
            underTest.onBouncerContentFocusChanged(hasFocus = true)
            assertThat(underTest.isPinInputFocusRequested).isFalse()

            // Losing focus should NOT request focus again because touch exploration is enabled
            // and focus was already gained once..
            underTest.onBouncerContentFocusChanged(hasFocus = false)
            assertThat(underTest.isPinInputFocusRequested).isFalse()
        }

    @EnableFlags(Flags.FLAG_FOCUS_ANYTHING_ON_BOUNCER_2)
    @Test
    fun isPinInputFocusRequested_refocusRequested_remainsFalse_whenTouchExplorationEnabled() =
        kosmos.runTest {
            accessibilityRepository.isTouchExplorationEnabled.value = true
            runCurrent()

            // Gaining focus once
            underTest.onBouncerContentFocusChanged(hasFocus = true)
            // Pin input is not focused, but bouncer content has focus.
            underTest.onPinInputFocusChanged(isFocused = false)

            // Clicking on a button would normally trigger refocus.
            underTest.onPinButtonClicked(0)

            // But it should NOT request focus because touch exploration is enabled and we gained
            // focus once.
            assertThat(underTest.isPinInputFocusRequested).isFalse()
        }

    @EnableFlags(Flags.FLAG_FOCUS_ANYTHING_ON_BOUNCER_2)
    @Test
    fun isPinInputFocusRequested_focusLostWhileLockedOut_staysFalse_withFocusAnythingOnBouncer() =
        kosmos.runTest {
            underTest.onBouncerContentFocusChanged(hasFocus = true)
            setLockout(true)

            underTest.onBouncerContentFocusChanged(hasFocus = false)

            assertThat(underTest.isPinInputFocusRequested).isFalse()
        }

    @EnableFlags(Flags.FLAG_FOCUS_ANYTHING_ON_BOUNCER_2)
    @Test
    fun isPinInputFocusRequested_lockoutCountdownEnds_becomesTrue_withFocusAnythingOnBouncer() =
        kosmos.runTest {
            underTest.onBouncerContentFocusChanged(hasFocus = true)
            setLockout(true)
            underTest.onBouncerContentFocusChanged(hasFocus = false)

            setLockout(false)

            assertThat(underTest.isPinInputFocusRequested).isTrue()
        }

    private fun Kosmos.showBouncer() {
        val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
        sceneInteractor.showOverlay(Overlays.Bouncer, "reason")
        runCurrent()

        assertThat(currentOverlays).contains(Overlays.Bouncer)
    }

    private fun Kosmos.hideBouncer() {
        val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
        sceneInteractor.hideOverlay(Overlays.Bouncer, "reason")
        runCurrent()

        assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
    }

    private fun Kosmos.lockDeviceAndOpenPinBouncer() {
        fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
        showBouncer()
    }

    private suspend fun Kosmos.setLockout(isLockedOut: Boolean, failedAttemptCount: Int = 5) {
        if (isLockedOut) {
            repeat(failedAttemptCount) {
                fakeAuthenticationRepository.reportAuthenticationAttempt(
                    AuthenticationResult.FAILED,
                    0,
                )
            }
            fakeAuthenticationRepository.reportLockoutStarted(30.seconds, 0)
        } else {
            fakeAuthenticationRepository.reportAuthenticationAttempt(
                AuthenticationResult.SUCCEEDED,
                0,
            )
        }
        isInputEnabled = !isLockedOut

        runCurrent()
    }

    private fun pressKey(keyCode: Int) {
        underTest.onKeyEvent(KeyEventType.KeyDown, keyCode)
        underTest.onKeyEvent(KeyEventType.KeyUp, keyCode)
    }

    companion object {
        private const val ENTER_YOUR_PIN = "Enter your pin"
        private const val WRONG_PIN = "Wrong pin"
    }
}
