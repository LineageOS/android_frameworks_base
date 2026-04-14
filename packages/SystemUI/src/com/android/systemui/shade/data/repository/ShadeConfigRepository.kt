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

package com.android.systemui.shade.data.repository

import android.content.res.Resources
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.common.ui.data.repository.ConfigurationRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.flags.FeatureFlagsClassic
import com.android.systemui.flags.Flags
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import com.android.systemui.util.kotlin.emitOnStart
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * Provides shade configuration values for the window currently hosting the shade. This is mainly a
 * convenience wrapper; the same values may be accessed directly from a [ShadeDisplayAware] context.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class ShadeConfigRepository
@Inject
constructor(
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @ShadeDisplayAware private val resources: Resources,
    @ShadeDisplayAware private val configurationRepository: ConfigurationRepository,
    private val secureSettingsRepository: SecureSettingsRepository,
    private val featureFlags: FeatureFlagsClassic,
    @Main private val snapshotFlowBuilder: SnapshotFlowBuilder,
) : HydratedActivatable() {

    /** @see ShadeModeInteractor.isFullWidthShade */
    var isFullWidthShade: Boolean by
        mutableStateOf(resources.getBoolean(R.bool.config_isFullWidthShade))
        private set

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("isFullWidthShade"))
    val isFullWidthShadeFlow: Flow<Boolean> = snapshotFlowBuilder.snapshotFlow { isFullWidthShade }

    /**
     * Whether Dual Shade should be enabled in the absence of an explicit preference set by the
     * user.
     */
    var isDualShadeEnabledByDefault: Boolean by
        mutableStateOf(resources.getBoolean(R.bool.config_dualShadeEnabledByDefault))
        private set

    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("isDualShadeEnabledByDefault"),
    )
    val isDualShadeEnabledByDefaultFlow: Flow<Boolean> =
        snapshotFlowBuilder.snapshotFlow { isDualShadeEnabledByDefault }

    /**
     * Whether an explicit preference set by the user enabled (`true`) or disabled (`false`) Dual
     * Shade. If no preference was set explicitly, this emits the same values as
     * [isDualShadeEnabledByDefault].
     */
    var isDualShadeSettingEnabled: Boolean by mutableStateOf(false)
        private set

    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("isDualShadeSettingEnabled"),
    )
    val isDualShadeSettingEnabledFlow: Flow<Boolean> =
        snapshotFlowBuilder.snapshotFlow { isDualShadeSettingEnabled }

    /**
     * Whether to allow the user to choose between Single and Dual Shade modes via the Settings app.
     * When `false`, the preference and associated Settings Page are absent from the Settings app
     * (including any shortcuts to them), the user preference value is ignored, and
     * [isDualShadeEnabledByDefault] is used.
     */
    var useDualShadeSetting: Boolean by mutableStateOf(false)
        private set

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("useDualShadeSetting"))
    val useDualShadeSettingFlow: Flow<Boolean> =
        snapshotFlowBuilder.snapshotFlow { useDualShadeSetting }

    /**
     * Whether notifications shade should be in the top end position (e.g. the right side of the
     * screen in an LTR locale) on wide screens. Only used in Dual Shade mode, when
     * `config_isFullWidthShade` is `false`. Ignored in all other cases.
     */
    var isNotificationShadeOnTopEnd: Boolean by mutableStateOf(false)
        private set

    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("isNotificationShadeOnTopEnd"),
    )
    val isNotificationShadeOnTopEndFlow: Flow<Boolean> =
        snapshotFlowBuilder.snapshotFlow { isNotificationShadeOnTopEnd }

    /**
     * Whether the shade layout should be Split Shade (`true`) or Single Shade (`false`). Only
     * applicable when Dual Shade is disabled.
     */
    var legacyUseSplitShade: Boolean by mutableStateOf(false)
        private set

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("legacyUseSplitShade"))
    val legacyUseSplitShadeFlow: Flow<Boolean> =
        snapshotFlowBuilder.snapshotFlow { legacyUseSplitShade }

    private fun updateFromResources() {
        isFullWidthShade = resources.getBoolean(R.bool.config_isFullWidthShade)
        isDualShadeEnabledByDefault = resources.getBoolean(R.bool.config_dualShadeEnabledByDefault)
        useDualShadeSetting =
            resources.getBoolean(com.android.settingslib.R.bool.config_useDualShadeSetting)
        isNotificationShadeOnTopEnd = resources.getBoolean(R.bool.config_notificationShadeOnTopEnd)

        legacyUseSplitShade =
            resources.getBoolean(R.bool.config_use_split_notification_shade) ||
                (featureFlags.isEnabled(Flags.LOCKSCREEN_ENABLE_LANDSCAPE) &&
                    resources.getBoolean(R.bool.force_config_use_split_notification_shade))
    }

    override suspend fun onActivated() {
        coroutineScope {
            launch {
                configurationRepository.onConfigurationChange
                    .emitOnStart()
                    .flowOn(backgroundDispatcher)
                    .collect { updateFromResources() }
            }

            if (SceneContainerFlag.isEnabled) {
                launch {
                    snapshotFlowBuilder
                        .snapshotFlow { isDualShadeEnabledByDefault }
                        .collectLatest { defaultValue ->
                            secureSettingsRepository
                                .boolSetting(
                                    Settings.Secure.DUAL_SHADE,
                                    defaultValue = defaultValue,
                                )
                                .flowOn(backgroundDispatcher)
                                .collect { settingValue ->
                                    isDualShadeSettingEnabled = settingValue
                                }
                        }
                }
            }
        }
    }
}
