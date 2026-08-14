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

import kotlin.properties.Delegates

sealed interface ChangeTracking {
    data object Immutable : ChangeTracking

    data object DirtyBitset : ChangeTracking

    data class DirtySet(val mutatorMethods: Set<String> = emptySet()) : ChangeTracking
}

class TrackedGraph(
    rawTypes: List<RawType>,
    val nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
) {
    class Type(
        val fqn: String,
        val entryPointProto: List<String>,
        var isPolymorphic: Boolean,
        val identityHashProto: List<String>,
        val isInstrumentable: Boolean,
    ) {
        lateinit var fields: List<Field>
        var trackedParent: TrackedParent? = null
        lateinit var changeTracking: ChangeTracking

        val isChangeTrackingInitialized: Boolean
            get() = this::changeTracking.isInitialized

        val isImmutable: Boolean
            get() = changeTracking is ChangeTracking.Immutable

        fun setMutable() {
            if (!isInstrumentable) {
                // The type should remain unchanged in this case, otherwise the hard-coded
                // information about mutator methods will be lost.
                require(changeTracking is ChangeTracking.DirtySet) {
                    "Attempted to set an non-instrumentable (hard-coded) immutable type as mutable: $fqn"
                }
                return
            }
            changeTracking = ChangeTracking.DirtyBitset
        }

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

        val nestedType: Type?
            get() = (type as? FieldType.Nested)?.type

        override fun toString(): String =
            "TrackedGraph.Field(containingClass=${containingClass.fqn}, type=${type.fqn}, name=$name)"

        fun toUserFacingString(): String = "${containingClass.fqn}#$name"
    }

    data class TrackedParent(val type: Type, val proto: Proto)

    sealed interface Proto {
        data object Inlined : Proto

        data class Path(val fieldIds: List<String>) : Proto

        val path: List<String>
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
        types = buildList {
            rawTypes
                .filter { rawType -> nonInstrumentableTypes.none { it.fqn == rawType.classFqn } }
                .mapTo(this) { rawType ->
                    Type(
                            fqn = rawType.classFqn,
                            entryPointProto = rawType.entryPointProto,
                            isPolymorphic = rawType.isPolymorphic,
                            identityHashProto = rawType.identityHashProto,
                            isInstrumentable = true,
                        )
                        .also {
                            if (rawType.isExternal) {
                                // All external types are initialized as mutable with dirty bitset
                                // change tracking. External types in header jars are being stripped
                                // from their private fields, hence trying to infer an external
                                // type's immutability based on its fields would break. Let's
                                // defensively assume that any external type is mutable instead.
                                it.setMutable()
                            }
                        }
                }

            nonInstrumentableTypes.mapTo(this) { nonInstrumentableType ->
                Type(
                        fqn = nonInstrumentableType.fqn,
                        entryPointProto = emptyList(),
                        isPolymorphic = false,
                        identityHashProto = emptyList(),
                        isInstrumentable = false,
                    )
                    .also { it.changeTracking = nonInstrumentableType.changeTracking }
            }
        }
        fqnToType = types.associateBy { it.fqn }

        // Instantiate all fields (no edges yet)
        val containingTypeFqnToFields =
            buildList<Pair<String, Field>> {
                    rawTypes.forEach { rawType ->
                        rawType.fields.forEach { rawField ->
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
                            add(rawType.classFqn to field)
                        }
                    }

                    nonInstrumentableTypes.flatMap { hardCodedType ->
                        hardCodedType.fields.map { hardCodedField ->
                            val field =
                                Field(
                                    name = hardCodedField.name,
                                    type = FieldType.Simple("int"),
                                    collectionType = CollectionType.NONE,
                                    proto = Proto.Path(listOf(hardCodedField.proto)),
                                    isFinal = hardCodedField.isFinal,
                                    isNullable = false,
                                    transform = TransformType.NONE,
                                )
                            add(hardCodedType.fqn to field)
                        }
                    }
                }
                .groupBy(
                    keySelector = { (fqn, _) -> fqn },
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
            val rawType = fqnToRawType[type.fqn] ?: return@forEach
            if (!rawType.hasTrackedParent()) {
                return@forEach
            }
            val parentType = requireNotNull(fqnToType[rawType.parentClassFqn])
            val parentProto =
                when (rawType.parent) {
                    is RawType.Parent.Inlined -> Proto.Inlined
                    is RawType.Parent.Proto -> Proto.Path(rawType.parent.protoPath)
                    else -> error("Unexpected raw tracked parent type")
                }
            type.trackedParent = TrackedParent(parentType, parentProto)
        }

        // Field lookup map
        fingerprintToField = fields.associateBy {
            FieldFingerprint(it.containingClass.fqn, it.name)
        }
    }

    fun getType(classFqn: String): Type? = fqnToType[classFqn]

    fun getField(classFqn: String, fieldName: String): Field? =
        fingerprintToField[FieldFingerprint(classFqn, fieldName)]
}

private data class FieldFingerprint(val classFqn: String, val fieldName: String)
