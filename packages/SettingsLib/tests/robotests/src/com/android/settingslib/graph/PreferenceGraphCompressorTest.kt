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

package com.android.settingslib.graph

import com.android.settingslib.graph.proto.KeyParametersProto
import com.android.settingslib.graph.proto.ParameterizedPreferenceScreenProto
import com.android.settingslib.graph.proto.PreferenceGraphProto
import com.android.settingslib.graph.proto.PreferenceScreenProto
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PreferenceGraphCompressorTest {

    private data class TestFileParams(val originalSize: Int, val shrunkenSize: Int)

    private val testFiles = mapOf(
        "test_graph.pb" to TestFileParams(originalSize = 1676126, shrunkenSize = 752510),
        "test_graph_2.pb" to TestFileParams(originalSize = 4244674, shrunkenSize = 1363610),
        "test_graph_3.pb" to TestFileParams(originalSize = 7680882, shrunkenSize = 591625)
    )

    @Test
    fun shrinkAndExpand_returnsOriginalProto() {
        for ((fileName, _) in testFiles) {
            val originalProto = javaClass.classLoader?.getResourceAsStream(fileName).use {
                it ?: throw IllegalArgumentException("File not found: $fileName")
                PreferenceGraphProto.parseFrom(it)
            }

            val shrunkProto = PreferenceGraphCompressor.shrink(originalProto)
            val expandedProto = PreferenceGraphCompressor.expand(shrunkProto)

            assertWithMessage("Binary mismatch for file: $fileName")
                .that(expandedProto.toByteString())
                .isEqualTo(originalProto.toByteString())

            assertWithMessage("Proto mismatch for file: $fileName")
                .that(expandedProto)
                .isEqualTo(originalProto)
        }
    }

    @Test
    fun shrink_reducesSize() {
        for ((fileName, params) in testFiles) {
            val originalProto = javaClass.classLoader?.getResourceAsStream(fileName).use {
                it ?: throw IllegalArgumentException("File not found: $fileName")
                PreferenceGraphProto.parseFrom(it)
            }

            assertWithMessage("Original size mismatch for file: $fileName")
                .that(originalProto.serializedSize)
                .isEqualTo(params.originalSize)

            val shrunkProto = PreferenceGraphCompressor.shrink(originalProto)

            assertWithMessage("Shrunken size mismatch for file: $fileName")
                .that(shrunkProto.serializedSize)
                .isEqualTo(params.shrunkenSize)

            assertWithMessage("Shrinking did not reduce size for file: $fileName")
                .that(shrunkProto.serializedSize)
                .isAtMost(originalProto.serializedSize)
        }
    }

    @Test
    fun expand_onOriginalProto_isNoOp() {
        for ((fileName, _) in testFiles) {
            val originalProto = javaClass.classLoader?.getResourceAsStream(fileName).use {
                it ?: throw IllegalArgumentException("File not found: $fileName")
                PreferenceGraphProto.parseFrom(it)
            }

            val expandedProto = PreferenceGraphCompressor.expand(originalProto)

            assertWithMessage("Failure for file: $fileName")
                .that(expandedProto.toByteString())
                .isEqualTo(originalProto.toByteString())
        }
    }

    @Test
    fun trimToBudget_deliversWithinBudget() {
        for ((fileName, _) in testFiles) {
            val originalProto = javaClass.classLoader?.getResourceAsStream(fileName).use {
                it ?: throw IllegalArgumentException("File not found: $fileName")
                PreferenceGraphProto.parseFrom(it)
            }

            val shrunkenProto = PreferenceGraphCompressor.shrink(originalProto)
            val trimmedProto = PreferenceGraphCompressor.trimToBudget(shrunkenProto)

            assertThat(trimmedProto.serializedSize)
                .isAtMost(PreferenceGraphCompressor.DEFAULT_MAX_BYTES_BUDGET)
        }
    }

    @Test
    fun trimToBudget_underBudget_retainsAllScreens() {
        val originalProto = javaClass.classLoader?.getResourceAsStream("test_graph.pb").use {
            it ?: throw IllegalArgumentException("File not found: test_graph.pb")
            PreferenceGraphProto.parseFrom(it)
        }

        // A small graph that already compresses to under the 500KB budget
        val smallProto = PreferenceGraphCompressor.pruneParameterizedScreens(originalProto, maxParams = 5)
        val shrunkenSmallProto = PreferenceGraphCompressor.shrink(smallProto)
        val trimmedProto = PreferenceGraphCompressor.trimToBudget(shrunkenSmallProto)

        assertThat(trimmedProto.toByteString()).isEqualTo(shrunkenSmallProto.toByteString())
    }

    @Test
    fun trimToBudget_strictNonParameterizedInvariant_preservesEverySingleStaticPreference() {
        for ((fileName, _) in testFiles) {
            val originalProto = javaClass.classLoader?.getResourceAsStream(fileName).use {
                it ?: throw IllegalArgumentException("File not found: $fileName")
                PreferenceGraphProto.parseFrom(it)
            }

            val shrunkenProto = PreferenceGraphCompressor.shrink(originalProto)
            val trimmedProto = PreferenceGraphCompressor.trimToBudget(shrunkenProto)

            for ((key, origScreen) in originalProto.screensMap) {
                if (!origScreen.parameterized) {
                    val trimmedScreen = trimmedProto.screensMap[key]
                    assertWithMessage("Static screen '$key' in $fileName was missing in trimmed proto")
                        .that(trimmedScreen)
                        .isNotNull()
                    assertWithMessage("Static screen '$key' in $fileName was altered")
                        .that(trimmedScreen?.toByteString())
                        .isEqualTo(origScreen.toByteString())
                }
            }
        }
    }

    @Test
    fun pruneParameterizedScreens_reducesParameterCount() {
        val screenBuilder = PreferenceScreenProto.newBuilder().setParameterized(true)
        for (i in 1..20) {
            val keyParams = KeyParametersProto.newBuilder().putValues("pkg", "com.app.$i").build()
            screenBuilder.addParameterizedScreens(
                ParameterizedPreferenceScreenProto.newBuilder().setKeyParameters(keyParams).build()
            )
            screenBuilder.addKeyParameters(keyParams)
        }
        val graph = PreferenceGraphProto.newBuilder().putScreens("app_screen", screenBuilder.build()).build()

        val pruned = PreferenceGraphCompressor.pruneParameterizedScreens(graph, maxParams = 5)
        val prunedScreen = pruned.screensMap["app_screen"]!!
        assertThat(prunedScreen.parameterizedScreensCount).isEqualTo(5)
        assertThat(prunedScreen.keyParametersCount).isEqualTo(5)
        assertThat(PreferenceGraphCompressor.getMaxParameterCount(pruned)).isEqualTo(5)
    }
}
