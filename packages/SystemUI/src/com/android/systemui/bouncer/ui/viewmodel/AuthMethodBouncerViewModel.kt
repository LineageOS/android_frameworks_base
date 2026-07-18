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

import android.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.KeyEventType
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.authentication.shared.model.AuthenticationResult
import com.android.systemui.bouncer.domain.interactor.BouncerInteractor
import com.android.systemui.bouncer.ui.helper.BouncerHapticPlayer
import com.android.systemui.lifecycle.HydratedActivatable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow

sealed class AuthMethodBouncerViewModel(
    protected val interactor: BouncerInteractor,

    /**
     * Whether user input is enabled.
     *
     * If `false`, user input should be completely ignored in the UI as the user is "locked out" of
     * being able to attempt to unlock the device.
     */
    val isInputEnabled: () -> Boolean,

    /** Name to use for performance tracing purposes. */
    val traceName: String,
    protected val bouncerHapticPlayer: BouncerHapticPlayer,
) : HydratedActivatable() {

    /**
     * Whether a failure animation should be shown. Once consumed, the UI must call
     * [onFailureAnimationShown] to consume this state.
     */
    var animateFailure: Boolean by mutableStateOf(false)
        private set

    /** The authentication method that corresponds to this view model. */
    abstract val authenticationMethod: AuthenticationMethodModel

    /**
     * String resource ID of the failure message to be shown during lockout.
     *
     * The message must include 2 number parameters: the first one indicating how many unsuccessful
     * attempts were made, and the second one indicating in how many seconds lockout will expire.
     */
    @get:StringRes abstract val lockoutMessageId: Int

    /** This will be true if an authentication attempt was successful. */
    protected var wasSuccessfullyAuthenticated: Boolean by mutableStateOf(false)

    /**
     * Whether the authentication method is ready to be invoked.
     *
     * For example, a password bouncer is ready when the password input field is not empty. If the
     * bouncer requests a sign-in button.
     *
     * Child classes must set this to turn on and off the ability to authenticate.
     */
    var readyToTryAuthenticate: Boolean by mutableStateOf(false)
        protected set

    /**
     * If true, the Bouncer Overlay should show a "sign-in button" in its bottom bar. The button
     * enablement will then be controlled by [readyToTryAuthenticate]. A button click will lead to a
     * [tryAuthenticate] call.
     */
    open val showSignInButton: Boolean = false

    private val authenticationRequests = Channel<AuthenticationRequest>(Channel.BUFFERED)

    override suspend fun onActivated(): Nothing {
        try {
            authenticationRequests.receiveAsFlow().collectLatest { request ->
                if (!isInputEnabled()) {
                    return@collectLatest
                }

                val authenticationResult =
                    interactor.authenticate(
                        input = request.input,
                        tryAutoConfirm = request.useAutoConfirm,
                    )

                if (
                    authenticationResult == AuthenticationResult.SKIPPED && request.useAutoConfirm
                ) {
                    return@collectLatest
                }

                val useMultisensoryFeedback =
                    com.android.systemui.Flags.useMultisensoryManagerFeedback() &&
                        android.os.multisensory.Flags.enableMultisensoryFeedback()

                if (useMultisensoryFeedback) {
                    performMultisensoryAuthenticationFeedback(authenticationResult)
                } else {
                    performAuthenticationHapticFeedback(authenticationResult)
                }

                animateFailure = authenticationResult != AuthenticationResult.SUCCEEDED
                clearInput()
                if (authenticationResult == AuthenticationResult.SUCCEEDED) {
                    wasSuccessfullyAuthenticated = true
                    onSuccessfulAuthentication()
                }
            }
            awaitCancellation()
        } finally {
            // reset whenever the view model is "deactivated"
            wasSuccessfullyAuthenticated = false
        }
    }

    /**
     * Notifies that the UI has been hidden from the user (after any transitions have completed).
     */

    /** Notifies that the user has placed down a pointer. */
    fun onDown() {
        interactor.onDown()
    }

    /**
     * Notifies that the failure animation has been shown. This should be called to consume a `true`
     * value in [animateFailure].
     */
    fun onFailureAnimationShown() {
        animateFailure = false
    }

    /** Clears any previously-entered input. */
    protected abstract fun clearInput()

    /** Returns the input entered so far. */
    protected abstract fun getInput(): List<Any>

    /** Invoked after a successful authentication. */
    protected open fun onSuccessfulAuthentication() = Unit

    /**
     * Invoked for any key events on the bouncer.
     *
     * @return whether the event was consumed by this method and should not be propagated further.
     */
    open fun onKeyEvent(type: KeyEventType, keyCode: Int): Boolean = false

    /**
     * Invoked when hasFocus changes for the BouncerContent, i.e. when focus enters or leaves the
     * BouncerContent.
     */
    open fun onBouncerContentFocusChanged(hasFocus: Boolean) = Unit

    /** Perform authentication result haptics */
    private fun performAuthenticationHapticFeedback(result: AuthenticationResult) {
        if (result == AuthenticationResult.SKIPPED) return

        bouncerHapticPlayer.playAuthenticationFeedback(
            authenticationSucceeded = result == AuthenticationResult.SUCCEEDED
        )
    }

    private suspend fun performMultisensoryAuthenticationFeedback(result: AuthenticationResult) {
        if (result == AuthenticationResult.SKIPPED) return

        bouncerHapticPlayer.playMultisensoryAuthenticationFeedback(
            authenticationSucceeded = result == AuthenticationResult.SUCCEEDED,
            playAudio = interactor.shouldPlayUnlockSound(),
        )
    }

    /**
     * Attempts to authenticate the user using the current input value.
     *
     * @see BouncerInteractor.authenticate
     */
    fun tryAuthenticate(input: List<Any> = getInput(), useAutoConfirm: Boolean = false) {
        authenticationRequests.trySend(AuthenticationRequest(input, useAutoConfirm))
    }

    private data class AuthenticationRequest(val input: List<Any>, val useAutoConfirm: Boolean)
}
