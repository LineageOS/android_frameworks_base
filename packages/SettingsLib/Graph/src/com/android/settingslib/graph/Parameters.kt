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

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
sealed interface Parameters : Parcelable {
  fun get(key: String, context: ParameterContextProvider) = getOrNull(key, context) ?: throw IllegalArgumentException("Parameter $key not found")
  fun getOrNull(key: String, context: ParameterContextProvider): String?
}

interface ParameterContextProvider {
  fun get(key: String): String = getOrNull(key) ?: throw IllegalArgumentException("Parameter $key not found")
  fun getOrNull(key: String): String?
}

@Parcelize
data class StaticParameters(private val parameters: Map<String, String>) : Parameters {
  fun getOrNull(key: String): String? = parameters[key]

  override fun getOrNull(key: String, context: ParameterContextProvider) = getOrNull(key)
}

@Parcelize
data class DynamicParameters(private val parameters: Map<String, DynamicParameter>) : Parameters {
  override fun getOrNull(key: String, context: ParameterContextProvider) = parameters[key]?.get(context)
}

@Parcelize
sealed interface DynamicParameter : Parcelable {
  fun get(context: ParameterContextProvider) = getOrNull(context) ?: throw IllegalArgumentException("Dynamic parameter not found")
  fun getOrNull(context: ParameterContextProvider): String? = get(context)

  @Parcelize
  class Value(private val value: String) : DynamicParameter {
    override fun getOrNull(context: ParameterContextProvider) = value
  }

  @Parcelize
  class Variable(private val key: String) : DynamicParameter {
    override fun getOrNull(context: ParameterContextProvider) = context.getOrNull(key)
  }
}

@Parcelize
data class DefaultParameters(
    val screenKey: String,
    val staticParameters: Map<String, String>
) : Parameters {
    override fun getOrNull(key: String, context: ParameterContextProvider): String? = staticParameters[key]
}

fun Parameters(screenKey: String): DefaultParameters = DefaultParameters(screenKey, emptyMap())

fun Parameters(screenKey: String, staticParameters: Map<String, String>): DefaultParameters =
    DefaultParameters(screenKey, staticParameters)