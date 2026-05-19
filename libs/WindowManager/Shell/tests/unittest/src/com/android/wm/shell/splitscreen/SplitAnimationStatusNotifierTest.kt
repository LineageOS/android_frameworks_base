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

package com.android.wm.shell.splitscreen

import android.os.Handler
import android.os.test.TestLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.HandlerExecutor
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.splitscreen.SplitScreen.SplitInvocationListener
import java.util.concurrent.Executor
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class SplitAnimationStatusNotifierTest : ShellTestCase() {

    private lateinit var testLooper: TestLooper
    private lateinit var handler: Handler
    private lateinit var mainExecutor: ShellExecutor
    private lateinit var notifier: SplitAnimationStatusNotifier

    private val listener: SplitInvocationListener = mock<SplitInvocationListener>()
    private val executor = Executor { it.run() }

    @Before
    fun setUp() {
        testLooper = TestLooper()
        handler = Handler(testLooper.looper)
        mainExecutor = HandlerExecutor(handler)
        notifier = SplitAnimationStatusNotifier(mainExecutor)
        notifier.registerSplitAnimationListener(listener, executor)
    }

    @Test
    fun testNotifyTrue_invokesListenerTrue() {
        // Default state has null listener and executor
        val nullNotifier = SplitAnimationStatusNotifier(mainExecutor)
        nullNotifier.notifySplitAnimationStatus(true) // Should not crash

        notifier.notifySplitAnimationStatus(true)
        verify(listener).onSplitAnimationInvoked(true)
    }

    @Test
    fun testNotifyFalse_invokesListenerFalse() {
        // Default state has null listener and executor
        val nullNotifier = SplitAnimationStatusNotifier(mainExecutor)
        nullNotifier.notifySplitAnimationStatus(false) // Should not crash

        notifier.notifySplitAnimationStatus(false)
        verify(listener).onSplitAnimationInvoked(false)
    }

    @Test
    fun testNotifyTrueThenTimeout_resetsStatusToFalse() {
        notifier.notifySplitAnimationStatus(true)
        verify(listener).onSplitAnimationInvoked(true)
        clearInvocations(listener)

        // Verify it does not timeout immediately
        testLooper.dispatchAll()
        verify(listener, never()).onSplitAnimationInvoked(false)

        // Advance time past timeout (3000ms) to trigger it
        testLooper.moveTimeForward(3000)
        testLooper.dispatchAll()
        verify(listener).onSplitAnimationInvoked(false)
    }

    @Test
    fun testNotifyTrueThenFalse_cancelsTimeout() {
        notifier.notifySplitAnimationStatus(true)
        verify(listener).onSplitAnimationInvoked(true)
        clearInvocations(listener)

        // Complete animation normally before timeout
        notifier.notifySplitAnimationStatus(false)
        verify(listener).onSplitAnimationInvoked(false)
        clearInvocations(listener)

        // Advance time past timeout and verify no duplicate false call
        testLooper.moveTimeForward(3000)
        testLooper.dispatchAll()
        verify(listener, never()).onSplitAnimationInvoked(false)
    }
}
