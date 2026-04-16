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
import com.android.compose.animation.scene.OverlayKey
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.scene.initialSceneKey
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SceneDataSourceMigratorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val Kosmos.fromDataSource by Kosmos.Fixture { fakeSceneDataSource }
    private val Kosmos.toDataSource by
        Kosmos.Fixture {
            FakeSceneDataSource(initialSceneKey = initialSceneKey, testScope = testScope).apply {
                activateIn(testScope)
            }
        }

    @Test
    fun migrate_sceneSupported_transfersState() =
        kosmos.runTest {
            fromDataSource.changeScene(toScene = Scenes.Gone)

            SceneDataSourceMigrator.migrate(
                from = fromDataSource,
                to = toDataSource,
                supportedScenes = setOf(Scenes.Gone, initialSceneKey),
                supportedOverlays = emptySet(),
            )

            assertThat(toDataSource.currentScene.value).isEqualTo(Scenes.Gone)
        }

    @Test
    fun migrate_sceneNotSupported_doesNotTransferState() =
        kosmos.runTest {
            fromDataSource.changeScene(toScene = Scenes.Gone)

            SceneDataSourceMigrator.migrate(
                from = fromDataSource,
                to = toDataSource,
                supportedScenes = setOf(initialSceneKey), // Scenes.Gone not supported
                supportedOverlays = emptySet(),
            )

            // Should remain on initial scene
            assertThat(toDataSource.currentScene.value).isEqualTo(initialSceneKey)
        }

    @Test
    fun migrate_supportedScenesEmpty_doesNotTransferState() =
        kosmos.runTest {
            fromDataSource.changeScene(toScene = Scenes.Gone)

            SceneDataSourceMigrator.migrate(
                from = fromDataSource,
                to = toDataSource,
                supportedScenes = emptySet(),
                supportedOverlays = emptySet(),
            )

            // Should remain on initial scene
            assertThat(toDataSource.currentScene.value).isEqualTo(initialSceneKey)
        }

    @Test
    fun migrate_overlaysSupported_transfersState() =
        kosmos.runTest {
            val overlay = OverlayKey("overlay1")
            fromDataSource.showOverlay(overlay)

            SceneDataSourceMigrator.migrate(
                from = fromDataSource,
                to = toDataSource,
                supportedScenes = setOf(initialSceneKey),
                supportedOverlays = setOf(overlay),
            )

            assertThat(toDataSource.currentOverlays.value).containsExactly(overlay)
        }

    @Test
    fun migrate_overlaysNotSupported_filtersOut() =
        kosmos.runTest {
            val overlay1 = OverlayKey("overlay1")
            val overlay2 = OverlayKey("overlay2")
            fromDataSource.showOverlay(overlay1)
            fromDataSource.showOverlay(overlay2)

            SceneDataSourceMigrator.migrate(
                from = fromDataSource,
                to = toDataSource,
                supportedScenes = setOf(initialSceneKey),
                supportedOverlays = setOf(overlay1), // overlay2 not supported
            )

            assertThat(toDataSource.currentOverlays.value).containsExactly(overlay1)
        }

    @Test
    fun migrate_supportedOverlaysEmpty_doesNotTransferState() =
        kosmos.runTest {
            val overlay = OverlayKey("overlay1")
            fromDataSource.showOverlay(overlay)

            SceneDataSourceMigrator.migrate(
                from = fromDataSource,
                to = toDataSource,
                supportedScenes = setOf(initialSceneKey),
                supportedOverlays = emptySet(),
            )

            // Should remain empty (or whatever default toDataSource had, which is empty)
            assertThat(toDataSource.currentOverlays.value).isEmpty()
        }
}
