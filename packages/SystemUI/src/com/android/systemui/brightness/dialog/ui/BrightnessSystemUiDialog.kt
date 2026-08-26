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

package com.android.systemui.brightness.dialog.ui

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags
import com.android.systemui.brightness.dialog.shared.BrightnessDialogDimensions
import com.android.systemui.brightness.dialog.shared.brightnessDialogPaddings
import com.android.systemui.brightness.dialog.shared.flag.BrightnessSystemUiDialogFlag
import com.android.systemui.brightness.dialog.ui.viewmodel.BrightnessDialogViewModel
import com.android.systemui.brightness.ui.compose.BrightnessSliderContainer
import com.android.systemui.brightness.ui.compose.BrightnessSliderDimensions
import com.android.systemui.brightness.ui.compose.ContainerColors
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/**
 * A [SystemUIDialog.Delegate] responsible for the visual implementation of the Brightness Dialog.
 *
 * This class handles the window configuration, sizing logic, and Compose content rendering for the
 * brightness slider. It uses [SystemUIDialogFactory] to create the underlying dialog.
 */
class BrightnessSystemUiDialog
@AssistedInject
constructor(
    private val windowManager: WindowManager,
    private val dialogFactory: SystemUIDialogFactory,
    private val brightnessSliderViewModelFactory: BrightnessSliderViewModel.Factory,
    private val dialogViewModelFactory: BrightnessDialogViewModel.Factory,
    @Assisted(TRIGGERED_BY_BRIGHTNESS_KEY) private val triggeredByBrightnessKey: Boolean,
    @Assisted private val triggerWindowToken: android.os.IBinder?,
    @Assisted(IS_EXPANDED_AUDIO_TILE_DETAILS_ENABLED)
    private val isExpandedAudioTileDetailsEnabled: Boolean,
) : SystemUIDialog.Delegate {

    override fun createDialog(): SystemUIDialog {
        BrightnessSystemUiDialogFlag.expectInNewMode()
        return dialogFactory.create(dismissOnDeviceLock = true, dialogDelegate = this) {
            PlatformTheme { Content(it) }
        }
    }

    override fun beforeCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
        dialog.setShowForAllUsers(true)
        dialog.window?.apply {
            // Configure Flags and Background
            addPrivateFlags(WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
            val focusableFlag =
                if (Flags.brightnessDialogNotFocusable()) {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                } else {
                    0
                }
            addFlags(
                focusableFlag or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            )
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setBackgroundDrawableResource(android.R.color.transparent)

            if (isExpandedAudioTileDetailsEnabled) {
                setGravity(Gravity.TOP or Gravity.END)
            } else {
                if (triggerWindowToken != null) {
                    attributes.token = triggerWindowToken
                    attributes.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
                }
                setGravity(Gravity.TOP or Gravity.START)
            }

            // Configure Attributes
            attributes = attributes.apply {
                title = dialog.context.getString(R.string.brightness_dialog_title)
                if (isExpandedAudioTileDetailsEnabled) {
                    x =
                        dialog.context.resources.getDimensionPixelSize(
                            R.dimen.brightness_dialog_margin_end
                        )
                    y =
                        dialog.context.resources.getDimensionPixelSize(
                            R.dimen.brightness_dialog_margin_top
                        )
                }
                windowAnimations = R.style.Animation_SystemUiDialogFade
                fitInsetsTypes = WindowInsets.Type.systemBars()
                receiveInsetsIgnoringZOrder = true
            }
        }
    }

    override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
        val decorView = dialog.window?.decorView
        decorView?.setOnApplyWindowInsetsListener { view, insets ->
            val insetsValues =
                insets.getInsets(
                    WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.navigationBars() or
                        WindowInsets.Type.statusBars()
                )
            view.setPadding(
                insetsValues.left,
                insetsValues.top,
                insetsValues.right,
                insetsValues.bottom,
            )
            WindowInsets.CONSUMED
        }

        (decorView as? ViewGroup)?.apply {
            clipChildren = false
            clipToPadding = false
            val bounds = Rect()
            addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                bounds.set(0, 0, right - left, bottom - top)
                v.systemGestureExclusionRects = listOf(bounds)
            }
        }
    }

    override fun getWidth(dialog: SystemUIDialog): Int {
        val resources = dialog.context.resources
        return when {
            isExpandedAudioTileDetailsEnabled ->
                resources.getDimensionPixelSize(R.dimen.brightness_dialog_expanded_width)
            triggerWindowToken != null -> WindowManager.LayoutParams.MATCH_PARENT
            triggeredByBrightnessKey &&
                resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ->
                getWindowAvailableWidth() / 2
            else -> getWindowAvailableWidth()
        }
    }

    override fun getHeight(dialog: SystemUIDialog): Int = WRAP_CONTENT

    override fun shouldStashTaskbar(dialog: SystemUIDialog): Boolean = false

    @Composable
    fun Content(dialog: SystemUIDialog) {
        val viewModel = rememberViewModel(TAG) { dialogViewModelFactory.create() }
        val horizontalPadding =
            if (isExpandedAudioTileDetailsEnabled) {
                dimensionResource(R.dimen.brightness_dialog_expanded_horizontal_padding)
            } else {
                dimensionResource(R.dimen.brightness_dialog_horizontal_padding)
            }
        Box(
            modifier =
                Modifier.padding(horizontal = horizontalPadding)
                    .sysUiResTagContainer()
                    .sysuiResTag(RES_ID_BRIGHTNESS_DIALOG_SLIDER)
                    .onPreviewKeyEvent { keyEvent ->
                        val isArrowKey =
                            keyEvent.key == Key.DirectionLeft || keyEvent.key == Key.DirectionRight
                        if (isArrowKey) {
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                viewModel.onUserInteraction(isPressed = true)
                            } else if (keyEvent.type == KeyEventType.KeyUp) {
                                viewModel.onUserInteraction(isPressed = false)
                            }
                        }
                        false // Let the event propagate to the slider
                    }
                    .pointerInput(triggeredByBrightnessKey) {
                        if (!triggeredByBrightnessKey) return@pointerInput
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val isDown = event.changes.any { it.changedToDown() }
                                val isUp = event.changes.any { it.changedToUp() }

                                if (isDown) {
                                    viewModel.onUserInteraction(isPressed = true)
                                } else if (isUp) {
                                    viewModel.onUserInteraction(isPressed = false)
                                }
                            }
                        }
                    }
        ) {
            val sliderViewModel =
                rememberViewModel(traceName = "BrightnessDialog.viewModel") {
                    brightnessSliderViewModelFactory.create(false)
                }
            val sliderDimensions =
                if (isExpandedAudioTileDetailsEnabled) {
                    BrightnessDialogDimensions.expandedAudioDialogDimensions
                } else {
                    BrightnessSliderDimensions.Default
                }
            val showNightlightButton =
                isExpandedAudioTileDetailsEnabled && viewModel.isNightLightButtonVisible
            val sliderPaddings = brightnessDialogPaddings(isExpandedAudioTileDetailsEnabled)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(vertical = sliderPaddings.outerVerticalPadding)
                        .background(
                            color = ContainerColors.defaultContainerColor,
                            shape = RoundedCornerShape(sliderDimensions.backgroundRoundedCorner),
                        )
                        .padding(
                            horizontal = sliderPaddings.innerHorizontalPadding,
                            vertical = sliderPaddings.innerVerticalPadding,
                        ),
            ) {
                BrightnessSliderContainer(
                    viewModel = sliderViewModel,
                    containerColors =
                        ContainerColors.singleColor(ContainerColors.defaultContainerColor),
                    modifier = Modifier.weight(1f),
                    dimensions = sliderDimensions,
                    // Dialog is responsible for drawing its own background
                    drawSliderBackground = false,
                )
                if (showNightlightButton) {
                    Spacer(
                        Modifier.width(
                            dimensionResource(
                                R.dimen.brightness_dialog_expanded_slider_button_spacing
                            )
                        )
                    )
                    IconToggleButton(
                        checked = viewModel.isNightLightActivated,
                        onCheckedChange = { viewModel.toggleNightLight() },
                        modifier = Modifier.size(sliderDimensions.trackHeight),
                        colors =
                            IconButtonDefaults.iconToggleButtonColors(
                                containerColor = LocalAndroidColorScheme.current.surfaceEffect1,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                checkedContainerColor = MaterialTheme.colorScheme.primary,
                                checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.vd_night_light),
                            contentDescription =
                                stringResource(id = R.string.quick_settings_night_display_label),
                            modifier = Modifier.size(sliderDimensions.iconSize),
                        )
                    }
                }
            }
        }
    }

    private fun getWindowAvailableWidth(): Int {
        val metrics = windowManager.currentWindowMetrics
        val windowInsets = metrics.windowInsets
        val insets =
            windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
            )
        val insetsWidth = insets.right + insets.left
        return metrics.bounds.width() - insetsWidth
    }

    @AssistedFactory
    interface Factory {
        fun create(
            @Assisted(TRIGGERED_BY_BRIGHTNESS_KEY) triggeredByBrightnessKey: Boolean,
            @Assisted triggerWindowToken: android.os.IBinder?,
            @Assisted(IS_EXPANDED_AUDIO_TILE_DETAILS_ENABLED)
            isExpandedAudioTileDetailsEnabled: Boolean,
        ): BrightnessSystemUiDialog
    }

    companion object {
        private const val RES_ID_BRIGHTNESS_DIALOG_SLIDER = "brightness_dialog_slider"
        private const val TRIGGERED_BY_BRIGHTNESS_KEY = "triggeredByBrightnessKey"
        private const val IS_EXPANDED_AUDIO_TILE_DETAILS_ENABLED =
            "isExpandedAudioTileDetailsEnabled"

        private const val TAG = "BrightnessSystemUiDialog"
    }
}
