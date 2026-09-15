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

import android.app.StatusBarManager.DISABLE2_NONE
import android.app.StatusBarManager.DISABLE_NONE
import android.app.StatusBarManager.DISABLE_SYSTEM_INFO
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.ui.composable.AgentIcon
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.clock.ui.viewmodel.clockViewModelFactory
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.fakeDarkIconDispatcher
import com.android.systemui.scene.ui.view.mockShadeRootView
import com.android.systemui.statusbar.core.StatusBarEventForwardingModernization
import com.android.systemui.statusbar.disableflags.data.repository.fakeDisableFlagsRepository
import com.android.systemui.statusbar.disableflags.shared.model.DisableFlagsModel
import com.android.systemui.statusbar.events.domain.interactor.systemStatusEventAnimationInteractor
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.connectedDisplaysStatusBarNotificationIconViewStoreFactory
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.notificationIconContainerStatusBarViewModel
import com.android.systemui.statusbar.phone.ui.DarkIconManager
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.phone.ui.statusBarIconController
import com.android.systemui.statusbar.pipeline.shared.domain.HomeStatusBarHelper.transitionKeyguardToGone
import com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarViewBinder
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.defaultDisplayHomeStatusBarViewModelFactory
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.displayAwareHeadlineViewModelImplFactory
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.largeScreenStatusBarViewModelFactory
import com.android.systemui.statusbar.ui.viewmodel.statusBarRegionSamplingViewModelFactory
import com.android.systemui.testKosmosNew
import com.android.wm.shell.scrolltotop.fakeScrollToTop
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class StatusBarRootTest : SysuiTestCase() {
    private val kosmos = testKosmosNew().apply { setAgentIconSupported(true) }

    @get:Rule val composeTestRule = createComposeRule()

    private val darkIconManagerFactory = mock<DarkIconManager.Factory>()
    private val tintedIconManagerFactory = mock<TintedIconManager.Factory>()
    private val homeStatusBarViewBinder = mock<HomeStatusBarViewBinder>()

    private var agentIconComposed = false
    private val agentIconComposer =
        object : AgentIcon {
            @Composable
            override fun Content(
                viewModel: AgentIconViewModel,
                location: AgentIconLocation,
                iconColor: Color,
                insetStart: Dp,
                onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
                onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
                modifier: Modifier,
            ) {
                agentIconComposed = true
            }

            @Composable
            override fun StateIconOnlyContent(
                viewModel: AgentIconViewModel,
                location: AgentIconLocation,
                iconColor: Color,
                modifier: Modifier,
            ) {}
        }

    @Before
    fun setUp() {
        context.setIgnoreUnregisterReceiverExceptions(true)
        whenever(darkIconManagerFactory.create(any(), any(), any())).thenReturn(mock())
        whenever(tintedIconManagerFactory.create(any(), any())).thenReturn(mock())
        agentIconComposed = false
    }

    @Test
    @EnableFlags(
        Flags.FLAG_SCROLL_TO_TOP_FEATURE,
        StatusBarEventForwardingModernization.FLAG_NAME,
        Flags.FLAG_SCENE_CONTAINER,
    )
    fun tap_triggersScrollToTop() {
        setContent()
        composeTestRule.onNodeWithTag(STATUS_BAR_ROOT_TAG).performClick()
        assertThat(kosmos.fakeScrollToTop.lastScrollToTopDisplayId).isEqualTo(context.displayId)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_SCROLL_TO_TOP_FEATURE,
        StatusBarEventForwardingModernization.FLAG_NAME,
        Flags.FLAG_SCENE_CONTAINER,
    )
    fun swipeDown_doesNotTriggerScrollToTop() {
        setContent()
        composeTestRule.onNodeWithTag(STATUS_BAR_ROOT_TAG).performTouchInput { swipeDown() }
        assertThat(kosmos.fakeScrollToTop.lastScrollToTopDisplayId).isNull()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_SCROLL_TO_TOP_FEATURE,
        StatusBarEventForwardingModernization.FLAG_NAME,
        Flags.FLAG_SCENE_CONTAINER,
    )
    fun longClick_doesNotTriggerScrollToTop() {
        setContent()
        composeTestRule.onNodeWithTag(STATUS_BAR_ROOT_TAG).performTouchInput { longClick() }
        assertThat(kosmos.fakeScrollToTop.lastScrollToTopDisplayId).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME, Flags.FLAG_SCENE_CONTAINER)
    fun agentIcon_notVisible_notComposed() = kosmos.runTest {
        transitionKeyguardToGone()
        fakeDisableFlagsRepository.disableFlags.value =
            DisableFlagsModel(DISABLE_SYSTEM_INFO, DISABLE2_NONE)

        setContent()

        assertThat(agentIconComposed).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME, Flags.FLAG_SCENE_CONTAINER)
    fun agentIcon_visible_composed() = kosmos.runTest {
        transitionKeyguardToGone()
        fakeDisableFlagsRepository.disableFlags.value =
            DisableFlagsModel(DISABLE_NONE, DISABLE2_NONE)

        setContent()

        assertThat(agentIconComposed).isTrue()
    }

    @Test
    @EnableFlags(
        StatusBarAgentIcon.FLAG_NAME,
        StatusBarEventForwardingModernization.FLAG_NAME,
        Flags.FLAG_SCENE_CONTAINER,
    )
    fun swipeDown_overAgentIcon_forwardsTouchToShadeRootView() = kosmos.runTest {
        var agentIconClicked = false
        val clickableAgentIconComposer =
            object : AgentIcon by agentIconComposer {
                @Composable
                override fun Content(
                    viewModel: AgentIconViewModel,
                    location: AgentIconLocation,
                    iconColor: Color,
                    insetStart: Dp,
                    onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
                    onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
                    modifier: Modifier,
                ) {
                    Box(
                        modifier =
                            modifier.testTag(AGENT_ICON_TAG).size(40.dp).clickable {
                                agentIconClicked = true
                            }
                    )
                }
            }

        transitionKeyguardToGone()
        fakeDisableFlagsRepository.disableFlags.value =
            DisableFlagsModel(DISABLE_NONE, DISABLE2_NONE)

        setContent(agentIconComposer = clickableAgentIconComposer)

        composeTestRule.onNodeWithTag(AGENT_ICON_TAG).performTouchInput { swipeDown() }

        verify(kosmos.mockShadeRootView, atLeastOnce()).dispatchTouchEvent(any())
        assertThat(agentIconClicked).isFalse()
    }

    @Test
    @EnableFlags(
        StatusBarAgentIcon.FLAG_NAME,
        StatusBarEventForwardingModernization.FLAG_NAME,
        Flags.FLAG_SCENE_CONTAINER,
    )
    fun click_onAgentIcon_triggersClick_andDoesNotForwardToShade() = kosmos.runTest {
        var agentIconClicked = false
        val clickableAgentIconComposer =
            object : AgentIcon by agentIconComposer {
                @Composable
                override fun Content(
                    viewModel: AgentIconViewModel,
                    location: AgentIconLocation,
                    iconColor: Color,
                    insetStart: Dp,
                    onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
                    onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
                    modifier: Modifier,
                ) {
                    Box(
                        modifier =
                            modifier.testTag(AGENT_ICON_TAG).size(40.dp).clickable {
                                agentIconClicked = true
                            }
                    )
                }
            }

        transitionKeyguardToGone()
        fakeDisableFlagsRepository.disableFlags.value =
            DisableFlagsModel(DISABLE_NONE, DISABLE2_NONE)

        setContent(agentIconComposer = clickableAgentIconComposer)

        composeTestRule.onNodeWithTag(AGENT_ICON_TAG).performClick()

        assertThat(agentIconClicked).isTrue()
        verify(kosmos.mockShadeRootView, never()).dispatchTouchEvent(any())
    }

    private fun setContent(agentIconComposer: AgentIcon = this.agentIconComposer) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                StatusBarRoot(
                    parent = LocalView.current as ViewGroup,
                    shadeWindowRootView = kosmos.mockShadeRootView,
                    statusBarViewModelFactory = kosmos.defaultDisplayHomeStatusBarViewModelFactory,
                    largeScreenStatusBarViewModelFactory =
                        kosmos.largeScreenStatusBarViewModelFactory,
                    statusBarViewBinder = homeStatusBarViewBinder,
                    notificationIconsBinder = mock(),
                    notificationIconsViewModel = kosmos.notificationIconContainerStatusBarViewModel,
                    iconViewStoreFactory =
                        kosmos.connectedDisplaysStatusBarNotificationIconViewStoreFactory,
                    clockViewModelFactory = kosmos.clockViewModelFactory,
                    darkIconManagerFactory = darkIconManagerFactory,
                    tintedIconManagerFactory = tintedIconManagerFactory,
                    agentIconViewModel = kosmos.agentIconViewModel,
                    agentIconComposer = agentIconComposer,
                    headlineViewModelFactory = kosmos.displayAwareHeadlineViewModelImplFactory,
                    headlineComposer = mock(),
                    iconController = kosmos.statusBarIconController,
                    darkIconDispatcher = kosmos.fakeDarkIconDispatcher,
                    eventAnimationInteractor = kosmos.systemStatusEventAnimationInteractor,
                    statusBarRegionSamplingViewModelFactory =
                        kosmos.statusBarRegionSamplingViewModelFactory,
                    onViewCreated = {},
                    modifier = Modifier.testTag(STATUS_BAR_ROOT_TAG),
                )
            }
        }
    }

    companion object {
        private const val STATUS_BAR_ROOT_TAG = "StatusBarRoot"
        private const val AGENT_ICON_TAG = "AgentIcon"
    }
}
