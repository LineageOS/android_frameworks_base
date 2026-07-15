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

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.data.quickaffordance.BuiltInKeyguardQuickAffordanceKeys.APP_LAUNCH_PREFIX
import com.android.systemui.keyguard.domain.interactor.AppLaunchQuickAffordanceInteractor
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Represents a single app launch quick affordance. This must not be a singleton as many of these
 * are created
 */
class AppLaunchQuickAffordanceConfig
@AssistedInject
constructor(
    @Assisted private val index: Int,
    @Application private val context: Context,
    private val appLaunchQuickAffordanceInteractor: AppLaunchQuickAffordanceInteractor,
    private val activityStarter: ActivityStarter,
) : KeyguardQuickAffordanceConfig {

    @AssistedFactory
    interface Factory {
        fun create(index: Int): AppLaunchQuickAffordanceConfig
    }

    override val key: String = "$APP_LAUNCH_PREFIX$index"

    override val pickerIconResourceId: Int
        get() {
            val info =
                appLaunchQuickAffordanceInteractor.getAppLaunchShortcutInfo(key)
                    ?: return R.drawable.ic_add
            return appLaunchQuickAffordanceInteractor.getShortcutIconResourceId(info)
        }

    override fun pickerIconPackageName(): String? {
        val info = appLaunchQuickAffordanceInteractor.getAppLaunchShortcutInfo(key) ?: return null
        return info.packageName
    }

    override fun pickerName(): String {
        val info = appLaunchQuickAffordanceInteractor.getAppLaunchShortcutInfo(key)
        return if (info != null) {
            appLaunchQuickAffordanceInteractor.getShortcutLabel(info)
        } else {
            context.getString(R.string.app_launch_quick_affordance_default_name, index)
        }
    }

    override val lockScreenState: Flow<KeyguardQuickAffordanceConfig.LockScreenState> =
        appLaunchQuickAffordanceInteractor.activeShortcuts.map { activeShortcuts ->
            if (activeShortcuts.isEmpty()) {
                return@map KeyguardQuickAffordanceConfig.LockScreenState.Hidden
            }
            val info = activeShortcuts[key]
            if (info == null) {
                KeyguardQuickAffordanceConfig.LockScreenState.Hidden
            } else {
                val iconDrawable = appLaunchQuickAffordanceInteractor.getShortcutIcon(info)
                if (iconDrawable != null) {
                    KeyguardQuickAffordanceConfig.LockScreenState.Visible(
                        icon =
                            Icon.Loaded(
                                drawable = iconDrawable,
                                contentDescription = ContentDescription.Loaded(pickerName()),
                            )
                    )
                } else {
                    KeyguardQuickAffordanceConfig.LockScreenState.Hidden
                }
            }
        }

    override suspend fun getPickerScreenState(): KeyguardQuickAffordanceConfig.PickerScreenState {
        val info = appLaunchQuickAffordanceInteractor.getAppLaunchShortcutInfo(key)
        return if (info != null) {
            val label = appLaunchQuickAffordanceInteractor.queryShortcutLabel(key)
            val deletePendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    key.hashCode(),
                    Intent(ACTION_DELETE_APP_LAUNCH_QUICK_AFFORDANCE).apply {
                        setPackage(context.packageName)
                        putExtra(DELETE_PENDING_INTENT_EXTRA_KEY, key)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            KeyguardQuickAffordanceConfig.PickerScreenState.Default(
                deleteTitle = context.getString(R.string.app_launch_quick_affordance_delete_title),
                deleteDescription =
                    if (!label.isNullOrEmpty()) {
                        context.getString(
                            R.string.app_launch_quick_affordance_delete_description_with_label,
                            label,
                        )
                    } else {
                        context.getString(R.string.app_launch_quick_affordance_delete_description)
                    },
                deleteConfirmationActionIntent = deletePendingIntent,
            )
        } else {
            KeyguardQuickAffordanceConfig.PickerScreenState.UnavailableOnDevice
        }
    }

    override fun onTriggered(
        expandable: Expandable?
    ): KeyguardQuickAffordanceConfig.OnTriggeredResult {
        val info =
            appLaunchQuickAffordanceInteractor.activeShortcuts.value[key]
                ?: return KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(false)

        // Try to launch quick affordance in the following order of precedence
        // 1. App Shortcut
        // 2. ClassName
        // 3. PackageName

        if (info.appShortcutId != null) {
            // We cannot get an Intent for launching an app shortcut directly
            activityStarter.executeRunnableDismissingKeyguard(
                { appLaunchQuickAffordanceInteractor.launchAppShortcut(info) },
                /* cancelAction= */ null,
                /* dismissShade= */ true,
                /* afterKeyguardGone= */ false,
                /* deferred= */ false,
            )

            return KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true)
        }

        val intent =
            if (info.className != null) {
                appLaunchQuickAffordanceInteractor.getIntentForClassName(info)
            } else {
                appLaunchQuickAffordanceInteractor.getIntentForPackageName(info)
            }

        return if (intent == null) {
            KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true)
        } else {
            KeyguardQuickAffordanceConfig.OnTriggeredResult.StartActivity(
                intent,
                appLaunchQuickAffordanceInteractor.hasFlagShowWhenLocked(info),
            )
        }
    }

    companion object {
        const val ACTION_DELETE_APP_LAUNCH_QUICK_AFFORDANCE =
            "com.android.systemui.action.DELETE_APP_LAUNCH_QUICK_AFFORDANCE"
        // Used to pass on which key to delete upon execution of the deletePendingIntent
        const val DELETE_PENDING_INTENT_EXTRA_KEY = "extra_key"
    }
}
