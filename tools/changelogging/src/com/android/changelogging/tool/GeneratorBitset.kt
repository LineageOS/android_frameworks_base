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

package com.android.changelogging.tool

class GeneratorBitset(private val type: TrackedGraph.Type, private val dirtyBitIndices: List<Int>) {
    val javaType: String
    val stringLiteralSuffix: String
    val setAllMask: String

    init {
        check(dirtyBitIndices.all { it in 0..63 }) {
            "Bitset indices must be in range 0..63, got: $dirtyBitIndices"
        }
        val maxIndex = dirtyBitIndices.maxOrNull() ?: -1
        if (maxIndex >= 32) {
            javaType = "long"
            stringLiteralSuffix = "L"
        } else {
            javaType = "int"
            stringLiteralSuffix = ""
        }
        val mask = dirtyBitIndices.fold(0L) { acc, bit -> acc or (1L shl bit) }
        setAllMask = "0x${java.lang.Long.toHexString(mask)}$stringLiteralSuffix"
    }

    fun generateSetDirtyMethod(): String {
        val methodName = InjectedNames.setDirtyMethod(type.fqn)
        return """
            ${InjectedNames.ANNOTATION_GENERATED}
            ${InjectedNames.ANNOTATION_HIDE}
            public final void $methodName(int fieldId) {
                ${InjectedNames.BITSET_VARIABLE} |= 1$stringLiteralSuffix << fieldId;
            }
        """
            .trimIndent()
    }

    fun generateBitsetDeclaration(): String =
        "${InjectedNames.ANNOTATION_GENERATED} private $javaType ${InjectedNames.BITSET_VARIABLE} = $setAllMask;"

    fun generateClearStatement(): String = "${InjectedNames.BITSET_VARIABLE} = 0;"

    fun generateIsDirtyCheckStatement(): String =
        "if (${InjectedNames.BITSET_VARIABLE} != 0) { return true; }"

    fun generateBitCheckExpression(fieldId: Int): String =
        "${InjectedNames.BITSET_VARIABLE} & (1$stringLiteralSuffix << $fieldId)"

    companion object {
        fun create(type: TrackedGraph.Type): GeneratorBitset? {
            if (type.isImmutable) {
                return null
            }
            val dirtyBitIndices = type.fields.mapNotNull { it.dirtyBitIndex }
            if (dirtyBitIndices.isEmpty()) {
                return null
            }
            return GeneratorBitset(type, dirtyBitIndices)
        }
    }
}
