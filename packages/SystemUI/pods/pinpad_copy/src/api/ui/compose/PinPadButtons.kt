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

package com.android.systemui.pinpad.ui.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.textEntryKey
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import com.android.compose.animation.Easings
import com.android.compose.modifiers.thenIf
import com.android.systemui.Flags.composeFocusRingsOnLockScreen
import com.android.systemui.Flags.focusAnythingOnBouncer2
import com.android.systemui.bouncer.shared.constants.PinBouncerConstants
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.pinpad.ui.viewmodel.ActionButtonAppearance
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.DurationUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun DigitButton(
    digit: Int,
    isInputEnabled: Boolean,
    onClicked: (Int) -> Unit,
    onPointerDown: () -> Unit,
    scaling: () -> Float,
    isAnimationEnabled: Boolean,
    backgroundColor: Color,
    modifier: Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val textScaleX by
        animateFloatAsState(
            targetValue =
                if (isPressed) {
                    PinBouncerConstants.Animation.pressedTextScaleX
                } else {
                    PinBouncerConstants.Animation.normalTextScaleX
                }
        )
    PinPadButton(
        interactionSource = interactionSource,
        onClicked = { onClicked(digit) },
        buttonText = digit.toString(),
        isEnabled = isInputEnabled,
        backgroundColor = backgroundColor,
        foregroundColor = colorResource(PinBouncerConstants.Color.digit),
        isAnimationEnabled = isAnimationEnabled,
        onPointerDown = onPointerDown,
        modifier =
            modifier.graphicsLayer {
                val scale = if (isAnimationEnabled) scaling() else 1f
                scaleX = scale
                scaleY = scale
            },
    ) { contentColor ->
        BasicText(
            text = digit.toString(),
            style = MaterialTheme.typography.labelSmallEmphasized.merge(fontSize = 32.sp),
            color = { contentColor() },
            modifier = Modifier.graphicsLayer { scaleX = textScaleX },
        )
    }
}

@Composable
fun ActionButton(
    icon: Icon,
    isInputEnabled: Boolean,
    onClicked: () -> Unit,
    onClickLabel: String? = null,
    elementId: String,
    onPointerDown: () -> Unit,
    onLongPressed: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    appearance: ActionButtonAppearance,
    scaling: () -> Float,
    backgroundColor: Color,
    modifier: Modifier,
) {
    val isHidden = appearance == ActionButtonAppearance.Hidden
    val hiddenAlpha by animateFloatAsState(if (isHidden) 0f else 1f, label = "Action button alpha")

    val foregroundColor = colorResource(PinBouncerConstants.Color.action)

    val backgroundColorOrTransparentWhenHidden =
        when (appearance) {
            ActionButtonAppearance.Shown -> backgroundColor
            else -> Color.Transparent
        }

    PinPadButton(
        onClicked = onClicked,
        onClickLabel = onClickLabel,
        contentDescription = icon.contentDescription?.load(),
        onLongPressed = onLongPressed,
        isEnabled = isInputEnabled && !isHidden,
        backgroundColor = backgroundColorOrTransparentWhenHidden,
        foregroundColor = foregroundColor,
        isAnimationEnabled = true,
        elementId = elementId,
        onPointerDown = onPointerDown,
        onLongClickLabel = onLongClickLabel,
        modifier =
            modifier.graphicsLayer {
                alpha = hiddenAlpha
                val scale = scaling()
                scaleX = scale
                scaleY = scale
            },
    ) { contentColor ->
        Icon(icon = icon, tint = contentColor)
    }
}

@Composable
private fun PinPadButton(
    onClicked: () -> Unit,
    onClickLabel: String? = null,
    buttonText: String? = null,
    contentDescription: String? = null,
    isEnabled: Boolean,
    backgroundColor: Color,
    foregroundColor: Color,
    isAnimationEnabled: Boolean,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    onPointerDown: () -> Unit,
    elementId: String? = null,
    onLongPressed: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    content: @Composable (contentColor: () -> Color) -> Unit,
) {
    val isPressed by interactionSource.collectIsPressedAsState()

    val indication =
        if (composeFocusRingsOnLockScreen()) {
            ripple(focusRingShape = CircleShape, enablePressIndication = false)
        } else {
            LocalIndication.current.takeUnless { isPressed }
        }

    // Pin button animation specification is asymmetric: fast animation to the pressed state, and a
    // slow animation upon release. Note that isPressed is guaranteed to be true for at least the
    // press animation duration (see below in detectTapGestures).
    val animEasing = if (isPressed) pinButtonPressedEasing else pinButtonReleasedEasing
    val animDurationMillis =
        (if (isPressed) pinButtonPressedDuration else pinButtonReleasedDuration).toInt(
            DurationUnit.MILLISECONDS
        )

    // Fraction of the total height of the button that the corner radius should be. Note that a
    // value of 0.5 will make the button a perfect circle while any value below that will make it
    // into a square with rounded corners.
    val cornerRadiusFraction: Float by
        animateFloatAsState(
            if (isAnimationEnabled && isPressed) 0.25f else 0.5f,
            label = "PinButton round corners",
            animationSpec = tween(animDurationMillis, easing = animEasing),
        )
    val colorAnimationSpec: AnimationSpec<Color> = tween(animDurationMillis, easing = animEasing)
    val containerColor: Color by
        animateColorAsState(
            when {
                isAnimationEnabled && isPressed ->
                    colorResource(PinBouncerConstants.Color.bgPressed)
                !isEnabled -> backgroundColor.copy(alpha = 0.18f)
                else -> backgroundColor
            },
            label = "Pin button container color",
            animationSpec = colorAnimationSpec,
        )
    val contentColor =
        animateColorAsState(
            when {
                isAnimationEnabled && isPressed ->
                    colorResource(PinBouncerConstants.Color.digitPressed)
                !isEnabled -> foregroundColor.copy(alpha = 0.38f)
                else -> foregroundColor
            },
            label = "Pin button container color",
            animationSpec = colorAnimationSpec,
        )

    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .thenIf(isEnabled) {
                    if (focusAnythingOnBouncer2()) {
                        Modifier.focusable(interactionSource = interactionSource)
                    } else {
                        Modifier.focusRequester(FocusRequester.Default).focusable()
                    }
                }
                .sizeIn(maxWidth = pinButtonMaxSize, maxHeight = pinButtonMaxSize)
                .aspectRatio(1f)
                .drawBehind {
                    drawRoundRect(
                        color = containerColor,
                        cornerRadius = CornerRadius(cornerRadiusFraction * size.height),
                    )
                }
                .clip(CircleShape)
                .hoverable(interactionSource = interactionSource, enabled = isEnabled)
                .thenIf(elementId != null) { Modifier.sysuiResTag(elementId!!) }
                .pinPadButtonInput(
                    isEnabled = isEnabled,
                    onPointerDown = onPointerDown,
                    onClicked = onClicked,
                    onClickLabel = onClickLabel,
                    onLongPressed = onLongPressed,
                    onLongClickLabel = onLongClickLabel,
                    interactionSource = interactionSource,
                    indication = indication,
                    additionalSemantics = {
                        textEntryKey()
                        if (!isEnabled) {
                            disabled()
                        }
                        buttonText?.let { this.text = AnnotatedString(it) }
                        contentDescription?.let { this.contentDescription = it }
                    },
                ),
    ) {
        content(contentColor::value)
    }
}

private fun Modifier.pinPadButtonInput(
    isEnabled: Boolean,
    onPointerDown: () -> Unit,
    onClicked: () -> Unit,
    onClickLabel: String?,
    onLongPressed: (() -> Unit)?,
    onLongClickLabel: String?,
    interactionSource: MutableInteractionSource,
    indication: Indication?,
    additionalSemantics: SemanticsPropertyReceiver.() -> Unit = {},
): Modifier {
    // clearAndSetSemantics is used to ensure that only one node is created for this element in the
    // semantics tree. `semantics(mergeDescendants = true)` did not have the desired effect (see
    // b/522795336 for details).
    return this.clearAndSetSemantics {
            role = Role.Button
            if (isEnabled) {
                this.onClick(
                    action = {
                        onClicked()
                        true
                    },
                    label = onClickLabel,
                )
                onLongPressed?.let {
                    this.onLongClick(
                        action = {
                            it()
                            true
                        },
                        label = onLongClickLabel,
                    )
                }
            }
            additionalSemantics()
        }
        .thenIf(isEnabled) {
            Modifier.indication(interactionSource, indication).pointerInput(
                onPointerDown,
                onClicked,
                onClickLabel,
                onLongPressed,
                onLongClickLabel,
                interactionSource,
            ) {
                coroutineScope {
                    awaitPointerEventScope {
                        // This becomes true when the pointer was moved so far that the
                        // gesture can no longer be a click or a long press.
                        var movedTooFar = false
                        // The position of the down event from the current gesture.
                        var downPosition = Offset.Zero
                        // Becomes true when the button has already been long-clicked. This
                        // is read in the "up" case to prevent reporting a normal click if
                        // there was already a long click.
                        var longClicked = false
                        // The Job housing the coroutine that will trigger a long press if
                        // the pointer was held down long enough.
                        //
                        // This Job will get canceled if the pointer is released before the
                        // long click duration elapses.
                        var longClickJob: Job? = null

                        var downInteraction: PressInteraction.Press? = null

                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.fastForEach { change ->
                                if (change.changedToDown()) {
                                    downPosition = change.position

                                    // Animate a ripple to show the user that their press
                                    // has been acknowledged.
                                    downInteraction =
                                        PressInteraction.Press(downPosition).also {
                                            launch { interactionSource.emit(it) }
                                        }

                                    movedTooFar = false
                                    longClicked = false

                                    onLongPressed?.let {
                                        // Start a long click "timer" such that if the user
                                        // keeps holding down the pointer, it eventually
                                        // triggers a long click.
                                        longClickJob = launch {
                                            delay(viewConfiguration.longPressTimeoutMillis)
                                            longClicked = true
                                            downInteraction.let {
                                                launch {
                                                    interactionSource.emit(
                                                        PressInteraction.Release(it)
                                                    )
                                                }
                                            }
                                            onLongPressed()
                                        }
                                    }
                                    onPointerDown()
                                }

                                if (change.positionChanged()) {
                                    if (!movedTooFar) {
                                        val distanceMoved =
                                            (change.position - downPosition).getDistance()
                                        if (distanceMoved >= viewConfiguration.touchSlop * 4f) {
                                            // The held pointer has been moved enough
                                            // such that it shouldn't become a click or
                                            // a long click any longer.
                                            movedTooFar = true
                                            longClickJob?.cancel()
                                            downInteraction?.let {
                                                launch {
                                                    interactionSource.emit(
                                                        PressInteraction.Cancel(it)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (change.changedToUp()) {
                                    if (!movedTooFar && !longClicked) {
                                        // The held pointer was released before the long click
                                        // occurred and wasn't moved too far. This is an actual
                                        // click.
                                        longClickJob?.cancel()
                                        downInteraction?.let {
                                            launch {
                                                interactionSource.emit(PressInteraction.Release(it))
                                            }
                                        }
                                        onClicked()
                                    }
                                }

                                change.consume()
                            }
                        }
                    }
                }
            }
        }
}

/** Maximum size (width and height) of each PIN pad button. */
private val pinButtonMaxSize = 84.dp

// Pin button motion spec: http://shortn/_9TTIG6SoEa
private val pinButtonPressedDuration = 100.milliseconds
private val pinButtonPressedEasing = Easings.Linear
private val pinButtonReleasedDuration = 420.milliseconds
private val pinButtonReleasedEasing = Easings.Standard
