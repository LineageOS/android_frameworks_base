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

import android.app.Flags.FLAG_STATUS_BAR_HEADLINE
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import android.testing.TestableLooper
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.snapshot.ObserveReadsRoot
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.Flags.FLAG_HEADLINE_UMO
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.controls.domain.pipeline.MediaDataProcessor
import com.android.systemui.media.controls.domain.pipeline.interactor.mediaCarouselInteractor
import com.android.systemui.media.controls.domain.pipeline.mediaDataProcessor
import com.android.systemui.media.remedia.data.repository.fakeDismissibleMediaData
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.data.repository.unlockDevice
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.WithSceneContainerPreloadedResources
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.shade.ui.composable.shadeScene
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@DisableFlags(FLAG_DUAL_SHADE)
@EnableFlags(FLAG_STATUS_BAR_HEADLINE, FLAG_HEADLINE_UMO)
@SystemUiIntegrationTest
/** Tests for dismissing the Universal Media Object (UMO) by swiping it in the shade. */
class DismissUmoTest : IntegrationTestBase() {

    private fun Kosmos.runTest(body: suspend TestScope.() -> Unit) =
        this.testScope.runTest { body() }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun dismissUmo_bySwipingLeftInShade() = kosmos.runTest {
        dismissUmo_bySwiping(
            swipeAction = { swipeLeft(startX = right, endX = left, durationMillis = 200) }
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun dismissUmo_bySwipingRightInShade() = kosmos.runTest {
        dismissUmo_bySwiping(
            swipeAction = { swipeRight(startX = left, endX = right, durationMillis = 200) }
        )
    }

    @Test
    fun swipeToDismiss_resumeOff_userInitiated() = kosmos.runTest {
        var userInitiatedDismiss: Boolean? = null
        var dismissedKey: String? = null
        val listener =
            object : MediaDataProcessor.Listener {
                override fun onMediaDataRemoved(key: String, userInitiated: Boolean) {
                    dismissedKey = key
                    userInitiatedDismiss = userInitiated
                }
            }
        kosmos.mediaDataProcessor.addInternalListener(listener)

        kosmos.fakeSettings.putInt(Settings.Secure.MEDIA_CONTROLS_RESUME, 0)
        kosmos.unlockDevice()

        // Swipe away carousel
        dismissUmo_bySwiping(
            swipeAction = { swipeRight(startX = left, endX = right, durationMillis = 200) }
        )
        kosmos.mediaRepository.addCurrentUserMediaEntry(data = kosmos.fakeDismissibleMediaData)

        // Close shade
        composeTestRule.swipeUpFromCenter()
        kosmos.setSceneTransition(ObservableTransitionState.Idle(Scenes.Gone))
        composeTestRule.waitForIdle()
        kosmos.runCurrent()
        kosmos.fakeExecutor.runAllReady()

        // Verify shade is closed and reordering is allowed
        assertThat(kosmos.sceneInteractor.currentScene.value).isEqualTo(Scenes.Gone)
        assertThat(kosmos.mediaRepository.isReorderingAllowed).isTrue()

        // Verify media was dismissed as a user-initiated action
        assertThat(dismissedKey).isEqualTo(kosmos.fakeDismissibleMediaData.notificationKey)
        assertThat(userInitiatedDismiss).isTrue()
    }

    private fun dismissUmo_bySwiping(swipeAction: TouchInjectionScope.() -> Unit) {
        kosmos.usingMediaInComposeFragment = true
        kosmos.enableSingleShade()
        kosmos.mediaCarouselInteractor.start()

        // Step 1: Set a dismissible media item as the current media.
        kosmos.setFakeCurrentMediaData(listOf(kosmos.fakeDismissibleMediaData))
        composeTestRule.runOnUiThread {
            kosmos.mediaDataProcessor.onMediaDataLoaded(
                key = kosmos.fakeDismissibleMediaData.notificationKey!!,
                oldKey = null,
                data = kosmos.fakeDismissibleMediaData,
            )
        }

        // Step 2: Set the compose content, starting from the Gone scene.
        composeTestRule.setContent {
            PlatformTheme {
                ObserveReadsRoot {
                    WithSceneContainerPreloadedResources(
                        viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                        sharedNotificationContainerBinderNotifier =
                            kosmos.sharedNotificationContainerBinderNotifier,
                    ) {
                        WithStatusIconContext(kosmos.tintedIconManagerFactory) {
                            with(kosmos.shadeScene) {
                                TestContentScope(currentScene = Scenes.Gone) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
        }
        kosmos.runCurrent()
        composeTestRule.waitForIdle()

        // Step 3: Open the shade.
        composeTestRule.swipeDownFromTopCenter()
        kosmos.runCurrent()
        composeTestRule.waitForIdle()

        // Assert that the UMO is visible before swiping
        composeTestRule
            .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
            .assertExists()

        // Step 4: Swipe the UMO to dismiss it.
        composeTestRule
            .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
            .performTouchInput(swipeAction)
        kosmos.runCurrent()
        composeTestRule.waitForIdle()

        // Step 5: Assert that the UMO is gone.
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            // Confirm PLAYER is no longer displayed.
            try {
                composeTestRule
                    .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
                    .assertIsNotDisplayed()
                true
            } catch (e: AssertionError) {
                false
            }
        }
    }

    private companion object {
        private const val EXPECTED_UMO_CONTENT_DESC = "Fake_Dismissible_Music_Player"
    }
}
