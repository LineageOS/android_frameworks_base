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

import android.processor.devicepolicy.protos.PolicyMetadataList
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.IntegerPolicyMetadata
import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.TextFormat
import org.junit.Test

class IntegerProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    companion object {
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
    }

    @Test
    fun test_simpleIntegerPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy for Integer */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 1,
                                    requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_INTEGER",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> SIMPLE_INTEGER_POLICY =
                            new SimplePolicyIdentifier<>("SIMPLE_INTEGER_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_INTEGER_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "Integer"
                    package_name: "java.lang"
                  }
                  documentation: "Test policy for Integer"
                  type_specific_metadata {
                    integer_metadata {
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_POLICY_SIMPLE_INTEGER"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    @Test
    fun test_minGreaterThanMax_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * min cannot be > max.
                */
                @IntegerPolicyDefinition(
                        validation = @IntegerValidation(
                                minValue = 101,
                                maxValue = 100
                        ),
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> MIN_GREATER_MAX =
                    new SimplePolicyIdentifier<>("MIN_GREATER_MAX");
            """,
            expectedError = "minValue cannot be larger than maxValue",
        )
    }

    @Test
    fun test_missingResolutionMechanism_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * ResolutionMechanism can not be empty.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism()
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "Resolution mechanism can not be empty",
        )
    }

    @Test
    fun test_twoResolutionMechanisms_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * ResolutionMechanism can not have multiple mechanisms.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(
                            custom = true,
                            notCoexistable = true
                        )
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "Only one resolution mechanism can be selected",
        )
    }

    @Test
    fun test_resolutionMechanism_custom_addedToTextProto() {
        val generatedResolutionMechanism =
            compiler
                .compileExpectSuccess(
                    """
                        /** * ResolutionMechanism custom.  */
                        @IntegerPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { POLICY_SCOPE_USER },
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @IntegerResolutionMechanism(
                                    custom = true
                                )
                        )
                        public static final PolicyIdentifier<Integer> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getResolutionMechanism()

        val expectedResolutionMechanism =
            IntegerPolicyMetadata.ResolutionMechanism.newBuilder().setCustom(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    @Test
    fun test_resolutionMechanism_notCoexistable_addedToTextProto() {
        val generatedResolutionMechanism =
            compiler
                .compileExpectSuccess(
                    """
                        /** * ResolutionMechanism custom.  */
                        @IntegerPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { POLICY_SCOPE_USER },
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @IntegerResolutionMechanism(
                                    notCoexistable = true
                                )
                        )
                        public static final PolicyIdentifier<Integer> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getResolutionMechanism()

        val expectedResolutionMechanism =
            IntegerPolicyMetadata.ResolutionMechanism.newBuilder().setNotCoexistable(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    @Test
    fun test_simpleIntegerPolicyWithRange_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy with an integer range. */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            validation = @IntegerValidation(
                                    minValue = -100,
                                    maxValue = 100
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> SIMPLE_INTEGER_POLICY_WITH_RANGE =
                            new SimplePolicyIdentifier<>("SIMPLE_INTEGER_POLICY_WITH_RANGE");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_INTEGER_POLICY_WITH_RANGE"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "Integer"
                    package_name: "java.lang"
                  }
                  documentation: "Test policy with an integer range."
                  type_specific_metadata {
                    integer_metadata {
                      min_value: -100
                      max_value: 100
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    private fun PolicyMetadataList.getResolutionMechanism():
        IntegerPolicyMetadata.ResolutionMechanism? =
        this.getPolicyMetadataList()
            ?.getOrNull(0)
            ?.getTypeSpecificMetadata()
            ?.getIntegerMetadata()
            ?.getResolutionMechanism()

    private fun CharSequence.parsePolicyMetadataList() =
        TextFormat.parse(this, PolicyMetadataList::class.java).policyMetadataList
}
