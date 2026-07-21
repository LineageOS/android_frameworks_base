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

import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import kotlinx.coroutines.flow.StateFlow

/**
 * Interactor to get/set the ordering of components within the Quick Settings single and dual
 * shades.
 */
interface QsShadeComponentsInteractor {
    /** Whether QS Layout Mode customization is enabled. */
    val isLayoutModeEnabled: StateFlow<Boolean>

    /** [QsShadeComponent]s for single shade. */
    val qsSingleShadeComponents: StateFlow<QsShadeComponentOrdering>

    /** [QsShadeComponent]s for dual shade. */
    val qsDualShadeComponents: StateFlow<QsShadeComponentOrdering>

    /** Set [QsShadeComponent]s for single shade. */
    fun setQsSingleShadeComponents(ordering: QsShadeComponentOrdering)

    /** Set [QsShadeComponent]s for dual shade. */
    fun setQsDualShadeComponents(ordering: QsShadeComponentOrdering)

    /** Reset all [QsShadeComponent]s to default. */
    fun resetAllToDefault()
}
