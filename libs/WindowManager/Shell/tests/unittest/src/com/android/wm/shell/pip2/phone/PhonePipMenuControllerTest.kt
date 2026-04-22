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

package com.android.wm.shell.pip2.phone

import android.os.Handler
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.InsetsState
import androidx.test.filters.SmallTest
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayInsetsController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SystemWindows
import com.android.wm.shell.common.pip.PipBoundsState
import com.android.wm.shell.common.pip.PipDisplayLayoutState
import com.android.wm.shell.common.pip.PipMediaController
import com.android.wm.shell.common.pip.PipUiEventLogger
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.mock

/**
 * Unit test against [PhonePipMenuController].
 *
 * atest WMShellUnitTests:com.android.wm.shell.pip2.phone.PhonePipMenuControllerTest
 */
@SmallTest
@TestableLooper.RunWithLooper
@EnableFlags(Flags.FLAG_ENABLE_PIP2)
@RunWith(AndroidTestingRunner::class)
class PhonePipMenuControllerTest : ShellTestCase() {

    private val pipBoundsState = mock<PipBoundsState>()
    private val pipMediaController = mock<PipMediaController>()
    private val systemWindows = mock<SystemWindows>()
    private val pipUiEventLogger = mock<PipUiEventLogger>()
    private val pipTaskListener = mock<PipTaskListener>()
    private val pipTransitionState = mock<PipTransitionState>()
    private val displayController = mock<DisplayController>()
    private val displayInsetsController = mock<DisplayInsetsController>()
    private val pipDisplayLayoutState = mock<PipDisplayLayoutState>()
    private val mainExecutor = mock<ShellExecutor>()
    private val mainHandler = mock<Handler>()

    private lateinit var phonePipMenuController: PhonePipMenuController

    @Before
    fun setUp() {
        phonePipMenuController =
            PhonePipMenuController(
                mContext,
                pipBoundsState,
                pipMediaController,
                systemWindows,
                pipUiEventLogger,
                pipTaskListener,
                pipTransitionState,
                displayController,
                displayInsetsController,
                pipDisplayLayoutState,
                mainExecutor,
                mainHandler,
            )
    }

    @Test
    fun instantiatePhonePipMenuController_addsDisplayWindowListener() {
        verify(displayController).addDisplayWindowListener(any())
    }

    @Test
    fun onInsetsChanged_addsImeListenerForDisplay() {
        changeInsetsOnDisplayId(123)

        assertNotNull(phonePipMenuController.mImeListenersPerDisplay.get(123))
    }

    @Test
    fun onDisplayRemoved_removesImeListenerForDisplay() {
        changeInsetsOnDisplayId(123)

        removeDisplayWithId(123)

        assertNull(phonePipMenuController.mImeListenersPerDisplay.get(123))
    }

    private fun changeInsetsOnDisplayId(displayId: Int) {
        val insetsListener = captureGlobalInsetsChangedListener()
        insetsListener.insetsChanged(displayId, InsetsState())
    }

    private fun removeDisplayWithId(displayId: Int) {
        val displayListener = captureOnDisplaysChangedListener()
        displayListener.onDisplayRemoved(displayId)
    }

    private fun captureGlobalInsetsChangedListener():
        DisplayInsetsController.OnInsetsChangedListener {
        val captor =
            ArgumentCaptor.forClass(DisplayInsetsController.OnInsetsChangedListener::class.java)
        verify(displayInsetsController).addGlobalInsetsChangedListener(captor.capture())
        return captor.value
    }

    private fun captureOnDisplaysChangedListener(): DisplayController.OnDisplaysChangedListener {
        val displayCaptor =
            ArgumentCaptor.forClass(DisplayController.OnDisplaysChangedListener::class.java)
        verify(displayController).addDisplayWindowListener(displayCaptor.capture())
        return displayCaptor.value
    }
}
