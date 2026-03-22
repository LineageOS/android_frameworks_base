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

package com.android.systemui.shade.domain.interactor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.scene.domain.SceneFrameworkTableLog
import com.android.systemui.shade.data.repository.ShadeConfigRepository
import com.android.systemui.shade.shared.flag.DualShadeFlag
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Defines interface for classes that can provide state and business logic related to the mode of
 * the shade.
 */
interface ShadeModeInteractor {

    /** The version of the shade layout to use. */
    val shadeMode: ShadeMode
    /** Legacy adapter for [shadeMode]. Do not use in new Compose/State-based code. */
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("shadeMode"))
    val shadeModeFlow: Flow<ShadeMode>

    /**
     * Whether the shade layout should be full width (true) or floating (false).
     *
     * In a floating (aka wide) layout, notifications and quick settings each take up only up to
     * half the screen width (whether they are shown at the same time or not).
     *
     * In a full width (aka narrow) layout, they can each be as wide as the entire screen.
     *
     * Note: In non-Dual-Shade modes, this value may be `true` even when the screen is wide.
     */
    val isFullWidthShade: Boolean
    /** Legacy adapter for [isFullWidthShade] */
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("isFullWidthShade"))
    val isFullWidthShadeFlow: Flow<Boolean>

    /**
     * The horizontal alignment of the notification stack on the screen. This determines the
     * position of the notifications shade, lockscreen content columns, HUNs, etc.
     */
    val notificationStackHorizontalAlignment: Alignment.Horizontal
    /** Legacy adapter for [notificationStackHorizontalAlignment]. */
    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("notificationStackHorizontalAlignment"),
    )
    val notificationStackHorizontalAlignmentFlow: Flow<Alignment.Horizontal>

    /** Convenience shortcut for querying whether the current [shadeMode] is [ShadeMode.Dual]. */
    val isDualShade: Boolean
        get() = shadeMode is ShadeMode.Dual

    /** Convenience shortcut for querying whether the current [shadeMode] is [ShadeMode.Split]. */
    val isSplitShade: Boolean
        get() = shadeMode is ShadeMode.Split
}

class ShadeModeInteractorImpl
@Inject
constructor(
    @Background applicationScope: CoroutineScope,
    private val shadeConfigRepository: ShadeConfigRepository,
    @SceneFrameworkTableLog private val tableLogBuffer: TableLogBuffer,
    @Main private val snapshotFlowBuilder: SnapshotFlowBuilder,
) : ShadeModeInteractor {

    init {
        applicationScope.launch {
            snapshotFlowBuilder
                .snapshotFlow { isFullWidthShade }
                .logDiffsForTable(
                    tableLogBuffer = tableLogBuffer,
                    columnName = "isFullWidthShade",
                    initialValue = isFullWidthShade,
                )
                .collect()
        }

        applicationScope.launch {
            snapshotFlowBuilder
                .snapshotFlow { shadeMode }
                .logDiffsForTable(tableLogBuffer = tableLogBuffer, initialValue = shadeMode)
                .collect()
        }
    }

    private val isDualShadeEnabled: Boolean
        get() {
            if (!DualShadeFlag.isEnabled) {
                return false
            }

            return if (shadeConfigRepository.useDualShadeSetting) {
                shadeConfigRepository.isDualShadeSettingEnabled
            } else {
                shadeConfigRepository.isDualShadeEnabledByDefault
            }
        }

    override val isFullWidthShade: Boolean
        get() {
            return if (DualShadeFlag.isEnabled) {
                if (isDualShadeEnabled) {
                    // Dual Shade should be shown
                    shadeConfigRepository.isFullWidthShade
                } else {
                    // Single shade should be shown
                    true
                }
            } else {
                !shadeConfigRepository.legacyUseSplitShade
            }
        }

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("isFullWidthShade"))
    override val isFullWidthShadeFlow: Flow<Boolean> =
        snapshotFlowBuilder.snapshotFlow { isFullWidthShade }

    override val shadeMode: ShadeMode
        get() {
            return if (DualShadeFlag.isEnabled) {
                if (isDualShadeEnabled) ShadeMode.Dual else ShadeMode.Single
            } else {
                if (isFullWidthShade) ShadeMode.Single else ShadeMode.Split
            }
        }

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("shadeMode"))
    override val shadeModeFlow: Flow<ShadeMode> = snapshotFlowBuilder.snapshotFlow { shadeMode }

    override val notificationStackHorizontalAlignment: Alignment.Horizontal
        get() {
            return when (shadeMode) {
                is ShadeMode.Single -> Alignment.CenterHorizontally
                is ShadeMode.Split -> Alignment.End
                is ShadeMode.Dual -> {
                    if (isFullWidthShade) {
                        Alignment.CenterHorizontally
                    } else if (shadeConfigRepository.isNotificationShadeOnTopEnd) {
                        Alignment.End
                    } else {
                        Alignment.Start
                    }
                }
            }
        }

    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("notificationStackHorizontalAlignment"),
    )
    override val notificationStackHorizontalAlignmentFlow: Flow<Alignment.Horizontal> =
        snapshotFlowBuilder.snapshotFlow { notificationStackHorizontalAlignment }
}

open class ShadeModeInteractorEmptyImpl
@Inject
constructor(@Main private val snapshotFlowBuilder: SnapshotFlowBuilder) : ShadeModeInteractor {
    override val shadeMode: ShadeMode by mutableStateOf(ShadeMode.Single)
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("shadeMode"))
    override val shadeModeFlow: Flow<ShadeMode> = snapshotFlowBuilder.snapshotFlow { shadeMode }

    override val isFullWidthShade: Boolean by mutableStateOf(true)
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("isFullWidthShade"))
    override val isFullWidthShadeFlow: Flow<Boolean> =
        snapshotFlowBuilder.snapshotFlow { isFullWidthShade }

    override val notificationStackHorizontalAlignment: Alignment.Horizontal by
        mutableStateOf(Alignment.CenterHorizontally)
    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("notificationStackHorizontalAlignment"),
    )
    override val notificationStackHorizontalAlignmentFlow: Flow<Alignment.Horizontal> =
        snapshotFlowBuilder.snapshotFlow { notificationStackHorizontalAlignment }
}
