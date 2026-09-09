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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.UserHandle
import com.android.systemui.CoreStartable
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.domain.interactor.AppLaunchQuickAffordanceInteractor
import com.android.systemui.shared.Flags
import com.android.systemui.shared.customization.data.content.CustomizationProviderContract
import dagger.Lazy
import javax.inject.Inject

/** Starts listening for broadcast events related to App Launch Quick Affordances. */
@SysUISingleton
class AppLaunchQuickAffordanceCoreStartable
@Inject
constructor(
    private val broadcastDispatcher: BroadcastDispatcher,
    // TODO(b/512530757) Lazy can be removed after flag launch
    private val appLaunchQuickAffordanceInteractor: Lazy<AppLaunchQuickAffordanceInteractor>,
) : CoreStartable {

    override fun start() {
        if (!Flags.appLaunchQuickAffordances()) return
        val filter =
            IntentFilter(AppLaunchQuickAffordanceConfig.ACTION_DELETE_APP_LAUNCH_QUICK_AFFORDANCE)
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (
                        intent.action ==
                            AppLaunchQuickAffordanceConfig.ACTION_DELETE_APP_LAUNCH_QUICK_AFFORDANCE
                    ) {
                        val key =
                            intent.getStringExtra(
                                AppLaunchQuickAffordanceConfig.DELETE_PENDING_INTENT_EXTRA_KEY
                            )
                        if (!key.isNullOrEmpty()) {
                            appLaunchQuickAffordanceInteractor.get().stageShortcutDeletion(key)
                        }
                    }
                }
            }
        broadcastDispatcher.registerReceiver(
            receiver,
            filter,
            user = UserHandle.ALL,
            permission = CustomizationProviderContract.PERMISSION,
        )
    }
}
