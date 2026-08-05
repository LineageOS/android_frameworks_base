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

package com.android.systemui.integration.compose.qs

import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.plugins.activityStarter
import com.android.systemui.qs.panels.domain.interactor.qsShadeComponentsInteractor
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.qs.pipeline.domain.interactor.currentTilesInteractor
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.ui.composable.quickSettingsShadeOverlay
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.WithSceneContainerPreloadedResources
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.whenever
import platform.test.motion.compose.values.EnableMotionTestValueCollection

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@EnableSceneContainer
@EnableFlags(Flags.FLAG_QS_LAYOUT_MODE, Flags.FLAG_DUAL_SHADE)
@SystemUiIntegrationTest
class QsLayoutModeDualShadeTest : AbstractQsLayoutModeTest() {
    @Before
    fun setup() {
        val tiles =
            listOf(
                    "$PREFIX_SMALL:1",
                    "$PREFIX_SMALL:2",
                    "$PREFIX_LARGE:3",
                    "$PREFIX_SMALL:4",
                    "$PREFIX_LARGE:5",
                    "$PREFIX_LARGE:6",
                    "$PREFIX_SMALL:7",
                    "$PREFIX_SMALL:8",
                    "$PREFIX_LARGE:9",
                )
                .map(TileSpec::create)

        kosmos.apply {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))
            whenever(activityStarter.postQSRunnableDismissingKeyguard(any())).doAnswer {
                (it.getArgument(0) as Runnable).run()
            }

            enableDualShade()
            currentTilesInteractor.setTiles(tiles)

            // Force initial ordering for Dual Shade: BRIGHTNESS, TILES_GRID, MEDIA
            val defaultOrdering = QsShadeComponentOrdering(listOf(BRIGHTNESS, TILES_GRID, MEDIA))
            qsShadeComponentsInteractor.setQsDualShadeComponents(defaultOrdering)
            runCurrent()
        }
    }

    override val currentOrdering: List<QsShadeComponent>
        get() = kosmos.qsShadeComponentsInteractor.qsDualShadeComponents.value.elements

    override val qsPagerTag: String
        get() = "com.android.systemui:id/quick_settings_panel"

    override fun setupQsContent() {
        composeTestRule.setContent {
            WithSceneContainerPreloadedResources(
                viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                sharedNotificationContainerBinderNotifier =
                    kosmos.sharedNotificationContainerBinderNotifier,
            ) {
                PlatformTheme {
                    EnableMotionTestValueCollection {
                        WithStatusIconContext(kosmos.tintedIconManagerFactory) {
                            TestContentScope(currentScene = Scenes.Gone) {
                                with(kosmos.quickSettingsShadeOverlay) { Content(Modifier) }
                            }
                        }
                    }
                }
            }
        }
        runCurrentAndIdle()
    }
}
