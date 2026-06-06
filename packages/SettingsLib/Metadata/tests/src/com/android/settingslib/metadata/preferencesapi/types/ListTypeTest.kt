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

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ListTypeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private enum class TestEnum(
        override val asApiValue: String,
        override val purpose: String,
    ) : EnumApiWithString<String> {
        ON("on", "State is On"),
        OFF("off", "State is Off"),
    }

    @Test
    fun getDescription_returnsCorrectDescription() {
        val stringListType = ListType.withString
        assertThat(stringListType.getDescription(context)).contains("List of:")
    }

    @Test
    fun getKey_returnsCorrectKey() {
        val intListType = ListType.withInt
        assertThat(intListType.getKey()).isEqualTo("List(AnyInt)")
    }

    @Test
    fun serialization_emptyList_returnsEmptyJsonArray() {
        val type = ListType.withString
        val serialized = type.externalType.toString(emptyList())
        assertThat(serialized).isEqualTo("[]")

        val deserialized = type.externalType.fromString(serialized)
        assertThat(deserialized).isEmpty()
    }

    @Test
    fun serialization_simpleStrings_roundtripsCorrectly() {
        val type = ListType.withString
        val original = listOf("hello", "world")
        val serialized = type.externalType.toString(original)
        assertThat(serialized).isEqualTo("[\"hello\",\"world\"]")

        val deserialized = type.externalType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun serialization_stringsWithCommasAndBackslashes_roundtripsCorrectly() {
        val type = ListType.withString
        val original = listOf("a,b", "c\\d", "e\\,f", "g\\\\,h")
        val serialized = type.externalType.toString(original)
        assertThat(serialized).isEqualTo("[\"a,b\",\"c\\\\d\",\"e\\\\,f\",\"g\\\\\\\\,h\"]")

        val deserialized = type.externalType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun serialization_integers_roundtripsCorrectly() {
        val type = ListType.withInt
        val original = listOf(1, -2, 333)
        val serialized = type.externalType.toString(original)
        assertThat(serialized).isEqualTo("[1,-2,333]")

        val deserialized = type.externalType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun serialization_booleans_roundtripsCorrectly() {
        val type = ListType.withBoolean
        val original = listOf(true, false, true)
        val serialized = type.externalType.toString(original)
        assertThat(serialized).isEqualTo("[true,false,true]")

        val deserialized = type.externalType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun serialization_customEnum_roundtripsCorrectly() {
        val customEnum = CustomEnum(TestEnum::class, "Test state enum")
        val type = ListType(customEnum)
        val original = listOf("on", "off", "on")
        val serialized = type.externalType.toString(original)
        assertThat(serialized).isEqualTo("[\"on\",\"off\",\"on\"]")

        val deserialized = type.externalType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun converters_delegatedToElementType() {
        val customEnum = CustomEnum(TestEnum::class, "Test state enum")
        val type = ListType(customEnum)

        val internalList = listOf(TestEnum.ON, TestEnum.OFF)
        val externalList = type.convertInternalToExternal(internalList)
        assertThat(externalList).containsExactly("on", "off").inOrder()

        val mappedBack = type.convertExternalToInternal(externalList)
        assertThat(mappedBack).containsExactly(TestEnum.ON, TestEnum.OFF).inOrder()
    }

    @Test
    fun serialization_nestedLists_roundtripsCorrectly() {
        val type = ListType(ListType.withInt)
        val original = listOf(listOf(1, 2), listOf(3, 4))
        val serialized = type.externalType.toString(original)
        assertThat(serialized).isEqualTo("[[1,2],[3,4]]")

        val deserialized = type.externalType.fromString(serialized)
        assertThat(deserialized).containsExactlyElementsIn(original).inOrder()
     }

    @Test
    fun companionObject_providesPrimitiveTypeShorthands() {
        assertThat(ListType.withString.elementType).isEqualTo(AnyString)
        assertThat(ListType.withInt.elementType).isEqualTo(AnyInt)
        assertThat(ListType.withBoolean.elementType).isEqualTo(AnyBoolean)
    }
}