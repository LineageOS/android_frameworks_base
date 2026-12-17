/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

/** Where the brightness slider is shown, as set by the user in LineageSettings. */
enum class BrightnessSliderVisibility {
    HIDDEN,
    QS_ONLY,
    QS_AND_QQS,
}

/** Position of the brightness slider relative to the tiles, as set by the user. */
enum class BrightnessSliderPosition {
    TOP,
    BOTTOM,
}
