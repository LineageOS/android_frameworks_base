/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.processor.devicepolicy.protos.PolicyMetadata
import android.processor.devicepolicy.protos.PolicyMetadataList
import com.google.protobuf.TextFormat
import java.io.File
import java.io.Writer
import javax.annotation.processing.AbstractProcessor
import javax.annotation.processing.FilerException
import javax.annotation.processing.RoundEnvironment
import javax.annotation.processing.SupportedOptions
import javax.lang.model.SourceVersion
import javax.lang.model.element.Element
import javax.lang.model.element.TypeElement
import javax.tools.Diagnostic

/**
 * PolicyProcessor processes all {@link PolicyDefinition} instances:
 * <ol>
 * <li> Verify that the policies are well formed. </li>
 * <li> Exports the data for consumption by other tools. </li>
 * </ol>
 *
 * Currently the data exported contains:
 * <ul>
 * <li> The name of the field. </li>
 * <li> The type of the policy. </li>
 * <li> The JavaDoc for the policy. </li>
 * <li> For enums: all options and their documentation. </li>
 * </ul>
 *
 * Data is exported to `policies.textproto`.
 */
@SupportedOptions("soong.plugin_outputs.policies.textproto")
class DevicePolicyAnnotationProcessor : AbstractProcessor() {

    private val outputFileName: String
        get() =
            processingEnv.options["soong.plugin_outputs.policies.textproto"] ?: "policies.textproto"

    override fun getSupportedSourceVersion(): SourceVersion = SourceVersion.latest()

    // Define what the annotation we care about are for compiler optimization
    override fun getSupportedAnnotationTypes() =
        LinkedHashSet<String>().apply {
            // Ensure this processor runs in every shard, otherwise the shards where it
            // doesn't run get the warning
            //      The following options were not recognized by any processor:
            //        [soong.plugin_outputs.policies.textproto]'
            // TODO(b/510185977): Figure out a way so we do not need to run in every shard.
            add("*")
        }

    override fun process(
        annotations: MutableSet<out TypeElement>,
        roundEnvironment: RoundEnvironment,
    ): Boolean {
        reportUnexpectedAnnotations(roundEnvironment)

        val policies =
            listOf(
                    runProcessor(roundEnvironment, EnumProcessor(processingEnv)),
                    runProcessor(roundEnvironment, IntegerProcessor(processingEnv)),
                    runProcessor(roundEnvironment, LongProcessor(processingEnv)),
                    runProcessor(roundEnvironment, StringProcessor(processingEnv)),
                    runProcessor(roundEnvironment, ListOfStringProcessor(processingEnv)),
                    runProcessor(roundEnvironment, PackageProcessor(processingEnv)),
                    runProcessor(roundEnvironment, ListOfPackageProcessor(processingEnv)),
                )
                .flatten()

        validatePolicyNamesAreUnique(roundEnvironment, policies)

        try {
            writePolicies(policies)
        } catch (e: FilerException) {
            processingEnv.messager.printMessage(
                Diagnostic.Kind.WARNING,
                "Policies already written, not overwriting: $e",
            )

            return false
        }

        return false
    }

    private fun reportUnexpectedAnnotations(roundEnvironment: RoundEnvironment) {
        roundEnvironment.getElementsAnnotatedWith(PolicyDefinition::class.java).forEach {
            printError(
                it,
                "@PolicyDefinition can not be applied to any element, use a type-specific annotation such as @EnumPolicyDefinition instead",
            )
        }

        roundEnvironment.getElementsAnnotatedWith(AllowedDpcTypes::class.java).forEach {
            printError(it, "@AllowedDpcTypes can only be used inside @PolicyDefinition")
        }

        roundEnvironment.getElementsAnnotatedWith(AllowedRoles::class.java).forEach {
            printError(it, "@AllowedRoles can only be used inside @PolicyDefinition")
        }
    }

    private fun <T : Annotation> runProcessor(
        roundEnvironment: RoundEnvironment,
        processor: PolicyProcessor<T>,
    ): List<PolicyMetadata> {
        return roundEnvironment.getElementsAnnotatedWith(processor.annotationClass()).mapNotNull {
            processor.process(it)
        }
    }

    fun writePolicies(policies: List<PolicyMetadata>) {
        if (policies.size == 0) {
            // The annotation processor runs twice and only once actually generates anything.
            // Ensure the empty file does not overwrite the correct file.
            return
        }

        val policyMetadata = PolicyMetadataList.newBuilder().addAllPolicyMetadata(policies).build()
        val protoWriter = createResourceWriter(outputFileName)
        try {
            TextFormat.printer().print(policyMetadata, protoWriter)
        } finally {
            protoWriter.close()
        }
    }

    fun createResourceWriter(name: String): Writer {
        val file = File(name)
        file.parentFile?.mkdirs()
        return file.writer()
    }

    private fun printError(element: Element, message: String) {
        processingEnv.messager.printMessage(Diagnostic.Kind.ERROR, message, element)
    }

    private fun validatePolicyNamesAreUnique(
        roundEnvironment: RoundEnvironment,
        policies: List<PolicyMetadata>,
    ) {
        val policyNames = mutableSetOf<String>()
        for (policy in policies) {
            // Cannot have duplicate policy names even across different
            // namespaces.
            //
            // e.g. `android.app.admin.policy.MyGroupA.MY_POLICY` and
            // `android.app.admin.policy.MyGroupB.MY_POLICY` are not allowed.
            if (!policyNames.add(policy.identifier.fieldName)) {
                val duplicates = policies.filter {
                    it.identifier.fieldName == policy.identifier.fieldName
                }
                processingEnv.messager.printMessage(
                    Diagnostic.Kind.ERROR,
                    "Duplicate policy names found: " +
                        "${duplicates.map { fullPolicyName(it) }.joinToString(", ")}",
                )
            }
        }
    }

    private fun fullPolicyName(policy: PolicyMetadata) =
        "${policy.identifier.packageName}.${policy.identifier.className}.${policy.identifier.fieldName}"
}
