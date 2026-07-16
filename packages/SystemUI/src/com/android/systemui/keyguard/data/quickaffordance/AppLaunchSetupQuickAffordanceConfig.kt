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

package com.android.systemui.keyguard.data.quickaffordance

import android.content.Context
import android.content.Intent
import com.android.systemui.animation.Expandable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository
import com.android.systemui.keyguard.data.repository.KeyguardQuickAffordanceRepository.Companion.ACTION_LAUNCH_QUICK_AFFORDANCE_APP_PICKER
import com.android.systemui.keyguard.domain.interactor.AppLaunchQuickAffordanceInteractor
import com.android.systemui.res.R
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@SysUISingleton
class AppLaunchSetupQuickAffordanceConfig
@Inject
constructor(
    @Application private val context: Context,
    private val appLaunchQuickAffordanceInteractor: AppLaunchQuickAffordanceInteractor,
) : KeyguardQuickAffordanceConfig {

    override val key: String = BuiltInKeyguardQuickAffordanceKeys.APP_LAUNCH_SETUP

    override val pickerIconResourceId: Int = R.drawable.ic_add

    override fun pickerName(): String =
        context.getString(R.string.app_launch_quick_affordance_setup_name)

    override val lockScreenState: Flow<KeyguardQuickAffordanceConfig.LockScreenState> =
        flowOf(KeyguardQuickAffordanceConfig.LockScreenState.Hidden)

    override suspend fun getPickerScreenState(): KeyguardQuickAffordanceConfig.PickerScreenState {
        val configuredCount = appLaunchQuickAffordanceInteractor.activeShortcuts.value.size
        val maxShortcuts = AppLaunchQuickAffordanceRepository.MAX_APP_LAUNCH_SHORTCUTS
        val remaining = maxShortcuts - configuredCount
        return if (remaining > 0) {
            KeyguardQuickAffordanceConfig.PickerScreenState.Disabled(
                enablementTitle =
                    context.getString(R.string.app_launch_quick_affordance_setup_enablement_title),
                enablementExplanation =
                    context.getString(
                        R.string.app_launch_quick_affordance_setup_enablement_explanation,
                        maxShortcuts,
                        remaining,
                    ),
                enablementActionText =
                    context.getString(R.string.app_launch_quick_affordance_setup_enablement_action),
                enablementActionIntent =
                    Intent(ACTION_LAUNCH_QUICK_AFFORDANCE_APP_PICKER).apply {
                        `package` = "com.android.systemui"
                    },
            )
        } else {
            KeyguardQuickAffordanceConfig.PickerScreenState.Disabled(
                enablementTitle =
                    context.getString(R.string.app_launch_quick_affordance_setup_enablement_title),
                enablementExplanation =
                    context.getString(
                        R.string.app_launch_quick_affordance_setup_enablement_explanation_limit,
                        maxShortcuts,
                    ),
            )
        }
    }

    override fun onTriggered(
        expandable: Expandable?
    ): KeyguardQuickAffordanceConfig.OnTriggeredResult {
        return KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true)
    }
}
