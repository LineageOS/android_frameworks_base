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

package com.android.systemui.agenticon.data.repository

import android.R
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.Icon
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.repository.userRepository
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class IconSceneRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { iconSceneRepository }

    private val Kosmos.icon by Kosmos.Fixture {
        UntrustedIconModel(
            Icon.createWithResource("android", R.drawable.ic_menu_add),
            "Add Icon",
            FAKE_PACKAGE,
        )
    }

    private val Kosmos.fakeClickAction by Kosmos.Fixture {
        PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
    }

    @Test
    fun setToTaskIcon_setsCorrectly() = kosmos.runTest {
        val state =
            AgentTaskStateModel(
                icon = icon,
                clickAction = fakeClickAction,
                shouldLoopAnimation = true,
            )

        underTest.setToTaskIcon(state)

        assertThat(underTest.icon).isEqualTo(icon)
        assertThat(underTest.clickIntent).isEqualTo(fakeClickAction)
        assertThat(underTest.shouldLoopAnimation).isTrue()
        assertThat(underTest.shouldPlayAnimation).isTrue()
        assertThat(underTest.isShowingDefaultState).isFalse()
        assertThat(underTest.iconAnimatedAtLeastOnce).isFalse()
    }

    @Test
    fun setToDefaultIcon_setsCorrectly() = kosmos.runTest {
        val defaultState =
            AgentDefaultStateModel(
                packageName = FAKE_PACKAGE,
                userId = userRepository.getSelectedUserInfo().id,
                icon = icon,
                clickAction = fakeClickAction,
            )

        underTest.setToDefaultIcon(defaultState)

        assertThat(underTest.icon).isEqualTo(icon)
        assertThat(underTest.clickIntent).isEqualTo(fakeClickAction)
        assertThat(underTest.shouldLoopAnimation).isFalse()
        assertThat(underTest.shouldPlayAnimation).isFalse()
        assertThat(underTest.isShowingDefaultState).isTrue()
        assertThat(underTest.iconAnimatedAtLeastOnce).isFalse()
    }

    @Test
    fun clearIcon_clearsValues() = kosmos.runTest {
        val state =
            AgentTaskStateModel(
                icon = icon,
                clickAction = fakeClickAction,
                shouldLoopAnimation = true,
            )

        underTest.setToTaskIcon(state)
        assertThat(underTest.icon).isEqualTo(icon)
        assertThat(underTest.clickIntent).isEqualTo(fakeClickAction)
        assertThat(underTest.shouldLoopAnimation).isTrue()
        assertThat(underTest.shouldPlayAnimation).isTrue()

        underTest.clearIcon()

        assertThat(underTest.icon).isNull()
        assertThat(underTest.clickIntent).isNull()
        assertThat(underTest.shouldLoopAnimation).isNull()
        assertThat(underTest.shouldPlayAnimation).isNull()
    }

    @Test
    fun clearIcon_resetsHasAnimatedOnceToFalse() = kosmos.runTest {
        underTest.iconAnimatedAtLeastOnce = true

        underTest.clearIcon()

        assertThat(underTest.iconAnimatedAtLeastOnce).isFalse()
    }

    @Test
    fun updateAgentIconBounds_addsNewBounds() = kosmos.runTest {
        val bounds = Rect(0, 0, 100, 100)

        underTest.updateAgentIconBounds(displayId = 0, bounds = bounds)

        assertThat(underTest.iconBounds).isEqualTo(mapOf(0 to bounds))
    }

    @Test
    fun updateAgentIconBounds_updatesExistingBounds() = kosmos.runTest {
        val initialBounds = Rect(0, 0, 100, 100)
        val updatedBounds = Rect(10, 20, 30, 40)
        underTest.updateAgentIconBounds(displayId = 0, bounds = initialBounds)

        underTest.updateAgentIconBounds(displayId = 0, bounds = updatedBounds)

        assertThat(underTest.iconBounds).isEqualTo(mapOf(0 to updatedBounds))
    }

    @Test
    fun updateAgentIconBounds_multipleDisplays() = kosmos.runTest {
        val primaryBounds = Rect(0, 0, 100, 100)
        val secondaryBounds = Rect(200, 200, 300, 300)

        underTest.updateAgentIconBounds(displayId = 0, bounds = primaryBounds)
        underTest.updateAgentIconBounds(displayId = 2, bounds = secondaryBounds)

        assertThat(underTest.iconBounds).isEqualTo(mapOf(0 to primaryBounds, 2 to secondaryBounds))
    }

    @Test
    fun updateAgentIconBounds_nullBounds_removesDisplay() = kosmos.runTest {
        val primaryBounds = Rect(0, 0, 100, 100)
        val secondaryBounds = Rect(200, 200, 300, 300)
        underTest.updateAgentIconBounds(displayId = 0, bounds = primaryBounds)
        underTest.updateAgentIconBounds(displayId = 2, bounds = secondaryBounds)

        underTest.updateAgentIconBounds(displayId = 0, bounds = null)

        assertThat(underTest.iconBounds).isEqualTo(mapOf(2 to secondaryBounds))
    }

    @Test
    fun updateAgentIconBounds_nullBoundsForNonExistentDisplay_doesNothing() = kosmos.runTest {
        val primaryBounds = Rect(0, 0, 100, 100)
        underTest.updateAgentIconBounds(displayId = 0, bounds = primaryBounds)

        underTest.updateAgentIconBounds(displayId = 2, bounds = null)

        assertThat(underTest.iconBounds).isEqualTo(mapOf(0 to primaryBounds))
    }

    @Test
    fun clearAnimatedOnce_newTaskIcon_resetsHasAnimatedAtLeastOnceFalse() = kosmos.runTest {
        underTest.iconAnimatedAtLeastOnce = true

        val state =
            AgentTaskStateModel(
                icon = icon,
                clickAction = fakeClickAction,
                shouldLoopAnimation = true,
            )
        underTest.setToTaskIcon(state)
        assertThat(underTest.iconAnimatedAtLeastOnce).isFalse()
    }

    @Test
    fun clearAnimatedOnce_newDefaultIcon_resetsHasAnimatedAtLeastOnceFalse() = kosmos.runTest {
        underTest.iconAnimatedAtLeastOnce = true

        val defaultState =
            AgentDefaultStateModel(
                packageName = FAKE_PACKAGE,
                userId = userRepository.getSelectedUserInfo().id,
                icon = icon,
                clickAction = fakeClickAction,
            )
        underTest.setToDefaultIcon(defaultState)
        assertThat(underTest.iconAnimatedAtLeastOnce).isFalse()
    }

    @Test
    fun setToTaskIcon_multipleStates_processedSequentially() = kosmos.runTest {
        val stateA = AgentTaskStateModel(icon, fakeClickAction)
        val stateB = AgentTaskStateModel(icon, fakeClickAction)

        val deferredA = testScope.async { underTest.setToTaskIcon(stateA) }
        runCurrent()
        assertThat(deferredA.isCompleted).isTrue() // A is set immediately

        val deferredB = testScope.async { underTest.setToTaskIcon(stateB) }
        runCurrent()
        assertThat(deferredB.isCompleted).isFalse() // B is buffered in channel

        // Finish animation A
        underTest.onStateIconAnimationFinished(stateA.icon)
        runCurrent()
        assertThat(deferredB.isCompleted).isTrue() // B is now popped and set
    }

    @Test
    fun setToTaskIcon_animatedState_animationTimesOut() = kosmos.runTest {
        val stateA = AgentTaskStateModel(icon, fakeClickAction)
        val stateB = AgentTaskStateModel(icon, fakeClickAction)

        val deferredA = testScope.async { underTest.setToTaskIcon(stateA) }
        runCurrent()
        assertThat(deferredA.isCompleted).isTrue() // A is set immediately

        val deferredB = testScope.async { underTest.setToTaskIcon(stateB) }
        runCurrent()
        assertThat(deferredB.isCompleted).isFalse() // B is buffered in channel

        // Wait for 2.9 seconds
        advanceTimeBy(2.seconds + 900.milliseconds)
        runCurrent()
        assertThat(deferredB.isCompleted).isFalse()

        // Wait 100ms more (reaches 3 seconds safety timeout)
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertThat(deferredB.isCompleted).isTrue() // B is now popped and set due to timeout
    }

    @Test
    fun clearIconQueue_cancelsAllAndDrains() = kosmos.runTest {
        val stateA = AgentTaskStateModel(icon, fakeClickAction)
        val stateB = AgentTaskStateModel(icon, fakeClickAction)
        val stateC = AgentTaskStateModel(icon, fakeClickAction)

        val deferredA = testScope.async { underTest.setToTaskIcon(stateA) }
        runCurrent()
        assertThat(deferredA.isCompleted).isTrue() // A is set immediately

        val deferredB = testScope.async { underTest.setToTaskIcon(stateB) }
        val deferredC = testScope.async { underTest.setToTaskIcon(stateC) }
        runCurrent()
        assertThat(deferredB.isCompleted).isFalse() // Buffered
        assertThat(deferredC.isCompleted).isFalse() // Buffered

        // Clear queue
        underTest.clearIconQueue()
        runCurrent()

        // B and C should be completed immediately as cancelled
        assertThat(deferredB.isCompleted).isTrue()
        assertThat(deferredC.isCompleted).isTrue()

        val resB = deferredB.await() as SetAgentTaskResultModel.Outcome
        val resC = deferredC.await() as SetAgentTaskResultModel.Outcome

        assertThat(resB.wasStateChanged).isFalse()
        assertThat(resC.wasStateChanged).isFalse()
    }

    // This test is meant to fail with high probability if accessing the map (with the current
    // methods) could trigger a ConcurrentModificationException.
    @Test
    fun iconBounds_protectedAgainstCME() = kosmos.runTest {
        val underTest = kosmos.underTest
        underTest.updateAgentIconBounds(0, Rect())
        underTest.updateAgentIconBounds(1, Rect())
        val cmeThrown = AtomicBoolean(false)

        val jobs =
            List(100) { index ->
                val display = index * 100
                // Use default dispatcher to have true concurrency. All jobs are joined in the test
                // scope
                testScope.launch(Dispatchers.Default) {
                    try {
                        if (index % 2 == 0) {
                            underTest.iconBounds
                        } else {
                            repeat(100) { underTest.updateAgentIconBounds(display + it, Rect()) }
                        }
                    } catch (_: ConcurrentModificationException) {
                        cmeThrown.set(true)
                    }
                }
            }

        jobs.joinAll()
        assertThat(cmeThrown.get()).isFalse()
    }

    @Test
    fun setToTaskIcon_queueNeverProcessed_timesOutAfterConfiguredTimeout() = kosmos.runTest {
        // Unstarted repository so queue is not consumed
        val unstartedRepo = unstartedIconSceneRepository
        val state = AgentTaskStateModel(icon, fakeClickAction)
        val deferred = testScope.async { unstartedRepo.setToTaskIcon(state) }
        runCurrent()
        assertThat(deferred.isCompleted).isFalse()

        // Advance time by timeout - 1s
        advanceTimeBy(AgentIconConfig.Icon.timeout - 1.seconds)
        runCurrent()
        assertThat(deferred.isCompleted).isFalse()

        // Advance remaining time
        advanceTimeBy(1.seconds)
        runCurrent()
        assertThat(deferred.isCompleted).isTrue()

        val result = deferred.await() as SetAgentTaskResultModel.Outcome
        assertThat(result.wasStateChanged).isFalse()
        assertThat(result.wasEventShown).isFalse()
    }

    companion object {
        private const val FAKE_PACKAGE = "fake.pkg"
    }
}
