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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.platform.test.annotations.EnableFlags
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.clock.ui.viewmodel.clockViewModelFactory
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.ui.composable.WithSceneContainerPreloadedResources
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.phone.ui.statusBarIconController
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.defaultDisplayHomeStatusBarViewModelFactory
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.largeScreenStatusBarViewModelFactory
import com.android.systemui.testKosmosNew
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_STATUS_BAR_FOR_DESKTOP)
class DesktopStatusBarTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    @get:Rule
    val composeTestRule =
        createComposeRule(
            effectContext = kosmos.testScope.coroutineContext[TestCoroutineScheduler]!!
        )

    private val tintedIconManagerFactory = mock<TintedIconManager.Factory>()

    @Before
    fun setUp() {
        whenever(tintedIconManagerFactory.create(any(), any())).thenReturn(mock())
    }

    @Test
    fun spacer_capturesClicksWithoutBeingFocusable() {
        val viewModel = kosmos.defaultDisplayHomeStatusBarViewModelFactory.create()
        composeTestRule.setContent {
            WithSceneContainerPreloadedResources(
                viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                sharedNotificationContainerBinderNotifier =
                    kosmos.sharedNotificationContainerBinderNotifier,
            ) {
                DesktopStatusBar(
                    viewModel = viewModel,
                    largeScreenViewModel =
                        kosmos.largeScreenStatusBarViewModelFactory.create(context.displayId),
                    clockViewModelFactory = kosmos.clockViewModelFactory,
                    statusBarIconController = kosmos.statusBarIconController,
                    iconManagerFactory = tintedIconManagerFactory,
                    iconViewStore = null,
                    modifier = Modifier.testTag(DESKTOP_STATUS_BAR_TAG),
                )
            }
        }

        // We use performClick() which triggers the tap gesture if clickable modifier isn't present
        // Since we replaced it with detectTapGestures, performClick() still works!
        composeTestRule.onNodeWithTag("DesktopStatusBarSpacer").performClick()

        // Assert that the spacer does not have focusable semantic.
        // If it was clickable, it would also be focusable. Since it uses pointerInput, it
        // shouldn't.
        composeTestRule.onNodeWithTag("DesktopStatusBarSpacer").assert(isFocusable().not())
    }

    @Test
    fun desktopStatusBar_ignoresNonMouseEventsForHover() {
        val viewModel = spy(kosmos.defaultDisplayHomeStatusBarViewModelFactory.create())
        composeTestRule.setContent {
            WithSceneContainerPreloadedResources(
                viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                sharedNotificationContainerBinderNotifier =
                    kosmos.sharedNotificationContainerBinderNotifier,
            ) {
                DesktopStatusBar(
                    viewModel = viewModel,
                    largeScreenViewModel =
                        kosmos.largeScreenStatusBarViewModelFactory.create(context.displayId),
                    clockViewModelFactory = kosmos.clockViewModelFactory,
                    statusBarIconController = kosmos.statusBarIconController,
                    iconManagerFactory = tintedIconManagerFactory,
                    iconViewStore = null,
                    modifier = Modifier.testTag(DESKTOP_STATUS_BAR_TAG),
                )
            }
        }

        composeTestRule.onNodeWithTag(DESKTOP_STATUS_BAR_TAG).performTouchInput {
            down(center)
            up()
        }

        verify(viewModel, never()).onStatusBarHoverChanged(any(), any(), any())
    }

    @Test
    fun desktopStatusBar_respondsToMouseEventsForHover() {
        val viewModel = spy(kosmos.defaultDisplayHomeStatusBarViewModelFactory.create())
        composeTestRule.setContent {
            WithSceneContainerPreloadedResources(
                viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                sharedNotificationContainerBinderNotifier =
                    kosmos.sharedNotificationContainerBinderNotifier,
            ) {
                DesktopStatusBar(
                    viewModel = viewModel,
                    largeScreenViewModel =
                        kosmos.largeScreenStatusBarViewModelFactory.create(context.displayId),
                    clockViewModelFactory = kosmos.clockViewModelFactory,
                    statusBarIconController = kosmos.statusBarIconController,
                    iconManagerFactory = tintedIconManagerFactory,
                    iconViewStore = null,
                    modifier = Modifier.testTag(DESKTOP_STATUS_BAR_TAG),
                )
            }
        }

        composeTestRule.onNodeWithTag(DESKTOP_STATUS_BAR_TAG).performMouseInput { enter(center) }

        verify(viewModel).onStatusBarHoverChanged(eq(true), any(), any())
    }

    companion object {
        private const val DESKTOP_STATUS_BAR_TAG = "DesktopStatusBar"
    }
}
