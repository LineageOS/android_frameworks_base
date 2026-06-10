/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.scene.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.domain.interactor.biometricUnlockInteractor
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.scene.data.model.asIterable
import com.android.systemui.scene.data.model.sceneStackOf
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.phone.BiometricUnlockController
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.flow.flowOf
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class SceneBackInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val underTest by lazy { kosmos.sceneBackInteractor }

    @Test
    fun navigateToQs_thenBack_whileLocked() =
        kosmos.runTest {
            enableSingleShade()
            sceneContainerStartable.start()

            assertRoute(
                RouteNode(Scenes.Lockscreen, null),
                RouteNode(Scenes.Shade, Scenes.Lockscreen),
                RouteNode(Scenes.QuickSettings, Scenes.Shade),
                RouteNode(Scenes.Shade, Scenes.Lockscreen),
                RouteNode(Scenes.Lockscreen, null),
            )
        }

    @Test
    fun navigateToQs_thenUnlock() =
        kosmos.runTest {
            enableSingleShade()
            sceneContainerStartable.start()

            assertRoute(
                RouteNode(Scenes.Lockscreen, null),
                RouteNode(Scenes.Shade, Scenes.Lockscreen),
                RouteNode(Scenes.QuickSettings, Scenes.Shade, unlockDevice = true),
                RouteNode(Scenes.Gone, null),
            )
        }

    @Test
    fun navigateToQs_skippingShade_thenBack_whileLocked() =
        kosmos.runTest {
            enableSingleShade()
            sceneContainerStartable.start()

            assertRoute(
                RouteNode(Scenes.Lockscreen, null),
                RouteNode(Scenes.QuickSettings, Scenes.Lockscreen),
                RouteNode(Scenes.Lockscreen, null),
            )
        }

    @Test
    fun navigateToQs_skippingShade_thenBack_thenShade_whileLocked() =
        kosmos.runTest {
            enableSingleShade()
            sceneContainerStartable.start()

            assertRoute(
                RouteNode(Scenes.Lockscreen, null),
                RouteNode(Scenes.QuickSettings, Scenes.Lockscreen),
                RouteNode(Scenes.Lockscreen, null),
                RouteNode(Scenes.Shade, Scenes.Lockscreen),
            )
        }

    @Test
    fun navigateToQs_thenBack_whileUnlocked() =
        kosmos.runTest {
            enableSingleShade()
            sceneContainerStartable.start()
            unlockDevice()

            assertRoute(
                RouteNode(Scenes.Gone, null),
                RouteNode(Scenes.Shade, Scenes.Gone),
                RouteNode(Scenes.QuickSettings, Scenes.Shade),
                RouteNode(Scenes.Shade, Scenes.Gone),
                RouteNode(Scenes.Gone, null),
            )
        }

    @Test
    fun navigateToQs_skippingShade_thenBack_whileUnlocked() =
        kosmos.runTest {
            enableSingleShade()
            sceneContainerStartable.start()
            unlockDevice()

            assertRoute(
                RouteNode(Scenes.Gone, null),
                RouteNode(Scenes.QuickSettings, Scenes.Gone),
                RouteNode(Scenes.Gone, null),
            )
        }

    @Test
    fun navigateToQs_skippingShade_thenBack_thenShade_whileUnlocked() =
        kosmos.runTest {
            enableSingleShade()
            sceneContainerStartable.start()
            unlockDevice()

            assertRoute(
                RouteNode(Scenes.Gone, null),
                RouteNode(Scenes.QuickSettings, Scenes.Gone),
                RouteNode(Scenes.Gone, null),
                RouteNode(Scenes.Shade, Scenes.Gone),
            )
        }

    @Test
    fun updateBackStack() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Lockscreen, to = Scenes.Shade)
            underTest.onSceneChange(from = Scenes.Shade, to = Scenes.QuickSettings)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))

            underTest.updateBackStack("test") { stack ->
                // Reverse the stack, just to see if it can be done:
                sceneStackOf(*stack.asIterable().reversed().toTypedArray())
            }

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Lockscreen, Scenes.Shade))
        }

    @Test
    fun replaceLockscreenSceneOnBackStack_replacesLockscreenWithGone() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Lockscreen, to = Scenes.Shade)
            underTest.onSceneChange(from = Scenes.Shade, to = Scenes.QuickSettings)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))

            underTest.replaceLockscreenSceneOnBackStack("test")

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Gone))
        }

    @Test
    fun replaceLockscreenSceneOnBackStack_nothingToDo() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Gone, to = Scenes.Shade)
            underTest.onSceneChange(from = Scenes.Shade, to = Scenes.QuickSettings)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Gone))

            underTest.replaceLockscreenSceneOnBackStack("test")

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Gone))
        }

    @Test
    fun replaceGoneSceneOnBackStack_replacesGoneWithLockscreen() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Gone, to = Scenes.Shade)
            underTest.onSceneChange(from = Scenes.Shade, to = Scenes.QuickSettings)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Gone))

            underTest.replaceGoneSceneOnBackStack("test")

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))
        }

    @Test
    fun replaceGoneSceneOnBackStack_nothingToDo() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Lockscreen, to = Scenes.Shade)
            underTest.onSceneChange(from = Scenes.Shade, to = Scenes.QuickSettings)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))

            underTest.replaceGoneSceneOnBackStack("test")

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))
        }

    @Test
    fun addLockscreenToBackStack_empty() =
        kosmos.runTest {
            enableSingleShade()
            assertThat(underTest.backStack.value.asIterable().toList()).isEmpty()

            underTest.addLockscreenToBackStack("test")

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Lockscreen))
        }

    @Test
    fun addLockscreenToBackStack_replacesGone() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Gone, to = Scenes.Shade)
            underTest.onSceneChange(from = Scenes.Shade, to = Scenes.QuickSettings)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Gone))

            underTest.addLockscreenToBackStack("test")

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))
        }

    @Test
    fun addLockscreenToBackStack_alreadyLockscreen() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Lockscreen, to = Scenes.Shade)
            underTest.onSceneChange(from = Scenes.Shade, to = Scenes.QuickSettings)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))

            underTest.addLockscreenToBackStack("test")

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Shade, Scenes.Lockscreen))
        }

    @Test
    fun removeFromBackStack_removesMultipleScenes() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Lockscreen, to = Scenes.Dream)
            underTest.onSceneChange(from = Scenes.Dream, to = Scenes.Occluded)
            underTest.onSceneChange(from = Scenes.Occluded, to = Scenes.Shade)

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Occluded, Scenes.Dream, Scenes.Lockscreen))

            underTest.removeFromBackStack("test", Scenes.Occluded, Scenes.Dream)

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Lockscreen))
        }

    @Test
    fun removeFromBackStack_nothingToDo() =
        kosmos.runTest {
            enableSingleShade()
            underTest.onSceneChange(from = Scenes.Lockscreen, to = Scenes.Shade)
            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Lockscreen))

            underTest.removeFromBackStack("test", Scenes.Occluded, Scenes.Dream)

            assertThat(underTest.backStack.value.asIterable().toList())
                .isEqualTo(listOf(Scenes.Lockscreen))
        }

    private fun Kosmos.assertRoute(vararg route: RouteNode) {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        val backScene by collectLastValue(underTest.backScene)

        route.forEachIndexed { index, node ->
            sceneInteractor.changeScene(node.changeSceneTo, "SceneBackInteractorTest")
            sceneInteractor.setTransitionState(
                flowOf(ObservableTransitionState.Idle(node.changeSceneTo))
            )
            assertWithMessage("node at index $index currentScene mismatch")
                .that(currentScene)
                .isEqualTo(node.changeSceneTo)
            assertWithMessage("node at index $index backScene mismatch")
                .that(backScene)
                .isEqualTo(node.expectedBackScene)
            if (node.unlockDevice) {
                unlockDevice()
            }
        }
    }

    private fun Kosmos.unlockDevice() {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        kosmos.biometricUnlockInteractor.setBiometricUnlockState(
            unlockStateInt = BiometricUnlockController.MODE_DISMISS,
            biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
            userId = 0,
        )
        assertThat(currentScene).isEqualTo(Scenes.Gone)
    }

    private data class RouteNode(
        val changeSceneTo: SceneKey,
        val expectedBackScene: SceneKey? = null,
        val unlockDevice: Boolean = false,
    )
}
