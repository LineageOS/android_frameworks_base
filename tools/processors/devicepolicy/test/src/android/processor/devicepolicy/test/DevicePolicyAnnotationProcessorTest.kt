/*
 * Copyright (C) 2025 The Android Open Source Project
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
import com.google.common.base.Charsets
import com.google.common.io.Resources
import com.google.common.truth.extensions.proto.ProtoTruth.assertThat
import com.google.protobuf.Message
import com.google.protobuf.TextFormat
import com.google.testing.compile.CompilationSubject.assertThat
import com.google.testing.compile.JavaFileObjects
import java.io.IOException
import kotlin.reflect.KClass
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Test

class DevicePolicyAnnotationProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    private companion object {
        const val RESOURCE_ROOT = "test/resources/android/processor/devicepolicy/test"

        const val POLICY_IDENTIFIER_JAVA = "$RESOURCE_ROOT/TestPolicyIdentifier.java"
        const val POLICY_IDENTIFIER_LOCATION = "android/app/admin/PolicyIdentifier"
        const val POLICY_IDENTIFIER_TEXTPROTO = "$RESOURCE_ROOT/ExpectedPolicyIdentifier.textproto"

        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET

        // A set of source files required to compile `POLICY_IDENTIFIER_JAVA`
        val REQUIRED_SOURCE_FILES = setOf("android/annotation/IntDef.java")

        val IMPORTS =
            """
                    import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
                    import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

                    import android.processor.devicepolicy.AllowedDpcTypes;
                    import android.processor.devicepolicy.AllowedRoles;
                    import android.processor.devicepolicy.IntegerPolicyDefinition;
                    import android.processor.devicepolicy.IntegerResolutionMechanism;
                    import android.processor.devicepolicy.PolicyDefinition;
                    import android.app.admin.PolicyIdentifier;
                    import android.app.admin.PolicyIdentifier.SimplePolicyIdentifier;
        """

        fun loadTextResource(path: String): String {
            try {
                val url = Resources.getResource(path)
                assertNotNull(String.format("Resource file not found: %s", path), url)
                return Resources.toString(url, Charsets.UTF_8)
            } catch (e: IOException) {
                fail(e.message)
                return ""
            }
        }
    }

    @Test
    fun test_other_class_failsToCompile() {
        val otherClass =
            JavaFileObjects.forSourceLines(
                "android.app.admin.OtherClass",
                """
                    package android.app.admin;

                    $IMPORTS

                    public final class OtherClass {
                        public OtherClass(String id) {}

                        /**
                        * Policies can only be defined in PolicyIdentifier.
                        */
                        @IntegerPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { 1 },
                                        affectedResource = 1,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                        )
                        public static final PolicyIdentifier<Integer> LOST_POLICY =
                            new SimplePolicyIdentifier<>("LOST_POLICY");
                    }
                """
                    .trimIndent(),
            )
        val policyIdentifier =
            JavaFileObjects.forSourceString(
                POLICY_IDENTIFIER_LOCATION,
                loadTextResource(POLICY_IDENTIFIER_JAVA),
            )

        compiler.compileExpectError(
            otherClass,
            policyIdentifier,
            expectedError =
                "@PolicyDefinition can only be applied to fields in " +
                    "android.app.admin.PolicyIdentifier<T> or classes in " +
                    "android.app.admin.policy.*, it was applied to a field " +
                    "in android.app.admin.OtherClass (package: android.app.admin)",
        )
    }

    @Test
    fun test_policiesNamespace_compilesSuccessfully() {
        val policiesClass =
            JavaFileObjects.forSourceLines(
                "android.app.admin.policy.SomeGroup",
                """
                    package android.app.admin.policy;

                    $IMPORTS

                    public final class SomeGroup {
                        /**
                        * Policies can be defined in android.app.admin.policy.*
                        */
                        @IntegerPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { 1 },
                                        affectedResource = 1,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                        )
                        public static final PolicyIdentifier<Integer> TEST_POLICY =
                            new SimplePolicyIdentifier<>("TEST_POLICY");
                    }
                """
                    .trimIndent(),
            )
        val policyIdentifier =
            JavaFileObjects.forSourceString(
                POLICY_IDENTIFIER_LOCATION,
                loadTextResource(POLICY_IDENTIFIER_JAVA),
            )
        val requiredSources =
            REQUIRED_SOURCE_FILES.map { JavaFileObjects.forResource(it) }.toTypedArray()

        val generatedProto =
            compiler.compileExpectSuccess(policiesClass, policyIdentifier, *requiredSources)

        assertNotNull(generatedProto)
    }

    @Test
    fun test_duplicatePolicyNameInDifferentClasses_failsToCompile() {
        val classA =
            compiler.buildPolicyIdentifier(
                """
                    /**
                     * Policy in ClassA
                     */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 1,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> MY_POLICY =
                        new SimplePolicyIdentifier<>("MY_POLICY");
                """,
                packageName = "android.app.admin.policy",
                className = "ClassA",
            )
        val classB =
            compiler.buildPolicyIdentifier(
                """
                    /**
                     * Policy in ClassB
                     */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 1,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> MY_POLICY =
                        new SimplePolicyIdentifier<>("MY_POLICY");
                """,
                packageName = "android.app.admin.policy",
                className = "ClassB",
            )
        val policyIdentifier =
            JavaFileObjects.forSourceString(
                POLICY_IDENTIFIER_LOCATION,
                loadTextResource(POLICY_IDENTIFIER_JAVA),
            )
        val requiredSources =
            REQUIRED_SOURCE_FILES.map { JavaFileObjects.forResource(it) }.toTypedArray()

        compiler.compileExpectError(
            classA,
            classB,
            policyIdentifier,
            *requiredSources,
            expectedError =
                "Duplicate policy names found: android.app.admin.policy.ClassA.MY_POLICY, " +
                    "android.app.admin.policy.ClassB.MY_POLICY",
        )
    }

    @Test
    fun test_invalidType_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Type of metadata and identifier must match.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_DEVICE },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Boolean> INVALID_TYPE =
                    new SimplePolicyIdentifier<>("INVALID_TYPE");
            """,
            expectedError =
                "@IntegerPolicyDefinition can only be applied to policies of type java.lang.Integer",
        )
    }

    @Test
    fun test_directPolicyDefinition_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Don't use @PolicyDefinition
                */
                @PolicyDefinition(
                        allowedScopes = { POLICY_SCOPE_DEVICE },
                        affectedResource = RESOURCE_DEVICE_WIDE,
                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                )
                public static final PolicyIdentifier<Integer> INVALID_ANNOTATION =
                    new SimplePolicyIdentifier<>("INVALID_ANNOTATION");
            """,
            expectedError =
                "@PolicyDefinition can not be applied to any element, use a type-specific annotation such as @EnumPolicyDefinition instead",
        )
    }

    @Test
    fun test_missingDocumentation_failsToCompile() {
        compiler.compileExpectError(
            """
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_DEVICE },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> MISSING_DOCS =
                    new SimplePolicyIdentifier<>("MISSING_DOCS");
            """,
            expectedError = "Missing JavaDoc",
        )
    }

    @Test
    fun test_emptyScope_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Empty allowedScopes should fail.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = {},
                                affectedResource = RESOURCE_PER_USER,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> EMPTY_SCOPE_POLICY =
                    new SimplePolicyIdentifier<>("EMPTY_SCOPE");
            """,
            expectedError = "allowedScopes must not be empty",
        )
    }

    @Test
    fun test_invalidScopeValue_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Invalid scope should fail.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { 100 },
                                affectedResource = RESOURCE_PER_USER,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> EMPTY_SCOPE_POLICY =
                    new SimplePolicyIdentifier<>("INVALID_SCOPE");
            """,
            expectedError = "allowedScopes contains an unknown value",
        )
    }

    @Test
    fun test_undefinedScope_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Unspecified (0) scope should fail.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { 0 },
                                affectedResource = RESOURCE_PER_USER,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> UNDEFINED_SCOPE =
                    new SimplePolicyIdentifier<>("UNDEFINED_SCOPE");
            """,
            expectedError = "allowedScopes contains an unknown value",
        )
    }

    @Test
    fun test_invalidAffectedResource_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Invalid resource should fail.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = 100,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> INVALID_AFFECTED_RESOURCE_POLICY =
                    new SimplePolicyIdentifier<>("INVALID_AFFECTED_RESOURCE");
            """,
            expectedError = "affectedResource is set to an unknown value",
        )
    }

    @Test
    fun test_undefinedAffectedResource_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Unspecified (0) resource should fail.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = 0,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> UNSPECIFIED_AFFECTED_RESOURCE_POLICY =
                    new SimplePolicyIdentifier<>("UNSPECIFIED_AFFECTED_RESOURCE");
            """,
            expectedError = "affectedResource is set to an unknown value",
        )
    }

    @Test
    fun test_invalidCrossUserPermission_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * requiredCrossUserPermission only allows one of the 3 permissions.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                requiredCrossUserPermission = "my.custom.PERMISSION",
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> INVALID_PERMISSION =
                    new SimplePolicyIdentifier<>("INVALID_PERMISSION");
            """,
            expectedError = "requiredCrossUserPermission was set to",
        )
    }

    @Test
    fun test_streamlinedPolicyAnnotation_unequalDpcTypes_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * if either of deviceOwner and managedProfileOwnerOfOrganizationOwnedDevice is ALLOWED, then both of them should be allowed.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                allowedDpcTypes = @AllowedDpcTypes(
                                        deviceOwner = ALLOWED,
                                        managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                        managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                        fullUserProfileOwner = DISALLOWED
                                ),
                                allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> INVALID_DPC_TYPES =
                    new SimplePolicyIdentifier<>("INVALID_DPC_TYPES");
            """,
            expectedError =
                "For streamlined policy annotation, if either of deviceOwner and managedProfileOwnerOfOrganizationOwnedDevice is ALLOWED",
        )
    }

    @Test
    fun test_streamlinedPolicyAnnotation_unequalDpcTypes_allowedWithFullPermission() {
        compiler.compileExpectSuccess(
            """
                /**
                * unequal DPC types are allowed if requiredCrossUserPermission is MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                allowedDpcTypes = @AllowedDpcTypes(
                                        deviceOwner = ALLOWED,
                                        managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                        managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                        fullUserProfileOwner = DISALLOWED
                                ),
                                requiredCrossUserPermission = "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                                allowedRoles = @AllowedRoles(deviceController = DISALLOWED)
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> VALID_UNEQUAL_DPC_TYPES =
                    new SimplePolicyIdentifier<>("VALID_UNEQUAL_DPC_TYPES");
            """
        )
    }

    @Test
    fun test_applyOnFullUsersOnlyTrue_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                /**
                 * applyOnFullUsersOnly set to true.
                 */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET,
                                applyOnFullUsersOnly = true
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> FULL_USERS_ONLY_POLICY =
                    new SimplePolicyIdentifier<>("FULL_USERS_ONLY_POLICY");
            """
            )

        org.junit.Assert.assertTrue(generatedProto.policyMetadataList[0].applyOnFullUsersOnly)
    }

    @Test
    fun test_missingModifiers_failsToCompile() {
        compiler.compileExpectErrors(
            """
                /**
                * field must be public, static and final.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                private PolicyIdentifier<Integer> MISSING_MODIFIERS =
                    new SimplePolicyIdentifier<>("MISSING_MODIFIERS");
            """,
            expectedErrors =
                listOf("Field must be static", "Field must be public", "Field must be final"),
        )
    }

    @Test
    fun test_invalidInitializer_failsToCompile() {
        compiler.compileExpectError(
            """
                private static final String INVALID_INITIALIZER_KEY = "INVALID_INITIALIZER";
                /**
                * Initializer must use a literal String.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> INVALID_INITIALIZER =
                    new SimplePolicyIdentifier<>(INVALID_INITIALIZER_KEY);
            """,
            expectedError = "the argument to the constructor is not a literal",
        )
    }

    @Test
    fun test_wrongKey_failsToCompile() {
        compiler.compileExpectError(
            """
                /**
                * Initializer and keys must match.
                */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> INVALID_KEY_POLICY =
                    new SimplePolicyIdentifier<>("WRONG_KEY_POLICY");
            """,
            expectedError = "the argument to the constructor should be \"INVALID_KEY_POLICY\"",
        )
    }

    @Test
    fun test_flaggedPolicy_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy that is flagged. */
                    @FlaggedApi("my.flagged.api")
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> FLAGGED_POLICY =
                            new SimplePolicyIdentifier<>("FLAGGED_POLICY");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "FLAGGED_POLICY"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "Integer"
                    package_name: "java.lang"
                  }
                  documentation: "Test policy that is flagged."
                  type_specific_metadata {
                    integer_metadata {
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  feature_flag: "my.flagged.api"
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parseProto(PolicyMetadataList::class).policyMetadataList)
    }

    @Test
    fun test_deviceControllerRoleAllowed_generatesCorrectProto() {
        val generatedProto =
            compiler.compileExpectSuccess(
                """
                    /** Test policy verifying processing of DEVICE_CONTROLLER role allowed. */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = ALLOWED)
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> TEST_DEVICE_CONTROLLER_ROLE_ALLOWED =
                            new SimplePolicyIdentifier<>("TEST_DEVICE_CONTROLLER_ROLE_ALLOWED");
                """
            )

        val expectedProtoText =
            """
                policy_metadata {
                  identifier {
                    field_name: "TEST_DEVICE_CONTROLLER_ROLE_ALLOWED"
                    class_name: "PolicyIdentifier"
                    package_name: "android.app.admin"
                  }
                  type {
                    class_name: "Integer"
                    package_name: "java.lang"
                  }
                  documentation: "Test policy verifying processing of DEVICE_CONTROLLER role allowed."
                  type_specific_metadata {
                    integer_metadata {
                      resolution_mechanism {
                        custom: true
                      }
                    }
                  }
                  allowed_scopes: POLICY_SCOPE_USER
                  affected_resource: RESOURCE_DEVICE_WIDE
                  allowed_roles: ROLE_DEVICE_CONTROLLER
                  apply_on_full_users_only: false
                }
            """

        assertThat(generatedProto.policyMetadataList)
            .isEqualTo(expectedProtoText.parseProto(PolicyMetadataList::class).policyMetadataList)
    }

    // TODO: b/493550644 - Remove this test when the migration is complete.
    @Test
    fun test_legacyPolicyIdentifier_compilesSuccessfully() {
        val snippet =
            """
                /** Legacy form with PolicyIdentifier directly. */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> LEGACY_POLICY =
                        new PolicyIdentifier<>("LEGACY_POLICY");
            """
        val result = compiler.compileExpectSuccess(snippet)
        org.junit.Assert.assertEquals(1, result.policyMetadataCount)
        org.junit.Assert.assertEquals(
            "LEGACY_POLICY",
            result.getPolicyMetadata(0).identifier.fieldName,
        )
    }

    @Test
    fun test_qualifiedPolicyIdentifierSimplePolicyIdentifier_failsToCompile() {
        val snippet =
            """
                /** Qualified PolicyIdentifier.SimplePolicyIdentifier without direct import. */
                @IntegerPolicyDefinition(
                        base = @PolicyDefinition(
                                allowedScopes = { POLICY_SCOPE_USER },
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                        ),
                        resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                )
                public static final PolicyIdentifier<Integer> QUALIFIED_POLICY =
                        new PolicyIdentifier.SimplePolicyIdentifier<>("QUALIFIED_POLICY");
            """
        compiler.compileExpectError(
            snippet,
            expectedError = "found type PolicyIdentifier.SimplePolicyIdentifier<> instead",
        )
    }

    @Test
    fun test_canCollectGroupsOfNestedClasses_generatesCorrectProto() {
        val policiesClass =
            JavaFileObjects.forSourceLines(
                "android.app.admin.policy.SomeGroup",
                """
                package android.app.admin.policy;

                $IMPORTS

                /**
                 * Documenting the file in SomeGroup.
                 */
                public final class SomeGroup {
                    public static final int POLICY_SCOPE_USER = 1;
                    public static final int RESOURCE_DEVICE_WIDE = 1;

                    /**
                    * JavaDoc of the policy itself.
                    */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    allowedDpcTypes = @AllowedDpcTypes(
                                        deviceOwner = DISALLOWED,
                                        managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                        managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                        fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = ALLOWED)
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> FILE_TEST_POLICY =
                        new SimplePolicyIdentifier<>("FILE_TEST_POLICY");

                    /**
                    * Documenting the nested class.
                    */
                    public static final class NestedClass {
                        /**
                        * JavaDoc of the nested policy.
                        */
                        @IntegerPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { POLICY_SCOPE_USER },
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        allowedDpcTypes = @AllowedDpcTypes(
                                                deviceOwner = DISALLOWED,
                                                managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                                fullUserProfileOwner = DISALLOWED),
                                        allowedRoles = @AllowedRoles(deviceController = ALLOWED)
                                ),
                                resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                        )
                        public static final PolicyIdentifier<Integer> NESTED_POLICY =
                            new SimplePolicyIdentifier<>("NESTED_POLICY");
                    }
                }
                """
                    .trimIndent(),
            )
        val otherGroupClass =
            JavaFileObjects.forSourceLines(
                "android.app.admin.policy.OtherGroup",
                """
                package android.app.admin.policy;

                $IMPORTS

                /**
                 * Documenting the second file in OtherGroup.
                 */
                public final class OtherGroup {
                    public static final int POLICY_SCOPE_USER = 1;
                    public static final int RESOURCE_DEVICE_WIDE = 1;

                    /**
                    * JavaDoc of the other policy.
                    */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_USER },
                                    affectedResource = RESOURCE_DEVICE_WIDE,
                                    allowedDpcTypes = @AllowedDpcTypes(
                                        deviceOwner = DISALLOWED,
                                        managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                        managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                        fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = ALLOWED)
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> OTHER_FILE_TEST_POLICY =
                        new SimplePolicyIdentifier<>("OTHER_FILE_TEST_POLICY");
                }
                """
                    .trimIndent(),
            )
        val policyIdentifier =
            JavaFileObjects.forSourceString(
                POLICY_IDENTIFIER_LOCATION,
                loadTextResource(POLICY_IDENTIFIER_JAVA),
            )
        val requiredSources =
            REQUIRED_SOURCE_FILES.map { JavaFileObjects.forResource(it) }.toTypedArray()

        val outputProto =
            compiler.compileExpectSuccess(
                policiesClass,
                otherGroupClass,
                policyIdentifier,
                *requiredSources,
            )

        val expectedProtoText =
            """
                policy_groups {
                  class_name {
                    class_name: "SomeGroup.NestedClass"
                    package_name: "android.app.admin.policy"
                  }
                  documentation: "Documenting the nested class."
                }
                policy_groups {
                  class_name {
                    class_name: "SomeGroup"
                    package_name: "android.app.admin.policy"
                  }
                  documentation: "Documenting the file in SomeGroup."
                }
                policy_groups {
                  class_name {
                    class_name: "OtherGroup"
                    package_name: "android.app.admin.policy"
                  }
                  documentation: "Documenting the second file in OtherGroup."
                }
            """

        assertThat(outputProto.policyGroupsList)
            .containsExactlyElementsIn(
                expectedProtoText.parseProto(PolicyMetadataList::class).policyGroupsList
            )
    }

    @Test
    fun test_loginScreenScopeWithResourcePerUser_failsToCompile() {
        val policyWithCombination =
            JavaFileObjects.forSourceLines(
                "android.app.admin.policy.SomeGroup",
                """
                package android.app.admin.policy;

                $IMPORTS

                public final class SomeGroup {
                    public static final int POLICY_SCOPE_LOGIN_SCREEN = 4;
                    public static final int RESOURCE_PER_USER = 2;

                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { POLICY_SCOPE_LOGIN_SCREEN },
                                    affectedResource = RESOURCE_PER_USER,
                                    allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                                    allowedRoles = @AllowedRoles(deviceController = ALLOWED)
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> TEST_POLICY =
                        new SimplePolicyIdentifier<>("TEST_POLICY");
                }
                """
                    .trimIndent(),
            )
        val policyIdentifier =
            JavaFileObjects.forSourceString(
                POLICY_IDENTIFIER_LOCATION,
                loadTextResource(POLICY_IDENTIFIER_JAVA),
            )
        val requiredSources =
            REQUIRED_SOURCE_FILES.map { JavaFileObjects.forResource(it) }.toTypedArray()

        compiler.compileExpectError(
            policyWithCombination,
            policyIdentifier,
            *requiredSources,
            expectedError =
                "Policies scoped to POLICY_SCOPE_LOGIN_SCREEN must affect device-wide " +
                    "resources (RESOURCE_DEVICE_WIDE).",
        )
    }

    @Test
    fun test_nestedClasses_generatesOnlyOneOutputFile() {
        val policiesClass =
            JavaFileObjects.forSourceLines(
                "android.app.admin.policy.SomeGroup",
                """
                package android.app.admin.policy;

                $IMPORTS

                /** javadoc */
                public final class SomeGroup {
                    /** javadoc */
                    @IntegerPolicyDefinition(
                            base = @PolicyDefinition(
                                    allowedScopes = { 1 },
                                    affectedResource = 2,
                                    $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                            ),
                            resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                    )
                    public static final PolicyIdentifier<Integer> FILE_TEST_POLICY =
                        new SimplePolicyIdentifier<>("FILE_TEST_POLICY");

                    /** javadoc */
                    public static final class NestedClass {
                        /** javadoc */
                        @IntegerPolicyDefinition(
                                base = @PolicyDefinition(
                                        allowedScopes = { 1 },
                                        affectedResource = 2,
                                        $ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
                                ),
                                resolutionMechanism = @IntegerResolutionMechanism(custom = true)
                        )
                        public static final PolicyIdentifier<Integer> NESTED_POLICY =
                            new SimplePolicyIdentifier<>("NESTED_POLICY");
                    }
                }
                """
                    .trimIndent(),
            )
        val policyIdentifier =
            JavaFileObjects.forSourceString(
                POLICY_IDENTIFIER_LOCATION,
                loadTextResource(POLICY_IDENTIFIER_JAVA),
            )
        val requiredSources =
            REQUIRED_SOURCE_FILES.map { JavaFileObjects.forResource(it) }.toTypedArray()

        val (compilation, _) =
            compiler.compileExpectSuccessGetCompilation(
                policiesClass,
                policyIdentifier,
                *requiredSources,
            )

        assertThat(compilation).generatedSourceFile("android.app.admin.metadata.SomeGroupPolicies")

        val generatedInputs = compilation.generatedSourceFiles().map { it.toUri().path }
        val hasNestedClassPolicies = generatedInputs.any {
            it.endsWith("android/app/admin/metadata/SomeGroup_NestedClassPolicies.java")
        }
        org.junit.Assert.assertFalse(
            "Should not generate policies file for nested class",
            hasNestedClassPolicies,
        )
    }

    private fun <T : Message> CharSequence.parseProto(kClass: KClass<T>) =
        TextFormat.parse(this, kClass.java)
}
