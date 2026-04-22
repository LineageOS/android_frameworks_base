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

package com.android.compose.ui.graphics

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout

/**
 * Measure but do not place this node. This is roughly the equivalent of INVISIBLE: the Composable
 * will be invisible and the pointer input(s) of itself and its children will be disabled.
 */
fun Modifier.doNotPlace(): Modifier {
    return layout { measurable, constraints ->
        measurable.measure(constraints).run { layout(width, height) {} }
    }
}
