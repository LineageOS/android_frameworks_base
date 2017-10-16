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

package com.android.systemui.statusbar.window

import android.content.testableContext
import android.view.fakeWindowManager
import android.view.windowManagerService
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.log.logcatLogBuffer
import com.android.systemui.statusbar.layout.statusBarContentInsetsProvider
import com.android.systemui.statusbar.multiDisplayStatusBarLogger
import com.android.systemui.statusbar.policy.mockStatusBarConfigurationController
import java.util.Optional
import org.mockito.kotlin.mock

val Kosmos.fakeStatusBarWindowController by Kosmos.Fixture { FakeStatusBarWindowController() }

var Kosmos.statusBarWindowControllerImplDisplayId by Kosmos.Fixture { testableContext.displayId }

val Kosmos.statusBarWindowControllerImpl by
    Kosmos.Fixture {
        StatusBarWindowControllerImpl(
            testableContext,
            statusBarWindowViewInflater,
            fakeWindowManager,
            mockStatusBarConfigurationController,
            windowManagerService,
            statusBarContentInsetsProvider,
            Optional.empty(),
            logcatLogBuffer(name = "StatusBarWindowControllerImpl"),
            statusBarWindowControllerImplDisplayId,
            multiDisplayStatusBarLogger,
            mock<StatusBarBrightnessTouchHandler.Factory>(),
        )
    }

var Kosmos.statusBarWindowController: StatusBarWindowController by
    Kosmos.Fixture { fakeStatusBarWindowController }

val Kosmos.fakeStatusBarWindowControllerStore by
    Kosmos.Fixture { FakeStatusBarWindowControllerStore() }

var Kosmos.statusBarWindowControllerStore: StatusBarWindowControllerStore by
    Kosmos.Fixture { fakeStatusBarWindowControllerStore }

val Kosmos.fakeStatusBarWindowControllerFactory by
    Kosmos.Fixture { FakeStatusBarWindowControllerFactory() }

var Kosmos.statusBarWindowControllerFactory: StatusBarWindowController.Factory by
    Kosmos.Fixture { fakeStatusBarWindowControllerFactory }
