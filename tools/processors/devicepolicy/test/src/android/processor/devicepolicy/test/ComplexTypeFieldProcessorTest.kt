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
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ComplexTypeFieldProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    @Test
    fun test_stringFieldWithValidation_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Validated complex policy payload */
                    @ComplexTypePolicyValue
                    public static final class ValidatedPayload {
                        /** Very important description */
                        @StringField(
                                validation = @StringValidation(
                                        emptyStringAllowed = true,
                                        unprintableCharactersAllowed = true,
                                        pureWhitespaceAllowed = true,
                                        unstrippedStringAllowed = true,
                                        maxLength = 100
                                )
                        )
                        private String mDescription;

                        public ValidatedPayload(String description) { this.mDescription = description; }
                        public String getDescription() { return mDescription; }
                    }

                    /** Validated complex policy */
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
                    public static final PolicyIdentifier<ValidatedPayload> VALIDATED_COMPLEX_POLICY =
                            new PolicyIdentifier<>("VALIDATED_COMPLEX_POLICY");
                """
            )

        val expectedProtoText =
            """
                complex_types {
                  name {
                    class_name: "PolicyIdentifier.ValidatedPayload"
                    package_name: "android.app.admin"
                  }
                  documentation: "Validated complex policy payload"
                  fields {
                    field_name: "description"
                    documentation: "Very important description"
                    string_field {
                      validation {
                        empty_string_allowed: true
                        unprintable_characters_allowed: true
                        pure_whitespace_allowed: true
                        unstripped_string_allowed: true
                        max_length: 100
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

        assertThat(generatedProto)
            .comparingExpectedFieldsOnly()
            .ignoringRepeatedFieldOrder()
            .isEqualTo(expectedProto)
    }

    @Test
    fun test_missingAnnotatedField_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Simple payload */
                @ComplexTypePolicyValue
                public static final class SimplePayload {
                    /** The name */
                    private String mName;
                }

                /** Invalid policy */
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
                public static final PolicyIdentifier<SimplePayload> INVALID_POLICY =
                        new PolicyIdentifier<>("INVALID_POLICY");
            """,
            expectedError = "Unrecognized field",
        )
    }

    @Test
    fun test_missingFieldJavadoc_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Undocumented field payload */
                @ComplexTypePolicyValue
                public static final class UndocumentedFieldPayload {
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
                public static final PolicyIdentifier<UndocumentedFieldPayload> INVALID_POLICY =
                        new PolicyIdentifier<>("INVALID_POLICY");
            """,
            expectedError = "Missing JavaDoc for field mName.",
        )
    }

    @Test
    fun test_missingClassJavadoc_failsToCompile() {
        compiler.compileExpectError(
            """
                @ComplexTypePolicyValue
                public static final class UndocumentedClassPayload {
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
                public static final PolicyIdentifier<UndocumentedClassPayload> INVALID_POLICY =
                        new PolicyIdentifier<>("INVALID_POLICY");
            """,
            expectedError = "Missing JavaDoc for complex policy type UndocumentedClassPayload.",
        )
    }

    @Test
    fun test_nonStringFieldAnnotatedWithStringField_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Non string payload */
                @ComplexTypePolicyValue
                public static final class NonStringPayload {
                    /** The count */
                    @StringField
                    private int mCount;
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
                public static final PolicyIdentifier<NonStringPayload> INVALID_POLICY =
                        new PolicyIdentifier<>("INVALID_POLICY");
            """,
            expectedError =
                "is annotated with @StringField, but its type is int instead of java.lang.String.",
        )
    }

    @Test
    fun test_invalidFieldNameFormat_failsToCompile() {
        compiler.compileExpectError(
            """
                /** Invalid field name payload */
                @ComplexTypePolicyValue
                public static final class InvalidFieldNamePayload {
                    /** Description without m prefix */
                    @StringField
                    private String description;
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
                public static final PolicyIdentifier<InvalidFieldNamePayload> INVALID_POLICY =
                        new PolicyIdentifier<>("INVALID_POLICY");
            """,
            expectedError = "must follow the Android member field naming convention",
        )
    }

    @Test
    fun test_fieldNamePrefixStripping_correctlyFormatsSnakeCase() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Prefix test payload */
                    @ComplexTypePolicyValue
                    public static final class PrefixPayload {
                        /** Location field with m prefix */
                        @StringField
                        private String mLocation;

                        /** Min value field with m prefix */
                        @StringField
                        private String mMin;

                        public PrefixPayload(String mLocation, String mMin) {
                            this.mLocation = mLocation;
                            this.mMin = mMin;
                        }
                    }

                    /** Prefix policy */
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
                    public static final PolicyIdentifier<PrefixPayload> PREFIX_POLICY =
                            new PolicyIdentifier<>("PREFIX_POLICY");
                """
            )

        val expectedProtoText =
            """
                complex_types {
                  name {
                    class_name: "PolicyIdentifier.PrefixPayload"
                    package_name: "android.app.admin"
                  }
                  documentation: "Prefix test payload"
                  fields {
                    field_name: "location"
                    documentation: "Location field with m prefix"
                    string_field {
                      validation {
                        empty_string_allowed: false
                        unprintable_characters_allowed: false
                        pure_whitespace_allowed: false
                        unstripped_string_allowed: false
                      }
                    }
                  }
                  fields {
                    field_name: "min"
                    documentation: "Min value field with m prefix"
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

        assertThat(generatedProto)
            .comparingExpectedFieldsOnly()
            .ignoringRepeatedFieldOrder()
            .isEqualTo(expectedProto)
    }
}
