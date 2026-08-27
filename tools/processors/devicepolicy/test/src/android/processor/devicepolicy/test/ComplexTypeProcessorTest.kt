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

import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.TextFormat
import com.google.testing.compile.JavaFileObjects
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ComplexTypeProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    @Test
    fun test_simpleComplexTypePolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Simple complex payload */
                    @ComplexTypePolicyValue
                    public static final class SimplePayload {
                        /** The name */
                        @StringField
                        private String mName;

                        public SimplePayload(String name) { this.mName = name; }
                        public String getName() { return mName; }
                    }

                    /** Complex policy */
                    @ComplexTypePolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 2 },
                                    affectedResource = 1,
                                    requiredPermission = "android.permission.MANAGE_DEVICE_POLICY_PRINTER",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            resolutionMechanism = @ComplexTypeResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<SimplePayload> SIMPLE_COMPLEX_POLICY =
                            new PolicyIdentifier<>("SIMPLE_COMPLEX_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_COMPLEX_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "PolicyIdentifier.SimplePayload"
                    package_name: "android.app.admin"
                  }
                  documentation: "Complex policy"
                  type_specific_metadata {
                    complex_type_metadata {
                      complex_type_name {
                        class_name: "PolicyIdentifier.SimplePayload"
                        package_name: "android.app.admin"
                      }
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_DEVICE
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_DEVICE_POLICY_PRINTER"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
                policy_groups {
                  class_name {
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                }
                complex_types {
                  name {
                    class_name: "PolicyIdentifier.SimplePayload"
                    package_name: "android.app.admin"
                  }
                  documentation: "Simple complex payload"
                  fields {
                    field_name: "name"
                    documentation: "The name"
                    string_field {
                      validation {
                        empty_string_allowed: false
                        unprintable_characters_allowed: false
                        pure_whitespace_allowed: false
                        unstripped_string_allowed: false
                      }
                    }
                  }
                }
            """

        val expectedProto =
            TextFormat.parse(
                expectedProtoText,
                android.processor.devicepolicy.protos.PolicyMetadataList::class.java,
            )

        assertThat(generatedProto).ignoringRepeatedFieldOrder().isEqualTo(expectedProto)
    }

    @Test
    fun test_groupedComplexTypePolicy_generatesCorrectProto() {
        val payloadClass =
            JavaFileObjects.forSourceLines(
                "android.app.admin.policy.CustomPayload",
                """
                package android.app.admin.policy;

                import android.processor.devicepolicy.ComplexTypePolicyValue;
                import android.processor.devicepolicy.StringField;

                /** Custom complex payload */
                @ComplexTypePolicyValue
                public final class CustomPayload {
                    /** Host name */
                    @StringField
                    private String mHost;

                    public CustomPayload(String host) { this.mHost = host; }
                    public String getHost() { return mHost; }
                }
                """
                    .trimIndent(),
            )

        val groupClass =
            JavaFileObjects.forSourceLines(
                "android.app.admin.policy.DeviceManagementGroup",
                """
                package android.app.admin.policy;

                import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
                import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

                import android.app.admin.PolicyIdentifier;
                import android.processor.devicepolicy.AllowedDpcTypes;
                import android.processor.devicepolicy.AllowedRoles;
                import android.processor.devicepolicy.ComplexTypePolicyDefinition;
                import android.processor.devicepolicy.ComplexTypeResolutionMechanism;
                import android.processor.devicepolicy.PolicyDefinition;

                /** Documenting the DeviceManagementGroup. */
                public final class DeviceManagementGroup {
                    public static final int POLICY_SCOPE_DEVICE = 2;
                    public static final int RESOURCE_DEVICE_WIDE = 1;

                    /** Grouped complex policy. */
                    @ComplexTypePolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_DEVICE },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    requiredPermission = "android.permission.MANAGE_DEVICE_POLICY_PRINTER",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            resolutionMechanism = @ComplexTypeResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<CustomPayload> GROUPED_COMPLEX_POLICY =
                            new PolicyIdentifier<>("GROUPED_COMPLEX_POLICY");
                }
                """
                    .trimIndent(),
            )

        val policyIdentifier =
            JavaFileObjects.forSourceLines(
                "android.app.admin.PolicyIdentifier",
                """
                package android.app.admin;
                public final class PolicyIdentifier<T> {
                    private final String mId;
                    public PolicyIdentifier(String id) { this.mId = id; }
                    public String getId() { return mId; }
                }
                """
                    .trimIndent(),
            )

        val generatedProto =
            compiler.compileExpectSuccess(payloadClass, groupClass, policyIdentifier)

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "GROUPED_COMPLEX_POLICY"
                    class_name: "DeviceManagementGroup"
                    package_name: "android.app.admin.policy"
                  }
                  type {
                    class_name: "CustomPayload"
                    package_name: "android.app.admin.policy"
                  }
                  documentation: "Grouped complex policy."
                  type_specific_metadata {
                    complex_type_metadata {
                      complex_type_name {
                        class_name: "CustomPayload"
                        package_name: "android.app.admin.policy"
                      }
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_DEVICE
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_DEVICE_POLICY_PRINTER"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
                policy_groups {
                  class_name {
                    class_name: "DeviceManagementGroup"
                    package_name: "android.app.admin.policy"
                  }
                  documentation: "Documenting the DeviceManagementGroup."
                }
                complex_types {
                  name {
                    class_name: "CustomPayload"
                    package_name: "android.app.admin.policy"
                  }
                  documentation: "Custom complex payload"
                  fields {
                    field_name: "host"
                    documentation: "Host name"
                    string_field {
                      validation {
                        empty_string_allowed: false
                        unprintable_characters_allowed: false
                        pure_whitespace_allowed: false
                        unstripped_string_allowed: false
                      }
                    }
                  }
                }
            """

        val expectedProto =
            TextFormat.parse(
                expectedProtoText,
                android.processor.devicepolicy.protos.PolicyMetadataList::class.java,
            )

        assertThat(generatedProto).ignoringRepeatedFieldOrder().isEqualTo(expectedProto)
    }

    @Test
    fun test_missingComplexTypePolicyValueAnnotation_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Unannotated payload */
                public static final class UnannotatedPayload {
                    /** The name */
                    @StringField
                    private String mName;
                }

                /** Policy */
                @ComplexTypePolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { 2 },
                                affectedResource = 1,
                                requiredPermission = "android.permission.MANAGE_DEVICE_POLICY_PRINTER",
                                requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                allowedDpcTypes = @AllowedDpcTypes(
                                        deviceOwner = ALLOWED,
                                        managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                        managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                        fullUserProfileOwner = DISALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                        ),
                        resolutionMechanism = @ComplexTypeResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<UnannotatedPayload> INVALID_POLICY =
                        new PolicyIdentifier<>("INVALID_POLICY");
            """,
            expectedError = "must be annotated with @ComplexTypePolicyValue",
        )
    }

    @Test
    fun test_missingResolutionMechanism_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Simple payload */
                @ComplexTypePolicyValue
                public static final class SimplePayload {
                    /** The name */
                    @StringField
                    private String mName;
                }

                /** Policy */
                @ComplexTypePolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { 2 },
                                affectedResource = 1,
                                requiredPermission = "android.permission.MANAGE_DEVICE_POLICY_PRINTER",
                                requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                allowedDpcTypes = @AllowedDpcTypes(
                                        deviceOwner = ALLOWED,
                                        managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                        managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                        fullUserProfileOwner = DISALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                        ),
                        resolutionMechanism = @ComplexTypeResolutionMechanism()
                )
                public static final PolicyIdentifier<SimplePayload> INVALID_POLICY =
                        new PolicyIdentifier<>("INVALID_POLICY");
            """,
            expectedError =
                "In @ComplexTypeResolutionMechanism, a resolution mechanism must be set.",
        )
    }

    @Test
    fun test_unusedComplexType_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Unused payload */
                @ComplexTypePolicyValue
                public static final class UnusedPayload {
                    /** The name */
                    @StringField
                    private String mName;
                }

                /** Used payload */
                @ComplexTypePolicyValue
                public static final class UsedPayload {
                    /** The name */
                    @StringField
                    private String mName;
                }

                /** Policy */
                @ComplexTypePolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { 2 },
                                affectedResource = 1,
                                requiredPermission = "android.permission.MANAGE_DEVICE_POLICY_PRINTER",
                                requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                allowedDpcTypes = @AllowedDpcTypes(
                                        deviceOwner = ALLOWED,
                                        managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                        managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                        fullUserProfileOwner = DISALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                        ),
                        resolutionMechanism = @ComplexTypeResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<UsedPayload> MOCKED_POLICY =
                        new PolicyIdentifier<>("MOCKED_POLICY");
            """,
            expectedError =
                "Unused @ComplexTypePolicyValue classes found: android.app.admin.PolicyIdentifier.UnusedPayload",
        )
    }
}
