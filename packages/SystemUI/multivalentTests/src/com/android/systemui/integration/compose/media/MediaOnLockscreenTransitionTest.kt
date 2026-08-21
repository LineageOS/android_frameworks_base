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
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.snapshot.ObserveReadsRoot
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags
import com.android.systemui.Flags.FLAG_HEADLINE_UMO
import com.android.systemui.bouncer.ui.composable.bouncerOverlay
import com.android.systemui.deviceentry.data.repository.deviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.FoldBehavior
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.integration.simulateFold
import com.android.systemui.integration.simulateUnfold
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.ui.composable.lockscreenScene
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.qs.ui.composable.quickSettingsScene
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.sceneContainerViewModelFactory
import com.android.systemui.scene.sceneTransitionsBuilder
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.sceneDataSourceDelegator
import com.android.systemui.scene.ui.composable.SceneContainer
import com.android.systemui.scene.ui.composable.WithSceneContainerPreloadedResources
import com.android.systemui.scene.ui.composable.goneScene
import com.android.systemui.scene.ui.view.sceneJankMonitorFactory
import com.android.systemui.scene.ui.view.sceneTransitionLatencyMonitor
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.shade.ui.composable.shadeScene
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import com.android.systemui.statusbar.policy.fakeSecurityController
import com.android.systemui.statusbar.policy.securityController
import com.android.systemui.util.settings.fakeSettings
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@DisableFlags(Flags.FLAG_DUAL_SHADE)
@EnableFlags(FLAG_STATUS_BAR_HEADLINE, FLAG_HEADLINE_UMO)
@SystemUiIntegrationTest
class MediaOnLockscreenTransitionTest : IntegrationTestBase() {

    override fun setUpKosmos(kosmos: Kosmos): Kosmos {
        return super.setUpKosmos(kosmos).apply { securityController = fakeSecurityController }
    }

    @Test
    fun showingUmoOnLockscreen() {
        kosmos.runTest {
            setupMediaOnLockscreenTest()
            enableSingleShade()

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrentAndIdle()

            // Verify that the UMO show on Lockscreen.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()
        }
    }

    @Test
    fun doNotShowUmoOnLockscreen() {
        kosmos.runTest {
            setupMediaOnLockscreenTest()
            enableSingleShade()
            fakeSettings.putBool(Settings.Secure.MEDIA_CONTROLS_LOCK_SCREEN, false)

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrentAndIdle()

            // Verify that the UMO is not showing on Lockscreen.
            composeTestRule
                .onNode(hasContentDescription(EXPECTED_UMO_TITLE, substring = true))
                .assertDoesNotExist()
        }
    }

    @Test
    fun transitBetweenLockscreenAndQuickSettings_umoVisibilityChanged() {
        kosmos.runTest {
            setupMediaOnLockscreenTest()
            enableSingleShade()

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrentAndIdle()

            // Verify that the UMO show on Lockscreen.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            composeTestRule.swipeDownFromTopCenter()
            runCurrentAndIdle()

            // Verify that the UMO show on QS.
            composeTestRule
                .onNodeWithContentDescription(EXPECTED_UMO_TITLE, substring = true)
                .assertIsDisplayed()

            // Changes the settings of UMO visibility on Lockscreen.
            fakeSettings.putBool(Settings.Secure.MEDIA_CONTROLS_LOCK_SCREEN, false)

            // Goes back to lockscreen.
            composeTestRule.swipeUpFromCenter()
            runCurrentAndIdle()

            // Verify that the UMO is not showing on Lockscreen.
            composeTestRule
                .onNode(hasContentDescription(EXPECTED_UMO_TITLE, substring = true))
                .assertDoesNotExist()
        }
    }

    @Test
    fun unfoldingFromLockedShade_umoStillVisible() {
        kosmos.runTest {
            setupMediaOnLockscreenTest()
            enableSingleShade()

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrent()

            // Verify that the UMO shows on Shade.
            composeTestRule
                .onNode(hasContentDescription(EXPECTED_UMO_TITLE, substring = true))
                .assertIsDisplayed()

            simulateUnfold(composeTestRule)
            composeTestRule.waitForIdle()

            // Verify that the UMO shows on two columns lockscreen.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(TWO_COLUMNS_LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()
        }
    }

    @Test
    fun unfoldingFromUnlockedShade_umoStillVisible() {
        kosmos.runTest {
            setupMediaOnLockscreenTest(isUnlocked = true)
            enableSingleShade()

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrent()

            // Verify that the UMO shows on Shade.
            composeTestRule
                .onNode(hasContentDescription(EXPECTED_UMO_TITLE, substring = true))
                .assertIsDisplayed()

            // Swipe up to dismiss keyguard and go to Gone scene.
            composeTestRule.swipeUpFromBottom()
            composeTestRule.waitForIdle()

            // Then, swipe down to open the unlocked Shade.
            composeTestRule.swipeDownFromTopCenter()
            composeTestRule.waitForIdle()

            // Verify that the UMO shows on unlocked Shade.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        !hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            simulateUnfold(composeTestRule)
            composeTestRule.waitForIdle()

            // Verify that the UMO shows on split shade.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(QUICK_SETTINGS_TAG))
                )
                .assertIsDisplayed()
        }
    }

    @Test
    fun foldingFromUnlockedShade_withSwipeToContinue_lockscreenDismissible() {
        kosmos.runTest {
            setupMediaOnLockscreenTest(isUnlocked = true, startSceneContainerStartable = true)
            // Start in the unfolded state.
            enableSplitShade()

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrent()

            // Verify that the UMO shows on Lockscreen.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            // Unlock the first boot complete lockscreen to go to Gone scene.
            composeTestRule.swipeUpFromBottom()
            composeTestRule.waitForIdle()

            // Then, swipe down to open the Shade.
            composeTestRule.swipeDownFromTopCenter()
            composeTestRule.waitForIdle()

            // Verify that the UMO shows on unlocked Shade.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        !hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            // Triggers folding with swipe to continue behavior.
            simulateFold(composeTestRule, FoldBehavior.SWIPE_TO_CONTINUE)
            composeTestRule.waitForIdle()

            // Verify that folding with SWIPE_TO_CONTINUE transitions back to Lockscreen scene, and
            // UMO is visible.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            composeTestRule.swipeUpFromBottom()
            composeTestRule.waitForIdle()

            // Verify that the Lockscreen can be dismissed by swipe.
            composeTestRule.onNodeWithTag(GONE_SCENE_TAG).assertIsDisplayed()
        }
    }

    @Test
    fun foldingFromUnlockedShade_withNeverContinue_lockscreenLocked() {
        kosmos.runTest {
            // Start on Shade with an unlocked device (startable logic runs).
            setupMediaOnLockscreenTest(isUnlocked = true, startSceneContainerStartable = true)
            // Start in the unfolded state.
            enableSplitShade()

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrent()

            // Verify that the UMO shows on Lockscreen.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()
            // Unlock the first boot complete lockscreen to go to Gone scene.
            composeTestRule.swipeUpFromBottom()
            composeTestRule.waitForIdle()

            // Then, swipe down to open the unlocked Shade.
            composeTestRule.swipeDownFromTopCenter()
            composeTestRule.waitForIdle()

            // Verify that the UMO shows on unlocked Shade.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        !hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            // Set keyguard locked.
            deviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
            // Triggers folding with NEVER behavior (device goes to sleep and locks).
            simulateFold(composeTestRule, FoldBehavior.NEVER)
            composeTestRule.waitForIdle()

            // Verify that folding with NEVER behavior transitions back to Lockscreen scene, and UMO
            // is visible.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            composeTestRule.swipeUpFromBottom()
            composeTestRule.waitForIdle()

            // Verify that the Lockscreen is not dismissed by swipe.
            composeTestRule.onNodeWithTag(GONE_SCENE_TAG).assertIsNotDisplayed()
        }
    }

    @Test
    fun foldingFromUnlockedShade_withAlwaysContinue_lockscreenWillNotShow() {
        kosmos.runTest {
            setupMediaOnLockscreenTest(isUnlocked = true, startSceneContainerStartable = true)
            // Start in the unfolded state.
            enableSplitShade()

            composeTestRule.setContent { SceneContainerForMediaTesting() }
            runCurrent()

            // Verify that the UMO shows on Lockscreen.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            // Unlock the first boot complete lockscreen to go to Gone scene.
            composeTestRule.swipeUpFromBottom()
            composeTestRule.waitForIdle()

            // Then, swipe down to open the Shade.
            composeTestRule.swipeDownFromTopCenter()
            composeTestRule.waitForIdle()

            // Verify that the UMO shows on unlocked Shade.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        !hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()

            // Triggers folding with swipe to continue behavior.
            simulateFold(composeTestRule, FoldBehavior.ALWAYS)
            composeTestRule.waitForIdle()

            // Verify that folding with ALWAYS will stay in shade and UMO is visible.
            composeTestRule
                .onNode(
                    hasContentDescription(EXPECTED_UMO_TITLE, substring = true) and
                        hasAnyAncestor(hasTestTag(SHADE_TAG)) and
                        !hasAnyAncestor(hasTestTag(LOCKSCREEN_TAG))
                )
                .assertIsDisplayed()
        }
    }

    private fun setupMediaOnLockscreenTest(
        isUnlocked: Boolean = false,
        startSceneContainerStartable: Boolean = false,
    ) {
        kosmos.powerInteractor.setAwakeForTest()
        kosmos.fakeKeyguardRepository.setKeyguardShowing(true)
        if (startSceneContainerStartable) {
            kosmos.sceneContainerStartable.start()
        }
        kosmos.setFakeCurrentMediaData(listOf(kosmos.fakeActiveMediaData))
        kosmos.usingMediaInComposeFragment = true
        kosmos.deviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = isUnlocked, deviceUnlockSource = null)
        kosmos.runCurrent()
    }

    @Composable
    private fun SceneContainerForMediaTesting() {
        PlatformTheme {
            ObserveReadsRoot {
                WithSceneContainerPreloadedResources(
                    viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                    sharedNotificationContainerBinderNotifier =
                        kosmos.sharedNotificationContainerBinderNotifier,
                ) {
                    WithStatusIconContext(kosmos.tintedIconManagerFactory) {
                        val vm =
                            rememberViewModel("MediaOnLockscreenTransitionTest") {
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
                            initialSceneKey = Scenes.Lockscreen,
                            transitionsBuilder = kosmos.sceneTransitionsBuilder,
                            overlayByKey = mapOf(Overlays.Bouncer to kosmos.bouncerOverlay),
                            dataSourceDelegator = kosmos.sceneDataSourceDelegator,
                            sharedNotificationContainerBinderNotifier =
                                kosmos.sharedNotificationContainerBinderNotifier,
                            sceneJankMonitorFactory = kosmos.sceneJankMonitorFactory,
                            sceneTransitionLatencyMonitor = kosmos.sceneTransitionLatencyMonitor,
                            onTransitionStart = { _, _ -> },
                            onSnap = {},
                            implicitTestTags = true,
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val EXPECTED_UMO_TITLE = "Fake song"
        const val LOCKSCREEN_TAG = "scene:lockscreen"
        const val SHADE_TAG = "element:shade"
        const val GONE_SCENE_TAG = "scene:gone"
        const val QUICK_SETTINGS_TAG = "element:QuickSettingsContent"
        const val TWO_COLUMNS_LOCKSCREEN_TAG = "scene:UpperRegion-WideLayout-TwoColumns-SmallClock"
    }
}
