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

package com.android.systemui.selectiontoolbar.app.ui

import android.content.Context
import android.graphics.drawable.Drawable.ConstantState
import android.view.View
import android.view.selectiontoolbar.ToolbarMenuItem

data class PanelStyle(
    val elevation: Float,
    val backgroundState: ConstantState?,
    val clipToOutline: Boolean = true,
)

interface SelectionToolbarActionInflater {
    fun createMenuItemButton(
        context: Context,
        menuItem: ToolbarMenuItem?,
        iconTextSpacing: Int,
        showIcon: Boolean,
        isPositionedBelowToolbar: Boolean = false,
    ): View?

    fun updateMenuItemButton(
        menuItemButton: View,
        menuItem: ToolbarMenuItem,
        iconTextSpacing: Int,
        showIcon: Boolean,
    )

    fun getStackedPanelStyle(menuItem: ToolbarMenuItem?, defaultStyle: PanelStyle?): PanelStyle? =
        defaultStyle
}
