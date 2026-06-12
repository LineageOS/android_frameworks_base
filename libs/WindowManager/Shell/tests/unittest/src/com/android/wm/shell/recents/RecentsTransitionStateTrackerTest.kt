/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.wm.shell.recents

import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import androidx.test.filters.SmallTest
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.sysui.ShellInit
import com.google.common.truth.Truth
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.capture
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

/**
 * Test class for {@link RecentsTransitionStateTracker}
 *
 * Usage: atest WMShellUnitTests:RecentsTransitionStateTrackerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class RecentsTransitionStateTrackerTest {

    private val recentTransitionHandler: RecentsTransitionHandler = mock()
    private val displayController: DisplayController = mock()

    private lateinit var shellInit: ShellInit
    private lateinit var tracker: RecentsTransitionStateTracker

    private val onDisplaysChangedListener: DisplayController.OnDisplaysChangedListener
        get() =
            ArgumentCaptor.forClass(DisplayController.OnDisplaysChangedListener::class.java).run {
                verify(displayController).addDisplayWindowListener(capture())
                value
            }

    @Before
    fun before() {
        shellInit = ShellInit(TestShellExecutor())
        tracker = RecentsTransitionStateTracker(
            shellInit,
            recentTransitionHandler,
            displayController,
        )
        shellInit.init()
    }

    @Test
    fun onDisplayAdded_addsRecordForDisplay() {
        onDisplaysChangedListener.onDisplayAdded(DEFAULT_DISPLAY)
        val defaultDisplayRecord = tracker.forDisplay(DEFAULT_DISPLAY)
        assertThat(defaultDisplayRecord).isNotNull()

        onDisplaysChangedListener.onDisplayAdded(2)
        val display2Record = tracker.forDisplay(2)
        assertThat(display2Record).isNotNull()

        assertThat(defaultDisplayRecord).isNotSameInstanceAs(display2Record)
    }

    @Test
    fun onDisplayAdded_registersWithRecentsTransitionHandler() {
        onDisplaysChangedListener.onDisplayAdded(DEFAULT_DISPLAY)

        verify(recentTransitionHandler).addTransitionStateListener(any())
    }

    @Test
    fun onDisplayRemoved_removesRecordForDisplay() {
        onDisplaysChangedListener.onDisplayAdded(DEFAULT_DISPLAY)
        onDisplaysChangedListener.onDisplayAdded(2)

        onDisplaysChangedListener.onDisplayRemoved(DEFAULT_DISPLAY)
        assertThat(tracker.forDisplay(DEFAULT_DISPLAY)).isNull()
        assertThat(tracker.forDisplay(2)).isNotNull()

        onDisplaysChangedListener.onDisplayRemoved(2)
        assertThat(tracker.forDisplay(2)).isNull()
    }

    @Test
    fun onDisplayRemoved_unregistersFromRecentsTransitionHandler() {
        onDisplaysChangedListener.onDisplayAdded(DEFAULT_DISPLAY)
        val record = tracker.forDisplay(DEFAULT_DISPLAY)
        assertThat(record).isNotNull()

        onDisplaysChangedListener.onDisplayRemoved(DEFAULT_DISPLAY)
        verify(recentTransitionHandler).removeTransitionStateListener(any())
    }
}
