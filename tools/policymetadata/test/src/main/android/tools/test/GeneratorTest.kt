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

package android.processor.devicepolicy.test

import android.processor.devicepolicy.protos.PolicyMetadata
import android.processor.devicepolicy.protos.PolicyMetadataList
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.EnumPolicyMetadata
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.ListPolicyMetadata
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.StringPolicyMetadata
import android.tools.policymetadata.Generator
import com.google.common.truth.Truth.assertThat
import com.squareup.javapoet.JavaFile
import java.io.CharArrayWriter
import org.junit.Test

// Contains tests that apply to the policy metadata generator for all policy types.
// Type specific tests should go in the `<Type>GeneratorTest.kt` files.
class GeneratorTest {

    private fun stringTestPolicy(name: String): PolicyMetadata.Builder =
        PolicyMetadata.newBuilder()
            .setIdentifier(simpleNameToFieldName(name))
            .setTypeSpecificMetadata(
                TypeSpecificPolicyMetadata.newBuilder()
                    .setStringMetadata(TypeSpecificPolicyMetadata.StringPolicyMetadata.newBuilder())
            )

    @Test
    fun test_stringPolicy_unstrippedStringAllowed_outputMatches() {
        val javaFile =
            Generator.generate(
                stringTestPolicy("test.package.PolicyContainer.MY_TEST_STRING_POLICY")
                    .setTypeSpecificMetadata(
                        TypeSpecificPolicyMetadata.newBuilder()
                            .setStringMetadata(
                                TypeSpecificPolicyMetadata.StringPolicyMetadata.newBuilder()
                                    .setUnstrippedStringAllowed(true)
                            )
                    )
                    .addAllAllowedScopes(listOf(PolicyMetadata.PolicyScope.POLICY_SCOPE_DEVICE))
                    .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE)
            )

        javaFile.assertContainsPolicy(
            staticImports = listOf("test.package.PolicyContainer.MY_TEST_STRING_POLICY"),
            code =
                """
                  new StringPolicyMetadata(
                      /* id= */ MY_TEST_STRING_POLICY,
                      /* allowedScopes= */ Set.of(
                          2
                      ),
                      /* affectedResource= */ 1,
                      /* requiredPermission= */ null,
                      /* requiredCrossUserPermission= */ null,
                      /* allowedDpcTypes= */ Set.of(),
                      /* featureFlag= */ null,
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ null,
                      /* emptyStringAllowed= */ false,
                      /* unprintableCharactersAllowed= */ false,
                      /* pureWhitespaceAllowed= */ false,
                      /* unstrippedStringAllowed= */ true,
                      /* maxLength= */ Integer.MAX_VALUE
                  )
                """,
        )
    }

    @Test
    fun test_twoPolicies_outputMatches() {
        val policyList =
            PolicyMetadataList.newBuilder()
                .addPolicyMetadata(
                    stringTestPolicy("test.package.PolicyContainer.MY_TEST_POLICY")
                        .addAllAllowedScopes(
                            listOf(
                                PolicyMetadata.PolicyScope.POLICY_SCOPE_USER,
                                PolicyMetadata.PolicyScope.POLICY_SCOPE_PARENT_USER,
                            )
                        )
                        .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE)
                )
                .addPolicyMetadata(
                    stringTestPolicy("test.package.PolicyContainer.MY_SECOND_TEST_POLICY")
                        .addAllAllowedScopes(
                            listOf(
                                PolicyMetadata.PolicyScope.POLICY_SCOPE_DEVICE,
                                PolicyMetadata.PolicyScope.POLICY_SCOPE_PARENT_USER,
                            )
                        )
                        .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_PER_USER)
                )
                .build()

        val javaFile = Generator.generate("Test", policyList)

        javaFile.assertContainsPolicy(
            staticImports =
                listOf(
                    "test.package.PolicyContainer.MY_TEST_POLICY",
                    "test.package.PolicyContainer.MY_SECOND_TEST_POLICY",
                ),
            code =
                """
                  new StringPolicyMetadata(
                      /* id= */ MY_TEST_POLICY,
                      /* allowedScopes= */ Set.of(
                          1,
                          3
                      ),
                      /* affectedResource= */ 1,
                      /* requiredPermission= */ null,
                      /* requiredCrossUserPermission= */ null,
                      /* allowedDpcTypes= */ Set.of(),
                      /* featureFlag= */ null,
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ null,
                      /* emptyStringAllowed= */ false,
                      /* unprintableCharactersAllowed= */ false,
                      /* pureWhitespaceAllowed= */ false,
                      /* unstrippedStringAllowed= */ false,
                      /* maxLength= */ Integer.MAX_VALUE
                  ),
                  new StringPolicyMetadata(
                      /* id= */ MY_SECOND_TEST_POLICY,
                      /* allowedScopes= */ Set.of(
                          2,
                          3
                      ),
                      /* affectedResource= */ 2,
                      /* requiredPermission= */ null,
                      /* requiredCrossUserPermission= */ null,
                      /* allowedDpcTypes= */ Set.of(),
                      /* featureFlag= */ null,
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ null,
                      /* emptyStringAllowed= */ false,
                      /* unprintableCharactersAllowed= */ false,
                      /* pureWhitespaceAllowed= */ false,
                      /* unstrippedStringAllowed= */ false,
                      /* maxLength= */ Integer.MAX_VALUE
                  )
                """,
        )
    }

    private fun listOfEnumTestPolicy(name: String, enumValues: Set<Int>): PolicyMetadata.Builder =
        PolicyMetadata.newBuilder()
            .setIdentifier(simpleNameToFieldName(name))
            .setTypeSpecificMetadata(
                TypeSpecificPolicyMetadata.newBuilder()
                    .setListMetadata(
                        TypeSpecificPolicyMetadata.ListPolicyMetadata.newBuilder()
                            .setEnumMetadata(
                                EnumPolicyMetadata.newBuilder()
                                    .addAllValues(
                                        enumValues.map {
                                            EnumPolicyMetadata.EnumValue.newBuilder()
                                                .setIntValue(it)
                                                .build()
                                        }
                                    )
                                    .setResolutionMechanism(
                                        EnumPolicyMetadata.ResolutionMechanism.newBuilder()
                                            .setCustom(true)
                                            .build()
                                    )
                            )
                            .setResolutionMechanism(
                                ListPolicyMetadata.ResolutionMechanism.newBuilder()
                                    .setCustom(true)
                                    .build()
                            )
                    )
            )

    @Test
    fun test_listOfEnumPolicy_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfEnumTestPolicy(
                        "test.package.PolicyContainer.MY_TEST_ENUM_LIST_POLICY",
                        enumValues = setOf(1, 9, 17),
                    )
                    .addAllAllowedScopes(listOf(PolicyMetadata.PolicyScope.POLICY_SCOPE_DEVICE))
                    .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE)
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "java.lang.Integer",
                ),
            staticImports = listOf("test.package.PolicyContainer.MY_TEST_ENUM_LIST_POLICY"),
            code =
                """
                  new ListPolicyMetadata<Integer>(
                      /* id= */ MY_TEST_ENUM_LIST_POLICY,
                      /* elementMetadata= */ new EnumPolicyMetadata(
                          /* id= */ new SimplePolicyIdentifier<Integer>(MY_TEST_ENUM_LIST_POLICY.getId() + "#elements"),
                          /* allowedScopes= */ Set.of(
                              2
                          ),
                          /* affectedResource= */ 1,
                          /* requiredPermission= */ null,
                          /* requiredCrossUserPermission= */ null,
                          /* allowedDpcTypes= */ Set.of(),
                          /* featureFlag= */ null,
                          /* applyOnFullUsersOnly= */ false,
                          /* resolutionMechanism= */ null,
                          /* allowedValues= */ Set.of(
                            1,
                            9,
                            17
                          ),
                          /* defaultValue= */ 0
                      ),
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ null,
                      /* emptyListAllowed= */ false,
                      /* maxListLength= */ 10000,
                      /* featureFlag= */ null
                  )
                """,
        )
    }

    @Test
    fun test_permissions_outputMatches() {
        val javaFile =
            Generator.generate(
                stringTestPolicy("test.package.PolicyContainer.MY_TEST_POLICY")
                    .addAllAllowedScopes(
                        listOf(
                            PolicyMetadata.PolicyScope.POLICY_SCOPE_USER,
                            PolicyMetadata.PolicyScope.POLICY_SCOPE_PARENT_USER,
                        )
                    )
                    .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE)
                    .setRequiredPermission("test_permission")
                    .setRequiredCrossUserPermission("test_cross_permission")
            )

        javaFile.assertContainsPolicy(
            staticImports = listOf("test.package.PolicyContainer.MY_TEST_POLICY"),
            code =
                """
                  new StringPolicyMetadata(
                      /* id= */ MY_TEST_POLICY,
                      /* allowedScopes= */ Set.of(
                          1,
                          3
                      ),
                      /* affectedResource= */ 1,
                      /* requiredPermission= */ "test_permission",
                      /* requiredCrossUserPermission= */ "test_cross_permission",
                      /* allowedDpcTypes= */ Set.of(),
                      /* featureFlag= */ null,
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ null,
                      /* emptyStringAllowed= */ false,
                      /* unprintableCharactersAllowed= */ false,
                      /* pureWhitespaceAllowed= */ false,
                      /* unstrippedStringAllowed= */ false,
                      /* maxLength= */ Integer.MAX_VALUE
                  )
                """,
        )
    }

    @Test
    fun test_allowedDpcTypes_outputMatches() {
        val javaFile =
            Generator.generate(
                stringTestPolicy("test.package.MY_TEST_POLICY")
                    .addAllAllowedScopes(listOf(PolicyMetadata.PolicyScope.POLICY_SCOPE_USER))
                    .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE)
                    .addAllAllowedDpcTypes(
                        listOf(
                            PolicyMetadata.DpcType.DPC_TYPE_DEVICE_OWNER,
                            PolicyMetadata.DpcType
                                .DPC_TYPE_MANAGED_PROFILE_OWNER_OF_PERSONAL_OWNED_DEVICE,
                        )
                    )
            )

        javaFile.assertContainsPolicy(
            staticImports = listOf("test.package.MY_TEST_POLICY"),
            code =
                """
                  new StringPolicyMetadata(
                      /* id= */ MY_TEST_POLICY,
                      /* allowedScopes= */ Set.of(
                          1
                      ),
                      /* affectedResource= */ 1,
                      /* requiredPermission= */ null,
                      /* requiredCrossUserPermission= */ null,
                      /* allowedDpcTypes= */ Set.of(
                          1, // DEVICE_OWNER
                          5  // MANAGED_PROFILE_OWNER_OF_PERSONAL_OWNED_DEVICE
                      ),
                      /* featureFlag= */ null,
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ null,
                      /* emptyStringAllowed= */ false,
                      /* unprintableCharactersAllowed= */ false,
                      /* pureWhitespaceAllowed= */ false,
                      /* unstrippedStringAllowed= */ false,
                      /* maxLength= */ Integer.MAX_VALUE
                  )
                """,
        )
    }

    @Test
    fun test_allAllowedDpcTypes_outputMatches() {
        val javaFile =
            Generator.generate(
                stringTestPolicy("test.package.MY_TEST_POLICY")
                    .addAllAllowedScopes(listOf(PolicyMetadata.PolicyScope.POLICY_SCOPE_USER))
                    .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE)
                    .addAllAllowedDpcTypes(
                        listOf(
                            PolicyMetadata.DpcType.DPC_TYPE_DEVICE_OWNER,
                            PolicyMetadata.DpcType.DPC_TYPE_FINANCED_DEVICE_OWNER,
                            PolicyMetadata.DpcType
                                .DPC_TYPE_MANAGED_PROFILE_OWNER_OF_ORGANIZATION_OWNED_DEVICE,
                            PolicyMetadata.DpcType.DPC_TYPE_PROFILE_OWNER_ON_USER0,
                            PolicyMetadata.DpcType
                                .DPC_TYPE_MANAGED_PROFILE_OWNER_OF_PERSONAL_OWNED_DEVICE,
                            PolicyMetadata.DpcType.DPC_TYPE_UNAFFILIATED_FULL_USER_PROFILE_OWNER,
                            PolicyMetadata.DpcType.DPC_TYPE_AFFILIATED_FULL_USER_PROFILE_OWNER,
                        )
                    )
            )

        javaFile.assertContainsPolicy(
            staticImports = listOf("test.package.MY_TEST_POLICY"),
            code =
                """
                  new StringPolicyMetadata(
                      /* id= */ MY_TEST_POLICY,
                      /* allowedScopes= */ Set.of(
                          1
                      ),
                      /* affectedResource= */ 1,
                      /* requiredPermission= */ null,
                      /* requiredCrossUserPermission= */ null,
                      /* allowedDpcTypes= */ Set.of(
                          1, // DEVICE_OWNER
                          2, // FINANCED_DEVICE_OWNER
                          3, // MANAGED_PROFILE_OWNER_OF_ORGANIZATION_OWNED_DEVICE
                          4, // PROFILE_OWNER_ON_USER0
                          5, // MANAGED_PROFILE_OWNER_OF_PERSONAL_OWNED_DEVICE
                          6, // UNAFFILIATED_FULL_USER_PROFILE_OWNER
                          7  // AFFILIATED_FULL_USER_PROFILE_OWNER
                      ),
                      /* featureFlag= */ null,
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ null,
                      /* emptyStringAllowed= */ false,
                      /* unprintableCharactersAllowed= */ false,
                      /* pureWhitespaceAllowed= */ false,
                      /* unstrippedStringAllowed= */ false,
                      /* maxLength= */ Integer.MAX_VALUE
                  )
                """,
        )
    }

    private fun Generator.generate(policy: PolicyMetadata.Builder): JavaFile =
        this.generate("Test", PolicyMetadataList.newBuilder().addPolicyMetadata(policy).build())

    private fun JavaFile.assertContainsPolicy(
        code: String,
        includes: List<String> = listOf(),
        staticImports: List<String> = listOf(),
    ) {
        assertThat(javaFileToString(this))
            .isEqualTo(fillInFile(code = code, staticImports = staticImports, includes = includes))
    }

    private fun fillInFile(
        code: String,
        includes: List<String> = listOf(),
        staticImports: List<String> = listOf(),
    ): String {
        var allIncludes =
            includes + listOf("android.annotation.Hide", "java.util.List", "java.util.Set")

        return trimLines(
            """
              package android.app.admin.metadata;

              ${
                  staticImports.sorted().joinToString(
                      separator = ";\nimport static ",
                      prefix = "import static ",
                      postfix = ";",
                  )
              }
              ${
                  allIncludes.sorted().joinToString(
                      separator = ";\nimport ",
                      prefix = "import ",
                      postfix = ";",
                  )
              }

              /**
               * Generated class to initialize policy metadata.
               */
              @Hide
              public class TestPolicies {
                  static {
                      GeneratedPolicyMetadata.addPolicySupplier(() -> List.of(
                          $code
                      ));
                  }
              }
            """
        )
    }

    private fun javaFileToString(file: JavaFile): String {
        val writer = CharArrayWriter()
        file.writeTo(writer)
        return trimLines(writer.toString())
    }

    private fun trimLines(string: String) =
        string.lines().map { it.trim() }.filter { !it.isEmpty() }.joinToString("\n")
}
