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

package com.android.systemui.statusbar.notification.headsup

import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.statusbar.IStatusBarService
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class HeadsUpTouchHelperTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    private val headsUpManager = mock(HeadsUpManager::class.java)
    private val headsUpNotificationInteractor = mock(HeadsUpNotificationInteractor::class.java)
    private val statusBarService = mock(IStatusBarService::class.java)
    private val callback = mock(HeadsUpTouchHelper.Callback::class.java)
    private val notificationPanelView =
        mock(HeadsUpTouchHelper.HeadsUpNotificationViewController::class.java)
    private val row = mock(ExpandableNotificationRow::class.java)

    private lateinit var underTest: HeadsUpTouchHelper

    @Before
    fun setUp() {
        whenever(callback.context).thenReturn(mContext)
        whenever(callback.isExpanded).thenReturn(false)
        whenever(callback.getChildAtRawPosition(anyFloat(), anyFloat())).thenReturn(row)
        whenever(row.key).thenReturn("test_key")
        whenever(row.isHeadsUp).thenReturn(true)
        whenever(row.isPinned).thenReturn(true)

        underTest =
            HeadsUpTouchHelper(
                headsUpManager,
                headsUpNotificationInteractor,
                statusBarService,
                callback,
                notificationPanelView,
            )
    }

    @Test
    fun onInterceptTouchEvent_swallowsClickWhenGracePeriodActive() {
        whenever(headsUpManager.shouldSwallowClick("test_key")).thenReturn(true)

        val downEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        underTest.onInterceptTouchEvent(downEvent)

        val upEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 0f, 0f, 0)

        // Click should be swallowed during active grace period
        val intercepted = underTest.onInterceptTouchEvent(upEvent)
        assertThat(intercepted).isTrue()
    }

    @Test
    fun onInterceptTouchEvent_allowsClickWhenGracePeriodInactive() {
        whenever(headsUpManager.shouldSwallowClick("test_key")).thenReturn(false)

        val downEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        underTest.onInterceptTouchEvent(downEvent)

        val upEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 0f, 0f, 0)

        // Click is NOT swallowed when grace period is inactive
        val intercepted = underTest.onInterceptTouchEvent(upEvent)
        assertThat(intercepted).isFalse()
    }

    @Test
    fun onTouchEvent_swallowsClickWhenGracePeriodActive() {
        whenever(headsUpManager.shouldSwallowClick("test_key")).thenReturn(true)

        val downEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        underTest.onInterceptTouchEvent(downEvent)

        val upEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 0f, 0f, 0)

        // Click should be swallowed during active grace period
        val handled = underTest.onTouchEvent(upEvent)
        assertThat(handled).isTrue()
    }

    @Test
    fun onTouchEvent_allowsClickWhenGracePeriodInactive() {
        whenever(headsUpManager.shouldSwallowClick("test_key")).thenReturn(false)

        val downEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        underTest.onInterceptTouchEvent(downEvent)

        val upEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 0f, 0f, 0)

        // Click is NOT swallowed when grace period is inactive
        val handled = underTest.onTouchEvent(upEvent)
        assertThat(handled).isFalse()
    }
}
