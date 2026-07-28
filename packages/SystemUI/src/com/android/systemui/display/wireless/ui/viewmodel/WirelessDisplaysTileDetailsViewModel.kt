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

package com.android.systemui.display.wireless.ui.viewmodel

import android.content.Context
import com.android.systemui.plugins.qs.TileDetailsViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class WirelessDisplaysTileDetailsViewModel
@AssistedInject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    val wirelessDisplaysViewModelFactory: WirelessDisplaysViewModel.Factory,
) : TileDetailsViewModel {

    @AssistedFactory
    fun interface Factory {
        fun create(): WirelessDisplaysTileDetailsViewModel
    }

    override fun clickOnSettingsButton() {
        // TODO: b/481983562 - Implement settings navigation.
    }

    override val title: String
        get() = context.getString(R.string.quick_settings_wireless_connected_displays_label)

    override val subTitle: String
        get() = context.getString(R.string.quick_settings_wireless_connected_displays_description)
}
