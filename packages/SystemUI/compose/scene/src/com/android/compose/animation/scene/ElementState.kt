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

package com.android.compose.animation.scene

import com.android.compose.animation.scene.content.element.ElementLookup
import com.android.compose.animation.scene.content.state.PhaseSafeStlState
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.debug.StlDebugConfig.logElementsVerbose
import com.android.compose.animation.scene.debug.filterOutElementExclusive
import com.android.compose.animation.scene.util.StlFlags
import com.android.compose.animation.scene.util.fastAny
import com.android.compose.animation.scene.util.fastForEach

/** The [TransitionState] that we should consider for [element]. */
internal fun elementStateWithInterruption(
    layoutImpl: SceneTransitionLayoutImpl,
    element: Element,
    lookup: ElementLookup,
): TransitionState {
    StlFlags.redesignElementState.assertInNewMode()
    val state = elementState(layoutImpl, lookup)
    handlePotentialInterruption(state, element, layoutImpl)
    return state
}

internal fun elementStateWithInterruption(
    layoutImpl: SceneTransitionLayoutImpl,
    element: Element,
    transitionStates: List<List<TransitionState>>,
): TransitionState? {
    StlFlags.redesignElementState.assertInLegacyMode()
    val state =
        elementState(transitionStates, element.key, isInContent = { it in element.stateByContent })
    handlePotentialInterruption(state, element, layoutImpl)
    return state
}

private fun handlePotentialInterruption(
    state: TransitionState?,
    element: Element,
    layoutImpl: SceneTransitionLayoutImpl,
) {
    val transition = state as? TransitionState.Transition
    val previousTransition = element.lastTransition
    element.lastTransition = transition

    if (transition != previousTransition && transition != null && previousTransition != null) {
        // The previous transition was interrupted by another transition.
        prepareInterruption(layoutImpl, element, transition, previousTransition)
    } else if (transition == null && previousTransition != null) {
        // The transition was just finished.
        element.stateByContent.values.forEach {
            it.clearValuesBeforeInterruption()
            it.clearInterruptionDeltas()
        }
    }
}

private fun initTrace(key: ElementKey, rootState: PhaseSafeStlState): StringBuilder? {
    if (!logElementsVerbose() || filterOutElementExclusive(key)) return null
    return StringBuilder().apply {
        appendLine("Tree Walk for Element ${key.debugName}:")
        appendLine("Full Tree:")
        appendLine(rootState.toString())
        appendLine("Path Taken:")
    }
}

internal fun elementState(
    layoutImpl: SceneTransitionLayoutImpl,
    element: ElementLookup,
): TransitionState {
    val rootState = layoutImpl.getPhaseSafeRootState()
    val trace = initTrace(element.key, rootState)
    val state = elementState(rootState, element, trace)
    if (logElementsVerbose() && trace != null) {
        log(element.key) { "${trace}Picked Transition: $state" }
    }
    return state
}

internal fun elementState(
    stlState: PhaseSafeStlState,
    element: ElementLookup,
    trace: StringBuilder? = null,
): TransitionState {
    trace.appendTrace { "> Searching stlState=${stlState.debugName}" }

    searchInTransitions(stlState, element, trace)?.let {
        return it
    }

    searchInIdle(stlState, element, trace)?.let {
        return it
    }

    searchInCurrentContent(stlState, element, trace)?.let {
        return it
    }

    trace.appendTrace {
        " >> No match found. This is expected to happen for alwaysComposed scenes that are " +
            "currently not visible. Returning virtual Idle."
    }
    return stlState.idleRepresentation
}

private fun searchInTransitions(
    stlState: PhaseSafeStlState,
    element: ElementLookup,
    trace: StringBuilder?,
): TransitionState? {
    val localStates = stlState.phaseSafeTransitionStates
    for (j in localStates.indices.reversed()) {
        val state = localStates[j]
        if (state !is TransitionState.Transition) continue

        when {
            element.key.isSharedElement(state) { element.isComposedInContent(stlState, it) } -> {
                trace.appendTrace { " >> Returning $state as element is shared" }
                return state
            }
            isElementAffectedByTransition(state, element.key) {
                element.isComposedInContent(stlState, it)
            } -> {
                trace.appendTrace { " >> Returning $state as element is affected by transition" }
                return state
            }
            element.isComposedInLocalContent(state.fromContent) -> {
                trace.appendTrace {
                    " >> Returning $state as element is composed locally in fromContent"
                }
                return state
            }
            element.isComposedInLocalContent(state.toContent) -> {
                trace.appendTrace {
                    " >> Returning $state as element is composed locally in toContent"
                }
                return state
            }
        }

        if (element.isComposedInNestedContent(stlState, state.fromContent)) {
            if (logElementsVerbose()) {
                trace.appendTrace {
                    " >> Recursing for $state as element is composed in nested fromContent"
                }
            }
            return elementState(element.getNestedState(stlState, state.fromContent), element, trace)
        }

        if (element.isComposedInNestedContent(stlState, state.toContent)) {
            if (logElementsVerbose()) {
                trace.appendTrace {
                    " >> Recursing for $state as element is composed in nested toContent"
                }
            }
            return elementState(element.getNestedState(stlState, state.toContent), element, trace)
        }
    }
    return null
}

private fun searchInIdle(
    stlState: PhaseSafeStlState,
    element: ElementLookup,
    trace: StringBuilder?,
): TransitionState? {
    val idleState =
        stlState.phaseSafeTransitionStates.last() as? TransitionState.Idle ?: return null
    check(stlState.phaseSafeTransitionStates.size == 1)

    when {
        element.isComposedInLocalContent(idleState.currentScene) -> {
            trace.appendTrace {
                " >> Returning $idleState as element is locally composed in " +
                    idleState.currentScene.debugName
            }
            return idleState
        }
        idleState.currentOverlays.fastAny { element.isComposedInLocalContent(it) } -> {
            trace.appendTrace {
                " >> Returning $idleState as element is locally composed in an active overlay " +
                    "${idleState.currentOverlays}"
            }
            return idleState
        }
    }

    if (element.isComposedInNestedContent(stlState, idleState.currentScene)) {
        trace.appendTrace {
            " >> Recursing for $idleState because element is composed in nestedSTL of " +
                "currentScene ${idleState.currentScene}"
        }
        return elementState(
            element.getNestedState(stlState, idleState.currentScene),
            element,
            trace,
        )
    }

    idleState.currentOverlays.fastForEach { overlayKey ->
        if (element.isComposedInNestedContent(stlState, overlayKey)) {
            trace.appendTrace {
                " >> Recursing for currentOverlays because element is composed in nestedSTL of " +
                    "overlay=$overlayKey"
            }
            return elementState(element.getNestedState(stlState, overlayKey), element, trace)
        }
    }

    return null
}

private fun searchInCurrentContent(
    stlState: PhaseSafeStlState,
    element: ElementLookup,
    trace: StringBuilder?,
): TransitionState? {
    val phaseSafeTransitionState = stlState.phaseSafeTransitionStates.last()
    val currentScene = phaseSafeTransitionState.currentScene
    val currentOverlays = phaseSafeTransitionState.currentOverlays

    when {
        element.isComposedInLocalContent(currentScene) -> {
            trace.appendTrace {
                " >> We couldn't find a match in the transition list, but the element is " +
                    "locally composed in the currentScene (${currentScene.debugName}) " +
                    "therefore returning virtual Idle."
            }
            return stlState.idleRepresentation
        }
        currentOverlays.fastAny { element.isComposedInLocalContent(it) } -> {
            trace.appendTrace {
                " >> We couldn't find a match in the transition list, but the element is " +
                    "locally composed in currentOverlays $currentOverlays " +
                    "therefore returning virtual Idle."
            }
            return stlState.idleRepresentation
        }
    }

    if (element.isComposedInNestedContent(stlState, currentScene)) {
        trace.appendTrace {
            " >> Recursing as the element is composed in NestedSTL of currentScene " +
                "(${currentScene.debugName})"
        }
        return elementState(element.getNestedState(stlState, currentScene), element, trace)
    }

    currentOverlays.fastForEach { overlayKey ->
        if (element.isComposedInNestedContent(stlState, overlayKey)) {
            trace.appendTrace {
                " >> Recursing as the element is composed in NestedSTL of currentOverlay " +
                    "(${overlayKey.debugName})"
            }
            return elementState(element.getNestedState(stlState, overlayKey), element, trace)
        }
    }

    return null
}

internal inline fun ElementKey.isSharedElement(
    state: TransitionState,
    isInContent: (ContentKey) -> Boolean,
): Boolean {
    return state is TransitionState.Transition &&
        isInContent(state.fromContent) &&
        isInContent(state.toContent) &&
        isSharedElementEnabled(this, state)
}

/**
 * Returns true if the given [elementKey] is affected by the provided [state] transition. An element
 * is affected if it has a transformation defined in either the [TransitionState.fromContent] or
 * [TransitionState.toContent] and is present in that content.
 */
internal inline fun isElementAffectedByTransition(
    state: TransitionState,
    elementKey: ElementKey,
    isInContent: (ContentKey) -> Boolean,
): Boolean {
    if (state !is TransitionState.Transition) return false

    return (state.transformationSpec.hasTransformation(elementKey, state.fromContent) &&
        isInContent(state.fromContent)) ||
        (state.transformationSpec.hasTransformation(elementKey, state.toContent) &&
            isInContent(state.toContent))
}

private inline fun StringBuilder?.appendTrace(msg: () -> String) {
    if (logElementsVerbose() && this != null) appendLine(msg())
}
