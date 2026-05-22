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

package com.android.settingslib.metadata.preferencesapi.types

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ETypeTest {

    @Test
    fun stringType_roundtripsCorrectly() {
        val type = EType.String
        val original = "hello world"
        val serialized = type.toString(original)
        assertThat(serialized).isEqualTo("hello world")

        val deserialized = type.fromString(serialized)
        assertThat(deserialized).isEqualTo(original)
    }

    @Test
    fun booleanType_roundtripsCorrectly() {
        val type = EType.Boolean
        assertThat(type.toString(true)).isEqualTo("true")
        assertThat(type.toString(false)).isEqualTo("false")

        assertThat(type.fromString("true")).isTrue()
        assertThat(type.fromString("false")).isFalse()
    }

    @Test
    fun intType_roundtripsCorrectly() {
        val type = EType.Int
        assertThat(type.toString(1234)).isEqualTo("1234")
        assertThat(type.toString(-5)).isEqualTo("-5")

        assertThat(type.fromString("1234")).isEqualTo(1234)
        assertThat(type.fromString("-5")).isEqualTo(-5)
    }

    @Test
    fun listType_integers_roundtripsCorrectly() {
        val listType = EType.List(EType.Int)
        val original = listOf(1, -2, 3)
        val serialized = listType.toString(original)
        assertThat(serialized).isEqualTo("[1,-2,3]")

        val deserialized = listType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun listType_booleans_roundtripsCorrectly() {
        val listType = EType.List(EType.Boolean)
        val original = listOf(true, false)
        val serialized = listType.toString(original)
        assertThat(serialized).isEqualTo("[true,false]")

        val deserialized = listType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun listType_strings_roundtripsCorrectly() {
        val listType = EType.List(EType.String)
        val original = listOf("hello", "world")
        val serialized = listType.toString(original)
        assertThat(serialized).isEqualTo("[\"hello\",\"world\"]")

        val deserialized = listType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun listType_invalidJson_throwsException() {
        val listType = EType.List(EType.Int)

        val invalidJson = "[1, 2, not_a_number]"
        assertThrows(IllegalArgumentException::class.java) {
            listType.fromString(invalidJson)
        }
    }
}
