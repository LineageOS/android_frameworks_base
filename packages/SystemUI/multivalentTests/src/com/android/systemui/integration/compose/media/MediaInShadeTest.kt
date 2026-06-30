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

package com.android.systemui.media

import android.content.applicationContext
import android.content.pm.ActivityInfo
import android.platform.test.annotations.DisableFlags
import android.testing.TestableLooper
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.snapshot.ObserveReadsRoot
import com.android.compose.theme.PlatformTheme
import com.android.internal.logging.InstanceId
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaButton
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.fakePausedMediaDataWithCustomActions
import com.android.systemui.media.remedia.data.repository.mediaNextActionButton
import com.android.systemui.media.remedia.data.repository.mediaPauseActionButton
import com.android.systemui.media.remedia.data.repository.mediaPlayActionButton
import com.android.systemui.media.remedia.data.repository.mediaPrevActionButton
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.media.remedia.domain.interactor.mediaInteractor
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.res.R
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.shade.ui.composable.shadeScene
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@DisableFlags(FLAG_DUAL_SHADE)
@SystemUiIntegrationTest
class MediaInShadeTest(private val isSplitShade: Boolean, private val orientation: Int) :
    IntegrationTestBase() {

    @Before
    fun setUp() {
        // Ensure that the testable context is properly themed.
        context.setTheme(com.android.systemui.res.R.style.Theme_SystemUI)
        kosmos.applicationContext = composeTestRule.activity

        composeTestRule.activity.requestedOrientation = orientation
        kosmos.usingMediaInComposeFragment = true
        if (isSplitShade) {
            kosmos.enableSplitShade()
        } else {
            kosmos.enableSingleShade()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun umoInShade() =
        kosmos.runTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            // Set the shade content.
            composeTestRule.setContent {
                ObserveReadsRoot {
                    PlatformTheme {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            with(shadeScene) {
                                TestContentScope(currentScene = Scenes.Shade) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the UMO exists.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .assertExists()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun multipleMediaInShade() = kosmos.runTest { testMultipleMediaInShade() }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun swipingBackAndForthBetweenMediaInShade() =
        kosmos.runTest {
            testMultipleMediaInShade()

            // Swipe back to see the first media.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_SECOND_MEDIA_CONTENT_DESC, substring = true)
                .performTouchInput { swipeRight() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the first media exists.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .assertExists(
                    "The first media should be visible after swiping back from the second one."
                )
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertExists("The pause button on the first media should be visible.")

            // Swipe back to the second media again.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .performTouchInput { swipeLeft() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the second media exists.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_SECOND_MEDIA_CONTENT_DESC, substring = true)
                .assertExists(
                    "The second media should be visible after swiping back from the first one."
                )
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertExists("The play button on the second media should be visible.")
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun testUpdateMedia() =
        kosmos.runTest {
            // Add a media object to current media list.
            setFakeCurrentMediaData(mutableStateListOf(fakeActiveMediaData))

            // Set the shade content.
            composeTestRule.setContent {
                ObserveReadsRoot {
                    PlatformTheme {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            with(shadeScene) {
                                TestContentScope(currentScene = Scenes.Shade) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the UMO exists.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .assertExists()
            // Verify that the pause button is displayed.
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            val updatedFakeMediaData =
                fakeActiveMediaData.copy(
                    semanticActions = MediaButton(playOrPause = mediaPlayActionButton),
                    isPlaying = false,
                )

            // Update media.
            setFakeCurrentMediaData(mutableStateListOf(updatedFakeMediaData))
            composeTestRule.waitForIdle()

            // Verify that the play button is now displayed.
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun playAndPauseUmo() =
        kosmos.runTest {
            val pauseIcon =
                AppCompatResources.getDrawable(applicationContext, R.drawable.ic_media_pause_button)
            val pauseBg =
                AppCompatResources.getDrawable(
                    applicationContext,
                    R.drawable.ic_media_pause_button_container,
                )
            val playIcon =
                AppCompatResources.getDrawable(applicationContext, R.drawable.ic_media_play_button)
            val playBg =
                AppCompatResources.getDrawable(
                    applicationContext,
                    R.drawable.ic_media_play_button_container,
                )

            fun updateMediaDataState(isPlaying: Boolean) {
                val playOrPauseAction =
                    if (isPlaying) {
                        // If playing, we show Pause button, clicking it pauses.
                        MediaAction(
                            icon = pauseIcon,
                            action = Runnable { updateMediaDataState(false) },
                            contentDescription = "Pause",
                            background = pauseBg,
                            rebindId = 1,
                        )
                    } else {
                        // If paused, we show Play button, clicking it plays.
                        MediaAction(
                            icon = playIcon,
                            action = Runnable { updateMediaDataState(true) },
                            contentDescription = "Play",
                            background = playBg,
                            rebindId = 1,
                        )
                    }

                val mediaData =
                    fakeActiveMediaData.copy(
                        isPlaying = isPlaying,
                        semanticActions = MediaButton(playOrPause = playOrPauseAction),
                    )

                // Update repository immediately.
                // We use mediaRepository directly to avoid calling runCurrent from main thread
                // inside the Runnable.
                mediaRepository.addCurrentUserMediaEntry(mediaData)
                mediaInteractor.reorderMedia()
            }

            // Initial state: Paused (so we expect Play button)
            updateMediaDataState(false)

            // We need to run current to let the initial data load in repository.
            runCurrent()

            // Set the shade content.
            composeTestRule.setContent {
                ObserveReadsRoot {
                    PlatformTheme {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            with(shadeScene) {
                                TestContentScope(currentScene = Scenes.Shade) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the UMO exists.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .assertExists()

            // Initial verification: Play button should be displayed.
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .performTouchInput { click() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Should display pause button after clicking.
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .performTouchInput { click() }
            runCurrent()
            composeTestRule.waitForIdle()

            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun openGutsOnNonDismissibleMedia() =
        kosmos.runTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData.copy(isClearable = false)))

            // Set the shade content.
            composeTestRule.setContent {
                ObserveReadsRoot {
                    PlatformTheme {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            with(shadeScene) {
                                TestContentScope(currentScene = Scenes.Shade) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the UMO exists.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .assertExists()

            // Long press to trigger Guts.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .performTouchInput { longClick() }
            composeTestRule.waitForIdle()

            // Verify that the Hide button doesn't exist.
            composeTestRule.onNodeWithText(HIDE_BUTTON_TEXT).assertDoesNotExist()

            // Click the Cancel button.
            composeTestRule.onNodeWithText(CANCEL_BUTTON_TEXT).performTouchInput { click() }
            composeTestRule.waitForIdle()

            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                .assertExists()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun openGutsOnDismissibleMedia() =
        kosmos.runTest {
            setFakeCurrentMediaData(listOf(fakePausedMediaDataWithCustomActions))

            // Set the shade content.
            composeTestRule.setContent {
                ObserveReadsRoot {
                    PlatformTheme {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            with(shadeScene) {
                                TestContentScope(currentScene = Scenes.Shade) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the UMO exists.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_SECOND_MEDIA_CONTENT_DESC, substring = true)
                .assertExists()

            // Long press to trigger Guts. The clicking position sets to topCenter to avoid flaky on
            // small devices.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_SECOND_MEDIA_CONTENT_DESC, substring = true)
                .performTouchInput { longClick(position = topCenter) }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(HIDE_BUTTON_TEXT).assertIsDisplayed()
        }

    @Test
    fun carouselDidNotReorderWhileVisible() =
        kosmos.runTest {
            val media1 =
                fakeActiveMediaData.copy(
                    app = "app1",
                    artist = "Fake artist 1",
                    song = "Fake song 1",
                    notificationKey = "fake_notification_key_1",
                    instanceId = InstanceId.fakeInstanceId(1),
                )
            val media2 =
                fakePausedMediaDataWithCustomActions.copy(
                    app = "app2",
                    artist = "Fake artist 2",
                    song = "Fake song 2",
                    semanticActions =
                        MediaButton(
                            playOrPause = mediaPlayActionButton,
                            nextOrCustom = mediaNextActionButton,
                            prevOrCustom = mediaPrevActionButton,
                        ),
                    notificationKey = "fake_notification_key_2",
                    instanceId = InstanceId.fakeInstanceId(2),
                )

            setFakeCurrentMediaData(mutableStateListOf(media1, media2))
            composeTestRule.setContent {
                ObserveReadsRoot {
                    PlatformTheme {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            with(shadeScene) {
                                TestContentScope(currentScene = Scenes.Shade) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify the media1 is displayed.
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            // Swipe left to show media 2
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .performTouchInput { swipeLeft() }

            // Verify the media2 is displayed
            composeTestRule
                .onNodeWithContentDescription("Fake song 2", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            val updatedMedia1 =
                media1.copy(
                    semanticActions =
                        MediaButton(
                            playOrPause = mediaPlayActionButton,
                            nextOrCustom = mediaNextActionButton,
                            prevOrCustom = mediaPrevActionButton,
                        ),
                    isPlaying = false,
                )
            val updatedMedia2 =
                media2.copy(
                    semanticActions =
                        MediaButton(
                            playOrPause = mediaPauseActionButton,
                            nextOrCustom = mediaNextActionButton,
                            prevOrCustom = mediaPrevActionButton,
                        ),
                    isPlaying = true,
                )

            // Pause media1 and play media2
            setFakeCurrentMediaData(mutableStateListOf(updatedMedia1, updatedMedia2))

            // verify media 2 is displayed
            composeTestRule
                .onNodeWithContentDescription("Fake song 2", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            // Swipe right to show media 1
            composeTestRule
                .onNodeWithContentDescription("Fake song 2", substring = true)
                .performTouchInput { swipeRight() }

            // Verify media 1 is displayed
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()
        }

    private fun testMultipleMediaInShade() {
        // Add a new media object to current media list.
        kosmos.setFakeCurrentMediaData(
            listOf(kosmos.fakeActiveMediaData, kosmos.fakePausedMediaDataWithCustomActions)
        )

        // Set the shade content.
        composeTestRule.setContent {
            PlatformTheme {
                ObserveReadsRoot {
                    WithStatusIconContext(kosmos.tintedIconManagerFactory) {
                        with(kosmos.shadeScene) {
                            TestContentScope(currentScene = Scenes.Shade) { Content(Modifier) }
                        }
                    }
                }
            }
        }
        kosmos.runCurrent()
        composeTestRule.waitForIdle()

        // Verify that the UMO exists.
        composeTestRule
            .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
            .assertExists()

        // Swipe to see the second media.
        composeTestRule
            .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
            .performTouchInput { swipeLeft() }

        kosmos.runCurrent()
        composeTestRule.waitForIdle()

        // Verify that the second media exists.
        composeTestRule
            .onNodeWithContentDescription(EXPECTED_SECOND_MEDIA_CONTENT_DESC, substring = true)
            .assertExists()
        // And the first media should not exist.
        composeTestRule.onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC).assertDoesNotExist()
    }

    private companion object {
        const val EXPECTED_UMO_CONTENT_DESC = "Fake_Music_Player"
        const val EXPECTED_SECOND_MEDIA_CONTENT_DESC = "Fake_Audio_Player"
        const val PLAY_BUTTON_CONTENT_DESC = "Play"
        const val PAUSE_BUTTON_CONTENT_DESC = "Pause"
        const val HIDE_BUTTON_TEXT = "Hide"
        const val CANCEL_BUTTON_TEXT = "Cancel"

        @Parameters(name = "isSplitShade={0}, orientation={1}")
        @JvmStatic
        fun getParams() =
            listOf(
                arrayOf<Any>(true, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT),
                arrayOf<Any>(true, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE),
                arrayOf<Any>(false, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT),
                arrayOf<Any>(false, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE),
            )
    }
}
