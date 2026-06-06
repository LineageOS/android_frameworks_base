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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.compose.animation.scene.content.element.DefaultElementLookup
import com.android.compose.animation.scene.content.element.ElementLookup
import com.android.compose.animation.scene.content.element.MovableElementLookup
import com.android.compose.animation.scene.content.state.ContentState
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.content.state.TransitionState.Idle
import com.android.compose.animation.scene.content.state.TransitionState.Transition
import com.android.compose.animation.scene.transformation.Fade
import com.android.compose.animation.scene.transformation.Transformation
import com.android.compose.animation.scene.transformation.TransformationMatcher
import com.android.compose.animation.scene.util.ImmutableArraySet
import com.android.compose.animation.scene.util.ImmutableArraySet.Companion.immutableArraySetOf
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
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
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

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_later_trans_when_not_in_content_old() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            )

        val isInContent = { key: ContentKey -> listOf(SceneF).contains(key) }

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_later_trans_when_not_in_content_from_variant_old() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            )

        val isInContent = { key: ContentKey -> listOf(SceneE).contains(key) }

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_idle_when_only_idle_old() = runTest {
        val expectedState = Idle(SceneA)
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(expectedState)
            )

        val isInContent = { key: ContentKey -> listOf(SceneF).contains(key) }

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_null_when_no_transition_has_element_in_it_old() = runTest {
        val transitionStates =
            listOf(
                /** TopLevel STL */
                listOf(transition(SceneA, SceneB), transition(SceneC, SceneD))
            )

        val isInContent = { key: ContentKey -> listOf(SceneF).contains(key) }

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(null)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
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

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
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

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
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

        val actualState = elementState(transitionStates, TestElement, isInContent)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_topLevel_trans_where_it_has_a_transformation_old() = runTest {
        val key = TestElement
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
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_stl_trans_where_it_has_a_transformation_old() = runTest {
        val key = TestElement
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
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_stl_trans_where_it_is_a_shared_element_old() = runTest {
        val key = TestElement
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
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_nested_idle_where_transition_claims_prio_but_doesnt_have_a_trans_old() =
        runTest {
            val key = TestElement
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
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_null_when_no_match_anywhere_old() = runTest {
        val elementKey = TestElement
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

    // Regression test for b/460412329 / ag/37217272
    @Test
    @DisableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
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

        val actualState = elementState(transitionStates, TestElement, isInContent)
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
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_last_trans() = runTest {
        val expectedState = transition(SceneB, SceneC)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneA, SceneB)),
            ) {
                transitions(transition(SceneA, SceneB), expectedState)
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_later_trans_when_not_in_content() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneF)),
            ) {
                transitions(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_later_trans_when_not_in_content_from_variant() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneE)),
            ) {
                transitions(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_idle_when_only_idle() = runTest {
        val expectedState = Idle(SceneA)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneA)),
            ) {
                transitions(expectedState)
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_idle_with_overlays_when_no_transition_has_element_in_it() = runTest {
        val expectedState = Idle(SceneD, setOf(OverlayA, OverlayB))
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                SceneA,
                expectedState.currentOverlays,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneF)),
            ) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_idle_with_overlays_currentScene_is_initial_scene() = runTest {
        val expectedState = Idle(SceneA, setOf(OverlayB))
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                expectedState.currentScene,
                setOf(OverlayA),
                elementsComposedInContent = mapOf(TestElement to setOf(SceneF)),
            ) {
                transitions(transition(OverlayA, OverlayB))
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_topLevel_last_trans_when_shared_element() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent =
                    mapOf(
                        TestElement to
                            setOf(SceneA, SceneB, SceneE, SceneF, NestedSceneA, NestedSceneB)
                    ),
            ) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD), expectedState)

                child(nestedInParentContent = SceneA) {
                    transitions(transition(NestedSceneA, NestedSceneB))
                }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_topLevel_trans_where_it_is_a_shared_element() = runTest {
        val expectedState = transition(SceneE, SceneF)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneE, SceneF)),
            ) {
                transitions(expectedState, transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneA) {
                    transitions(transition(NestedSceneA, NestedSceneB))
                }

                child(nestedInParentContent = SceneC) {
                    transitions(transition(NestedSceneC, NestedSceneD))
                }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_transition_when_no_match_on_topLevel() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(NestedSceneA, NestedSceneB)),
            ) {
                transitions(
                    transition(SceneE, SceneF),
                    transition(SceneA, SceneB),
                    transition(SceneC, SceneD),
                )

                child(nestedInParentContent = SceneC) { transitions(expectedState) }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_topLevel_trans_where_it_is_composed_not_picking_decoys() = runTest {
        val expectedState = transition(SceneE, SceneF)

        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneE)),
            ) {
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

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nestedStl_trans_where_it_is_composed_not_picking_decoys() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)

        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(NestedSceneA)),
            ) {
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

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nestedNestedStl_trans_where_it_is_composed_not_picking_decoys() = runTest {
        val expectedState = transition(NestedNestedSceneA, NestedNestedSceneB)

        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(NestedNestedSceneA)),
            ) {
                transitions(transition(SceneC, SceneD), transition(SceneA, SceneB))

                child(nestedInParentContent = SceneD) {
                    transitions(
                        transition(NestedSceneA, NestedSceneB),
                        transition(NestedSceneC, NestedSceneD),
                    )

                    child(nestedInParentContent = NestedSceneA) { transitions(expectedState) }
                }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_stl_trans_where_it_is_a_shared_element() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(NestedSceneA, NestedSceneB)),
            ) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneC) {
                    transitions(
                        transition(NestedSceneC, NestedSceneD),
                        expectedState,
                        transition(NestedSceneE, NestedSceneF),
                    )
                }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_nested_idle_where_transition_claims_prio_but_doesnt_have_a_trans() = runTest {
        val expectedState = transition(NestedNestedSceneA, NestedNestedSceneB)

        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent =
                    mapOf(TestElement to setOf(SceneA, SceneB, SceneC, NestedNestedSceneA)),
            ) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneC) {
                    transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                    child(nestedInParentContent = SceneC) { transitions(expectedState) }
                }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_idle_with_current_and_overlay_when_no_match_anywhere() = runTest {
        val elementKey = TestElement
        val expectedState = Idle(SceneD, setOf(OverlayA))
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                SceneA,
                setOf(OverlayA),
                elementsComposedInContent = mapOf(TestElement to setOf(SceneE, SceneF)),
            ) {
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

        val actualState = elementState(result.state, result.elementLookups[elementKey]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_idle_with_no_match_in_nested_stl_even_when_matches_later_are_available() = runTest {
        val elementKey = TestElement
        val expectedState = Idle(NestedSceneB, setOf(OverlayB))
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                SceneC, // Start at SceneC to make child reachable
                setOf(OverlayA),
                elementsComposedInContent =
                    mapOf(TestElement to setOf(SceneA, SceneB, NestedSceneD, NestedSceneB)),
            ) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(
                    nestedInParentContent = SceneC,
                    initialScene = NestedSceneB, // Child at NestedSceneB
                    initialOverlays = setOf(OverlayB),
                    additionalContainedScenes = listOf(NestedSceneD),
                ) {
                    // Remove the transition to avoid it being picked up
                    // transitions(transition(NestedSceneA, NestedSceneB))
                }
            }

        val actualState = elementState(result.state, result.elementLookups[elementKey]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun defer_pick_to_nested_stl_when_parent_transition_has_content_but_no_transformation() =
        runTest {
            val Shade = SceneKey("Shade")
            val QuickSettings = SceneKey("QuickSettings")
            val Lockscreen = SceneKey("Lockscreen")
            val QsMainPanel = SceneKey("QsMainPanel")

            val result =
                fakeSceneTransitionLayoutState(
                    backgroundScope,
                    elementsComposedInContent = mapOf(TestElement to setOf(QsMainPanel)),
                ) {
                    transitions(
                        transition(Shade, QuickSettings),
                        transition(QuickSettings, Lockscreen),
                    )

                    child(nestedInParentContent = QuickSettings) { transitions(Idle(QsMainPanel)) }
                }

            val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
            assertThat(actualState).isEqualTo(Idle(QsMainPanel))
        }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_topLevel_trans_where_it_has_a_transformation() = runTest {
        val key = TestElement
        val expectedState = transition(SceneE, SceneF).withTransformation(key, SceneE)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneG)),
            ) {
                transitions(transition(SceneA, SceneB), expectedState, transition(SceneC, SceneD))

                child(nestedInParentContent = SceneE) { transitions(transition(SceneG, SceneH)) }
            }

        val actualState = elementState(result.state, result.elementLookups[key]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_stl_trans_where_it_has_a_transformation() = runTest {
        val key = TestElement
        val expectedState = transition(SceneE, SceneF).withTransformation(key, SceneE)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                elementsComposedInContent = mapOf(TestElement to setOf(SceneH)),
            ) {
                transitions(transition(SceneA, SceneB), transition(SceneC, SceneD))

                child(nestedInParentContent = SceneC) {
                    transitions(expectedState, transition(SceneA, SceneB))

                    child(nestedInParentContent = SceneE) {
                        transitions(transition(SceneG, SceneH))
                    }
                }
            }

        val actualState = elementState(result.state, result.elementLookups[key]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_state_when_parent_is_idle_and_element_in_child_scene() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                SceneA,
                elementsComposedInContent = mapOf(TestElement to setOf(NestedSceneB)),
            ) {
                child(nestedInParentContent = SceneA) { transitions(expectedState) }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_state_when_parent_is_idle_and_element_in_child_overlay() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                SceneA,
                setOf(OverlayA),
                elementsComposedInContent = mapOf(TestElement to setOf(NestedSceneB)),
            ) {
                child(nestedInParentContent = OverlayA) { transitions(expectedState) }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun pick_nested_state_when_parent_has_fallback_and_element_in_child_overlay() = runTest {
        val expectedState = transition(NestedSceneA, NestedSceneB)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                SceneA,
                setOf(OverlayA),
                elementsComposedInContent = mapOf(TestElement to setOf(NestedSceneA)),
            ) {
                transitions(transition(SceneB, SceneC))

                child(nestedInParentContent = OverlayA) { transitions(expectedState) }
            }

        val actualState = elementState(result.state, result.elementLookups[TestElement]!!)
        assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun movableElementLookup_isComposedInNestedContent() = runTest {
        val movableKey =
            MovableElementKey(
                "MovableA",
                contents = immutableArraySetOf(NestedSceneA),
                nestedInContents = immutableArraySetOf(SceneB),
            )
        val lookup = MovableElementLookup(movableKey)
        val result = fakeSceneTransitionLayoutState(backgroundScope, SceneA) {}

        assertThat(lookup.isComposedInNestedContent(result.state, SceneB)).isTrue()
        assertThat(lookup.isComposedInNestedContent(result.state, SceneA)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_REDESIGN_ELEMENT_STATE)
    fun movableElementLookup_getNestedState() = runTest {
        val movableKey =
            MovableElementKey(
                "MovableA",
                contents = immutableArraySetOf(NestedSceneA),
                nestedInContents = immutableArraySetOf(SceneB),
            )
        val lookup = MovableElementLookup(movableKey)
        val result =
            fakeSceneTransitionLayoutState(
                backgroundScope,
                SceneA,
                elementsComposedInContent = mapOf(TestElement to setOf(NestedSceneA)),
            ) {
                transitions(transition(SceneA, SceneB))

                child(nestedInParentContent = SceneB) { transitions(Idle(NestedSceneA)) }
            }

        val parentState = result.state
        val childState = parentState.contentState[SceneB]!!.nestedElementToState[TestElement]!!

        val nestedState = lookup.getNestedState(parentState, SceneB)
        assertThat(nestedState).isEqualTo(childState)
    }

    private class FakeSceneTransitionLayoutStateResult(
        val state: MutableSceneTransitionLayoutStateImpl,
        val elementLookups: Map<ElementKey, ElementLookup>,
    )

    private class FakeSceneStateBuilder(
        val scope: CoroutineScope,
        val initialScene: SceneKey = SceneA,
        val initialOverlays: Set<OverlayKey> = emptySet(),
        val parentPath: List<ContentKey> = emptyList(),
        val contentToPath: MutableMap<ContentKey, List<ContentKey>> = mutableMapOf(),
        val contentToState: MutableMap<ContentKey, MutableSceneTransitionLayoutStateImpl> =
            mutableMapOf(),
        val elementsComposedInContent: Map<ElementKey, Set<ContentKey>> = emptyMap(),
    ) {
        val transitionStates = mutableListOf<TransitionState>()
        val children =
            mutableMapOf<
                ContentKey,
                MutableMap<ContentKey, MutableSceneTransitionLayoutStateImpl>,
            >()
        val computedElementLookups = mutableMapOf<ElementKey, ElementLookup>()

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
            val childBuilder =
                FakeSceneStateBuilder(
                    scope,
                    initialScene,
                    initialOverlays,
                    parentPath + nestedInParentContent,
                    contentToPath,
                    contentToState,
                    elementsComposedInContent,
                )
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

            state.phaseSafeTransitionStates = state.transitionStates

            // Register paths and states for this state's local scenes
            val myScenes = mutableSetOf<ContentKey>()
            myScenes.add(initialScene)
            myScenes.addAll(initialOverlays)
            transitionStates.forEach { state ->
                when (state) {
                    is Idle -> {
                        myScenes.add(state.currentScene)
                        myScenes.addAll(state.currentOverlays)
                    }
                    is Transition -> {
                        myScenes.add(state.fromContent)
                        myScenes.add(state.toContent)
                    }
                }
            }

            myScenes.forEach { scene ->
                contentToPath[scene] = parentPath + scene
                contentToState[scene] = state
            }

            // Populate elements after all children are built and paths are known
            if (parentPath.isEmpty()) { // Only do this at root
                elementsComposedInContent.forEach { (elementKey, contents) ->
                    val stateByContent = mutableMapOf<ContentKey, Element.State>()
                    contents.forEach { content ->
                        val path = contentToPath[content] ?: listOf(content)
                        val elementStateObj = Element.State(path)
                        path.forEach { node -> stateByContent[node] = elementStateObj }

                        for (i in 0 until path.size - 1) {
                            val parentContent = path[i]
                            val childContent = path[i + 1]
                            val parentState = contentToState[parentContent]
                            val childState = contentToState[childContent]

                            if (parentState != null && childState != null) {
                                val contentStateObj =
                                    (parentState.contentState).getOrPut(parentContent) {
                                        ContentState()
                                    }
                                contentStateObj.nestedElementToState[elementKey] = childState
                                contentStateObj.nestedContentToState[childContent] = childState
                            }
                        }
                    }
                    val elementObj =
                        Element(elementKey).apply { this.stateByContent.putAll(stateByContent) }
                    computedElementLookups[elementKey] = DefaultElementLookup(elementObj)
                }
            }

            return state
        }
    }

    private fun fakeSceneTransitionLayoutState(
        scope: CoroutineScope,
        initialScene: SceneKey = SceneA,
        initialOverlays: Set<OverlayKey> = emptySet(),
        elementsComposedInContent: Map<ElementKey, Set<ContentKey>> = emptyMap(),
        builder: FakeSceneStateBuilder.() -> Unit,
    ): FakeSceneTransitionLayoutStateResult {
        val b =
            FakeSceneStateBuilder(
                scope,
                initialScene,
                initialOverlays,
                elementsComposedInContent = elementsComposedInContent,
            )
        b.builder()
        val state = b.build()
        return FakeSceneTransitionLayoutStateResult(state, b.computedElementLookups)
    }

    private fun MovableElementKey(
        debugName: String,
        contents: ImmutableArraySet<ContentKey>,
        nestedInContents: ImmutableArraySet<ContentKey>,
    ): MovableElementKey {
        val picker =
            object : StaticElementContentPicker {
                override val contents = contents
                override val nestedInContents = nestedInContents

                override fun contentDuringTransition(
                    element: ElementKey,
                    transition: Transition,
                    fromContentZIndex: Long,
                    toContentZIndex: Long,
                ): ContentKey {
                    return pickSingleContentIn(contents + nestedInContents, transition, element)
                }
            }
        return MovableElementKey(debugName, picker)
    }
}

private val SceneA = SceneKey("SceneA")
private val SceneB = SceneKey("SceneB")
private val SceneC = SceneKey("SceneC")
private val SceneD = SceneKey("SceneD")
private val SceneE = SceneKey("SceneE")
private val SceneF = SceneKey("SceneF")
private val SceneG = SceneKey("SceneG")
private val SceneH = SceneKey("SceneH")

private val OverlayA = OverlayKey("OverlayA")
private val OverlayB = OverlayKey("OverlayB")

private val NestedSceneA = SceneKey("NestedSceneA")
private val NestedSceneB = SceneKey("NestedSceneB")
private val NestedSceneC = SceneKey("NestedSceneC")
private val NestedSceneD = SceneKey("NestedSceneD")
private val NestedSceneE = SceneKey("NestedSceneE")
private val NestedSceneF = SceneKey("NestedSceneF")
private val NestedSceneG = SceneKey("NestedSceneG")
private val NestedSceneH = SceneKey("NestedSceneH")
private val NestedSceneI = SceneKey("NestedSceneI")
private val NestedSceneJ = SceneKey("NestedSceneJ")
private val NestedSceneK = SceneKey("NestedSceneK")

private val NestedNestedSceneA = SceneKey("NestedNestedSceneA")
private val NestedNestedSceneB = SceneKey("NestedNestedSceneB")
private val NestedNestedSceneC = SceneKey("NestedNestedSceneC")

private val TestElement = ElementKey("A")
