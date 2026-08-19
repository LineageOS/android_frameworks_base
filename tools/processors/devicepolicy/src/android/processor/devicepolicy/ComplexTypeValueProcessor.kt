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

package android.processor.devicepolicy

import android.processor.devicepolicy.protos.ComplexType
import android.processor.devicepolicy.protos.ComplexType.Field as FieldProto
import android.processor.devicepolicy.protos.PolicyMetadata
import javax.annotation.processing.ProcessingEnvironment
import javax.annotation.processing.RoundEnvironment
import javax.lang.model.element.ElementKind
import javax.lang.model.element.TypeElement

fun processComplexTypes(
    roundEnv: RoundEnvironment,
    processingEnv: ProcessingEnvironment,
    policies: List<PolicyMetadata>,
): List<ComplexType> {
    val complexTypeElements = roundEnv.getElementsAnnotatedWith(ComplexTypePolicyValue::class.java)

    val complexTypes = complexTypeElements.mapNotNull { element ->
        val typeElement = element as? TypeElement
        if (typeElement == null || typeElement.kind != ElementKind.CLASS) {
            printError(
                processingEnv,
                element,
                "The type ${element.simpleName} must be a Java class to be used as a complex policy type.",
            )
            return@mapNotNull null
        }

        val protoName = classTypeMirrorToName(processingEnv, typeElement.asType())

        val fieldsMetadata =
            validateContentsAndExtractFields(typeElement, processingEnv, protoName.className)
                ?: return@mapNotNull null

        val documentation =
            processingEnv.elementUtils.getDocComment(element)?.trimIndent()?.trim() ?: ""
        if (documentation.isEmpty()) {
            printError(
                processingEnv,
                element,
                "Missing JavaDoc for complex policy type ${element.simpleName}.",
            )
            return@mapNotNull null
        }

        val builder = ComplexType.newBuilder()
        builder.name = protoName
        builder.addAllFields(fieldsMetadata)
        builder.documentation = documentation
        builder.build()
    }

    validateNoUnusedComplexTypes(complexTypes, policies, roundEnv, processingEnv)

    return complexTypes
}

private fun validateNoUnusedComplexTypes(
    complexTypes: List<ComplexType>,
    policies: List<PolicyMetadata>,
    roundEnv: RoundEnvironment,
    processingEnv: ProcessingEnvironment,
) {
    // TODO(b/500963120): Consider complex-type fields as used complex type when add support for
    // complex type fields.
    val usedComplexTypes =
        policies
            .filter { it.typeSpecificMetadata.hasComplexTypeMetadata() }
            .map { it.typeSpecificMetadata.complexTypeMetadata.complexTypeName }
            .toSet()

    val unusedComplexTypes = complexTypes.filter { it.name !in usedComplexTypes }
    if (unusedComplexTypes.isNotEmpty()) {
        val message =
            "Unused @ComplexTypePolicyValue classes found: " +
                unusedComplexTypes.joinToString { "${it.name.packageName}.${it.name.className}" }
        val unusedSimpleName = unusedComplexTypes.first().name.className.substringAfterLast('.')
        val element =
            roundEnv.getElementsAnnotatedWith(ComplexTypePolicyValue::class.java).firstOrNull {
                it.simpleName.toString() == unusedSimpleName
            }
        printError(processingEnv, element, message)
    }
}

private fun validateContentsAndExtractFields(
    typeElement: TypeElement,
    processingEnv: ProcessingEnvironment,
    protoClassName: String,
): List<FieldProto>? {
    val fieldsMetadata = mutableListOf<FieldProto>()

    val allElementsValid =
        typeElement.enclosedElements
            .map { element ->
                when (element.kind) {
                    ElementKind.FIELD -> {
                        processField(element, processingEnv)?.also(fieldsMetadata::add) != null
                    }
                    ElementKind.CONSTRUCTOR,
                    ElementKind.METHOD,
                    ElementKind.CLASS,
                    ElementKind.INTERFACE,
                    ElementKind.ENUM -> true
                    else -> {
                        printError(
                            processingEnv,
                            element,
                            "Unexpected element ${element.simpleName} of kind ${element.kind} in complex policy type $protoClassName.",
                        )
                        false
                    }
                }
            }
            .all { it }

    if (!allElementsValid) {
        printError(
            processingEnv,
            typeElement,
            "Invalid contents found in complex policy type $protoClassName.",
        )
        return null
    }

    if (fieldsMetadata.isEmpty()) {
        printError(
            processingEnv,
            typeElement,
            "Could not extract any fields from the complex type $protoClassName.",
        )
        return null
    }

    return fieldsMetadata
}
