/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.biometrics.ui.view

import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import com.android.systemui.Flags.focusAnythingOnBouncer2
import com.android.systemui.bouncer.ui.viewmodel.ActionButtonAppearance
import com.android.systemui.bouncer.ui.viewmodel.PinBouncerButton
import com.android.systemui.res.R
import kotlinx.coroutines.launch

@Composable
fun CredentialPinView(
    onVerify: suspend (CharSequence) -> ByteArray?,
    onSuccess: (ByteArray) -> Unit,
    onPinPress: () -> Unit,
    isVisible: Boolean,
    error: String = "",
    isKeyboardConnected: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
) {
    var pinText by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var isFocused by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    val borderColor = colorResource(R.color.bouncer_password_focus_color)
    var focusedButton by remember { mutableStateOf<PinBouncerButton?>(null) }

    val view = LocalView.current
    val context = LocalContext.current
    val accessibilityManager = remember(context) { AccessibilityManager.getInstance(context) }

    val addDigit = { digit: String, playHaptic: Boolean ->
        if (pinText.length < 16) {
            view.notifyPinTextChanged(
                accessibilityManager = accessibilityManager,
                previousLength = pinText.length,
                addedDigit = digit,
            )
            pinText += digit
            if (playHaptic) {
                onPinPress()
            }
        }
    }

    val deleteDigit = { playHaptic: Boolean ->
        if (pinText.isNotEmpty()) {
            view.notifyPinTextChanged(
                accessibilityManager = accessibilityManager,
                previousLength = pinText.length,
            )
            pinText = pinText.dropLast(1)
            if (playHaptic) {
                onPinPress()
            }
        }
    }

    val submitPin = {
        if (pinText.isNotEmpty() && !isSubmitting) {
            isSubmitting = true
            scope.launch {
                try {
                    val attestation = onVerify(pinText)
                    if (attestation != null) {
                        onSuccess(attestation)
                    } else {
                        pinText = ""
                    }
                } finally {
                    isSubmitting = false
                }
            }
        }
    }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            focusRequester.requestFocus()
        } else {
            pinText = ""
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
            Modifier.fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { _ -> focusRequester.requestFocus() })
                }
                .testTag("cred_pin_pad")
                .onKeyEvent { event ->
                    if (!isVisible || isSubmitting) return@onKeyEvent false
                    val digit = event.getDigitClicked()
                    if (digit != null) {
                        addDigit(digit, /* playHaptic= */ false)
                        return@onKeyEvent true
                    }

                    if (event.isBackspace()) {
                        deleteDigit(/* playHaptic= */ false)
                        return@onKeyEvent true
                    }

                    if (event.key == Key.Enter || event.key == Key.NumPadEnter) {
                        if (event.type == KeyEventType.KeyUp) {
                            if (focusAnythingOnBouncer2()) {
                                val focusedDigitButton = focusedButton as? PinBouncerButton.Digit
                                if (focusedDigitButton != null) {
                                    addDigit(
                                        focusedDigitButton.digit.toString(),
                                        /* playHaptic = */ true,
                                    )
                                } else if (focusedButton is PinBouncerButton.Backspace) {
                                    deleteDigit(/* playHaptic= */ true)
                                } else {
                                    submitPin()
                                }
                            } else {
                                submitPin()
                            }
                        }
                        return@onKeyEvent true
                    }

                    false
                },
    ) {
        PromptErrorText(error = error)

        val showBorder = isFocused && isKeyboardConnected
        val roundedShape = remember { RoundedCornerShape(16.dp) }
        PinDisplay(
            pinText = pinText,
            isKeyboardConnected = isKeyboardConnected,
            modifier =
                Modifier.padding(bottom = 16.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged { isFocused = it.isFocused }
                    .focusable()
                    .then(
                        if (showBorder) {
                            Modifier.border(width = 3.dp, color = borderColor, shape = roundedShape)
                        } else {
                            Modifier
                        }
                    ),
        )

        CredentialPinPad(
            onDigitClick = { digit -> addDigit(digit, /* playHaptic= */ true) },
            onDeleteClick = { deleteDigit(/* playHaptic= */ true) },
            onEnterClick = {
                if (pinText.isNotEmpty()) {
                    onPinPress()
                    submitPin()
                }
            },
            isInputEnabled = isVisible && !isSubmitting,
            deleteButtonAppearance = ActionButtonAppearance.Shown,
            onButtonFocusChanged = { button, isFocused ->
                if (isFocused) {
                    focusedButton = button
                } else {
                    focusedButton = null
                }
            },
        )
    }
}

// Helper to extract digit string from a key event
private fun KeyEvent.getDigitClicked(): String? {
    if (this.type != KeyEventType.KeyDown) return null
    val char = utf16CodePoint.toChar()
    return if (char.isDigit()) char.toString() else null
}

private fun KeyEvent.isEnter(): Boolean {
    if (type != KeyEventType.KeyDown) return false
    return key == Key.Enter || key == Key.NumPadEnter
}

private fun KeyEvent.isBackspace(): Boolean {
    if (type != KeyEventType.KeyDown) return false
    return key == Key.Backspace || key == Key.Delete
}

private const val PIN_BULLET = "\u2022"

private fun View.notifyPinTextChanged(
    accessibilityManager: AccessibilityManager,
    previousLength: Int,
    addedDigit: String? = null,
) {
    val isDeletion = addedDigit == null
    if (!accessibilityManager.isEnabled || (isDeletion && previousLength <= 0)) return

    val bulletString = PIN_BULLET.repeat(previousLength)

    val event =
        AccessibilityEvent(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED).apply {
            isEnabled = true
            isPassword = true
            beforeText = bulletString

            if (addedDigit != null) {
                text.add(bulletString + addedDigit)
                addedCount = 1
                removedCount = 0
                fromIndex = previousLength
            } else {
                text.add(PIN_BULLET.repeat(previousLength - 1))
                addedCount = 0
                removedCount = 1
                fromIndex = previousLength - 1
            }
        }

    sendAccessibilityEventUnchecked(event)
}
