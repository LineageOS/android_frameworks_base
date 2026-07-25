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

package com.android.systemui.keyguard.ui.viewmodel

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.ui.composable.DeviceEntryOverlay
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Aggregates state across all registered [DeviceEntryOverlay]s to drive the showing, hiding, and
 * touch consuming properties of the device entry window.
 */
@SysUISingleton
class DeviceEntryWindowViewModel
@Inject
constructor(
    @param:Application private val applicationScope: CoroutineScope,
    overlaysSet: Set<@JvmSuppressWildcards DeviceEntryOverlay>,
) {
    /** Overlays sorted in rendering z-order. */
    val overlays: List<DeviceEntryOverlay> = overlaysSet.sortedBy { it.order }

    /** Window state to apply. */
    val windowState: StateFlow<WindowState> =
        combine(overlays.map { it.windowState }) { overlayStates ->
                WindowState(
                    shouldAddWindow = overlayStates.any { it.shouldAddWindow },
                    shouldConsumeTouches =
                        overlayStates.any { it.shouldAddWindow && it.shouldConsumeTouches },
                )
            }
            .distinctUntilChanged()
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = WindowState(shouldAddWindow = false, shouldConsumeTouches = false),
            )

    data class WindowState(val shouldAddWindow: Boolean, val shouldConsumeTouches: Boolean)
}
