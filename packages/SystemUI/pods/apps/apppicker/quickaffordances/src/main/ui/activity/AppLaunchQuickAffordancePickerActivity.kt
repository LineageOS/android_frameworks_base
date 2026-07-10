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

package com.android.systemui.apps.apppicker.quickaffordances.ui.activity

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.android.compose.theme.PlatformTheme
import com.android.systemui.apps.apppicker.ui.compose.AppPickerScreen
import com.android.systemui.apps.apppicker.ui.viewmodel.AppPickerViewModel
import com.android.systemui.apps.apppicker.ui.viewmodel.AppShortcutListViewModel
import com.android.systemui.keyguard.domain.interactor.AppLaunchQuickAffordanceInteractor
import com.android.systemui.shared.Flags
import javax.inject.Inject

/** App shortcut picker for a lockscreen quick affordance. */
class AppLaunchQuickAffordancePickerActivity
@Inject
constructor(
    private val appLaunchQuickAffordanceInteractor: AppLaunchQuickAffordanceInteractor,
    private val appPickerViewModelFactory: AppPickerViewModel.Factory,
    private val appShortcutListViewModelFactory: AppShortcutListViewModel.Factory,
) : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Flags.appLaunchQuickAffordances()) {
            Log.w(TAG, "Activity isn't enabled by flag")
            finish()
            return
        }
        val key = intent.getStringExtra(EXTRA_KEY)

        setContent {
            PlatformTheme {
                AppPickerScreen(
                    modifier = Modifier.fillMaxSize(),
                    onAppOrShortcutSelected = { packageName, className, shortcutId ->
                        val stagedKey =
                            appLaunchQuickAffordanceInteractor.stageShortcutChange(
                                packageName = packageName,
                                className = className,
                                shortcutId = shortcutId,
                                targetKey = key,
                            )
                        Log.d(
                            TAG,
                            "stageShortcut packageName=$packageName," +
                                " className=$className, shortcutId=$shortcutId, key=$stagedKey",
                        )
                        setResult(
                            RESULT_OK,
                            Intent().apply { putExtra(EXTRA_STAGED_KEY, stagedKey) },
                        )
                        finish()
                    },
                    onCloseActivity = {
                        setResult(RESULT_CANCELED)
                        finish()
                    },
                    appPickerViewModelFactory = appPickerViewModelFactory,
                    appShortcutListViewModelFactory = appShortcutListViewModelFactory,
                )
            }
        }
    }

    companion object {
        private const val TAG = "AppLaunchPickerActivity"

        // Optional AppLaunchQuickAffordanceConfig key indicating changes should be staged for an
        // already configured app launch quick affordance. For example, this is useful when updating
        // an app launch quick from one app shortcut to another. This should be unset when adding
        // a new app launch quick affordance option.
        private const val EXTRA_KEY = "extra_key"

        // key for a newly staged app launch shortcut
        private const val EXTRA_STAGED_KEY = "extra_staged_key"
    }
}
