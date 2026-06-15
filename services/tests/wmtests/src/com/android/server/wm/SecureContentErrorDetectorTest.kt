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

package com.android.server.wm

import android.content.Context
import android.hardware.display.DisplayManager

import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.Presubmit
import android.view.Display

import com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn
import com.android.internal.R
import java.util.function.BiConsumer
import androidx.test.filters.SmallTest
import android.platform.test.flag.junit.SetFlagsRule
import com.android.server.wm.utils.FakeSystemClock
import com.android.server.wm.utils.ImmediateHandler
import com.android.window.flags.Flags.FLAG_SECURE_CONTENT_FAILURE_UI
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Build/Install/Run:
 * atest WmTests:SecureContentErrorNotificationManagerTest
 */
@SmallTest
@Presubmit
@EnableFlags(FLAG_SECURE_CONTENT_FAILURE_UI)
@RunWith(WindowTestRunner::class)
class SecureContentErrorDetectorTest : WindowTestsBase() {

    private lateinit var displayManager: DisplayManager

    @Rule
    @JvmField
    val setFlagsRule = SetFlagsRule(SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT)

    private val showToast = mock<BiConsumer<Context, Int>>()
    private val clock = FakeSystemClock()

    private lateinit var detector: SecureContentErrorDetector
    private lateinit var task: Task
    private var taskId: Int = 0
    private var displayId: Int = 0

    @Before
    fun setUp() {
        spyOn(mContext)
        doReturn(mContext).whenever(mContext).createDisplayContext(any())

        task = TaskBuilder(mSupervisor).build()
        taskId = task.mTaskId
        displayId = task.displayId
        // Align mock display with real task display
        val display = mock<Display> {
            on { displayId } doReturn displayId
        }
        displayManager = mock<DisplayManager> {
            on { getDisplay(displayId) } doReturn display
        }
        detector = SecureContentErrorDetector(
            mAtm.globalLock,
            mRootWindowContainer,
            displayManager,
            ImmediateHandler.create(),
            mContext,
            showToast,
            clock,
        )
        detector.onSystemReady()
    }

    @Test
    fun testSecureLayer_showsUI() {
        notifyNewSecureLayer(isSecure = true)

        verifyUIShown()
    }

    @Test
    fun testInsecureLayer_doesNotShowUI() {
        notifyNewSecureLayer(isSecure = false)

        verifyNoUIShown()
    }

    @Test
    fun testProtectedLayer_showsUI() {
        notifyNewSecureLayer(isProtected = true)

        verifyUIShown()
    }

    @Test
    fun testSecureLayer_showsUIoften_getsThrottled() {
        notifyNewSecureLayer(isSecure = true)
        verifyUIShown()
        clearInvocations(showToast)

        clock.advanceTime(2000)
        notifyNewSecureLayer(isSecure = true)
        // throttled, only 2 seconds have passed since the last toast
        verifyNoUIShown()

        clock.advanceTime(3000)
        notifyNewSecureLayer(isSecure = true)
        // 5 seconds passed, toast can be shown again
        verifyUIShown()
    }

    private fun verifyUIShown() {
        verify(showToast).accept(anyOrNull<Context>(), eq(R.string.secure_content_cannot_be_displayed))
    }

    private fun verifyNoUIShown() {
        verify(showToast, never()).accept(anyOrNull<Context>(), any<Int>())
    }

    private fun notifyNewSecureLayer(isSecure: Boolean = false, isProtected: Boolean = false) {
        val newLayer = AdbSecureLayer(taskId, 0, isSecure, isProtected)
        detector.onSecureLayersChanged(arrayOf(newLayer))
    }
}
