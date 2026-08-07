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

data class SetResult(
    val preferenceKey: String,
    val status: Int,
    val failureReason: String? = null
)  {
    companion object {
        const val STATUS_SUCCESS = 0
        const val STATUS_FAILURE_UNKNOWN = 1
        const val STATUS_FAILURE_PRECONDITION_NOT_MET = 2
        const val STATUS_FAILURE_PERMISSION_DENIED = 3
        const val STATUS_FAILURE_INTERNAL_ERROR = 4
        const val STATUS_FAILURE_TIMEOUT = 5
    }
}
