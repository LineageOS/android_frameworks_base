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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasTestTag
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
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.phone.ui.tintedIconManagerFactory
import com.android.tunable.TunableRegistry
import com.android.tunable.tunableRegistry
import kotlinx.coroutines.CoroutineScope

var Kosmos.windowInsets by Kosmos.Fixture<WindowInsets?> { null }

var Kosmos.sceneContainerSetup by
    Kosmos.Fixture {
        SceneContainerSetup(
            sceneContainerViewModelFactory.create {},
            scenesByKey,
            fakeOverlaysByKeys,
            initialSceneKey,
            sceneTransitionsBuilder,
            sceneDataSourceDelegator,
            sceneJankMonitorFactory,
            sceneTransitionLatencyMonitor,
            windowInsets,
            tunableRegistry,
            tintedIconManagerFactory,
        )
    }

/**/
class SceneContainerSetup(
    val viewModel: SceneContainerViewModel,
    val sceneByKey: Map<SceneKey, Scene>,
    val overlayByKey: Map<OverlayKey, Overlay>,
    val initialSceneKey: SceneKey,
    val transitionsBuilder: SceneContainerTransitionsBuilder,
    val dataSourceDelegator: SceneDataSourceDelegator,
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
            windowInsets,
            tintedIconManagerFactory,
            tunableRegistry,
            modifier,
        ) { modifier ->
            LaunchedEffect(viewModel) { viewModel.activate() }

            SceneContainer(
                viewModel = viewModel,
                sceneByKey = sceneByKey,
                initialSceneKey = initialSceneKey,
                transitionsBuilder = transitionsBuilder,
                overlayByKey = overlayByKey,
                dataSourceDelegator = dataSourceDelegator,
                sceneJankMonitorFactory = sceneJankMonitorFactory,
                sceneTransitionLatencyMonitor = sceneTransitionLatencyMonitor,
                onTransitionStart = onTransitionStart,
                onSnap = onSnap,
                modifier = modifier.testTag("SceneContainerRoot"),
                implicitTestTags = true,
            )
        }
    }

    companion object {
        val SceneContainerMatcher = hasTestTag("SceneContainerRoot")
    }
}
