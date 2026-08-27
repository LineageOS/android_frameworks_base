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
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.repository.userRepository
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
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
            userRepository.getSelectedUserInfo().id,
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
    fun onStateIconAnimationFinished_invokesCallback() = kosmos.runTest {
        var finished = false

        underTest.setToTaskIcon(AgentTaskStateModel(icon, fakeClickAction)) { finished = true }
        underTest.onStateIconAnimationFinished(icon)

        assertThat(finished).isTrue()
        assertThat(underTest.iconAnimatedAtLeastOnce).isTrue()
        assertThat(underTest.onCurrentAnimationFinished).isNull()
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
    fun getOrSetAnimationStartTime_returnsSameTimestampOnSubsequentCalls() = kosmos.runTest {
        val firstTime = underTest.getOrSetAnimationStartTime()
        val secondTime = underTest.getOrSetAnimationStartTime()

        assertThat(firstTime).isEqualTo(secondTime)
    }

    @Test
    fun getOrSetAnimationStartTime_recordsTimeFromTimeSource() = kosmos.runTest {
        val startTime = underTest.getOrSetAnimationStartTime()
        assertThat(startTime.elapsedNow()).isEqualTo(0.seconds)

        advanceTimeBy(10_000)
        assertThat(startTime.elapsedNow()).isEqualTo(10.seconds)
        assertThat(underTest.getOrSetAnimationStartTime()).isEqualTo(startTime)
    }

    @Test
    fun setToTaskIcon_resetsAnimationStartTime() = kosmos.runTest {
        underTest.getOrSetAnimationStartTime()
        assertThat(underTest.animationStartedAt).isNotNull()

        val state = AgentTaskStateModel(icon = icon, clickAction = fakeClickAction)
        underTest.setToTaskIcon(state)

        assertThat(underTest.animationStartedAt).isNull()
    }

    @Test
    fun setToDefaultIcon_resetsAnimationStartTime() = kosmos.runTest {
        underTest.getOrSetAnimationStartTime()
        assertThat(underTest.animationStartedAt).isNotNull()

        val defaultState =
            AgentDefaultStateModel(
                packageName = FAKE_PACKAGE,
                userId = userRepository.getSelectedUserInfo().id,
                icon = icon,
                clickAction = fakeClickAction,
            )
        underTest.setToDefaultIcon(defaultState)

        assertThat(underTest.animationStartedAt).isNull()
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

    companion object {
        private const val FAKE_PACKAGE = "fake.pkg"
    }
}
