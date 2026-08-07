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
package com.android.settingslib.graph

/**
 * Represents a parameter, which can either be a static value or a dynamic variable key.
 *
 * @property type The type of the parameter, should be one of [TYPE_UNKNOWN], [TYPE_VALUE], or [TYPE_VARIABLE].
 * @property value The static value of the parameter. Only set if [type] is [TYPE_VALUE].
 * @property variableKey The key referencing a dynamic variable. Only set if [type] is [TYPE_VARIABLE].
 */
data class Parameter(
    val type: Int,
    val value: BasicValue? = null,
    val variableKey: String? = null
)  {
    companion object {
        /** Unknown parameter type. */
        const val TYPE_UNKNOWN = 0
        /** Parameter holds a concrete value. */
        const val TYPE_VALUE = 1
        /** Parameter references a variable. */
        const val TYPE_VARIABLE = 2

        /**
         * Creates a parameter holding a static value.
         *
         * @param value The concrete [BasicValue].
         * @return A [Parameter] instance.
         */
        fun ofValue(value: BasicValue) = Parameter(TYPE_VALUE, value = value)

        /**
         * Creates a parameter referencing a dynamic variable.
         *
         * @param key The variable key.
         * @return A [Parameter] instance.
         */
        fun ofVariable(key: String) = Parameter(TYPE_VARIABLE, variableKey = key)
    }
}
