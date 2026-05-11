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

package com.android.systemui.bluetooth.ui.viewModel

import com.android.internal.jank.Cuj
import com.android.systemui.plugins.qs.TileDetailsViewModel

class BluetoothDetailsViewModel(
    private val onSettingsClick: () -> Unit,
    val detailsContentViewModel: BluetoothDetailsContentViewModel,
) : TileDetailsViewModel {
    override fun clickOnSettingsButton() {
        onSettingsClick()
    }

    override val title: String
        get() = detailsContentViewModel.title

    override val subTitle: String
        get() = detailsContentViewModel.subTitle

    override val requiresAsyncLoading: Boolean = true

    override val openCuj: Int = Cuj.CUJ_SHADE_BLUETOOTH_DETAILS_OPEN
}
