/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.notifications.ui

import androidx.compose.ui.geometry.Rect

/**
 * A pair of top and bottom Y-coordinates.
 *
 * @property top The top coordinate.
 * @property bottom The bottom coordinate.
 */
data class YSpace(@JvmField val top: Float, @JvmField val bottom: Float) {
    companion object {
        val Zero = YSpace(0f, 0f)
    }
}

val Rect.ySpace: YSpace
    get() = YSpace(top, bottom)
