/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import android.content.applicationContext
import com.android.systemui.brightness.domain.interactor.brightnessMirrorShowingInteractor
import com.android.systemui.common.ui.configurationState
import com.android.systemui.common.ui.domain.interactor.configurationInteractor
import com.android.systemui.dump.dumpManager
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.notifications.ui.notificationPlaceholderStateStorage
import com.android.systemui.scene.domain.interactor.sceneBackInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.statusbar.domain.interactor.remoteInputInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.lockscreenNotificationsInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationStackAppearanceInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationStackVisibilityInteractor
import com.android.systemui.util.compose.state.snapshotFlowBuilder

var Kosmos.notificationStackVisibilityTableLogger: TableLogBuffer by Fixture {
    logcatTableLogBuffer(this, "NotificationStackVisibilityTableLog")
}

val Kosmos.notificationScrollViewModel by Fixture {
    NotificationScrollViewModel(
        dumpManager = dumpManager,
        configuration = configurationState,
        placeholderStateStorage = notificationPlaceholderStateStorage,
        lockscreenNotificationsInteractor = lockscreenNotificationsInteractor,
        stackAppearanceInteractor = notificationStackAppearanceInteractor,
        stackVisibilityInteractor = notificationStackVisibilityInteractor,
        stackVisibilityTableLogger = notificationStackVisibilityTableLogger,
        brightnessMirrorShowingInteractorLazy = { brightnessMirrorShowingInteractor },
        shadeInteractor = shadeInteractor,
        shadeModeInteractor = shadeModeInteractor,
        remoteInputInteractor = remoteInputInteractor,
        headsUpNotificationInteractor = headsUpNotificationInteractor,
        sceneInteractor = sceneInteractor,
        sceneBackInteractor = sceneBackInteractor,
        keyguardInteractor = { keyguardInteractor },
        configurationInteractor = configurationInteractor,
        context = applicationContext,
        snapshotFlowBuilder = snapshotFlowBuilder,
    )
}
