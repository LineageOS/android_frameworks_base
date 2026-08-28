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
import android.processor.devicepolicy.protos.TypeSpecificPolicyMetadata.PackagePolicyMetadata
import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.TextFormat
import org.junit.Test

class PackageProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    companion object {
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
    }

    @Test
    fun test_simplePackagePolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy for Package */
                    @PackagePolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 1,
                                    requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_PACKAGE",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            resolutionMechanism = @PackageResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<PackageIdentifier> SIMPLE_PACKAGE_POLICY =
                            new SimplePolicyIdentifier<>("SIMPLE_PACKAGE_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_PACKAGE_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "PackageIdentifier"
                    package_name: "android.app.admin"
                  }
                  documentation: "Test policy for Package"
                  type_specific_metadata {
                    package_metadata {
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_POLICY_SIMPLE_PACKAGE"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    @Test
    fun test_packageProcessorWithoutPackageType_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                    * PackagePolicyDefinition can only be applied to policies of type PackageIdentifier.
                    */
                @PackagePolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @PackageResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<String> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError =
                "@PackagePolicyDefinition can only be applied to policies of type " +
                    "android.app.admin.PackageIdentifier",
        )
    }

    @Test
    fun test_missingResolutionMechanism_failsToCompile() {
        compiler.compileExpectError(
            """
              /**
              * ResolutionMechanism can not be empty.
              */
              @PackagePolicyDefinition(
                      base = @PolicyDefinition(
                              allowedScopes = { POLICY_SCOPE_USER },
                              affectedResource = RESOURCE_DEVICE_WIDE,
                              $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                      ),
                      resolutionMechanism = @PackageResolutionMechanism()
              )
              public static final PolicyIdentifier<PackageIdentifier> POLICY_KEY =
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
              @PackagePolicyDefinition(
                      base = @PolicyDefinition(
                              allowedScopes = { POLICY_SCOPE_USER },
                              affectedResource = RESOURCE_DEVICE_WIDE,
                              $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                      ),
                      resolutionMechanism = @PackageResolutionMechanism(
                          custom = true,
                          notCoexistable = true
                      )
              )
              public static final PolicyIdentifier<PackageIdentifier> POLICY_KEY =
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
                      @PackagePolicyDefinition(
                              base = @PolicyDefinition(
                                      allowedScopes = { POLICY_SCOPE_USER },
                                      affectedResource = RESOURCE_DEVICE_WIDE,
                                      $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                              ),
                              resolutionMechanism = @PackageResolutionMechanism(
                                  custom = true
                              )
                      )
                      public static final PolicyIdentifier<PackageIdentifier> POLICY_KEY =
                          new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getResolutionMechanism()

        val expectedResolutionMechanism =
            PackagePolicyMetadata.ResolutionMechanism.newBuilder().setCustom(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    @Test
    fun test_resolutionMechanism_notCoexistable_addedToTextProto() {
        val generatedResolutionMechanism =
            compiler
                .compileExpectSuccess(
                    """
                      /** * ResolutionMechanism notCoexistable.  */
                      @PackagePolicyDefinition(
                              base = @PolicyDefinition(
                                      allowedScopes = { POLICY_SCOPE_USER },
                                      affectedResource = RESOURCE_DEVICE_WIDE,
                                      $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                              ),
                              resolutionMechanism = @PackageResolutionMechanism(
                                  notCoexistable = true
                              )
                      )
                      public static final PolicyIdentifier<PackageIdentifier> POLICY_KEY =
                          new SimplePolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getResolutionMechanism()

        val expectedResolutionMechanism =
            PackagePolicyMetadata.ResolutionMechanism.newBuilder().setNotCoexistable(true).build()

        assertThat(generatedResolutionMechanism).isEqualTo(expectedResolutionMechanism)
    }

    private fun PolicyMetadataList.getResolutionMechanism():
        PackagePolicyMetadata.ResolutionMechanism? =
        this.getPolicyMetadataList()
            ?.getOrNull(0)
            ?.getTypeSpecificMetadata()
            ?.getPackageMetadata()
            ?.getResolutionMechanism()

    private fun CharSequence.parsePolicyMetadataList() =
        TextFormat.parse(this, PolicyMetadataList::class.java).policyMetadataList
}
