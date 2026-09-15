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

package com.android.systemui.integration.compose.agenticon

import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.isElement
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.clock.ClockModernization
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockSource
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.swipeUpFromBottom
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

// TODO(b/554728509): Add tests for Screen Whisper dismissal.
@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@EnableFlags(StatusBarAgentIcon.FLAG_NAME, ClockModernization.FLAG_NAME)
@SystemUiIntegrationTest
@OptIn(ExperimentalCoroutinesApi::class)
class WhisperSwipeTest : AgentIconTestBase() {

    @Test
    fun dismissTaskWhisper_swipeLeft_inGoneScene() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Gone)
        assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Gone)

        // Dispatch task update with whisper event.
        setAgentTask(event = newTaskEvent, async = true)

        // Verify whisper is displayed on screen.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()

        // Swipe left on the whisper to trigger dismissal.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).performTouchInput {
            swipeLeft()
        }
        runCurrentAndIdle()

        // Verify whisper is dismissed and icon is displayed.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertDoesNotExist()
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )
    }

    @Test
    fun dismissTaskWhisper_swipeRight_inGoneScene() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Gone)
        assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Gone)

        // Dispatch task update with whisper event.
        setAgentTask(event = newTaskEvent, async = true)

        // Verify whisper is displayed on screen.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()

        // Swipe right on the whisper to trigger dismissal.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).performTouchInput {
            swipeRight()
        }
        runCurrentAndIdle()

        // Verify whisper is dismissed and icon is displayed.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertDoesNotExist()
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )
    }

    @Test
    fun dismissTaskWhisper_accessibilityDismiss_inGoneScene() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Gone)
        assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Gone)

        // Dispatch task update with whisper event.
        setAgentTask(event = newTaskEvent, async = true)

        // Verify whisper is displayed on screen.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()

        // Trigger accessibility dismiss action on the whisper container.
        composeTestRule
            .onNode(isElement(AgentIconStl.Elements.ShortWhisper))
            .performSemanticsAction(SemanticsActions.Dismiss)
        runCurrentAndIdle()

        // Verify whisper is dismissed immediately and default icon is displayed.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertDoesNotExist()
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )
    }

    @Test
    fun taskWhisper_inLockscreenScene_showsIcon_andWhisperTextHidden() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Lockscreen)

        // Verify we are on Lockscreen.
        assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Lockscreen)

        // Dispatch task update with whisper event.
        setAgentTask(event = newTaskEvent, async = true)

        // On Lockscreen, the status bar displays the active state icon, while the whisper text is
        // hidden.
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertDoesNotExist()
    }

    @Test
    fun taskWhisper_inShadeScene_showsIcon_andWhisperTextHidden() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Shade)

        // Verify we are on Shade.
        assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Shade)

        // Dispatch task update with whisper event.
        setAgentTask(event = newTaskEvent, async = true)

        // In Shade header, the active icon is shown and whisper text is hidden.
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertDoesNotExist()
    }

    @Test
    fun taskWhisper_inQuickSettingsScene_showsIcon_andWhisperTextHidden() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.QuickSettings)

        // Verify we are on QuickSettings.
        assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.QuickSettings)

        // Dispatch task update with whisper event.
        setAgentTask(event = newTaskEvent, async = true)

        // In QS header, the active icon is displayed and whisper text is hidden.
        composeTestRule
            .onNode(
                hasContentDescription(
                    requireNotNull(defaultAgentIconState.icon.contentDescription),
                    substring = true,
                ) and hasAnyAncestor(hasTestTag(Scenes.QuickSettings.testTag)),
                useUnmergedTree = true,
            )
            .assertIsDisplayed()
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertDoesNotExist()
    }

    @Test
    fun taskWhisper_transitionFromLockscreenToGone_showsWhisper_andAllowsSwipeDismissal() =
        kosmos.runTest {
            setupAgentIconOnScenes(initialScene = Scenes.Lockscreen)

            // Verify we are on Lockscreen.
            assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Lockscreen)

            // Dispatch task update with whisper event while on Lockscreen.
            setAgentTask(event = newTaskEvent, async = true)

            // Whisper text is hidden while on Lockscreen.
            composeTestRule
                .onNode(isElement(AgentIconStl.Elements.ShortWhisper))
                .assertDoesNotExist()

            // Unlock device and swipe up to transition from Lockscreen to Gone.
            composeTestRule.runOnUiThread {
                fakeDeviceEntryRepository.deviceUnlockStatus.value =
                    DeviceUnlockStatus(
                        isUnlocked = true,
                        deviceUnlockSource = DeviceUnlockSource.BouncerInput,
                    )
            }
            composeTestRule.swipeUpFromBottom()
            runCurrentAndIdle()
            assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Gone)

            // Whisper appears in status bar on Gone scene and can be dismissed via swipe.
            composeTestRule
                .onNode(isElement(AgentIconStl.Elements.ShortWhisper))
                .assertIsDisplayed()
            composeTestRule
                .onNode(isElement(AgentIconStl.Elements.ShortWhisper))
                .performTouchInput { swipeLeft() }
            runCurrentAndIdle()

            // Verify whisper is dismissed and icon is displayed.
            composeTestRule
                .onNode(isElement(AgentIconStl.Elements.ShortWhisper))
                .assertDoesNotExist()
            assertAtLeastOneNodeIsDisplayed(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
        }
}
