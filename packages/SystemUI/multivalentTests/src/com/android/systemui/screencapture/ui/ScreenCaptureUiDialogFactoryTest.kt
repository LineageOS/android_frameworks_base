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

package com.android.systemui.screencapture.ui

import android.testing.TestableLooper.RunWithLooper
import android.view.Window
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.testKosmosNew
import com.android.systemui.util.Assert
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class ScreenCaptureUiDialogFactoryTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest by lazy { kosmos.screenCaptureUiDialogFactory }

    @Before
    fun setUp() {
        allowTestableLooperAsMainThread()
    }

    @Test
    fun createJoinedDialog_windowSetup() {
        val dialog: SystemUIDialog = createJoinedDialog()
        val window: Window = checkNotNull(dialog.window)

        with(window.attributes) {
            assertThat(title).isEqualTo("ScreenCaptureUi")
            assertThat(type).isEqualTo(WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL)
            assertThat(flags and WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                .isEqualTo(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            assertThat(privateFlags and WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
                .isEqualTo(WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
            assertThat(windowAnimations).isEqualTo(-1)
        }
    }

    @Test
    fun createJoinedDialog_isNotCancelable() {
        val dialog: SystemUIDialog = createJoinedDialog()
        val window: Window = checkNotNull(dialog.window)

        assertThat(window.shouldCloseOnTouchOutside()).isFalse()
    }

    private fun createJoinedDialog(
        type: ScreenCaptureType = ScreenCaptureType.RECORD
    ): SystemUIDialog {
        var dialog: SystemUIDialog? = null
        Assert.runWithCurrentThreadAsMainThread {
            dialog = underTest.createJoinedDialog(context.display!!, type)
        }
        return checkNotNull(dialog)
    }
}
