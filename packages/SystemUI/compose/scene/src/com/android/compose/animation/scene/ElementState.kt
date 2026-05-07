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

import com.android.compose.animation.scene.Element.State
import com.android.compose.animation.scene.content.state.SceneTransitionLayoutStateNode
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.debug.StlDebugConfig.logElementsVerbose
import com.android.compose.animation.scene.debug.filterOutElementExclusive

/** The [TransitionState] that we should consider for [element]. */
internal fun elementStateWithInterruption(
    layoutImpl: SceneTransitionLayoutImpl,
    element: Element,
    transitionStates: List<List<TransitionState>>,
): TransitionState? {
    var trace: StringBuilder? = null
    val state =
        if (Flags.redesignElementState()) {
            val rootState = layoutImpl.phaseSafeState
            trace = initTrace(element, rootState)
            elementState(rootState, element.key, element.stateByContent, trace)
        } else {
            elementState(
                transitionStates,
                element.key,
                isInContent = { it in element.stateByContent },
            )
        }
    if (logElementsVerbose() && trace != null) log(element.key) { "$trace\npicked: $state" }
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

private fun initTrace(element: Element, rootState: SceneTransitionLayoutStateNode): StringBuilder? {
    if (!logElementsVerbose() || filterOutElementExclusive(element.key)) return null
    return StringBuilder().apply {
        appendLine(
            "Tree Walk for Element ${element.key.debugName} with stateByContent: ${element.stateByContent}:"
        )
        appendLine("Full Tree:")
        appendLine(rootState.toString())
        appendLine("Path Taken:")
    }
}

internal fun elementState(
    layoutImpl: SceneTransitionLayoutImpl,
    element: Element,
): TransitionState {
    return elementState(layoutImpl.phaseSafeState, element.key, element.stateByContent)
}

internal fun elementState(
    stlState: SceneTransitionLayoutStateNode,
    elementKey: ElementKey,
    stateByContent: Map<ContentKey, State>,
    trace: StringBuilder? = null,
): TransitionState {
    trace.appendTrace { "> Searching stlState=${stlState.debugName}" }

    searchInTransitions(stlState, elementKey, stateByContent, trace)?.let {
        return it
    }

    searchInIdle(stlState, elementKey, stateByContent, trace)?.let {
        return it
    }

    searchInCurrentContent(stlState, elementKey, stateByContent, trace)?.let {
        return it
    }

    trace.appendTrace {
        " >> No match found. This is expected to happen for alwaysComposed scenes that are currently not visible. Returning virtual Idle."
    }

    // TODO: We need to cache this idle state as we shouldn't allocate it here (too hot)
    return TransitionState.Idle(stlState.currentScene, stlState.currentOverlays)
}

private fun getChildByContent(
    stlState: SceneTransitionLayoutStateNode,
    content: ContentKey,
    stateByContent: Map<ContentKey, State>,
    trace: StringBuilder?,
): SceneTransitionLayoutStateNode {
    val contentToChild =
        stlState.nestedStateMap[content]
            ?: error("There are no children for $content in \n$stlState.\n$trace")
    val childContent =
        stateByContent.keys.firstOrNull { contentToChild[it] != null }
            ?: error("There is no matching child state for $content in \n$stlState.\n$trace")
    return contentToChild[childContent]!!
}

private fun searchInTransitions(
    stlState: SceneTransitionLayoutStateNode,
    elementKey: ElementKey,
    stateByContent: Map<ContentKey, State>,
    trace: StringBuilder?,
): TransitionState? {
    val localStates = stlState.transitionStates
    for (j in localStates.indices.reversed()) {
        val state = localStates[j]
        if (state !is TransitionState.Transition) continue

        when {
            elementKey.isSharedElement(state) { it in stateByContent } -> {
                trace.appendTrace { " >> Returning $state as element is shared" }
                return state
            }
            isElementAffectedByTransition(state, elementKey) { it in stateByContent } -> {
                trace.appendTrace { " >> Returning $state as element is affected by transition" }
                return state
            }
            isComposedInContent(stateByContent, state.fromContent) -> {
                trace.appendTrace {
                    " >> Returning $state as element is composed locally in fromContent"
                }
                return state
            }
            isComposedInContent(stateByContent, state.toContent) -> {
                trace.appendTrace {
                    " >> Returning $state as element is composed locally in toContent"
                }
                return state
            }
        }

        if (isComposedInNestedContent(stateByContent, state.fromContent)) {
            if (logElementsVerbose())
                trace.appendTrace {
                    " >> Recursing for $state as element is composed in nested fromContent"
                }
            return elementState(
                getChildByContent(stlState, state.fromContent, stateByContent, trace),
                elementKey,
                stateByContent,
                trace,
            )
        }

        if (isComposedInNestedContent(stateByContent, state.toContent)) {
            if (logElementsVerbose())
                trace.appendTrace {
                    " >> Recursing for $state as element is composed in nested toContent"
                }
            return elementState(
                getChildByContent(stlState, state.toContent, stateByContent, trace),
                elementKey,
                stateByContent,
                trace,
            )
        }
    }
    return null
}

private fun searchInIdle(
    stlState: SceneTransitionLayoutStateNode,
    elementKey: ElementKey,
    stateByContent: Map<ContentKey, State>,
    trace: StringBuilder?,
): TransitionState? {
    val idleState = stlState.transitionStates.last() as? TransitionState.Idle ?: return null
    check(stlState.transitionStates.size == 1)

    when {
        isComposedInContent(stateByContent, idleState.currentScene) -> {
            trace.appendTrace {
                " >> Returning $idleState as element is locally composed in " +
                    idleState.currentScene.debugName
            }
            return idleState
        }
        idleState.currentOverlays.any { isComposedInContent(stateByContent, it) } -> {
            trace.appendTrace {
                " >> Returning $idleState as element is locally composed in an active overlay " +
                    "${idleState.currentOverlays}"
            }
            return idleState
        }
    }

    if (isComposedInNestedContent(stateByContent, idleState.currentScene)) {
        trace.appendTrace {
            " >> Recursing for $idleState because element is composed in nestedSTL of currentScene ${idleState.currentScene}"
        }
        return elementState(
            getChildByContent(stlState, idleState.currentScene, stateByContent, trace),
            elementKey,
            stateByContent,
            trace,
        )
    }

    idleState.currentOverlays.forEach { overlayKey ->
        if (isComposedInNestedContent(stateByContent, overlayKey)) {
            trace.appendTrace {
                " >> Recursing for currentOverlays because element is composed in nestedSTL of overlay=$overlayKey"
            }
            return elementState(
                getChildByContent(stlState, overlayKey, stateByContent, trace),
                elementKey,
                stateByContent,
                trace,
            )
        }
    }

    return null
}

private fun searchInCurrentContent(
    stlState: SceneTransitionLayoutStateNode,
    elementKey: ElementKey,
    stateByContent: Map<ContentKey, State>,
    trace: StringBuilder?,
): TransitionState? {
    when {
        isComposedInContent(stateByContent, stlState.currentScene) -> {
            trace.appendTrace {
                " >> We couldn't find a match in the transition list, but the element is " +
                    "locally composed in the currentScene (${stlState.currentScene.debugName}) " +
                    "therefore returning virtual Idle."
            }
            // TODO: We need to cache this idle state as we shouldn't allocate it here (too hot)
            return TransitionState.Idle(stlState.currentScene, stlState.currentOverlays)
        }
        // TODO: no zero-allocation iteration over a set is available. Use ScatterSet?
        stlState.currentOverlays.any { isComposedInContent(stateByContent, it) } -> {
            trace.appendTrace {
                " >> We couldn't find a match in the transition list, but the element is " +
                    "locally composed in currentOverlays ${stlState.currentOverlays} " +
                    "therefore returning virtual Idle."
            }
            // TODO: We need to cache this idle state as we shouldn't allocate it here (too hot)
            return TransitionState.Idle(stlState.currentScene, stlState.currentOverlays)
        }
    }

    if (isComposedInNestedContent(stateByContent, stlState.currentScene)) {
        trace.appendTrace {
            " >> Recursing as the element is composed in NestedSTL of currentScene (${stlState.currentScene.debugName})"
        }
        return elementState(
            getChildByContent(stlState, stlState.currentScene, stateByContent, trace),
            elementKey,
            stateByContent,
            trace,
        )
    }

    // TODO: no zero-allocation iteration over a set is available. Use ScatterSet?
    stlState.currentOverlays.forEach { overlayKey ->
        if (isComposedInNestedContent(stateByContent, overlayKey)) {
            trace.appendTrace {
                " >> Recursing as the element is composed in NestedSTL of currentOverlay (${overlayKey.debugName})"
            }
            return elementState(
                getChildByContent(stlState, overlayKey, stateByContent, trace),
                elementKey,
                stateByContent,
                trace,
            )
        }
    }

    return null
}

private fun isComposedInContent(
    stateByContent: Map<ContentKey, State>,
    content: ContentKey,
): Boolean {
    val state = stateByContent[content] ?: return false
    return content == state.contents.last()
}

private fun isComposedInNestedContent(
    stateByContent: Map<ContentKey, State>,
    content: ContentKey,
): Boolean {
    val state = stateByContent[content] ?: return false
    return content != state.contents.last()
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
