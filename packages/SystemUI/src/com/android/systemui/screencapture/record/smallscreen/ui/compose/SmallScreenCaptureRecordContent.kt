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

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.android.systemui.screencapture.record.smallscreen.ui.compose

import android.annotation.StringRes
import android.graphics.Region
import android.view.Window
import android.view.WindowManager
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.window.core.layout.WindowSizeClass
import com.android.compose.PlatformIconButton
import com.android.compose.modifiers.animatedBackground
import com.android.compose.modifiers.thenIf
import com.android.compose.windowsizeclass.LocalWindowSizeClass
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ScreenCaptureUi
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.common.ui.compose.LoadingIcon
import com.android.systemui.screencapture.common.ui.compose.PrimaryButton
import com.android.systemui.screencapture.common.ui.compose.ScreenCaptureContent
import com.android.systemui.screencapture.common.ui.compose.loadIcon
import com.android.systemui.screencapture.common.ui.viewmodel.DrawableLoaderViewModel
import com.android.systemui.screencapture.record.camera.domain.model.CameraBackground
import com.android.systemui.screencapture.record.camera.domain.model.CameraTooltip
import com.android.systemui.screencapture.record.camera.ui.viewmodel.ScreenCaptureCameraTransformationViewModel
import com.android.systemui.screencapture.record.camera.ui.viewmodel.ScreenCaptureCameraViewModel
import com.android.systemui.screencapture.record.smallscreen.shared.model.Details
import com.android.systemui.screencapture.record.smallscreen.shared.model.Palette
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.CameraBackgroundPickerViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.MarkupColorPickerViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.SmallScreenCaptureRecordViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.TouchableBounds
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.TouchableBoundsViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.isBackEnabled
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.setEmpty
import com.android.systemui.screencapture.ui.ScreenCaptureOverlayUi
import com.android.systemui.screencapture.ui.viewmodel.ScreenCaptureUiDialogVisibilityState
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private val toolbarHeight = 64.dp

private const val zIndexLow = 1f
private const val zIndexNormal = 2f
private const val zIndexHigh = 3f

@ScreenCaptureUiScope
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class SmallScreenCaptureRecordContent
@Inject
constructor(
    @param:ScreenCaptureUi private val window: Window?,
    @param:ScreenCaptureUi
    private val visibilityTransition: Transition<ScreenCaptureUiDialogVisibilityState>,
    private val viewModelFactory: SmallScreenCaptureRecordViewModel.Factory,
    private val cameraBackgroundPickerViewModelFactory: CameraBackgroundPickerViewModel.Factory,
    private val markupColorPickerViewModelFactory: MarkupColorPickerViewModel.Factory,
    private val cameraViewModelFactory: ScreenCaptureCameraViewModel.Factory,
    private val cameraTransformationViewModelFactory:
        ScreenCaptureCameraTransformationViewModel.Factory,
    private val touchableBoundsViewModelFactory: TouchableBoundsViewModel.Factory,
) : ScreenCaptureContent {

    companion object {
        const val OVERLAY_TEST_TAG = "ScreenCaptureOverlayUi"
        const val TOOLBAR_TEST_TAG = "SmallScreenCaptureRecordContentToolbar"
    }

    @Composable
    override fun Content() {
        val viewModel =
            rememberViewModel("SmallScreenCaptureRecordContent#viewModel") {
                viewModelFactory.create()
            }
        val windowState =
            remember(viewModel, visibilityTransition.targetState) {
                viewModel.getWindowState(visibilityTransition.targetState)
            }
        window?.SetupWindow(
            contentDescriptionRes = viewModel.state.details.contentDescriptionRes,
            isFocusable = windowState.isWindowFocusable,
        )
        val viewTreeObserver = window?.decorView?.viewTreeObserver
        val touchableBoundsViewModel: TouchableBoundsViewModel =
            rememberViewModel(
                traceName = "SmallScreenCaptureRecordContent#touchableBoundsViewModel",
                key = viewTreeObserver ?: Unit,
            ) {
                touchableBoundsViewModelFactory.create(viewTreeObserver)
            }

        var predictiveBackProgress: Float by remember { mutableFloatStateOf(0f) }
        PredictiveBackHandler(enabled = windowState.isBackEnabled) { progress: Flow<BackEventCompat>
            ->
            try {
                progress.collect { backEvent -> predictiveBackProgress = backEvent.progress }
                viewModel.dismiss()
            } finally {
                predictiveBackProgress = 0f
            }
        }

        Box(
            contentAlignment = Alignment.TopCenter,
            modifier =
                Modifier.thenIf(!windowState.isBackEnabled) { Modifier.systemGestureExclusion() }
                    .dim(
                        isVisible =
                            with(visibilityTransition.currentState) {
                                shouldShowToolbar && !shouldShowOverlay
                            } && !viewModel.isRecording,
                        region = touchableBoundsViewModel.getBoundsRegion(TouchableBounds.Dim),
                        onClick = { viewModel.dismiss() },
                    )
                    .fillMaxSize(),
        ) {
            if (!visibilityTransition.currentState.shouldShowOverlay) {
                SideEffect { touchableBoundsViewModel.setEmpty(TouchableBounds.Camera) }
            }
            val isTooltipVisible = viewModel.tooltip is CameraTooltip.Visible
            visibilityTransition.AnimatedVisibility(
                visible = { it.shouldShowOverlay },
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                modifier =
                    Modifier.fillMaxSize().zIndex(if (isTooltipVisible) zIndexHigh else zIndexLow),
            ) {
                ScreenCaptureOverlayUi(
                    cameraViewModelFactory = cameraViewModelFactory,
                    cameraTransformationViewModelFactory = cameraTransformationViewModelFactory,
                    cameraTouchableRegion =
                        touchableBoundsViewModel.getBoundsRegion(TouchableBounds.Camera),
                    tooltip = viewModel.tooltip,
                    onDismissTooltip = { viewModel.setTooltip(CameraTooltip.Invisible) },
                    modifier =
                        Modifier.testTag(OVERLAY_TEST_TAG)
                            .fillMaxSize()
                            .dim(
                                isVisible = isTooltipVisible,
                                region =
                                    touchableBoundsViewModel.getBoundsRegion(TouchableBounds.Dim),
                                onClick = {
                                    /* do nothing. Only a corresponding action can dismiss a tooltip */
                                },
                            )
                            .graphicsLayer {
                                alpha =
                                    if (windowState.shouldBackAffectOverlay) {
                                        1 - predictiveBackProgress
                                    } else {
                                        1f
                                    }
                            },
                )
            }

            val toolbarYAnimationOffset =
                with(LocalDensity.current) {
                    // physics-based animation specs bounce a little. To prevent toolbar from
                    // flickering we add a small extra margin to offset the bounce
                    (toolbarHeight + 2.dp).roundToPx() + WindowInsets.safeContent.getTop(this)
                }
            visibilityTransition.AnimatedVisibility(
                visible = { it.shouldShowToolbar },
                enter =
                    slideInVertically(
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        initialOffsetY = { -toolbarYAnimationOffset },
                    ),
                exit =
                    slideOutVertically(
                        targetOffsetY = { -toolbarYAnimationOffset },
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    ),
                modifier =
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            translationY =
                                if (windowState.shouldBackAffectToolbar) {
                                    -toolbarYAnimationOffset.toFloat() * predictiveBackProgress
                                } else {
                                    0f
                                }
                        }
                        .zIndex(zIndexNormal),
            ) {
                Toolbar(
                    viewModel = viewModel,
                    toolbarBounds =
                        touchableBoundsViewModel.getBoundsRegion(TouchableBounds.Toolbar),
                    paletteBounds =
                        touchableBoundsViewModel.getBoundsRegion(TouchableBounds.Palette),
                    settingsBounds =
                        touchableBoundsViewModel.getBoundsRegion(TouchableBounds.Settings),
                    shouldFillBounds = viewTreeObserver != null,
                    modifier =
                        Modifier.testTag(TOOLBAR_TEST_TAG)
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.safeContent.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                                )
                            )
                            .padding(horizontal = 16.dp),
                )
            }
            with(visibilityTransition.currentState) {
                SideEffect(shouldShowToolbar) {
                    if (!shouldShowToolbar) {
                        touchableBoundsViewModel.setEmpty(TouchableBounds.Toolbar)
                        touchableBoundsViewModel.setEmpty(TouchableBounds.Settings)
                        touchableBoundsViewModel.setEmpty(TouchableBounds.Palette)
                    }
                }
            }
        }
    }

    @Composable
    private fun Toolbar(
        viewModel: SmallScreenCaptureRecordViewModel,
        toolbarBounds: Region,
        paletteBounds: Region,
        settingsBounds: Region,
        shouldFillBounds: Boolean,
        modifier: Modifier = Modifier,
    ) {
        val motionScheme = MaterialTheme.motionScheme
        val shouldUseWideLayout =
            !LocalWindowSizeClass.current.isHeightAtLeastBreakpoint(
                WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND
            )
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
            TransientSurface(
                transient = viewModel.isTransient,
                shape = FloatingToolbarDefaults.ContainerShape,
                modifier =
                    Modifier.fillBoundsInWindowIf(
                        region = toolbarBounds,
                        condition = shouldFillBounds,
                    ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.height(toolbarHeight)
                            .padding(horizontal = 12.dp)
                            .horizontalScroll(state = rememberScrollState()),
                ) {
                    PlatformIconButton(
                        onClick = { viewModel.dismiss() },
                        contentDescription =
                            stringResource(id = R.string.underlay_close_button_content_description),
                        colors =
                            IconButtonDefaults.iconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            ),
                        iconResource = R.drawable.ic_close,
                    )
                    ToggleToolbarButton(
                        visible = viewModel.shouldShowSettingsButton,
                        checked = viewModel.state.details == Details.Settings,
                        onCheckedChange = {
                            if (it) {
                                viewModel.showSettings()
                            } else {
                                viewModel.hideDetails()
                            }
                        },
                        icon = {
                            LoadingIcon(
                                icon =
                                    loadIcon(
                                            viewModel = viewModel,
                                            resId = R.drawable.ic_settings,
                                            contentDescription =
                                                ContentDescription.Resource(
                                                    R.string.screen_record_settings
                                                ),
                                        )
                                        .value,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                    )
                    ToggleToolbarButton(
                        visible = viewModel.shouldShowCameraBackgroundButton,
                        checked = viewModel.cameraBackground is CameraBackground.Enabled,
                        onCheckedChange = {
                            if (it) {
                                viewModel.showCameraColorSelector()
                            } else {
                                viewModel.disableCameraBackground()
                            }
                        },
                        icon = {
                            LoadingIcon(
                                icon =
                                    loadIcon(
                                            viewModel = viewModel,
                                            resId = R.drawable.ic_camera_background,
                                            contentDescription =
                                                ContentDescription.Resource(
                                                    R.string
                                                        .screen_record_camera_background_color_enabled
                                                ),
                                        )
                                        .value,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                    )
                    ToggleToolbarButton(
                        visible = viewModel.shouldShowMarkupButton,
                        checked = viewModel.markupEnabled == true,
                        onCheckedChange = { viewModel.setMarkupEnabled(it) },
                        icon = {
                            LoadingIcon(
                                icon =
                                    loadIcon(
                                            viewModel = viewModel,
                                            resId = R.drawable.ic_markup,
                                            contentDescription =
                                                ContentDescription.Resource(
                                                    R.string.screen_record_markup
                                                ),
                                        )
                                        .value,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                    )

                    Spacer(Modifier.width(12.dp))

                    val coroutineScope = rememberCoroutineScope()
                    var buttonJob: Job? by remember { mutableStateOf(null) }
                    ToolbarPrimaryButton(
                        recording = viewModel.isRecording,
                        onClick = {
                            if (buttonJob == null) {
                                buttonJob = coroutineScope.launch {
                                    viewModel.onPrimaryButtonTapped()
                                    buttonJob = null
                                }
                            }
                        },
                        viewModel = viewModel,
                        modifier = Modifier.height(40.dp),
                    )
                }
            }

            val palette =
                viewModel.state.palette.takeIf {
                    visibilityTransition.targetState.shouldShowToolbar
                } ?: Palette.Invisible
            val colorPickerViewModel =
                rememberViewModel(
                    traceName = "SmallScreenCaptureRecordContent#colorPickerViewModel",
                    key = palette,
                ) {
                    when (palette) {
                        Palette.Selfie -> cameraBackgroundPickerViewModelFactory.create()
                        Palette.Markup -> markupColorPickerViewModelFactory.create()
                        Palette.Invisible -> null
                    }
                }
            Crossfade(
                targetState = colorPickerViewModel,
                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                modifier = Modifier.widthIn(max = if (shouldUseWideLayout) 550.dp else 352.dp),
            ) { colorPickerViewModel ->
                if (colorPickerViewModel == null) return@Crossfade
                TransientSurface(
                    transient = viewModel.isTransient,
                    shape = FloatingToolbarDefaults.ContainerShape,
                    modifier =
                        Modifier.fillBoundsInWindowIf(
                                region = paletteBounds,
                                condition = shouldFillBounds,
                            )
                            .padding(top = 4.dp),
                ) {
                    HorizontalPicker(viewModel = colorPickerViewModel)
                }
            }

            val detailsSurfaceVisible =
                visibilityTransition.targetState.shouldShowToolbar &&
                    viewModel.state.details != Details.Invisible
            val detailsSurfaceAlpha by
                animateFloatAsState(
                    targetValue = if (detailsSurfaceVisible) 1f else 0f,
                    animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                )
            TransientSurface(
                transient = viewModel.isTransient,
                shape = RoundedCornerShape(28.dp),
                modifier =
                    Modifier.fillBoundsInWindowIf(
                            region = settingsBounds,
                            condition = shouldFillBounds,
                        )
                        .graphicsLayer { alpha = detailsSurfaceAlpha }
                        .padding(top = 4.dp),
            ) {
                val shouldUseWideLayout =
                    !LocalWindowSizeClass.current.isHeightAtLeastBreakpoint(
                        WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND
                    )
                AnimatedContent(
                    targetState = viewModel.state.details,
                    contentAlignment = Alignment.Center,
                    transitionSpec = {
                        fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
                            fadeOut(motionScheme.defaultEffectsSpec()) using
                            SizeTransform(
                                sizeAnimationSpec = { _, _ -> motionScheme.defaultSpatialSpec() }
                            )
                    },
                    modifier = Modifier.widthIn(max = if (shouldUseWideLayout) 550.dp else 352.dp),
                ) { detailsPopup ->
                    when (detailsPopup) {
                        Details.Settings -> {
                            RecordDetailsSettings(
                                shouldUseWideLayout = shouldUseWideLayout,
                                parametersViewModel = viewModel.recordDetailsParametersViewModel,
                                targetViewModel = viewModel.recordDetailsTargetViewModel,
                                drawableLoaderViewModel = viewModel,
                                onAppSelectorClicked = { viewModel.showAppSelector() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Details.AppSelector -> {
                            RecordDetailsAppSelector(
                                viewModel = viewModel.recordDetailsAppSelectorViewModel,
                                onBackPressed = { viewModel.showSettings() },
                                onTaskSelected = {
                                    viewModel.recordDetailsTargetViewModel.selectTask(it)
                                    viewModel.showSettings()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Details.ColorSelector,
                        Details.Invisible -> {
                            /* do nothing */
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Window.SetupWindow(@StringRes contentDescriptionRes: Int?, isFocusable: Boolean) {
        DisposableEffect(this, isFocusable) {
            if (isFocusable) {
                clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            } else {
                addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            }
            onDispose { /* do nothing */ }
        }
        val title = stringResource(R.string.screenrecord_title)
        val windowTitle =
            if (contentDescriptionRes == null) {
                title
            } else {
                "$title. ${stringResource(contentDescriptionRes)}"
            }
        DisposableEffect(this, windowTitle) {
            addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
            addPrivateFlags(WindowManager.LayoutParams.PRIVATE_FLAG_UNRESTRICTED_GESTURE_EXCLUSION)
            setTitle(windowTitle)
            onDispose { /* do nothing */ }
        }
    }
}

@Composable
private fun ToggleToolbarButton(
    visible: Boolean,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    AnimatedVisibility(
        visible = visible,
        enter =
            expandHorizontally(
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                expandFrom = Alignment.Start,
            ) + fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
        exit =
            shrinkHorizontally(
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                shrinkTowards = Alignment.Start,
            ) + fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
    ) {
        ToggleButton(
            checked = checked,
            onCheckedChange = onCheckedChange,
            content = icon,
            shapes = ToggleButtonShapes(shape = shape, pressedShape = shape, checkedShape = shape),
            colors =
                ToggleButtonDefaults.filledTonalToggleButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    checkedContainerColor = MaterialTheme.colorScheme.secondary,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondary,
                ),
            contentPadding = PaddingValues(6.dp),
            modifier = modifier.size(48.dp).padding(6.dp),
        )
    }
}

@Composable
private fun ToolbarPrimaryButton(
    recording: Boolean,
    viewModel: DrawableLoaderViewModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(targetState = recording) { isRecording ->
        val buttonContentDescription =
            stringResource(
                if (isRecording) {
                    R.string.screenrecord_stop_description
                } else {
                    R.string.screenrecord_start_description
                }
            )
        PrimaryButton(
            onClick = onClick,
            text =
                stringResource(
                    if (isRecording) {
                        R.string.screenrecord_stop_label
                    } else {
                        R.string.screenrecord_continue
                    }
                ),
            icon =
                loadIcon(
                        viewModel = viewModel,
                        resId =
                            if (isRecording) {
                                R.drawable.ic_stop
                            } else {
                                R.drawable.ic_screenrecord
                            },
                        contentDescription = null,
                    )
                    .value,
            contentPadding = PaddingValues(horizontal = 14.dp),
            iconPadding = 4.dp,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            modifier =
                modifier.basicMarquee().semantics(true) {
                    contentDescription = buttonContentDescription
                },
        )
    }
}

@Composable
private fun TransientSurface(
    transient: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val surfaceBackground by
        animateColorAsState(
            if (transient) {
                MaterialTheme.colorScheme.surfaceBright.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    val contentAlpha by animateFloatAsState(if (transient) 0f else 1f)
    Box(modifier = modifier.animatedBackground(color = { surfaceBackground }, shape = { shape })) {
        Box(content = content, modifier = Modifier.graphicsLayer { alpha = contentAlpha })
    }
}

@Composable
private fun Modifier.dim(isVisible: Boolean, onClick: () -> Unit, region: Region): Modifier {
    val backgroundScrim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)
    val backgroundOpacity by animateFloatAsState(if (isVisible) 1f else 0f)
    DisposableEffect(isVisible, region) {
        if (!isVisible) region.setEmpty()
        onDispose {}
    }
    return animatedBackground(color = { backgroundScrim }, alpha = { backgroundOpacity })
        .clickable(
            enabled = isVisible,
            interactionSource = null,
            indication = null,
            onClick = onClick,
        )
        .fillBoundsInWindowIf(region = region, condition = isVisible)
}

private fun Modifier.fillBoundsInWindowIf(region: Region, condition: Boolean): Modifier =
    thenIf(condition) {
        Modifier.onGloballyPositioned { layoutCoordinates ->
            with(layoutCoordinates.boundsInWindow()) {
                region.set(
                    left.roundToInt(),
                    top.roundToInt(),
                    right.roundToInt(),
                    bottom.roundToInt(),
                )
            }
        }
    }
