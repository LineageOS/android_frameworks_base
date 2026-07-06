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

package com.android.systemui.desktop

import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.Flags
import com.android.systemui.statusbar.notification.DesktopHeadsUpAppearanceController
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * A [CoreStartable] responsible for activating and deactivating
 * [DesktopHeadsUpAppearanceController].
 *
 * This is part of a tactical fix to address the missing [HeadsUpAppearanceController] on desktop
 * devices.
 *
 * TODO(b/529505973): Refactor [HeadsUpAppearanceController] to support reuse on desktop form
 *   factors and remove this class.
 */
@SysUISingleton
class DesktopHeadsUpAppearanceControllerStartable
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    private val desktopInteractor: DesktopInteractor,
    private val desktopHeadsUpAppearanceControllerProvider:
        Provider<DesktopHeadsUpAppearanceController>,
) : CoreStartable {

    init {
        check(Flags.enableDesktopHeadsUpAppearanceController())
    }

    override fun start() {
        applicationScope.launch {
            desktopInteractor.useDesktopStatusBar.collectLatest { enabled ->
                if (enabled) {
                    val controller = desktopHeadsUpAppearanceControllerProvider.get()
                    controller.activate()
                }
            }
        }
    }
}
