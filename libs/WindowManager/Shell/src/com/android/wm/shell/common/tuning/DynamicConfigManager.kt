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

package com.android.wm.shell.common.tuning

import com.android.wm.shell.dagger.WMSingleton
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Provides configuration values with caching, suitable for production builds.
 *
 * Values are lazily initialized using the provided default value providers and cached for
 * subsequent lookups. This is the core implementation.
 */
@WMSingleton
open class DynamicConfigManager @Inject constructor() : ConfigProvider {

    private val cache = ConcurrentHashMap<String, Any>()

    override fun getInt(key: String, defaultValueProvider: () -> Int): Int {
        return cache.computeIfAbsent(key) { defaultValueProvider() } as Int
    }

    override fun getFloat(key: String, defaultValueProvider: () -> Float): Float {
        return cache.computeIfAbsent(key) { defaultValueProvider() } as Float
    }

    override fun getBoolean(key: String, defaultValueProvider: () -> Boolean): Boolean {
        return cache.computeIfAbsent(key) { defaultValueProvider() } as Boolean
    }

    override fun getString(
        key: String,
        options: List<String>,
        defaultValueProvider: () -> String,
    ): String {
        return cache.computeIfAbsent(key) { defaultValueProvider() } as String
    }

    /**
     * Invalidates the cached value for the given key. The next time the key is accessed, the
     * defaultValueProvider will be invoked again.
     *
     * @param key The key to invalidate.
     */
    open fun invalidateCache(key: String) {
        cache.remove(key)
    }

    /** Clears the entire configuration cache. */
    open fun invalidateAll() {
        cache.clear()
    }
}
