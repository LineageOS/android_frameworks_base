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
import androidx.annotation.StringRes
import com.android.settingslib.metadata.R

/** A string value that matches a given regular expression. */
open class RegexString(
    val regex: String,
    @StringRes private val descriptionRes: Int? = null,
) : DirectApiType<String> {
    override val externalType: EType<String> = EType.String

    override fun getDescription(context: Context): String =
        if (descriptionRes != null) {
            context.getString(descriptionRes)
        } else {
            context.getString(R.string.regex_string_type_description, regex)
        }

    override fun getKey(): String = "RegexString:$regex"

    override fun convertInternalToExternal(internalValue: String): String {
        if (!internalValue.matches(regex.toRegex())) {
            throw IllegalArgumentException("Internal value '$internalValue' does not match regex '$regex'")
        }
        return internalValue
    }

    override fun convertExternalToInternal(externalValue: String): String {
        if (!externalValue.matches(regex.toRegex())) {
            throw IllegalArgumentException("External value '$externalValue' does not match regex '$regex'")
        }
        return externalValue
    }
}
