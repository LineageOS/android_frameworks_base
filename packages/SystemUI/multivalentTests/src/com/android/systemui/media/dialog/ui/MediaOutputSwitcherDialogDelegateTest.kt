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

package com.android.systemui.media.dialog.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.InstanceId
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.dialog.MediaOutputDialogDelegate
import com.android.systemui.media.dialog.ui.viewmodel.MediaOutputViewModel
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputSwitcherDialogDelegateTest : SysuiTestCase() {

    private val systemUIDialogFactory = mock<SystemUIDialogFactory>()
    private val viewModelFactory = mock<MediaOutputViewModel.Factory>()
    private val dialog = mock<SystemUIDialog>()
    private val window = mock<android.view.Window>()
    private val analyticsInstanceId = mock<InstanceId>()

    private val onDialogEventListener = mock<MediaOutputDialogDelegate.OnDialogEventListener>()

    private lateinit var delegate: MediaOutputSwitcherDialogDelegate

    @Before
    fun setUp() {
        systemUIDialogFactory.stub {
            on { applicationContext } doReturn mContext
            on { create(any(), any(), any(), any(), any(), any()) } doReturn dialog
        }

        dialog.stub { on { window } doReturn window }
    }

    private fun createDelegate(aboveStatusBar: Boolean, withListener: Boolean = false) {
        delegate =
            MediaOutputSwitcherDialogDelegate(
                context = mContext,
                onDialogEventListener = if (withListener) onDialogEventListener else null,
                analyticsInstanceId = analyticsInstanceId,
                packageName = null,
                token = null,
                userHandle = android.os.UserHandle.CURRENT,
                mediaSwitchingType = null,
                useSystemColors = false,
                aboveStatusBar = aboveStatusBar,
                systemUIDialogFactory = systemUIDialogFactory,
                viewModelFactory = viewModelFactory,
            )
    }

    @Test
    fun createDialog_returnsDialog() {
        createDelegate(aboveStatusBar = true)
        val result = delegate.createDialog()
        assertThat(result).isEqualTo(dialog)
    }

    @Test
    fun createDialog_aboveStatusBarFalse_setsWindowType() {
        createDelegate(aboveStatusBar = false)
        delegate.createDialog()
        verify(window).setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
    }

    @Test
    fun onCreate_callsListenerOnCreate() {
        createDelegate(aboveStatusBar = true, withListener = true)
        val savedInstanceState = Bundle()
        delegate.onCreate(dialog, savedInstanceState)
        verify(onDialogEventListener).onCreate(dialog)
    }

    @Test
    fun onStop_callsListenerOnStop() {
        createDelegate(aboveStatusBar = true, withListener = true)
        delegate.onStop(dialog)
        verify(onDialogEventListener).onStop(dialog)
    }

    @Test
    fun dismiss_dismissesCurrentDialog() {
        createDelegate(aboveStatusBar = true)
        delegate.createDialog()
        delegate.dismiss()
        verify(dialog).dismiss()
    }
}
