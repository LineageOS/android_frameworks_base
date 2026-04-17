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
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.compose.animation.scene.TestScenes.SceneA
import com.android.compose.animation.scene.TestScenes.SceneB
import com.android.compose.animation.scene.TestScenes.SceneC
import com.android.compose.animation.scene.TestScenes.SceneD
import com.android.compose.animation.scene.TestScenes.SceneE
import com.android.compose.animation.scene.TestScenes.SceneF
import com.android.compose.animation.scene.TestScenes.SceneG
import com.android.compose.animation.scene.TestScenes.SceneH
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.content.state.TransitionState.Idle
import com.android.compose.animation.scene.transformation.Fade
import com.android.compose.animation.scene.transformation.Transformation
import com.android.compose.animation.scene.transformation.TransformationMatcher
import com.android.compose.test.transition
import com.google.common.truth.Truth.assertThat
import kotlin.collections.listOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ElementStateTest {
    @get:Rule val setFlagsRule = SetFlagsRule()

    @Test
    fun pick_last_trans() {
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
    fun pick_later_trans_when_not_in_content() {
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
    fun pick_later_trans_when_not_in_content_from_variant() {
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
    fun pick_idle_when_only_idle() {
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
    fun pick_null_when_no_transition_has_element_in_it() {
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
    fun pick_topLevel_last_trans_when_shared_element() {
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
    fun pick_topLevel_trans_where_it_is_a_shared_element() {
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
    fun pick_nested_transition_when_no_match_on_topLevel() {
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
    fun pick_topLevel_trans_where_it_has_a_transformation() {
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
    fun pick_nested_stl_trans_where_it_has_a_transformation() {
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
    fun pick_nested_stl_trans_where_it_is_a_shared_element() {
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
    fun pick_nested_nested_idle_where_transition_claims_prio_but_doesnt_have_a_trans() {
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
    fun pick_null_when_no_match_anywhere() {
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
    fun defer_pick_to_nested_stl_when_parent_transition_has_content_but_no_transformation() {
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

    private fun TransitionState.Transition.withTransformation(
        element: ElementKey,
        content: ContentKey,
        transformation: Transformation = Fade(CompositingStrategy.Auto),
    ): TransitionState.Transition {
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
}
