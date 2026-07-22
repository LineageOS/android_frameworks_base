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
package com.android.systemui.accessibility.accessibilitymenu.menu.data.model

import com.android.systemui.accessibility.accessibilitymenu.R

/** Provides a data structure for a11y menu shortcuts. */
data class A11yMenuShortcut(val shortcutId: ShortcutId) {
    val imageSrc: Int
        get() = shortcutId.imageSrc

    val imageColor: Int
        get() = shortcutId.imageColor

    val imgContentDescription: Int
        get() = shortcutId.imgContentDescription

    val labelText: Int
        get() = shortcutId.labelText

    enum class ShortcutId(
        val stableId: Int,
        val imageSrc: Int,
        val imageColor: Int,
        val imgContentDescription: Int,
        val labelText: Int,
    ) {
        UNSPECIFIED_ID_VALUE(
            0,
            R.drawable.ic_add_32dp,
            android.R.color.darker_gray,
            R.string.empty_content,
            R.string.empty_content,
        ),
        ID_ASSISTANT_VALUE(
            1,
            R.drawable.ic_logo_a11y_assistant,
            R.color.assistant_color,
            R.string.assistant_utterance,
            R.string.assistant_label,
        ),
        ID_A11YSETTING_VALUE(
            2,
            R.drawable.ic_logo_a11y_settings,
            R.color.a11y_settings_color,
            R.string.a11y_settings_label,
            R.string.a11y_settings_label,
        ),
        ID_POWER_VALUE(
            3,
            R.drawable.ic_logo_a11y_power,
            R.color.power_color,
            R.string.power_utterance,
            R.string.power_label,
        ),
        ID_VOLUME_DOWN_VALUE(
            4,
            R.drawable.ic_logo_a11y_volume_down,
            R.color.volume_color,
            R.string.volume_down_label,
            R.string.volume_down_label,
        ),
        ID_VOLUME_UP_VALUE(
            5,
            R.drawable.ic_logo_a11y_volume_up,
            R.color.volume_color,
            R.string.volume_up_label,
            R.string.volume_up_label,
        ),
        ID_RECENT_VALUE(
            6,
            R.drawable.ic_logo_a11y_recent_apps,
            R.color.recent_apps_color,
            R.string.recent_apps_label,
            R.string.recent_apps_label,
        ),
        ID_BRIGHTNESS_DOWN_VALUE(
            7,
            R.drawable.ic_logo_a11y_brightness_down,
            R.color.brightness_color,
            R.string.brightness_down_label,
            R.string.brightness_down_label,
        ),
        ID_BRIGHTNESS_UP_VALUE(
            8,
            R.drawable.ic_logo_a11y_brightness_up,
            R.color.brightness_color,
            R.string.brightness_up_label,
            R.string.brightness_up_label,
        ),
        ID_LOCKSCREEN_VALUE(
            9,
            R.drawable.ic_logo_a11y_lock,
            R.color.lockscreen_color,
            R.string.lockscreen_label,
            R.string.lockscreen_label,
        ),
        ID_QUICKSETTING_VALUE(
            10,
            R.drawable.ic_logo_a11y_quick_settings,
            R.color.quick_settings_color,
            R.string.quick_settings_label,
            R.string.quick_settings_label,
        ),
        ID_NOTIFICATION_VALUE(
            11,
            R.drawable.ic_logo_a11y_notifications,
            R.color.notifications_color,
            R.string.notifications_label,
            R.string.notifications_label,
        ),
        ID_SCREENSHOT_VALUE(
            12,
            R.drawable.ic_logo_a11y_screenshot,
            R.color.screenshot_color,
            R.string.screenshot_utterance,
            R.string.screenshot_label,
        ),
    }
}
