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

import android.processor.devicepolicy.protos.PolicyMetadata
import android.tools.policymetadata.Generator
import org.junit.Test

class ListOfStringGeneratorTest {
    private fun listOfStringTestPolicy(name: String): PolicyMetadata.Builder =
        PolicyMetadata.newBuilder().apply {
            identifier = simpleNameToFieldName(name)
            typeSpecificMetadataBuilder.listMetadataBuilder.apply {
                resolutionMechanismBuilder.custom = true
                stringMetadataBuilder.apply {}
            }
        }

    @Test
    fun test_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfStringTestPolicy("test.package.PolicyContainer.MY_TEST_STRING_LIST_POLICY")
                    .apply {
                        addAllowedScopes(PolicyMetadata.PolicyScope.POLICY_SCOPE_DEVICE)
                        affectedResource = PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE
                    }
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "java.lang.String",
                ),
            staticImports = listOf("test.package.PolicyContainer.MY_TEST_STRING_LIST_POLICY"),
            code =
                """
                  new ListPolicyMetadata<String>(
                      /* id= */ MY_TEST_STRING_LIST_POLICY,
                      /* elementMetadata= */ new StringPolicyMetadata(
                          /* id= */ new SimplePolicyIdentifier<String>(MY_TEST_STRING_LIST_POLICY.getId() + "#elements"),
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
                          /* unstrippedStringAllowed= */ false,
                          /* maxLength= */ Integer.MAX_VALUE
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
    fun test_pureWhitespaceAllowed_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfStringTestPolicy("test.package.MY_TEST_STRING_LIST_POLICY").apply {
                    typeSpecificMetadataBuilder.listMetadataBuilder.stringMetadataBuilder
                        .pureWhitespaceAllowed = true
                }
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "java.lang.String",
                ),
            staticImports = listOf("test.package.MY_TEST_STRING_LIST_POLICY"),
            code =
                """
                  new ListPolicyMetadata<String>(
                      /* id= */ MY_TEST_STRING_LIST_POLICY,
                      /* elementMetadata= */ new StringPolicyMetadata(
                          /* id= */ new SimplePolicyIdentifier<String>(MY_TEST_STRING_LIST_POLICY.getId() + "#elements"),
                          /* allowedScopes= */ Set.of(),
                          /* affectedResource= */ 0,
                          /* requiredPermission= */ null,
                          /* requiredCrossUserPermission= */ null,
                          /* allowedDpcTypes= */ Set.of(),
                          /* featureFlag= */ null,
                          /* applyOnFullUsersOnly= */ false,
                          /* resolutionMechanism= */ null,
                          /* emptyStringAllowed= */ false,
                          /* unprintableCharactersAllowed= */ false,
                          /* pureWhitespaceAllowed= */ true,
                          /* unstrippedStringAllowed= */ false,
                          /* maxLength= */ Integer.MAX_VALUE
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
    fun test_maxLength_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfStringTestPolicy(
                        "test.package.PolicyContainer.STRING_LIST_POLICY_WITH_MAX_LENGTH"
                    )
                    .apply {
                        addAllowedScopes(PolicyMetadata.PolicyScope.POLICY_SCOPE_USER)
                        affectedResource = PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE
                        typeSpecificMetadataBuilder.listMetadataBuilder.apply {
                            stringMetadataBuilder.maxLength = 10
                            resolutionMechanismBuilder.union = true
                        }
                    }
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "java.lang.String",
                ),
            staticImports =
                listOf("test.package.PolicyContainer.STRING_LIST_POLICY_WITH_MAX_LENGTH"),
            code =
                """
                  new ListPolicyMetadata<String>(
                      /* id= */ STRING_LIST_POLICY_WITH_MAX_LENGTH,
                      /* elementMetadata= */ new StringPolicyMetadata(
                          /* id= */ new SimplePolicyIdentifier<String>(STRING_LIST_POLICY_WITH_MAX_LENGTH.getId() + "#elements"),
                          /* allowedScopes= */ Set.of(
                              1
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
                          /* maxLength= */ 10
                      ),
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ new ResolutionMechanismMetadata.ListUnion<List<String>>(),
                      /* emptyListAllowed= */ false,
                      /* maxListLength= */ 10000,
                      /* featureFlag= */ null
                  )
                """,
        )
    }

    @Test
    fun test_maxListLength_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfStringTestPolicy(
                        "test.package.PolicyContainer.STRING_LIST_POLICY_WITH_MAX_LIST_LENGTH"
                    )
                    .apply {
                        addAllowedScopes(PolicyMetadata.PolicyScope.POLICY_SCOPE_USER)
                        affectedResource = PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE
                        typeSpecificMetadataBuilder.listMetadataBuilder.apply {
                            maxListLength = 20
                            resolutionMechanismBuilder.union = true
                        }
                    }
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "java.lang.String",
                ),
            staticImports =
                listOf("test.package.PolicyContainer.STRING_LIST_POLICY_WITH_MAX_LIST_LENGTH"),
            code =
                """
                  new ListPolicyMetadata<String>(
                      /* id= */ STRING_LIST_POLICY_WITH_MAX_LIST_LENGTH,
                      /* elementMetadata= */ new StringPolicyMetadata(
                          /* id= */ new SimplePolicyIdentifier<String>(STRING_LIST_POLICY_WITH_MAX_LIST_LENGTH.getId() + "#elements"),
                          /* allowedScopes= */ Set.of(
                              1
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
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ new ResolutionMechanismMetadata.ListUnion<List<String>>(),
                      /* emptyListAllowed= */ false,
                      /* maxListLength= */ 20,
                      /* featureFlag= */ null
                  )
                """,
        )
    }

    @Test
    fun test_conflictResolutionUnion_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfStringTestPolicy("test.package.PolicyContainer.MY_TEST_LIST_POLICY").apply {
                    typeSpecificMetadataBuilder.listMetadataBuilder.resolutionMechanismBuilder
                        .union = true
                }
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "java.lang.String",
                ),
            staticImports = listOf("test.package.PolicyContainer.MY_TEST_LIST_POLICY"),
            code =
                """
                  new ListPolicyMetadata<String>(
                      /* id= */ MY_TEST_LIST_POLICY,
                      /* elementMetadata= */ new StringPolicyMetadata(
                          /* id= */ new SimplePolicyIdentifier<String>(MY_TEST_LIST_POLICY.getId() + "#elements"),
                          /* allowedScopes= */ Set.of(),
                          /* affectedResource= */ 0,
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
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ new ResolutionMechanismMetadata.ListUnion<List<String>>(),
                      /* emptyListAllowed= */ false,
                      /* maxListLength= */ 10000,
                      /* featureFlag= */ null
                  )
                """,
        )
    }
}
