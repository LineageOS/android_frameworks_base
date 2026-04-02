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

package com.android.systemui.keyboard.shortcut

import android.app.role.mockRoleManager
import android.app.role.roleManager
import android.content.Context
import android.content.applicationContext
import android.content.res.mainResources
import android.hardware.input.fakeInputManager
import android.os.fakeExecutorHandler
import android.view.Display
import android.view.windowManager
import com.android.systemui.apps.data.repository.UserVisibleAppsRepository
import com.android.systemui.apps.data.repository.UserVisibleAppsRepositoryImpl
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.keyboard.shortcut.data.repository.AppLaunchDataRepository
import com.android.systemui.keyboard.shortcut.data.repository.AppsShortcutCategoryRepository
import com.android.systemui.keyboard.shortcut.data.repository.CustomInputGesturesRepository
import com.android.systemui.keyboard.shortcut.data.repository.CustomShortcutCategoriesRepository
import com.android.systemui.keyboard.shortcut.data.repository.DefaultShortcutCategoriesRepository
import com.android.systemui.keyboard.shortcut.data.repository.FakeShortcutCategoriesRepository
import com.android.systemui.keyboard.shortcut.data.repository.InputGestureDataAdapter
import com.android.systemui.keyboard.shortcut.data.repository.InputGestureMaps
import com.android.systemui.keyboard.shortcut.data.repository.ShortcutCategoriesRepository
import com.android.systemui.keyboard.shortcut.data.repository.ShortcutCategoriesUtils
import com.android.systemui.keyboard.shortcut.data.repository.ShortcutHelperCustomizationModeRepository
import com.android.systemui.keyboard.shortcut.data.repository.ShortcutHelperInputDeviceRepository
import com.android.systemui.keyboard.shortcut.data.repository.ShortcutHelperStateRepository
import com.android.systemui.keyboard.shortcut.data.repository.ShortcutHelperTestHelper
import com.android.systemui.keyboard.shortcut.data.source.AccessibilityShortcutsSource
import com.android.systemui.keyboard.shortcut.data.source.AppCategoriesShortcutsSource
import com.android.systemui.keyboard.shortcut.data.source.CurrentAppShortcutsSource
import com.android.systemui.keyboard.shortcut.data.source.InputShortcutsSource
import com.android.systemui.keyboard.shortcut.data.source.KeyboardShortcutGroupsSource
import com.android.systemui.keyboard.shortcut.data.source.MultitaskingShortcutsSource
import com.android.systemui.keyboard.shortcut.data.source.SystemShortcutsSource
import com.android.systemui.keyboard.shortcut.domain.interactor.ShortcutCustomizationInteractor
import com.android.systemui.keyboard.shortcut.domain.interactor.ShortcutHelperCategoriesInteractor
import com.android.systemui.keyboard.shortcut.domain.interactor.ShortcutHelperCustomizationModeInteractor
import com.android.systemui.keyboard.shortcut.domain.interactor.ShortcutHelperStateInteractor
import com.android.systemui.keyboard.shortcut.fakes.FakeLauncherApps
import com.android.systemui.keyboard.shortcut.shared.model.ShortcutHelperExclusions
import com.android.systemui.keyboard.shortcut.ui.ShortcutCustomizationDialogStarter
import com.android.systemui.keyboard.shortcut.ui.viewmodel.ShortcutCustomizationViewModel
import com.android.systemui.keyboard.shortcut.ui.viewmodel.ShortcutHelperViewModel
import com.android.systemui.keyguard.data.repository.fakeCommandQueue
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.model.sysUiState
import com.android.systemui.plugins.activityStarter
import com.android.systemui.settings.displayTracker
import com.android.systemui.settings.userTracker
import com.android.systemui.shade.data.repository.fakeFocusedDisplayRepository
import com.android.systemui.statusbar.phone.systemUIDialogFactory
import com.android.wm.shell.shared.desktopmode.FakeDesktopState

var Kosmos.shortcutHelperAppCategoriesShortcutsSource: KeyboardShortcutGroupsSource by
    Kosmos.Fixture { AppCategoriesShortcutsSource(windowManager, testDispatcher) }

var Kosmos.shortcutHelperSystemShortcutsSource: KeyboardShortcutGroupsSource by
    Kosmos.Fixture {
        SystemShortcutsSource(mainResources, fakeInputManager.inputManager, roleManager)
    }

var Kosmos.shortcutHelperMultiTaskingShortcutsSource: KeyboardShortcutGroupsSource by
    Kosmos.Fixture { MultitaskingShortcutsSource(mainResources, applicationContext, desktopState) }

val Kosmos.shortcutHelperStateRepository by
    Kosmos.Fixture {
        ShortcutHelperStateRepository(
            fakeInputManager.inputManager,
            testDispatcher,
            fakeFocusedDisplayRepository,
        )
    }

var Kosmos.shortcutHelperInputShortcutsSource: KeyboardShortcutGroupsSource by
    Kosmos.Fixture {
        InputShortcutsSource(mainResources, windowManager, fakeInputManager.inputManager)
    }

var Kosmos.shortcutHelperCurrentAppShortcutsSource: KeyboardShortcutGroupsSource by
    Kosmos.Fixture { CurrentAppShortcutsSource(windowManager) }

var Kosmos.shortcutHelperAccessibilityShortcutsSource: KeyboardShortcutGroupsSource by
    Kosmos.Fixture { AccessibilityShortcutsSource(mainResources) }

val Kosmos.shortcutHelperExclusions by
    Kosmos.Fixture { ShortcutHelperExclusions(applicationContext) }

val Kosmos.shortcutCategoriesUtils by
    Kosmos.Fixture {
        ShortcutCategoriesUtils(
            applicationContext,
            backgroundCoroutineContext,
            fakeInputManager.inputManager,
            shortcutHelperExclusions,
        )
    }

var Kosmos.defaultShortcutCategoriesRepository: ShortcutCategoriesRepository by
    Kosmos.Fixture {
        DefaultShortcutCategoriesRepository(
            applicationCoroutineScope,
            shortcutHelperSystemShortcutsSource,
            shortcutHelperMultiTaskingShortcutsSource,
            shortcutHelperAppCategoriesShortcutsSource,
            shortcutHelperInputShortcutsSource,
            shortcutHelperCurrentAppShortcutsSource,
            shortcutHelperAccessibilityShortcutsSource,
            shortcutHelperInputDeviceRepository,
            shortcutCategoriesUtils,
        )
    }

val Kosmos.inputGestureMaps by Kosmos.Fixture { InputGestureMaps(applicationContext) }

val Kosmos.inputGestureDataAdapter by
    Kosmos.Fixture { InputGestureDataAdapter(userTracker, inputGestureMaps, applicationContext) }

val Kosmos.customInputGesturesRepository by
    Kosmos.Fixture { CustomInputGesturesRepository(userTracker, testDispatcher) }

val Kosmos.shortcutHelperInputDeviceRepository by
    Kosmos.Fixture {
        ShortcutHelperInputDeviceRepository(
            shortcutHelperStateRepository,
            backgroundScope,
            backgroundCoroutineContext,
            fakeInputManager.inputManager,
        )
    }

val Kosmos.appLaunchDataRepository by
    Kosmos.Fixture {
        AppLaunchDataRepository(
            fakeInputManager.inputManager,
            backgroundScope,
            shortcutCategoriesUtils,
            shortcutHelperInputDeviceRepository,
        )
    }

var Kosmos.customShortcutCategoriesRepository: ShortcutCategoriesRepository by
    Kosmos.Fixture {
        CustomShortcutCategoriesRepository(
            shortcutHelperInputDeviceRepository,
            applicationCoroutineScope,
            shortcutCategoriesUtils,
            inputGestureDataAdapter,
            customInputGesturesRepository,
            fakeInputManager.inputManager,
            appLaunchDataRepository,
        )
    }

val Kosmos.shortcutHelperCoreStartable by
    Kosmos.Fixture {
        ShortcutHelperCoreStartable(
            fakeCommandQueue,
            broadcastDispatcher,
            shortcutHelperStateRepository,
            activityStarter,
            testScope,
            customInputGesturesRepository,
        )
    }

val Kosmos.shortcutHelperTestHelper by
    Kosmos.Fixture {
        ShortcutHelperTestHelper(
            shortcutHelperCoreStartable,
            applicationContext,
            broadcastDispatcher,
            fakeCommandQueue,
            fakeInputManager,
            activityStarter,
            windowManager,
        )
    }

val Kosmos.shortcutHelperStateInteractor by
    Kosmos.Fixture {
        ShortcutHelperStateInteractor(
            displayTracker,
            testScope,
            sysUiState,
            shortcutHelperStateRepository,
        )
    }

var Kosmos.appsShortcutCategoryRepository: ShortcutCategoriesRepository by
    Kosmos.Fixture {
        AppsShortcutCategoryRepository(
            userVisibleAppsRepository,
            applicationContext,
            shortcutHelperStateRepository,
        )
    }

val Kosmos.shortcutHelperCategoriesInteractor by
    Kosmos.Fixture {
        ShortcutHelperCategoriesInteractor(
            context = applicationContext,
            defaultShortcutCategoriesRepository,
            customCategoriesRepository = customShortcutCategoriesRepository,
            appsShortcutCategoryRepositoryLazy = { appsShortcutCategoryRepository },
            customizationModeInteractor = shortcutHelperCustomizationModeInteractor,
        )
    }

val Kosmos.shortcutHelperCustomizationModeRepository by
    Kosmos.Fixture {
        ShortcutHelperCustomizationModeRepository(shortcutHelperStateRepository, backgroundScope)
    }

val Kosmos.shortcutHelperCustomizationModeInteractor by
    Kosmos.Fixture {
        ShortcutHelperCustomizationModeInteractor(shortcutHelperCustomizationModeRepository)
    }

val Kosmos.shortcutHelperViewModel by
    Kosmos.Fixture {
        ShortcutHelperViewModel(
            applicationContext,
            mockRoleManager,
            userTracker,
            applicationCoroutineScope,
            testDispatcher,
            shortcutHelperStateInteractor,
            shortcutHelperCategoriesInteractor,
            shortcutHelperCustomizationModeInteractor,
            displayId = Display.DEFAULT_DISPLAY,
        )
    }

val Kosmos.shortcutCustomizationDialogStarterFactory by
    Kosmos.Fixture {
        object : ShortcutCustomizationDialogStarter.Factory {
            override fun create(displayContext: Context): ShortcutCustomizationDialogStarter {
                return ShortcutCustomizationDialogStarter(
                    shortcutCustomizationViewModelFactory,
                    systemUIDialogFactory,
                    displayContext,
                    mainResources,
                )
            }
        }
    }

val Kosmos.shortcutCustomizationInteractor by
    Kosmos.Fixture {
        ShortcutCustomizationInteractor(
            customShortcutCategoriesRepository as CustomShortcutCategoriesRepository,
            shortcutHelperCustomizationModeRepository,
        )
    }

val Kosmos.shortcutCustomizationViewModelFactory by
    Kosmos.Fixture {
        object : ShortcutCustomizationViewModel.Factory {
            override fun create(): ShortcutCustomizationViewModel {
                return ShortcutCustomizationViewModel(
                    applicationContext,
                    shortcutCustomizationInteractor,
                )
            }
        }
    }

val Kosmos.fakeLauncherApps by Kosmos.Fixture { FakeLauncherApps() }

val Kosmos.desktopState by Kosmos.Fixture { FakeDesktopState() }

val Kosmos.userVisibleAppsRepository: UserVisibleAppsRepository by
    Kosmos.Fixture {
        UserVisibleAppsRepositoryImpl(
            userTracker,
            fakeExecutor,
            fakeExecutorHandler,
            fakeLauncherApps.launcherApps,
        )
    }

val Kosmos.fakeDefaultShortcutCategoriesRepository by
    Kosmos.Fixture { FakeShortcutCategoriesRepository(shortcutHelperStateRepository) }

val Kosmos.fakeCustomShortcutCategoriesRepository by
    Kosmos.Fixture { FakeShortcutCategoriesRepository(shortcutHelperStateRepository) }
