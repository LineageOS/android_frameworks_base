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

import android.platform.test.annotations.EnableFlags
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_UNIFIED_SHADE_DIMENSIONS)
class OverlayPanelTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()
    private val kosmos = testKosmos()

    @Test
    fun testClickInsidePanel_doesNotDismissShade() {
        var scrimClicked = false

        composeTestRule.setContent {
            PlatformTheme {
                WithSceneContainerPreloadedResources(
                    viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                    sharedNotificationContainerBinderNotifier =
                        kosmos.sharedNotificationContainerBinderNotifier,
                ) {
                    TestContentScope {
                        OverlayPanel(
                            panelElement = ElementKey("TestPanel"),
                            alignmentOnWideScreens = Alignment.End,
                            dimensions = ShadeDimens.QuickSettings,
                            statusBarHeightPx = 0,
                            enableTransparency = true,
                            addShadow = false,
                            onScrimClicked = { scrimClicked = true },
                            header = {},
                            content = {
                                Box(modifier = Modifier.size(200.dp).testTag("panel_content"))
                            },
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Clicking inside the panel content should consume the click and NOT trigger onScrimClicked
        composeTestRule.onNodeWithTag("panel_content").performClick()
        composeTestRule.waitForIdle()

        assertThat(scrimClicked).isFalse()
    }

    @Test
    fun testClickOutsidePanel_triggersOnScrimClicked() {
        var scrimClicked = false

        composeTestRule.setContent {
            PlatformTheme {
                WithSceneContainerPreloadedResources(
                    viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                    sharedNotificationContainerBinderNotifier =
                        kosmos.sharedNotificationContainerBinderNotifier,
                ) {
                    TestContentScope {
                        OverlayPanel(
                            panelElement = ElementKey("TestPanel"),
                            alignmentOnWideScreens = Alignment.End,
                            statusBarHeightPx = 0,
                            dimensions = ShadeDimens.QuickSettings,
                            enableTransparency = true,
                            addShadow = false,
                            onScrimClicked = { scrimClicked = true },
                            header = {},
                            content = {
                                Box(modifier = Modifier.size(200.dp).testTag("panel_content"))
                            },
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Clicking on the scrim outside the panel card should trigger onScrimClicked
        composeTestRule.onNodeWithTag("element:OverlayScrim").performClick()
        composeTestRule.waitForIdle()

        assertThat(scrimClicked).isTrue()
    }
}
