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

package com.android.systemui.dreams

import android.testing.TestableLooper
import android.testing.TestableLooper.RunWithLooper
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.dreams.domain.interactor.dreamOverlayInteractor
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.InstantTaskExecutorRule
import com.android.systemui.navigationbar.gestural.data.gestureRepository
import com.android.systemui.testKosmos
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.mockito.whenever
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class SysUiDreamOverlayServiceTest : SysuiTestCase() {

    @JvmField @Rule val instantTaskExecutor = InstantTaskExecutorRule()

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private lateinit var testableLooper: TestableLooper
    private val executor = FakeExecutor(FakeSystemClock())
    private lateinit var service: SysUiDreamOverlayService

    private val wakeGestureMonitor = mock(WakeGestureMonitor::class.java)
    private val dreamOverlayCallbackController = mock(DreamOverlayCallbackController::class.java)
    private val dreamOverlayStateController = mock(DreamOverlayStateController::class.java)

    @Before
    @Suppress("DEPRECATION")
    fun setUp() {
        testableLooper = TestableLooper.get(this)
        whenever(wakeGestureMonitor.wakeUpDetected).thenReturn(emptyFlow())
        service =
            spy(
                SysUiDreamOverlayService(
                    context = context,
                    executor = executor,
                    dreamOverlayInteractor = kosmos.dreamOverlayInteractor,
                    dreamOverlayCallbackController = dreamOverlayCallbackController,
                    wakeGestureMonitor = wakeGestureMonitor,
                    dreamOverlayStateController = dreamOverlayStateController,
                )
            )
        // Stub out the framework's internal isDreamInPreviewMode to avoid IPC crashes in pure unit
        // tests
        doReturn(false).whenever(service).isDreamInPreviewMode
        doReturn(true).whenever(service).shouldShowComplications()
    }

    @Test
    fun testLifecycle_initiallyCreated() {
        assertThat(service.lifecycle.currentState).isEqualTo(Lifecycle.State.INITIALIZED)
    }

    @Test
    fun testLifecycle_onStartDream_resumedWhenDreaming() = kosmos.runTest {
        service.onCreate()
        kosmos.fakeKeyguardRepository.setDreaming(true)
        service.onStartDream(WindowManager.LayoutParams())
        testableLooper.processAllMessages()

        assertThat(service.lifecycle.currentState).isEqualTo(Lifecycle.State.RESUMED)
    }

    @Test
    fun testLifecycle_onStartDream_startedWhenNotDreaming() = kosmos.runTest {
        service.onCreate()
        kosmos.fakeKeyguardRepository.setDreaming(false)
        service.onStartDream(WindowManager.LayoutParams())
        testableLooper.processAllMessages()

        assertThat(service.lifecycle.currentState).isEqualTo(Lifecycle.State.STARTED)
    }

    @Test
    fun testLifecycle_onEndDream_transitionsToCreated() = kosmos.runTest {
        service.onCreate()
        kosmos.fakeKeyguardRepository.setDreaming(true)
        service.onStartDream(WindowManager.LayoutParams())
        testableLooper.processAllMessages()
        service.onEndDream()
        testableLooper.processAllMessages()

        assertThat(service.lifecycle.currentState).isEqualTo(Lifecycle.State.CREATED)
    }

    @Test
    fun testServiceCallbacks_doNotCrash() = kosmos.runTest {
        service.onCreate()
        service.onStartDream(WindowManager.LayoutParams())
        testableLooper.processAllMessages()
        service.onEndDream()
        service.onWakeRequested()
        service.onWakeUp()
        service.onComeToFront()
        service.triggerDreamSwitcherDialog()
        service.onDestroy()
    }

    @Test
    fun testLifecycle_onDestroy_transitionsToDestroyed() {
        service.onCreate()
        service.onDestroy()
        assertThat(service.lifecycle.currentState).isEqualTo(Lifecycle.State.DESTROYED)
    }

    @Test
    fun testOnStartDream_startsGestureBlocking() = kosmos.runTest {
        service.onCreate()
        kosmos.fakeKeyguardRepository.setDreaming(true)
        service.onStartDream(WindowManager.LayoutParams())
        testableLooper.processAllMessages()

        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).hasSize(1)
    }

    @Test
    fun testOnEndDream_stopsGestureBlocking() = kosmos.runTest {
        service.onCreate()
        kosmos.fakeKeyguardRepository.setDreaming(true)
        service.onStartDream(WindowManager.LayoutParams())
        testableLooper.processAllMessages()
        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).hasSize(1)

        service.onEndDream()
        testableLooper.processAllMessages()

        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).isEmpty()
    }

    @Test
    fun testOnStartDream_setsStateAndNotifiesController() = kosmos.runTest {
        service.onCreate()
        service.onStartDream(WindowManager.LayoutParams())
        testableLooper.processAllMessages()

        verify(this@SysUiDreamOverlayServiceTest.dreamOverlayStateController)
            .shouldShowComplications = true
        verify(dreamOverlayCallbackController).onStartDream()
    }

    @Test
    fun testOnWakeUp_notifiesController() = kosmos.runTest {
        service.onCreate()
        service.onWakeUp()
        verify(dreamOverlayCallbackController).onWakeUp()
    }
}
