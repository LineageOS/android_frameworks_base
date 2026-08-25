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

class GeneratorLogAllMethod {
    fun generateFinalMethod(type: TrackedGraph.Type, bitset: GeneratorBitset?): String {
        val statements = mutableListOf<String>()

        if (type.trackedParent != null) {
            val superCall =
                "super.${InjectedNames.logAllMethod(requireNotNull(type.trackedParent).type.fqn)}(${InjectedNames.WRITER_VARIABLE});"
            val superCallWrapped =
                GeneratorUtils.wrapWithProtoSections(
                    superCall,
                    requireNotNull(type.trackedParent).proto.path,
                )
            statements.add(superCallWrapped)
        }

        if (type.identityHashProto.isNotEmpty()) {
            val lastProto = type.identityHashProto.last()
            val logStatement =
                "${InjectedNames.WRITER_VARIABLE}.writeField($lastProto, System.identityHashCode(this));"
            val wrapped =
                GeneratorUtils.wrapWithProtoSections(
                    logStatement,
                    type.identityHashProto.dropLast(1),
                )
            statements.add(wrapped)
        }

        for (field in type.fields.sortedBy { it.name }) {
            statements.add(GeneratorUtils.generateFieldLogAllStatement(field))
        }

        if (bitset != null) {
            statements.add(bitset.generateClearStatement())
        }

        val body = statements.joinToString("\n")
        val methodName = InjectedNames.logAllMethod(type.fqn)
        return """
            ${InjectedNames.ANNOTATION_GENERATED}
            ${InjectedNames.ANNOTATION_HIDE}
            public final void $methodName(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $body
            }
        """
            .trimIndent()
    }

    fun generatePolymorphicMethod(type: TrackedGraph.Type): String {
        val call = "${InjectedNames.logAllMethod(type.fqn)}(${InjectedNames.WRITER_VARIABLE});"
        val body = GeneratorUtils.wrapWithProtoSections(call, type.entryPointProto)
        return """
            ${InjectedNames.ANNOTATION_GENERATED}
            ${InjectedNames.ANNOTATION_HIDE}
            public void ${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $body
            }
        """
            .trimIndent()
    }
}
