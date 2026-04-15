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

package com.android.systemui.qs.panels.domain.interactor

import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.qs.flags.QsLayoutMode
import com.android.systemui.qs.panels.data.repository.DefaultQsShadeComponentsRepository
import com.android.systemui.qs.panels.ui.model.QsShadeComponent
import com.android.systemui.qs.panels.ui.model.QsShadeComponentOrdering
import javax.inject.Inject

class QsShadeComponentsInteractor
@Inject
constructor(
    private val defaultQsShadeComponentsRepository: DefaultQsShadeComponentsRepository,
    private val preferencesInteractor: QSPreferencesInteractor,
) : HydratedActivatable() {

    /** [QsShadeComponent]s for single shade. */
    val qsSingleShadeComponents: QsShadeComponentOrdering by
        preferencesInteractor.qsSingleShadeComponents.hydratedStateOf(
            defaultQsShadeComponentsRepository.defaultSingleShadeComponents
        )

    /** [QsShadeComponent]s for dual shade. */
    val qsDualShadeComponents: QsShadeComponentOrdering by
        preferencesInteractor.qsDualShadeComponents.hydratedStateOf(
            defaultQsShadeComponentsRepository.defaultDualShadeComponents
        )

    /** Set [QsShadeComponent]s for single shade. */
    fun setQsSingleShadeComponents(ordering: QsShadeComponentOrdering) {
        if (!QsLayoutMode.isEnabled) return
        preferencesInteractor.setQsSingleShadeComponents(ordering)
    }

    /** Set [QsShadeComponent]s for dual shade. */
    fun setQsDualShadeComponents(ordering: QsShadeComponentOrdering) {
        if (!QsLayoutMode.isEnabled) return
        preferencesInteractor.setQsDualShadeComponents(ordering)
    }

    /** Reset all [QsShadeComponent]s to default. */
    fun resetAllToDefault() {
        if (!QsLayoutMode.isEnabled) return

        preferencesInteractor.setQsDualShadeComponents(
            defaultQsShadeComponentsRepository.defaultDualShadeComponents
        )
        preferencesInteractor.setQsSingleShadeComponents(
            defaultQsShadeComponentsRepository.defaultSingleShadeComponents
        )
    }
}
