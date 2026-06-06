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

package com.android.systemui.scene.shared.model

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class NoOpSceneDataSourceTest : SysuiTestCase() {
    val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { NoOpSceneDataSource(Scenes.Lockscreen) }

    @Test
    fun currentScene_initialValue() =
        kosmos.runTest {
            val currentScene by collectLastValue(underTest.currentScene)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun currentScene_updatesOnChangeScene() =
        kosmos.runTest {
            val currentScene by collectLastValue(underTest.currentScene)

            underTest.changeScene(Scenes.Gone)

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun currentOverlays_initialValue() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(underTest.currentOverlays)
            assertThat(currentOverlays).isEmpty()
        }

    @Test
    fun currentOverlays_updatesOnShowOverlay() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(underTest.currentOverlays)

            underTest.showOverlay(Overlays.Bouncer)

            assertThat(currentOverlays).containsExactly(Overlays.Bouncer)
        }

    @Test
    fun currentOverlays_updatesOnHideOverlay() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(underTest.currentOverlays)

            underTest.showOverlay(Overlays.Bouncer)
            underTest.hideOverlay(Overlays.Bouncer)

            assertThat(currentOverlays).isEmpty()
        }

    @Test
    fun currentOverlays_updatesOnReplaceOverlay() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(underTest.currentOverlays)

            underTest.showOverlay(Overlays.Bouncer)
            underTest.replaceOverlay(from = Overlays.Bouncer, to = Overlays.NotificationsShade)

            assertThat(currentOverlays).containsExactly(Overlays.NotificationsShade)
        }

    @Test
    fun instantlyTransitionTo_updatesSceneAndOverlays() =
        kosmos.runTest {
            val currentScene by collectLastValue(underTest.currentScene)
            val currentOverlays by collectLastValue(underTest.currentOverlays)

            underTest.instantlyTransitionTo(scene = Scenes.Gone, overlays = setOf(Overlays.Bouncer))

            assertThat(currentScene).isEqualTo(Scenes.Gone)
            assertThat(currentOverlays).containsExactly(Overlays.Bouncer)
        }

    @Test
    fun currentOverlays_preservesInsertionOrder() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(underTest.currentOverlays)

            underTest.showOverlay(Overlays.Bouncer)
            underTest.showOverlay(Overlays.NotificationsShade)

            assertThat(currentOverlays)
                .containsExactly(Overlays.Bouncer, Overlays.NotificationsShade)
                .inOrder()
        }

    @Test
    fun currentOverlays_replaceOverlay_movesToLast() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(underTest.currentOverlays)

            underTest.showOverlay(Overlays.Bouncer)
            underTest.showOverlay(Overlays.NotificationsShade)

            underTest.replaceOverlay(from = Overlays.Bouncer, to = Overlays.QuickSettingsShade)

            assertThat(currentOverlays)
                .containsExactly(Overlays.NotificationsShade, Overlays.QuickSettingsShade)
                .inOrder()
        }
}
