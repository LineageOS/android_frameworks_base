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
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.ListPolicyMetadata
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.StringPolicyMetadata
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.TextFormat
import org.junit.Test

class ListOfStringProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    companion object {
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
    }

    @Test
    fun test_simpleStringListPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** List of string policy */
                    @ListOfStringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 1,
                                    requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_STRING_LIST",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            emptyStringAllowed = true,
                            resolutionMechanism = @ListResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<List<String>> SIMPLE_STRING_LIST_POLICY =
                            new SimplePolicyIdentifier<>("SIMPLE_STRING_LIST_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_STRING_LIST_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "List<java.lang.String>"
                    package_name: "java.util"
                  }
                  documentation: "List of string policy"
                  type_specific_metadata {
                    list_metadata {
                      string_metadata {
                        empty_string_allowed: true
                      }
                      resolution_mechanism {
                        custom: true
                      }
                      max_list_length: 10000
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_POLICY_SIMPLE_STRING_LIST"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    @Test
    fun test_twoResolutionMechanisms_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Only one ResolutionMechanism can be selected.  */
                @ListOfStringPolicyDefinition(
                        base = @PolicyDefinition(
                            allowedScopes = { POLICY_SCOPE_USER },
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @ListResolutionMechanism(
                            custom=true,
                            union=true
                        )
                )
                public static final PolicyIdentifier<List<String>> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "Only one resolution mechanism can be selected",
        )
    }

    @Test
    fun test_emptyResolutionMechanism_failsToCompile() {
        compiler.compileExpectError(
            """
                /** ResolutionMechanism must not be empty.  */
                @ListOfStringPolicyDefinition(
                        base = @PolicyDefinition(
                            allowedScopes = { POLICY_SCOPE_USER },
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @ListResolutionMechanism()
                )
                public static final PolicyIdentifier<List<String>> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "Resolution mechanism can not be empty",
        )
    }

    @Test
    fun test_resolutionMechanism_custom_addedToTextProto() {
        val generatedResolutionMechanism =
            compiler
                .compileExpectSuccess(
                    """
                        /** ResolutionMechanism custom */
                        @ListOfStringPolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @ListResolutionMechanism(custom=true)
                        )
                        public static final PolicyIdentifier<List<String>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getListResolutionMechanism()

        val expectedResolutionMechanism =
            ListPolicyMetadata.ResolutionMechanism.newBuilder().setCustom(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    @Test
    fun test_resolutionMechanism_union_addedToTextProto() {
        val generatedResolutionMechanism =
            compiler
                .compileExpectSuccess(
                    """
                        /** ResolutionMechanism union.  */
                        @ListOfStringPolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @ListResolutionMechanism(union=true)
                        )
                        public static final PolicyIdentifier<List<String>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getListResolutionMechanism()

        val expectedResolutionMechanism =
            ListPolicyMetadata.ResolutionMechanism.newBuilder().setUnion(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    @Test
    fun test_maxListLength_addedToTextProto() {
        val generatedMaxListLength =
            compiler
                .compileExpectSuccess(
                    """
                        /** Max list length.  */
                        @ListOfStringPolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    ${ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET}
                                ),
                                resolutionMechanism = @ListResolutionMechanism(custom=true),
                                maxListLength = 100
                        )
                        public static final PolicyIdentifier<List<String>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getMaxListLength()

        assertThat(generatedMaxListLength).isEqualTo(100)
    }

    @Test
    fun test_defaultMaxListLength_is10000() {
        val generatedMaxListLength =
            compiler
                .compileExpectSuccess(
                    """
                        /** Default max list length.  */
                        @ListOfStringPolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    ${ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET}
                                ),
                                resolutionMechanism = @ListResolutionMechanism(custom=true)
                        )
                        public static final PolicyIdentifier<List<String>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getMaxListLength()

        assertThat(generatedMaxListLength).isEqualTo(10000)
    }

    @Test
    fun test_simpleStringListPolicyWithUnprintableCharactersAllowed_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy verifying a string list policy with unprintable characters allowed. */
                    @ListOfStringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            emptyStringAllowed = true,
                            unprintableCharactersAllowed = true,
                            resolutionMechanism = @ListResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<List<String>> SIMPLE_STRING_LIST_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED =
                            new SimplePolicyIdentifier<>("SIMPLE_STRING_LIST_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_STRING_LIST_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "List<java.lang.String>"
                    package_name: "java.util"
                  }
                  documentation: "Test policy verifying a string list policy with unprintable characters allowed."
                  type_specific_metadata {
                    list_metadata {
                      string_metadata {
                        empty_string_allowed: true
                        unprintable_characters_allowed: true
                      }
                      resolution_mechanism {
                        custom: true
                      }
                      max_list_length: 10000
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
    fun test_stringListPolicyWithMaxLength_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy verifying a string list policy with max length. */
                    @ListOfStringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            maxStringLength = 10,
                            resolutionMechanism = @ListResolutionMechanism(union = true)
                    )
                    public static final PolicyIdentifier<List<String>> STRING_LIST_POLICY_WITH_MAX_LENGTH =
                            new SimplePolicyIdentifier<>("STRING_LIST_POLICY_WITH_MAX_LENGTH");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "STRING_LIST_POLICY_WITH_MAX_LENGTH"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "List<java.lang.String>"
                    package_name: "java.util"
                  }
                  documentation: "Test policy verifying a string list policy with max length."
                  type_specific_metadata {
                    list_metadata {
                      string_metadata {
                        max_length: 10
                      }
                      resolution_mechanism {
                        union: true
                      }
                      max_list_length: 10000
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
    fun test_stringListPolicyWithPureWhitespaceAllowed_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy verifying a string list policy with pure whitespace allowed. */
                    @ListOfStringPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            emptyStringAllowed = true,
                            pureWhitespaceAllowed = true,
                            resolutionMechanism = @ListResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<List<String>> STRING_LIST_POLICY_WITH_PURE_WHITESPACE_ALLOWED =
                            new SimplePolicyIdentifier<>("STRING_LIST_POLICY_WITH_PURE_WHITESPACE_ALLOWED");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "STRING_LIST_POLICY_WITH_PURE_WHITESPACE_ALLOWED"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "List<java.lang.String>"
                    package_name: "java.util"
                  }
                  documentation: "Test policy verifying a string list policy with pure whitespace allowed."
                  type_specific_metadata {
                    list_metadata {
                      string_metadata {
                        empty_string_allowed: true
                        pure_whitespace_allowed: true
                      }
                      resolution_mechanism {
                        custom: true
                      }
                      max_list_length: 10000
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
    fun test_pureWhitespaceAllowed_addedToTextProto() {
        val generatedStringMetadata =
            compiler
                .compileExpectSuccess(
                    """
                        /** Pure whitespace allowed. */
                        @ListOfStringPolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @ListResolutionMechanism(union=true),
                                pureWhitespaceAllowed = true
                        )
                        public static final PolicyIdentifier<List<String>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getStringMetadata()

        assertThat(generatedStringMetadata?.pureWhitespaceAllowed).isTrue()
    }

    @Test
    fun test_pureWhitespaceNotAllowed_addedToTextProto() {
        val generatedStringMetadata =
            compiler
                .compileExpectSuccess(
                    """
                        /** Pure whitespace not allowed. */
                        @ListOfStringPolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @ListResolutionMechanism(union=true),
                                pureWhitespaceAllowed = false
                        )
                        public static final PolicyIdentifier<List<String>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getStringMetadata()

        assertThat(generatedStringMetadata?.pureWhitespaceAllowed).isFalse()
    }

    @Test
    fun test_unstrippedStringAllowed_addedToTextProto() {
        val generatedStringMetadata =
            compiler
                .compileExpectSuccess(
                    """
                        /** unstrippedStringAllowed=true.  */
                        @ListOfStringPolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                unstrippedStringAllowed = true,
                                resolutionMechanism = @ListResolutionMechanism(union=true)
                        )
                        public static final PolicyIdentifier<List<String>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getStringMetadata()

        assertThat(generatedStringMetadata?.unstrippedStringAllowed).isTrue()
    }

    private fun PolicyMetadataList.getStringMetadata(): StringPolicyMetadata? =
        this.getPolicyMetadataList()
            ?.getOrNull(0)
            ?.getTypeSpecificMetadata()
            ?.getListMetadata()
            ?.getStringMetadata()

    private fun PolicyMetadataList.getListResolutionMechanism():
        ListPolicyMetadata.ResolutionMechanism? =
        this.getPolicyMetadataList()
            ?.getOrNull(0)
            ?.getTypeSpecificMetadata()
            ?.getListMetadata()
            ?.getResolutionMechanism()

    private fun PolicyMetadataList.getMaxListLength(): Int? =
        this.getPolicyMetadataList()
            ?.getOrNull(0)
            ?.getTypeSpecificMetadata()
            ?.getListMetadata()
            ?.getMaxListLength()

    private fun CharSequence.parsePolicyMetadataList() =
        TextFormat.parse(this, PolicyMetadataList::class.java).policyMetadataList
}
