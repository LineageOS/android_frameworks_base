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

package com.android.systemui.scene.ui.composable

import android.os.Bundle
import android.testing.TestableLooper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.multiTouchSwipe
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.FakeAuthenticationRepository
import com.android.systemui.bouncer.ui.composable.BouncerSceneContainer
import com.android.systemui.coroutine.countCoroutines
import com.android.systemui.coroutine.withCoroutineCounter
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.assertWithMessageBuilder
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useStandardTestDispatcher
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.onLargestRoot
import com.android.systemui.media.swipeDownFromTopCenter
import com.android.systemui.media.swipeUpFromBottom
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.overlayByKey
import com.android.systemui.scene.sceneContainerConfig
import com.android.systemui.scene.sceneContainerViewModelFactory
import com.android.systemui.scene.scenesByKey
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.sceneDataSourceDelegator
import com.android.systemui.scene.ui.view.BouncerSceneTransitionCoordinator
import com.android.systemui.scene.ui.view.SceneContainerContainer
import com.android.systemui.scene.ui.view.sceneJankMonitorFactory
import com.android.systemui.scene.ui.view.sceneTransitionLatencyMonitor
import com.android.systemui.scene.ui.viewmodel.toBouncerTransitionViewModel
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.mobileIconsViewModelKairos
import com.android.systemui.testKosmos
import com.android.tunable.tunableRegistry
import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@EnableSceneContainer
class SceneContainerCoroutineCountingTest : SysuiTestCase() {

    private val kosmos = testKosmos().useStandardTestDispatcher().withCoroutineCounter()

    @get:Rule
    val composeTestRule =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = kosmos.testScope.coroutineContext)
        )

    @Before
    fun setUp() {
        kosmos.run {
            // Need to evaluate this so it starts the Kairos network before the compose runtime
            // kicks off because, if we don't, the compose runtime will call a codepath that
            // eventually reads from a Kairos value and that's verbotten if the network isn't
            // active.
            mobileIconsViewModelKairos
            runCurrent()

            // Start relevant CoreStartables here. Feel free to add more.
            sceneContainerStartable.start()

            // Set up the Compose content these tests all use.
            composeTestRule.setContent { TestSceneContainer(modifier = Modifier.fillMaxSize()) }
            composeTestRule.waitForIdle()
            runCurrent()
        }
    }

    @Test
    fun lockscreen_initialScene() = kosmos.runTest {
        assertTransitionIdle(Scenes.Lockscreen)

        reportCoroutineCount()
    }

    @Test
    fun showBouncer_manualTransition() = kosmos.runTest {
        assertTransitionIdle(Scenes.Lockscreen)

        reportCoroutineCount { bringUpBouncerOverLockscreen() }
    }

    @Test
    fun hideBouncer_manualTransition() = kosmos.runTest {
        assertTransitionIdle(Scenes.Lockscreen)
        bringUpBouncerOverLockscreen()

        reportCoroutineCount { dismissBouncer() }
    }

    @Test
    fun unlockDevice_fromPrimaryBouncer() = kosmos.runTest {
        bringUpBouncerOverLockscreen()

        reportCoroutineCount { enterPinCredentialsAndUnlock() }
    }

    @Test
    fun expandShade_overLockscreen() = kosmos.runTest {
        assertTransitionIdle(Scenes.Lockscreen)

        reportCoroutineCount {
            composeTestRule.onLargestRoot().performTouchInput {
                swipeDown(startY = (centerY + top) / 2, endY = bottom)
            }
            composeTestRule.waitForIdle()
            assertTransitionIdle(Scenes.Shade)
        }
    }

    @Test
    fun collapseShade_overLockscreen() = kosmos.runTest {
        assertTransitionIdle(Scenes.Lockscreen)
        composeTestRule.onLargestRoot().performTouchInput {
            swipeDown(startY = (centerY - top) / 2, endY = bottom)
        }
        composeTestRule.waitForIdle()
        assertTransitionIdle(Scenes.Shade)

        reportCoroutineCount {
            composeTestRule.swipeUpFromBottom()
            assertTransitionIdle(Scenes.Lockscreen)
        }
    }

    @Test
    fun expandQs_overLockscreen() = kosmos.runTest {
        assertTransitionIdle(Scenes.Lockscreen)

        reportCoroutineCount {
            composeTestRule.swipeDownFromTopCenter()
            assertTransitionIdle(Scenes.QuickSettings)
        }
    }

    @Test
    fun collapseQs_overLockscreen() = kosmos.runTest {
        assertTransitionIdle(Scenes.Lockscreen)
        composeTestRule.swipeDownFromTopCenter()
        assertTransitionIdle(Scenes.QuickSettings)

        reportCoroutineCount {
            composeTestRule.swipeUpFromBottom()
            assertTransitionIdle(Scenes.Lockscreen)
        }
    }

    @Test
    fun expandShade_overGone() = kosmos.runTest {
        bringUpBouncerOverLockscreenAndUnlock()

        reportCoroutineCount { expandShade() }
    }

    @Test
    fun collapseShade_overGone() = kosmos.runTest {
        bringUpBouncerOverLockscreenAndUnlock()
        expandShade()

        reportCoroutineCount { collapseShade(Scenes.Gone) }
    }

    @Test
    fun expandQs_overGone() = kosmos.runTest {
        bringUpBouncerOverLockscreenAndUnlock()

        reportCoroutineCount { expandQs() }
    }

    @Test
    fun collapseQs_overGone() = kosmos.runTest {
        bringUpBouncerOverLockscreenAndUnlock()
        expandQs()

        reportCoroutineCount { collapseQs(expectedSceneAfterCollapse = Scenes.Gone) }
    }

    /**
     * Brings up the bouncer and unlocks the device by entering the PIN code.
     *
     * **Assumption:** the current scene is the lock screen scene.
     */
    private fun Kosmos.bringUpBouncerOverLockscreenAndUnlock() {
        bringUpBouncerOverLockscreen()
        enterPinCredentialsAndUnlock()
    }

    /**
     * Brings up the bouncer.
     *
     * **Assumption:** the current scene is the lock screen scene.
     */
    private fun Kosmos.bringUpBouncerOverLockscreen() {
        assertTransitionIdle(Scenes.Lockscreen)
        composeTestRule.swipeUpFromBottom()
        assertTransitionIdle(Scenes.Lockscreen, Overlays.Bouncer)
    }

    /**
     * Dismisses the bouncer and asserts the system returned to [expectedScene].
     *
     * **Assumption:** the bouncer overlay is currently showing.
     */
    private fun Kosmos.dismissBouncer(expectedScene: SceneKey = Scenes.Lockscreen) {
        assertTransitionIdle(expectedScene, Overlays.Bouncer)
        composeTestRule.swipeDownFromTopCenter()
        assertTransitionIdle(expectedScene)
    }

    /**
     * Performs a PIN unlock on the primary bouncer.
     *
     * This method assumes that the [bouncer overlay][Overlays.Bouncer] is already showing and that
     * it uses the PIN bouncer. The method asserts that the bouncer overlay is showing on top of the
     * [expectedSceneBeforeUnlocking] scene.
     *
     * **Assumption:** the bouncer overlay is currently showing.
     */
    private fun Kosmos.enterPinCredentialsAndUnlock(
        expectedSceneBeforeUnlocking: SceneKey = Scenes.Lockscreen
    ) {
        assertTransitionIdle(expectedSceneBeforeUnlocking, Overlays.Bouncer)
        FakeAuthenticationRepository.DEFAULT_PIN.forEach { digit ->
            composeTestRule.onNodeWithText("$digit").performClick()
        }
        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.keyboardview_keycode_enter))
            .performClick()
        composeTestRule.waitForIdle()
        assertTransitionIdle(Scenes.Gone)
    }

    /** Expands to the shade scene. */
    private fun Kosmos.expandShade() {
        val currentScene = sceneInteractor.currentSceneAsState
        if (currentScene == Scenes.Lockscreen) {
            composeTestRule.onLargestRoot().performTouchInput {
                swipeDown(startY = (centerY - top) / 2, endY = bottom)
            }
            composeTestRule.waitForIdle()
        } else {
            composeTestRule.swipeDownFromTopCenter()
        }
        assertTransitionIdle(Scenes.Shade)
    }

    /**
     * Collapses to the shade scene and asserts that the system returned to
     * [expectedSceneAfterCollapse].
     *
     * **Assumption:** the shade is the current scene.
     */
    private fun Kosmos.collapseShade(expectedSceneAfterCollapse: SceneKey) {
        assertTransitionIdle(Scenes.Shade)
        composeTestRule.swipeUpFromBottom()
        assertTransitionIdle(expectedSceneAfterCollapse)
    }

    /** Expands straight to the QS scene (skips the shade). */
    private fun Kosmos.expandQs() {
        val currentScene = sceneInteractor.currentSceneAsState
        if (currentScene == Scenes.Lockscreen) {
            composeTestRule.swipeDownFromTopCenter()
        } else {
            // Two finger swipe from the top edge:
            composeTestRule.onLargestRoot().performTouchInput {
                val durationMillis = 200L
                multiTouchSwipe(
                    curves =
                        listOf(
                            {
                                lerp(
                                    start = topCenter,
                                    stop = bottomCenter,
                                    fraction = it.toFloat() / durationMillis,
                                )
                            },
                            {
                                lerp(
                                    start = topCenter,
                                    stop = bottomCenter,
                                    fraction = it.toFloat() / durationMillis,
                                )
                            },
                        )
                )
            }
            composeTestRule.swipeDownFromTopCenter()
        }
        assertTransitionIdle(Scenes.QuickSettings)
    }

    /**
     * Collapses to the QS scene and asserts that the system returned to
     * [expectedSceneAfterCollapse].
     *
     * **Assumption:** QS is the current scene.
     */
    private fun Kosmos.collapseQs(expectedSceneAfterCollapse: SceneKey) {
        assertTransitionIdle(Scenes.QuickSettings)
        composeTestRule.swipeUpFromBottom()
        assertTransitionIdle(expectedSceneAfterCollapse)
    }

    /** Asserts that the current scene is [scene] and the current overlays are [overlays]. */
    private fun Kosmos.assertTransitionIdle(scene: SceneKey, vararg overlays: OverlayKey) {
        fun Set<OverlayKey>.format(): String {
            return if (isNotEmpty()) {
                "overlays=${joinToString { it.debugName }}."
            } else {
                "overlays=[none]"
            }
        }

        fun TransitionState.format(): String {
            return buildString {
                append("scene=${currentScene.debugName}, ")
                append(currentOverlays.format())
                (this@format as? TransitionState.Transition)?.let {
                    append(" Transitioning from ${fromContent.debugName} to ${toContent.debugName}")
                }
            }
        }

        assertWithMessageBuilder {
                "expected: scene=${scene.debugName}, overlays=${overlays.toSet().format()}," +
                    " actual: ${sceneInteractor.transitionState.format()}"
            }
            .that(
                sceneInteractor.transitionState.isIdle(scene) &&
                    sceneInteractor.transitionState.currentOverlays == overlays.toSet()
            )
            .isTrue()
    }

    /** Reports (to test instrumentation) the number of coroutines created by running [block]. */
    private fun Kosmos.reportCoroutineCount(block: suspend Kosmos.() -> Unit = {}) {
        val coroutineCount = composeTestRule.runOnUiThread {
            runBlocking { countCoroutines(block = block) }
        }

        InstrumentationRegistry.getInstrumentation()
            .sendStatus(
                /* resultCode= */ 0,
                /* results= */ Bundle().apply { putInt(COROUTINE_COUNT, coroutineCount) },
            )
    }

    /** The SceneContainer (inside a SceneContainerContainer, naturally!) */
    @Composable
    private fun Kosmos.TestSceneContainer(modifier: Modifier = Modifier) {
        CompositionLocalProvider(LocalContext provides mContext) {
            Box(modifier = modifier) {
                val viewModel =
                    rememberViewModel(traceName = "sceneContainerViewModel") {
                        sceneContainerViewModelFactory.create(motionEventHandlerReceiver = {})
                    }
                val bouncerCoordinator = remember { BouncerSceneTransitionCoordinator(viewModel) }
                SceneContainerContainer(
                    windowInsets = remember { mutableStateOf(null) },
                    tintedIconManagerFactory = tintedIconManagerFactory,
                    tunableRegistry = tunableRegistry,
                    modifier = Modifier.fillMaxSize(),
                ) { modifier ->
                    SceneContainer(
                        viewModel = viewModel,
                        sceneByKey = scenesByKey,
                        overlayByKey = overlayByKey,
                        initialSceneKey = sceneContainerConfig.initialSceneKey,
                        transitionsBuilder = sceneContainerConfig.transitionsBuilder,
                        dataSourceDelegator = sceneDataSourceDelegator,
                        sharedNotificationContainerBinderNotifier =
                            sharedNotificationContainerBinderNotifier,
                        sceneJankMonitorFactory = sceneJankMonitorFactory,
                        sceneTransitionLatencyMonitor = sceneTransitionLatencyMonitor,
                        onTransitionStart = { transition, animationScope ->
                            bouncerCoordinator.onMainContainerTransitionStart(
                                transition,
                                animationScope,
                            )
                        },
                        onSnap = { idle ->
                            bouncerCoordinator.onMainContainerSnap(
                                idle.currentOverlays.contains(Overlays.Bouncer)
                            )
                        },
                        modifier = modifier,
                    )
                }

                SceneContainerContainer(
                    windowInsets = remember { mutableStateOf(null) },
                    tintedIconManagerFactory = tintedIconManagerFactory,
                    tunableRegistry = tunableRegistry,
                    modifier = Modifier.fillMaxSize(),
                ) { modifier ->
                    BouncerSceneContainer(
                        viewModel = viewModel,
                        state = bouncerCoordinator.bouncerSceneContainerState,
                        bouncerOverlay = overlayByKey[Overlays.Bouncer]!!,
                        modifier = modifier,
                        toBouncerTransitionViewModel = toBouncerTransitionViewModel,
                    )
                }
            }
        }
    }

    companion object {
        private const val COROUTINE_COUNT = "coroutine_count"
    }
}
