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

import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.testing.TestLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.dreams.domain.interactor.dreamOverlayInteractor
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.navigationbar.gestural.data.gestureRepository
import com.android.systemui.testKosmos
import com.android.systemui.util.Assert
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SysUiDreamOverlayDelegateTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val layoutParams = WindowManager.LayoutParams()

    private val Kosmos.lifecycleOwner by Fixture {
        FakeDreamOverlayLifecycleOwner(
            TestLifecycleOwner(
                initialState = Lifecycle.State.INITIALIZED,
                coroutineDispatcher = testDispatcher,
            )
        )
    }

    private val Kosmos.underTest by Fixture {
        SysUiDreamOverlayDelegate(
            dreamOverlayInteractor = dreamOverlayInteractor,
            dreamOverlayCallbackController = dreamOverlayCallbackController,
            wakeGestureMonitor = wakeGestureMonitor,
            dreamOverlayStateController = dreamOverlayStateController,
            lifecycleOwner = lifecycleOwner,
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(kosmos.testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun lifecycle_beforeOnCreate_isInitialized() = kosmos.runTest {
        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.INITIALIZED)
    }

    @Test
    fun lifecycle_onStartDream_resumedWhenDreaming() = kosmos.runTest {
        underTest.onCreate()
        fakeKeyguardRepository.setDreaming(true)

        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )

        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.RESUMED)
    }

    @Test
    fun lifecycle_onStartDream_startedWhenNotDreaming() = kosmos.runTest {
        underTest.onCreate()
        fakeKeyguardRepository.setDreaming(false)

        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )

        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.STARTED)
    }

    @Test
    fun lifecycle_onEndDream_transitionsToCreated() = kosmos.runTest {
        underTest.onCreate()
        fakeKeyguardRepository.setDreaming(true)
        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )

        underTest.onEndDream()

        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.CREATED)
    }

    @Test
    fun serviceCallbacks_executeWithoutCrashing() = kosmos.runTest {
        underTest.onCreate()
        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )
        underTest.onEndDream()
        underTest.onWakeRequested()
        underTest.onWakeUp()
        Assert.runWithCurrentThreadAsMainThread { underTest.onComeToFront() }
        underTest.triggerDreamSwitcherDialog()
        underTest.onDestroy()
    }

    @Test
    fun lifecycle_onDestroy_transitionsToDestroyed() = kosmos.runTest {
        underTest.onCreate()

        underTest.onDestroy()

        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.DESTROYED)
    }

    @Test
    fun onStartDream_startsGestureBlocking() = kosmos.runTest {
        underTest.onCreate()
        fakeKeyguardRepository.setDreaming(true)

        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )

        assertThat(gestureRepository.gestureBlockedMatchers.value).hasSize(1)
    }

    @Test
    fun onEndDream_stopsGestureBlocking() = kosmos.runTest {
        underTest.onCreate()
        fakeKeyguardRepository.setDreaming(true)
        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )

        underTest.onEndDream()

        assertThat(gestureRepository.gestureBlockedMatchers.value).isEmpty()
    }

    @Test
    fun onStartDream_setsStateAndNotifiesController() = kosmos.runTest {
        underTest.onCreate()

        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )

        assertThat(dreamOverlayStateController.shouldShowComplications).isTrue()
        assertThat(dreamOverlayCallbackController.isDreaming).isTrue()
    }

    @Test
    fun onWakeUp_notifiesController() = kosmos.runTest {
        underTest.onCreate()
        underTest.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = false,
            shouldShowComplications = true,
        )
        assertThat(dreamOverlayCallbackController.isDreaming).isTrue()

        underTest.onWakeUp()

        assertThat(dreamOverlayCallbackController.isDreaming).isFalse()
    }
}
