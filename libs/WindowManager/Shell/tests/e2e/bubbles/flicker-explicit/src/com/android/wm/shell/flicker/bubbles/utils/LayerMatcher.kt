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

package com.android.wm.shell.flicker.bubbles.utils

import android.tools.traces.component.ILayerMatcher
import android.tools.traces.surfaceflinger.Layer
import java.util.function.Predicate

/** Base class for layer matchers. */
abstract class LayerMatcher : ILayerMatcher {

    abstract override fun layerMatchesAnyOf(layers: Collection<Layer>): Boolean

    abstract override fun toLayerIdentifier(): String

    override fun check(
        layers: Collection<Layer>,
        condition: Predicate<Collection<Layer>>,
    ): Boolean {
        return condition.test(layers.filter { layerMatchesAnyOf(it) })
    }
}
