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

package com.android.systemui.media.remedia.domain.interactor

import android.content.applicationContext
import com.android.systemui.accessibility.domain.interactor.accessibilityInteractor
import com.android.systemui.activityIntentHelper
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardTransitionInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.media.controls.domain.pipeline.mediaDataProcessor
import com.android.systemui.media.mediaOutputDialogManager
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.plugins.activityStarter
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.statusbar.notificationLockscreenUserManager
import com.android.systemui.statusbar.policy.keyguardStateController

val Kosmos.mediaInteractor by Kosmos.Fixture {
    MediaInteractorImpl(
        applicationContext = applicationContext,
        applicationScope = applicationCoroutineScope,
        repository = mediaRepository,
        mediaDataProcessor = mediaDataProcessor,
        keyguardStateController = keyguardStateController,
        activityStarter = activityStarter,
        lockscreenUserManager = notificationLockscreenUserManager,
        activityIntentHelper = activityIntentHelper,
        mediaOutputDialogManager = mediaOutputDialogManager,
        deviceEntryInteractor = deviceEntryInteractor,
        keyguardTransitionInteractor = keyguardTransitionInteractor,
        keyguardInteractor = keyguardInteractor,
        shadeInteractor = shadeInteractor,
        sceneInteractor = sceneInteractor,
        accessibilityInteractor = accessibilityInteractor,
    )
}
