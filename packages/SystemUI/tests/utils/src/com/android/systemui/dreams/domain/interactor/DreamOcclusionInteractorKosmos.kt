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

package com.android.systemui.dreams.domain.interactor

import com.android.systemui.biometrics.domain.interactor.promptCredentialInteractor
import com.android.systemui.bouncer.domain.interactor.alternateBouncerInteractor
import com.android.systemui.broadcast.broadcastSender
import com.android.systemui.dreams.data.repository.dreamRepository
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.log.logcatLogBuffer
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.statusbar.phone.statusBarKeyguardViewManager

val Kosmos.dreamOcclusionInteractor: DreamOcclusionInteractor by
    Kosmos.Fixture {
        DreamOcclusionInteractor(
            promptCredentialInteractor = promptCredentialInteractor,
            alternateBouncerInteractor = alternateBouncerInteractor,
            keyguardViewController = statusBarKeyguardViewManager,
            dreamRepository = dreamRepository,
            sceneInteractor = sceneInteractor,
            broadcastSender = broadcastSender,
            keyguardInteractor = keyguardInteractor,
            applicationScope = applicationCoroutineScope,
            bgDispatcher = testDispatcher,
            logBuffer = logcatLogBuffer(),
        )
    }
