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

package com.android.systemui.brightness.dialog

import android.os.Binder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.brightness.dialog.data.repository.brightnessDialogVisibilityRepository
import com.android.systemui.brightness.dialog.ui.BrightnessSystemUiDialog
import com.android.systemui.brightness.dialog.ui.brightnessSystemUiDialogFactory
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.shared.Flags
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.testKosmosNew
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class BrightnessDialogUiStartableTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val repository = kosmos.brightnessDialogVisibilityRepository
    private val mockFactory = mock<BrightnessSystemUiDialog.Factory>()
    private val mockDialogDelegate = mock<BrightnessSystemUiDialog>()
    private val mockDialog = mock<SystemUIDialog>()

    private val Kosmos.underTest by Kosmos.Fixture { brightnessDialogUiStartable }

    @Before
    fun setUp() {
        kosmos.brightnessSystemUiDialogFactory = mockFactory
        Dispatchers.setMain(kosmos.testDispatcher)
        whenever(mockFactory.create(any(), anyOrNull(), any())).thenReturn(mockDialogDelegate)
        whenever(mockDialogDelegate.createDialog()).thenReturn(mockDialog)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    @DisableFlags(Flags.FLAG_BRIGHTNESS_SYSTEM_UI_DIALOG)
    fun start_flagDisabled_doesNotShowDialog() =
        kosmos.runTest {
            underTest.start()
            testScope.runCurrent()

            repository.showDialog(triggeredByBrightnessKey = true, triggerWindowToken = null)
            testScope.runCurrent()

            verify(mockDialog, never()).show()
        }

    @Test
    @EnableFlags(Flags.FLAG_BRIGHTNESS_SYSTEM_UI_DIALOG)
    fun start_flagEnabled_showsDialogWhenVisible() =
        kosmos.runTest {
            underTest.start()
            testScope.runCurrent()

            verify(mockDialog, never()).show()

            val token = Binder()
            repository.showDialog(triggeredByBrightnessKey = true, triggerWindowToken = token)
            testScope.runCurrent()

            verify(mockFactory)
                .create(
                    triggeredByBrightnessKey = eq(true),
                    triggerWindowToken = eq(token),
                    isExpandedAudioTileDetailsEnabled = any(),
                )
            verify(mockDialog).show()
        }
}
