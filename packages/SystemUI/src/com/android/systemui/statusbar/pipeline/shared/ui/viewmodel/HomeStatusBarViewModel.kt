/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import android.annotation.ColorInt
import android.content.res.Resources
import android.graphics.Insets
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.app.tracing.FlowTracing.traceEach
import com.android.app.tracing.TrackGroupUtils.trackGroup
import com.android.systemui.Flags
import com.android.systemui.LauncherProxyService
import com.android.systemui.SysUICutoutProvider
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.ui.viewmodel.AgentIconSuppressionViewModel
import com.android.systemui.clock.domain.interactor.ClockInteractor
import com.android.systemui.clock.ui.viewmodel.AmPmStyle
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.display.dagger.DisplayAware
import com.android.systemui.display.dagger.DisplayId
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.Edge
import com.android.systemui.keyguard.shared.model.KeyguardState.DREAMING
import com.android.systemui.keyguard.shared.model.KeyguardState.LOCKSCREEN
import com.android.systemui.keyguard.shared.model.KeyguardState.OCCLUDED
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.lifecycle.Activatable
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.LogBufferFactory
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.core.MessageInitializer
import com.android.systemui.log.core.MessagePrinter
import com.android.systemui.log.table.TableLogBufferFactory
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.display.domain.interactor.ShadeExpansionTargetDisplayInteractor
import com.android.systemui.shade.domain.interactor.DisplayAwareShadeElementToggleInteractor
import com.android.systemui.shade.domain.interactor.NotificationShadeElement
import com.android.systemui.shade.domain.interactor.QSShadeElement
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shared.notifications.domain.interactor.NotificationSettingsInteractor
import com.android.systemui.statusbar.chips.mediaprojection.domain.model.MediaProjectionStopDialogModel
import com.android.systemui.statusbar.chips.sharetoapp.ui.viewmodel.ShareToAppChipViewModel
import com.android.systemui.statusbar.chips.ui.model.MultipleOngoingActivityChipsModel
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsViewModel
import com.android.systemui.statusbar.chips.uievents.StatusBarChipsUiEventLogger
import com.android.systemui.statusbar.domain.interactor.ScrollToTopInteractor
import com.android.systemui.statusbar.events.domain.interactor.SystemStatusEventAnimationInteractor
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.Idle
import com.android.systemui.statusbar.layout.StatusBarContentInsetsChangedListener
import com.android.systemui.statusbar.layout.StatusBarContentInsetsProvider
import com.android.systemui.statusbar.layout.ui.viewmodel.AppHandlesViewModel
import com.android.systemui.statusbar.layout.ui.viewmodel.StatusBarBoundsViewModel
import com.android.systemui.statusbar.layout.ui.viewmodel.StatusBarContentInsetsViewModel
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.icon.domain.interactor.StatusBarNotificationIconsInteractor
import com.android.systemui.statusbar.notification.domain.model.TopPinnedState
import com.android.systemui.statusbar.phone.domain.interactor.DarkIconInteractor
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.phone.domain.interactor.LightsOutInteractor
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarIconBlockListInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarVisibilityInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.StatusBarClockAutoHideInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.StatusBarClockPositionInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.model.ClockPosition
import com.android.systemui.statusbar.pipeline.shared.domain.model.StatusBarDisableFlagsVisibilityModel
import com.android.systemui.statusbar.pipeline.shared.ui.model.ChipsVisibilityModel
import com.android.systemui.statusbar.pipeline.shared.ui.model.SystemInfoCombinedVisibilityModel
import com.android.systemui.statusbar.pipeline.shared.ui.model.VisibilityModel
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.statusbar.quickactions.StatusBarQuickActionChips
import com.android.systemui.statusbar.quickactions.ime.domain.interactor.ImeIndicatorChipInteractor
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionChipsViewModel
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.SystemStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconsViewModel
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.user.domain.interactor.UserLogoutInteractor
import com.android.systemui.util.kotlin.pairwise
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import com.android.wm.shell.sysui.ShellInterface
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * A view model that manages the visibility of the [CollapsedStatusBarFragment] based on the device
 * state.
 *
 * Right now, most of the status bar visibility management is actually in
 * [CollapsedStatusBarFragment.calculateInternalModel], which uses
 * [CollapsedStatusBarFragment.shouldHideNotificationIcons] and
 * [StatusBarHideIconsForBouncerManager]. We should move those pieces of logic to this class instead
 * so that it's all in one place and easily testable outside of the fragment.
 */
interface HomeStatusBarViewModel : Activatable {
    /** [LogBuffer] for the status bar */
    val logBuffer: LogBuffer

    /** Factory for the unified (percent embedded) battery view model */
    val unifiedBatteryViewModel: BatteryViewModel.BasedOnUserSetting.Factory

    /** Factory to create the view model for system status icons */
    val systemStatusIconsViewModelFactory: SystemStatusIconsViewModel.Factory

    /**
     * Factory to create the view model for storing bounds of child views in/around the status bar.
     */
    val statusBarBoundsViewModelFactory: StatusBarBoundsViewModel.Factory

    /**
     * Factory to create the view model for storing bounds of app handles overlapping with the
     * status bar.
     */
    val appHandlesViewModelFactory: AppHandlesViewModel.Factory

    /**
     * True if the device is currently transitioning from lockscreen to occluded and false
     * otherwise.
     */
    val isTransitioningFromLockscreenToOccluded: StateFlow<Boolean>

    /** Emits whenever a transition from lockscreen to dream has started. */
    val transitionFromLockscreenToDreamStartedEvent: Flow<Unit>

    /**
     * The current media projection stop dialog to be shown, or
     * `MediaProjectionStopDialogModel.Hidden` if no dialog is visible.
     */
    val mediaProjectionStopDialogDueToCallEndedState: StateFlow<MediaProjectionStopDialogModel>

    /** All supported activity chips, whether they are currently active or not. */
    val ongoingActivityChips: ChipsVisibilityModel

    /**
     * Invoked each time a chip's on-screen bounds have changed.
     *
     * @param key if [Flags.statusBarHunAnimationCall()] is enabled, then the key is the raw
     *   notification key without any prefixes. If the flag is disabled, then the key is the chip's
     *   full key, possibly including prefixes or non-notification keys.
     */
    fun onChipBoundsChanged(key: String, bounds: RectF)

    /** Invoked each time the agent icon's width changes. */
    fun onAgentIconWidthChanged(width: Dp)

    /** Notifies that the status bar was tapped. */
    fun onStatusBarTap(eventX: Float)

    /** Closes the Launcher All Apps panel. */
    fun closeLauncherSystemDialogs()

    /** Notifies that there was a long press on the status bar. */
    fun onStatusBarLongPressed()

    /** Notifies that the clock container was clicked. */
    fun onClockClicked()

    /** Notifies that the status bar's blank space was clicked. */
    fun onSpacerClicked()

    /** Notifies that the system icons container was clicked. */
    fun onQuickSettingsChipClicked()

    /** Notifies that the notification icons container was clicked. */
    fun onNotificationIconChipClicked()

    /** Notifies that there is an intent to start expansion of a shade */
    fun onShadeExpansionIntent(eventX: Float, statusBarWidth: Int)

    /** Whether the QS Chip should be highlighted. */
    val isQuickSettingsChipHighlighted: Boolean

    /** Whether the Notifications chip should be highlighted. */
    val isNotificationsChipHighlighted: Boolean

    /** View model for the carrier name that may show in the status bar based on carrier config */
    val operatorNameViewModel: StatusBarOperatorNameViewModel

    /** The quick action chips that should be shown on the right-hand side of the status bar. */
    val quickActionChips: List<QuickActionChipModel>

    /**
     * True if the status bar should be visible.
     *
     * TODO(b/364360986): Once the is<SomeChildView>Visible flows are fully enabled, we shouldn't
     *   need this flow anymore.
     */
    val isHomeStatusBarAllowed: StateFlow<Boolean>

    /** True if the operator name view is not hidden due to HUN or other visibility state */
    val shouldShowOperatorNameView: Flow<Boolean>

    /**
     * Whether the feature is supported by this device and build. This is not expected to change
     * during runtime.
     */
    val isAgentIconSupported: Boolean

    /** True if the agent icon can be shown, false otherwise. Backed by snapshot state. */
    val isAgentIconVisible: Boolean

    val isClockVisible: Flow<VisibilityModel>

    /** Where the clock is shown, moved to the start side over a centered cutout. */
    val clockPosition: Flow<ClockPosition>

    /** The AM/PM style of the clock chosen by the user. Backed by snapshot state. */
    val clockAmPmStyle: AmPmStyle

    /**
     * The amount of start padding that should be applied to the clock. Backed by snapshot state.
     */
    val clockPaddingStart: Dp

    val isNotificationIconContainerVisibleFlow: Flow<VisibilityModel>

    val isNotificationIconContainerVisible: VisibilityModel

    val hideStartSideContentForHeadsUp: Flow<Boolean>

    /**
     * Pair of (system info visibility, event animation state). The animation state can be used to
     * respond to the system event chip animations. In all cases, system info visibility correctly
     * models the View.visibility for the system info area
     */
    val systemInfoCombinedVis: StateFlow<SystemInfoCombinedVisibilityModel>

    /** Which icons to block from the home status bar */
    val iconBlockList: Flow<List<String>>

    /** False if the user hid the battery icon. */
    val isBatteryVisible: Flow<Boolean>

    /** Interactor that provides the set of blocked icon slots */
    val systemStatusIconBlockListInteractor: SystemStatusIconBlocklistInteractor

    /**
     * This status bar's current content insets for the current rotation in absolute bounds. Backed
     * by snapshot state.
     */
    val contentInsets: Insets

    /**
     * Apps can request a low profile mode [android.view.View.SYSTEM_UI_FLAG_LOW_PROFILE] where
     * status bar and navigation icons dim. In this mode, a notification dot appears where the
     * notification icons would appear if they would be shown outside of this mode.
     *
     * This flow tells when to show or hide the notification dot in the status bar to indicate
     * whether there are notifications when the device is in
     * [android.view.View.SYSTEM_UI_FLAG_LOW_PROFILE].
     */
    val areNotificationsLightsOut: Flow<Boolean>

    /**
     * A flow of [StatusBarTintColor], a functional interface that will allow a view to calculate
     * its correct tint depending on location
     */
    val areaTint: Flow<StatusBarTintColor>

    /** [IsAreaDark] applicable for this status bar's display and content area */
    val areaDark: IsAreaDark

    /** True if the desktop status bar is enabled. */
    val useDesktopStatusBar: Boolean

    /** Emits `true` whenever there is at least one status bar notification. */
    val hasStatusBarNotifications: Boolean

    /** True if the user can click on the notifications chip. */
    val isNotificationsChipClickable: Boolean

    /** True if the notifications chip should be visible. */
    val isNotificationsChipVisible: Boolean

    /** True if the user can click on the quick settings chip. */
    val isQuickSettingsChipClickable: Boolean

    /** True if the sign out button is currently visible. */
    val isSignOutButtonVisible: Boolean

    /** True if the current user is a guest. */
    val isGuestUser: Boolean

    /** Notifies that the current user should be signed out. */
    fun onSignOut()

    /** Notifies that the hover state of the status bar has changed. */
    fun onStatusBarHoverChanged(isHovering: Boolean, x: Float, y: Float)

    /** Interface for the assisted factory, to allow for providing a fake in tests */
    interface HomeStatusBarViewModelFactory {
        fun create(): HomeStatusBarViewModel
    }
}

/** TODO: b/496325387 - Use hydrated states instead of Flows for visibility flags. */
class HomeStatusBarViewModelImpl
@AssistedInject
constructor(
    @field:DisplayId @DisplayId private val thisDisplayId: Int,
    override val unifiedBatteryViewModel: BatteryViewModel.BasedOnUserSetting.Factory,
    override val systemStatusIconsViewModelFactory: SystemStatusIconsViewModel.Factory,
    override val statusBarBoundsViewModelFactory: StatusBarBoundsViewModel.Factory,
    override val appHandlesViewModelFactory: AppHandlesViewModel.Factory,
    loggerFactory: LogBufferFactory,
    tableLoggerFactory: TableLogBufferFactory,
    @DisplayAware private val resources: Resources,
    @DisplayAware homeStatusBarInteractor: HomeStatusBarInteractor,
    homeStatusBarIconBlockListInteractor: HomeStatusBarIconBlockListInteractor,
    lightsOutInteractor: LightsOutInteractor,
    notificationsInteractor: ActiveNotificationsInteractor,
    desktopInteractor: DesktopInteractor,
    darkIconInteractor: DarkIconInteractor,
    keyguardTransitionInteractor: KeyguardTransitionInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    statusBarNotificationIconsInteractor: StatusBarNotificationIconsInteractor,
    @DisplayAware homeStatusBarVisibilityInteractor: HomeStatusBarVisibilityInteractor,
    override val operatorNameViewModel: StatusBarOperatorNameViewModel,
    sceneInteractor: LegacySceneInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val shadeExpansionTargetDisplayInteractor: ShadeExpansionTargetDisplayInteractor,
    private val displayAwareShadeElementToggleInteractor: DisplayAwareShadeElementToggleInteractor,
    private val qsShadeElement: QSShadeElement,
    private val notificationElement: NotificationShadeElement,
    private val imeIndicatorChipInteractor: ImeIndicatorChipInteractor,
    shareToAppChipViewModel: ShareToAppChipViewModel,
    @DisplayAware private val ongoingActivityChipsViewModel: OngoingActivityChipsViewModel,
    quickActionChipsViewModelFactory: QuickActionChipsViewModel.Factory,
    @DisplayAware animations: SystemStatusEventAnimationInteractor,
    @DisplayAware private val statusBarContentInsetsViewModel: StatusBarContentInsetsViewModel,
    @DisplayAware bgDisplayScope: CoroutineScope,
    @Background bgDispatcher: CoroutineDispatcher,
    private val uiEventLogger: StatusBarChipsUiEventLogger,
    deviceProvisioningInteractor: DeviceProvisioningInteractor,
    private val userLogoutInteractor: UserLogoutInteractor,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val scrollToTopInteractor: ScrollToTopInteractor,
    private val shellInterface: ShellInterface,
    private val launcherProxyService: LauncherProxyService,
    private val notificationSettingsInteractor: NotificationSettingsInteractor,
    private val agentIconInteractor: AgentIconInteractor,
    @DisplayAware private val agentIconSuppressionViewModel: AgentIconSuppressionViewModel,
    private val headsUpNotificationInteractor: HeadsUpNotificationInteractor,
    clockPositionInteractor: StatusBarClockPositionInteractor,
    @DisplayAware private val statusBarContentInsetsProvider: StatusBarContentInsetsProvider,
    @DisplayAware private val sysUICutoutProvider: SysUICutoutProvider,
    clockInteractor: ClockInteractor,
    clockAutoHideInteractor: StatusBarClockAutoHideInteractor,
) : HomeStatusBarViewModel, HydratedActivatable(enableEnqueuedActivations = true) {

    override val logBuffer = loggerFactory.getOrCreate(logBufferName(thisDisplayId), 60)
    val tableLogger = tableLoggerFactory.getOrCreate(tableLogBufferName(thisDisplayId), 200)

    private val quickActionChipsViewModel by lazy {
        quickActionChipsViewModelFactory.create(thisDisplayId)
    }

    private var agentIconWidth by mutableStateOf(0.dp)

    override val systemStatusIconBlockListInteractor: SystemStatusIconBlocklistInteractor =
        homeStatusBarIconBlockListInteractor

    override val isTransitioningFromLockscreenToOccluded: StateFlow<Boolean> =
        if (SceneContainerFlag.isEnabled) {
                flowOf(false)
            } else {
                keyguardTransitionInteractor
                    .isInTransition(Edge.create(from = LOCKSCREEN, to = OCCLUDED))
                    .distinctUntilChanged()
                    .logDiffsForTable(
                        tableLogBuffer = tableLogger,
                        columnName = COL_LOCK_TO_OCCLUDED,
                        initialValue = false,
                    )
            }
            .stateIn(bgDisplayScope, SharingStarted.WhileSubscribed(), initialValue = false)

    override val transitionFromLockscreenToDreamStartedEvent: Flow<Unit> =
        keyguardTransitionInteractor
            .transition(Edge.create(from = LOCKSCREEN, to = DREAMING))
            .filter { it.transitionState == TransitionState.STARTED }
            .map {}
            .flowOn(bgDispatcher)

    override val mediaProjectionStopDialogDueToCallEndedState =
        shareToAppChipViewModel.stopDialogToShow

    override val quickActionChips
        get() = quickActionChipsViewModel.shownQuickActionChips

    override val areNotificationsLightsOut: Flow<Boolean> =
        combine(
                notificationsInteractor.areAnyNotificationsPresent,
                lightsOutInteractor.isLowProfile(thisDisplayId) ?: flowOf(false),
            ) { hasNotifications, isLowProfile ->
                hasNotifications && isLowProfile
            }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLogger,
                columnName = COL_NOTIF_LIGHTS_OUT,
                initialValue = false,
            )
            .flowOn(bgDispatcher)

    override val areaTint: Flow<StatusBarTintColor> =
        darkIconInteractor
            .darkState(thisDisplayId)
            .map { (areas: Collection<Rect>, tint: Int) ->
                StatusBarTintColor { viewBounds: Rect ->
                    if (DarkIconDispatcher.isInAreas(areas, viewBounds)) {
                        tint
                    } else {
                        DarkIconDispatcher.DEFAULT_ICON_TINT
                    }
                }
            }
            .conflate()
            .distinctUntilChanged()
            .flowOn(bgDispatcher)

    override val areaDark: IsAreaDark by
        darkIconInteractor
            .isAreaDark(thisDisplayId)
            .hydratedStateOf(initialValue = IsAreaDark { true })

    override val useDesktopStatusBar: Boolean by
        desktopInteractor.useDesktopStatusBar.hydratedStateOf(initialValue = false)

    override val isQuickSettingsChipHighlighted: Boolean by
        combine(
                shadeInteractor.isQsExpanded,
                homeStatusBarVisibilityInteractor.isShadeWindowOnThisDisplay,
            ) { isQsExpanded, isShadeOnThisDisplay ->
                isQsExpanded && isShadeOnThisDisplay
            }
            .hydratedStateOf(initialValue = false)

    override val isNotificationsChipHighlighted: Boolean by
        combine(
                shadeInteractor.isNotificationsExpanded,
                homeStatusBarVisibilityInteractor.isShadeWindowOnThisDisplay,
            ) { isNotificationsExpanded, isShadeOnThisDisplay ->
                isNotificationsExpanded && isShadeOnThisDisplay
            }
            .hydratedStateOf(initialValue = false)

    override val hasStatusBarNotifications: Boolean by
        statusBarNotificationIconsInteractor.hasStatusBarNotifications.hydratedStateOf(
            initialValue = false
        )

    override val isNotificationsChipVisible: Boolean by
        if (SceneContainerFlag.isEnabled) {
                combine(
                    desktopInteractor.useDesktopStatusBar,
                    sceneInteractor.currentScene.map { it == Scenes.Gone },
                    notificationSettingsInteractor.isShowNotificationsOnLockScreenEnabled(),
                ) { useDesktop, isSceneGone, isShowNotificationsOnLockScreenEnabled ->
                    if (useDesktop) {
                        isSceneGone || isShowNotificationsOnLockScreenEnabled
                    } else {
                        true
                    }
                }
            } else {
                flowOf(true)
            }
            .hydratedStateOf(initialValue = true)

    override val isNotificationsChipClickable: Boolean by
        deviceProvisioningInteractor.isDeviceProvisioned.hydratedStateOf(initialValue = false)

    override val isQuickSettingsChipClickable: Boolean by
        deviceProvisioningInteractor.isDeviceProvisioned.hydratedStateOf(initialValue = false)

    override val isHomeStatusBarAllowed = homeStatusBarVisibilityInteractor.isHomeStatusBarAllowed

    private val shadeInvocationSplitRatio: Float =
        resources.getFloat(R.dimen.config_invocationGestureSplitRatio)

    override val shouldShowOperatorNameView: Flow<Boolean> =
        combine(
                homeStatusBarVisibilityInteractor.shouldHomeStatusBarBeVisible,
                homeStatusBarInteractor.visibilityViaDisableFlags,
                homeStatusBarInteractor.shouldShowOperatorName,
            ) { shouldStatusBarBeVisible, visibilityViaDisableFlags, shouldShowOperator ->
                shouldStatusBarBeVisible &&
                    visibilityViaDisableFlags.isSystemInfoAllowed &&
                    shouldShowOperator
            }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLogger,
                columnName = COL_SHOW_OPERATOR_NAME,
                initialValue = false,
            )
            .flowOn(bgDispatcher)

    private val chipsVisibilityModel: StateFlow<ChipsVisibilityModel> =
        combine(
                ongoingActivityChipsViewModel.chips,
                homeStatusBarVisibilityInteractor.canShowOngoingActivityChips,
                agentIconSuppressionViewModel.isAgentWhispering,
            ) { chips, canShow, isSuppressed ->
                ChipsVisibilityModel(
                    chips = chips,
                    areChipsAllowed = canShow,
                    isSuppressed = isSuppressed,
                )
            }
            .traceEach(trackGroup(TRACK_GROUP, "chips"), logcat = true) {
                "Chips[allowed=${it.areChipsAllowed} isSuppressed=${it.isSuppressed} " +
                    "numChips=${it.chips.active.size}]"
            }
            .stateIn(
                bgDisplayScope,
                SharingStarted.WhileSubscribed(),
                ChipsVisibilityModel(
                    chips = MultipleOngoingActivityChipsModel(),
                    areChipsAllowed = false,
                ),
            )

    override val ongoingActivityChips: ChipsVisibilityModel by
        chipsVisibilityModel.hydratedStateOf(
            initialValue =
                ChipsVisibilityModel(
                    chips = MultipleOngoingActivityChipsModel(),
                    areChipsAllowed = false,
                )
        )

    override fun onChipBoundsChanged(key: String, bounds: RectF) {
        ongoingActivityChipsViewModel.onChipBoundsChanged(key, bounds)
    }

    override fun onAgentIconWidthChanged(width: Dp) {
        agentIconWidth = width
    }

    override fun onStatusBarTap(eventX: Float) {
        logBuffer.d({ double1 = eventX.toDouble() }, { "Statusbar Tap at x=$double1" })
        scrollToTopInteractor.onScrollToTop(thisDisplayId, eventX.toInt())
    }

    override fun closeLauncherSystemDialogs() {
        launcherProxyService.proxy?.closeSystemDialogs(thisDisplayId)
    }

    override fun onClockClicked() {
        // ImeIndicator is a QuickActions LaunchChip (not PopupChip), with no associated popups. On
        // click it launches the InputMethodPicker (SystemUI Dialog, via InputMethodManager API)
        // that appears as if it were a StatusBar popup, thus is required to mimic the behaviour of
        // StatusBar popups. In particular, click on StatusBar clock should hide InputMethodPicker
        // for consistency, like how they currently trigger the open StatusBar popup (if any) to
        // dismiss (by virtue of the click falling outside the bounds of that popup).
        // TODO(b/518638459): Migrate ImeIndicator chip to become a PopupChip embedding
        // InputMethodPicker once the latter is embeddable, then dismantle this workaround.
        imeIndicatorChipInteractor.hideInputMethodPicker(thisDisplayId)
    }

    override fun onSpacerClicked() {
        // ImeIndicator is a QuickActions LaunchChip (not PopupChip), with no associated popups. On
        // click it launches the InputMethodPicker (SystemUI Dialog, via InputMethodManager API)
        // that appears as if it were a StatusBar popup, thus is required to mimic the behaviour of
        // StatusBar popups. In particular, click on StatusBar spacer should hide InputMethodPicker
        // for consistency, like how they currently trigger the open StatusBar popup (if any) to
        // dismiss (by virtue of the click falling outside the bounds of that popup).
        // TODO(b/518638459): Migrate ImeIndicator chip to become a PopupChip embedding
        // InputMethodPicker once the latter is embeddable, then dismantle this workaround.
        imeIndicatorChipInteractor.hideInputMethodPicker(thisDisplayId)
    }

    override fun onStatusBarLongPressed() {
        if (keyguardInteractor.primaryBouncerShowing.value) {
            return
        }
        shadeInteractor.expandNotificationsShade(
            loggingReason = "HomeStatusBarViewModel.onStatusBarLongPressed"
        )
    }

    override fun onQuickSettingsChipClicked() {
        displayAwareShadeElementToggleInteractor.toggleShadeElement(qsShadeElement, thisDisplayId)
    }

    override fun onNotificationIconChipClicked() {
        displayAwareShadeElementToggleInteractor.toggleShadeElement(
            notificationElement,
            thisDisplayId,
        )
    }

    override fun onShadeExpansionIntent(eventX: Float, statusBarWidth: Int) {
        val isRtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        shadeExpansionTargetDisplayInteractor.setExpansionIntentFromStatusBarEvent(
            eventX = eventX,
            displayId = thisDisplayId,
            statusBarWidth = statusBarWidth,
            shadeInvocationSplitRatio = shadeInvocationSplitRatio,
            isRtl = isRtl,
        )
    }

    private val hasOngoingActivityChips = chipsVisibilityModel.map {
        it.chips.active.any { chip -> !chip.isHidden }
    }

    private val isAnyChipVisible =
        combine(
            hasOngoingActivityChips,
            homeStatusBarVisibilityInteractor.canShowOngoingActivityChips,
        ) { hasChips, canShowChips ->
            hasChips && canShowChips
        }

    private val isAgentIconVisibleFlow: Flow<Boolean> =
        if (StatusBarAgentIcon.isEnabled) {
            combine(
                    homeStatusBarVisibilityInteractor.shouldHomeStatusBarBeVisible,
                    homeStatusBarInteractor.visibilityViaDisableFlags,
                ) { shouldStatusBarBeVisible, visibilityViaDisableFlags ->
                    shouldStatusBarBeVisible &&
                        visibilityViaDisableFlags.isSystemInfoAllowed &&
                        visibilityViaDisableFlags.areNotificationIconsAllowed
                }
                .distinctUntilChanged()
                .logDiffsForTable(
                    tableLogBuffer = tableLogger,
                    columnName = COL_NAME_AGENT_ICON,
                    initialValue = false,
                )
                .flowOn(bgDispatcher)
        } else {
            flowOf(false)
        }

    override val isAgentIconVisible: Boolean by
        isAgentIconVisibleFlow.hydratedStateOf(
            traceName = "isAgentIconVisible",
            initialValue = false,
        )

    override val isAgentIconSupported: Boolean
        get() = agentIconInteractor.isFeatureSupported

    private val hasCenteredCutout: Flow<Boolean> =
        conflatedCallbackFlow {
                val listener =
                    object : StatusBarContentInsetsChangedListener {
                        override fun onStatusBarContentInsetsChanged() {
                            trySend(currentRotationHasCenteredCutout())
                        }
                    }
                statusBarContentInsetsProvider.addCallback(listener)
                trySend(currentRotationHasCenteredCutout())
                awaitClose { statusBarContentInsetsProvider.removeCallback(listener) }
            }
            .distinctUntilChanged()

    override val clockPosition: Flow<ClockPosition> =
        combine(clockPositionInteractor.clockPosition, hasCenteredCutout) {
                position,
                hasCenteredCutout ->
                if (position == ClockPosition.Center && hasCenteredCutout) {
                    ClockPosition.Start
                } else {
                    position
                }
            }
            .distinctUntilChanged()

    override val hideStartSideContentForHeadsUp: Flow<Boolean> =
        headsUpNotificationInteractor.statusBarHeadsUpState.map {
            it is TopPinnedState.Pinned
        }

    private val isClockForceHidden: Flow<Boolean> =
        combine(
            homeStatusBarIconBlockListInteractor.userHiddenIconSlots.map { CLOCK_SLOT in it },
            clockAutoHideInteractor.isClockAutoHidden,
        ) { isDenyListed, isAutoHidden ->
            isDenyListed || isAutoHidden
        }

    override val isClockVisible: Flow<VisibilityModel> =
        combine(
                homeStatusBarVisibilityInteractor.shouldHomeStatusBarBeVisible,
                agentIconSuppressionViewModel.isAgentWhispering,
                homeStatusBarInteractor.visibilityViaDisableFlags,
                isClockForceHidden,
            ) {
                shouldStatusBarBeVisible,
                isSuppressedByAgentIcon,
                visibilityViaDisableFlags,
                isForceHidden ->
                val showClock =
                    shouldStatusBarBeVisible &&
                        !isSuppressedByAgentIcon &&
                        visibilityViaDisableFlags.isClockAllowed &&
                        !isForceHidden
                // Always use View.GONE here, so that we do not get stray spaces
                VisibilityInputs(
                    visibility = showClock.toVisibleOrGone(),
                    allowedByPolicy = shouldStatusBarBeVisible,
                    disableFlags = visibilityViaDisableFlags,
                    isSuppressed = isSuppressedByAgentIcon,
                )
            }
            .toVisibilityModel()
            .logDiffsForTable(
                tableLogBuffer = tableLogger,
                columnPrefix = COL_PREFIX_CLOCK,
                initialValue = VisibilityModel(true.toVisibleOrGone(), false),
            )
            .flowOn(bgDispatcher)

    override val clockAmPmStyle: AmPmStyle by
        clockInteractor.statusBarAmPmStyle
            .map { style ->
                when (style) {
                    ClockInteractor.AM_PM_STYLE_NORMAL -> AmPmStyle.Shown
                    ClockInteractor.AM_PM_STYLE_SMALL -> AmPmStyle.Small
                    else -> AmPmStyle.Gone
                }
            }
            .hydratedStateOf(traceName = "clockAmPmStyle", initialValue = AmPmStyle.Gone)

    override val clockPaddingStart: Dp
        get() {
            return if (StatusBarAgentIcon.isEnabled) {
                agentIconWidth
            } else {
                0.dp
            }
        }

    override val isNotificationIconContainerVisibleFlow: Flow<VisibilityModel> =
        combine(
                homeStatusBarVisibilityInteractor.shouldHomeStatusBarBeVisible,
                isAnyChipVisible,
                agentIconSuppressionViewModel.isAgentWhispering,
                homeStatusBarInteractor.visibilityViaDisableFlags,
            ) {
                shouldStatusBarBeVisible,
                anyChipVisible,
                isSuppressedByAgentIcon,
                visibilityViaDisableFlags ->
                val allowedByPolicy = shouldStatusBarBeVisible && !anyChipVisible
                val showNotificationIconContainer =
                    allowedByPolicy &&
                        !isSuppressedByAgentIcon &&
                        visibilityViaDisableFlags.areNotificationIconsAllowed
                VisibilityInputs(
                    visibility = showNotificationIconContainer.toVisibleOrGone(),
                    allowedByPolicy = allowedByPolicy,
                    disableFlags = visibilityViaDisableFlags,
                    isSuppressed = isSuppressedByAgentIcon,
                )
            }
            .toVisibilityModel()
            .logDiffsForTable(
                tableLogBuffer = tableLogger,
                columnPrefix = COL_PREFIX_NOTIF_CONTAINER,
                initialValue = VisibilityModel(false.toVisibleOrInvisible(), false),
            )
            .flowOn(bgDispatcher)

    override val isNotificationIconContainerVisible: VisibilityModel by
        isNotificationIconContainerVisibleFlow.hydratedStateOf(
            traceName = "isNotificationIconContainerVisible",
            initialValue = VisibilityModel(false.toVisibleOrInvisible(), false),
        )

    private val isSystemInfoVisible =
        combine(
                homeStatusBarVisibilityInteractor.shouldHomeStatusBarBeVisible,
                homeStatusBarInteractor.visibilityViaDisableFlags,
            ) { shouldStatusBarBeVisible, visibilityViaDisableFlags ->
                val showSystemInfo =
                    shouldStatusBarBeVisible && visibilityViaDisableFlags.isSystemInfoAllowed
                VisibilityInputs(
                    visibility = showSystemInfo.toVisibleOrGone(),
                    allowedByPolicy = shouldStatusBarBeVisible,
                    disableFlags = visibilityViaDisableFlags,
                )
            }
            .toVisibilityModel()

    override val systemInfoCombinedVis =
        combine(isSystemInfoVisible, animations.animationState) { sysInfoVisible, animationState ->
                SystemInfoCombinedVisibilityModel(sysInfoVisible, animationState)
            }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLogger,
                columnPrefix = COL_PREFIX_SYSTEM_INFO,
                initialValue =
                    SystemInfoCombinedVisibilityModel(VisibilityModel(View.VISIBLE, false), Idle),
            )
            .stateIn(
                bgDisplayScope,
                SharingStarted.WhileSubscribed(),
                SystemInfoCombinedVisibilityModel(VisibilityModel(View.VISIBLE, false), Idle),
            )

    override val iconBlockList: Flow<List<String>> =
        homeStatusBarIconBlockListInteractor.iconBlockList.flowOn(bgDispatcher)

    override val isBatteryVisible: Flow<Boolean> =
        homeStatusBarIconBlockListInteractor.userHiddenIconSlots
            .map { BATTERY_SLOT !in it }
            .distinctUntilChanged()
            .flowOn(bgDispatcher)

    override val contentInsets: Insets
        get() =
            if (StatusBarAgentIcon.isEnabled || StatusBarHeadline.isEnabled) {
                statusBarContentInsetsViewModel.contentInsets
            } else {
                Insets.of(0, 0, 0, 0)
            }

    override val isSignOutButtonVisible: Boolean by
        if (
                (Flags.signOutButtonOnKeyguardStatusBar() ||
                    Flags.signOutButtonOnKeyguardStatusBar2()) &&
                    keyguardInteractor.isSignOutButtonOnStatusBarEnabled
            ) {
                combine(
                    userLogoutInteractor.isLogoutToSystemUserEnabled,
                    deviceProvisioningInteractor.isDeviceProvisioned,
                    sceneInteractor.currentScene,
                ) { isLogoutToSystemUserEnabled, isDeviceProvisioned, currentScene ->
                    isLogoutToSystemUserEnabled &&
                        isDeviceProvisioned &&
                        currentScene == Scenes.Lockscreen
                }
            } else {
                flowOf(false)
            }
            .hydratedStateOf(initialValue = false)

    override val isGuestUser: Boolean by
        selectedUserInteractor.selectedUserInfo
            .map { it.isGuest }
            .hydratedStateOf(initialValue = selectedUserInteractor.isGuestUser())

    override fun onSignOut() {
        logBuffer.d { "onSignOut" }
        enqueueOnActivatedScope { userLogoutInteractor.logOutToSystemUser() }
    }

    private fun currentRotationHasCenteredCutout(): Boolean {
        val topCutout =
            sysUICutoutProvider.cutoutInfoForCurrentDisplayAndRotation()?.cutout?.boundingRectTop
        return topCutout != null &&
            !topCutout.isEmpty &&
            !statusBarContentInsetsProvider.currentRotationHasCornerCutout()
    }

    @View.Visibility
    private fun Boolean.toVisibleOrGone(): Int {
        return if (this) View.VISIBLE else View.GONE
    }

    // Similar to the above, but uses INVISIBLE in place of GONE
    @View.Visibility
    private fun Boolean.toVisibleOrInvisible(): Int = if (this) View.VISIBLE else View.INVISIBLE

    override suspend fun onActivated() {
        coroutineScope {
            if (StatusBarQuickActionChips.isEnabled) {
                launch { quickActionChipsViewModel.activate() }
            }
            if (StatusBarAgentIcon.isEnabled) {
                launch { statusBarContentInsetsViewModel.activate() }
            }
            launch { uiEventLogger.hydrateUiEventLogging(chipsFlow = chipsVisibilityModel) }
            awaitCancellation()
        }
    }

    override fun onStatusBarHoverChanged(isHovering: Boolean, x: Float, y: Float) {
        shellInterface.onStatusBarHoverChanged(thisDisplayId, isHovering, x, y)
    }

    /** Inject this to create the display-dependent view model */
    @AssistedFactory
    interface HomeStatusBarViewModelFactoryImpl :
        HomeStatusBarViewModel.HomeStatusBarViewModelFactory {
        override fun create(): HomeStatusBarViewModelImpl
    }

    companion object {
        private const val COL_LOCK_TO_OCCLUDED = "Lock->Occluded"
        private const val COL_NOTIF_LIGHTS_OUT = "notifLightsOut"
        private const val COL_SHOW_OPERATOR_NAME = "showOperatorName"
        private const val COL_NAME_AGENT_ICON = "agentIcon"
        private const val COL_PREFIX_CLOCK = "clock"
        private const val COL_PREFIX_NOTIF_CONTAINER = "notifContainer"
        private const val COL_PREFIX_SYSTEM_INFO = "systemInfo"

        private const val CLOCK_SLOT = "clock"
        private const val BATTERY_SLOT = "battery"

        private const val TAG = "HomeStatusBarViewModel"

        private const val TRACK_GROUP = "StatusBar"

        private fun logBufferName(displayId: Int) = "HomeStatusBarViewModelLog[$displayId]"

        private fun tableLogBufferName(displayId: Int) =
            "HomeStatusBarViewModelTableLog[$displayId]"

        private fun LogBuffer.d(initializer: MessageInitializer = {}, printer: MessagePrinter) =
            this.log(TAG, LogLevel.DEBUG, initializer, printer)
    }
}

/** Lookup the color for a given view in the status bar */
fun interface StatusBarTintColor {
    @ColorInt fun tint(viewBounds: Rect): Int
}

/**
 * Extension to convert a flow of visibility inputs into a flow of [VisibilityModel].
 *
 * It uses [pairwise] to keep track of the previous state and determine if the visibility change
 * should be animated. Specifically:
 * - We do NOT animate if the change was triggered by a policy change (e.g. shade open/close).
 * - We DO animate if the change was triggered only by disable flags changes, and the flags request
 *   animation.
 * - We DO animate if the change was triggered by agent icon whisper suppression.
 */
private fun Flow<VisibilityInputs>.toVisibilityModel(): Flow<VisibilityModel> {
    return this.pairwise(initialValue = null)
        .map { (previous, current) ->
            if (previous == null) {
                VisibilityModel(current.visibility, shouldAnimateChange = false)
            } else {
                val policyChanged = current.allowedByPolicy != previous.allowedByPolicy
                val disableFlagsChanged = current.disableFlags != previous.disableFlags
                val isSuppressedChanged = current.isSuppressed != previous.isSuppressed
                val animate =
                    isSuppressedChanged ||
                        (!policyChanged && disableFlagsChanged && current.disableFlags.animate)
                VisibilityModel(current.visibility, animate)
            }
        }
        .distinctUntilChanged()
}

private data class VisibilityInputs(
    val visibility: Int,
    val allowedByPolicy: Boolean,
    val disableFlags: StatusBarDisableFlagsVisibilityModel,
    val isSuppressed: Boolean = false,
)
