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

import android.graphics.Rect
import android.graphics.Region
import android.platform.test.annotations.EnableFlags
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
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
import com.android.systemui.statusbar.layout.ui.viewmodel.appHandlesViewModel
import com.android.systemui.statusbar.layout.ui.viewmodel.fakeWindowDecorations
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.phone.ui.statusBarIconController
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.defaultDisplayHomeStatusBarViewModelFactory
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.largeScreenStatusBarViewModelFactory
import com.android.systemui.testKosmosNew
import com.android.window.flags.Flags as WindowFlags
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleIdentifier
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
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
                    appHandlesViewModel = kosmos.appHandlesViewModel,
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
                    appHandlesViewModel = kosmos.appHandlesViewModel,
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
                    appHandlesViewModel = kosmos.appHandlesViewModel,
                    modifier = Modifier.testTag(DESKTOP_STATUS_BAR_TAG),
                )
            }
        }

        composeTestRule.onNodeWithTag(DESKTOP_STATUS_BAR_TAG).performMouseInput { enter(center) }

        verify(viewModel).onStatusBarHoverChanged(eq(true), any(), any())
    }

    @Test
    @EnableFlags(WindowFlags.FLAG_REMOVE_STATUS_BAR_INPUT_LAYER_ON_DESKTOP)
    fun touchableExclusionRegion_emptyExclusionRegion_touchableRegionSetToStatusBarBounds() {
        val statusBarBounds = Rect(0, 0, 100, 100)
        val mockViewTreeObserver = mock<ViewTreeObserver>()
        val mockView =
            mock<View>().apply {
                whenever(this.viewTreeObserver).thenReturn(mockViewTreeObserver)
                whenever(this.getBoundsOnScreen(any())).thenAnswer { invocation ->
                    (invocation.arguments[0] as Rect).set(statusBarBounds)
                    null
                }
            }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalView provides mockView) {
                WithSceneContainerPreloadedResources(
                    viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                    sharedNotificationContainerBinderNotifier =
                        kosmos.sharedNotificationContainerBinderNotifier,
                ) {
                    DesktopStatusBar(
                        viewModel = kosmos.defaultDisplayHomeStatusBarViewModelFactory.create(),
                        largeScreenViewModel =
                            kosmos.largeScreenStatusBarViewModelFactory.create(context.displayId),
                        clockViewModelFactory = kosmos.clockViewModelFactory,
                        statusBarIconController = kosmos.statusBarIconController,
                        iconManagerFactory = tintedIconManagerFactory,
                        iconViewStore = null,
                        appHandlesViewModel = kosmos.appHandlesViewModel,
                        modifier = Modifier.testTag(DESKTOP_STATUS_BAR_TAG),
                    )
                }
            }
        }

        val listenerCaptor = argumentCaptor<ViewTreeObserver.OnComputeInternalInsetsListener>()
        verify(mockViewTreeObserver).addOnComputeInternalInsetsListener(listenerCaptor.capture())

        val listener = listenerCaptor.firstValue
        val inoutInfo = ViewTreeObserver.InternalInsetsInfo()
        listener.onComputeInternalInsets(inoutInfo)

        assertThat(inoutInfo.touchableRegion.bounds).isEqualTo(statusBarBounds)
    }

    @Test
    @EnableFlags(WindowFlags.FLAG_REMOVE_STATUS_BAR_INPUT_LAYER_ON_DESKTOP)
    fun touchableExclusionRegion_flagEnabled_excludesAppHandles() {
        val statusBarBounds = Rect(0, 0, 100, 100)
        val mockViewTreeObserver = mock<ViewTreeObserver>()
        val mockView =
            mock<View>().apply {
                whenever(this.viewTreeObserver).thenReturn(mockViewTreeObserver)
                whenever(this.getBoundsOnScreen(any())).thenAnswer { invocation ->
                    (invocation.arguments[0] as Rect).set(statusBarBounds)
                    null
                }
            }

        val appHandleBounds = Rect(400, 0, 600, 100)
        kosmos.fakeWindowDecorations.setAppHandles(
            mapOf(
                1 to
                    AppHandleIdentifier(
                        rect = appHandleBounds,
                        displayId = context.displayId,
                        taskId = 1,
                        windowingMode =
                            AppHandleIdentifier.AppHandleWindowingMode
                                .APP_HANDLE_WINDOWING_MODE_FULLSCREEN,
                    )
            )
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalView provides mockView) {
                WithSceneContainerPreloadedResources(
                    viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                    sharedNotificationContainerBinderNotifier =
                        kosmos.sharedNotificationContainerBinderNotifier,
                ) {
                    DesktopStatusBar(
                        viewModel = kosmos.defaultDisplayHomeStatusBarViewModelFactory.create(),
                        largeScreenViewModel =
                            kosmos.largeScreenStatusBarViewModelFactory.create(context.displayId),
                        clockViewModelFactory = kosmos.clockViewModelFactory,
                        statusBarIconController = kosmos.statusBarIconController,
                        iconManagerFactory = tintedIconManagerFactory,
                        iconViewStore = null,
                        appHandlesViewModel = kosmos.appHandlesViewModel,
                        modifier = Modifier.testTag(DESKTOP_STATUS_BAR_TAG),
                    )
                }
            }
        }

        val listenerCaptor = argumentCaptor<ViewTreeObserver.OnComputeInternalInsetsListener>()
        verify(mockViewTreeObserver).addOnComputeInternalInsetsListener(listenerCaptor.capture())

        val listener = listenerCaptor.firstValue
        val inoutInfo = ViewTreeObserver.InternalInsetsInfo()
        listener.onComputeInternalInsets(inoutInfo)

        val expectedRegion =
            Region(statusBarBounds).apply { op(appHandleBounds, Region.Op.DIFFERENCE) }

        assertThat(inoutInfo.touchableRegion).isEqualTo(expectedRegion)
    }

    companion object {
        private const val DESKTOP_STATUS_BAR_TAG = "DesktopStatusBar"
    }
}
