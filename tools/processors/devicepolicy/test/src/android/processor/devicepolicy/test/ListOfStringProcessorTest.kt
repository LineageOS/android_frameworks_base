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
import org.junit.Test

class ListOfStringProcessorTest {

    private val compiler = PolicyIdentifierCompiler()

    companion object {
        const val ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET =
            PolicyIdentifierCompiler.ALLOWED_ROLES_AND_DPC_TYPES_SNIPPET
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
                    new PolicyIdentifier<>("POLICY_KEY");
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
                    new PolicyIdentifier<>("POLICY_KEY");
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
                            new PolicyIdentifier<>("POLICY_KEY");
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
                            new PolicyIdentifier<>("POLICY_KEY");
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
                            new PolicyIdentifier<>("POLICY_KEY");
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
                            new PolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getMaxListLength()

        assertThat(generatedMaxListLength).isEqualTo(10000)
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
                            new PolicyIdentifier<>("POLICY_KEY");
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
                            new PolicyIdentifier<>("POLICY_KEY");
                    """
                )
                .getStringMetadata()

        assertThat(generatedStringMetadata?.pureWhitespaceAllowed).isFalse()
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
}
