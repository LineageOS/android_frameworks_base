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

package com.android.systemui.dreams.domain.interactor

import android.content.res.mainResources
import com.android.internal.logging.uiEventLogger
import com.android.systemui.communal.domain.interactor.communalInteractor
import com.android.systemui.communal.domain.interactor.communalSceneInteractor
import com.android.systemui.communal.domain.interactor.communalSettingsInteractor
import com.android.systemui.doze.util.burnInHelperWrapper
import com.android.systemui.dreams.SystemDialogsCloser
import com.android.systemui.dreams.dreamOverlayStateController
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.gesture.domain.gestureInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import org.mockito.kotlin.mock

val Kosmos.systemDialogsCloser by Fixture { mock<SystemDialogsCloser>() }

val Kosmos.dreamOverlayInteractor by Fixture {
    DreamOverlayInteractor(
        dreamOverlayStateController = dreamOverlayStateController,
        communalSceneInteractor = communalSceneInteractor,
        dreamOcclusionInteractor = dreamOcclusionInteractor,
        keyguardInteractor = keyguardInteractor,
        gestureInteractor = gestureInteractor,
        uiEventLogger = uiEventLogger,
        legacySceneInteractor = sceneInteractor,
        communalInteractor = communalInteractor,
        communalSettingsInteractor = communalSettingsInteractor,
        systemDialogsCloser = systemDialogsCloser,
        powerInteractor = powerInteractor,
        burnInHelperWrapper = burnInHelperWrapper,
        resources = mainResources,
        backgroundScope = applicationCoroutineScope,
        bgDispatcher = testDispatcher,
    )
}
