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

package com.android.systemui.brightness.dialog.ui

import android.content.res.Configuration
import android.graphics.Insets
import android.graphics.Rect
import android.os.Binder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowMetrics
import android.view.windowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags as SysUiFlags
import com.android.systemui.SysuiTestCase
import com.android.systemui.brightness.dialog.ui.viewmodel.brightnessDialogViewModelFactory
import com.android.systemui.brightness.ui.viewmodel.brightnessSliderViewModelFactory
import com.android.systemui.res.R
import com.android.systemui.shared.Flags
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.systemUIDialogFactory
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_BRIGHTNESS_SYSTEM_UI_DIALOG)
class BrightnessSystemUiDialogTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val mockDialog = mock<SystemUIDialog>()
    private val mockWindow = mock<Window>()
    private val metrics = mock<WindowMetrics>()
    private val windowInsets = mock<WindowInsets>()
    private val layoutParams = WindowManager.LayoutParams()

    @Before
    fun setUp() {
        whenever(mockDialog.context).thenReturn(mContext)
        whenever(mockDialog.window).thenReturn(mockWindow)
        whenever(mockWindow.attributes).thenReturn(layoutParams)

        whenever(kosmos.windowManager.currentWindowMetrics).thenReturn(metrics)
        whenever(metrics.windowInsets).thenReturn(windowInsets)
        whenever(metrics.bounds).thenReturn(Rect(0, 0, 1000, 2000))
        whenever(windowInsets.getInsetsIgnoringVisibility(any()))
            .thenReturn(Insets.of(10, 0, 20, 0))
    }

    @Test
    @EnableFlags(SysUiFlags.FLAG_BRIGHTNESS_DIALOG_NOT_FOCUSABLE)
    fun beforeCreate_flagEnabled_setsNotFocusableFlag() {
        val dialogDelegate = createDelegate()
        dialogDelegate.beforeCreate(mockDialog, null)

        verify(mockDialog).setShowForAllUsers(true)
        verify(mockWindow).addPrivateFlags(WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
        verify(mockWindow)
            .addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            )
        verify(mockWindow).clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        verify(mockWindow).setBackgroundDrawableResource(android.R.color.transparent)

        assertThat(layoutParams.title)
            .isEqualTo(mContext.getString(R.string.brightness_dialog_title))
        assertThat(dialogDelegate.getHeight(mockDialog))
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(dialogDelegate.shouldStashTaskbar(mockDialog)).isFalse()
    }

    @Test
    @DisableFlags(SysUiFlags.FLAG_BRIGHTNESS_DIALOG_NOT_FOCUSABLE)
    fun beforeCreate_flagDisabled_doesNotSetNotFocusableFlag() {
        val dialogDelegate = createDelegate()
        dialogDelegate.beforeCreate(mockDialog, null)

        verify(mockDialog).setShowForAllUsers(true)
        verify(mockWindow).addPrivateFlags(WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
        verify(mockWindow)
            .addFlags(
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            )
        verify(mockWindow).clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        verify(mockWindow).setBackgroundDrawableResource(android.R.color.transparent)

        assertThat(layoutParams.title)
            .isEqualTo(mContext.getString(R.string.brightness_dialog_title))
        assertThat(dialogDelegate.getHeight(mockDialog))
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(dialogDelegate.shouldStashTaskbar(mockDialog)).isFalse()
    }

    @Test
    fun launch_fromExpandedAudioTile_setsExpandedDimensionsAndEndGravity() {
        val dialogDelegate = createDelegate(isExpandedAudioTileDetailsEnabled = true)
        dialogDelegate.beforeCreate(mockDialog, null)

        val expectedWidth =
            mContext.resources.getDimensionPixelSize(R.dimen.brightness_dialog_expanded_width)
        assertThat(dialogDelegate.getWidth(mockDialog)).isEqualTo(expectedWidth)

        verify(mockWindow).setGravity(Gravity.TOP or Gravity.END)
        val expectedX =
            mContext.resources.getDimensionPixelSize(R.dimen.brightness_dialog_margin_end)
        assertThat(layoutParams.x).isEqualTo(expectedX)
    }

    @Test
    fun launch_triggeredByBrightnessKey_landscape_setsHalfWidth() {
        mContext.resources.configuration.orientation = Configuration.ORIENTATION_LANDSCAPE
        val dialogDelegate = createDelegate(triggeredByBrightnessKey = true)
        dialogDelegate.beforeCreate(mockDialog, null)

        // Available width is 1000 - (10 + 20) = 970. Half is 485.
        assertThat(dialogDelegate.getWidth(mockDialog)).isEqualTo(485)
        verify(mockWindow).setGravity(Gravity.TOP or Gravity.START)
    }

    @Test
    fun launch_triggeredByBrightnessKey_portrait_setsFullWidth() {
        mContext.resources.configuration.orientation = Configuration.ORIENTATION_PORTRAIT
        val dialogDelegate = createDelegate(triggeredByBrightnessKey = true)
        dialogDelegate.beforeCreate(mockDialog, null)

        // Available width is 1000 - (10 + 20) = 970.
        assertThat(dialogDelegate.getWidth(mockDialog)).isEqualTo(970)
        verify(mockWindow).setGravity(Gravity.TOP or Gravity.START)
    }

    @Test
    fun launch_withWindowToken_setsAttachedDialogType() {
        val token = Binder()
        val dialogDelegate = createDelegate(triggerWindowToken = token)
        dialogDelegate.beforeCreate(mockDialog, null)

        assertThat(dialogDelegate.getWidth(mockDialog))
            .isEqualTo(WindowManager.LayoutParams.MATCH_PARENT)
        verify(mockWindow).setGravity(Gravity.TOP or Gravity.START)
        assertThat(layoutParams.token).isEqualTo(token)
        assertThat(layoutParams.type)
            .isEqualTo(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
    }

    @Test
    fun launch_defaultQuickSettings_setsStandardDimensions() {
        mContext.resources.configuration.orientation = Configuration.ORIENTATION_PORTRAIT
        val dialogDelegate = createDelegate()
        dialogDelegate.beforeCreate(mockDialog, null)

        // Available width is 1000 - (10 + 20) = 970.
        assertThat(dialogDelegate.getWidth(mockDialog)).isEqualTo(970)
        verify(mockWindow).setGravity(Gravity.TOP or Gravity.START)
    }

    private fun createDelegate(
        triggeredByBrightnessKey: Boolean = false,
        triggerWindowToken: android.os.IBinder? = null,
        isExpandedAudioTileDetailsEnabled: Boolean = false,
    ): BrightnessSystemUiDialog {
        return BrightnessSystemUiDialog(
            kosmos.windowManager,
            kosmos.systemUIDialogFactory,
            kosmos.brightnessSliderViewModelFactory,
            kosmos.brightnessDialogViewModelFactory,
            triggeredByBrightnessKey,
            triggerWindowToken,
            isExpandedAudioTileDetailsEnabled,
        )
    }
}
