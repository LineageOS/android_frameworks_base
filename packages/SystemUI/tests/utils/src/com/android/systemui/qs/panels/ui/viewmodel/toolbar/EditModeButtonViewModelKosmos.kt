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

package com.android.systemui.qs.panels.ui.viewmodel.toolbar

import com.android.systemui.classifier.domain.interactor.falsingInteractor
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.plugins.activityStarter
import com.android.systemui.qs.panels.domain.interactor.qsPreferencesInteractor
import com.android.systemui.qs.panels.ui.viewmodel.editModeViewModel
import com.android.systemui.scene.domain.interactor.dualShadeEducationInteractor
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.user.domain.interactor.selectedUserInteractor

val Kosmos.editModeButtonViewModelFactory by
    Kosmos.Fixture {
        object : EditModeButtonViewModel.Factory {
            override fun create(ignoreTestHarness: Boolean): EditModeButtonViewModel {
                return EditModeButtonViewModel(
                    editModeViewModel,
                    falsingInteractor,
                    activityStarter,
                    qsPreferencesInteractor,
                    selectedUserInteractor,
                    dualShadeEducationInteractor,
                    shadeModeInteractor,
                    desktopInteractor,
                    ignoreTestHarness,
                )
            }
        }
    }
