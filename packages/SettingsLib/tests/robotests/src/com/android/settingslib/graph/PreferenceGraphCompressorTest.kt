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
import com.android.settingslib.graph.proto.PreferenceGroupProto
import com.android.settingslib.graph.proto.PreferenceOrGroupProto
import com.android.settingslib.graph.proto.PreferenceProto
import com.android.settingslib.graph.proto.PreferenceScreenProto
import com.android.settingslib.graph.proto.TextProto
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

    private fun extractAllPreferencesFromScreen(screen: PreferenceScreenProto): List<PreferenceProto> {
        val list = mutableListOf<PreferenceProto>()
        fun recurse(group: PreferenceGroupProto) {
            for (item in group.preferencesList) {
                if (item.hasPreference()) {
                    list.add(item.preference)
                }
                if (item.hasGroup()) {
                    recurse(item.group)
                }
            }
        }
        if (screen.hasRoot()) {
            recurse(screen.root)
        }
        return list
    }

    @Test
    fun trimToBudget_strictNonParameterizedInvariant_preservesEverySingleStaticPreferenceAcrossRealProtobufs() {
        for ((fileName, _) in testFiles) {
            val originalProto = javaClass.classLoader?.getResourceAsStream(fileName).use {
                it ?: throw IllegalArgumentException("File not found: $fileName")
                PreferenceGraphProto.parseFrom(it)
            }

            // Extract baseline static screens and all their constituent preferences
            val originalStaticScreens = originalProto.screensMap.filterValues { !it.parameterized }
            val originalStaticPrefsByScreen = originalStaticScreens.mapValues { (_, screen) ->
                extractAllPreferencesFromScreen(screen)
            }

            assertThat(originalStaticScreens).isNotEmpty()

            val trimmedProto = PreferenceGraphCompressor.trimToBudget(originalProto)
            val trimmedStaticScreens = trimmedProto.screensMap.filterValues { !it.parameterized }
            val trimmedStaticPrefsByScreen = trimmedStaticScreens.mapValues { (_, screen) ->
                extractAllPreferencesFromScreen(screen)
            }

            // Invariant 1: Exact same set and count of static screens
            assertWithMessage("Static screen count mismatch for $fileName")
                .that(trimmedStaticScreens.size)
                .isEqualTo(originalStaticScreens.size)
            assertWithMessage("Static screen keys mismatch for $fileName")
                .that(trimmedStaticScreens.keys)
                .containsExactlyElementsIn(originalStaticScreens.keys)

            // Invariant 2: Byte-for-byte identity of every non-parameterized screen
            for ((screenKey, origScreen) in originalStaticScreens) {
                val trimmedScreen = trimmedStaticScreens[screenKey]
                assertWithMessage("Non-parameterized screen '$screenKey' in $fileName modified")
                    .that(trimmedScreen?.toByteString())
                    .isEqualTo(origScreen.toByteString())
            }

            // Invariant 3: Deep check of every constituent preference inside non-parameterized screens
            for ((screenKey, origPrefs) in originalStaticPrefsByScreen) {
                val trimmedPrefs = trimmedStaticPrefsByScreen[screenKey] ?: emptyList()
                assertWithMessage("Preference count mismatch in static screen '$screenKey' in $fileName")
                    .that(trimmedPrefs.size)
                    .isEqualTo(origPrefs.size)

                for (i in origPrefs.indices) {
                    val origPref = origPrefs[i]
                    val trimmedPref = trimmedPrefs[i]
                    assertWithMessage("Preference $i mismatch in static screen '$screenKey'")
                        .that(trimmedPref.toByteString())
                        .isEqualTo(origPref.toByteString())
                }
            }
        }
    }

    @Test
    fun trimToBudget_mixedComplexHierarchy_onlyPrunesParameterizedLeaves() {
        val graphBuilder = PreferenceGraphProto.newBuilder()

        // 50 Rich static screens with deeply nested groups and custom preferences
        val staticScreenKeys = (1..50).map { "static_screen_$it" }
        for (key in staticScreenKeys) {
            val groupBuilder = PreferenceGroupProto.newBuilder()
            for (p in 1..10) {
                val pref = PreferenceProto.newBuilder()
                    .setKey("${key}_pref_$p")
                    .setTitle(TextProto.newBuilder().setString("Title for $key pref $p").build())
                    .setSummary(TextProto.newBuilder().setString("Summary for $key pref $p").build())
                    .build()
                groupBuilder.addPreferences(PreferenceOrGroupProto.newBuilder().setPreference(pref).build())
            }
            // Add a nested subgroup
            val subGroup = PreferenceGroupProto.newBuilder()
            for (sp in 1..5) {
                val pref = PreferenceProto.newBuilder()
                    .setKey("${key}_subpref_$sp")
                    .setTitle(TextProto.newBuilder().setString("Sub title for $key subpref $sp").build())
                    .build()
                subGroup.addPreferences(PreferenceOrGroupProto.newBuilder().setPreference(pref).build())
            }
            groupBuilder.addPreferences(PreferenceOrGroupProto.newBuilder().setGroup(subGroup.build()).build())

            val staticScreen = PreferenceScreenProto.newBuilder()
                .setParameterized(false)
                .setRoot(groupBuilder.build())
                .build()
            graphBuilder.putScreens(key, staticScreen)
        }

        // 10 Parameterized screens with 1500 parameters each
        val paramScreenKeys = (1..10).map { "param_screen_$it" }
        for (key in paramScreenKeys) {
            val paramScreenBuilder = PreferenceScreenProto.newBuilder().setParameterized(true)
            for (p in 1..1500) {
                val keyParams = KeyParametersProto.newBuilder()
                    .putValues("pkg", "com.example.app.$p")
                    .putValues("uid", "${10000 + p}")
                    .putValues("label", "Application Name For Package Number $p")
                    .build()
                paramScreenBuilder.addParameterizedScreens(
                    ParameterizedPreferenceScreenProto.newBuilder().setKeyParameters(keyParams).build()
                )
                paramScreenBuilder.addKeyParameters(keyParams)
            }
            graphBuilder.putScreens(key, paramScreenBuilder.build())
        }

        val originalGraph = graphBuilder.build()
        val initialShrunkSize = PreferenceGraphCompressor.shrink(originalGraph).serializedSize
        assertThat(initialShrunkSize).isGreaterThan(500 * 1024)

        val trimmedGraph = PreferenceGraphCompressor.trimToBudget(originalGraph)
        val trimmedShrunkSize = PreferenceGraphCompressor.shrink(trimmedGraph).serializedSize
        assertThat(trimmedShrunkSize).isAtMost(PreferenceGraphCompressor.DEFAULT_MAX_BYTES_BUDGET)

        // Verify every single one of the 50 static screens is 100% identical byte-for-byte
        for (key in staticScreenKeys) {
            val origScreen = originalGraph.screensMap[key]!!
            val trimmedScreen = trimmedGraph.screensMap[key]
            assertWithMessage("Static screen $key was corrupted or removed during budget trimming")
                .that(trimmedScreen?.toByteString())
                .isEqualTo(origScreen.toByteString())

            val origPrefs = extractAllPreferencesFromScreen(origScreen)
            val trimmedPrefs = extractAllPreferencesFromScreen(trimmedScreen!!)
            assertThat(trimmedPrefs.map { it.key }).containsExactlyElementsIn(origPrefs.map { it.key }).inOrder()
        }

        // Verify that parameterized screens were pruned
        for (key in paramScreenKeys) {
            val trimmedParamScreen = trimmedGraph.screensMap[key]!!
            assertThat(trimmedParamScreen.parameterizedScreensCount).isLessThan(500)
            assertThat(trimmedParamScreen.parameterizedScreensCount).isGreaterThan(0)
        }
    }
}
