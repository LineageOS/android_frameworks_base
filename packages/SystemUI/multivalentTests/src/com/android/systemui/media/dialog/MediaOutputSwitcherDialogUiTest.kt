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

package com.android.systemui.media.dialog

import android.content.Context
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.CommandQueue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
class MediaOutputSwitcherDialogUiTest : SysuiTestCase() {

    private val mockCommandQueue: CommandQueue = mock()
    private val mockMediaOutputDialogManager: MediaOutputDialogManager = mock()
    private val mockFocusedDisplayContext: FocusedDisplayContext = mock()
    private val mockDisplayContext: Context = mock()

    private val PACKAGE_NAME = "com.android.systemui"

    private lateinit var mediaOutputSwitcherDialogUI: MediaOutputSwitcherDialogUI

    @Before
    fun setUp() {
        whenever(mockFocusedDisplayContext.getDisplayContext()).thenReturn(mockDisplayContext)
        mediaOutputSwitcherDialogUI =
            MediaOutputSwitcherDialogUI(
                mockCommandQueue,
                mockMediaOutputDialogManager,
                mockFocusedDisplayContext,
            )
    }

    @Test
    fun showMediaOutputSwitcher_emptyPackageName_doesNotShowDialog() {
        mediaOutputSwitcherDialogUI.showMediaOutputSwitcher(
            packageName = "",
            userHandle = UserHandle.CURRENT,
            sessionToken = null,
        )

        verifyNoMoreInteractions(mockMediaOutputDialogManager)
    }

    @Test
    @DisableFlags(Flags.FLAG_MEDIA_OUTPUT_DIALOG_USE_DISPLAY_CONTEXT)
    fun showMediaOutputSwitcher_useDisplayContextFlagDisabled_doesNotPassDisplayContext() {
        mediaOutputSwitcherDialogUI.showMediaOutputSwitcher(
            packageName = PACKAGE_NAME,
            userHandle = UserHandle.CURRENT,
            sessionToken = null,
        )

        verify(mockMediaOutputDialogManager)
            .createAndShow(
                userHandle = UserHandle.CURRENT,
                packageName = PACKAGE_NAME,
                aboveStatusBar = false,
                dialogContext = null,
                view = null,
                token = null,
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_MEDIA_OUTPUT_DIALOG_USE_DISPLAY_CONTEXT)
    fun showMediaOutputSwitcher_useDisplayContextFlagEnabled_passesDisplayContext() {
        mediaOutputSwitcherDialogUI.showMediaOutputSwitcher(
            packageName = PACKAGE_NAME,
            userHandle = UserHandle.CURRENT,
            sessionToken = null,
        )

        verify(mockMediaOutputDialogManager)
            .createAndShow(
                userHandle = UserHandle.CURRENT,
                packageName = PACKAGE_NAME,
                aboveStatusBar = false,
                dialogContext = mockDisplayContext,
                view = null,
                token = null,
            )
    }
}
