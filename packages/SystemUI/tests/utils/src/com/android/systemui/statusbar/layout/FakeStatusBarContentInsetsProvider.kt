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

package com.android.systemui.statusbar.layout

import android.graphics.Insets
import android.graphics.Rect
import android.view.DisplayCutout
import com.android.systemui.util.leak.RotationUtils.Rotation

class FakeStatusBarContentInsetsProvider : StatusBarContentInsetsProvider {
    val listeners = mutableSetOf<StatusBarContentInsetsChangedListener>()

    var insets: Insets = Insets.NONE
    var contentArea: Rect = Rect()
    var cornerCutout: Boolean = false
    var paddingTop: Int = 0

    override fun start() {}

    override fun stop() {}

    override fun addCallback(listener: StatusBarContentInsetsChangedListener) {
        listeners.add(listener)
    }

    override fun removeCallback(listener: StatusBarContentInsetsChangedListener) {
        listeners.remove(listener)
    }

    override fun currentRotationHasCornerCutout(): Boolean = cornerCutout

    override fun getBoundingRectForPrivacyChipForRotation(
        @Rotation rotation: Int,
        displayCutout: DisplayCutout?,
    ): Rect = Rect()

    override fun getStatusBarContentInsetsForRotation(@Rotation rotation: Int): Insets = insets

    override fun getStatusBarContentInsetsForCurrentRotation(): Insets = insets

    override fun getStatusBarContentAreaForRotation(@Rotation rotation: Int): Rect = contentArea

    override fun getStatusBarContentAreaForCurrentRotation(): Rect = contentArea

    override fun getStatusBarPaddingTop(@Rotation rotation: Int?): Int = paddingTop
}
