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

package com.android.systemui.apps.apppicker

import com.android.systemui.apps.apppicker.domain.AppPickerInteractor
import com.android.systemui.apps.apppicker.shared.model.ComponentName
import com.android.systemui.apps.apppicker.ui.viewmodel.AppPickerViewModel
import com.android.systemui.apps.apppicker.ui.viewmodel.AppShortcutListViewModel
import com.android.systemui.apps.data.domain.AppDataInteractor
import com.android.systemui.apps.data.repository.FakeAppShortcutsRepository
import com.android.systemui.apps.data.repository.fakeUserVisibleAppsRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testScope

val Kosmos.fakeAppShortcutsRepository by Kosmos.Fixture { FakeAppShortcutsRepository() }

val Kosmos.appDataInteractor by
    Kosmos.Fixture {
        AppDataInteractor(
            userVisibleAppsRepository = fakeUserVisibleAppsRepository,
            appShortcutsRepository = fakeAppShortcutsRepository,
        )
    }

val Kosmos.appPickerInteractor by
    Kosmos.Fixture {
        AppPickerInteractor(
            appDataInteractor = appDataInteractor,
            scope = testScope.backgroundScope,
        )
    }

val Kosmos.appPickerViewModel by
    Kosmos.Fixture { AppPickerViewModel(interactor = appPickerInteractor) }

val Kosmos.appShortcutListViewModelFactory by
    Kosmos.Fixture {
        object : AppShortcutListViewModel.Factory {
            override fun create(componentName: ComponentName): AppShortcutListViewModel {
                return AppShortcutListViewModel(
                    interactor = appPickerInteractor,
                    componentName = componentName,
                )
            }
        }
    }
