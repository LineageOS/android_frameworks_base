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

import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryBypassInteractor
import com.android.systemui.auth.biometrics.fingerprint.udfps.interactor.DeviceEntryUdfpsInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.wallpapers.domain.interactor.WallpaperFocalAreaInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map

class LockscreenRootViewModel
@AssistedInject
constructor(
    val touchHandlingFactory: KeyguardTouchHandlingViewModel.Factory,
    private val shadeModeInteractor: ShadeModeInteractor,
    deviceEntryBypassInteractor: DeviceEntryBypassInteractor,
    deviceEntryUdfpsInteractor: DeviceEntryUdfpsInteractor,
    burnInMovementFactory: BurnInMovementState.Factory,
    private val wallpaperFocalAreaInteractor: WallpaperFocalAreaInteractor,
    keyguardTransitionInteractor: KeyguardTransitionInteractor,
) : HydratedActivatable() {
    val burnIn: BurnInMovementState = burnInMovementFactory.create()

    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.IsFullWidth"),
    )
    val isFullWidthShade: Boolean
        get() = shadeModeInteractor.isFullWidthShade

    /** @see DeviceEntryBypassInteractor.isBypassEnabled */
    val isBypassEnabled: Boolean by deviceEntryBypassInteractor.isBypassEnabled.hydratedStateOf()

    /** Whether currently on AOD */
    val isOnAod: Boolean by
        keyguardTransitionInteractor
            .transitionValue(KeyguardState.AOD)
            .map { it > 0f }
            .hydratedStateOf(false)

    /** Whether udfps is supported. */
    val isUdfpsSupported: Boolean by deviceEntryUdfpsInteractor.isUdfpsSupported.hydratedStateOf()

    override suspend fun onActivated() {
        coroutineScope { launch("BurnIn") { burnIn.activate() } }
    }

    fun setMediaPlayerBottom(bottom: Float) {
        wallpaperFocalAreaInteractor.setMediaPlayerBottom(bottom)
    }

    fun setShortcutTop(top: Float) {
        wallpaperFocalAreaInteractor.setShortcutTop(top)
    }

    fun setSmallClockBottom(bottom: Float) {
        wallpaperFocalAreaInteractor.setSmallClockBottom(bottom)
    }

    fun setSmartspaceCardBottom(bottom: Float) {
        wallpaperFocalAreaInteractor.setSmartspaceCardBottom(bottom)
    }

    @AssistedFactory
    interface Factory {
        fun create(): LockscreenRootViewModel
    }
}
