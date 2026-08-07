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
 * A wrapper map containing parameter definitions associated with their names.
 *
 * @property params A map of parameter names to [Parameter] values.
 */
data class ParametersMap(
    val params: Map<String, Parameter> = emptyMap()
)  {
    companion object {
        /**
         * Creates a [ParametersMap] where all parameters are static string values.
         *
         * @param params A map of parameter keys to string values.
         * @return A [ParametersMap] instance containing static string parameters.
         */
        fun ofStatic(params: Map<String, String>): ParametersMap {
            val map = params.mapValues { Parameter.ofValue(BasicValue.ofString(it.value)) }
            return ParametersMap(map)
        }

        /**
         * Creates a [ParametersMap] wrapping the provided map of [Parameter]s.
         *
         * @param params The map of parameter keys to [Parameter]s.
         * @return A [ParametersMap] instance.
         */
        fun of(params: Map<String, Parameter>) = ParametersMap(params)

        /**
         * Creates an empty [ParametersMap].
         *
         * @return An empty [ParametersMap] instance.
         */
        fun empty() = ParametersMap(emptyMap())
    }
}
