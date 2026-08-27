/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.view.ContextThemeWrapper
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.Flags
import com.android.systemui.clock.ClockModernization
import com.android.systemui.clock.ui.composable.Clock
import com.android.systemui.clock.ui.composable.ClockLegacy
import com.android.systemui.clock.ui.viewmodel.AmPmStyle
import com.android.systemui.clock.ui.viewmodel.ClockViewModel
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.res.R
import com.android.systemui.scene.ui.composable.ShadeDimens
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.shade.ui.composable.ShadeHighlightChip
import com.android.systemui.shade.ui.composable.VariableDayDate
import com.android.systemui.statusbar.chips.ui.compose.OngoingActivityChips
import com.android.systemui.statusbar.layout.ui.viewmodel.AppHandlesViewModel
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder
import com.android.systemui.statusbar.phone.StatusBarLocation
import com.android.systemui.statusbar.phone.StatusIconContainer
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.phone.ui.StatusBarIconController
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.pipeline.battery.ui.composable.UnifiedBattery
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.LargeScreenStatusBarViewModel
import com.android.systemui.statusbar.quickactions.StatusBarQuickActionChips
import com.android.systemui.statusbar.quickactions.ui.compose.QuickActionChipsContainer
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIcons
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIconsLegacy
import com.android.systemui.statusbar.systemstatusicons.ui.compose.movableSystemStatusIconsLegacyAndroidView
import com.android.window.flags.Flags as WindowFlags
import kotlin.math.abs

private const val TAG = "DesktopStatusBar"

object DesktopStatusBar {
    object Dimensions {
        val PaddingHorizontal: Dp
            @Composable
            @ReadOnlyComposable
            get() =
                if (Flags.unifiedShadeDimensions()) {
                    val layoutDirection = LocalLayoutDirection.current
                    // Using the "end" padding here since the "start" shade margin on Desktop is the
                    // minimal margin from the middle of the screen, which isn't useful for the
                    // Desktop Status Bar's paddings. See the documentation of `margins` at
                    // `ShadeContainerDimensions`.
                    ShadeDimens.QuickSettings.margins.calculateEndPadding(layoutDirection)
                } else {
                    dimensionResource(R.dimen.overlay_panel_margin_horizontal)
                }

        val ElementSpacing = 12.dp
        val ChipInternalSpacing = 6.dp
        val HoverMoveThreshold = 8.dp

        @Composable fun chipHeight(): Dp = dimensionResource(R.dimen.status_bar_chip_height)
    }
}

// TODO(b/343358983): Add support for color themes in this composable.
/** Top level composable responsible for all UI shown for the Status Bar for DesktopMode. */
@Composable
fun DesktopStatusBar(
    viewModel: HomeStatusBarViewModel,
    largeScreenViewModel: LargeScreenStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    appHandlesViewModel: AppHandlesViewModel,
    modifier: Modifier = Modifier,
) {
    var statusBarCoordinates: LayoutCoordinates? by remember { mutableStateOf(null) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .closeSystemDialogsOnTap(
                    viewModel,
                    ViewConfiguration.get(LocalContext.current).scaledTouchSlop.toFloat(),
                )
                .fillMaxSize()
                .sysuiResTag("status_bar")
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val isVisible = largeScreenViewModel.isVisible
                    layout(placeable.width, placeable.height) {
                        if (isVisible) {
                            placeable.placeRelative(0, 0)
                        }
                    }
                }
                .onGloballyPositioned { statusBarCoordinates = it }
                // Handle distance-throttled hover events with window coordinates
                .statusBarHover(
                    enablePositionAwareHover = WindowFlags.enablePositionAwareStatusBarHover(),
                    viewModel = viewModel,
                    getCoordinates = { statusBarCoordinates },
                )
                .semantics { isTraversalGroup = true },
    ) {
        StartSide(
            viewModel = viewModel,
            largeScreenViewModel = largeScreenViewModel,
            clockViewModelFactory = clockViewModelFactory,
        )

        Spacer(
            modifier =
                Modifier.weight(1f)
                    // Spacer's clickability is a workaround for visibility control of
                    // InputMethodPicker when opened via IME QuickActions LaunchChip. More details
                    // at HomeStatusBarViewModel#onSpacerClicked().
                    // TODO(b/518638459): Migrate ImeIndicator chip to become a PopupChip embedding
                    // InputMethodPicker once the latter is embeddable, then remove this workaround.
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { viewModel.onSpacerClicked() })
                    }
                    .semantics { hideFromAccessibility() }
                    .testTag("DesktopStatusBarSpacer")
                    .fillMaxHeight()
        )

        EndSide(
            viewModel = viewModel,
            largeScreenViewModel = largeScreenViewModel,
            clockViewModelFactory = clockViewModelFactory,
            statusBarIconController = statusBarIconController,
            iconManagerFactory = iconManagerFactory,
            iconViewStore = iconViewStore,
        )
    }

    if (WindowFlags.removeStatusBarInputLayerOnDesktop()) {
        SetStatusBarTouchableExclusionRegion(
            exclusionRegion = appHandlesViewModel.touchableExclusionRegion,
            logger = viewModel.logBuffer,
        )
    }
}

@Composable
private fun SetStatusBarTouchableExclusionRegion(exclusionRegion: Region, logger: LogBuffer) {
    val view = LocalView.current
    val currentExclusionRegion by rememberUpdatedState(exclusionRegion)
    val outBounds = remember { Rect() }
    val lastTouchableRegion = remember { Region() }

    DisposableEffect(view) {
        val listener = ViewTreeObserver.OnComputeInternalInsetsListener { inoutInfo ->
            inoutInfo.setTouchableInsets(
                ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION
            )
            view.getBoundsOnScreen(outBounds)
            inoutInfo.touchableRegion.set(outBounds)
            inoutInfo.touchableRegion.op(currentExclusionRegion, Region.Op.DIFFERENCE)
            if (lastTouchableRegion != inoutInfo.touchableRegion) {
                logger.log(
                    TAG,
                    LogLevel.DEBUG,
                    { str1 = inoutInfo.touchableRegion.toString() },
                    { "Status Bar Touchable Region = $str1" },
                )
                lastTouchableRegion.set(inoutInfo.touchableRegion)
            }
        }
        // Add the listener and layout to update the touchable region.
        view.viewTreeObserver.addOnComputeInternalInsetsListener(listener)
        view.requestLayout()
        onDispose { view.viewTreeObserver.removeOnComputeInternalInsetsListener(listener) }
    }

    LaunchedEffect(exclusionRegion) {
        // Trigger the OnComputeInternalInsetsListener whenever the exclusion region changes
        view.requestLayout()
    }
}

/**
 * Represents the start-aligned section of the desktop status bar. Currently contains the clock and
 * variable day/date implementations.
 */
@Composable
private fun StartSide(
    viewModel: HomeStatusBarViewModel,
    largeScreenViewModel: LargeScreenStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
) {
    if (!Flags.statusBarMoveDateTimeToFarRight()) {
        if (Flags.enableDesktopCalendarOverlay()) {
            DateTimeChip(viewModel, largeScreenViewModel, clockViewModelFactory)
        } else {
            DateTime(viewModel, clockViewModelFactory)
        }
    }
}

// TODO(b/515189094): Clean up duplicate date/time code between DateTimeChip and DateTime.
/** Composable for the date time chip with calendar popup. */
@Composable
private fun DateTimeChip(
    viewModel: HomeStatusBarViewModel,
    largeScreenViewModel: LargeScreenStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    // These cached bounds serve as the anchor for the calendar popup.
    // They are expected to match the full height of the status bar.
    val boundsCache = remember { RectF() }

    val chipHighlightModel =
        if (largeScreenViewModel.isDateTimeChipHighlighted) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(
        highlightModel = chipHighlightModel,
        isDarkProvider = { bounds -> viewModel.areaDark.isDarkTheme(bounds) },
    ) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent ->
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                else -> chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
            }

        val interactionSource = remember { MutableInteractionSource() }

        ShadeHighlightChip(
            modifier =
                modifier
                    .height(DesktopStatusBar.Dimensions.chipHeight())
                    .widthIn(min = DesktopStatusBar.Dimensions.chipHeight()),
            onClick = { largeScreenViewModel.onDateTimeChipClicked(RectF(boundsCache)) },
            clickTargetModifier =
                Modifier.fillMaxHeight()
                    .padding(start = DesktopStatusBar.Dimensions.PaddingHorizontal)
                    .onGloballyPositioned { coordinates ->
                        val boundsInWindow = coordinates.boundsInWindow()
                        boundsCache.set(
                            boundsInWindow.left,
                            boundsInWindow.top,
                            boundsInWindow.right,
                            boundsInWindow.bottom,
                        )
                    }
                    .sysuiResTag("dateTimeChip")
                    .focusable(interactionSource = interactionSource)
                    .semantics(mergeDescendants = true) {},
            enableFocusIndication = true,
            interactionSource = interactionSource,
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing, Alignment.Start),
            isClickable = largeScreenViewModel.isCalendarChipClickable,
        ) {
            val clockViewModel =
                rememberViewModel("HomeStatusBar.Clock") {
                    clockViewModelFactory.create(AmPmStyle.Gone)
                }
            val textStyle = MaterialTheme.typography.labelLargeEmphasized

            if (ClockModernization.isEnabled) {
                Clock(clockViewModel = clockViewModel, textColor = tint, textStyle = textStyle)
            } else {
                ClockLegacy(textColor = tint, onClick = null, textStyle = textStyle)
            }

            VariableDayDate(
                longerDateText = clockViewModel.dateTexts.longerDateText,
                shorterDateText = clockViewModel.dateTexts.shorterDateText,
                textColor = tint,
                textStyle = textStyle,
            )
        }
    }
}

/** Composable for the date time display without calendar popup. */
@Composable
private fun DateTime(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    WithAdaptiveTint(
        highlightModel = ChipHighlightModel.Transparent,
        isDarkProvider = { bounds -> viewModel.areaDark.isDarkTheme(bounds) },
    ) { tint ->
        Row(
            horizontalArrangement =
                Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing, Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                modifier
                    // Clock's clickability is a workaround for visibility control of
                    // InputMethodPicker when opened via IME QuickActions LaunchChip. More details
                    // at HomeStatusBarViewModel#onClockClicked().
                    // TODO(b/518638459): Migrate ImeIndicator chip to become a PopupChip embedding
                    // InputMethodPicker once the latter is embeddable, then remove this workaround.
                    .clickable(
                        indication = null,
                        interactionSource = null,
                        onClick = viewModel::onClockClicked,
                    )
                    .fillMaxHeight()
                    .padding(start = DesktopStatusBar.Dimensions.PaddingHorizontal)
                    .semantics { isTraversalGroup = true },
        ) {
            val clockViewModel =
                rememberViewModel("HomeStatusBar.Clock") {
                    clockViewModelFactory.create(AmPmStyle.Gone)
                }
            val textStyle = MaterialTheme.typography.labelLargeEmphasized

            if (ClockModernization.isEnabled) {
                Clock(clockViewModel = clockViewModel, textColor = tint, textStyle = textStyle)
            } else {
                ClockLegacy(textColor = tint, onClick = null, textStyle = textStyle)
            }

            VariableDayDate(
                longerDateText = clockViewModel.dateTexts.longerDateText,
                shorterDateText = clockViewModel.dateTexts.shorterDateText,
                textColor = tint,
                textStyle = textStyle,
            )
        }
    }
}

/**
 * Represents the end-aligned section of the desktop status bar. Currently contains the sign-out
 * button, ongoing activity chips, quick action popup chips, notification chip, quick settings chip
 * (which includes system icons and battery), and date/time chip.
 */
@Composable
private fun EndSide(
    viewModel: HomeStatusBarViewModel,
    largeScreenViewModel: LargeScreenStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
) {
    Row(
        horizontalArrangement =
            Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (viewModel.isSignOutButtonVisible) {
            SignOutButton(onSignOut = viewModel::onSignOut, isGuestUser = viewModel.isGuestUser)
        }

        val chipsVisibilityModel = viewModel.ongoingActivityChips
        if (chipsVisibilityModel.areChipsAllowed) {
            OngoingActivityChips(
                chips = chipsVisibilityModel.chips,
                iconViewStore = iconViewStore,
                onChipBoundsChanged = viewModel::onChipBoundsChanged,
                modifier = Modifier.sysUiResTagContainer(),
            )
        }

        if (StatusBarQuickActionChips.isEnabled) {
            QuickActionChipsContainer(
                chips = viewModel.quickActionChips,
                isDarkProvider = viewModel.areaDark::isDarkTheme,
            )
        }

        // The wrapper row prevents application of ElementSpacing between the chips. Instead,
        // they will internally allocate the same padding space to their touch targets.
        // TODO(b/489444201): Remove this wrapper and `spacedBy` above once all the elements in
        //  this row have expanded touch targets.
        Row {
            if (viewModel.isNotificationsChipVisible) {
                NotificationsChip(viewModel = viewModel)
            }

            QuickSettingsChip(
                viewModel = viewModel,
                statusBarIconController = statusBarIconController,
                iconManagerFactory = iconManagerFactory,
            )

            if (Flags.statusBarMoveDateTimeToFarRight()) {
                if (Flags.enableDesktopCalendarOverlay()) {
                    DateTimeChip(viewModel, largeScreenViewModel, clockViewModelFactory)
                } else {
                    DateTime(viewModel, clockViewModelFactory)
                }
            }
        }
    }
}

@Composable
private fun NotificationsChip(viewModel: HomeStatusBarViewModel, modifier: Modifier = Modifier) {
    val chipHighlightModel =
        if (viewModel.isNotificationsChipHighlighted) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(
        highlightModel = chipHighlightModel,
        isDarkProvider = { bounds -> viewModel.areaDark.isDarkTheme(bounds) },
    ) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent ->
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                else -> chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
            }
        val contentDescription = stringResource(R.string.accessibility_notification_bell)

        val interactionSource = remember { MutableInteractionSource() }

        ShadeHighlightChip(
            modifier =
                modifier
                    .height(DesktopStatusBar.Dimensions.chipHeight())
                    .widthIn(min = DesktopStatusBar.Dimensions.chipHeight()),
            onClick = viewModel::onNotificationIconChipClicked,
            clickTargetModifier =
                Modifier.fillMaxHeight()
                    .padding(
                        // Divide by two, since the spacing between this chip and the next one is
                        // divided among the corresponding touch targets.
                        end = DesktopStatusBar.Dimensions.ElementSpacing / 2
                    )
                    .sysuiResTag("notificationIcons")
                    .semantics(mergeDescendants = true) {
                        this.contentDescription = contentDescription
                    }
                    .focusable(interactionSource = interactionSource),
            enableFocusIndication = true,
            interactionSource = interactionSource,
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.CenterHorizontally,
                ),
            contentPadding = PaddingValues(0.dp),
            isClickable = viewModel.isNotificationsChipClickable,
        ) {
            if (viewModel.hasStatusBarNotifications) {
                Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                    StatusBarIcon(
                        icon =
                            Icon.Resource(
                                resId = R.drawable.ic_notification_bell_unread_base,
                                contentDescription = null,
                            ),
                        tint = tint,
                    )
                    StatusBarIcon(
                        icon =
                            Icon.Resource(
                                resId = R.drawable.ic_notification_bell_unread_dot,
                                contentDescription = null,
                            ),
                        tint =
                            if (chipHighlightModel is ChipHighlightModel.Transparent) {
                                Color.Unspecified
                            } else {
                                tint
                            },
                    )
                }
            } else {
                StatusBarIcon(
                    icon =
                        Icon.Resource(
                            resId = R.drawable.ic_notification_bell,
                            contentDescription = null,
                        ),
                    tint = tint,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
}

@Composable
private fun QuickSettingsChip(
    viewModel: HomeStatusBarViewModel,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    modifier: Modifier = Modifier,
) {
    val chipHighlightModel =
        if (viewModel.isQuickSettingsChipHighlighted) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(
        highlightModel = chipHighlightModel,
        isDarkProvider = viewModel.areaDark::isDarkTheme,
    ) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent ->
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                else -> chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
            }

        val contentDescription = stringResource(R.string.accessibility_desc_quick_settings)
        val interactionSource = remember { MutableInteractionSource() }

        ShadeHighlightChip(
            modifier = modifier.height(DesktopStatusBar.Dimensions.chipHeight()),
            onClick = viewModel::onQuickSettingsChipClicked,
            enableFocusIndication = true,
            interactionSource = interactionSource,
            clickTargetModifier =
                Modifier.fillMaxHeight()
                    .padding(
                        // Divide by two, since the spacing between this chip and the previous one
                        // is divided among the corresponding touch targets.
                        start = DesktopStatusBar.Dimensions.ElementSpacing / 2,
                        end = DesktopStatusBar.Dimensions.PaddingHorizontal,
                    )
                    .sysUiResTagContainer()
                    .sysuiResTag("system_icons")
                    .semantics(mergeDescendants = true) {
                        this.contentDescription = contentDescription
                    }
                    .focusable(interactionSource = interactionSource),
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.Start,
                ),
            isClickable = viewModel.isQuickSettingsChipClickable,
            contentPadding = PaddingValues(horizontal = 6.dp),
        ) {
            if (SystemStatusIconsInCompose.isEnabled) {
                SystemStatusIcons(
                    viewModelFactory = viewModel.systemStatusIconsViewModelFactory,
                    tint = tint,
                    modifier = Modifier.fillMaxHeight().align(Alignment.CenterVertically),
                    systemStatusIconBlocklistInteractor =
                        viewModel.systemStatusIconBlockListInteractor,
                )
            } else {
                val localContext = LocalContext.current
                val iconContainer =
                    remember(localContext, iconManagerFactory) {
                        StatusIconContainer(
                            ContextThemeWrapper(localContext, R.style.Theme_SystemUI),
                            null,
                        )
                    }
                val iconManager =
                    remember(iconContainer) {
                        iconManagerFactory.create(iconContainer, StatusBarLocation.HOME)
                    }

                val movableContent =
                    remember(iconManager) { movableSystemStatusIconsLegacyAndroidView(iconManager) }

                SystemStatusIconsLegacy(
                    statusBarIconController = statusBarIconController,
                    iconContainer = iconContainer,
                    iconManager = iconManager,
                    useExpandedFormat = true,
                    foregroundColor = tint.toArgb(),
                    backgroundColor = ChipHighlightModel.Strong.backgroundColor.toArgb(),
                    isSingleCarrier = true,
                    isMicCameraIndicationEnabled = true,
                    isPrivacyChipEnabled = true,
                    isTransitioning = false,
                    isLocationIndicationEnabled = true,
                    content = movableContent,
                )
            }

            val batteryHeight = dimensionResource(R.dimen.status_bar_composable_battery_icon_height)

            val isDarkTheme = isSystemInDarkTheme()
            val batteryDarkProvider: IsAreaDark =
                when (chipHighlightModel) {
                    ChipHighlightModel.Strong -> IsAreaDark { !isDarkTheme }
                    ChipHighlightModel.Transparent -> viewModel.areaDark
                    ChipHighlightModel.Weak -> viewModel.areaDark
                }
            UnifiedBattery(
                viewModel =
                    rememberViewModel("DesktopStatusBar.BatteryViewModel") {
                        viewModel.unifiedBatteryViewModel.create()
                    },
                isDarkProvider = { batteryDarkProvider },
                modifier = Modifier.height(batteryHeight),
            )
        }
    }
}

@Composable
private fun SignOutButton(onSignOut: () -> Unit, isGuestUser: Boolean) {
    Button(
        onClick = onSignOut,
        contentPadding = PaddingValues(horizontal = DesktopStatusBar.Dimensions.ElementSpacing / 2),
        modifier = Modifier.heightIn(min = DesktopStatusBar.Dimensions.chipHeight()),
    ) {
        Icon(
            icon =
                IconModel.Resource(
                    com.android.internal.R.drawable.ic_logout,
                    contentDescription = null,
                ),
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text =
                stringResource(
                    if (isGuestUser) com.android.internal.R.string.global_action_exit_guest
                    else com.android.internal.R.string.global_action_logout
                ),
            modifier = Modifier.wrapContentHeight(unbounded = true),
        )
    }
}

/**
 * Handles hover events on the status bar and notifies the [viewModel] about hover status updates.
 * If [enablePositionAwareHover] is true, it tracks the cursor position and reports it, throttling
 * events based on a distance threshold to avoid excessive updates. Otherwise, it only reports
 * simple enter/exit events.
 */
private fun Modifier.statusBarHover(
    enablePositionAwareHover: Boolean,
    viewModel: HomeStatusBarViewModel,
    getCoordinates: () -> LayoutCoordinates?,
): Modifier =
    pointerInput(enablePositionAwareHover) {
        val hoverMoveThresholdPx = DesktopStatusBar.Dimensions.HoverMoveThreshold.toPx()
        var lastSentX = Float.NaN
        var lastSentY = Float.NaN

        fun updateHoverStateToWindowPosition(windowPosition: Offset) {
            viewModel.onStatusBarHoverChanged(true, windowPosition.x, windowPosition.y)
            lastSentX = windowPosition.x
            lastSentY = windowPosition.y
        }

        fun onPointerEnter(windowPosition: Offset?) {
            if (!enablePositionAwareHover) {
                viewModel.onStatusBarHoverChanged(true, 0f, 0f)
                return
            }

            if (windowPosition == null) return
            updateHoverStateToWindowPosition(windowPosition)
        }

        fun onPointerMove(windowPosition: Offset?) {
            if (!enablePositionAwareHover || windowPosition == null) return

            val exceedsHoverMoveThreshold =
                lastSentX.isNaN() ||
                    lastSentY.isNaN() ||
                    abs(windowPosition.x - lastSentX) >= hoverMoveThresholdPx ||
                    abs(windowPosition.y - lastSentY) >= hoverMoveThresholdPx

            if (exceedsHoverMoveThreshold) {
                updateHoverStateToWindowPosition(windowPosition)
            }
        }

        fun onPointerExit() {
            viewModel.onStatusBarHoverChanged(false, 0f, 0f)
            lastSentX = Float.NaN
            lastSentY = Float.NaN
        }

        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.any { it.type != PointerType.Mouse }) continue

                val localPosition = event.changes.firstOrNull()?.position
                val windowPosition = localPosition?.let { getCoordinates()?.localToWindow(it) }

                when (event.type) {
                    PointerEventType.Enter -> onPointerEnter(windowPosition)
                    PointerEventType.Move -> onPointerMove(windowPosition)
                    PointerEventType.Exit -> onPointerExit()
                }
            }
        }
    }

private fun Modifier.closeSystemDialogsOnTap(
    viewModel: HomeStatusBarViewModel,
    touchSlop: Float,
): Modifier =
    this.thenIf(Flags.desktopStatusBarTapsCloseAllApps()) {
        pointerInput(Unit) {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var upOrCancel: PointerInputChange? = null
                var isTap = true

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue

                    if (change.exceedsTouchSlop(down.position, touchSlop)) {
                        isTap = false
                        break
                    }

                    if (!event.changes.any { it.pressed }) {
                        upOrCancel = change
                        break
                    }
                }

                if (isTap && upOrCancel != null && !upOrCancel.isConsumed) {
                    viewModel.closeLauncherSystemDialogs()
                }
            }
        }
    }
