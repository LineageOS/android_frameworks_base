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

import android.view.View
import android.view.WindowInsets
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.systemui.scene.ui.composable.ImeSyncEngine.ProgressCalculator

/**
 * STL extension modifier that synchronizes the Soft Keyboard (IME) animation in real-time with
 * Scene transitions.
 *
 * @param contentScope The scope containing the active transition state.
 * @param elementKey The element whose visual transition drives the IME.
 * @param targetContentKey The target Scene or Overlay key of the transition.
 * @param progressCalculator Strategy for computing normalized progress fraction [0f, 1f].
 */
fun Modifier.syncImeWithTransition(
    contentScope: ContentScope,
    elementKey: ElementKey,
    targetContentKey: ContentKey,
    progressCalculator: ProgressCalculator,
): Modifier =
    this.then(
        ImeTransitionSyncElement(
            contentScope = contentScope,
            elementKey = elementKey,
            targetContentKey = targetContentKey,
            progressCalculator = progressCalculator,
        )
    )

private data class ImeTransitionSyncElement(
    val contentScope: ContentScope,
    val elementKey: ElementKey,
    val targetContentKey: ContentKey,
    val progressCalculator: ProgressCalculator,
) : ModifierNodeElement<ImeTransitionSyncNode>() {

    override fun create(): ImeTransitionSyncNode =
        ImeTransitionSyncNode(
            contentScope = contentScope,
            elementKey = elementKey,
            targetContentKey = targetContentKey,
            progressCalculator = progressCalculator,
        )

    override fun update(node: ImeTransitionSyncNode) {
        val keysChanged =
            node.contentScope != contentScope ||
                node.elementKey != elementKey ||
                node.targetContentKey != targetContentKey

        node.contentScope = contentScope
        node.elementKey = elementKey
        node.targetContentKey = targetContentKey
        node.progressCalculator = progressCalculator
        node.engine.progressCalculator = progressCalculator

        if (keysChanged) {
            node.observeTransitionState()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "syncImeWithTransition"
        properties["contentScope"] = contentScope
        properties["elementKey"] = elementKey
        properties["targetContentKey"] = targetContentKey
    }
}

internal class ImeTransitionSyncNode(
    var contentScope: ContentScope,
    var elementKey: ElementKey,
    var targetContentKey: ContentKey,
    var progressCalculator: ProgressCalculator,
) : Modifier.Node(), ObserverModifierNode, CompositionLocalConsumerModifierNode, DrawModifierNode {

    private val currentView: View?
        get() = if (isAttached) currentValueOf(LocalView) else null

    private var wasTransitioning: Boolean = false
    private var lastTargetShown: Boolean? = null

    private val imeAdapter = AndroidWindowInsetsControllerAdapter { currentView }

    val engine = ImeSyncEngine(imeController = imeAdapter, progressCalculator = progressCalculator)

    override fun onAttach() {
        observeTransitionState()
    }

    override fun onObservedReadsChanged() {
        observeTransitionState()
    }

    override fun onDetach() {
        engine.detach()
        wasTransitioning = false
        lastTargetShown = null
    }

    /** Observes transition lifecycle events (start, reversal, finish) */
    fun observeTransitionState() = observeReads {
        val transitionState = contentScope.layoutState.transitionState
        val isTo = transitionState.isTransitioning(to = targetContentKey)
        val isFrom = transitionState.isTransitioning(from = targetContentKey)
        val isIdle = transitionState.isIdle(targetContentKey)
        val isTransitionActive = isTo || isFrom
        val targetShown = if (isTransitionActive) isTo else isIdle
        if (isTransitionActive) {
            if (!wasTransitioning || lastTargetShown != targetShown) {
                onTransitionStart(targetShown)
            }
        } else if (wasTransitioning) {
            onTransitionIdle(targetShown)
        }
    }

    private fun onTransitionStart(targetShown: Boolean) {
        val isImeVisible = wasTransitioning || isImeCurrentlyVisible()
        engine.onTransitionStarted(targetShown = targetShown, isImeCurrentlyVisible = isImeVisible)
        wasTransitioning = true
        lastTargetShown = targetShown
        invalidateDraw()
    }

    private fun onTransitionIdle(targetShown: Boolean) {
        engine.onTransitionFinished(targetShown = targetShown)
        wasTransitioning = false
        lastTargetShown = null
        invalidateDraw()
    }

    /**
     * Draws content and drives the IME animation progress using [ContentScope.currentOffset] and
     * [ContentScope.currentAlpha]. A limitation of these APIs in STL is that they must be read
     * during the draw phase.
     */
    override fun ContentDrawScope.draw() {
        drawContent()
        if (wasTransitioning) {
            with(contentScope) {
                engine.onProgressUpdate(
                    currentOffset = elementKey.currentOffset() ?: Offset.Unspecified,
                    targetOffset = elementKey.targetOffset(targetContentKey) ?: Offset.Unspecified,
                    alpha = elementKey.currentAlpha() ?: 1f,
                )
            }
        }
    }

    private fun isImeCurrentlyVisible(): Boolean {
        val view = currentView ?: return false
        val rootInsets = view.rootWindowInsets ?: return false
        return rootInsets.isVisible(WindowInsets.Type.ime())
    }
}
