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

package com.android.systemui.statusbar.core

import android.content.applicationContext
import android.view.Display
import com.android.app.displaylib.fakes.FakePerDisplayRepository
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.display.data.repository.displayPhoneSubcomponentPerDisplayRepository
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.display.data.repository.displayScopeRepository
import com.android.systemui.dump.dumpManager
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.mockDemoModeController
import com.android.systemui.plugins.mockPluginDependencyProvider
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.shade.domain.interactor.shadeDisplaysInteractor
import com.android.systemui.shade.mockShadeSurface
import com.android.systemui.statusbar.data.repository.fakeStatusBarModePerDisplayRepository
import com.android.systemui.statusbar.data.repository.lightBarControllerStore
import com.android.systemui.statusbar.data.repository.privacyDotWindowControllerStore
import com.android.systemui.statusbar.domain.interactor.StatusBarIconRefreshInteractor
import com.android.systemui.statusbar.domain.interactor.StatusBarIconRefreshInteractorImpl
import com.android.systemui.statusbar.mockNotificationRemoteInputManager
import com.android.systemui.statusbar.multiDisplayStatusBarLogger
import com.android.systemui.statusbar.phone.fakeAutoHideControllerStore
import com.android.systemui.statusbar.phone.mockAutoHideController
import com.android.systemui.statusbar.phone.ui.statusBarIconController
import com.android.systemui.statusbar.policy.statusBarConfigurationController
import com.android.systemui.statusbar.window.data.repository.fakeStatusBarWindowStatePerDisplayRepository
import com.android.systemui.statusbar.window.fakeStatusBarWindowController
import com.android.systemui.statusbar.window.statusBarWindowControllerStore
import com.android.wm.shell.bubbles.bubblesOptional

val Kosmos.multiDisplayStatusBarOrchestratorStore by
    Kosmos.Fixture {
        MultiDisplayStatusBarOrchestratorStore(
            applicationCoroutineScope,
            displayRepository,
            statusBarOrchestratorFactory,
            statusBarWindowControllerStore,
            statusBarInitializerStore,
            fakeAutoHideControllerStore,
            displayScopeRepository,
            statusBarIconRefreshPerDisplayRepository,
            displayPhoneSubcomponentPerDisplayRepository,
        )
    }

val Kosmos.statusBarIconRefreshInteractor by
    Kosmos.Fixture {
        StatusBarIconRefreshInteractorImpl(
            applicationContext.displayId,
            statusBarConfigurationController,
            statusBarIconController,
        )
    }

val Kosmos.statusBarIconRefreshPerDisplayRepository by
    Kosmos.Fixture {
        FakePerDisplayRepository<StatusBarIconRefreshInteractor>().apply {
            add(Display.DEFAULT_DISPLAY, statusBarIconRefreshInteractor)
        }
    }

var Kosmos.statusBarOrchestratorDisplayId by Kosmos.Fixture { applicationContext.displayId }

val Kosmos.statusBarOrchestrator by
    Kosmos.Fixture {
        StatusBarOrchestrator(
            statusBarOrchestratorDisplayId,
            applicationCoroutineScope,
            fakeStatusBarWindowStatePerDisplayRepository,
            fakeStatusBarModePerDisplayRepository,
            fakeStatusBarInitializer,
            fakeStatusBarWindowController,
            statusBarIconRefreshInteractor,
            applicationCoroutineScope.coroutineContext,
            mockAutoHideController,
            mockDemoModeController,
            mockPluginDependencyProvider,
            mockNotificationRemoteInputManager,
            shadeDisplaysInteractor,
            mockShadeSurface,
            bubblesOptional,
            dumpManager,
            desktopInteractor,
            powerInteractor,
            keyguardInteractor,
        )
    }

val Kosmos.fakeStatusBarOrchestratorFactory by Kosmos.Fixture { FakeStatusBarOrchestratorFactory() }

var Kosmos.statusBarOrchestratorFactory: StatusBarOrchestrator.Factory by
    Kosmos.Fixture { fakeStatusBarOrchestratorFactory }

val Kosmos.multiDisplayStatusBarStarter by
    Kosmos.Fixture {
        MultiDisplayStatusBarStarter(
            applicationCoroutineScope,
            multiDisplayStatusBarOrchestratorStore,
            displayRepository,
            statusBarInitializerStore,
            privacyDotWindowControllerStore,
            lightBarControllerStore,
            multiDisplayStatusBarLogger,
        )
    }
