/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.mobile.ui.model

import android.annotation.StringRes
import android.content.Context
import com.android.systemui.kairos.util.Either

sealed interface MobileContentDescription {
    fun loadContentDescription(context: Context): String

    /**
     * Content description for cellular network. Arguments in [elements] can be [String] or [Int].
     * [Int] args are assumed to be resource IDs and will be loaded using [Context.getString].
     *
     * [elements] are joined with a comma separator
     */
    data class Cellular(val elements: List<Either<String, Int>>) : MobileContentDescription {
        override fun loadContentDescription(context: Context): String {
            val loadedStrings =
                elements.map {
                    when (it) {
                        is Either.First -> it.value
                        is Either.Second -> context.getString(it.value)
                    }
                }

            return loadedStrings.joinToString(", ")
        }
    }

    data class SatelliteContentDescription(@StringRes val resId: Int) : MobileContentDescription {
        override fun loadContentDescription(context: Context): String =
            context.getString(this.resId)
    }
}
