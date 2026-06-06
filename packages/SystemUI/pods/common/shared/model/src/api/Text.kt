/*
 * Copyright (C) 2022 The Android Open Source Project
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
 *
 */

package com.android.systemui.common.shared.model

import android.annotation.StringRes
import android.content.Context

/**
 * Models a text, that can either be already [loaded][Text.Loaded] or be a [reference]
 * [Text.Resource] to a resource.
 */
public sealed class Text {
    public data class Loaded(val text: String?) : Text()

    public data class Resource(@StringRes val res: Int) : Text()

    /**
     * Models a text that can be resolved by the UI layer on demand. This allows the resolution of a
     * dynamic localized string in the UI layer.
     *
     * @param data The raw data payload containing the state or values to be displayed.
     * @param resolver A lambda that transforms the raw [data] into a localized [String] using the
     *   provided [Context].
     */
    public class Resolvable<T>(public val data: T, private val resolver: (Context, T) -> String) :
        Text() {

        fun resolve(context: Context): String = resolver(context, data)

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            // Equality is intentionally based ONLY on [data]. Ignore [resolver] so that recreating
            // the lambda doesn't trigger false UI updates.
            return data == (other as? Resolvable<*>)?.data
        }

        override fun hashCode(): Int {
            // Hash code is intentionally based ONLY on [data] to match [equals].
            return data?.hashCode() ?: 0
        }
    }

    public companion object {
        /**
         * Returns the loaded test string, or null if we don't have one.
         *
         * Prefer [com.android.systemui.common.ui.binder.TextViewBinder.bind] over this method. This
         * should only be used for testing or concatenation purposes.
         */
        public fun Text?.loadText(context: Context): String? {
            return when (this) {
                null -> null
                is Loaded -> this.text
                is Resource -> context.getString(this.res)
                is Resolvable<*> -> this.resolve(context)
            }
        }
    }
}
