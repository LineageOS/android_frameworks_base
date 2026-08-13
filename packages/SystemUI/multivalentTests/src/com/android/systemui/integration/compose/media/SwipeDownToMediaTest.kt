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
import android.testing.TestableLooper
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.snapshot.ObserveReadsRoot
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.Flags.FLAG_HEADLINE_UMO
import com.android.systemui.compose.modifiers.resIdToTestTag
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.WithSceneContainerPreloadedResources
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.shade.ui.composable.shadeScene
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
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
class SwipeDownToMediaTest : IntegrationTestBase() {

    @Before
    fun setup() {
        kosmos.apply { setFakeCurrentMediaData(listOf(kosmos.fakeActiveMediaData)) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun swipeDown_showsQqsAndMedia() = kosmos.runTest {
        usingMediaInComposeFragment = true
        enableSingleShade()

        // Start with the shade closed to properly test the swipe gesture.
        composeTestRule.setContent {
            PlatformTheme {
                ObserveReadsRoot {
                    WithSceneContainerPreloadedResources(
                        viewModel = sceneContainerPreloadedResourcesViewModel,
                        sharedNotificationContainerBinderNotifier =
                            sharedNotificationContainerBinderNotifier,
                    ) {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            with(shadeScene) {
                                TestContentScope(currentScene = Scenes.Gone) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
        }
        runCurrent()
        composeTestRule.waitForIdle()

        // Perform a realistic swipe from the top-center edge of the screen.
        composeTestRule.swipeDownFromTopCenter()
        runCurrent()

        // Verify that the QQS panel exists.
        composeTestRule.onNodeWithTag(QQS_PANEL_TAG, useUnmergedTree = true).assertExists()
        // Verify that the media controls (UMO) are visible in the shade.
        composeTestRule
            .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
            .assertExists()
    }

    @Test
    fun swipeDown_showsQqsAndMedia_splitShade() = kosmos.runTest {
        usingMediaInComposeFragment = true
        enableSplitShade()

        // Start with the shade closed to properly test the swipe gesture.
        composeTestRule.setContent {
            ObserveReadsRoot {
                PlatformTheme {
                    WithStatusIconContext(tintedIconManagerFactory) {
                        with(shadeScene) {
                            TestContentScope(currentScene = Scenes.Gone) { Content(Modifier) }
                        }
                    }
                }
            }
        }
        runCurrent()
        composeTestRule.waitForIdle()

        // Perform a realistic swipe from the top-center edge of the screen.
        composeTestRule.swipeDownFromTopCenter()
        runCurrent()

        // Verify that the split shade qs exists.
        composeTestRule.onNodeWithTag(SPLIT_SHADE_QS_TAG).assertExists()
        // Verify that the media controls (UMO) are visible in the shade.
        composeTestRule
            .onNodeWithContentDescription(EXPECTED_UMO_CONTENT_DESC, substring = true)
            .assertExists()
    }

    private companion object {
        private val QQS_PANEL_TAG = resIdToTestTag("quick_qs_panel")
        private const val SPLIT_SHADE_QS_TAG = "element:SplitShadeQuickSettings"
        private const val EXPECTED_UMO_CONTENT_DESC = "Fake_Music_Player"
    }
}
