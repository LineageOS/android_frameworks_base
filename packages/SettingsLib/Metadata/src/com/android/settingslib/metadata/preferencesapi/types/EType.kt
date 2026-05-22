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

package com.android.settingslib.metadata.preferencesapi.types

import org.json.JSONArray
import org.json.JSONException

sealed interface EType<T : Any> {
    val clazz: Class<T>

    fun toString(value: T): kotlin.String
    fun fromString(value: kotlin.String): T

    /**
     * Converts the value to a type compatible with JSON serialization (String, Number, Boolean,
     * JSONArray, etc.)
     */
    fun toJsonValue(value: T): Any = toString(value)

    data object String : EType<kotlin.String> {
        override val clazz = kotlin.String::class.java

        override fun toString(value: kotlin.String) = value
        override fun fromString(value: kotlin.String) = value
    }

    data object Boolean : EType<kotlin.Boolean> {
        override val clazz = kotlin.Boolean::class.javaObjectType
        override fun toString(value: kotlin.Boolean) = value.toString()
        override fun fromString(value: kotlin.String) = value.toBoolean()
        override fun toJsonValue(value: kotlin.Boolean): Any = value
    }

    data object Int : EType<kotlin.Int> {
        override val clazz = kotlin.Int::class.javaObjectType
        override fun toString(value: kotlin.Int) = value.toString()
        override fun fromString(value: kotlin.String) = value.toInt()
        override fun toJsonValue(value: kotlin.Int): Any = value
    }

    data class List<T : Any>(val elementType: EType<T>) : EType<kotlin.collections.List<T>> {
        @Suppress("UNCHECKED_CAST")
        override val clazz =
            kotlin.collections.List::class.java as Class<kotlin.collections.List<T>>

        override fun toString(value: kotlin.collections.List<T>): kotlin.String =
            toJsonValue(value).toString()

        override fun fromString(value: kotlin.String): kotlin.collections.List<T> = try {
            val jsonArray = JSONArray(value)
            (0 until jsonArray.length()).map { i ->
                val stringValue = jsonArray.getString(i)
                elementType.fromString(stringValue)
            }
        } catch (e: JSONException) {
            throw IllegalArgumentException("Failed to parse JSON array: $value", e)
        } catch (e: Exception) {
            throw IllegalArgumentException("Failed to convert element in JSON array: $value", e)
        }

        override fun toJsonValue(value: kotlin.collections.List<T>): Any {
            val jsonArray = JSONArray()
            for (item in value) {
                jsonArray.put(elementType.toJsonValue(item))
            }
            return jsonArray
        }
    }
}
