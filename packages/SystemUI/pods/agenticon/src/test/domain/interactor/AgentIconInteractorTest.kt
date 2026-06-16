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

package com.android.systemui.agenticon.domain.interactor

import android.agenticon.AgentTaskEvent
import android.agenticon.AgentTaskState
import android.agenticon.AgentTaskUpdate
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { realAgentIconInteractor }

    private val fakeClickAction by lazy {
        PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_flagOff_doesNotUpdate() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val state = AgentTaskState.Builder(icon, "Add Icon", fakeClickAction).build()
            val update = AgentTaskUpdate.Builder().setAgentTaskState(state).build()

            underTest.setAgentTask(update)

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(iconSceneRepository.icon).isNull()
            assertThat(whisperSceneRepository.text).isNull()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesStateRepositoryAndTransitionsScene() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val state = AgentTaskState.Builder(icon, "Add Icon", fakeClickAction).build()
            val update = AgentTaskUpdate.Builder().setAgentTaskState(state).build()

            underTest.setAgentTask(update)

            assertThat(kosmos.iconSceneRepository.icon?.contentDescription).isEqualTo("Add Icon")
            assertThat(kosmos.iconSceneRepository.clickIntent).isEqualTo(fakeClickAction)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesEventRepositoryAndTransitionsScene() =
        kosmos.runTest {
            val event = AgentTaskEvent.Builder("Event Text", fakeClickAction).build()
            val update = AgentTaskUpdate.Builder().setAgentTaskEvent(event).build()

            underTest.setAgentTask(update)

            assertThat(kosmos.whisperSceneRepository.text).isEqualTo("Event Text")
            assertThat(kosmos.whisperSceneRepository.background).isNull()
            assertThat(kosmos.whisperSceneRepository.clickIntent).isEqualTo(fakeClickAction)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withWhisperBackground_updatesBackgroundRepository() =
        kosmos.runTest {
            val bgIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_edit)
            val event =
                AgentTaskEvent.Builder("Event Text", fakeClickAction)
                    .setTextBackground(bgIcon)
                    .build()
            val update = AgentTaskUpdate.Builder().setAgentTaskEvent(event).build()

            underTest.setAgentTask(update)

            assertThat(kosmos.whisperSceneRepository.background?.icon).isEqualTo(bgIcon)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withBothStateAndEvent_transitionsToWhisper() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val state = AgentTaskState.Builder(icon, "Add Icon", fakeClickAction).build()
            val event = AgentTaskEvent.Builder("Event Text", fakeClickAction).build()
            val update =
                AgentTaskUpdate.Builder().setAgentTaskState(state).setAgentTaskEvent(event).build()

            underTest.setAgentTask(update)
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun clearAgentTask_resetsRepositoriesAndTransitionsSceneToGone() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val state = AgentTaskState.Builder(icon, "Add Icon", fakeClickAction).build()
            val update = AgentTaskUpdate.Builder().setAgentTaskState(state).build()

            underTest.setAgentTask(update)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

            underTest.clearAgentTask()

            assertThat(kosmos.iconSceneRepository.icon).isNull()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithWhisper_returnsToIconSceneAfter5Seconds() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val state = AgentTaskState.Builder(icon, "Add Icon", fakeClickAction).build()
            val event = AgentTaskEvent.Builder("Event Text", fakeClickAction).build()
            val update =
                AgentTaskUpdate.Builder().setAgentTaskState(state).setAgentTaskEvent(event).build()

            underTest.setAgentTask(update)
            runCurrent()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            advanceTimeBy(4.seconds)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            advanceTimeBy(1.seconds)
            runCurrent()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        }
}
