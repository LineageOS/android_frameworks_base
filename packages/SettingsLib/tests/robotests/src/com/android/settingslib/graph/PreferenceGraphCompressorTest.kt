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

import com.android.settingslib.graph.proto.PreferenceGraphProto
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
}
