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

import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiField
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.SyntaxTraverser
import com.intellij.psi.util.InheritanceUtil

abstract class AbstractRawTypeFinder {
    protected fun parseClass(clazz: PsiClass, isExternal: Boolean): RawType? {
        val rawFields =
            if (isExternal) emptyList()
            else
                SyntaxTraverser.psiTraverser(clazz)
                    .expand { it == clazz || it is PsiField }
                    .filter(PsiField::class.java)
                    .filter { it.hasTrackedFieldAnnotation() }
                    .toList()

        if (!clazz.hasTrackedTypeAnnotation() && rawFields.isEmpty()) {
            return null
        }

        val fields = rawFields.map { createField(it) }
        return createType(clazz, fields, isExternal)
    }

    private fun createField(psiField: PsiField): RawType.Field {
        val annotation =
            psiField.annotations.first { it.qualifiedName.equals(Consts.FIELD_ANNOTATION_FQN) }

        val isProtoInlined =
            annotation.findAttributeValue("isProtoInlined")?.text?.toBooleanStrict() ?: false
        val protoPath = parseProtoPath(annotation.findAttributeValue("proto"))
        val transform = getTransformType(annotation)
        val (collectionType, elementType) = getCollectionAndElementType(psiField.type)
        val fieldTypeFqn = elementType.canonicalText
        val isNested =
            !(elementType is PsiPrimitiveType ||
                fieldTypeFqn == "java.lang.String" ||
                transform == TransformType.IDENTITY_HASH_CODE)
        val isFinal = psiField.hasModifierProperty(PsiModifier.FINAL)
        val isNonNullable = run {
            val hasNonNullAnnotation =
                psiField.annotations.any { it.qualifiedName.equals("android.annotation.NonNull") }
            hasNonNullAnnotation || isFinal || psiField.type is PsiPrimitiveType
        }

        val field =
            RawType.Field(
                fieldName = psiField.name,
                fieldTypeFqn = fieldTypeFqn,
                isNested = isNested,
                collectionType = collectionType,
                proto = protoPath,
                nullable = !isNonNullable,
                transform = transform,
                isProtoInlined = isProtoInlined,
                isFinal = isFinal,
            )

        checkIsValidField(field, psiField)

        return field
    }

    private fun createType(
        clazz: PsiClass,
        fields: List<RawType.Field>,
        isExternal: Boolean,
    ): RawType {
        if (!clazz.hasTrackedTypeAnnotation()) {
            return createDefaultType(clazz, fields, isExternal)
        }

        val classFqn = requireNotNull(clazz.qualifiedName)
        val parentClassFqn = clazz.getParentClass()?.qualifiedName
        val annotation =
            clazz.annotations.first { it.qualifiedName.equals(Consts.TYPE_ANNOTATION_FQN) }

        val isParentProtoInlined =
            annotation.findAttributeValue("isParentProtoInlined")?.text?.toBooleanStrict() ?: false
        val parsedParentProto = parseProtoPath(annotation.findAttributeValue("parentProto"))

        var isPolymorphic =
            annotation.findDeclaredAttributeValue("isPolymorphic")?.text?.toBooleanStrict()
        val entryPointProto = parseProtoPath(annotation.findAttributeValue("entryPointProto"))
        val identityHashProto = parseProtoPath(annotation.findAttributeValue("identityHashProto"))

        if (clazz.isInterface && identityHashProto.isNotEmpty()) {
            throw IllegalArgumentException(
                "Cannot specify \"identityHashProto\" on an interface: ${clazz.qualifiedName}"
            )
        }

        if (isPolymorphic == false && entryPointProto.isNotEmpty()) {
            throw IllegalArgumentException(
                "Unexpected \"isPolymorphic = false\". Specifying entryPointProto implies \"isPolymorphic = true\""
            )
        }
        isPolymorphic = isPolymorphic == true || entryPointProto.isNotEmpty()

        if (isParentProtoInlined) {
            require(parsedParentProto.isEmpty()) {
                "Cannot specify \"isParentProtoInlined = true\" and a non-empty \"parentProto\" path"
            }
        }

        if (isParentProtoInlined || parsedParentProto.isNotEmpty()) {
            requireNotNull(parentClassFqn) {
                "Cannot specify \"parentProto\" or \"isParentProtoInlined\" on a class without parent"
            }
        }

        val parent =
            if (isParentProtoInlined) {
                RawType.Parent.Inlined
            } else if (parsedParentProto.isNotEmpty()) {
                RawType.Parent.Proto(parsedParentProto)
            } else {
                RawType.Parent.None
            }

        return RawType(
            classFqn = classFqn,
            isExternal = isExternal,
            parentClassFqn = parentClassFqn,
            entryPointProto = entryPointProto,
            isPolymorphic = isPolymorphic,
            identityHashProto = identityHashProto,
            parent = parent,
            fields = fields,
        )
    }

    protected fun createDefaultType(
        clazz: PsiClass,
        fields: List<RawType.Field>,
        isExternal: Boolean,
    ): RawType {
        val classFqn = requireNotNull(clazz.qualifiedName)
        val parentClassFqn = clazz.getParentClass()?.qualifiedName
        return RawType(
            classFqn = classFqn,
            isExternal = isExternal,
            parentClassFqn = parentClassFqn,
            entryPointProto = emptyList(),
            isPolymorphic = false,
            parent = RawType.Parent.None,
            fields = fields,
        )
    }

    private fun parseProtoPath(protoAttribute: PsiElement?): List<String> {
        fun parsePathElement(e: PsiElement): String {
            if (e is PsiCompiledElement) {
                // If the element is compiled (i.e. we are parsing an external field/type) the proto
                // field ID is only available as a raw literal. Let's parse it as a string and use
                // that as the path element.
                val value = ((e as PsiLiteralExpression).value as Number).toLong()
                return "${value}L"
            }
            require(e is PsiReferenceExpression)
            val resolvedField = requireNotNull(e.resolve() as? PsiField)
            val className = requireNotNull(resolvedField.containingClass?.qualifiedName)
            return "$className.${resolvedField.name}"
        }

        if (protoAttribute == null) return emptyList()
        if (protoAttribute is com.intellij.psi.PsiArrayInitializerMemberValue) {
            return protoAttribute.initializers.map { parsePathElement(it) }
        }
        return listOf(parsePathElement(protoAttribute))
    }

    private fun PsiClass.getParentClass(): PsiClass? {
        return this.takeIf { !it.isInterface }
            ?.extendsList
            ?.referencedTypes
            ?.firstOrNull()
            ?.let { parentType -> requireNotNull(parentType.resolve()) }
    }

    private fun PsiClass.hasTrackedTypeAnnotation(): Boolean {
        return this.annotations.any { it.qualifiedName == Consts.TYPE_ANNOTATION_FQN }
    }

    private fun PsiField.hasTrackedFieldAnnotation(): Boolean {
        return this.annotations.any { it.qualifiedName == Consts.FIELD_ANNOTATION_FQN }
    }

    private fun getCollectionAndElementType(psiType: PsiType): Pair<CollectionType, PsiType> {
        fun getCollectionElementType(collectionType: PsiClassType): PsiType {
            require(collectionType.parameters.size == 1)
            return collectionType.parameters[0]
        }

        fun isCollection(classType: PsiClassType): Boolean {
            val clazz = requireNotNull(classType.resolve())
            val superClasses =
                InheritanceUtil.getSuperClasses(clazz).map { requireNotNull(it.qualifiedName) }

            val isJavaUtilCollection =
                "java.util.Collection" in superClasses || "java.util.Map" in superClasses

            val isAndroidUtilCollection =
                requireNotNull(clazz.qualifiedName) in ANDROID_UTIL_COLLECTIONS ||
                    superClasses.any { it in ANDROID_UTIL_COLLECTIONS }

            return isJavaUtilCollection || isAndroidUtilCollection
        }

        if (psiType is PsiArrayType) {
            return Pair(CollectionType.ARRAY, psiType.componentType)
        }

        if (psiType is PsiClassType) {
            val clazz =
                requireNotNull(psiType.resolve()) {
                    "Failed to resolve type: ${psiType.presentableText}. " +
                        "Maybe missing a dependency (input files or classpath)?"
                }
            require(clazz !is PsiTypeParameter) {
                "Generic types are not supported: ${psiType.presentableText}"
            }
            val typeFqn = requireNotNull(clazz.qualifiedName)
            if (typeFqn == "java.util.List" || typeFqn == "java.util.ArrayList") {
                return Pair(CollectionType.LIST, getCollectionElementType(psiType))
            }
            if (typeFqn == "android.util.SparseArray") {
                return Pair(CollectionType.SPARSE_ARRAY, getCollectionElementType(psiType))
            }
            require(!isCollection(psiType)) { "Unsupported collection type: $typeFqn" }
        }

        return Pair(CollectionType.NONE, psiType)
    }

    private fun getTransformType(annotation: PsiAnnotation): TransformType {
        val attribute =
            annotation.findDeclaredAttributeValue("transform") ?: return TransformType.NONE
        val resolved = (attribute as? PsiReference)?.resolve()
        require(
            resolved != null &&
                resolved is PsiEnumConstant &&
                resolved.containingClass?.qualifiedName == Consts.FIELD_TRANSFORM_FQN
        ) {
            "Transform attribute should be a constant provided by ${Consts.FIELD_TRANSFORM_FQN}. Found: ${attribute.text}"
        }

        return when (resolved.name) {
            "NONE" -> TransformType.NONE
            "IDENTITY_HASH" -> TransformType.IDENTITY_HASH_CODE
            else -> error("Unsupported transform type ${resolved.name}")
        }
    }

    private fun checkIsValidField(trackedField: RawType.Field, field: PsiField) {
        require(!(trackedField.isProtoInlined && trackedField.proto.isNotEmpty())) {
            "Cannot specify both \"isProtoInlined\" and a proto path: ${field.text}"
        }
        require(!(trackedField.isProtoInlined && !trackedField.isNested)) {
            "\"isProtoInlined = true\" is not compatible with primitive (non-nested) types: " +
                "${field.text}"
        }
    }

    companion object {
        private val ANDROID_UTIL_COLLECTIONS =
            setOf(
                "android.util.ArrayMap",
                "android.util.ArraySet",
                "android.util.IntArray",
                "android.util.LongArray",
                "android.util.LongArrayQueue",
                "android.util.LongSparseArray",
                "android.util.LongSparseLongArray",
                "android.util.LruCache",
                "android.util.MemoryIntArray",
                "android.util.SparseArray",
                "android.util.SparseArrayMap",
                "android.util.SparseBooleanArray",
                "android.util.SparseDoubleArray",
                "android.util.SparseIntArray",
                "android.util.SparseLongArray",
                "android.util.SparseSetArray",
            )
    }
}
