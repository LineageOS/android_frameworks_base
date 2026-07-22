/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.notifications.ui

import android.platform.test.annotations.MotionTest
import android.testing.TestableLooper.RunWithLooper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.dynamiccolors.DynamicColorsVersion
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.remedia.data.repository.fakeActiveMedia
import com.android.systemui.media.remedia.data.repository.fakeMediaRepository
import com.android.systemui.media.remedia.data.repository.mediaPipelineRepository
import com.android.systemui.motion.createSysUiComposeMotionTestRule
import com.android.systemui.notifications.ui.composable.Notifications.Elements.NotificationScrim
import com.android.systemui.notifications.ui.viewmodel.notificationScrimViewModel
import com.android.systemui.qs.composefragment.dagger.usingMediaInComposeFragment
import com.android.systemui.qs.pipeline.domain.interactor.currentTilesInteractor
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.initialSceneKey
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.GoneScene
import com.android.systemui.scene.ui.composable.SceneContainer
import com.android.systemui.scene.ui.composable.sceneContainerSetup
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.ui.composable.ShadeScene
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.notificationScrollViewModel
import com.android.systemui.testKosmos
import kotlin.math.PI
import kotlin.math.cos
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.motion.compose.ComposeRecordingSpec
import platform.test.motion.compose.MotionControl
import platform.test.motion.compose.asDataPoint
import platform.test.motion.compose.recordMotion
import platform.test.motion.golden.asDataPoint
import platform.test.screenshot.DeviceEmulationSpec
import platform.test.screenshot.Displays

/**
 * Integration test for the Notification Stack Placeholder within the Single Shade.
 *
 * This test creates a functional [SceneContainer] with [GoneScene] and [ShadeScene], backed by
 * [testKosmos] fakes. It performs touch gestures and records data points:
 * 1. The actual on-screen position and bounds of the [NotificationScrim] UI element.
 * 2. The stack placeholder's position reported to its view models.
 */
@RunWith(AndroidJUnit4::class)
@MotionTest
@LargeTest
@EnableSceneContainer
@RunWithLooper
class StackPlaceholderInSingleShadeIntegrationTest : SysuiTestCase() {

    val kosmos = testKosmos()

    @get:Rule
    val motionTestRule =
        createSysUiComposeMotionTestRule(
            kosmos,
            DeviceEmulationSpec(Displays.Phone),
            dynamicColorsVersion = DynamicColorsVersion.V1,
        )

    @Before
    fun setupSceneContainer() {
        kosmos.initialSceneKey = Scenes.Gone
        kosmos.usingMediaInComposeFragment = true
        kosmos.enableSingleShade()
        kosmos.currentTilesInteractor.setTiles(List(4) { i -> TileSpec.create("Tile#$i") })
    }

    fun setupMediaForShade() {
        kosmos.fakeMediaRepository.currentMedia = mutableStateListOf(kosmos.fakeActiveMedia)
        val userMedia = MediaData(active = true)
        kosmos.mediaPipelineRepository.addCurrentUserMediaEntry(userMedia)
    }

    @Test
    fun swipeDownToOpenSingleShade_recordPlaceholderPosition() {
        assertShadeMotion { performSwipe() }
    }

    @Test
    fun swipeDownToOpenSingleShadeWithMedia_recordPlaceholderPosition() {
        setupMediaForShade()
        assertShadeMotion { performSwipe() }
    }

    /**
     * Swipe down across the whole screen with an ease-in, ease-out curve, that decelerates to zero
     * velocity, resulting in a very little overscroll.
     */
    private fun TouchInjectionScope.performSwipe() {
        swipe(
            curve = {
                val progress = it / 200f
                val easedProgress = (1 - cos(progress * PI).toFloat()) / 2f
                Offset(centerX, lerp(top, bottom, easedProgress))
            },
            durationMillis = 200,
        )
    }

    @Test
    fun flingDownToOpenSingleShade_recordPlaceholderPosition() {
        assertShadeMotion { performSwipeWithVelocity() }
    }

    @Test
    fun flingDownToOpenSingleShadeWithMedia_recordPlaceholderPosition() {
        setupMediaForShade()
        assertShadeMotion { performSwipeWithVelocity() }
    }

    /** Fling down half-screen with high exit velocity to trigger an overscroll. */
    private fun TouchInjectionScope.performSwipeWithVelocity() {
        swipeWithVelocity(
            start = topCenter,
            end = center,
            durationMillis = 100,
            endVelocity = 6000.dp.toPx(),
        )
    }

    private fun assertShadeMotion(performGesture: TouchInjectionScope.() -> Unit) {
        val sceneContainerSetup = kosmos.sceneContainerSetup

        val motion =
            motionTestRule.recordMotion(
                content = { sceneContainerSetup.Content(Modifier) },
                recordingSpec =
                    ComposeRecordingSpec(
                        MotionControl(delayReadyToPlay = { awaitIdle() }) {
                            performTouchInputAsync(onRoot()) { performGesture() }
                            // TODO: b/532078571 - awaitIdle instead, but that makes the test
                            //  capture more frames, so do this in a separate change.
                            awaitCondition { kosmos.sceneInteractor.transitionState.isIdle() }
                        },
                        recordBefore = false,
                        recordAfter = false,
                    ) {
                        val notificationScrimViewModel = kosmos.notificationScrimViewModel
                        val notificationScrollViewModel = kosmos.notificationScrollViewModel
                        feature("scrim_position") {
                            notificationScrimViewModel.scrimBoundsInWindow?.topLeft.asDataPoint()
                        }
                        feature("scrim_size") {
                            notificationScrimViewModel.scrimBoundsInWindow?.size.asDataPoint()
                        }
                        feature(name = "stack_scroll_top") {
                            notificationScrollViewModel.stackScrollTop.value.asDataPoint()
                        }
                        feature(name = "stack_bounds") {
                            notificationScrollViewModel.stackBounds.value.asDataPoint()
                        }
                    },
            )

        motionTestRule.assertThat(motion).timeSeriesMatchesGolden()
    }
}
