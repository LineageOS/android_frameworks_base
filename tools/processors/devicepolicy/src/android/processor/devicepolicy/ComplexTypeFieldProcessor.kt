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

import android.processor.devicepolicy.protos.ComplexType.Field as FieldProto
import android.processor.devicepolicy.protos.ComplexType.StringFieldMetadata as StringFieldProto
import android.processor.devicepolicy.protos.StringValidationMetadata
import javax.annotation.processing.ProcessingEnvironment
import javax.lang.model.element.Element
import javax.lang.model.element.ElementKind

/** Processes annotations on complex-type policy fields. */
fun processField(element: Element, processingEnv: ProcessingEnvironment): FieldProto? {
    if (element.kind != ElementKind.FIELD) {
        printError(
            processingEnv,
            element,
            "Field annotations can only be applied to fields, but was applied to ${element.simpleName}.",
        )
        return null
    }

    val documentation =
        processingEnv.elementUtils.getDocComment(element)?.trimIndent()?.trim() ?: ""
    if (documentation.isEmpty()) {
        printError(processingEnv, element, "Missing JavaDoc for field ${element.simpleName}.")
        return null
    }

    val fieldName = extractFieldName(element, processingEnv) ?: return null

    val stringField = element.getAnnotation(StringField::class.java)
    if (stringField != null) {
        return processStringField(element, fieldName, stringField, documentation, processingEnv)
    }

    printError(
        processingEnv,
        element,
        "Unrecognized field ${element.simpleName}. All fields in a complex policy type must be annotated with a supported field annotation (e.g. @StringField).",
    )
    return null
}

private fun processStringField(
    element: Element,
    fieldName: String,
    annotation: StringField,
    documentation: String,
    processingEnv: ProcessingEnvironment,
): FieldProto? {
    val stringType = processingEnv.elementUtils.getTypeElement("java.lang.String").asType()
    if (!processingEnv.typeUtils.isSameType(element.asType(), stringType)) {
        printError(
            processingEnv,
            element,
            "Field ${element.simpleName} is annotated with @StringField, but its type is ${element.asType()} instead of java.lang.String.",
        )
        return null
    }

    val stringFieldBuilder = StringFieldProto.newBuilder()
    stringFieldBuilder.validation = annotation.validation.toProto()
    val stringFieldMeta = stringFieldBuilder.build()

    val builder = FieldProto.newBuilder()
    builder.fieldName = fieldName
    builder.stringField = stringFieldMeta
    builder.documentation = documentation
    return builder.build()
}

/**
 * Extracts the field name from the element. It enforces that field names follow the 'mFieldName'
 * format (starts with 'm' followed by an uppercase letter), strips the 'm' prefix, and converts
 * camelCase to snake_case.
 */
private fun extractFieldName(element: Element, processingEnv: ProcessingEnvironment): String? {
    val rawName = element.simpleName.toString()
    if (!rawName.startsWith("m") || rawName.length < 2 || !rawName[1].isUpperCase()) {
        printError(
            processingEnv,
            element,
            "Field name '$rawName' must follow the Android member field naming convention starting with 'm' followed by an uppercase letter (e.g. m${rawName.replaceFirstChar { it.uppercase() }}).",
        )
        return null
    }

    val stripped = rawName.substring(1).replaceFirstChar { it.lowercase() }

    val snakeCase = StringBuilder()
    for (char in stripped) {
        if (char.isUpperCase()) {
            snakeCase.append('_').append(char.lowercaseChar())
        } else {
            snakeCase.append(char)
        }
    }
    return snakeCase.toString()
}

fun StringValidation.toProto(): StringValidationMetadata {
    val builder = StringValidationMetadata.newBuilder()
    builder.emptyStringAllowed = this.emptyStringAllowed
    builder.unprintableCharactersAllowed = this.unprintableCharactersAllowed
    builder.pureWhitespaceAllowed = this.pureWhitespaceAllowed
    builder.unstrippedStringAllowed = this.unstrippedStringAllowed

    if (this.maxLength != Int.MAX_VALUE) {
        builder.maxLength = this.maxLength
    }
    return builder.build()
}
