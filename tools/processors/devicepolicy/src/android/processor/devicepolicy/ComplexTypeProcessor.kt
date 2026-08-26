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

import android.processor.devicepolicy.protos.FullyQualifiedClassName
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.ComplexTypePolicyMetadata.ResolutionMechanism as ResolutionProto
import javax.annotation.processing.ProcessingEnvironment
import javax.lang.model.element.Element
import javax.lang.model.element.ElementKind
import javax.lang.model.element.TypeElement

/** Process elements with @ComplexTypePolicyDefinition. */
class ComplexTypeProcessor(processingEnv: ProcessingEnvironment) :
    PolicyProcessor<ComplexTypePolicyDefinition>(processingEnv) {

    override fun processMetadata(
        element: Element
    ): Pair<TypeSpecificPolicyMetadata, PolicyDefinition>? {
        val annotation = element.getAnnotation(ComplexTypePolicyDefinition::class.java)

        if (annotation == null) {
            printError(
                element,
                "Processor should only be called on elements with @ComplexTypePolicyDefinition",
            )
            return null
        }

        val valueType = policyType(element)
        val typeElement = processingEnv.typeUtils.asElement(valueType) as? TypeElement

        if (typeElement == null) {
            printError(
                element,
                "Failed to resolve type parameter of policy identifier for ${element.simpleName}. The generic type parameter must be a concrete class or interface, but was $valueType.",
            )
            return null
        }

        val typeProtoName = processComplexTypeClass(typeElement, element) ?: return null
        val resolutionProto = getResolutionMechanism(annotation.resolutionMechanism, element)

        val complexMetadata =
            TypeSpecificPolicyMetadata.ComplexTypePolicyMetadata.newBuilder()
                .setComplexTypeName(typeProtoName)
                .setResolutionMechanism(resolutionProto)
                .build()

        val typeSpecificMetadata =
            TypeSpecificPolicyMetadata.newBuilder().setComplexTypeMetadata(complexMetadata).build()

        return Pair(typeSpecificMetadata, annotation.base)
    }

    override fun annotationClass(): Class<ComplexTypePolicyDefinition> {
        return ComplexTypePolicyDefinition::class.java
    }

    private fun processComplexTypeClass(
        typeElement: TypeElement,
        annotatedElement: Element,
    ): FullyQualifiedClassName? {
        val protoName = classTypeMirrorToName(processingEnv, typeElement.asType())

        if (typeElement.kind != ElementKind.CLASS) {
            printError(
                annotatedElement,
                "The type ${protoName.className} must be a Java class to be used as a complex policy type.",
            )
            return null
        }

        if (typeElement.getAnnotation(ComplexTypePolicyValue::class.java) == null) {
            printError(
                annotatedElement,
                "The type ${protoName.className} must be annotated with @ComplexTypePolicyValue to be used as a policy type.",
            )
            return null
        }

        return protoName
    }

    private fun getResolutionMechanism(
        annotationValue: ComplexTypeResolutionMechanism,
        element: Element,
    ): ResolutionProto {
        if (!verifyResolutionMechanism(annotationValue, element)) {
            return ResolutionProto.getDefaultInstance()
        }

        val builder = ResolutionProto.newBuilder()
        if (annotationValue.custom) {
            builder.setCustom(true)
        }
        return builder.build()
    }

    private fun verifyResolutionMechanism(
        annotationValue: ComplexTypeResolutionMechanism,
        element: Element,
    ): Boolean {
        val isCustom = annotationValue.custom

        if (!isCustom) {
            printError(
                processingEnv,
                element,
                "In @ComplexTypeResolutionMechanism, a resolution mechanism must be set.",
            )
            return false
        }
        return true
    }
}
