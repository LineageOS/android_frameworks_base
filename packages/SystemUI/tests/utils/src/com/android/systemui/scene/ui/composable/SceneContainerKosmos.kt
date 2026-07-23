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

import android.annotation.SuppressLint
import android.view.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.scene.fakeOverlaysByKeys
import com.android.systemui.scene.initialSceneKey
import com.android.systemui.scene.sceneContainerViewModelFactory
import com.android.systemui.scene.sceneTransitionsBuilder
import com.android.systemui.scene.scenesByKey
import com.android.systemui.scene.shared.model.SceneDataSourceDelegator
import com.android.systemui.scene.shared.model.sceneDataSourceDelegator
import com.android.systemui.scene.ui.view.SceneContainerContainer
import com.android.systemui.scene.ui.view.SceneJankMonitor
import com.android.systemui.scene.ui.view.SceneTransitionLatencyMonitor
import com.android.systemui.scene.ui.view.sceneJankMonitorFactory
import com.android.systemui.scene.ui.view.sceneTransitionLatencyMonitor
import com.android.systemui.scene.ui.viewmodel.SceneContainerViewModel
import com.android.systemui.statusbar.notification.stack.ui.viewbinder.SharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import com.android.tunable.TunableRegistry
import com.android.tunable.tunableRegistry
import kotlinx.coroutines.CoroutineScope

var Kosmos.windowInsets by Kosmos.Fixture<WindowInsets?> { null }

/** SceneContainerSetup based on [Kosmos] fixtures. */
var Kosmos.sceneContainerSetup by Kosmos.Fixture {
    SceneContainerSetup(
        sceneContainerViewModelFactory.create {},
        scenesByKey,
        fakeOverlaysByKeys,
        initialSceneKey,
        sceneTransitionsBuilder,
        sceneDataSourceDelegator,
        sharedNotificationContainerBinderNotifier,
        sceneJankMonitorFactory,
        sceneTransitionLatencyMonitor,
        windowInsets,
        tunableRegistry,
        tintedIconManagerFactory,
    )
}

/** Full SceneContainer setup for integration tests. */
class SceneContainerSetup(
    val viewModel: SceneContainerViewModel,
    val sceneByKey: Map<SceneKey, Scene>,
    val overlayByKey: Map<OverlayKey, Overlay>,
    val initialSceneKey: SceneKey,
    val transitionsBuilder: SceneContainerTransitionsBuilder,
    val dataSourceDelegator: SceneDataSourceDelegator,
    val sharedNotificationContainerBinderNotifier: SharedNotificationContainerBinderNotifier,
    val sceneJankMonitorFactory: SceneJankMonitor.Factory,
    val sceneTransitionLatencyMonitor: SceneTransitionLatencyMonitor,
    windowInsets: WindowInsets?,
    val tunableRegistry: TunableRegistry,
    val tintedIconManagerFactory: TintedIconManager.Factory,
) {
    val windowInsets = mutableStateOf(windowInsets)

    var onTransitionStart:
        (transition: TransitionState.Transition, animationScope: CoroutineScope) -> Unit =
        { _, _ ->
        }
    var onSnap: (idle: TransitionState.Idle) -> Unit = {}

    @SuppressLint("VisibleForTests")
    @Composable
    fun Content(modifier: Modifier) {

        SceneContainerContainer(
            windowInsets = windowInsets,
            tintedIconManagerFactory = tintedIconManagerFactory,
            tunableRegistry = tunableRegistry,
            modifier = modifier.fillMaxSize().fakeLauncherVisualization(),
        ) { modifier ->
            LaunchedEffect(viewModel) { viewModel.activate() }

            SceneContainer(
                viewModel = viewModel,
                sceneByKey = sceneByKey,
                initialSceneKey = initialSceneKey,
                transitionsBuilder = transitionsBuilder,
                overlayByKey = overlayByKey,
                dataSourceDelegator = dataSourceDelegator,
                sharedNotificationContainerBinderNotifier =
                    sharedNotificationContainerBinderNotifier,
                sceneJankMonitorFactory = sceneJankMonitorFactory,
                sceneTransitionLatencyMonitor = sceneTransitionLatencyMonitor,
                onTransitionStart = onTransitionStart,
                onSnap = onSnap,
                modifier = modifier.testTag("SceneContainerRoot"),
                implicitTestTags = true,
            )
        }
    }
}

/**
 * Fake launcher visualization to be shown behind the SceneContainer.
 *
 * Makes it more obvious what is happening while debugging.
 */
private fun Modifier.fakeLauncherVisualization() = drawBehind {
    val color = Color(0xFF888888).copy(alpha = 0.6f)

    val strokeWidth = (size.width * 0.008f).coerceAtLeast(3f)
    val outlineStyle = Stroke(width = strokeWidth)
    val padding = size.width * 0.05f

    val columns = 4
    val availableWidth = size.width - (padding * 2) - (padding * (columns - 1))
    val iconSize = availableWidth / columns

    // QSB
    val searchHeight = iconSize * 0.8f
    val searchY = size.height - padding - searchHeight
    drawRoundRect(
        color = color,
        topLeft = Offset(padding, searchY),
        size = Size(size.width - padding * 2, searchHeight),
        cornerRadius = CornerRadius(searchHeight / 2),
        style = outlineStyle,
    )
    // Abstract "G" logo circle on the left
    drawCircle(
        color = color,
        radius = searchHeight * 0.25f,
        center = Offset(padding + searchHeight * 0.8f, searchY + searchHeight / 2),
        style = outlineStyle,
    )
    // Abstract "Mic" pill on the right
    val micW = searchHeight * 0.2f
    val micH = searchHeight * 0.45f
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width - padding - searchHeight, searchY + (searchHeight - micH) / 2),
        size = Size(micW, micH),
        cornerRadius = CornerRadius(micW / 2),
        style = outlineStyle,
    )

    // App Grid
    val rows = 4
    val cornerRad = iconSize * 0.3f
    val gridBottom = searchY - padding * 3
    val gridTop = gridBottom - (rows * iconSize) - ((rows - 1) * padding)

    for (row in 0 until rows) {
        for (col in 0 until columns) {
            val x = padding + col * (iconSize + padding)
            val y = gridTop + row * (iconSize + padding)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(iconSize, iconSize),
                cornerRadius = CornerRadius(cornerRad),
                style = outlineStyle,
            )
        }
    }
}
