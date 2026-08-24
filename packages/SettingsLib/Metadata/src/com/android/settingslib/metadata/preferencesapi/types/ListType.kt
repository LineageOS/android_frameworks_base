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

import android.content.Context
import android.util.Log
import com.android.settingslib.metadata.R

/**
 * A type representing a list of elements.
 */
class ListType<ElementType : Any, ExternalType : Any>(
    val elementType: ApiType<ElementType, ExternalType>
) : ApiType<List<ElementType>, List<ExternalType>> {

    override val externalType: EType<List<ExternalType>> = EType.List(elementType.externalType)

    override fun getDescription(context: Context): String {
        val elemDesc = try {
            elementType.getDescription(context)
        } catch (e: Throwable) {
            elementType.getKey()
        }
        return try {
            context.getString(R.string.list_type_description, elemDesc)
        } catch (e: Throwable) {
            Log.e("ListType", "missing description for List of $elemDesc")
            "List of: $elemDesc"
        }
    }

    override fun getKey(): String = "List(${elementType.getKey()})"

    override fun convertInternalToExternal(
        internalValue: List<ElementType>
    ): List<ExternalType> = internalValue.map { elementType.convertInternalToExternal(it) }

    override fun convertExternalToInternal(
        externalValue: List<ExternalType>
    ): List<ElementType> = externalValue.map { elementType.convertExternalToInternal(it) }

    companion object {
        val withString = ListType(AnyString)
        val withInt = ListType(AnyInt)
        val withBoolean = ListType(AnyBoolean)
    }
}
