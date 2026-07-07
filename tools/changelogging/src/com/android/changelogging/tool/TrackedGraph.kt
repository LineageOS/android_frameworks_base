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

import com.android.changelogging.tool.TrackedParent as RawTrackedParent
import kotlin.properties.Delegates

class TrackedGraph(
    rawTypes: List<TrackedType>,
    rawFields: List<TrackedField>,
    val nonInstrumentableClasses: List<String> = emptyList(),
) {
    class Type(
        val fqn: String,
        val entryPointProto: List<String>,
        var isPolymorphic: Boolean,
        val isInstrumentable: Boolean,
    ) {
        lateinit var fields: List<Field>
        var trackedParent: TrackedParent? = null
        var isImmutable = false

        override fun toString(): String = "TrackedGraph.Type(fqn=$fqn)"
    }

    class Field(
        val name: String,
        val type: FieldType,
        val collectionType: CollectionType,
        val proto: Proto,
        val transform: TransformType,
        val isNullable: Boolean,
        val isFinal: Boolean,
    ) {
        lateinit var containingClass: Type
        var isImmutable = false
        var dirtyBitIndex: Int? = null
        var isPolymorphic: Boolean by Delegates.notNull()

        val isNested
            get() = type is FieldType.Nested

        override fun toString(): String =
            "TrackedGraph.Field(containingClass=${containingClass.fqn}, type=${type.fqn}, name=$name)"

        fun toUserFacingString(): String = "${containingClass.fqn}#$name"
    }

    data class TrackedParent(val type: Type, val proto: Proto, var dirtyBitIndex: Int? = null)

    sealed interface Proto {
        data object Inlined : Proto

        data class Path(val fieldIds: List<String>) : Proto

        val path
            get() =
                when (this) {
                    is Inlined -> emptyList()
                    is Path -> fieldIds
                }
    }

    sealed interface FieldType {
        val fqn: String

        val isNestedImmutable: Boolean
            get() = (this as? Nested)?.type?.isImmutable == true

        // For primitives, Strings, and fields with identity hash transform (i.e. integer)
        data class Simple(override val fqn: String) : FieldType

        // For nested types (reference the corresponding type node)
        class Nested(val classFqn: String) : FieldType {
            lateinit var type: Type

            override val fqn: String
                get() = classFqn
        }
    }

    val types: List<Type>
    private val fqnToType: Map<String, Type>
    private val fingerprintToField: Map<FieldFingerprint, Field>

    init {
        // Instantiate all types (no edges yet)
        types =
            rawTypes.map { rawType ->
                Type(
                    fqn = rawType.classFqn,
                    entryPointProto = rawType.entryPointProto,
                    isPolymorphic = rawType.isPolymorphic,
                    isInstrumentable = rawType.classFqn !in nonInstrumentableClasses,
                )
            }
        fqnToType = types.associateBy { it.fqn }

        // Instantiate all fields (no edges yet)
        val containingTypeFqnToFields =
            rawFields
                .map { rawField ->
                    val fieldType =
                        if (rawField.isNested) {
                            FieldType.Nested(rawField.fieldTypeFqn)
                        } else {
                            FieldType.Simple(rawField.fieldTypeFqn)
                        }
                    val proto =
                        if (rawField.isProtoInlined) {
                            Proto.Inlined
                        } else {
                            Proto.Path(rawField.proto)
                        }
                    val field =
                        Field(
                            name = rawField.fieldName,
                            type = fieldType,
                            collectionType = rawField.collectionType,
                            proto = proto,
                            isNullable = rawField.nullable,
                            transform = rawField.transform,
                            isFinal = rawField.isFinal,
                        )
                    rawField to field
                }
                .groupBy(
                    keySelector = { (rawField, _) -> rawField.containingClassFqn },
                    valueTransform = { (_, field) -> field },
                )

        // Set "type -> fields" edges
        fqnToType.forEach { _, type ->
            type.fields = containingTypeFqnToFields[type.fqn] ?: emptyList()
        }

        // Set "field -> type" edges
        val fields = containingTypeFqnToFields.flatMap { (_, fields) -> fields }
        fields.forEach { field ->
            if (field.type is FieldType.Nested) {
                field.type.type = requireNotNull(fqnToType[field.type.fqn])
            }
        }

        // Set "field -> containing type" edges
        containingTypeFqnToFields.forEach { (containingTypeFqn, fields) ->
            fields.forEach { field ->
                field.containingClass = requireNotNull(fqnToType[containingTypeFqn])
            }
        }

        // Set "type -> tracked parent" edges
        val fqnToRawType = rawTypes.associateBy { it.classFqn }
        fqnToType.forEach { _, type ->
            val rawType = requireNotNull(fqnToRawType[type.fqn])
            if (!rawType.hasTrackedParent()) {
                return@forEach
            }
            val parentRaw = rawType.trackedParent
            val parentType = requireNotNull(fqnToType[rawType.parentClassFqn])
            val proto =
                when (parentRaw) {
                    is RawTrackedParent.Inlined -> Proto.Inlined
                    is RawTrackedParent.Proto -> Proto.Path(parentRaw.protoPath)
                    else -> error("Unexpected raw tracked parent type")
                }
            type.trackedParent = TrackedParent(parentType, proto)
        }

        // Field lookup map
        fingerprintToField =
            fields.associateBy { FieldFingerprint(it.containingClass.fqn, it.name) }
    }

    fun getType(classFqn: String): Type? = fqnToType[classFqn]

    fun getField(classFqn: String, fieldName: String): Field? =
        fingerprintToField[FieldFingerprint(classFqn, fieldName)]
}

private data class FieldFingerprint(val classFqn: String, val fieldName: String)
