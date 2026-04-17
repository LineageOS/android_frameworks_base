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

package com.android.systemui.selectiontoolbar.shared.model

import android.content.res.Configuration
import android.graphics.Rect
import android.os.IBinder

data class ToolbarModel(
    val layoutRequired: Boolean,
    val menuItems: List<ToolbarMenuItemModel>,
    val contentRect: Rect,
    val suggestedWidth: Int,
    val viewPortOnScreen: Rect,
    val hostInputToken: IBinder,
    val isLightTheme: Boolean,
    val configuration: Configuration,
)
