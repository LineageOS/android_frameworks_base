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

package com.android.systemui.statusbar.layout.ui.viewmodel

import android.graphics.Insets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.statusbar.layout.StatusBarContentInsetsChangedListener
import com.android.systemui.statusbar.layout.StatusBarContentInsetsProvider
import javax.inject.Inject

/** A recommended architecture version of [StatusBarContentInsetsProvider]. */
@SystemUIDisplaySubcomponent.PerDisplaySingleton
class StatusBarContentInsetsViewModel
@Inject
constructor(
    @DisplayAware private val statusBarContentInsetsProvider: StatusBarContentInsetsProvider,
    @DisplayAware private val displayId: Int,
) : HydratedActivatable(traceName = "StatusBarContentInsetsViewModel[$displayId]") {
    /** Holds the status bar content insets for the given rotation in absolute bounds. */
    var contentInsets by mutableStateOf(Insets.of(0, 0, 0, 0))
        private set

    private val listener =
        object : StatusBarContentInsetsChangedListener {
            override fun onStatusBarContentInsetsChanged() {

                contentInsets =
                    statusBarContentInsetsProvider.getStatusBarContentInsetsForCurrentRotation()
            }
        }

    override suspend fun onActivated() {
        contentInsets = statusBarContentInsetsProvider.getStatusBarContentInsetsForCurrentRotation()
        statusBarContentInsetsProvider.addCallback(listener)
    }
}
