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

package com.android.systemui.statusbar.quickactions.domain.interactor

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.model.sysuiStateInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.shade.display.domain.interactor.shadeExpansionTargetDisplayInteractor
import com.android.systemui.shade.domain.interactor.shadeDisplaysInteractor
import com.android.systemui.statusbar.commandQueue
import com.android.systemui.statusbar.quickactions.data.repository.quickActionChipsRepository
import com.android.systemui.util.compose.state.snapshotFlowBuilder

val Kosmos.quickActionsInteractor: QuickActionsInteractor by
    Kosmos.Fixture {
        QuickActionsInteractor(
            repository = quickActionChipsRepository,
            sceneInteractor = sceneInteractor,
            commandQueue = commandQueue,
            applicationScope = testScope.backgroundScope,
            mainDispatcher = testDispatcher,
            snapshotFlowBuilder = snapshotFlowBuilder,
            sysuiStateInteractor = sysuiStateInteractor,
            shadeDisplaysInteractor = { shadeDisplaysInteractor },
            shadeExpansionTargetDisplayInteractor = { shadeExpansionTargetDisplayInteractor },
        )
    }
