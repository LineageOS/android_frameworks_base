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
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.StringPolicyMetadata
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.TextFormat
import org.junit.Test

class StringProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    companion object {
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
    }

    @Test
    fun test_simpleStringPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** String policy */
                    @StringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 1,
                                    requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_STRING",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            resolutionMechanism = @StringResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<String> SIMPLE_STRING_POLICY =
                            new SimplePolicyIdentifier<>("SIMPLE_STRING_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_STRING_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "String"
                    package_name: "java.lang"
                  }
                  documentation: "String policy"
                  type_specific_metadata {
                    string_metadata {
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_POLICY_SIMPLE_STRING"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    @Test
    fun test_missingResolutionMechanism_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * ResolutionMechanism can not be empty.
                */
                @StringPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @StringResolutionMechanism()
                )
                public static final PolicyIdentifier<String> POLICY_KEY =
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
                @StringPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @StringResolutionMechanism(
                            custom = true,
                            notCoexistable = true
                        )
                )
                public static final PolicyIdentifier<String> POLICY_KEY =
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
                        @StringPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { POLICY_SCOPE_USER },
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @StringResolutionMechanism(
                                    custom = true
                                )
                        )
                        public static final PolicyIdentifier<String> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getResolutionMechanism()

        val expectedResolutionMechanism =
            StringPolicyMetadata.ResolutionMechanism.newBuilder().setCustom(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    @Test
    fun test_resolutionMechanism_notCoexistable_addedToTextProto() {
        val generatedResolutionMechanism =
            compiler
                .compileExpectSuccess(
                    """
                        /** * ResolutionMechanism not-coexistable.  */
                        @StringPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { POLICY_SCOPE_USER },
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @StringResolutionMechanism(
                                    notCoexistable = true
                                )
                        )
                        public static final PolicyIdentifier<String> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getResolutionMechanism()

        val expectedResolutionMechanism =
            StringPolicyMetadata.ResolutionMechanism.newBuilder().setNotCoexistable(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    @Test
    fun test_pureWhitespaceAllowed_addedToTextProto() {
        val generatedStringMetadata =
            compiler
                .compileExpectSuccess(
                    """
                        /**
                        * Pure whitespace allowed.
                        */
                        @StringPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { POLICY_SCOPE_USER },
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @StringResolutionMechanism(
                                    custom = true
                                ),
                                validation = @StringValidation(pureWhitespaceAllowed = true)
                        )
                        public static final PolicyIdentifier<String> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getStringMetadata()

        assertThat(generatedStringMetadata?.pureWhitespaceAllowed).isTrue()
    }

    @Test
    fun test_simpleStringPolicyWithUnprintableCharactersAllowed_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy verifying a string policy with unprintable characters allowed. */
                    @StringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            validation = @StringValidation(unprintableCharactersAllowed = true),
                            resolutionMechanism = @StringResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<String> SIMPLE_STRING_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED =
                            new SimplePolicyIdentifier<>("SIMPLE_STRING_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_STRING_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "String"
                    package_name: "java.lang"
                  }
                  documentation: "Test policy verifying a string policy with unprintable characters allowed."
                  type_specific_metadata {
                    string_metadata {
                      unprintable_characters_allowed: true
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

    @Test
    fun test_stringPolicyWithMaxLength_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy verifying a string policy with max length. */
                    @StringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            validation = @StringValidation(maxLength = 10),
                            resolutionMechanism = @StringResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<String> STRING_POLICY_WITH_MAX_LENGTH =
                            new SimplePolicyIdentifier<>("STRING_POLICY_WITH_MAX_LENGTH");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "STRING_POLICY_WITH_MAX_LENGTH"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "String"
                    package_name: "java.lang"
                  }
                  documentation: "Test policy verifying a string policy with max length."
                  type_specific_metadata {
                    string_metadata {
                      max_length: 10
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

    @Test
    fun test_simpleStringPolicyWithPureWhitespaceAllowed_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy verifying a string policy with pure whitespace allowed. */
                    @StringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            validation = @StringValidation(pureWhitespaceAllowed = true),
                            resolutionMechanism = @StringResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<String> SIMPLE_STRING_POLICY_WITH_PURE_WHITESPACE_ALLOWED =
                            new SimplePolicyIdentifier<>("SIMPLE_STRING_POLICY_WITH_PURE_WHITESPACE_ALLOWED");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_STRING_POLICY_WITH_PURE_WHITESPACE_ALLOWED"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "String"
                    package_name: "java.lang"
                  }
                  documentation: "Test policy verifying a string policy with pure whitespace allowed."
                  type_specific_metadata {
                    string_metadata {
                      pure_whitespace_allowed: true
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

    private fun PolicyMetadataList.getStringMetadata(): StringPolicyMetadata? =
        this.getPolicyMetadataList()?.getOrNull(0)?.getTypeSpecificMetadata()?.getStringMetadata()

    private fun PolicyMetadataList.getResolutionMechanism():
        StringPolicyMetadata.ResolutionMechanism? =
        this.getPolicyMetadataList()
            ?.getOrNull(0)
            ?.getTypeSpecificMetadata()
            ?.getStringMetadata()
            ?.getResolutionMechanism()

    private fun CharSequence.parsePolicyMetadataList() =
        TextFormat.parse(this, PolicyMetadataList::class.java).policyMetadataList
}
