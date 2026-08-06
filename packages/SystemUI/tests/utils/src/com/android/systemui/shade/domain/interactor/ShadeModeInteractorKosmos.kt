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

import android.content.testableContext
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import com.android.systemui.common.ui.data.repository.fakeConfigurationRepository
import com.android.systemui.display.data.repository.displayStateRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.res.R
import com.android.systemui.shade.data.repository.shadeConfigRepository
import com.android.systemui.shade.shared.flag.DualShadeFlag
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.util.compose.state.snapshotFlowBuilder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking

val Kosmos.shadeModeInteractor by Fixture {
    ShadeModeInteractorImpl(
        applicationScope = applicationCoroutineScope,
        shadeConfigRepository = shadeConfigRepository,
        tableLogBuffer = logcatTableLogBuffer(this, "sceneFrameworkTableLogBuffer"),
        snapshotFlowBuilder = snapshotFlowBuilder,
    )
}

var Kosmos.fakeShadeModeInteractor: FakeShadeModeInteractorImpl by Fixture {
    FakeShadeModeInteractorImpl()
}

/*
 * A fake ShadeModeInteractor for lightweight testing; for classes that are instantiated with a
 * ShadeModeInteractor but whose tests don't need to mutate the internal state of applicationScope,
 * shadeConfigRepository, or tableLogBuffer.
 *
 * Example usage via its Fixture:
 *
 * private val fakeShadeModeInteractor = kosmos.fakeShadeModeInteractor
 *
 * // To enable Split Shade for a unit test
 * fakeShadeModeInteractor.shadeMode = ShadeMode.Split
 *
 */
class FakeShadeModeInteractorImpl : ShadeModeInteractor {
    override var shadeMode: ShadeMode by mutableStateOf(ShadeMode.Dual)
    @Deprecated(
        "Prefer the more performant non-Flow version.",
        replaceWith = ReplaceWith("shadeMode"),
    )
    override val shadeModeFlow: Flow<ShadeMode> = snapshotFlow { shadeMode }

    override var isFullWidthShade: Boolean by mutableStateOf(false)
    @Deprecated(
        "Prefer the more performant non-Flow version.",
        replaceWith = ReplaceWith("isFullWidthShade"),
    )
    override val isFullWidthShadeFlow: Flow<Boolean> = snapshotFlow { isFullWidthShade }

    override var notificationStackHorizontalAlignment: Alignment.Horizontal by
        mutableStateOf(Alignment.CenterHorizontally)
}

val Kosmos.shadeMode by Fixture { shadeModeInteractor.shadeMode }

// TODO(b/391578667): Make this user-aware once supported by FakeSecureSettingsRepository.
/**
 * Enables the Dual Shade setting, and (optionally) sets the shade layout to be wide (`true`) or
 * narrow (`false`).
 *
 * In a wide layout, notifications and quick settings shades each take up only half the screen
 * width. In a narrow layout, they each take up the entire screen width.
 *
 * @param enabledBySetting Whether to enable it via the user-visible setting (`true`), or by default
 *   (`false`).
 */
fun Kosmos.enableDualShade(wideLayout: Boolean? = null, enabledBySetting: Boolean = true) {
    check(DualShadeFlag.isEnabled) {
        "Dual Shade not supported when ${DualShadeFlag.FLAG_NAME} is disabled."
    }
    if (enabledBySetting) {
        overrideResource(com.android.settingslib.R.bool.config_useDualShadeSetting, true)
        runBlocking { secureSettingsRepository.setBoolean(Settings.Secure.DUAL_SHADE, true) }
    } else {
        overrideResource(com.android.settingslib.R.bool.config_useDualShadeSetting, false)
    }
    fakeConfigurationRepository.onConfigurationChange()

    if (wideLayout != null) {
        overrideShadeResources(
            isWideLayout = wideLayout,
            isSplitShade = wideLayout,
            isLargeScreen = wideLayout,
        )
        displayStateRepository.setIsWideScreen(wideLayout)
    }
    fakeShadeModeInteractor.shadeMode = ShadeMode.Dual
}

// TODO(b/391578667): Make this user-aware once supported by FakeSecureSettingsRepository.
fun Kosmos.disableDualShade(disabledBySetting: Boolean = true) {
    if (disabledBySetting) {
        overrideResource(com.android.settingslib.R.bool.config_useDualShadeSetting, true)
        runBlocking { secureSettingsRepository.setBoolean(Settings.Secure.DUAL_SHADE, false) }
    } else {
        overrideResource(com.android.settingslib.R.bool.config_useDualShadeSetting, false)
        overrideResource(R.bool.config_dualShadeEnabledByDefault, false)
    }
    fakeConfigurationRepository.onConfigurationChange()
}

fun Kosmos.enableSingleShade(wideLayout: Boolean = false, isLargeScreen: Boolean = false) {
    disableDualShade()
    configureSingleShadeResources(wideLayout, isLargeScreen)
    fakeShadeModeInteractor.shadeMode = ShadeMode.Single
}

fun Kosmos.enableSplitShade() {
    check(!DualShadeFlag.isEnabled) {
        "Split Shade not supported when ${DualShadeFlag.FLAG_NAME} is enabled."
    }
    disableDualShade()
    configureSplitShadeResources()
    fakeShadeModeInteractor.shadeMode = ShadeMode.Split
}

fun Kosmos.configureSingleShadeResources(
    wideLayout: Boolean = false,
    isLargeScreen: Boolean = false,
) {
    overrideShadeResources(
        isWideLayout = wideLayout,
        isSplitShade = false,
        isLargeScreen = isLargeScreen,
    )
    displayStateRepository.setIsWideScreen(wideLayout)
    displayStateRepository.setIsLargeScreen(isLargeScreen)
}

fun Kosmos.configureSplitShadeResources() {
    overrideShadeResources(isWideLayout = true, isSplitShade = true, isLargeScreen = true)
    displayStateRepository.setIsWideScreen(true)
    displayStateRepository.setIsLargeScreen(true)
}

private fun Kosmos.overrideShadeResources(
    isWideLayout: Boolean,
    isSplitShade: Boolean,
    isLargeScreen: Boolean,
) {
    overrideResource(R.bool.config_isFullWidthShade, !isWideLayout)
    overrideResource(R.bool.config_use_split_notification_shade, isSplitShade)
    overrideResource(R.bool.config_use_large_screen_shade_header, isLargeScreen)
    fakeConfigurationRepository.onConfigurationChange()
}

private fun Kosmos.overrideResource(id: Int, value: Boolean) {
    testableContext.orCreateTestableResources.addOverride(id, value)
}
