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

@file:OptIn(ExperimentalComposeUiApi::class)

package com.android.systemui.bouncer.ui.composable

import android.os.Flags
import android.view.View
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.Flags.bouncerImeTransitionSync
import com.android.systemui.Flags.focusAnythingOnBouncer2
import com.android.systemui.bouncer.ui.viewmodel.PasswordBouncerViewModel
import com.android.systemui.common.ui.compose.SelectedUserAwareLocalContext
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.inputmethod.data.model.InputMethodModel
import com.android.systemui.res.R
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.ui.composable.syncImeWithTransition
import com.android.systemui.scene.ui.composable.transitions.BOUNCER_INITIAL_TRANSLATION
import com.android.systemui.user.useraware.ui.compose.SelectedUserAwareInputConnection
import kotlinx.coroutines.awaitCancellation

/** UI for the input part of a password-requiring version of the bouncer. */
@Composable
internal fun ContentScope.PasswordBouncer(
    viewModel: PasswordBouncerViewModel,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }

    RequestFocus(focusRequester = focusRequester, viewModel = viewModel)

    if (Flags.fixMainThreadBlockingOnFirstUnlock()) {
        // Disable OS-level autofill for the password bouncer to prevent the framework
        // from trying to scrape or provide autofill suggestions on the lockscreen.
        //
        // DisposableEffect safely applies this View mutation and ensures the original state is
        // restored when the bouncer is removed.
        val view = LocalView.current
        DisposableEffect(view) {
            val previousImportantForAutofill = view.importantForAutofill
            view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            onDispose { view.importantForAutofill = previousImportantForAutofill }
        }
    }

    val isImeSwitcherButtonVisible by
        viewModel.isImeSwitcherButtonVisible.collectAsStateWithLifecycle()
    val imeSubtype = viewModel.imeSubtype
    val isPasswordRevealed by viewModel.isPasswordRevealed.collectAsStateWithLifecycle()
    val selectedUserId: Int = viewModel.selectedUserId

    if (!focusAnythingOnBouncer2()) {
        DisposableEffect(Unit) { onDispose { viewModel.resetTextFieldFocus() } }
    }

    LaunchedEffect(viewModel.animateFailure) {
        if (viewModel.animateFailure) {
            // We don't currently have a failure animation for password, just consume it:
            viewModel.onFailureAnimationShown()
        }
    }

    val textColor = MaterialTheme.colorScheme.onSurface
    val textFieldBackground = LocalAndroidColorScheme.current.surfaceEffect1
    val accessibilityLabel = stringResource(R.string.keyguard_accessibility_password)
    val initialTranslationPx = with(LocalDensity.current) { BOUNCER_INITIAL_TRANSLATION.toPx() }
    val imeProgressCalculator =
        remember(initialTranslationPx) { VerticalImeProgressCalculator(initialTranslationPx) }

    DisableSoftKeyboardWhenNotVisible(viewModel) {
        SelectedUserAwareInputConnection(selectedUserId) {
            SelectedUserAwareLocalContext(selectedUserId) {
                OutlinedSecureTextField(
                    state = viewModel.textFieldState,
                    enabled = viewModel.isInputEnabled(),
                    textStyle =
                        LocalTextStyle.current.copy(
                            textAlign =
                                if (hasAnyTrailingIcons(viewModel, isImeSwitcherButtonVisible))
                                    TextAlign.Start
                                else TextAlign.Center
                        ),
                    keyboardOptions =
                        KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                    onKeyboardAction = { viewModel.onAuthenticateKeyPressed() },
                    textObfuscationMode = viewModel.textObfuscationMode,
                    modifier =
                        modifier
                            .width(dimensionResource(id = R.dimen.keyguard_password_field_width))
                            // The tag is relevant for tests and some a11y tools.
                            .sysuiResTag("passwordEntry")
                            .focusRequester(focusRequester)
                            .thenIf(!focusAnythingOnBouncer2()) {
                                Modifier.onFocusChanged {
                                    viewModel.onTextFieldFocusChanged(it.isFocused)
                                }
                            }
                            .semantics {
                                isTraversalGroup = true
                                contentDescription = accessibilityLabel
                                password()
                                if (viewModel.textObfuscationMode != TextObfuscationMode.Visible) {
                                    val maskedText =
                                        AnnotatedString(
                                            PinInputBullet.repeat(
                                                viewModel.textFieldState.text.length
                                            )
                                        )
                                    editableText = maskedText
                                    text = maskedText
                                }
                            }
                            .thenIf(bouncerImeTransitionSync()) {
                                Modifier.syncImeWithTransition(
                                    contentScope = this@PasswordBouncer,
                                    elementKey = Bouncer.Elements.Content,
                                    targetContentKey = Overlays.Bouncer,
                                    progressCalculator = imeProgressCalculator,
                                )
                            }
                            .onInterceptKeyBeforeSoftKeyboard { keyEvent ->
                                if (keyEvent.key == Key.Back) {
                                    viewModel.onImeDismissed()
                                    true
                                } else {
                                    false
                                }
                            },
                    trailingIcon =
                        if (hasAnyTrailingIcons(viewModel, isImeSwitcherButtonVisible)) {
                            {
                                TrailingIcons(
                                    viewModel,
                                    isImeSwitcherButtonVisible,
                                    isPasswordRevealed,
                                    imeSubtype,
                                )
                            }
                        } else null,
                    shape = RoundedCornerShape(28.dp),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = textFieldBackground,
                            unfocusedContainerColor = textFieldBackground,
                            disabledContainerColor = textFieldBackground,
                            focusedTextColor = textColor,
                            unfocusedTextColor = textColor,
                            focusedBorderColor = MaterialTheme.colorScheme.secondary,
                            unfocusedBorderColor = Color.Transparent,
                            disabledBorderColor = Color.Transparent,
                            cursorColor = textColor,
                        ),
                )
            }
        }
    }
}

private fun hasAnyTrailingIcons(
    viewModel: PasswordBouncerViewModel,
    isImeSwitcherButtonVisible: Boolean,
): Boolean {
    if (!viewModel.isMoreIndicatorsAndButtonsEnabled) {
        return isImeSwitcherButtonVisible
    }

    return true
}

@Composable
private fun TrailingIcons(
    viewModel: PasswordBouncerViewModel,
    isImeSwitcherButtonVisible: Boolean,
    isPasswordRevealed: Boolean,
    subtype: InputMethodModel.Subtype?,
) {
    val iconColor = MaterialTheme.colorScheme.onSecondaryContainer
    val iconBackground = MaterialTheme.colorScheme.secondaryContainer

    if (!viewModel.isMoreIndicatorsAndButtonsEnabled) {
        if (isImeSwitcherButtonVisible) {
            ImeSwitcherButton(viewModel, iconColor, iconBackground, subtype)
        }
        return
    }

    Row() {
        if (isImeSwitcherButtonVisible) {
            ImeSwitcherButton(viewModel, iconColor, iconBackground, subtype)
        }
        IconButton(
            onClick = {
                if (isPasswordRevealed) {
                    viewModel.onHidePasswordButtonClicked()
                } else {
                    viewModel.onRevealPasswordButtonClicked()
                }
            },
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    contentColor = iconColor,
                    containerColor = iconBackground,
                ),
        ) {
            Icon(
                imageVector =
                    if (isPasswordRevealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription =
                    stringResource(
                        if (isPasswordRevealed) R.string.accessibility_hide_password
                        else R.string.accessibility_show_password
                    ),
                // 24p matches the size of ImeSwitcherButton's icon
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** Button for changing the password input method (IME). */
@Composable
private fun ImeSwitcherButton(
    viewModel: PasswordBouncerViewModel,
    iconColor: Color,
    iconBackground: Color,
    subtype: InputMethodModel.Subtype?,
) {
    val context = LocalContext.current
    val subtypeIcon =
        subtype?.icon?.let { icon ->
            android.graphics.drawable.Icon.createWithResource(icon.packageName, icon.resId)
                .loadDrawable(context)
        }

    IconButton(
        onClick = { viewModel.onImeSwitcherButtonClicked(context.displayId) },
        colors =
            IconButtonDefaults.filledIconButtonColors(
                contentColor = iconColor,
                containerColor = iconBackground,
            ),
    ) {
        when {
            subtypeIcon != null -> {
                Icon(
                    painter = rememberDrawablePainter(subtypeIcon),
                    contentDescription = stringResource(R.string.accessibility_ime_switch_button),
                    tint = iconColor,
                )
            }
            !subtype?.shortLabel.isNullOrBlank() -> {
                Text(
                    text = subtype.shortLabel!!,
                    color = iconColor,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            else -> {
                Icon(
                    painter = painterResource(id = R.drawable.ic_lockscreen_ime),
                    contentDescription = stringResource(R.string.accessibility_ime_switch_button),
                    tint = iconColor,
                )
            }
        }
    }
}

/**
 * (Re)requests focus as needed. Done as a separate `@Composable` function to make sure that the
 * caller doesn't need to recompose every time the state in the view-model is changed.
 */
@Composable
private fun RequestFocus(focusRequester: FocusRequester, viewModel: PasswordBouncerViewModel) {
    val isTextFieldFocusRequested = viewModel.isTextFieldFocusRequested
    LaunchedEffect(isTextFieldFocusRequested) {
        if (isTextFieldFocusRequested) {
            focusRequester.requestFocus()
        }
    }
}

/** Disables the visibility of the IME when the bouncer is not visible. */
@Composable
fun ContentScope.DisableSoftKeyboardWhenNotVisible(
    viewModel: PasswordBouncerViewModel,
    content: @Composable () -> Unit,
) {
    val shouldImeBeVisible by remember {
        derivedStateOf { shouldImeBeVisible(layoutState.transitionState) }
    }
    DisableSoftKeyboard(!shouldImeBeVisible, viewModel) { content() }
}

/** Disables the visibility of the IME without affecting the text field focus. */
@Composable
private fun DisableSoftKeyboard(
    disabled: Boolean,
    viewModel: PasswordBouncerViewModel,
    content: @Composable () -> Unit,
) {
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            viewModel.logImeInterception(disabled)
            if (disabled) {
                awaitCancellation()
            } else {
                nextHandler.startInputMethod(request)
            }
        }
    ) {
        content()
    }
}

/** Determines when IME should become visible based on the transition state. */
private fun shouldImeBeVisible(transitionState: TransitionState): Boolean {
    if (transitionState.isIdle(Overlays.Bouncer)) return true

    val transition = transitionState as? TransitionState.Transition

    if (bouncerImeTransitionSync()) {
        // Permit IME soft keyboard start immediately during transitions. Returning true
        // prevents the DisableSoftKeyboard wrapper from intercepting and cancelling the IME,
        // allowing the ImeTransitionSyncModifier to request and drive the window insets animation.
        return transitionState.isTransitioningFromOrTo(Overlays.Bouncer)
    }

    val progressThresholdForShowingIME = 0.75
    if (transition?.isTransitioning(to = Overlays.Bouncer) == true) {
        return when {
            // Flings/swipes to open the bouncer, wait until transition is idle to show IME.
            transitionState.isInitiatedByUserInput -> false

            // programmatic transitions
            else -> transitionState.progress >= progressThresholdForShowingIME
        }
    }

    if (transition?.isTransitioning(from = Overlays.Bouncer) == true) {
        return transitionState.progress < progressThresholdForShowingIME
    }

    return false
}
