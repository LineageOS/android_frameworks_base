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

package com.android.wm.shell.windowdecor.common

import android.annotation.ColorInt
import android.view.View

/** Allows interaction with different implementations of app handles' color. */
interface ColoredAppHandle {

    /** Given a color, "tint" the handle to that color (redraws it with that color). */
    fun tint(@ColorInt color: Int)

    /** Get the current tint color if any. */
    fun getTint(): Int?

    /**
     * Represents the finalized handle color. For app handle color animations, method should be
     * called once when animation finished and color is finalized.
     */
    fun finalizeHandleColor(@ColorInt color: Int)

    /** Returns this interface object back as a View. */
    fun asView(): View
}
