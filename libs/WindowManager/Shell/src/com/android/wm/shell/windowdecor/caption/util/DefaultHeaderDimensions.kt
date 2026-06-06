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
package com.android.wm.shell.windowdecor.caption.util

import android.annotation.DimenRes
import android.content.res.Resources
import com.android.internal.policy.SystemBarUtils.getDesktopViewAppHeaderHeightId
import com.android.wm.shell.R
import com.android.wm.shell.windowdecor.common.DrawableInsets

/** The default dimensions of the App Header. */
class DefaultHeaderDimensions(private val resources: Resources) : HeaderDimensions {
    override val height: Int = getDimensionPixelSize(getDesktopViewAppHeaderHeightId())

    override val windowControlButtonCornerRadius: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_header_window_control_button_ripple_radius)

    override val appNameMaxWidth: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_header_app_name_max_width)

    override val expandMenuErrorImageWidth: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_header_expand_menu_error_image_size)

    override val expandMenuErrorImageMargin: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_header_expand_menu_error_image_margin)

    override val appChipBackgroundInsets: DrawableInsets =
        DrawableInsets(
            vertical =
                getDimensionPixelSize(R.dimen.desktop_mode_header_app_chip_ripple_inset_vertical)
        )

    override val windowControlButtonBackgroundInsets: DrawableInsets =
        DrawableInsets(
            insets =
                getDimensionPixelSize(
                    R.dimen.desktop_mode_header_window_control_button_ripple_inset
                )
        )

    override val windowControlButtonSize: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_header_window_control_button_size)

    override val windowControlButtonPadding: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_header_window_control_button_padding)

    override val windowControlButtonMarginEnd: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_header_window_control_button_margin_end)

    override val customizableRegionMarginStart: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_customizable_caption_margin_start)

    override val customizableRegionMarginEnd: Int
        get() {
            val numOfButtons = 3
            return (windowControlButtonSize + windowControlButtonMarginEnd) * numOfButtons +
                customizableRegionEmptyDragSpace
        }

    override val customizableRegionEmptyDragSpace: Int =
        getDimensionPixelSize(R.dimen.desktop_mode_customizable_caption_drag_only_width)

    private fun getDimensionPixelSize(@DimenRes res: Int) = resources.getDimensionPixelSize(res)
}
