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

import android.platform.test.flag.junit.SetFlagsRule
import androidx.collection.MutableScatterMap
import androidx.collection.MutableScatterSet
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.content.state.TransitionState.Idle
import com.android.compose.animation.scene.content.state.TransitionState.Transition
import com.android.compose.animation.scene.transformation.Fade
import com.android.compose.animation.scene.transformation.Transformation
import com.android.compose.animation.scene.transformation.TransformationMatcher
import com.android.compose.test.transition
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ElementStateTest {
    @get:Rule val setFlagsRule = SetFlagsRule()

    @Test
    fun pick_last_trans_old() = runTest {
        val expectedState = transition(SceneB, SceneC)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(SceneA, SceneB), expectedState)
            )

        val isInContent = { key: ContentKey ->
            when (key) {
                SceneA,
                SceneB -> true
                else -> false
            }
        }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_later_trans_when_not_in_content_old() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            )

        val isInContent = { key: ContentKey -> listOf(SceneF).contains(key) }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_later_trans_when_not_in_content_from_variant_old() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            )

        val isInContent = { key: ContentKey -> listOf(SceneE).contains(key) }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_idle_when_only_idle_old() = runTest {
        val expectedState = Idle(SceneA)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(expectedState)
            )

        val isInContent = { key: ContentKey -> listOf(SceneF).contains(key) }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_null_when_no_transition_has_element_in_it_old() = runTest {
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(SceneA, SceneB), transition(SceneC, SceneD))
            )

        val isInContent = { key: ContentKey -> listOf(SceneF).contains(key) }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(null)
    }

    @Test
    fun pick_topLevel_last_trans_when_shared_element_old() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(SceneA, SceneB), transition(SceneC, SceneD), expectedState),

                /** Nested STL */
                listOf(transition(SceneG, SceneH)),
            )

        val isInContent = { key: ContentKey ->
            listOf(SceneA, SceneB, SceneE, SceneF, SceneH, SceneG).contains(key)
        }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_topLevel_trans_where_it_is_a_shared_element_old() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD)),

                /** Nested STL */
                listOf(transition(SceneG, SceneH)),
            )

        val isInContent = { key: ContentKey ->
            listOf(SceneE, SceneF, SceneG, SceneH).contains(key)
        }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_transition_when_no_match_on_topLevel_old() = runTest {
        val expectedState = transition(SceneG, SceneH)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(
                    transition(SceneE, SceneF),
                    transition(SceneA, SceneB),
                    transition(SceneC, SceneD),
                ),

                /** Nested STL */
                listOf(expectedState),
            )

        val isInContent = { key: ContentKey -> listOf(SceneH, SceneG).contains(key) }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_topLevel_trans_where_it_has_a_transformation_old() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(SceneE, SceneF).withTransformation(key, SceneE)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(SceneA, SceneB), expectedState, transition(SceneC, SceneD)),

                /** Nested STL */
                listOf(transition(SceneG, SceneH)),
            )

        val isInContent = { key: ContentKey -> listOf(SceneE).contains(key) }

        val actualState = elementState(transitionStates, key, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_stl_trans_where_it_has_a_transformation_old() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(SceneE, SceneF).withTransformation(key, SceneE)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(SceneA, SceneB), transition(SceneC, SceneD)),

                /** Nested STL */
                listOf(expectedState, transition(SceneA, SceneB)),

                /** NestedNested STL */
                listOf(transition(SceneG, SceneH)),
            )

        val isInContent = { key: ContentKey -> listOf(SceneE).contains(key) }

        val actualState = elementState(transitionStates, key, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_stl_trans_where_it_is_a_shared_element_old() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(SceneE, SceneF)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(SceneA, SceneB), transition(SceneC, SceneD)),

                /** Nested STL */
                listOf(transition(SceneC, SceneD), expectedState, transition(SceneA, SceneB)),

                /** NestedNested STL */
                listOf(transition(SceneG, SceneH)),
            )

        val isInContent = { key: ContentKey -> listOf(SceneE, SceneF).contains(key) }

        val actualState = elementState(transitionStates, key, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_nested_idle_where_transition_claims_prio_but_doesnt_have_a_trans_old() =
        runTest {
            val key = ElementKey("A")
            val expectedState = transition(SceneG, SceneH)
            val transitionStates =
                listOf(
                    /** TopLevel STL */
                    listOf(transition(SceneA, SceneB), transition(SceneC, SceneD)),

                    /** Nested STL */
                    listOf(transition(SceneA, SceneB), transition(SceneC, SceneD)),

                    /** NestedNested STL */
                    listOf(expectedState),
                )

            val isInContent = { key: ContentKey ->
                listOf(SceneA, SceneB, SceneC, SceneG).contains(key)
            }

            val actualState = elementState(transitionStates, key, isInContent)
            assertThat(actualState).isEqualTo(expectedState)
        }

    @Test
    fun pick_null_when_no_match_anywhere_old() = runTest {
        val elementKey = ElementKey("A")
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(
                    transition(SceneA, SceneB),
                    transition(SceneC, SceneD)
                        .withTransformation(elementKey, SceneC)
                        .withTransformation(elementKey, SceneA),
                ),

                /** Nested STL */
                listOf(transition(SceneE, SceneF)),

                /** NestedNested STL */
                listOf(
                    transition(SceneG, SceneH)
                        .withTransformation(elementKey, SceneH)
                        .withTransformation(elementKey, SceneG)
                ),
            )

        val isInContent = { key: ContentKey -> listOf(SceneA, SceneE).contains(key) }

        val actualState = elementState(transitionStates, elementKey, isInContent)
        assertThat(actualState).isEqualTo(null)
    }

    @Test
    // Regression test for b/460412329 / ag/37217272
    fun defer_pick_to_nested_stl_when_parent_transition_has_content_but_no_transformation_old() {
        val Shade = SceneKey("Shade")
        val QuickSettings = SceneKey("QuickSettings")
        val Lockscreen = SceneKey("Lockscreen")
        val QsMainPanel = SceneKey("QsMainPanel")

        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(Shade, QuickSettings), transition(QuickSettings, Lockscreen)),

                /** Nested STL */
                listOf(Idle(QsMainPanel)),
            )

        val isInContent = { key: ContentKey ->
            when (key) {
                Shade,
                QuickSettings,
                QsMainPanel -> true
                else -> false
            }
        }

        val actualState = elementState(transitionStates, ElementKey("A"), isInContent)
        assertThat(actualState).isEqualTo(Idle(QsMainPanel))
    }

    private fun Transition.withTransformation(
        element: ElementKey,
        content: ContentKey,
        transformation: Transformation = Fade(CompositingStrategy.Auto),
    ): Transition {
        val newMatcher =
            TransformationMatcher(
                matcher = element and inContent(content),
                factory = { transformation },
                range = null,
            )

        val existingMatchers =
            try {
                this.transformationSpec.transformationMatchers
            } catch (_: IllegalStateException) {
                // In case it's not yet prepared
                emptyList()
            }

        val combinedMatchers = existingMatchers + newMatcher

        val myTransformationSpec =
            TransformationSpecImpl(
                progressSpec = null,
                distance = null,
                intrinsicDirection = null,
                transformationMatchers = combinedMatchers,
            )

        this.prepare(
            TransitionSpecImpl(
                key = null,
                from = fromContent,
                to = toContent,
                cuj = null,
                cujTag = null,
                previewTransformationSpec = null,
                reversePreviewTransformationSpec = null,
                transformationSpec = { myTransformationSpec },
            )
        )

        return this
    }

    @Test
    fun pick_last_trans() = runTest {
        val expectedState = transition(SceneB, SceneC)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneA, SceneB), expectedState)
            }

        val stateByContent = stlState.elementComposedInContent(SceneA, SceneB)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_later_trans_when_not_in_content() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            }

        val stateByContent = stlState.elementComposedInContent(SceneF)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_later_trans_when_not_in_content_from_variant() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            }

        val stateByContent = stlState.elementComposedInContent(SceneE)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_idle_when_only_idle() = runTest {
        val expectedState = Idle(SceneA)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) { transitions(expectedState) }

        val stateByContent = stlState.elementComposedInContent(SceneA)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_idle_with_overlays_when_no_transition_has_element_in_it() = runTest {
        val expectedState = Idle(SceneD, setOf(OverlayA, OverlayB))
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope, SceneA, expectedState.currentOverlays) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))
            }

        val stateByContent = stlState.elementComposedInContent(SceneF)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_idle_with_overlays_currentScene_is_initial_scene() = runTest {
        val expectedState = Idle(SceneA, setOf(OverlayB))
        val stlState =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                expectedState.currentScene,
                setOf(OverlayA),
            ) {
                transitions(transition(OverlayA, OverlayB))
            }

        val stateByContent = stlState.elementComposedInContent(SceneF)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_topLevel_last_trans_when_shared_element() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD), expectedState)

                child(nestedInParentContent = SceneA) {
                    transitions(transition(NestedSceneA, NestedSceneB))
                }
            }

        val stateByContent =
            stlState.elementComposedInContent(
                SceneA,
                SceneB,
                SceneE,
                SceneF,
                NestedSceneA,
                NestedSceneB,
            )

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_topLevel_trans_where_it_is_a_shared_element() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneA) {
                    transitions(transition(NestedSceneA, NestedSceneB))
                }

                child(nestedInParentContent = SceneC) {
                    transitions(transition(NestedSceneC, NestedSceneD))
                }
            }

        val stateByContent = stlState.elementComposedInContent(SceneE, SceneF)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_transition_when_no_match_on_topLevel() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(
                    transition(SceneE, SceneF),
                    transition(SceneA, SceneB),
                    transition(SceneC, SceneD),
                )

                child(nestedInParentContent = SceneC) { transitions(expectedState) }
            }

        val stateByContent = stlState.elementComposedInContent(NestedSceneA, NestedSceneB)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_topLevel_trans_where_it_is_composed_not_picking_decoys() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(SceneE, SceneF)

        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneA, SceneB), expectedState, transition(SceneC, SceneD))

                child(nestedInParentContent = SceneA) { transitions(Idle(NestedSceneA)) }

                child(nestedInParentContent = SceneA) {
                    transitions(transition(NestedSceneB, NestedSceneC))
                }

                child(nestedInParentContent = SceneB) {
                    transitions(transition(NestedSceneD, NestedSceneE))
                }

                child(nestedInParentContent = SceneB) { transitions(Idle(NestedSceneF)) }

                child(nestedInParentContent = SceneC) { transitions(Idle(NestedSceneG)) }

                child(nestedInParentContent = SceneC) {
                    transitions(transition(NestedSceneH, NestedSceneI))
                }

                child(nestedInParentContent = SceneD) {
                    transitions(transition(NestedSceneJ, NestedSceneK))
                }
            }

        val stateByContent = stlState.elementComposedInContent(SceneE)

        val actualState = elementState(stlState, key, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nestedStl_trans_where_it_is_composed_not_picking_decoys() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(NestedSceneA, NestedSceneB)

        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneC, SceneD), transition(SceneA, SceneB))

                child(nestedInParentContent = SceneC) {
                    transitions(expectedState, transition(NestedSceneC, NestedSceneD))

                    child(nestedInParentContent = NestedSceneC) {
                        transitions(Idle(NestedNestedSceneA))
                    }

                    child(nestedInParentContent = NestedSceneD) {
                        transitions(transition(NestedNestedSceneB, NestedNestedSceneC))
                    }
                }

                child(nestedInParentContent = SceneA) { transitions(Idle(NestedSceneE)) }
            }

        val stateByContent = stlState.elementComposedInContent(NestedSceneA)

        val actualState = elementState(stlState, key, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nestedNestedStl_trans_where_it_is_composed_not_picking_decoys() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(NestedNestedSceneA, NestedNestedSceneB)

        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneC, SceneD), transition(SceneA, SceneB))

                child(nestedInParentContent = SceneD) {
                    transitions(
                        transition(NestedSceneA, NestedSceneB),
                        transition(NestedSceneC, NestedSceneD),
                    )

                    child(nestedInParentContent = NestedSceneA) { transitions(expectedState) }
                }
            }

        val stateByContent = stlState.elementComposedInContent(NestedNestedSceneA)

        val actualState = elementState(stlState, key, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_stl_trans_where_it_is_a_shared_element() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneC) {
                    transitions(
                        transition(NestedSceneC, NestedSceneD),
                        expectedState,
                        transition(NestedSceneE, NestedSceneF),
                    )
                }
            }

        val stateByContent = stlState.elementComposedInContent(NestedSceneA, NestedSceneB)

        val actualState = elementState(stlState, key, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_nested_idle_where_transition_claims_prio_but_doesnt_have_a_trans() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(NestedNestedSceneA, NestedNestedSceneB)

        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneC) {
                    transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                    child(nestedInParentContent = SceneC) { transitions(expectedState) }
                }
            }

        val stateByContent =
            stlState.elementComposedInContent(SceneA, SceneB, SceneC, NestedNestedSceneA)

        val actualState = elementState(stlState, key, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_idle_with_current_and_overlay_when_no_match_anywhere() = runTest {
        val elementKey = ElementKey("A")
        val expectedState = Idle(SceneD, setOf(OverlayA))
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope, SceneA, setOf(OverlayA)) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneC) {
                    transitions(transition(NestedSceneA, NestedSceneB))
                }

                child(nestedInParentContent = SceneA) { transitions(Idle(NestedSceneC)) }

                child(nestedInParentContent = SceneB) {
                    transitions(transition(NestedSceneE, NestedSceneF))

                    child(nestedInParentContent = NestedSceneE) { Idle(NestedNestedSceneA) }
                }
            }

        val stateByContent = stlState.elementComposedInContent(SceneE, SceneF)

        val actualState = elementState(stlState, elementKey, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_idle_with_no_match_in_nested_stl_even_when_matches_later_are_available() = runTest {
        val elementKey = ElementKey("A")
        val expectedState = Idle(NestedSceneB, setOf(OverlayB))
        val stlState =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                expectedState.currentScene,
                setOf(OverlayA),
            ) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(
                    nestedInParentContent = SceneC,
                    initialScene = NestedSceneC,
                    initialOverlays = setOf(OverlayB),
                    additionalContainedScenes = listOf(NestedSceneD),
                ) {
                    transitions(transition(NestedSceneA, NestedSceneB))
                }
            }

        val stateByContent = stlState.elementComposedInContent(SceneA, SceneB, NestedSceneD)

        val actualState = elementState(stlState, elementKey, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun defer_pick_to_nested_stl_when_parent_transition_has_content_but_no_transformation() =
        runTest {
            val Shade = SceneKey("Shade")
            val QuickSettings = SceneKey("QuickSettings")
            val Lockscreen = SceneKey("Lockscreen")
            val QsMainPanel = SceneKey("QsMainPanel")

            val stlState =
                fakeSceneTransitionLayoutState(backgroundScope) {
                    transitions(
                        transition(Shade, QuickSettings),
                        transition(QuickSettings, Lockscreen),
                    )

                    child(nestedInParentContent = QuickSettings) { transitions(Idle(QsMainPanel)) }
                }

            val stateByContent = stlState.elementComposedInContent(QsMainPanel)

            val actualState = elementState(stlState, ElementKey("A"), stateByContent)
            assertThat(actualState).isEqualTo(Idle(QsMainPanel))
        }

    @Test
    fun pick_topLevel_trans_where_it_has_a_transformation() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(SceneE, SceneF).withTransformation(key, SceneE)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneA, SceneB), expectedState, transition(SceneC, SceneD))

                child(nestedInParentContent = SceneE) { transitions(transition(SceneG, SceneH)) }
            }

        val stateByContent = stlState.elementComposedInContent(SceneG)

        val actualState = elementState(stlState, key, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_stl_trans_where_it_has_a_transformation() = runTest {
        val key = ElementKey("A")
        val expectedState = transition(SceneE, SceneF).withTransformation(key, SceneE)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneC) {
                    transitions(expectedState, transition(SceneA, SceneB))

                    child(nestedInParentContent = SceneE) {
                        transitions(transition(SceneG, SceneH))
                    }
                }
            }

        val stateByContent = stlState.elementComposedInContent(SceneH)

        val actualState = elementState(stlState, key, stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_state_when_parent_is_idle_and_element_in_child_scene() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope, SceneA) {
                child(nestedInParentContent = SceneA) { transitions(expectedState) }
            }

        val stateByContent = stlState.elementComposedInContent(NestedSceneB)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_state_when_parent_is_idle_and_element_in_child_overlay() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope, SceneA, setOf(OverlayA)) {
                child(nestedInParentContent = OverlayA) { transitions(expectedState) }
            }

        val stateByContent = stlState.elementComposedInContent(NestedSceneB)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun pick_nested_state_when_parent_has_fallback_and_element_in_child_overlay() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val stlState =
            fakeSceneTransitionLayoutState(backgroundScope, SceneA, setOf(OverlayA)) {
                transitions(transition(SceneB, SceneC))

                child(nestedInParentContent = OverlayA) { transitions(expectedState) }
            }

        val stateByContent = stlState.elementComposedInContent(NestedSceneA)

        val actualState = elementState(stlState, ElementKey("A"), stateByContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    private class FakeSceneStateBuilder(
        val scope: CoroutineScope,
        val initialScene: SceneKey = SceneA,
        val initialOverlays: Set<OverlayKey> = emptySet(),
    ) {
        val transitionStates = mutableListOf<TransitionState>()
        val children =
            mutableMapOf<
                ContentKey,
                MutableMap<ContentKey, MutableSceneTransitionLayoutStateImpl>,
            >()

        fun transitions(vararg states: TransitionState) {
            transitionStates.addAll(states)
        }

        fun child(
            nestedInParentContent: ContentKey,
            additionalContainedScenes: List<ContentKey> = emptyList(),
            initialScene: SceneKey = SceneA,
            initialOverlays: Set<OverlayKey> = emptySet(),
            builder: FakeSceneStateBuilder.() -> Unit,
        ) {
            val childBuilder = FakeSceneStateBuilder(scope, initialScene, initialOverlays)
            childBuilder.builder()
            val childState = childBuilder.build()

            val childScenes = mutableSetOf<ContentKey>()
            childBuilder.transitionStates.forEach { state ->
                when (state) {
                    is Idle -> {
                        childScenes.add(state.currentScene)
                        childScenes.addAll(state.currentOverlays)
                    }
                    is Transition -> {
                        childScenes.add(state.fromContent)
                        childScenes.add(state.toContent)
                    }
                }
            }

            childScenes.addAll(additionalContainedScenes)

            val parentMapping = children.getOrPut(nestedInParentContent) { mutableMapOf() }
            childScenes.forEach { childScene -> parentMapping[childScene] = childState }
        }

        fun build(): MutableSceneTransitionLayoutStateImpl {
            val myTransitionSpecs =
                transitionStates.filterIsInstance<Transition>().map { transition ->
                    TransitionSpecImpl(
                        key = transition.key,
                        from = transition.fromContent,
                        to = transition.toContent,
                        cuj = transition.cuj,
                        cujTag = transition.cujTag,
                        transformationSpec = { transition.transformationSpec },
                    )
                }

            val myTransitions =
                SceneTransitions(
                    defaultTransitionSpec = null,
                    transitionSpecs = myTransitionSpecs,
                    interruptionHandler = DefaultInterruptionHandler,
                )

            val state =
                MutableSceneTransitionLayoutStateImpl(
                    initialScene = initialScene,
                    initialOverlays = initialOverlays,
                    canChangeScene = { true },
                    canShowOverlay = { true },
                    canHideOverlay = { true },
                    canReplaceOverlay = { _, _ -> true },
                    onTransitionStart = {},
                    onTransitionEnd = {},
                    onSnap = {},
                    deferTransitionProgress = false,
                    uiDelegate = {
                        object : MutableSceneTransitionLayoutStateImpl.UiDelegate {
                            override val coroutineScope: CoroutineScope
                                get() = scope

                            override var transitions: SceneTransitions = myTransitions
                            override val motionScheme: MotionScheme
                                get() = error("not expected to be accessed")

                            override val viewRootImpl = null
                        }
                    },
                )

            if (transitionStates.isNotEmpty()) {
                val first = transitionStates.first()
                if (first is Idle) {
                    if (transitionStates.size > 1) {
                        error("Cannot have Idle and other states in the list: $transitionStates")
                    }
                    state.snapTo(first.currentScene, first.currentOverlays)
                } else {
                    transitionStates.forEach { transitionState ->
                        if (transitionState !is Transition) {
                            error("Cannot mix Idle and Transition states: $transitionStates")
                        }
                        state.startTransitionImmediately(scope, transitionState, chain = true)
                    }
                }
            }

            // Verify against the actual transitionStates list
            val expectedStates =
                if (transitionStates.isEmpty()) {
                    listOf(Idle(initialScene, initialOverlays))
                } else {
                    transitionStates
                }

            val actualStates = state.transitionStates
            if (actualStates != expectedStates) {
                error(
                    "Failed to replicate transition states.\nExpected: $expectedStates\nActual: $actualStates"
                )
            }

            var currentChildren = state.childrenInContent

            children.forEach { (parentContent, childContentToChild) ->
                val parentNode = currentChildren[parentContent] ?: NestedStatesImpl()

                val newStates =
                    MutableScatterSet<MutableSceneTransitionLayoutStateImpl>().apply {
                        addAll(parentNode.states)
                        childContentToChild.forEach { (_, childState) -> add(childState) }
                    }

                val newChildContentToChild =
                    MutableScatterMap<ContentKey, MutableSceneTransitionLayoutStateImpl>().apply {
                        putAll(parentNode.childContentToChild)
                        childContentToChild.forEach { (childContent, childState) ->
                            put(childContent, childState)
                        }
                    }

                val newParentNode =
                    NestedStatesImpl(
                        states = newStates,
                        childContentToChild = newChildContentToChild,
                    )

                currentChildren =
                    MutableScatterMap<ContentKey, NestedStatesImpl>().apply {
                        putAll(currentChildren)
                        put(parentContent, newParentNode)
                    }
            }

            state.childrenInContent = currentChildren

            return state
        }
    }

    private fun fakeSceneTransitionLayoutState(
        scope: CoroutineScope,
        initialScene: SceneKey = SceneA,
        initialOverlays: Set<OverlayKey> = emptySet(),
        builder: FakeSceneStateBuilder.() -> Unit,
    ): MutableSceneTransitionLayoutStateImpl {
        val b = FakeSceneStateBuilder(scope, initialScene, initialOverlays)
        b.builder()
        return b.build()
    }

    private fun MutableSceneTransitionLayoutStateImpl.elementComposedInContent(
        vararg contents: ContentKey
    ): Map<ContentKey, Element.State> {
        val stateByContent = mutableMapOf<ContentKey, Element.State>()

        fun findPath(
            currentState: MutableSceneTransitionLayoutStateImpl,
            targetContent: ContentKey,
            currentPath: List<ContentKey>,
        ): List<ContentKey>? {
            currentState.childrenInContent.forEach { parentContent, nestedNode ->
                if (nestedNode.childContentToChild.containsKey(targetContent)) {
                    return currentPath + parentContent + targetContent
                }

                nestedNode.childContentToChild.forEach { _, childState ->
                    val path = findPath(childState, targetContent, currentPath + parentContent)
                    if (path != null) return path
                }
            }
            return null
        }

        contents.forEach { content ->
            val path = findPath(this, content, emptyList()) ?: listOf(content)
            val state = Element.State(path)
            path.forEach { node -> stateByContent[node] = state }
        }

        return stateByContent
    }
}

val SceneA = SceneKey("SceneA")
val SceneB = SceneKey("SceneB")
val SceneC = SceneKey("SceneC")
val SceneD = SceneKey("SceneD")
val SceneE = SceneKey("SceneE")
val SceneF = SceneKey("SceneF")
val SceneG = SceneKey("SceneG")
val SceneH = SceneKey("SceneH")

val OverlayA = OverlayKey("OverlayA")
val OverlayB = OverlayKey("OverlayB")

val NestedSceneA = SceneKey("NestedSceneA")
val NestedSceneB = SceneKey("NestedSceneB")
val NestedSceneC = SceneKey("NestedSceneC")
val NestedSceneD = SceneKey("NestedSceneD")
val NestedSceneE = SceneKey("NestedSceneE")
val NestedSceneF = SceneKey("NestedSceneF")
val NestedSceneG = SceneKey("NestedSceneG")
val NestedSceneH = SceneKey("NestedSceneH")
val NestedSceneI = SceneKey("NestedSceneI")
val NestedSceneJ = SceneKey("NestedSceneJ")
val NestedSceneK = SceneKey("NestedSceneK")

val NestedNestedSceneA = SceneKey("NestedNestedSceneA")
val NestedNestedSceneB = SceneKey("NestedNestedSceneB")
val NestedNestedSceneC = SceneKey("NestedNestedSceneC")
