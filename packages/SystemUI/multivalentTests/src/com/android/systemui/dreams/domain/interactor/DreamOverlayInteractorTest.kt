/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.dreams.domain.interactor

import android.app.WindowConfiguration
import android.content.ComponentName
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.communal.domain.interactor.communalSceneInteractor
import com.android.systemui.complication.Complication.COMPLICATION_TYPE_TIME
import com.android.systemui.dreams.data.repository.dreamRepository
import com.android.systemui.dreams.dreamOverlayStateController
import com.android.systemui.dreams.shared.model.OcclusionReason
import com.android.systemui.flags.Flags
import com.android.systemui.flags.fake
import com.android.systemui.flags.featureFlagsClassic
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.navigationbar.gestural.data.gestureRepository
import com.android.systemui.navigationbar.gestural.domain.TaskInfo
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class DreamOverlayInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.underTest by Kosmos.Fixture { dreamOverlayInteractor }

    @Before
    fun setup() {
        kosmos.featureFlagsClassic.fake.set(Flags.ALWAYS_SHOW_HOME_CONTROLS_ON_DREAMS, false)
    }

    @Test
    fun testAvailableTypes() = kosmos.runTest {
        val lastValue by collectLastValue(underTest.availableComplicationTypes)

        dreamOverlayStateController.availableComplicationTypes = COMPLICATION_TYPE_TIME

        assertThat(lastValue).isEqualTo(COMPLICATION_TYPE_TIME)
    }

    @Test
    fun testDreamOverlayState_updatesWhenDreamingStateChanges() = kosmos.runTest {
        val overlayState by collectLastValue(underTest.dreamOverlayState)

        kosmos.fakeKeyguardRepository.setDreaming(true)
        assertThat(overlayState?.isDreaming).isTrue()

        kosmos.fakeKeyguardRepository.setDreaming(false)
        assertThat(overlayState?.isDreaming).isFalse()
    }

    @Test
    fun testDreamLifecycleState_resumedWhenDreaming() = kosmos.runTest {
        val lifecycleState by collectLastValue(underTest.dreamLifecycleState)

        kosmos.fakeKeyguardRepository.setDreaming(true)

        assertThat(lifecycleState).isEqualTo(Lifecycle.State.RESUMED)
    }

    @Test
    fun testDreamLifecycleState_startedWhenNotDreaming() = kosmos.runTest {
        val lifecycleState by collectLastValue(underTest.dreamLifecycleState)

        kosmos.fakeKeyguardRepository.setDreaming(false)

        assertThat(lifecycleState).isEqualTo(Lifecycle.State.STARTED)
    }

    @Test
    fun testDreamOverlayState_updatesWhenBouncerOrOcclusionEmits() = kosmos.runTest {
        val overlayState by collectLastValue(underTest.dreamOverlayState)

        // Simulate dream is active
        kosmos.fakeKeyguardRepository.setDreaming(true)
        assertThat(overlayState?.isDreaming).isTrue()
        assertThat(overlayState?.isOccluded).isFalse()

        // Simulate occlusion reasons updated
        kosmos.dreamRepository.setDreamOcclusionReasons(
            setOf(
                OcclusionReason.ALTERNATE_BOUNCER,
                OcclusionReason.OVERLAY_OVER_DREAM,
                OcclusionReason.BIOMETRIC_PROMPT,
                OcclusionReason.DREAM_SWITCHER_DIALOG,
            )
        )
        assertThat(overlayState?.isOccluded).isTrue()
    }

    @Test
    fun testDreamOverlayState_updatesWhenCommunalEmits() = kosmos.runTest {
        val overlayState by collectLastValue(underTest.dreamOverlayState)

        kosmos.communalSceneInteractor.setTransitionState(
            flowOf(ObservableTransitionState.Idle(Scenes.Communal))
        )
        runCurrent()
        assertThat(overlayState?.isOccluded).isTrue()

        kosmos.communalSceneInteractor.setTransitionState(
            flowOf(ObservableTransitionState.Idle(Scenes.Lockscreen))
        )
        runCurrent()
        assertThat(overlayState?.isOccluded).isFalse()
    }

    @Test
    fun testGestureBlocking_addedWhenDreamingAndNotOccluded() = kosmos.runTest {
        kosmos.applicationCoroutineScope.launch {
            underTest.syncGestureBlockingWithDreamState(isPreviewMode = false)
        }
        runCurrent()

        kosmos.dreamRepository.setDreamOcclusionReasons(emptySet())
        kosmos.fakeKeyguardRepository.setDreaming(true)
        runCurrent()

        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).hasSize(1)
        val matcher = kosmos.gestureRepository.gestureBlockedMatchers.value.first()
        val dreamTaskInfo = TaskInfo(mock<ComponentName>(), WindowConfiguration.ACTIVITY_TYPE_DREAM)
        assertThat(matcher.matches(dreamTaskInfo)).isTrue()
    }

    @Test
    fun testGestureBlocking_removedWhenNotDreaming() = kosmos.runTest {
        kosmos.applicationCoroutineScope.launch {
            underTest.syncGestureBlockingWithDreamState(isPreviewMode = false)
        }
        kosmos.fakeKeyguardRepository.setDreaming(true)
        runCurrent()
        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).hasSize(1)

        kosmos.fakeKeyguardRepository.setDreaming(false)
        runCurrent()

        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).isEmpty()
    }

    @Test
    fun testGestureBlocking_removedWhenOccluded() = kosmos.runTest {
        kosmos.applicationCoroutineScope.launch {
            underTest.syncGestureBlockingWithDreamState(isPreviewMode = false)
        }
        kosmos.fakeKeyguardRepository.setDreaming(true)
        runCurrent()
        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).hasSize(1)

        kosmos.dreamRepository.setDreamOcclusionReasons(setOf(OcclusionReason.ALTERNATE_BOUNCER))
        runCurrent()

        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).isEmpty()
    }

    @Test
    fun testDreamActivityGesturesNotBlockedWhenPreview() = kosmos.runTest {
        kosmos.applicationCoroutineScope.launch {
            underTest.syncGestureBlockingWithDreamState(isPreviewMode = true)
        }
        runCurrent()

        kosmos.dreamRepository.setDreamOcclusionReasons(emptySet())
        kosmos.fakeKeyguardRepository.setDreaming(true)
        runCurrent()

        // Gestures should NOT be blocked because it is in preview mode
        assertThat(kosmos.gestureRepository.gestureBlockedMatchers.value).isEmpty()
    }
}
