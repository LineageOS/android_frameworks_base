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

package com.android.systemui.display.wireless.dagger

import com.android.app.displaylib.wireless.data.NoOpWirelessDisplaysRepository
import com.android.app.displaylib.wireless.data.WirelessDisplaysRepository
import com.android.app.displaylib.wireless.domain.WirelessDisplaysInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.qs.tiles.impl.display.wireless.WirelessConnectedDisplaysTileModule
import dagger.Module
import dagger.Provides

@Module(includes = [WirelessConnectedDisplaysTileModule::class])
object WirelessConnectedDisplaysModule {

    @Provides
    @SysUISingleton
    fun noOpAsRepo(): WirelessDisplaysRepository = NoOpWirelessDisplaysRepository()

    @Provides
    @SysUISingleton
    fun interactor(repo: WirelessDisplaysRepository): WirelessDisplaysInteractor =
        WirelessDisplaysInteractor(repo)
}
