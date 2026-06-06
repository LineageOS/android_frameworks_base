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

package com.android.settingslib.widget

import android.content.Context
import android.icu.text.NumberFormat
import android.util.AttributeSet
import android.view.View.GONE
import android.view.View.VISIBLE
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.content.withStyledAttributes
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.android.settingslib.widget.preference.menu.R
import com.google.android.material.button.MaterialButton
import java.util.Locale

class OrderMenuPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
) : Preference(context, attrs, defStyleAttr, defStyleRes), MenuHandler {

    override var menuResId: Int = 0
    override var popupMenu: PopupMenu? = null
    override var menuItemClickListener: MenuHandler.OnMenuItemClickListener? = null
    override var menuButton: MaterialButton? = null
    override var preference: Preference? = this
    override var onPostInflateListener: MenuHandler.OnPostInflateListener? = null
    override var showIconsInPopupMenu: Boolean = false

    override var menuButtonContentDescription: String? = null
        set(value) {
            field = value
            notifyChanged()
        }

    var number: Int = 0
        set(value) {
            if (field != value) {
                field = value
                notifyChanged()
            }
        }

    var isMenuButtonVisible: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                notifyChanged()
            }
        }

    var textLocale: Locale? = null
        set(value) {
            if (field != value) {
                field = value
                notifyChanged()
            }
        }

    init {
        layoutResource = R.layout.settingslib_expressive_preference_ordermenu
        widgetLayoutResource = R.layout.settingslib_expressive_button_menu
        if (attrs != null) {
            context.withStyledAttributes(attrs, R.styleable.MenuPreference) {
                menuResId = getResourceId(R.styleable.MenuPreference_menu, 0)
                number = getInt(R.styleable.MenuPreference_number, 0)
                showIconsInPopupMenu =
                    getBoolean(R.styleable.MenuPreference_showIconsInPopupMenu, false)
            }
        }
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.isDividerAllowedBelow = false
        holder.isDividerAllowedAbove = false

        menuButton = holder.findViewById(R.id.settingslib_menu_button) as? MaterialButton
        (menuButton as android.view.View).visibility = if (isMenuButtonVisible) VISIBLE else GONE
        if (menuButtonContentDescription != null) {
            menuButton?.contentDescription = menuButtonContentDescription
        }

        // setup the onClickListener
        setupMenuButton(context)

        holder.findViewById(R.id.number_frame)?.visibility = if (number in 1..99) VISIBLE else GONE
        (holder.findViewById(R.id.number) as? TextView)?.text =
            NumberFormat.getNumberInstance(Locale.getDefault()).format(number)
        textLocale?.let { locale ->
            if (!title.isNullOrEmpty()) {
                (holder.findViewById(android.R.id.title) as? TextView)?.textLocale = locale
            }
            if (!summary.isNullOrEmpty()) {
                (holder.findViewById(android.R.id.summary) as? TextView)?.textLocale = locale
            }
        }
    }
}
