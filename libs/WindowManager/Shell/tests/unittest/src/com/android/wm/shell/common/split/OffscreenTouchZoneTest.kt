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

package com.android.wm.shell.common.split

import android.app.ActivityManager
import android.graphics.Rect
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.IWindowSession
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.WindowManagerGlobal
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.dx.mockito.inline.extended.StaticMockitoSession
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.kotlin.whenever
import org.mockito.quality.Strictness

/**
 * Tests for [OffscreenTouchZone].
 *
 * Usage: atest WMShellUnitTests:OffscreenTouchZoneTest
 */
@SmallTest
@TestableLooper.RunWithLooper(setAsMainLooper = true)
@RunWith(AndroidTestingRunner::class)
class OffscreenTouchZoneTest : ShellTestCase() {
    private val createdZones = mutableListOf<OffscreenTouchZone>()
    private lateinit var mockitoSession: StaticMockitoSession
    private lateinit var spyWindowSession: IWindowSession
    private lateinit var rootLeash: SurfaceControl
    private lateinit var taskInfo: ActivityManager.RunningTaskInfo
    private lateinit var clickRunnable: Runnable

    @Before
    fun setUp() {
        val realWindowSession = WindowManagerGlobal.getWindowSession()
        spyWindowSession = spy(realWindowSession)
        mockitoSession =
            ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(WindowManagerGlobal::class.java, Mockito.CALLS_REAL_METHODS)
                .startMocking()
        whenever(WindowManagerGlobal.getWindowSession()).thenReturn(spyWindowSession)

        rootLeash = mock(SurfaceControl::class.java)
        whenever(rootLeash.isValid).thenReturn(true)

        taskInfo =
            TestRunningTaskInfoBuilder().build().apply {
                displayId = DEFAULT_DISPLAY
                configuration.windowConfiguration.bounds.set(Rect(0, 0, 1000, 2000))
            }

        clickRunnable = mock(Runnable::class.java)
    }

    @After
    fun tearDown() {
        SurfaceControl.Transaction().use { transaction ->
            createdZones.forEach { it.release(transaction) }
            transaction.apply()
        }
        createdZones.clear()
        mockitoSession.finishMocking()
    }

    private fun createZone(isTopLeft: Boolean): OffscreenTouchZone {
        return OffscreenTouchZone(isTopLeft, clickRunnable).also { createdZones.add(it) }
    }

    @Test
    fun testIsTopLeft() {
        val zoneTopLeft = createZone(true /* isTopLeft */)
        assertThat(zoneTopLeft.isTopLeft).isTrue()

        val zoneBottomRight = createZone(false /* isTopLeft */)
        assertThat(zoneBottomRight.isTopLeft).isFalse()
    }

    @Test
    fun testInflate_configuresTouchListener_butNoDragListener() {
        val zone = createZone(true /* isTopLeft */)
        zone.inflate(mContext, rootLeash, taskInfo)

        val interceptLayer = zone.mInterceptLayer
        assertThat(interceptLayer).isNotNull()

        // Verify touch listener is registered, but drag listener is null (disabled)
        assertThat(interceptLayer.touchListener).isNotNull()
        assertThat(interceptLayer.dragListener).isNull()
    }

    @Test
    fun testTouchListener_triggersClickRunnable() {
        val zone = createZone(true /* isTopLeft */)
        zone.inflate(mContext, rootLeash, taskInfo)

        val interceptLayer = zone.mInterceptLayer
        val touchListener = interceptLayer.touchListener
        assertThat(touchListener).isNotNull()

        // Simulate a single tap touch sequence
        val downTime = System.currentTimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        val upEvent = MotionEvent.obtain(downTime, downTime + 50, MotionEvent.ACTION_UP, 0f, 0f, 0)

        touchListener!!.onTouch(mock(android.view.View::class.java), downEvent)
        touchListener.onTouch(mock(android.view.View::class.java), upEvent)

        downEvent.recycle()
        upEvent.recycle()

        Mockito.verify(clickRunnable).run()
    }

    @Test
    fun testRelease_disposesInterceptLayer() {
        val zone = createZone(true /* isTopLeft */)
        zone.inflate(mContext, rootLeash, taskInfo)

        val interceptLayer = zone.mInterceptLayer
        assertThat(interceptLayer).isNotNull()

        val mockTransaction = mock(SurfaceControl.Transaction::class.java)
        zone.release(mockTransaction)

        // Verify listeners are nullified
        assertThat(interceptLayer.touchListener).isNull()
        assertThat(interceptLayer.dragListener).isNull()

        // Verify clientToken field is nullified in TouchInterceptLayer
        val clientToken = interceptLayer.tokenForTesting
        assertThat(clientToken).isNull()
    }
}
