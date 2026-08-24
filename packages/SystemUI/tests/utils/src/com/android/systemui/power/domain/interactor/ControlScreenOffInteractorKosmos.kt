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

package com.android.systemui.power.domain.interactor

import android.content.applicationContext
import com.android.systemui.display.domain.interactor.displayStateInteractor
import com.android.systemui.keyguard.domain.interactor.dozeInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testScope
import com.android.systemui.power.data.repository.powerRepository
import com.android.systemui.scene.domain.interactor.sceneInteractor

val Kosmos.controlScreenOffInteractor: ControlScreenOffInteractor by Kosmos.Fixture {
    ControlScreenOffInteractor(
            backgroundScope = testScope.backgroundScope,
            repository = powerRepository,
            dozeInteractor = dozeInteractor,
            context = applicationContext,
            sceneInteractor = sceneInteractor,
            displayStateInteractor = displayStateInteractor,
            powerInteractor = powerInteractor,
        )
        .apply { start() }
}
