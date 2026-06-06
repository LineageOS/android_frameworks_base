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

/** Provides access to configuration values, supporting lazy default value evaluation. */
interface ConfigProvider {
    /**
     * Retrieves an integer configuration value.
     *
     * @param key The key for the configuration value.
     * @param defaultValueProvider A lambda to provide the default value if not found.
     * @return The configuration value or the default.
     */
    fun getInt(key: String, defaultValueProvider: () -> Int): Int

    /**
     * Retrieves a float configuration value.
     *
     * @param key The key for the configuration value.
     * @param defaultValueProvider A lambda to provide the default value if not found.
     * @return The configuration value or the default.
     */
    fun getFloat(key: String, defaultValueProvider: () -> Float): Float

    /**
     * Retrieves a boolean configuration value.
     *
     * @param key The key for the configuration value.
     * @param defaultValueProvider A lambda to provide the default value if not found.
     * @return The configuration value or the default.
     */
    fun getBoolean(key: String, defaultValueProvider: () -> Boolean): Boolean

    /**
     * Retrieves a string configuration value.
     *
     * @param key The key for the configuration value.
     * @param options An optional list of allowed string values.
     * @param defaultValueProvider A lambda to provide the default value if not found.
     * @return The configuration value or the default.
     */
    fun getString(
        key: String,
        options: List<String> = emptyList(),
        defaultValueProvider: () -> String,
    ): String
}
