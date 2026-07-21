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

import android.platform.test.annotations.DisableFlags
import android.testing.TestableLooper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.snapshot.ObserveReadsRoot
import com.android.compose.theme.PlatformTheme
import com.android.internal.logging.InstanceId
import com.android.keyguard.dagger.KeyguardStatusBarViewComponent
import com.android.systemui.Flags
import com.android.systemui.bouncer.ui.composable.bouncerOverlay
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.keyguard.ui.composable.lockscreenScene
import com.android.systemui.keyguard.ui.lockscreen.elementproviders.keyguardStatusBarViewComponentFactory
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.controls.shared.model.MediaButton
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.fakePausedMediaDataWithCustomActions
import com.android.systemui.media.remedia.data.repository.fakeResumableMediaData
import com.android.systemui.media.remedia.data.repository.mediaNextActionButton
import com.android.systemui.media.remedia.data.repository.mediaPauseActionButton
import com.android.systemui.media.remedia.data.repository.mediaPlayActionButton
import com.android.systemui.media.remedia.data.repository.mediaPrevActionButton
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.qs.ui.composable.quickSettingsScene
import com.android.systemui.scene.initialSceneKey
import com.android.systemui.scene.sceneContainerTransitions
import com.android.systemui.scene.sceneContainerViewModelFactory
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.sceneDataSourceDelegator
import com.android.systemui.scene.ui.composable.SceneContainer
import com.android.systemui.scene.ui.composable.goneScene
import com.android.systemui.scene.ui.view.sceneJankMonitorFactory
import com.android.systemui.scene.ui.view.sceneTransitionLatencyMonitor
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.shade.ui.composable.shadeScene
import com.android.systemui.statusbar.phone.KeyguardStatusBarViewController
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.annotation.LooperMode
import platform.test.motion.compose.values.EnableMotionTestValueCollection

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@DisableFlags(Flags.FLAG_DUAL_SHADE)
@SystemUiIntegrationTest
class MediaTransitionTest : IntegrationTestBase() {

    private val keyguardStatusBarViewComponentFactory: KeyguardStatusBarViewComponent.Factory =
        kosmos.keyguardStatusBarViewComponentFactory
    private val keyguardStatusBarViewComponent: KeyguardStatusBarViewComponent =
        mock<KeyguardStatusBarViewComponent>()
    private val keyguardStatusBarViewController: KeyguardStatusBarViewController =
        mock<KeyguardStatusBarViewController>()

    @Before
    fun setup() {
        whenever(keyguardStatusBarViewComponentFactory.build(any(), any()))
            .thenReturn(keyguardStatusBarViewComponent)
        whenever(keyguardStatusBarViewComponent.keyguardStatusBarViewController)
            .thenReturn(keyguardStatusBarViewController)
        // Set device unlock to ensure swipe down from shade show gone scene
        kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = true, deviceUnlockSource = null)
    }

    @Test
    fun transitFromShadeToQuickSettings() {
        kosmos.runTest {
            usingMediaInComposeFragment = true
            enableSingleShade()
            initialSceneKey = Scenes.Shade

            setFakeCurrentMediaData(listOf(kosmos.fakeActiveMediaData))
            composeTestRule.setContent { sceneContainerForMediaTesting() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the UMO show on shade.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_TITLE, substring = true)
                .assertIsDisplayed()

            composeTestRule.swipeDownFromTopCenter()
            runCurrent()

            // Verify that the UMO show on quick settings.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_TITLE, substring = true)
                .assertIsDisplayed()
        }
    }

    @Test
    fun resumableMediaPersistsInQuickSettings() =
        kosmos.runTest {
            usingMediaInComposeFragment = true
            enableSingleShade()
            initialSceneKey = Scenes.Shade

            setFakeCurrentMediaData(listOf(kosmos.fakeResumableMediaData))
            composeTestRule.setContent { sceneContainerForMediaTesting() }
            runCurrent()
            composeTestRule.waitForIdle()

            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_TITLE, substring = true)
                .assertIsNotDisplayed()

            composeTestRule.swipeDownFromTopCenter()
            runCurrent()

            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_TITLE, substring = true)
                .assertIsDisplayed()
        }

    @Test
    fun testResumeMedia() =
        kosmos.runTest {
            val media1 =
                fakeResumableMediaData.copy(
                    app = "app1",
                    artist = "Fake artist 1",
                    song = "Fake song 1",
                    notificationKey = "fake_notification_key_1",
                    instanceId = InstanceId.fakeInstanceId(1),
                )
            val media2 =
                fakeResumableMediaData.copy(
                    app = "app2",
                    artist = "Fake artist 2",
                    song = "Fake artist 2",
                    notificationKey = "fake_notification_key_2",
                    instanceId = InstanceId.fakeInstanceId(2),
                )
            val media3 =
                fakeResumableMediaData.copy(
                    app = "app3",
                    artist = "Fake artist 3",
                    song = "Fake song 3",
                    notificationKey = "fake_notification_key_3",
                    instanceId = InstanceId.fakeInstanceId(3),
                )

            usingMediaInComposeFragment = true
            enableSingleShade()
            initialSceneKey = Scenes.Gone

            setFakeCurrentMediaData(mutableStateListOf(media1, media2, media3))
            composeTestRule.setContent { sceneContainerForMediaTesting() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Swipe down to shade
            composeTestRule.swipeDownFromTopCenter()

            // Verify that the UMO does not show on shade.
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsNotDisplayed()

            composeTestRule.swipeDownFromTopCenter()

            // Verify that the UMO shows on qs.
            composeTestRule
                .onNodeWithContentDescription("Fake song 3", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            // Swipe up twice to back to gone scene
            composeTestRule.swipeUpFromCenter()
            composeTestRule.swipeUpFromCenter()

            val updatedMedia =
                media1.copy(
                    isPlaying = true,
                    resumption = false,
                    active = true,
                    semanticActions = MediaButton(playOrPause = mediaPauseActionButton),
                )

            setFakeCurrentMediaData(mutableStateListOf(updatedMedia))
            runCurrent()
            composeTestRule.waitForIdle()

            // Swipe down to shade
            composeTestRule.swipeDownFromTopCenter()

            // Verify that the update UMO shows on shade.
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            // Swipe down to qs
            composeTestRule.swipeDownFromTopCenter()

            // Verify that the update UMO shows on qs.
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()
        }

    @Test
    fun carouselReordersToShowPlayingMediaOnShadeExpand() =
        kosmos.runTest {
            usingMediaInComposeFragment = true
            enableSingleShade()
            initialSceneKey = Scenes.Gone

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
            composeTestRule.setContent { sceneContainerForMediaTesting() }

            // Swipe down to shade
            composeTestRule.swipeDownFromTopCenter()

            // Verify media1 is displayed and playing
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            // Swipe left to show the paused media
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .performTouchInput { swipeLeft() }

            // Verify the media2 is displayed and paused
            composeTestRule
                .onNodeWithContentDescription("Fake song 2", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            // Swipe up to gone scene
            composeTestRule.swipeUpFromCenter()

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

            // Swipe down to show shade
            composeTestRule.swipeDownFromTopCenter()

            // Verify media 2 is the first card and playing
            composeTestRule
                .onNodeWithContentDescription("Fake song 2", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()

            // Swipe left to show media1
            composeTestRule
                .onNodeWithContentDescription("Fake song 2", substring = true)
                .performTouchInput { swipeLeft() }

            // Verify media1 is displayed and paused
            composeTestRule
                .onNodeWithContentDescription("Fake song 1", substring = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(PLAY_BUTTON_CONTENT_DESC)
                .assertIsDisplayed()
        }

    @Composable
    private fun sceneContainerForMediaTesting() {
        PlatformTheme {
            ObserveReadsRoot {
                EnableMotionTestValueCollection {
                    WithStatusIconContext(kosmos.tintedIconManagerFactory) {
                        val vm =
                            rememberViewModel("MediaTransitionTest") {
                                kosmos.sceneContainerViewModelFactory.create() {}
                            }

                        SceneContainer(
                            viewModel = vm,
                            sceneByKey =
                                mapOf(
                                    Scenes.Gone to kosmos.goneScene,
                                    Scenes.Shade to kosmos.shadeScene,
                                    Scenes.QuickSettings to kosmos.quickSettingsScene,
                                    Scenes.Lockscreen to kosmos.lockscreenScene,
                                ),
                            initialSceneKey = kosmos.initialSceneKey,
                            transitionsBuilder = kosmos.sceneContainerTransitions,
                            overlayByKey = mapOf(Overlays.Bouncer to kosmos.bouncerOverlay),
                            dataSourceDelegator = kosmos.sceneDataSourceDelegator,
                            sceneJankMonitorFactory = kosmos.sceneJankMonitorFactory,
                            sceneTransitionLatencyMonitor = kosmos.sceneTransitionLatencyMonitor,
                            onTransitionStart = { _, _ -> },
                            onSnap = {},
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val EXPECTED_UMO_TITLE = "Fake song"
        const val PLAY_BUTTON_CONTENT_DESC = "Play"
        const val PAUSE_BUTTON_CONTENT_DESC = "Pause"
    }
}
