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
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering

/**
 * Viewmodel for managing the components within the Quick Settings shade. Instances are created for
 * either the single or dual shade using the [Factory].
 */
interface QsShadeComponentsViewModel : Activatable {
    /** The current ordering of components in the shade. */
    val qsShadeComponents: QsShadeComponentOrdering

    /** Updates the ordering of components in the shade. */
    fun setQsShadeComponents(ordering: QsShadeComponentOrdering)

    interface Factory {
        fun create(isDualShade: Boolean): QsShadeComponentsViewModel
    }
}
