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

package com.android.systemui.dreams.domain.interactor

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DREAM_OCCLUSION_REFACTOR
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.promptRepository
import com.android.systemui.biometrics.domain.interactor.FingerprintPropertyInteractor
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.broadcast.broadcastSender
import com.android.systemui.dreams.shared.model.OcclusionReason
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.keyguardRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.testKosmos
import com.android.systemui.util.Assert
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_DREAM_OCCLUSION_REFACTOR)
@EnableSceneContainer
class DreamOcclusionInteractorTest : SysuiTestCase() {
    private val kosmos =
        testKosmos().useUnconfinedTestDispatcher().apply {
            broadcastSender = mock<BroadcastSender>()
            val fingerprintPropertyInteractorMock =
                mock<FingerprintPropertyInteractor>().apply {
                    whenever(isUdfps).thenReturn(MutableStateFlow(false))
                    whenever(isSideFps).thenReturn(MutableStateFlow(false))
                }
            set("fingerprintPropertyInteractor", fingerprintPropertyInteractorMock)
        }

    private val Kosmos.underTest by Kosmos.Fixture { dreamOcclusionInteractor }

    private lateinit var hydrationJob: Job

    @Before
    fun setUp() {
        hydrationJob = kosmos.backgroundScope.launch { kosmos.underTest.hydrateOcclusionReasons() }
        onTeardown { hydrationJob.cancel() }

        // Start idle on the dream scene
        kosmos.setSceneTransition(Idle(Scenes.Dream))
        // Default dreaming to true for occlusion tests
        kosmos.keyguardRepository.setDreaming(true)
    }

    @Test
    fun isOccluded_bouncerShowing_true() =
        kosmos.runTest {
            val occlusionReasons by collectLastValue(underTest.occlusionReasons)
            assertThat(occlusionReasons).isEmpty()

            setSceneTransition(Idle(Scenes.Dream, setOf(Overlays.Bouncer)))

            assertThat(occlusionReasons).containsExactly(OcclusionReason.OVERLAY_OVER_DREAM)
        }

    @Test
    fun isOccluded_communalShowing_true() =
        kosmos.runTest {
            val occlusionReasons by collectLastValue(underTest.occlusionReasons)
            setSceneTransition(Idle(Scenes.Dream))
            assertThat(occlusionReasons).isEmpty()

            setSceneTransition(Idle(Scenes.Communal))
            assertThat(occlusionReasons).containsExactly(OcclusionReason.NON_DREAM_SCENE)
        }

    @Test
    fun isOccluded_nonDreamSceneButNotDreaming_false() =
        kosmos.runTest {
            val occlusionReasons by collectLastValue(underTest.occlusionReasons)
            // Simulate the dream startup phase: not dreaming yet, scene is not Scenes.Dream
            kosmos.keyguardRepository.setDreaming(false)
            setSceneTransition(Idle(Scenes.Communal))

            // Verification: Dream should not report as occluded/obscured
            assertThat(occlusionReasons).isEmpty()
        }

    @Test
    fun isOccluded_promptCredentialShowing_true() =
        kosmos.runTest {
            val occlusionReasons by collectLastValue(underTest.occlusionReasons)
            assertThat(occlusionReasons).isEmpty()

            promptRepository.setIsShowing(true)
            assertThat(occlusionReasons).containsExactly(OcclusionReason.BIOMETRIC_PROMPT)
        }

    @Test
    fun isOccluded_dreamSwitcherDialogShowing_true() =
        kosmos.runTest {
            val occlusionReasons by collectLastValue(underTest.occlusionReasons)
            assertThat(occlusionReasons).isEmpty()

            underTest.setDreamSwitcherDialogShowing(true)
            assertThat(occlusionReasons).containsExactly(OcclusionReason.DREAM_SWITCHER_DIALOG)
        }

    @Test
    fun unocclude_closesSystemDialogs() =
        kosmos.runTest {
            verify(broadcastSender, never()).closeSystemDialogs()

            Assert.runWithCurrentThreadAsMainThread { underTest.unocclude("test") }

            verify(broadcastSender).closeSystemDialogs()
        }

    @Test
    fun hydrateOcclusionReasons_multipleSubscribers_workerRunsUntilLastCancels() =
        kosmos.runTest {
            hydrationJob.cancel()

            val reasons by collectLastValue(underTest.occlusionReasons)

            // Start subscriber 1
            val job1 = backgroundScope.launch { underTest.hydrateOcclusionReasons() }

            // Verify worker started
            promptRepository.setIsShowing(true)
            assertThat(reasons).containsExactly(OcclusionReason.BIOMETRIC_PROMPT)

            // Start subscriber 2
            val job2 = backgroundScope.launch { underTest.hydrateOcclusionReasons() }
            kosmos.runCurrent()

            // Cancel subscriber 1
            job1.cancel()

            // Verify worker STILL RUNS
            promptRepository.setIsShowing(false)
            assertThat(reasons).isEmpty()

            // Cancel subscriber 2
            job2.cancel()

            // Verify worker STOPPED and state reset
            promptRepository.setIsShowing(true)
            assertThat(reasons).isEmpty() // Should still be empty because worker is dead
        }
}
