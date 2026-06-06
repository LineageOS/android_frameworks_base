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

package com.android.settingslib.metadata.preferencesapi.preconditions

import android.content.Context
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext

/** Base interface for reusable value preconditions (validators). */
interface ValuePrecondition<V : Any> {
    /** The resource ID of the description, if available. */
    val descriptionRes: Int?
        get() = null

    /** Get the description as a string using the provided context. */
    fun getDescription(context: Context): String

    /** Evaluates the precondition against the given [apiContext] and [value]. */
    suspend fun evaluate(apiContext: ApiOperationContext, value: V): ApiPreconditions
}
