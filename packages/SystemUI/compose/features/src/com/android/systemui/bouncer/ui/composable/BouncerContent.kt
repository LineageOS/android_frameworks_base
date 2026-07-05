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

package com.android.systemui.bouncer.ui.composable

import android.app.AlertDialog
import android.content.DialogInterface
import android.security.Flags.secureLockDeviceFlexiglass
import androidx.activity.compose.BackHandler
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import com.android.compose.PlatformButton
import com.android.compose.animation.Easings
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.rememberMutableSceneTransitionLayoutState
import com.android.compose.animation.scene.transitions
import com.android.compose.modifiers.thenIf
import com.android.compose.windowsizeclass.LocalWindowSizeClass
import com.android.systemui.Flags
import com.android.systemui.Flags.focusAnythingOnBouncer2
import com.android.systemui.bouncer.ui.viewmodel.BouncerMessageViewModel
import com.android.systemui.bouncer.ui.viewmodel.BouncerOverlayContentViewModel
import com.android.systemui.bouncer.ui.viewmodel.MessageViewModel
import com.android.systemui.bouncer.ui.viewmodel.PasswordBouncerViewModel
import com.android.systemui.bouncer.ui.viewmodel.PatternBouncerViewModel
import com.android.systemui.bouncer.ui.viewmodel.PinBouncerViewModel
import com.android.systemui.common.shared.model.Text.Companion.loadText
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.fold.ui.viewmodel.FoldPostureViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.securelockdevice.ui.composable.SecureLockDeviceContent
import com.android.systemui.statusbar.phone.SystemUIDialog
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import platform.test.motion.compose.values.MotionTestValueKey
import platform.test.motion.compose.values.MotionTestValues
import platform.test.motion.compose.values.motionTestValues

@Composable
fun ContentScope.BouncerContent(
    viewModel: BouncerOverlayContentViewModel,
    dialogFactory: SystemUIDialog.Factory,
    modifier: Modifier = Modifier,
) {
    val isOneHandedModeSupported by viewModel.isOneHandedModeSupported.collectAsStateWithLifecycle()
    val layout = calculateLayout(isOneHandedModeSupported = isOneHandedModeSupported)

    BouncerContentLayout(layout, viewModel, dialogFactory, modifier = modifier)
}

@Composable
@VisibleForTesting
fun ContentScope.BouncerContentLayout(
    layout: BouncerOverlayLayout,
    viewModel: BouncerOverlayContentViewModel,
    dialogFactory: SystemUIDialog.Factory,
    modifier: Modifier,
) {
    BackHandler(enabled = viewModel.shouldSignOutOnGoBack) { viewModel.onGoBack() }

    if (focusAnythingOnBouncer2()) {
        DisposableEffect(Unit) { onDispose { viewModel.onBouncerContentFocusChanged(false) } }
    }

    Box(
        modifier =
            modifier
                .onKeyEvent(viewModel::onKeyEvent)
                .semantics { customActions = viewModel.accessibilityActions }
                .pointerInput(Unit) { detectTapGestures { viewModel.backgroundTap() } }
                .thenIf(focusAnythingOnBouncer2()) {
                    Modifier.onFocusChanged { viewModel.onBouncerContentFocusChanged(it.hasFocus) }
                }
    ) {
        Box(modifier = Modifier.element(Bouncer.Elements.Content).fillMaxSize()) {
            when (layout) {
                BouncerOverlayLayout.STANDARD_BOUNCER -> StandardLayout(viewModel = viewModel)
                BouncerOverlayLayout.BESIDE_USER_SWITCHER ->
                    BesideUserSwitcherLayout(viewModel = viewModel)

                BouncerOverlayLayout.BELOW_USER_SWITCHER ->
                    BelowUserSwitcherLayout(viewModel = viewModel)

                BouncerOverlayLayout.SPLIT_BOUNCER -> SplitLayout(viewModel = viewModel)
            }

            Dialog(bouncerViewModel = viewModel, dialogFactory = dialogFactory)
        }

        BottomButtons(
            viewModel,
            Modifier.element(Bouncer.Elements.BottomButtons).align(Alignment.BottomStart),
        )
    }
}

@Composable
private fun BottomButtons(
    viewModel: BouncerOverlayContentViewModel,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        if (viewModel.showBackButton) {
            TextButton(
                onClick = viewModel::onGoBack,
                text = stringResource(R.string.back_button_on_bouncer),
                modifier = Modifier.align(Alignment.BottomStart).testTag("BackButton"),
            )
        }
        if (
            viewModel.showForgetPasswordButton ||
                viewModel.showSignInButton ||
                viewModel.showAccessibilityButton
        ) {
            Row(
                modifier = Modifier.align(Alignment.BottomEnd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (viewModel.showForgetPasswordButton) {
                    TextButton(
                        onClick = viewModel::onForgetPasswordClicked,
                        text = stringResource(R.string.forget_password),
                        modifier = Modifier.testTag("ForgetPasswordButton"),
                    )
                }
                if (viewModel.showSignInButton) {
                    FilledTextButton(
                        onClick = viewModel::onSignIn,
                        text = stringResource(R.string.sign_in_button_on_bouncer),
                        modifier = Modifier.testTag("SignInButton"),
                        enabled = viewModel.isSignInButtonEnabled,
                    )
                }
                if (viewModel.showAccessibilityButton) {
                    IconButton(
                        onClick = viewModel::showAccessibilityDialog,
                        imageVector = Icons.Default.AccessibilityNew,
                        contentDescription =
                            stringResource(R.string.accessibility_button_on_bouncer_description),
                        modifier = Modifier.testTag("AccessibilityButton"),
                    )
                }
            }
        }
    }
}

/**
 * Renders the contents of the actual bouncer UI, the area that takes user input to do an
 * authentication attempt, including all messaging UI (directives, reasoning, errors, etc.).
 */
@Composable
private fun ContentScope.StandardLayout(
    viewModel: BouncerOverlayContentViewModel,
    modifier: Modifier = Modifier,
) {
    val isHeightExpanded =
        LocalWindowSizeClass.current.isHeightAtLeastBreakpoint(
            WindowSizeClass.HEIGHT_DP_EXPANDED_LOWER_BOUND
        )

    FoldAware(
        modifier = modifier,
        viewModelFactory = viewModel.foldPostureViewModelFactory,
        isFoldSplitRequired = viewModel.isFoldSplitRequired,
        aboveFold = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                // These spacers are designed to collapse when vertical space is constrained (e.g.,
                // when the IME is visible). For this to work, the parent container of aboveFold
                // must also be set as vertically flexible (weighted).
                DynamicSpacer(height = 92.dp)

                StatusMessage(viewModel = viewModel.message, modifier = Modifier)

                DynamicSpacer(
                    height =
                        when (viewModel.authMethodViewModel) {
                            is PatternBouncerViewModel -> 0.dp
                            else -> if (isHeightExpanded) 96.dp else 64.dp
                        }
                )

                OutputArea(viewModel = viewModel, modifier = Modifier)
            }
        },
        belowFold = {
            if (viewModel.shouldShowSecureLockDeviceBiometricAuth) {
                SecureLockDeviceContent(
                    viewModelFactory = viewModel.secureLockDeviceViewModelFactory,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        InputArea(
                            viewModel = viewModel,
                            pinButtonRowVerticalSpacing = 12.dp,
                            centerPatternDotsVertically = false,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        DynamicSpacer(height = 32.dp)
                        ActionArea(viewModel = viewModel, modifier = Modifier)
                        DynamicSpacer(height = 48.dp)
                    }
                }
            }
        },
        // This makes the aboveFold area participate in the flexible vertical space
        // distribution, ensuring the DynamicSpacer within it can shrink when vertical
        // space is constrained (e.g., by the IME).
        useWeightedAboveFold = viewModel.authMethodViewModel is PasswordBouncerViewModel,
    )
}

/**
 * Renders the bouncer UI in split mode, with half on one side and half on the other side, swappable
 * by double-tapping on the side.
 */
@Composable
private fun ContentScope.SplitLayout(
    viewModel: BouncerOverlayContentViewModel,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxHeight()
                .padding(
                    horizontal = 24.dp,
                    vertical =
                        if (viewModel.authMethodViewModel is PasswordBouncerViewModel) {
                            24.dp
                        } else {
                            48.dp
                        },
                )
    ) {
        // Left side (in left-to-right locales).
        Box(modifier = Modifier.fillMaxHeight().weight(1f)) {
            when (viewModel.authMethodViewModel) {
                is PinBouncerViewModel -> {
                    StatusMessage(
                        viewModel = viewModel.message,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    OutputArea(viewModel = viewModel, modifier = Modifier.align(Alignment.Center))

                    ActionArea(
                        viewModel = viewModel,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(top = 48.dp),
                    )
                }
                is PatternBouncerViewModel -> {
                    StatusMessage(
                        viewModel = viewModel.message,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )

                    ActionArea(
                        viewModel = viewModel,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(vertical = 48.dp),
                    )
                }
                is PasswordBouncerViewModel -> {
                    ActionArea(
                        viewModel = viewModel,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                else -> Unit
            }
        }

        // Right side (in left-to-right locales).
        Box(modifier = Modifier.fillMaxHeight().weight(1f)) {
            if (viewModel.shouldShowSecureLockDeviceBiometricAuth) {
                SecureLockDeviceContent(
                    viewModelFactory = viewModel.secureLockDeviceViewModelFactory,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                when (viewModel.authMethodViewModel) {
                    is PinBouncerViewModel,
                    is PatternBouncerViewModel -> {
                        InputArea(
                            viewModel = viewModel,
                            pinButtonRowVerticalSpacing = 8.dp,
                            centerPatternDotsVertically = true,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    is PasswordBouncerViewModel -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().align(Alignment.Center),
                        ) {
                            StatusMessage(viewModel = viewModel.message)
                            OutputArea(
                                viewModel = viewModel,
                                modifier = Modifier.padding(top = 24.dp),
                            )
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

/**
 * Arranges the bouncer contents and user switcher contents side-by-side, supporting a double tap
 * anywhere on the background to flip their positions.
 */
@Composable
private fun ContentScope.BesideUserSwitcherLayout(
    viewModel: BouncerOverlayContentViewModel,
    modifier: Modifier = Modifier,
) {
    val isLeftToRight = LocalLayoutDirection.current == LayoutDirection.Ltr
    val isInputPreferredOnLeftSide by
        viewModel.isInputPreferredOnLeftSide.collectAsStateWithLifecycle()
    // Swaps the order of user switcher and bouncer input area.
    // Default layout is assumed as user switcher followed by bouncer input area in the direction
    // of layout.
    val isSwapped = isLeftToRight == isInputPreferredOnLeftSide

    val isHeightExpanded =
        LocalWindowSizeClass.current.isHeightAtLeastBreakpoint(
            WindowSizeClass.HEIGHT_DP_EXPANDED_LOWER_BOUND
        )
    val isContainerized = calculateContainerLayout() != null
    val padding =
        when {
            isContainerized -> PaddingValues(vertical = 96.dp)
            isHeightExpanded -> PaddingValues(vertical = 128.dp)
            else -> PaddingValues(top = 56.dp, bottom = 48.dp)
        }

    var swapAnimationEnd by remember { mutableStateOf(false) }

    fun wasEventOnNonInputHalfOfScreen(x: Float, totalWidth: Int): Boolean {
        // Default layout is assumed as user switcher followed by bouncer input area in the
        // direction of layout. Swapped layout means that bouncer input area is first, followed
        // by user switcher in the direction of layout.
        val halfWidth = totalWidth / 2
        return if (x > halfWidth) {
            isLeftToRight && isSwapped
        } else {
            isLeftToRight && !isSwapped
        }
    }

    Row(
        modifier =
            modifier
                .pointerInput(isSwapped, isInputPreferredOnLeftSide) {
                    detectTapGestures(
                        onDoubleTap = { offset ->
                            // Depending on where the user double tapped, switch the elements such
                            // that the non-swapped element is closer to the side that was double
                            // tapped.
                            viewModel.onDoubleTap(
                                wasEventOnNonInputHalfOfScreen(offset.x, size.width)
                            )
                        },
                        onTap = { viewModel.backgroundTap() },
                    )
                }
                .pointerInput(isSwapped, isInputPreferredOnLeftSide) {
                    awaitEachGesture {
                        val downEvent: PointerInputChange = awaitFirstDown()
                        viewModel.onDown(
                            wasEventOnNonInputHalfOfScreen(downEvent.position.x, size.width)
                        )
                    }
                }
                .testTag("BesideUserSwitcherLayout")
                .padding(padding)
    ) {
        val animatedOffset by
            animateFloatAsState(
                targetValue =
                    if (!isSwapped) {
                        // A non-swapped element has its natural placement so it's not offset.
                        0f
                    } else if (isLeftToRight) {
                        // A swapped element has its elements offset horizontally. In the case of
                        // LTR locales, this means pushing the element to the right, hence the
                        // positive number.
                        1f
                    } else {
                        // A swapped element has its elements offset horizontally. In the case of
                        // RTL locales, this means pushing the element to the left, hence the
                        // negative number.
                        -1f
                    },
                label = "offset",
            )

        fun Modifier.swappable(inverted: Boolean = false): Modifier {
            return graphicsLayer {
                    translationX =
                        size.width *
                            animatedOffset *
                            if (inverted) {
                                // A negative sign is used to make sure this is offset in the
                                // direction that's opposite to the direction that the user switcher
                                // is pushed in.
                                -1
                            } else {
                                1
                            }
                    alpha = animatedAlpha(animatedOffset)
                }
                .motionTestValues { animatedAlpha(animatedOffset) exportAs MotionTestValues.alpha }
        }

        UserSwitcher(
            viewModel = viewModel,
            modifier = Modifier.fillMaxHeight().weight(1f).swappable(),
        )

        FoldAware(
            modifier = Modifier.weight(1f).swappable(inverted = true).testTag("FoldAware"),
            viewModelFactory = viewModel.foldPostureViewModelFactory,
            isFoldSplitRequired = viewModel.isFoldSplitRequired,
            aboveFold = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier =
                        Modifier.fillMaxWidth().thenIf(
                            viewModel.authMethodViewModel is PasswordBouncerViewModel
                        ) {
                            Modifier.fillMaxHeight()
                        },
                ) {
                    StatusMessage(viewModel = viewModel.message)
                    OutputArea(viewModel = viewModel, modifier = Modifier.padding(top = 24.dp))
                }
            },
            belowFold = {
                if (viewModel.shouldShowSecureLockDeviceBiometricAuth) {
                    SecureLockDeviceContent(
                        viewModelFactory = viewModel.secureLockDeviceViewModelFactory,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            InputArea(
                                viewModel = viewModel,
                                pinButtonRowVerticalSpacing = 12.dp,
                                centerPatternDotsVertically = true,
                                modifier =
                                    Modifier.padding(top = 24.dp).align(Alignment.BottomCenter),
                            )
                        }

                        ActionArea(
                            viewModel = viewModel,
                            modifier = Modifier.padding(top = 48.dp).testTag("ActionArea"),
                        )
                    }
                }
            },
            useWeightedAboveFold = false,
        )
    }
}

/** Arranges the bouncer contents and user switcher contents one on top of the other, vertically. */
@Composable
private fun ContentScope.BelowUserSwitcherLayout(
    viewModel: BouncerOverlayContentViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))

        UserSwitcher(viewModel = viewModel)

        // Adding a larger Spacer between the UserSwitcher and the PIN/pattern/password elements, if
        // there is extra vertical space to be filled in.
        Spacer(Modifier.weight(3f))

        StatusMessage(viewModel = viewModel.message, modifier = Modifier.padding(top = 48.dp))

        Spacer(Modifier.weight(1f))

        OutputArea(viewModel = viewModel, modifier = Modifier.padding(top = 24.dp))

        Spacer(Modifier.weight(1f))

        if (secureLockDeviceFlexiglass()) {
            Box(modifier = Modifier.fillMaxWidth().weight(10f)) {
                if (viewModel.shouldShowSecureLockDeviceBiometricAuth) {
                    SecureLockDeviceContent(
                        viewModelFactory = viewModel.secureLockDeviceViewModelFactory,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        InputArea(
                            viewModel = viewModel,
                            pinButtonRowVerticalSpacing = 12.dp,
                            centerPatternDotsVertically = true,
                            modifier = Modifier.padding(top = 24.dp),
                        )

                        Spacer(Modifier.weight(1f))

                        ActionArea(viewModel = viewModel, modifier = Modifier.padding(top = 48.dp))

                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            InputArea(
                viewModel = viewModel,
                pinButtonRowVerticalSpacing = 12.dp,
                centerPatternDotsVertically = true,
                modifier = Modifier.padding(top = 24.dp),
            )

            Spacer(Modifier.weight(1f))

            ActionArea(viewModel = viewModel, modifier = Modifier.padding(top = 48.dp))

            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun FoldAware(
    viewModelFactory: FoldPostureViewModel.Factory,
    isFoldSplitRequired: Boolean,
    aboveFold: @Composable BoxScope.() -> Unit,
    belowFold: @Composable BoxScope.() -> Unit,
    useWeightedAboveFold: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel: FoldPostureViewModel =
        rememberViewModel("foldViewModel", context) { viewModelFactory.create(context.displayId) }
    val isSplitAroundTheFold =
        viewModel.foldPosture == FoldPostureViewModel.FoldPosture.Tabletop && isFoldSplitRequired
    val currentSceneKey =
        if (isSplitAroundTheFold) SceneKeys.SplitSceneKey else SceneKeys.ContiguousSceneKey

    val state = rememberMutableSceneTransitionLayoutState(currentSceneKey, SceneTransitions)

    // Update state whenever currentSceneKey has changed.
    LaunchedEffect(state, currentSceneKey) {
        if (currentSceneKey != state.transitionState.currentScene) {
            state.setTargetScene(currentSceneKey, animationScope = this)
        }
    }

    SceneTransitionLayout(state, modifier = modifier, debugName = "FoldAware Bouncer") {
        scene(SceneKeys.ContiguousSceneKey) {
            FoldableScene(
                aboveFold = aboveFold,
                belowFold = belowFold,
                useWeightedAboveFold = useWeightedAboveFold,
            )
        }

        scene(SceneKeys.SplitSceneKey) {
            FoldableScene(aboveFold = aboveFold, belowFold = belowFold, useWeightedAboveFold = true)
        }
    }
}

@Composable
private fun ContentScope.FoldableScene(
    aboveFold: @Composable BoxScope.() -> Unit,
    belowFold: @Composable BoxScope.() -> Unit,
    useWeightedAboveFold: Boolean,
    modifier: Modifier = Modifier,
) {
    val splitRatio =
        LocalResources.current.getFloat(R.dimen.motion_layout_half_fold_bouncer_height_ratio)

    Column(modifier = modifier.fillMaxHeight()) {
        // Content above the fold, when split on a foldable device in a "table top" posture:
        Box(
            modifier =
                Modifier.element(SceneElements.AboveFold).thenIf(useWeightedAboveFold) {
                    Modifier.weight(splitRatio)
                }
        ) {
            aboveFold()
        }

        // Content below the fold, when split on a foldable device in a "table top" posture:
        Box(
            modifier =
                Modifier.element(SceneElements.BelowFold)
                    .weight(
                        if (useWeightedAboveFold) {
                            1 - splitRatio
                        } else {
                            1f
                        }
                    )
        ) {
            belowFold()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatusMessage(viewModel: BouncerMessageViewModel, modifier: Modifier = Modifier) {
    val message: MessageViewModel? by viewModel.message.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        viewModel.onShown()
        onDispose {}
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = modifier.fillMaxWidth()) {
        message?.let { msg ->
            if (msg.isUpdateAnimated) {
                Crossfade(
                    targetState = msg.text,
                    label = "Bouncer primary message",
                    animationSpec = tween(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    StatusMessagePrimaryText(it)
                }
                Crossfade(
                    targetState = msg.secondaryText,
                    label = "Bouncer secondary message",
                    animationSpec = tween(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    StatusMessageSecondaryText(it)
                }
            } else {
                StatusMessagePrimaryText(msg.text)
                StatusMessageSecondaryText(msg.secondaryText)
            }
        }
    }
}

@Composable
private fun StatusMessagePrimaryText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleLargeEmphasized,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun StatusMessageSecondaryText(text: String?, modifier: Modifier = Modifier) {
    Text(
        text = text ?: "",
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleMediumEmphasized,
        overflow = TextOverflow.Ellipsis,
        maxLines = 2,
        textAlign = TextAlign.Center,
        modifier =
            modifier.fillMaxWidth().semantics {
                liveRegion = LiveRegionMode.Polite
                if (text.isNullOrEmpty()) {
                    hideFromAccessibility()
                }
            },
    )
}

/**
 * Renders the user output area, where the user sees what they entered.
 *
 * For example, this can be the PIN shapes or password text field.
 */
@Composable
private fun ContentScope.OutputArea(
    viewModel: BouncerOverlayContentViewModel,
    modifier: Modifier = Modifier,
) {
    when (val nonNullViewModel = viewModel.authMethodViewModel) {
        is PinBouncerViewModel ->
            PinInputDisplay(
                viewModel = nonNullViewModel,
                // The tag is relevant for tests and some a11y tools.
                modifier = modifier.sysuiResTag("pinEntry"),
            )
        // Note that while the `PinInputDisplay` above gets a `pinEntry` resource tag,
        // the corresponding `passwordEntry` resource tag is assigned to a text field within
        // PasswordBouncer.
        is PasswordBouncerViewModel -> PasswordBouncer(viewModel = nonNullViewModel)
        else -> Unit
    }
}

/**
 * Renders the user input area, where the user enters their credentials.
 *
 * For example, this can be the pattern input area or the PIN pad.
 */
@Composable
private fun InputArea(
    viewModel: BouncerOverlayContentViewModel,
    pinButtonRowVerticalSpacing: Dp,
    centerPatternDotsVertically: Boolean,
    modifier: Modifier = Modifier,
) {
    when (val nonNullViewModel = viewModel.authMethodViewModel) {
        is PinBouncerViewModel -> {
            PinPad(
                viewModel = nonNullViewModel,
                verticalSpacing = pinButtonRowVerticalSpacing,
                modifier = modifier,
            )
        }
        is PatternBouncerViewModel -> {
            PatternBouncer(
                viewModel = nonNullViewModel,
                centerDotsVertically = centerPatternDotsVertically,
                modifier = modifier,
            )
        }
        else -> Unit
    }
}

@Composable
private fun ActionArea(viewModel: BouncerOverlayContentViewModel, modifier: Modifier = Modifier) {
    val appearFadeInAnimatable = remember { Animatable(0f) }
    val appearMoveAnimatable = remember { Animatable(0f) }
    val appearAnimationInitialOffset = with(LocalDensity.current) { 80.dp.toPx() }
    val actionAreaTranslationY by
        remember(appearAnimationInitialOffset) {
            derivedStateOf { (1 - appearMoveAnimatable.value) * appearAnimationInitialOffset }
        }

    val actionButtonModel = viewModel.actionButton

    if (actionButtonModel != null) {
        LaunchedEffect(Unit) {
            appearFadeInAnimatable.animateTo(
                targetValue = 1f,
                animationSpec =
                    tween(
                        durationMillis = 450,
                        delayMillis = 133,
                        easing = Easings.LegacyDecelerate,
                    ),
            )
        }
        LaunchedEffect(Unit) {
            appearMoveAnimatable.animateTo(
                targetValue = 1f,
                animationSpec =
                    tween(
                        durationMillis = 450,
                        delayMillis = 133,
                        easing = Easings.StandardDecelerate,
                    ),
            )
        }

        Box(
            modifier =
                modifier
                    .graphicsLayer {
                        // Translate the button up from an initially pushed-down position:
                        translationY = actionAreaTranslationY
                        // Fade the button in:
                        alpha = appearFadeInAnimatable.value
                    }
                    .motionTestValues {
                        appearFadeInAnimatable.value exportAs
                            BouncerMotionTestKeys.bouncerActionButtonAlpha
                        actionAreaTranslationY exportAs
                            BouncerMotionTestKeys.bouncerActionButtonTranslationY
                    }
                    .heightIn(min = 48.dp)
                    .clip(ButtonDefaults.shape)
                    .background(color = MaterialTheme.colorScheme.secondaryContainer)
                    .semantics { role = Role.Button }
                    .combinedClickable(
                        onClick = { viewModel.onActionButtonClicked(actionButtonModel) },
                        onLongClick = { viewModel.onActionButtonLongClicked(actionButtonModel) },
                    )
        ) {
            Text(
                text = stringResource(id = actionButtonModel.labelResId),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.align(Alignment.Center).padding(ButtonDefaults.ContentPadding),
            )
        }
    }
}

@Composable
private fun Dialog(
    bouncerViewModel: BouncerOverlayContentViewModel,
    dialogFactory: SystemUIDialog.Factory,
) {
    val dialogViewModel by bouncerViewModel.dialogViewModel.collectAsStateWithLifecycle()
    var dialog: AlertDialog? by remember { mutableStateOf(null) }

    dialogViewModel?.let { viewModel ->
        if (dialog == null) {
            dialog = dialogFactory.create()
        }
        dialog?.apply {
            setMessage(viewModel.text)
            setButton(DialogInterface.BUTTON_NEUTRAL, context.getString(R.string.ok)) { _, _ ->
                viewModel.onDismiss()
            }
            setCancelable(false)
            setCanceledOnTouchOutside(false)
            show()
        }
    }
        ?: {
            dialog?.dismiss()
            dialog = null
        }
}

/** Renders the UI of the user switcher that's displayed on large screens next to the bouncer UI. */
@Composable
private fun UserSwitcher(viewModel: BouncerOverlayContentViewModel, modifier: Modifier = Modifier) {
    val isUserSwitcherVisible by viewModel.isUserSwitcherVisible.collectAsStateWithLifecycle()
    val dropdownItems by viewModel.userSwitcherDropdown.collectAsStateWithLifecycle(emptyList())
    if (!isUserSwitcherVisible) {
        // Take up the same space as the user switcher normally would, but with nothing inside it.
        Box(modifier = modifier)
        return
    }

    val selectedUserImage by viewModel.selectedUserImage.collectAsStateWithLifecycle(null)
    val userSwitcherIconSize = dimensionResource(R.dimen.bouncer_user_switcher_icon_size)
    val maxUserSwitcherWidth = userSwitcherIconSize + UserSwitcherDropdownExtraWidth
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.sysuiResTag("UserSwitcher"),
    ) {
        selectedUserImage?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(userSwitcherIconSize).sysuiResTag("user_icon"),
            )
        }
        if (
            (Flags.disableUserSwitcherDropdownOnBouncer() ||
                Flags.disableUserSwitcherDropdownOnBouncer2()) && dropdownItems.size <= 1
        ) {
            Spacer(modifier = Modifier.height(24.dp))
            UserNamePill(viewModel = viewModel, maxWidth = maxUserSwitcherWidth)
        } else {
            Spacer(modifier = Modifier.height(30.dp))
            UserSwitcherDropdown(viewModel = viewModel, width = maxUserSwitcherWidth)
        }
    }
}

/**
 * Displays the current user's name in a stylized pill shape. This is used when the user switcher
 * dropdown is disabled.
 */
@Composable
private fun UserNamePill(viewModel: BouncerOverlayContentViewModel, maxWidth: Dp) {
    val selectedUserName by viewModel.selectedUserName.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val userName = getUsernameWithFallback(selectedUserName?.loadText(context))
    Text(
        text = userName,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier.widthIn(max = maxWidth)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(percent = 50),
                )
                .padding(horizontal = 24.dp, vertical = 16.dp),
    )
}

/**
 * Displays the current user's name and an arrow, which can be clicked to expand a dropdown menu for
 * switching users.
 */
@Composable
private fun UserSwitcherDropdown(viewModel: BouncerOverlayContentViewModel, width: Dp) {
    val dropdownItems by viewModel.userSwitcherDropdown.collectAsStateWithLifecycle(emptyList())
    val (isDropdownExpanded, setDropdownExpanded) = remember { mutableStateOf(false) }

    dropdownItems.firstOrNull()?.let { firstDropdownItem ->
        Box {
            PlatformButton(
                modifier =
                    Modifier
                        // Remove the built-in padding applied inside PlatformButton:
                        .padding(vertical = 0.dp)
                        .width(width)
                        .height(UserSwitcherDropdownHeight),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                onClick = {
                    viewModel.onUserSwitcherDropdown()
                    setDropdownExpanded(!isDropdownExpanded)
                },
            ) {
                val context = LocalContext.current
                val userName = getUsernameWithFallback(firstDropdownItem.text.loadText(context))
                Text(
                    text = userName,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.weight(1f))

                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp).sysuiResTag("user_switcher_anchor"),
                )
            }

            UserSwitcherDropdownMenu(
                isExpanded = isDropdownExpanded,
                items = dropdownItems,
                dropDownWidth = width,
                onDismissed = {
                    viewModel.onUserSwitcherDropdown()
                    setDropdownExpanded(false)
                },
            )
        }
    }
}

/**
 * Renders the dropdown menu that displays the actual users and/or user actions that can be
 * selected.
 */
@Composable
private fun UserSwitcherDropdownMenu(
    isExpanded: Boolean,
    items: List<BouncerOverlayContentViewModel.UserSwitcherDropdownItemViewModel>,
    dropDownWidth: Dp,
    onDismissed: () -> Unit,
) {
    val context = LocalContext.current

    DropdownMenu(
        expanded = isExpanded,
        onDismissRequest = onDismissed,
        offset = DpOffset(x = 0.dp, y = -UserSwitcherDropdownHeight),
        modifier = Modifier.width(dropDownWidth).sysuiResTag("user_list_dropdown"),
        shape = RoundedCornerShape(28.dp),
    ) {
        items.forEach { userSwitcherDropdownItem ->
            DropdownMenuItem(
                modifier = Modifier.sysuiResTag("user_switcher_item"),
                leadingIcon = {
                    Icon(
                        icon = userSwitcherDropdownItem.icon,
                        tint = Color.Unspecified, // Preserve the icon's original colors.
                        modifier = Modifier.size(28.dp),
                    )
                },
                text = {
                    val userName =
                        getUsernameWithFallback(userSwitcherDropdownItem.text.loadText(context))
                    Text(
                        text = userName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                onClick = {
                    onDismissed()
                    userSwitcherDropdownItem.onClick()
                },
            )
        }
    }
}

/**
 * A flexible spacer that collapses when vertical space is constrained.
 *
 * This spacer will occupy up to the given [height], but shrinks to 0.dp when there is insufficient
 * vertical space (e.g., when the IME appears).
 */
@Composable
private fun ColumnScope.DynamicSpacer(height: Dp) {
    Spacer(modifier = Modifier.weight(1f, fill = false).height(height))
}

@Composable
private fun TextButton(onClick: () -> Unit, text: String, modifier: Modifier = Modifier) {
    BouncerTonalButton(onClick = onClick, modifier = modifier) {
        Text(text = text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun FilledTextButton(
    onClick: () -> Unit,
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    BouncerFilledButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Text(text = text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun IconButton(
    onClick: () -> Unit,
    imageVector: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    BouncerTonalButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun BouncerTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.padding(24.dp),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        content = content,
    )
}

@Composable
private fun BouncerFilledButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.padding(24.dp),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        enabled = enabled,
        content = content,
    )
}

@Composable
private fun getUsernameWithFallback(userName: String?): String {
    return if (userName.isNullOrEmpty()) stringResource(id = R.string.bouncer_username_fallback)
    else userName
}

/**
 * Calculates an alpha for the user switcher and bouncer such that it's at `1` when the offset of
 * the two reaches a stopping point but `0` in the middle of the transition.
 */
private fun animatedAlpha(offset: Float): Float {
    // Describes a curve that is made of two parabolic U-shaped curves mirrored horizontally around
    // the y-axis. The U on the left runs between x = -1 and x = 0 while the U on the right runs
    // between x = 0 and x = 1.
    //
    // The minimum values of the curves are at -0.5 and +0.5.
    //
    // Both U curves are vertically scaled such that they reach the points (-1, 1) and (1, 1).
    //
    // Breaking it down, it's y = a×(|x|-m)²+b, where:
    // x: the offset
    // y: the alpha
    // m: x-axis center of the parabolic curves, where the minima are.
    // b: y-axis offset to apply to the entire curve so the animation spends more time with alpha =
    // 0.
    // a: amplitude to scale the parabolic curves to reach y = 1 at x = -1, x = 0, and x = +1.
    val m = 0.5f
    val b = -0.25
    val a = (1 - b) / m.pow(2)

    return max(0f, (a * (abs(offset) - m).pow(2) + b).toFloat())
}

private val UserSwitcherDropdownExtraWidth = 2 * 29.dp
private val UserSwitcherDropdownHeight = 60.dp

private object SceneKeys {
    val ContiguousSceneKey = SceneKey("default")
    val SplitSceneKey = SceneKey("split")
}

private object SceneElements {
    val AboveFold = ElementKey("above_fold")
    val BelowFold = ElementKey("below_fold")
}

private val SceneTransitions = transitions {
    from(SceneKeys.ContiguousSceneKey, to = SceneKeys.SplitSceneKey) { spec = tween() }
}

@VisibleForTesting
object BouncerMotionTestKeys {
    val bouncerActionButtonAlpha = MotionTestValueKey<Float>("bouncerContentActionBtnAlpha")
    val bouncerActionButtonTranslationY =
        MotionTestValueKey<Float>("bouncerContentActionBtnTranslationY")
    val bouncerContentAlpha = MotionTestValueKey<Float>("bouncerContentAlpha")
}
