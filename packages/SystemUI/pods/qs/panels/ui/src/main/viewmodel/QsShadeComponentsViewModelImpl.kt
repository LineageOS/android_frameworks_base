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

package com.android.systemui.qs.panels.ui.viewmodel

import com.android.systemui.lifecycle.Activatable
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.qs.panels.domain.interactor.QsShadeComponentsInteractor
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class QsShadeComponentsViewModelImpl
@AssistedInject
constructor(
    private val interactor: QsShadeComponentsInteractor,
    @Assisted private val isDualShade: Boolean,
) : HydratedActivatable(), QsShadeComponentsViewModel {

    override val qsShadeComponents: QsShadeComponentOrdering by
        if (isDualShade) {
                interactor.qsDualShadeComponents
            } else {
                interactor.qsSingleShadeComponents
            }
            .hydratedStateOf()

    override fun setQsShadeComponents(ordering: QsShadeComponentOrdering) {
        if (isDualShade) {
            interactor.setQsDualShadeComponents(ordering)
        } else {
            interactor.setQsSingleShadeComponents(ordering)
        }
    }

    override suspend fun onActivated() {
        (interactor as? Activatable)?.activate()
    }

    @AssistedFactory
    interface Factory : QsShadeComponentsViewModel.Factory {
        override fun create(isDualShade: Boolean): QsShadeComponentsViewModelImpl
    }
}
