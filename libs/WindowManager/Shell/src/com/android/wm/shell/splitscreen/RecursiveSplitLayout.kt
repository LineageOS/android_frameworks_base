/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.splitscreen

import android.content.res.Configuration
import android.graphics.Rect

/**
 * A stateful manager for a recursive split-screen layout. It holds the current layout tree, handles
 * user interactions (divider drags), and orchestrates calls to its stateless helpers (LayoutPolicy,
 * DividerSnapAlgorithm, LayoutEngine).
 */
class RecursiveSplitLayout(configuration: Configuration) {

    var listener: OnLayoutChangeListener? = null

    private var currentTree: LayoutNode? = null
    private val layoutEngine = LayoutEngine()
    private val rootBounds = Rect()

    init {
        rootBounds.set(configuration.windowConfiguration.bounds)
    }

    fun onConfigurationChanged(configuration: Configuration) {
        rootBounds.set(configuration.windowConfiguration.bounds)
    }

    fun setLayout(tree: LayoutNode) {
        currentTree = tree
    }

    /**
     * Calculates the bounds for all elements in the current layout tree by delegating
     * to the LayoutEngine.
     * @return A CalculatedBounds containing the calculated bounds.
     */
    fun calculateLayout(): CalculatedBounds {
        return calculateLayout(rootBounds)
    }

    /**
     * Calculates the bounds for all elements in the current layout tree by delegating
     * to the LayoutEngine.
     * @return A CalculatedBounds containing the calculated bounds.
     */
    private fun calculateLayout(bounds: Rect): CalculatedBounds {
        val tree = currentTree ?: return CalculatedBounds(emptyMap(), emptyMap())
        return layoutEngine.calculateLayout(tree, bounds)
    }

}
