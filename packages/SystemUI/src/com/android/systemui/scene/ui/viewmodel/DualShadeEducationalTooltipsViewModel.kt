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

package com.android.systemui.scene.ui.viewmodel

import android.app.ActivityManager
import android.content.Intent
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.DualShadeEducationInteractor
import com.android.systemui.scene.domain.model.DualShadeEducationModel
import com.android.systemui.scene.shared.model.DualShadeEducationElement.Notifications
import com.android.systemui.scene.shared.model.DualShadeEducationElement.QuickSettings
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class DualShadeEducationalTooltipsViewModel
@AssistedInject
constructor(
    private val interactor: DualShadeEducationInteractor,
    @Assisted private val ignoreTestHarness: Boolean,
    private val activityStarter: ActivityStarter,
) : ExclusiveActivatable() {

    /**
     * Avoid showing the dual shade educational tooltips in test harness mode and not explicitly
     * allowed, as the tooltip may interfere with test automation.
     */
    private val disableEducationTooltips =
        !ignoreTestHarness && ActivityManager.isRunningInUserTestHarness()

    /** Whether the educational tooltips are important for accessibility. */
    val isImportantForAccessibility: Boolean
        get() = visibleTooltip != null && interactor.isImportantForAccessibility

    /**
     * The tooltip to show, or `null` if none should be shown.
     *
     * Please call [DualShadeEducationalTooltipViewModel.onShown] and
     * [DualShadeEducationalTooltipViewModel.onDismissed] when the tooltip is shown or hidden,
     * respectively.
     */
    val visibleTooltip: DualShadeEducationalTooltipViewModel?
        get() {
            if (disableEducationTooltips) {
                return null
            }

            return when (interactor.education) {
                DualShadeEducationModel.ForNotificationsShade -> {
                    val anchorBounds = interactor.elementBounds[Notifications] ?: return null
                    DualShadeEducationalTooltipViewModel(
                        message = R.string.dual_shade_educational_tooltip_notifs,
                        illustration = R.raw.dual_shade_edu_open_notifications,
                        anchorBounds = anchorBounds,
                        onShown = interactor::recordNotificationsShadeTooltipImpression,
                        onDismissed = interactor::dismissNotificationsShadeTooltip,
                        onActionButtonClick = ::openShadeSettings,
                    )
                }

                DualShadeEducationModel.ForQuickSettingsShade -> {
                    val anchorBounds = interactor.elementBounds[QuickSettings] ?: return null
                    DualShadeEducationalTooltipViewModel(
                        message = R.string.dual_shade_educational_tooltip_qs,
                        illustration = R.raw.dual_shade_edu_open_quick_settings,
                        anchorBounds = anchorBounds,
                        onShown = interactor::recordQuickSettingsShadeTooltipImpression,
                        onDismissed = interactor::dismissQuickSettingsShadeTooltip,
                        onActionButtonClick = ::openShadeSettings,
                    )
                }

                else -> null
            }
        }

    private fun openShadeSettings() {
        activityStarter.startActivity(
            Intent("com.android.settings.SHADE_SETTINGS"),
            /* dismissShade= */ true,
        )
    }

    @AssistedFactory
    interface Factory {
        fun create(ignoreTestHarness: Boolean = false): DualShadeEducationalTooltipsViewModel
    }
}
