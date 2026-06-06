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

package com.android.systemui.qs.panels.shared.model

import kotlin.jvm.JvmInline

/**
 * Represents a valid ordering of all [QsShadeComponent]s. Enforces that all components are present
 * exactly once.
 */
@JvmInline
value class QsShadeComponentOrdering(val elements: List<QsShadeComponent>) {
    constructor(vararg elements: QsShadeComponent) : this(elements.toList())

    init {
        require(
            elements.size == QsShadeComponent.entries.size &&
                elements.toSet() == QsShadeComponent.entries.toSet()
        ) {
            "Components should contain all values of QsShadeComponent. Current components: $elements"
        }
    }
}
