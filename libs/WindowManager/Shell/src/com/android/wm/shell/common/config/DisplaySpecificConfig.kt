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

package com.android.wm.shell.common.config

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.SparseArray
import android.view.Display
import java.util.concurrent.ConcurrentHashMap

/**
 * Abstract class for managing display-specific configuration values, typically loaded from
 * resources. It caches attributes per display ID and property key.
 *
 * @property context The application or shell context.
 * @property displayManager System service for accessing display information.
 */
abstract class DisplaySpecificConfig(
    private val context: Context,
    private val displayManager: DisplayManager,
) {
    // Cache for display-specific loaded values. Key: displayId, Value: Map<String, Any>
    private val displayCaches = SparseArray<ConcurrentHashMap<String, Any>>()

    private fun getDisplayContext(displayId: Int): Context {
        if (displayId == Display.DEFAULT_DISPLAY) return context
        val display = displayManager.getDisplay(displayId)
        return if (display != null) context.createDisplayContext(display) else context
    }

    /**
     * Retrieves a display-specific value, loading and caching it if necessary. The resourceLoader
     * lambda is only called if the value is not in the cache.
     *
     * @param T The type of the value to retrieve.
     * @param displayId The ID of the display for which the value is needed.
     * @param key A unique key for the property within this display's cache.
     * @param resourceLoader A lambda to load the value from resources using the displayContext.
     * @return The cached or newly loaded value.
     */
    protected fun <T : Any> getDisplaySpecificValue(
        displayId: Int,
        key: String,
        resourceLoader: (displayContext: Context) -> T,
    ): T {
        val displayCache =
            displayCaches.get(displayId)
                ?: {
                    val newCache = ConcurrentHashMap<String, Any>()
                    displayCaches.put(displayId, newCache)
                    newCache
                }()

        @Suppress("UNCHECKED_CAST")
        return displayCache.computeIfAbsent(key) { resourceLoader(getDisplayContext(displayId)) }
            as T
    }

    /**
     * Helper function to get a value from the ConfigProvider, falling back to a display-specific,
     * cached resource value.
     *
     * @param T The type of the value.
     * @param displayId The ID of the display.
     * @param key The key for both the ConfigProvider and the local cache.
     * @param resourceLoader Lambda to load the default value from resources for a given display.
     * @param configGetter Reference to the ConfigProvider's get method (e.g.,
     *   configProvider::getInt).
     * @return The override value from ConfigProvider or the display-specific default.
     */
    protected fun <T : Any> getTunableDisplaySpecificValue(
        displayId: Int,
        key: String,
        resourceLoader: (displayContext: Context) -> T,
        configGetter: (key: String, defaultValue: () -> T) -> T,
    ): T {
        return configGetter(key) { getDisplaySpecificValue(displayId, key, resourceLoader) }
    }

    /**
     * Clears all display-specific caches. This should be called if the underlying resources or
     * display configurations change in a way that affects the attributes.
     */
    fun invalidateDisplayCaches() {
        displayCaches.clear()
    }
}
