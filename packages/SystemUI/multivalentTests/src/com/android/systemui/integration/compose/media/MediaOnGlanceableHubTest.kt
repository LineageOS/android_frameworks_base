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

import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import android.testing.TestableLooper
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.snapshot.ObserveReadsRoot
import com.android.compose.theme.PlatformTheme
import com.android.keyguard.dagger.KeyguardStatusBarViewComponent
import com.android.systemui.Flags
import com.android.systemui.bouncer.ui.composable.bouncerOverlay
import com.android.systemui.communal.data.repository.fakeCommunalMediaRepository
import com.android.systemui.communal.data.repository.fakeCommunalTutorialRepository
import com.android.systemui.communal.data.repository.fakeCommunalWidgetRepository
import com.android.systemui.communal.data.repository.forceCommunalV2FlagState
import com.android.systemui.communal.domain.interactor.communalSettingsInteractor
import com.android.systemui.communal.ui.compose.communalScene
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.ui.composable.lockscreenScene
import com.android.systemui.keyguard.ui.lockscreen.elementproviders.keyguardStatusBarViewComponentFactory
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.controls.shared.model.MediaButton
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.fakePausedMediaDataWithCustomActions
import com.android.systemui.media.remedia.data.repository.mediaPauseActionButton
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.qs.ui.composable.quickSettingsScene
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.sceneContainerTransitions
import com.android.systemui.scene.sceneContainerViewModelFactory
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.sceneDataSourceDelegator
import com.android.systemui.scene.ui.composable.SceneContainer
import com.android.systemui.scene.ui.view.sceneJankMonitorFactory
import com.android.systemui.scene.ui.view.sceneTransitionLatencyMonitor
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.shade.ui.composable.shadeScene
import com.android.systemui.statusbar.phone.KeyguardStatusBarViewController
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import com.android.systemui.util.settings.fakeSettings
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@EnableFlags(Flags.FLAG_GLANCEABLE_HUB_V2)
@SystemUiIntegrationTest
class MediaOnGlanceableHubTest : IntegrationTestBase() {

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

        // Disable tutorial mode to allow showing actual content (like UMO) on the hub.
        kosmos.fakeCommunalTutorialRepository.setTutorialSettingState(
            Settings.Secure.HUB_MODE_TUTORIAL_COMPLETED
        )
        kosmos.fakeSettings.putBool(Settings.Secure.GLANCEABLE_HUB_ENABLED, true)
        kosmos.fakeSettings.putBool(Settings.Secure.MEDIA_CONTROLS_LOCK_SCREEN, true)
        kosmos.fakeCommunalMediaRepository.mediaActive()

        // Inject at least one fake widget to ensure isEmptyState evaluates to false, which forces
        // the CommunalHub Composable to render the actual content grid instead of the Empty State
        // cards.
        kosmos.fakeCommunalWidgetRepository.addPendingWidget(appWidgetId = 1)

        kosmos.sceneContainerStartable.start()
        kosmos.forceCommunalV2FlagState = true
        // Disable keyguard suppression reasons so hub can be shown.
        kosmos.communalSettingsInteractor.setSuppressionReasons(emptyList())

        kosmos.fakeKeyguardRepository.setKeyguardShowing(true)
    }

    @Test
    fun showingUmoOnGlanceableHub() =
        kosmos.runTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))
            usingMediaInComposeFragment = true
            enableSingleShade()

            composeTestRule.setContent { sceneContainerForMediaTesting() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify we start on Lockscreen
            composeTestRule.onNode(hasTestTag(LOCKSCREEN_TAG)).assertIsDisplayed()

            // Swipes left on Lockscreen to Communal Scene.
            composeTestRule.swipeLeftFromCenter()

            // Verify that the UMO shows on Communal Hub.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(COMMUNAL_HUB_TAG)),
                    useUnmergedTree = true,
                )
                .assertIsDisplayed()
        }

    @Test
    fun multipleUmoOnGlanceableHub_showsOnlyOneUmoContainer() =
        kosmos.runTest {
            setFakeCurrentMediaData(
                listOf(fakePausedMediaDataWithCustomActions, fakeActiveMediaData)
            )
            usingMediaInComposeFragment = true
            enableSingleShade()

            composeTestRule.setContent { sceneContainerForMediaTesting() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Swipes left on Lockscreen to Communal Scene.
            composeTestRule.swipeLeftFromCenter()

            // Verify that the UMO shows on Communal Hub.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(COMMUNAL_HUB_TAG)),
                    useUnmergedTree = true,
                )
                .assertIsDisplayed()

            // Verify that the second UMO is not displayed directly on the hub grid.
            composeTestRule
                .onNode(
                    hasContentDescription("Second Fake Song", substring = true),
                    useUnmergedTree = true,
                )
                .assertDoesNotExist()
        }

    @Test
    fun clickPlayPauseOnGlanceableHub_callsAction() =
        kosmos.runTest {
            // Set up mock actions.
            val mockPauseRunnable = mock<Runnable>()
            val pauseAction = mediaPauseActionButton.copy(action = mockPauseRunnable)

            val customMediaData =
                fakeActiveMediaData.copy(
                    semanticActions = MediaButton(playOrPause = pauseAction),
                    isPlaying = true,
                )

            setFakeCurrentMediaData(listOf(customMediaData))
            usingMediaInComposeFragment = true
            enableSingleShade()

            composeTestRule.setContent { sceneContainerForMediaTesting() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Swipes left on Lockscreen to Communal Scene.
            composeTestRule.swipeLeftFromCenter()

            // Verify that the UMO shows on Communal Hub.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(COMMUNAL_HUB_TAG)),
                    useUnmergedTree = true,
                )
                .assertIsDisplayed()

            // Verify Pause button is displayed and click it.
            composeTestRule
                .onNodeWithContentDescription(PAUSE_BUTTON_CONTENT_DESC, useUnmergedTree = true)
                .assertIsDisplayed()
                .performTouchInput { click() }
            runCurrent()
            composeTestRule.waitForIdle()

            // Verify that the mock action was triggered.
            verify(mockPauseRunnable).run()
        }

    @Composable
    private fun sceneContainerForMediaTesting() {
        PlatformTheme {
            ObserveReadsRoot {
                WithStatusIconContext(kosmos.tintedIconManagerFactory) {
                    val vm =
                        rememberViewModel("MediaOnGlanceableHubTest") {
                            kosmos.sceneContainerViewModelFactory.create {}
                        }
                    SceneContainer(
                        viewModel = vm,
                        sceneByKey =
                            mapOf(
                                Scenes.Lockscreen to kosmos.lockscreenScene,
                                Scenes.QuickSettings to kosmos.quickSettingsScene,
                                Scenes.Communal to kosmos.communalScene,
                                Scenes.Shade to kosmos.shadeScene,
                            ),
                        initialSceneKey = Scenes.Lockscreen,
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

    private companion object {
        const val EXPECTED_UMO_TITLE = "Fake song"
        const val LOCKSCREEN_TAG = "element:lockscreen"
        const val COMMUNAL_HUB_TAG = "communal_hub"
        const val PAUSE_BUTTON_CONTENT_DESC = "Pause"
    }
}
