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
import com.google.common.truth.Truth.assertThat
import com.google.protobuf.TextFormat
import org.junit.Test

class ListOfPackageProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    companion object {
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
    }

    @Test
    fun test_simplePackageListPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy for Package List */
                    @ListOfPackagePolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 1,
                                    requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_PACKAGE_LIST",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            emptyListAllowed = false,
                            resolutionMechanism = @ListResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<List<PackageIdentifier>> SIMPLE_PACKAGE_LIST_POLICY =
                            new SimplePolicyIdentifier<>("SIMPLE_PACKAGE_LIST_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_PACKAGE_LIST_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "List<android.app.admin.PackageIdentifier>"
                    package_name: "java.util"
                  }
                  documentation: "Test policy for Package List"
                  type_specific_metadata {
                    list_metadata {
                      package_metadata {
                      }
                      resolution_mechanism {
                        custom: true
                      }
                      max_list_length: 10000
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_POLICY_SIMPLE_PACKAGE_LIST"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
            """

        com.google.common.truth.extensions.proto.ProtoTruth.assertThat(
                generatedProto.policyMetadataList
            )
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    @Test
    fun test_twoResolutionMechanisms_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Only one ResolutionMechanism can be selected.  */
                @ListOfPackagePolicyDefinition(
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
                public static final PolicyIdentifier<List<PackageIdentifier>> POLICY_KEY =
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
                @ListOfPackagePolicyDefinition(
                        base = @PolicyDefinition(
                            allowedScopes = { POLICY_SCOPE_USER },
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @ListResolutionMechanism()
                )
                public static final PolicyIdentifier<List<PackageIdentifier>> POLICY_KEY =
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
                        @ListOfPackagePolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @ListResolutionMechanism(custom=true)
                        )
                        public static final PolicyIdentifier<List<PackageIdentifier>> POLICY_KEY =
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
                        @ListOfPackagePolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @ListResolutionMechanism(union=true)
                        )
                        public static final PolicyIdentifier<List<PackageIdentifier>> POLICY_KEY =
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
                        /** maxListLength */
                        @ListOfPackagePolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @ListResolutionMechanism(union=true),
                                maxListLength = 10
                        )
                        public static final PolicyIdentifier<List<PackageIdentifier>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getListMetadata()
                ?.maxListLength

        assertThat(generatedMaxListLength).isEqualTo(10)
    }

    @Test
    fun test_defaultMaxListLength_is10000() {
        val generatedMaxListLength =
            compiler
                .compileExpectSuccess(
                    """
                        /** Default max list length.  */
                        @ListOfPackagePolicyDefinition(
                                base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    ${ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET}
                                ),
                                resolutionMechanism = @ListResolutionMechanism(union=true)
                        )
                        public static final PolicyIdentifier<List<PackageIdentifier>> POLICY_KEY =
                            new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getListMetadata()
                ?.maxListLength

        assertThat(generatedMaxListLength).isEqualTo(10000)
    }

    private fun PolicyMetadataList.getListMetadata(): ListPolicyMetadata? =
        this.getPolicyMetadataList()?.getOrNull(0)?.getTypeSpecificMetadata()?.getListMetadata()

    private fun PolicyMetadataList.getListResolutionMechanism():
        ListPolicyMetadata.ResolutionMechanism? = this.getListMetadata()?.getResolutionMechanism()

    private fun CharSequence.parsePolicyMetadataList() =
        TextFormat.parse(this, PolicyMetadataList::class.java).policyMetadataList
}
