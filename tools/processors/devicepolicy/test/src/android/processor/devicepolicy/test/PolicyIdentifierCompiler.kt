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

package android.processor.devicepolicy.test

import android.processor.devicepolicy.DevicePolicyAnnotationProcessor
import android.processor.devicepolicy.protos.PolicyMetadataList
import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.Message
import com.google.protobuf.TextFormat
import com.google.testing.compile.Compilation
import com.google.testing.compile.CompilationSubject.assertThat
import com.google.testing.compile.Compiler
import com.google.testing.compile.JavaFileObjects
import java.nio.file.Path
import javax.tools.JavaFileObject
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.readText
import kotlin.reflect.KClass

// Helper class to test compilation of a PolicyIdentifier file.
class PolicyIdentifierCompiler() {

    private val compilerWithoutProcessor: Compiler = Compiler.javac()

    // Compiles the given policies snippet, and returns the generated protobuf file
    fun compileExpectSuccess(policies: String): PolicyMetadataList =
        compileExpectSuccess(buildPolicyIdentifier(policies))

    // Compiles the given java files, and returns the generated protobuf file
    fun compileExpectSuccess(vararg files: JavaFileObject): PolicyMetadataList {
        return compileExpectSuccessGetCompilation(*files).second
    }

    // Compiles the given java files, and returns both the compilation and the generated protobuf
    // file
    fun compileExpectSuccessGetCompilation(
        vararg files: JavaFileObject
    ): Pair<Compilation, PolicyMetadataList> {
        val allFiles = files.toList() + HIDE_ANNOTATION_FILE
        assertThat(compilerWithoutProcessor.compile(allFiles)).succeeded()

        val (compilation, textProto) = compileWithProcessor(allFiles)
        assertThat(compilation).succeeded()

        checkNotNull(textProto) { "Generated policies.textproto file is missing" }
        return Pair(compilation, textProto.parseProto(PolicyMetadataList::class))
    }

    // Compiles the given policies snippet, and checks that the given error is reported.
    fun compileExpectError(policies: String, expectedError: String) =
        compileExpectErrors(policies, expectedErrors = listOf(expectedError))

    // Compiles the given java files, and checks that the given error is reported.
    fun compileExpectError(vararg files: JavaFileObject, expectedError: String) =
        compileExpectErrors(*files, expectedErrors = listOf(expectedError))

    // Compiles the given policy snippet, and checks that the given errors are reported.
    fun compileExpectErrors(policies: String, expectedErrors: List<String>) =
        compileExpectErrors(buildPolicyIdentifier(policies), expectedErrors = expectedErrors)

    // Compiles the given java files, and checks that the given errors are reported.
    fun compileExpectErrors(
        vararg files: JavaFileObject,
        expectedErrors: List<String>,
    ): Compilation {
        val allFiles = files.toList() + HIDE_ANNOTATION_FILE
        assertThat(compilerWithoutProcessor.compile(allFiles)).succeeded()

        val (compilation, _) = compileWithProcessor(allFiles)
        assertThat(compilation).failed()
        expectedErrors.forEach { assertThat(compilation).hadErrorContaining(it) }
        return compilation
    }

    fun buildPolicyIdentifier(
        policies: String,
        packageName: String = "android.app.admin",
        className: String = "PolicyIdentifier",
    ): JavaFileObject =
        JavaFileObjects.forSourceLines(
            "$packageName.$className",
            """
                package $packageName;

                import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
                import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

                import android.app.admin.PolicyIdentifier;
                import android.app.admin.PolicyIdentifier.SimplePolicyIdentifier;
                import android.annotation.IntDef;
                import android.annotation.FlaggedApi;
                import android.processor.devicepolicy.AllowedDpcTypes;
                import android.processor.devicepolicy.AllowedRoles;
                import android.processor.devicepolicy.EnumPolicyDefinition;
                import android.processor.devicepolicy.EnumResolutionMechanism;
                import android.processor.devicepolicy.IntegerPolicyDefinition;
                import android.processor.devicepolicy.IntegerResolutionMechanism;
                import android.processor.devicepolicy.IntegerValidation;
                import android.processor.devicepolicy.ListOfPackagePolicyDefinition;
                import android.processor.devicepolicy.ListOfStringPolicyDefinition;
                import android.processor.devicepolicy.ListResolutionMechanism;
                import android.processor.devicepolicy.LongPolicyDefinition;
                import android.processor.devicepolicy.LongResolutionMechanism;
                import android.processor.devicepolicy.LongValidation;
                import android.processor.devicepolicy.PackagePolicyDefinition;
                import android.processor.devicepolicy.PackageResolutionMechanism;
                import android.processor.devicepolicy.ComplexTypePolicyDefinition;
                import android.processor.devicepolicy.ComplexTypeResolutionMechanism;
                import android.processor.devicepolicy.ComplexTypePolicyValue;
                import android.processor.devicepolicy.StringField;
                import android.processor.devicepolicy.StringValidation;
                import android.processor.devicepolicy.PolicyDefinition;
                import android.processor.devicepolicy.StringPolicyDefinition;
                import android.processor.devicepolicy.StringResolutionMechanism;
                import android.processor.devicepolicy.StringValidation;

                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.util.List;

                public class $className<T> {
                    // Allow using the constants without having to build DevicePolicyManager
                    // in our tests.
                    public static final int POLICY_SCOPE_USER = 1;
                    public static final int POLICY_SCOPE_DEVICE = 2;
                    public static final int POLICY_SCOPE_PARENT_USER = 3;
                    public static final int RESOURCE_DEVICE_WIDE = 1;
                    public static final int RESOURCE_PER_USER = 2;

                    private final String mId;
                    public $className(String id) { this.mId = id; }
                    public String getId() { return mId; }

                    public static final class SimplePolicyIdentifier<U> extends PolicyIdentifier<U> {
                        public SimplePolicyIdentifier(String id) { super(id); }
                    }

                    ${policies.trimIndent()}
                }
            """
                .trimIndent(),
        )

    // Compiles the given files using a compiler with the annotation processor, and returns both
    // the compilation result and the content of the generated textproto file (or null).
    private fun compileWithProcessor(inputFiles: List<JavaFileObject>): Pair<Compilation, String?> {
        val textProtoFile = createTempFile("policies", ".textproto")
        textProtoFile.toFile().deleteOnExit()
        try {
            val compiler =
                Compiler.javac()
                    .withProcessors(DevicePolicyAnnotationProcessor())
                    .withOptions(
                        "-Asoong.plugin_outputs.policies.textproto=${textProtoFile.toAbsolutePath()}"
                    )
            val compilation = compiler.compile(inputFiles)
            return Pair(compilation, textProtoFile.readTextIfExists())
        } finally {
            textProtoFile.deleteIfExists()
        }
    }

    companion object {

        val HIDE_ANNOTATION_FILE: JavaFileObject =
            JavaFileObjects.forSourceLines(
                "android.annotation.Hide",
                "package android.annotation;",
                "public @interface Hide {}",
            )

        // Can be used by tests that do not care about the allowedDpcTypes field.
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            """
            allowedDpcTypes = @AllowedDpcTypes(
                    deviceOwner = DISALLOWED,
                    financedDeviceOwner = DISALLOWED,
                    managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                    managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                    profileOwnerOnUser0 = DISALLOWED,
                    fullUserProfileOwner = DISALLOWED),
            allowedRoles = @AllowedRoles(
                    deviceController = DISALLOWED)
        """

        private fun <T : Message> CharSequence.parseProto(kClass: KClass<T>) =
            TextFormat.parse(this, kClass.java)

        private fun Path.readTextIfExists(): String? {
            val file = this.toFile()
            if (!file.exists()) {
                return null
            }
            return this.readText()
        }
    }
}
