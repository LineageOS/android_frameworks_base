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

package com.android.systemui.qs.tiles.dialog

import android.content.Intent
import android.provider.Settings
import com.android.internal.jank.Cuj
import com.android.systemui.plugins.qs.TileDetailsViewModel
import com.android.systemui.qs.tiles.base.domain.actions.QSTileIntentUserInputHandler
import com.android.systemui.statusbar.connectivity.AccessPointController
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class InternetDetailsViewModel
@AssistedInject
constructor(
    private val accessPointController: AccessPointController,
    private val contentManagerFactory: InternetDetailsContentManager.Factory,
    private val qsTileIntentUserActionHandler: QSTileIntentUserInputHandler,
) : TileDetailsViewModel {
    val internetDetailsContentManager by lazy {
        contentManagerFactory.create(
            canConfigMobileData = accessPointController.canConfigMobileData(),
            canConfigWifi = accessPointController.canConfigWifi(),
            isInDialog = false,
        )
    }

    override val title: String
        get() = internetDetailsContentManager.title

    override val subTitle: String
        get() = internetDetailsContentManager.subTitle

    override val requiresAsyncLoading: Boolean = true

    override val openCuj: Int = Cuj.CUJ_SHADE_INTERNET_DETAILS_OPEN

    override fun clickOnSettingsButton() {
        qsTileIntentUserActionHandler.handle(
            /* expandable= */ null,
            Intent(Settings.ACTION_WIFI_SETTINGS),
        )
    }

    @AssistedFactory
    fun interface Factory {
        fun create(): InternetDetailsViewModel
    }
}
