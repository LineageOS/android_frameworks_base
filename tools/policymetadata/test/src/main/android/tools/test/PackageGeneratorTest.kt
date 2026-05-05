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
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.PackagePolicyMetadata
import android.tools.policymetadata.Generator
import org.junit.Test

class PackageGeneratorTest {

    private fun packageTestPolicy(name: String): PolicyMetadata.Builder =
        PolicyMetadata.newBuilder().apply {
            identifier = simpleNameToFieldName(name)
            typeSpecificMetadataBuilder.packageMetadataBuilder.resolutionMechanismBuilder.apply {
                custom = true
            }
        }

    @Test
    fun test_outputMatches() {
        val javaFile =
            Generator.generate(
                packageTestPolicy("a.b.c.MY_TEST_PACKAGE_POLICY").apply {
                    addAllowedScopes(PolicyMetadata.PolicyScope.POLICY_SCOPE_DEVICE)
                    affectedResource = PolicyMetadata.ResourceType.RESOURCE_DEVICE_WIDE
                }
            )

        javaFile.assertContainsPolicy(
            staticImports = listOf("a.b.c.MY_TEST_PACKAGE_POLICY"),
            code =
                """
                    policies.add(new PackagePolicyMetadata(
                        /* id= */ MY_TEST_PACKAGE_POLICY,
                        /* allowedScopes= */ Set.of(
                            2
                        ),
                        /* affectedResource= */ 1,
                        /* requiredPermission= */ null,
                        /* requiredCrossUserPermission= */ null,
                        /* allowedDpcTypes= */ Set.of(),
                        /* featureFlag= */ null,
                        /* resolutionMechanism= */ null
                    ));
                """,
        )
    }

    @Test
    fun test_resolutionMechanismNotCoexistable_outputMatches() {
        val javaFile =
            Generator.generate(
                packageTestPolicy("a.b.c.MY_TEST_PACKAGE_POLICY").apply {
                    typeSpecificMetadataBuilder.packageMetadataBuilder.resolutionMechanismBuilder
                        .apply { notCoexistable = true }
                }
            )

        javaFile.assertContainsPolicy(
            staticImports = listOf("a.b.c.MY_TEST_PACKAGE_POLICY"),
            code =
                """
                  policies.add(new PackagePolicyMetadata(
                      /* id= */ MY_TEST_PACKAGE_POLICY,
                      /* allowedScopes= */ Set.of(),
                      /* affectedResource= */ 0,
                      /* requiredPermission= */ null,
                      /* requiredCrossUserPermission= */ null,
                      /* allowedDpcTypes= */ Set.of(),
                      /* featureFlag= */ null,
                      /* resolutionMechanism= */ new ResolutionMechanismMetadata.NotCoexistable()
                  ));
                """,
        )
    }
}
