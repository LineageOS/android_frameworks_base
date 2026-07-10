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

package com.android.systemui.statusbar.notification.stack

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.media.controls.controller.keyguardMediaController
import com.android.systemui.statusbar.notification.collection.render.alertingHeaderController
import com.android.systemui.statusbar.notification.collection.render.highlightsHeaderController
import com.android.systemui.statusbar.notification.collection.render.incomingHeaderController
import com.android.systemui.statusbar.notification.collection.render.mediaContainerController
import com.android.systemui.statusbar.notification.collection.render.peopleHeaderController
import com.android.systemui.statusbar.notification.collection.render.silentHeaderController
import com.android.systemui.statusbar.policy.configurationController

val Kosmos.notificationSectionsManager by
    Kosmos.Fixture {
        NotificationSectionsManager(
            configurationController = configurationController,
            keyguardMediaController = keyguardMediaController,
            mediaContainerController = mediaContainerController,
            notificationRoundnessManager = notificationRoundnessManager,
            incomingHeaderController = incomingHeaderController,
            peopleHeaderController = peopleHeaderController,
            alertingHeaderController = alertingHeaderController,
            silentHeaderController = silentHeaderController,
            highlightsHeaderController = highlightsHeaderController,
            sectionOverlayProvider = optionalSectionOverlayProvider,
        )
    }
