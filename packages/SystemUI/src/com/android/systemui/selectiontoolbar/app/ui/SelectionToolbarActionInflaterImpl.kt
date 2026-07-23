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
import android.graphics.drawable.Icon
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.selectiontoolbar.ToolbarMenuItem
import android.widget.ImageView
import android.widget.TextView
import com.android.internal.R
import javax.inject.Inject

open class SelectionToolbarActionInflaterImpl @Inject constructor() :
    SelectionToolbarActionInflater {

    override fun createMenuItemButton(
        context: Context,
        menuItem: ToolbarMenuItem?,
        iconTextSpacing: Int,
        showIcon: Boolean,
        isPositionedBelowToolbar: Boolean,
    ): View? {
        val menuItemButton =
            LayoutInflater.from(context).inflate(R.layout.floating_popup_menu_button, null)
        menuItem?.let { updateMenuItemButton(menuItemButton, it, iconTextSpacing, showIcon) }
        return menuItemButton
    }

    override fun updateMenuItemButton(
        menuItemButton: View,
        menuItem: ToolbarMenuItem,
        iconTextSpacing: Int,
        showIcon: Boolean,
    ) {
        val buttonText = menuItemButton.findViewById<TextView>(R.id.floating_toolbar_menu_item_text)
        buttonText.ellipsize = null
        if (TextUtils.isEmpty(menuItem.title)) {
            buttonText.visibility = View.GONE
        } else {
            buttonText.visibility = View.VISIBLE
            buttonText.text = menuItem.title
        }
        val buttonIcon =
            menuItemButton.findViewById<ImageView>(R.id.floating_toolbar_menu_item_image)
        if (menuItem.icon == null || !showIcon) {
            buttonIcon.visibility = View.GONE
            buttonText.setPaddingRelative(0, 0, 0, 0)
        } else {
            val iconType = menuItem.icon.type
            if (iconType == Icon.TYPE_URI || iconType == Icon.TYPE_URI_ADAPTIVE_BITMAP) {
                buttonIcon.visibility = View.GONE
                buttonText.setPaddingRelative(0, 0, 0, 0)
            } else {
                buttonIcon.visibility = View.VISIBLE
                buttonIcon.setImageDrawable(menuItem.icon.loadDrawable(menuItemButton.context))
                buttonText.setPaddingRelative(iconTextSpacing, 0, 0, 0)
            }
        }
        val contentDescription = menuItem.contentDescription
        if (TextUtils.isEmpty(contentDescription)) {
            menuItemButton.contentDescription = menuItem.title
        } else {
            menuItemButton.contentDescription = contentDescription
        }
    }
}
