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

package com.android.systemui.kosmos

import com.google.common.truth.StandardSubjectBuilder
import com.google.common.truth.Truth.assertWithMessage

/**
 * Like calling [assertWithMessage] but allows you to defer the string building such that it only
 * gets built when the assertion fails.
 */
fun assertWithMessageBuilder(builder: () -> String): StandardSubjectBuilder {
    return assertWithMessage(
        "%s",
        object : Any() {
            override fun toString(): String {
                return try {
                    builder()
                } catch (e: Throwable) {
                    "[Error building failure message: ${e.message}]"
                }
            }
        },
    )
}
