/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.integration.compose.agenticon

import android.content.Intent
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.createPendingIntent
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.activityStarter
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verify
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@EnableFlags(StatusBarAgentIcon.FLAG_NAME)
@SystemUiIntegrationTest
class AgentIconSceneTest : AgentIconTestBase() {

    @Test
    fun visibleInLockScreenStatusBar() = kosmos.runTest {
        setupAgentIconContent(initialScene = Scenes.Lockscreen)

        // Verify we are on the Lockscreen scene and default icon is shown.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Lockscreen)
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )

        // Send task update
        setAgentTask(state = AgentTaskStateModel(icon = customStateIcon, clickAction = null))

        // verify we are still on the Lockscreen scene, and new icon is shown.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Lockscreen)
        assertAtLeastOneNodeIsDisplayed(requireNotNull(customStateIcon.contentDescription))
    }

    @Test
    fun visibleInQqsHeader_duringActiveTask() = kosmos.runTest {
        setupAgentIconContent(initialScene = Scenes.Shade)

        // Verify we are on the Shade scene and default icon is shown.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Shade)
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )

        // Send task update
        setAgentTask(state = AgentTaskStateModel(icon = customStateIcon, clickAction = null))

        // Verify new icon is shown in the QQS / Shade status bar header.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Shade)
        assertAtLeastOneNodeIsDisplayed(requireNotNull(customStateIcon.contentDescription))
    }

    @Test
    fun visibleInQsHeader_duringActiveTask() = kosmos.runTest {
        setupAgentIconContent(initialScene = Scenes.QuickSettings)

        // Verify we are on the QuickSettings scene and default icon is shown.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.QuickSettings)
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )

        // Send task update and verify icon is shown in the Quick Settings header.
        setAgentTask(state = AgentTaskStateModel(icon = customStateIcon, clickAction = null))
        assertAtLeastOneNodeIsDisplayed(requireNotNull(customStateIcon.contentDescription))
    }

    @Test
    fun interactionInShadeHeader() = kosmos.runTest { verifyAgentIconClickInScene(Scenes.Shade) }

    @Test
    fun interactionInQsHeader() = kosmos.runTest {
        verifyAgentIconClickInScene(Scenes.QuickSettings)
    }

    @Test
    fun clearAgentTask_revertsToDefaultIcon() = kosmos.runTest {
        setupAgentIconContent(initialScene = Scenes.Shade)

        setAgentTask(state = AgentTaskStateModel(icon = customStateIcon, clickAction = null))

        // Verify custom icon is shown and default icon is replaced.
        assertAtLeastOneNodeIsDisplayed(requireNotNull(customStateIcon.contentDescription))
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertDoesNotExist()

        // Clear agent task.
        clearAgentTask()

        // Verify custom icon is removed and default icon is restored in the Shade header.
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
            .assertDoesNotExist()
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )
    }

    private suspend fun Kosmos.verifyAgentIconClickInScene(scene: SceneKey) {
        setupAgentIconContent(initialScene = scene)

        val pendingIntent = createPendingIntent(context)
        whenever(
                activityStarter.postStartActivityDismissingKeyguard(
                    eq(pendingIntent),
                    anyOrNull<Intent>(),
                )
            )
            .thenAnswer { sceneInteractor.changeScene(Scenes.Gone, "agent_icon_clicked") }

        setAgentTask(
            state = AgentTaskStateModel(icon = customStateIcon, clickAction = pendingIntent)
        )

        // Verify we are on the expected scene.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(scene)

        // Verify icon is shown in the scene header.
        assertAtLeastOneNodeIsDisplayed(requireNotNull(customStateIcon.contentDescription))

        // Click the agent icon in the scene header.
        composeTestRule
            .onNode(
                hasContentDescription(
                    requireNotNull(customStateIcon.contentDescription),
                    substring = true,
                ) and hasAnyAncestor(hasTestTag(scene.testTag)),
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
            .performTouchInput { click() }
        runCurrentAndIdle()

        // Verify the mocked callback/ActivityStarter was triggered with the pending intent.
        verify(activityStarter)
            .postStartActivityDismissingKeyguard(eq(pendingIntent), anyOrNull<Intent>())

        // Verify scene transitioned to Gone.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Gone)
    }
}
