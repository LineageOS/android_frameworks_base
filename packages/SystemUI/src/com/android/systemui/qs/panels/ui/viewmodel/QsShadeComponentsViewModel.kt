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

import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.qs.panels.domain.interactor.QsShadeComponentsInteractor
import com.android.systemui.qs.panels.ui.model.QsShadeComponentOrdering
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class QsShadeComponentsViewModel
@AssistedInject
constructor(
    private val interactor: QsShadeComponentsInteractor,
    @Assisted private val isDualShade: Boolean,
) : HydratedActivatable() {
    val qsShadeComponents: QsShadeComponentOrdering
        get() =
            if (isDualShade) {
                interactor.qsDualShadeComponents
            } else {
                interactor.qsSingleShadeComponents
            }

    fun setQsShadeComponents(ordering: QsShadeComponentOrdering) {
        if (isDualShade) {
            interactor.setQsDualShadeComponents(ordering)
        } else {
            interactor.setQsSingleShadeComponents(ordering)
        }
    }

    override suspend fun onActivated() {
        interactor.activate()
    }

    @AssistedFactory
    interface Factory {
        fun create(isDualShade: Boolean): QsShadeComponentsViewModel
    }
}
