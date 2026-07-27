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

package com.android.systemui.keyguard.ui.composable.elements

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height as heightDp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.compose.animation.scene.ElementContentScope
import com.android.compose.modifiers.height
import com.android.internal.policy.SystemBarUtils
import com.android.keyguard.dagger.KeyguardStatusBarViewComponent
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.ui.composable.AgentIcon
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.res.R
import com.android.systemui.shade.NotificationPanelView
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.ShadeViewStateProvider
import com.android.systemui.statusbar.phone.KeyguardStatusBarView
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.pipeline.battery.ui.composable.UnifiedBattery
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.composable.WithAdaptiveTint
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.SystemStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIcons
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconsViewModel
import com.android.systemui.statusbar.ui.binder.KeyguardStatusBarViewBinder
import com.android.systemui.statusbar.ui.viewmodel.KeyguardStatusBarViewModel
import com.android.systemui.util.Utils
import dagger.Lazy
import javax.inject.Inject

@SysUISingleton
class StatusBarElementProvider
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val componentFactory: KeyguardStatusBarViewComponent.Factory,
    private val notificationPanelView: Lazy<NotificationPanelView>,
    private val viewModelFactory: KeyguardStatusBarViewModel.Factory,
    private val batteryViewModelFactory: BatteryViewModel.ShowPercentWhenChargingOrSetting.Factory,
    private val systemStatusIconsViewModelFactory: SystemStatusIconsViewModel.Factory,
    private val agentIconSceneViewModelFactory: IconSceneViewModel.Factory,
    private val agentIconComposer: AgentIcon,
) : LockscreenElementProvider {
    override val elements: List<LockscreenElement> by lazy { listOf(StatusBarElement()) }

    private inner class StatusBarElement : LockscreenElement {
        override val key = LockscreenElementKeys.StatusBar
        override val context = this@StatusBarElementProvider.context
        override val source = ElementSource.STANDARD

        @Composable
        override fun LockscreenScope<ElementContentScope>.LockscreenElement() {
            StatusBar(
                viewModelFactory = viewModelFactory,
                agentIconSceneViewModelFactory = agentIconSceneViewModelFactory,
                agentIconComposer = agentIconComposer,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    @Composable
    fun StatusBar(
        viewModelFactory: KeyguardStatusBarViewModel.Factory,
        agentIconSceneViewModelFactory: IconSceneViewModel.Factory,
        agentIconComposer: AgentIcon,
        modifier: Modifier = Modifier,
    ) {
        val viewModel =
            rememberViewModel("KeyguardStatusBarViewModel") { viewModelFactory.create() }

        if (viewModel.useDesktopStatusBar) {
            // When the desktop status bar is enabled, the keyguard status bar should not
            // be shown. However, the parent LockscreenSceneLayout custom Layout expects a fixed
            // number of children and will crash at runtime if a child is omitted. We render a
            // Spacer matching the physical status bar height to satisfy the layout contract
            // and properly offset the lockscreen content below it.
            val statusBarHeightPx = SystemBarUtils.getStatusBarHeight(LocalContext.current)
            Spacer(modifier.heightDp(with(LocalDensity.current) { statusBarHeightPx.toDp() }))
            return
        }

        val context = LocalContext.current
        val displayCutout = LocalDisplayCutout.current

        @SuppressLint("InflateParams")
        val view =
            remember(context) {
                (LayoutInflater.from(context).inflate(R.layout.keyguard_status_bar, null, false)
                        as KeyguardStatusBarView)
                    .also {
                        it.layoutParams =
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            )
                    }
            }
        val viewController =
            remember(context) {
                val provider =
                    object : ShadeViewStateProvider {
                        override val lockscreenShadeDragProgress: Float = 0f
                        override val panelViewExpandedHeight: Float = 0f
                    }

                componentFactory.build(view, provider).keyguardStatusBarViewController
            }

        val agentIconSceneViewModel =
            if (StatusBarAgentIcon.isEnabled) {
                rememberViewModel("AgentIconSceneViewModel-lockscreen") {
                    agentIconSceneViewModelFactory.create()
                }
            } else {
                null
            }

        DisposableEffect(view) {
            val disposable = KeyguardStatusBarViewBinder.bind(view, viewModel)
            onDispose { disposable.dispose() }
        }

        AndroidView(
            factory = {
                notificationPanelView.get().findViewById<View>(R.id.keyguard_header)?.let {
                    (it.parent as ViewGroup).removeView(it)
                }

                if (SystemStatusIconsInCompose.isEnabled) {
                    val systemIconsContainerView =
                        view.findViewById<ViewGroup>(R.id.system_icons_container)
                    val systemIconsContainerComposeView =
                        ComposeView(context).apply {
                            setContent {
                                SystemStatusIconsContainer(
                                    systemStatusIconsViewModelFactory =
                                        systemStatusIconsViewModelFactory,
                                    batteryViewModelFactory = batteryViewModelFactory,
                                    systemStatusIconBlocklistInteractor =
                                        viewModel.statusBarIconBlockListInteractor,
                                    isDark = viewModel.isAreaDark,
                                )
                            }
                        }
                    systemIconsContainerView.addView(systemIconsContainerComposeView, -1)
                    val systemIconsView = view.findViewById<ViewGroup>(R.id.system_icons)
                    systemIconsView.visibility = View.GONE
                }

                setUpAgentIcon(
                    parentView = view,
                    viewModel = viewModel,
                    context = context,
                    agentIconSceneViewModel = agentIconSceneViewModel,
                    agentIconComposer = agentIconComposer,
                )

                viewController.init()
                view
            },
            modifier =
                modifier.fillMaxWidth().height { Utils.getStatusBarHeaderHeightKeyguard(context) },
            update = {
                viewController.setDisplayCutout(
                    displayCutout().viewDisplayCutoutKeyguardStatusBarView
                )
            },
        )
    }
}

private fun setUpAgentIcon(
    parentView: View,
    context: Context,
    viewModel: KeyguardStatusBarViewModel,
    agentIconSceneViewModel: IconSceneViewModel?,
    agentIconComposer: AgentIcon,
) {
    if (StatusBarAgentIcon.isEnabled && agentIconSceneViewModel != null) {
        val agentIconComposeView =
            ComposeView(context).apply {
                setContent {
                    WithAdaptiveTint(
                        isDarkProvider = { bounds -> viewModel.isAreaDark.isDarkTheme(bounds) }
                    ) { tint ->
                        Box(modifier = Modifier.fillMaxHeight()) {
                            agentIconComposer.StateIconOnlyContent(
                                viewModel = agentIconSceneViewModel,
                                iconColor = tint,
                                modifier =
                                    Modifier.combinedClickable(
                                            onClick = {},
                                            onLongClick = {
                                                agentIconSceneViewModel.launchAgentClickAction()
                                            },
                                            // TODO: b/515407627 - Provide onLongClickLabel once we
                                            // determine how much information can be shared on
                                            // lockscreen.
                                        )
                                        .padding(end = 12.dp)
                                        .align(Alignment.CenterStart),
                            )
                        }
                    }
                }
            }
        val placeholderView =
            parentView.findViewById<ViewGroup>(R.id.keyguard_agent_icon_placeholder)
        placeholderView.addView(agentIconComposeView)
    }
}

@Composable
private fun SystemStatusIconsContainer(
    systemStatusIconsViewModelFactory: SystemStatusIconsViewModel.Factory,
    batteryViewModelFactory: BatteryViewModel.Factory,
    systemStatusIconBlocklistInteractor: SystemStatusIconBlocklistInteractor,
    isDark: IsAreaDark,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement =
            Arrangement.spacedBy(dimensionResource(R.dimen.status_bar_composable_icon_spacing)),
        modifier = modifier.fillMaxHeight(),
    ) {
        var bounds by remember { mutableStateOf(Rect()) }
        val tint = if (isDark.isDarkTheme(bounds)) Color.White else Color.Black
        SystemStatusIcons(
            viewModelFactory = systemStatusIconsViewModelFactory,
            systemStatusIconBlocklistInteractor = systemStatusIconBlocklistInteractor,
            tint = tint,
            modifier =
                modifier.onLayoutRectChanged { relativeLayoutBounds ->
                    bounds =
                        with(relativeLayoutBounds.boundsInScreen) { Rect(left, top, right, bottom) }
                },
        )

        val batteryViewModel =
            rememberViewModel(traceName = "UnifiedBattery") { batteryViewModelFactory.create() }
        val height = dimensionResource(R.dimen.status_bar_composable_battery_icon_height)
        UnifiedBattery(
            modifier =
                modifier.heightDp(height).wrapContentWidth().sysuiResTag(BatteryViewModel.TEST_TAG),
            viewModel = batteryViewModel,
            isDarkProvider = { isDark },
        )
    }
}
