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

package com.android.systemui.keyguard.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardClockInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.ClockSize
import com.android.systemui.keyguard.shared.model.ClockSizeSetting
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.ui.composable.elements.UnfoldTranslations
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.unfold.domain.interactor.UnfoldTransitionInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map

class LockscreenUpperRegionViewModel
@AssistedInject
constructor(
    clockInteractor: KeyguardClockInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    keyguardInteractor: KeyguardInteractor,
    private val unfoldTransitionInteractor: UnfoldTransitionInteractor,
    headsUpNotificationInteractor: HeadsUpNotificationInteractor,
    private val keyguardMediaViewModelFactory: KeyguardMediaViewModel.Factory,
    activeNotificationsInteractor: ActiveNotificationsInteractor,
    transitionInteractor: KeyguardTransitionInteractor,
    desktopInteractor: DesktopInteractor,
) : HydratedActivatable() {
    data class Decision<T>(val choice: T, val reason: String)

    val isNotificationStackActive: Boolean by
        activeNotificationsInteractor.areAnyNotificationsPresent.hydratedStateOf(
            initialValue = activeNotificationsInteractor.areAnyNotificationsPresentValue
        )

    val unfoldTranslations: UnfoldTranslations =
        object : UnfoldTranslations {
            override val start: Float by
                unfoldTransitionInteractor
                    .unfoldTranslationX(isOnStartSide = true)
                    .hydratedStateOf(traceName = "unfoldTranslations.start", initialValue = 0f)

            override val end: Float by
                unfoldTransitionInteractor
                    .unfoldTranslationX(isOnStartSide = false)
                    .hydratedStateOf(traceName = "unfoldTranslations.end", initialValue = 0f)
        }

    val shadeMode: ShadeMode
        get() = shadeModeInteractor.shadeMode

    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.IsFullWidth"),
    )
    val narrowLayout: Boolean
        get() = shadeModeInteractor.isFullWidthShade

    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.Notifications.horizontalAlignment"),
    )
    val notificationsHorizontalAlignment: Alignment.Horizontal
        get() = shadeModeInteractor.notificationStackHorizontalAlignment

    val shouldSkipTransition: Boolean by
        transitionInteractor.transitionState
            .map { state ->
                state.transitionState.isTransitioning() &&
                    (state.from == KeyguardState.OFF || state.from == KeyguardState.DOZING)
            }
            .hydratedStateOf(initialValue = false)

    private val keyguardMediaViewModel: KeyguardMediaViewModel by lazy {
        keyguardMediaViewModelFactory.create()
    }

    val useDesktopStatusBar: Boolean by
        desktopInteractor.useDesktopStatusBar.hydratedStateOf(initialValue = false)

    val isMediaVisible: Boolean
        get() = keyguardMediaViewModel.isMediaVisible

    private val forcedClockSize: ClockSize? by
        clockInteractor.forcedClockSize.hydratedStateOf(initialValue = null)

    private val clockSizeSetting: ClockSizeSetting by
        clockInteractor.selectedClockSize.hydratedStateOf()

    val clockSize: Decision<ClockSize>
        get() {
            return forcedClockSize?.let { Decision(it, "forcedClockSize") }
                ?: when (clockSizeSetting) {
                    ClockSizeSetting.SMALL -> Decision(ClockSize.SMALL, "clockSizeSetting == SMALL")
                    ClockSizeSetting.DYNAMIC -> {
                        when {
                            narrowLayout && isNotificationStackActive ->
                                Decision(ClockSize.SMALL, "isNotificationStackActive")
                            keyguardMediaViewModel.isMediaVisible ->
                                Decision(ClockSize.SMALL, "isMediaVisible")
                            else -> Decision(ClockSize.LARGE, "Default Case")
                        }
                    }
                }
        }

    private val isDozing: Boolean by keyguardInteractor.isDozing.hydratedStateOf()

    private val isHeadsUpNotificationActive: Boolean by
        headsUpNotificationInteractor.isHeadsUpOrAnimatingAway.hydratedStateOf(initialValue = false)

    private val isPromotedNotificationActive: Boolean by
        clockInteractor.isAodPromotedNotificationPresent.hydratedStateOf(initialValue = false)

    val isTwoColumn: Decision<Boolean>
        get() =
            when {
                clockSize.choice == ClockSize.SMALL -> Decision(true, "clockSize == SMALL")
                !isDozing && (isNotificationStackActive || keyguardMediaViewModel.isMediaVisible) ->
                    Decision(true, "!isDozing && (isNotificationStackActive || isMediaVisible)")
                isDozing && isHeadsUpNotificationActive ->
                    Decision(true, "isDozing && isHeadsUpNotificationActive")
                isDozing && isPromotedNotificationActive ->
                    Decision(true, "isDozing && isPromotedNotificationActive")
                else -> Decision(false, "Default Case")
            }

    override suspend fun onActivated() {
        coroutineScope { launch { keyguardMediaViewModel.activate() } }
    }

    @AssistedFactory
    interface Factory {
        fun create(): LockscreenUpperRegionViewModel
    }
}
