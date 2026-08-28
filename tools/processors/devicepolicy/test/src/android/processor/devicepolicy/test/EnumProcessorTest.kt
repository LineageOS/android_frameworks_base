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
import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.TextFormat
import org.junit.Test

class EnumProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    companion object {
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
    }

    @Test
    fun test_simpleEnumPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    // The intdef used for the policy values.
                    /** First entry */
                    public static final int ENUM_ENTRY_1 = 1;
                    /** Second entry */
                    public static final int ENUM_ENTRY_2 = 2;
                    /** Third entry */
                    public static final int ENUM_ENTRY_3 = 3;
                    /** Intdef for an enum. */
                    @Retention(RetentionPolicy.SOURCE)
                    @IntDef(
                            prefix = {"ENUM_ENTRY_"},
                            value = {ENUM_ENTRY_1, ENUM_ENTRY_2, ENUM_ENTRY_3})
                    public @interface SimpleEnumPolicyEnum {}

                    /** Enum policy */
                    @EnumPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 2, 3 },
                                    affectedResource = 1,
                                    requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_ENUM",
                                    requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                            ),
                            defaultValue = ENUM_ENTRY_2,
                            intDef = SimpleEnumPolicyEnum.class,
                            resolutionMechanism = @EnumResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> SIMPLE_ENUM_POLICY =
                            new SimplePolicyIdentifier<>("SIMPLE_ENUM_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "SIMPLE_ENUM_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "Integer"
                    package_name: "java.lang"
                  }
                  documentation: "Enum policy"
                  type_specific_metadata {
                    enum_metadata {
                      default_value: 2
                      int_def_name: "android.app.admin.PolicyIdentifier.SimpleEnumPolicyEnum"
                      documentation: "Intdef for an enum. "
                      values {
                        field_name {
                          field_name: "ENUM_ENTRY_1"
                          class_name: "PolicyIdentifier"
                          package_name: "android.app.admin"
                        }
                        int_value: 1
                        documentation: "First entry"
                      }
                      values {
                        field_name {
                          field_name: "ENUM_ENTRY_2"
                          class_name: "PolicyIdentifier"
                          package_name: "android.app.admin"
                        }
                        int_value: 2
                        documentation: "Second entry"
                      }
                      values {
                        field_name {
                          field_name: "ENUM_ENTRY_3"
                          class_name: "PolicyIdentifier"
                          package_name: "android.app.admin"
                        }
                        int_value: 3
                        documentation: "Third entry"
                      }
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_DEVICE
                  allowed_scopes: POLICY_SCOPE_PARENT_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  required_permission: "android.permission.MANAGE_POLICY_SIMPLE_ENUM"
                  required_cross_user_permission: "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL"
                  allowed_dpc_types: DPC_TYPE_DEVICE_OWNER
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    @Test
    fun test_zeroValue_failsToCompile() {
        compiler.compileExpectError(
            """
                // The intdef used for the policy values.
                /** First entry */
                public static final int ENUM_ENTRY_FIRST = 0;
                /** Second entry */
                public static final int ENUM_ENTRY_LAST = 1;
                /** Intdef for an enum. */
                @Retention(RetentionPolicy.SOURCE)
                @IntDef(
                        prefix = {"ENUM_ENTRY_"},
                        value = {ENUM_ENTRY_FIRST, ENUM_ENTRY_LAST})
                public @interface EnumIntDef {}

                /**
                * Enum values must not be 0.
                */
                @EnumPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        defaultValue = ENUM_ENTRY_LAST,
                        intDef = EnumIntDef.class,
                        resolutionMechanism = @EnumResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
                """,
            expectedError =
                "The Protobuf enum value '0' is reserved for the default *_UNSPECIFIED case " +
                    "(https://google.aip.dev/126) and should not be used for any other enum " +
                    "value. Found in: ENUM_ENTRY_FIRST",
        )
    }

    @Test
    fun test_allowedZeroValue_compiles() {
        compiler.compileExpectSuccess(
            """
                // The intdef used for the policy values.
                /** First entry */
                public static final int AUTO_TIME_USER_CHOICE = 0;
                /** Second entry */
                public static final int AUTO_TIME_DISABLED = 1;
                /** Intdef for an enum. */
                @Retention(RetentionPolicy.SOURCE)
                @IntDef(
                        prefix = {"AUTO_TIME_"},
                        value = {AUTO_TIME_USER_CHOICE, AUTO_TIME_DISABLED})
                public @interface AutoTimeValue {}

                /**
                * Enum values can be 0 if allowed.
                */
                @EnumPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        defaultValue = AUTO_TIME_DISABLED,
                        intDef = AutoTimeValue.class,
                        resolutionMechanism = @EnumResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> AUTO_TIME =
                    new SimplePolicyIdentifier<>("AUTO_TIME");
            """
        )
    }

    @Test
    fun test_missingResolutionMechanism_failsToCompile() {
        compiler.compileExpectError(
            """
                // The intdef used for the policy values.
                /** First entry */
                public static final int ENUM_ENTRY_1 = 1;
                /** Second entry */
                public static final int ENUM_ENTRY_2 = 2;
                /** Intdef for an enum. */
                @Retention(RetentionPolicy.SOURCE)
                @IntDef(
                        prefix = {"ENUM_ENTRY_"},
                        value = {ENUM_ENTRY_1, ENUM_ENTRY_2})
                public @interface EnumIntDef {}

                /**
                * ResolutionMechanism can not be empty.
                */
                @EnumPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        defaultValue = ENUM_ENTRY_2,
                        intDef = EnumIntDef.class,
                        resolutionMechanism = @EnumResolutionMechanism()
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "In @EnumResolutionMechanism, a resolution mechanism must be set.",
        )
    }

    @Test
    fun test_twoResolutionMechanisms_failsToCompile() {
        compiler.compileExpectError(
            """
                // The intdef used for the policy values.
                /** First entry */
                public static final int ENUM_ENTRY_1 = 1;
                /** Second entry */
                public static final int ENUM_ENTRY_2 = 2;
                /** Intdef for an enum. */
                @Retention(RetentionPolicy.SOURCE)
                @IntDef(
                        prefix = {"ENUM_ENTRY_"},
                        value = {ENUM_ENTRY_1, ENUM_ENTRY_2})
                public @interface EnumIntDef {}

                /**
                * ResolutionMechanism can not be empty.
                */
                @EnumPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        defaultValue = ENUM_ENTRY_2,
                        intDef = EnumIntDef.class,
                        resolutionMechanism = @EnumResolutionMechanism(
                        custom=true,
                            mostRestrictive={
                                ENUM_ENTRY_1,
                                ENUM_ENTRY_2,
                            }
                        )
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError =
                "In @EnumResolutionMechanism, a single resolution mechanism can be selected.",
        )
    }

    @Test
    fun test_mostRestrictiveResolutionMechanism_duplicates_failsToCompile() {
        compiler.compileExpectError(
            """
                // The intdef used for the policy values.
                /** First entry */
                public static final int ENUM_ENTRY_FIRST = 1;
                /** Second entry */
                public static final int ENUM_ENTRY_LAST = 2;
                /** Intdef for an enum. */
                @Retention(RetentionPolicy.SOURCE)
                @IntDef(
                        prefix = {"ENUM_ENTRY_"},
                        value = {ENUM_ENTRY_FIRST, ENUM_ENTRY_LAST})
                public @interface EnumIntDef {}

                /**
                * MostRestrictive ResolutionMechanism can not contain duplicates.
                */
                @EnumPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        defaultValue = ENUM_ENTRY_FIRST,
                        intDef = EnumIntDef.class,
                        resolutionMechanism = @EnumResolutionMechanism(mostRestrictive={
                            ENUM_ENTRY_FIRST,
                            ENUM_ENTRY_FIRST,
                            ENUM_ENTRY_FIRST,
                            ENUM_ENTRY_LAST,
                        })
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "mostRestrictive contains duplicate values: ENUM_ENTRY_FIRST",
        )
    }

    @Test
    fun test_mostRestrictiveResolutionMechanism_unexpectedValues_failsToCompile() {
        compiler.compileExpectError(
            """
                // The intdef used for the policy values.
                /** First entry */
                public static final int ENUM_ENTRY_FIRST = 1;
                /** Second entry */
                public static final int ENUM_ENTRY_LAST = 2;
                /** Intdef for an enum. */
                @Retention(RetentionPolicy.SOURCE)
                @IntDef(
                        prefix = {"ENUM_ENTRY_"},
                        value = {ENUM_ENTRY_FIRST, ENUM_ENTRY_LAST})
                public @interface EnumIntDef {}

                /**
                * MostRestrictive ResolutionMechanism must contain all values.
                */
                @EnumPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        defaultValue = ENUM_ENTRY_FIRST,
                        intDef = EnumIntDef.class,
                        resolutionMechanism = @EnumResolutionMechanism(mostRestrictive={
                            ENUM_ENTRY_FIRST,
                            5,
                            ENUM_ENTRY_LAST,
                            9,
                        })
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "mostRestrictive contains unexpected values: 5,9",
        )
    }

    @Test
    fun test_mostRestrictiveResolutionMechanism_missingValues_failsToCompile() {
        compiler.compileExpectError(
            """
                // The intdef used for the policy values.
                /** First entry */
                public static final int ENUM_ENTRY_FIRST = 1;
                /** Second entry */
                public static final int ENUM_ENTRY_LAST = 2;
                /** Intdef for an enum. */
                @Retention(RetentionPolicy.SOURCE)
                @IntDef(
                        prefix = {"ENUM_ENTRY_"},
                        value = {ENUM_ENTRY_FIRST, ENUM_ENTRY_LAST})
                public @interface EnumIntDef {}

                /**
                * MostRestrictive ResolutionMechanism must contain all values.
                */
                @EnumPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        defaultValue = ENUM_ENTRY_FIRST,
                        intDef = EnumIntDef.class,
                        resolutionMechanism = @EnumResolutionMechanism(mostRestrictive={
                            ENUM_ENTRY_FIRST,
                        })
                )
                public static final PolicyIdentifier<Integer> POLICY_KEY =
                    new SimplePolicyIdentifier<>("POLICY_KEY");
            """,
            expectedError = "mostRestrictive must also contain: ENUM_ENTRY_LAST",
        )
    }

    @Test
    fun test_mostRestrictiveEnumPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    // The intdef used for the policy values.
                    /** First entry */
                    public static final int ENUM_ENTRY_1 = 1;
                    /** Intdef for an enum. */
                    @Retention(RetentionPolicy.SOURCE)
                    @IntDef(
                            prefix = {"ENUM_ENTRY_"},
                            value = {ENUM_ENTRY_1})
                    public @interface SimpleEnumPolicyEnum {}

                    /** Enum policy with mostRestrictive resolution mechanism. */
                    @EnumPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_DEVICE },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            defaultValue = ENUM_ENTRY_1,
                            intDef = SimpleEnumPolicyEnum.class,
                            resolutionMechanism = @EnumResolutionMechanism(
                                    mostRestrictive = {ENUM_ENTRY_1})
                    )
                    public static final PolicyIdentifier<Integer> MOST_RESTRICTIVE_ENUM_POLICY =
                            new SimplePolicyIdentifier<>("MOST_RESTRICTIVE_ENUM_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "MOST_RESTRICTIVE_ENUM_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "Integer"
                    package_name: "java.lang"
                  }
                  documentation: "Enum policy with mostRestrictive resolution mechanism."
                  type_specific_metadata {
                    enum_metadata {
                      default_value: 1
                      int_def_name: "android.app.admin.PolicyIdentifier.SimpleEnumPolicyEnum"
                      documentation: "Intdef for an enum. "
                      values {
                        field_name {
                          field_name: "ENUM_ENTRY_1"
                          class_name: "PolicyIdentifier"
                          package_name: "android.app.admin"
                        }
                        int_value: 1
                        documentation: "First entry"
                      }
                      resolution_mechanism {
                        most_restrictive {
                          most_to_least_restrictive: 1
                        }
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_DEVICE
                  affected_resource: RESOURCE_DEVICE_WIDE
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    @Test
    fun test_notCoexistentEnumPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    // The intdef used for the policy values.
                    /** First entry */
                    public static final int ENUM_ENTRY_1 = 1;
                    /** Intdef for an enum. */
                    @Retention(RetentionPolicy.SOURCE)
                    @IntDef(
                            prefix = {"ENUM_ENTRY_"},
                            value = {ENUM_ENTRY_1})
                    public @interface SimpleEnumPolicyEnum {}

                    /** Enum policy with notCoexistent resolution mechanism. */
                    @EnumPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_DEVICE },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            defaultValue = ENUM_ENTRY_1,
                            intDef = SimpleEnumPolicyEnum.class,
                            resolutionMechanism = @EnumResolutionMechanism(notCoexistable = true)
                    )
                    public static final PolicyIdentifier<Integer> NOT_COEXISTANT_ENUM_POLICY =
                            new SimplePolicyIdentifier<>("NOT_COEXISTANT_ENUM_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "NOT_COEXISTANT_ENUM_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "Integer"
                    package_name: "java.lang"
                  }
                  documentation: "Enum policy with notCoexistent resolution mechanism."
                  type_specific_metadata {
                    enum_metadata {
                      default_value: 1
                      int_def_name: "android.app.admin.PolicyIdentifier.SimpleEnumPolicyEnum"
                      documentation: "Intdef for an enum. "
                      values {
                        field_name {
                          field_name: "ENUM_ENTRY_1"
                          class_name: "PolicyIdentifier"
                          package_name: "android.app.admin"
                        }
                        int_value: 1
                        documentation: "First entry"
                      }
                      resolution_mechanism {
                        not_coexistable: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_DEVICE
                  affected_resource: RESOURCE_DEVICE_WIDE
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parsePolicyMetadataList())
    }

    private fun CharSequence.parsePolicyMetadataList() =
        TextFormat.parse(this, PolicyMetadataList::class.java).policyMetadataList
}
