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

package com.android.systemui.shade.ui.composable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import com.android.systemui.jank.interactionJankMonitor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.notificationRulesParentViewModelFactory
import com.android.systemui.scene.session.shared.SessionStorage
import com.android.systemui.scene.session.ui.composable.SaveableSession
import com.android.systemui.scene.session.ui.composable.Session
import com.android.systemui.shade.ui.viewmodel.shadeSceneContentViewModelFactory
import com.android.systemui.shade.ui.viewmodel.shadeUserActionsViewModelFactory
import com.android.systemui.statusbar.notification.stack.ui.view.notificationScrollView
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.notificationsPlaceholderViewModelFactory

val Kosmos.fakeShadeSession: SaveableSession by
    Kosmos.Fixture {
        object : SaveableSession, Session by Session(SessionStorage()) {
            @Composable
            override fun <T : Any> rememberSaveableSession(
                vararg inputs: Any?,
                saver: Saver<T, out Any>,
                key: String?,
                init: () -> T,
            ): T = rememberSession(key, inputs = inputs, init = init)
        }
    }

/** Creates a [ShadeScene] instance configured for testing. */
val Kosmos.shadeScene by
    Kosmos.Fixture {
        ShadeScene(
            shadeSession = fakeShadeSession,
            notificationStackScrollView = { notificationScrollView },
            actionsViewModelFactory = shadeUserActionsViewModelFactory,
            contentViewModelFactory = shadeSceneContentViewModelFactory,
            notificationsPlaceholderViewModelFactory = notificationsPlaceholderViewModelFactory,
            notificationRulesParentViewModelFactory = notificationRulesParentViewModelFactory,
            jankMonitor = interactionJankMonitor,
        )
    }
