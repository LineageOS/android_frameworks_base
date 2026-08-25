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

object GeneratorUtils {
    fun wrapWithProtoSections(body: String, protoPath: List<String>): String {
        val writerVar = InjectedNames.WRITER_VARIABLE
        val startSections = protoPath.map { "$writerVar.startMessage($it);" }
        val endSections = protoPath.map { "$writerVar.endMessage();" }.reversed()
        return (startSections + listOf(body) + endSections).joinToString(" ")
    }

    fun writeEmptyProtoMessage(protoPath: List<String>): String {
        require(protoPath.isNotEmpty())
        val outerPath = protoPath.dropLast(1)
        val lastField = protoPath.last()
        return wrapWithProtoSections(
            "${InjectedNames.WRITER_VARIABLE}.writeEmptyMessage($lastField);",
            outerPath,
        )
    }

    fun generateFieldLogAllStatement(field: TrackedGraph.Field): String {
        if (field.collectionType != CollectionType.NONE) {
            val sizeExpr = field.collectionType.getLoopBound(field.name)
            val loop = generateCollectionLogAllLoop(field)
            val condition =
                if (field.isNullable) {
                    "${field.name} != null && $sizeExpr > 0"
                } else {
                    "$sizeExpr > 0"
                }
            return if (field.isNested) {
                val emptyMsg = writeEmptyProtoMessage(field.proto.path)
                """
                if ($condition) {
                    $loop
                } else {
                    $emptyMsg
                }
                """
                    .trimIndent()
            } else {
                """
                if ($condition) {
                    $loop
                }
                """
                    .trimIndent()
            }
        }

        if (!field.isNested) {
            return generateFieldLogStatements(field, field.name)
        }

        val emptyMsg =
            if (field.proto.path.isNotEmpty()) {
                writeEmptyProtoMessage(field.proto.path)
            } else {
                ""
            }
        val logNested = generateFieldLogStatements(field, field.name)
        return if (field.isNullable) {
            """
            $emptyMsg
            if (${field.name} != null) {
                $logNested
            }
            """
                .trimIndent()
        } else {
            """
            $emptyMsg
            $logNested
            """
                .trimIndent()
        }
    }

    fun generateCollectionLogAllLoop(field: TrackedGraph.Field): String {
        val sizeExpr = field.collectionType.getLoopBound(field.name)
        val elemExpr =
            field.collectionType.getElementAccess(field.name, InjectedNames.LOOP_VARIABLE)
        val logElem = generateFieldLogStatements(field, elemExpr)
        return generateForLoop(sizeExpr, logElem)
    }

    fun generateForLoop(bound: String, body: String): String =
        """
        for (int ${InjectedNames.LOOP_VARIABLE} = 0; ${InjectedNames.LOOP_VARIABLE} < $bound; ++${InjectedNames.LOOP_VARIABLE}) {
            $body
        }
        """
            .trimIndent()

    fun generateFieldLogStatements(field: TrackedGraph.Field, valueExpr: String): String {
        require(
            field.transform == TransformType.NONE ||
                field.transform == TransformType.IDENTITY_HASH_CODE
        ) {
            "Unsupported transform type ${field.transform.name}"
        }

        if (field.isNested) {
            val call = generateLogAllMethodCall(field, valueExpr)
            return wrapWithProtoSections(call, field.proto.path)
        }

        val logValue =
            if (field.transform == TransformType.IDENTITY_HASH_CODE) {
                "System.identityHashCode($valueExpr)"
            } else {
                valueExpr
            }
        val lastProto = field.proto.path.last()
        val body = "${InjectedNames.WRITER_VARIABLE}.writeField($lastProto, $logValue);"
        return wrapWithProtoSections(body, field.proto.path.dropLast(1))
    }

    fun generateLogAllMethodCall(field: TrackedGraph.Field, valueExpr: String): String {
        val nestedType = requireNotNull(field.nestedType)
        return if (nestedType.isInstrumentable) {
            val methodName =
                if (field.isPolymorphic) {
                    "${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_VARIABLE})"
                } else {
                    "${InjectedNames.logAllMethod(field.type.fqn)}(${InjectedNames.WRITER_VARIABLE})"
                }
            "$valueExpr.$methodName;"
        } else {
            val companionFqn = InjectedNames.companionClassFqn(field.type.fqn)
            "$companionFqn.logAll($valueExpr, ${InjectedNames.WRITER_VARIABLE});"
        }
    }

    fun generateLogChangesMethodCall(field: TrackedGraph.Field, valueExpr: String): String {
        val nestedType = requireNotNull(field.nestedType)
        require(nestedType.isInstrumentable) {
            "Non-instrumentable types do not support logChanges: ${field.toUserFacingString()}"
        }
        val methodName =
            if (field.isPolymorphic) {
                "${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_VARIABLE})"
            } else {
                "${InjectedNames.logChangesMethod(field.type.fqn)}(${InjectedNames.WRITER_VARIABLE})"
            }
        return "$valueExpr.$methodName;"
    }

    fun generateIsDirtyMethodCall(field: TrackedGraph.Field, valueExpr: String): String {
        val nestedType = requireNotNull(field.nestedType)
        return if (nestedType.isInstrumentable) {
            val methodName =
                if (field.isPolymorphic) {
                    "${InjectedNames.ENTRYPOINT_IS_DIRTY_METHOD}()"
                } else {
                    "${InjectedNames.isDirtyMethod(field.type.fqn)}()"
                }
            "$valueExpr.$methodName"
        } else {
            "${InjectedNames.companionClassIsDirtyMethod(field.type.fqn)}($valueExpr)"
        }
    }
}
