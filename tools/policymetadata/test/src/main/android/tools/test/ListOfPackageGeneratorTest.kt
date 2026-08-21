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

class ListOfPackageGeneratorTest {

    private fun listOfPackageTestPolicy(name: String): PolicyMetadata.Builder =
        PolicyMetadata.newBuilder().apply {
            identifier = simpleNameToFieldName(name)
            typeSpecificMetadataBuilder.listMetadataBuilder.apply {
                resolutionMechanismBuilder.custom = true
                packageMetadataBuilder.apply {}
            }
        }

    @Test
    fun test_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfPackageTestPolicy("test.package.Parent.PACKAGE_LIST_POLICY").apply {
                    addAllowedScopes(PolicyMetadata.PolicyScope.POLICY_SCOPE_PARENT_USER)
                    affectedResource = PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE
                }
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "android.app.admin.PackageIdentifier",
                ),
            staticImports = listOf("test.package.Parent.PACKAGE_LIST_POLICY"),
            code =
                """
                    new ListPolicyMetadata<PackageIdentifier>(
                        /* id= */ PACKAGE_LIST_POLICY,
                        /* elementMetadata= */ new PackagePolicyMetadata(
                            /* id= */ new SimplePolicyIdentifier<PackageIdentifier>(PACKAGE_LIST_POLICY.getId() + "#elements"),
                            /* allowedScopes= */ Set.of(
                                3
                            ),
                            /* affectedResource= */ 1,
                            /* requiredPermission= */ null,
                            /* requiredCrossUserPermission= */ null,
                            /* allowedDpcTypes= */ Set.of(),
                            /* featureFlag= */ null,
                            /* applyOnFullUsersOnly= */ false,
                            /* resolutionMechanism= */ null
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
    fun test_maxListLength_outputMatches() {
        val javaFile =
            Generator.generate(
                listOfPackageTestPolicy("test.package.PolicyContainer.MY_TEST_PACKAGE_LIST_POLICY")
                    .apply { typeSpecificMetadataBuilder.listMetadataBuilder.maxListLength = 20 }
                    .addAllAllowedScopes(listOf(PolicyMetadata.PolicyScope.POLICY_SCOPE_DEVICE))
                    .setAffectedResource(PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE)
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "android.app.admin.PackageIdentifier",
                ),
            staticImports = listOf("test.package.PolicyContainer.MY_TEST_PACKAGE_LIST_POLICY"),
            code =
                """
                    new ListPolicyMetadata<PackageIdentifier>(
                        /* id= */ MY_TEST_PACKAGE_LIST_POLICY,
                        /* elementMetadata= */ new PackagePolicyMetadata(
                            /* id= */ new SimplePolicyIdentifier<PackageIdentifier>(MY_TEST_PACKAGE_LIST_POLICY.getId() + "#elements"),
                            /* allowedScopes= */ Set.of(
                                2
                            ),
                            /* affectedResource= */ 1,
                            /* requiredPermission= */ null,
                            /* requiredCrossUserPermission= */ null,
                            /* allowedDpcTypes= */ Set.of(),
                            /* featureFlag= */ null,
                            /* applyOnFullUsersOnly= */ false,
                            /* resolutionMechanism= */ null
                        ),
                        /* applyOnFullUsersOnly= */ false,
                        /* resolutionMechanism= */ null,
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
                listOfPackageTestPolicy("test.package.PolicyContainer.MY_TEST_LIST_POLICY").apply {
                    typeSpecificMetadataBuilder.listMetadataBuilder.resolutionMechanismBuilder
                        .union = true
                }
            )

        javaFile.assertContainsPolicy(
            includes =
                listOf(
                    "android.app.admin.PolicyIdentifier.SimplePolicyIdentifier",
                    "android.app.admin.PackageIdentifier",
                ),
            staticImports = listOf("test.package.PolicyContainer.MY_TEST_LIST_POLICY"),
            code =
                """
                  new ListPolicyMetadata<PackageIdentifier>(
                      /* id= */ MY_TEST_LIST_POLICY,
                      /* elementMetadata= */ new PackagePolicyMetadata(
                          /* id= */ new SimplePolicyIdentifier<PackageIdentifier>(MY_TEST_LIST_POLICY.getId() + "#elements"),
                          /* allowedScopes= */ Set.of(),
                          /* affectedResource= */ 0,
                          /* requiredPermission= */ null,
                          /* requiredCrossUserPermission= */ null,
                          /* allowedDpcTypes= */ Set.of(),
                          /* featureFlag= */ null,
                          /* applyOnFullUsersOnly= */ false,
                          /* resolutionMechanism= */ null
                      ),
                      /* applyOnFullUsersOnly= */ false,
                      /* resolutionMechanism= */ new ResolutionMechanismMetadata.ListUnion<List<PackageIdentifier>>(),
                      /* emptyListAllowed= */ false,
                      /* maxListLength= */ 10000,
                      /* featureFlag= */ null
                  )
                """,
        )
    }
}
