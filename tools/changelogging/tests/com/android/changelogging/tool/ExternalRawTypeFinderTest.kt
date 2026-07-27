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

package com.android.changelogging.tool

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test

class ExternalRawTypeFinderTest : TestBase() {

    @After
    fun tearDown() {
        cleanUpTestEnvironment()
    }

    @Test
    fun findExternalTypesRecursively() {
        val internalCode =
            """
            package com.example;
            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import com.external.ExternalA;

            @TrackedType
            class Input {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                ExternalA mFieldA;
            }
        """

        val externalA =
            """
            package com.external;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import com.external.ExternalB;

            @TrackedType
            class ExternalA {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_0)
                ExternalB mFieldB;
            }
            """

        val externalB =
            """
            package com.external;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;

            @TrackedType
            class ExternalB {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_1)
                int mFieldInt;
            }
            """

        val expectedTypes =
            listOf(
                RawType(
                    "com.external.ExternalA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldName = "mFieldB",
                                fieldTypeFqn = "com.external.ExternalB",
                                isNested = true,
                                nullable = true,
                                proto = listOf("0L"),
                            )
                        ),
                ),
                RawType(
                    "com.external.ExternalB",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldName = "mFieldInt",
                                fieldTypeFqn = "int",
                                proto = listOf("1L"),
                            )
                        ),
                ),
            )

        check(internalCode, listOf(externalA, externalB), expectedTypes)
    }

    @Test
    fun findExternalParentType() {
        val internalCode =
            """
            package com.example;

            import android.annotation.TrackedType;
            import com.external.ExternalParent;

            @TrackedType
            class Input extends ExternalParent {}
        """

        val externalCode =
            listOf(
                """
            package com.external;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;

            @TrackedType
            class ExternalParent {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_0)
                int mParentField;
            }
        """
            )

        val expectedType =
            RawType(
                "com.external.ExternalParent",
                fields =
                    listOf(
                        RawType.Field(
                            fieldName = "mParentField",
                            fieldTypeFqn = "int",
                            proto = listOf("0L"),
                        )
                    ),
            )

        check(internalCode, externalCode, listOf(expectedType))
    }

    @Test
    fun circularDependency() {
        val internalCode =
            """
            package com.example;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import com.external.ExternalA;

            @TrackedType
            class Input {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                ExternalA mExternalA;
            }
        """

        val externalA =
            """
            package com.external;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import com.external.ExternalB;

            @TrackedType
            class ExternalA {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_0)
                ExternalB mFieldB;
            }
            """

        val externalB =
            """
            package com.external;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import com.external.ExternalA;

            @TrackedType
            class ExternalB {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_1)
                ExternalA mFieldA;
            }
            """

        val expectedTypes =
            listOf(
                RawType(
                    "com.external.ExternalA",
                    fields =
                        listOf(
                            RawType.Field(
                                "mFieldB",
                                fieldTypeFqn = "com.external.ExternalB",
                                isNested = true,
                                nullable = true,
                                proto = listOf("0L"),
                            )
                        ),
                ),
                RawType(
                    "com.external.ExternalB",
                    fields =
                        listOf(
                            RawType.Field(
                                "mFieldA",
                                fieldTypeFqn = "com.external.ExternalA",
                                isNested = true,
                                nullable = true,
                                proto = listOf("1L"),
                            )
                        ),
                ),
            )

        check(internalCode, listOf(externalA, externalB), expectedTypes)
    }

    @Test
    fun doNotFindExternalTypeWithoutAnnotations() {
        val internalCode =
            """
            package com.example;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import com.external.Untracked;

            @TrackedType
            class Input {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                Untracked mUntracked;
            }
        """

        val externalCode =
            listOf(
                """
            package com.external;

            // No @TrackedType and @TrackedField annotations
            class Untracked {
                int mField;
            }
        """
            )

        val expectedTypes = emptyList<RawType>()

        check(internalCode, externalCode, expectedTypes)
    }

    @Test
    fun findExternalTypeWithoutAnnotationsIfHardcodedFallbackIsAvailable() {
        val internalCode =
            """
            package com.example;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;

            @TrackedType
            class Input {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                android.graphics.Rect mRect;

                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                android.graphics.Point mPoint;

                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                android.graphics.Insets mInsets;
            }
        """

        val externalInsets =
            """
            package android.graphics;

            // No @TrackedType or @TrackedField annotations
            public class Insets {
            }
            """

        val externalPoint =
            """
            package android.graphics;

            // No @TrackedType or @TrackedField annotations
            public class Point {
            }
            """

        val externalRect =
            """
            package android.graphics;

            // No @TrackedType or @TrackedField annotations
            public class Rect {
            }
        """

        val expectedTypes =
            listOf(
                RawType("android.graphics.Insets"),
                RawType(
                    "android.graphics.Point",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "x",
                                proto =
                                    listOf(
                                        "com.android.internal.tracing.winscope.protos.Point.PointProto.X"
                                    ),
                            ),
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "y",
                                proto =
                                    listOf(
                                        "com.android.internal.tracing.winscope.protos.Point.PointProto.Y"
                                    ),
                            ),
                        ),
                ),
                RawType(
                    "android.graphics.Rect",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "left",
                                proto =
                                    listOf(
                                        "com.android.internal.tracing.winscope.protos.Rect.RectProto.LEFT"
                                    ),
                            ),
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "top",
                                proto =
                                    listOf(
                                        "com.android.internal.tracing.winscope.protos.Rect.RectProto.TOP"
                                    ),
                            ),
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "right",
                                proto =
                                    listOf(
                                        "com.android.internal.tracing.winscope.protos.Rect.RectProto.RIGHT"
                                    ),
                            ),
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "bottom",
                                proto =
                                    listOf(
                                        "com.android.internal.tracing.winscope.protos.Rect.RectProto.BOTTOM"
                                    ),
                            ),
                        ),
                ),
            )

        check(internalCode, listOf(externalInsets, externalPoint, externalRect), expectedTypes)
    }

    @Test
    fun preferActualTypeOverHardcodedFallback() {
        val internalCode =
            """
            package com.example;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import android.graphics.Insets;

            @TrackedType
            class Internal {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                Insets mRect;
            }
        """

        val externalCode =
            listOf(
                """
            package android.graphics;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;

            @TrackedType
            public class Insets {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_0)
                public int left;
            }
        """
            )

        val expectedTypes =
            listOf(
                RawType(
                    "android.graphics.Insets",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "left",
                                proto = listOf("0L"),
                            )
                        ),
                )
            )

        check(internalCode, externalCode, expectedTypes)
    }

    @Test
    fun findExternalTypeWithTransform() {
        val internalCode =
            """
            package com.example;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;
            import com.external.ExternalWithTransform;

            @TrackedType
            class Input {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                ExternalWithTransform mField;
            }
        """

        val externalCode =
            listOf(
                """
            package com.external;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;

            @TrackedType
            public class ExternalWithTransform {
                @TrackedField(
                    proto = android.protos.WindowStateProto.SIMPLE_FIELD_0,
                    transform = android.annotation.TrackedField.Transform.IDENTITY_HASH
                )
                public Object mField;
            }
        """
            )

        val expectedTypes =
            listOf(
                RawType(
                    "com.external.ExternalWithTransform",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "java.lang.Object",
                                fieldName = "mField",
                                transform = TransformType.IDENTITY_HASH_CODE,
                                isNested = false,
                                nullable = true,
                                proto = listOf("0L"),
                            )
                        ),
                )
            )

        check(internalCode, externalCode, expectedTypes)
    }

    private fun check(
        internalCode: String,
        externalCode: List<String> = emptyList(),
        expectedTypes: List<RawType>,
    ) {
        val uutPsi = setUpTestEnvironment(internalCode, externalCode)
        val internalFinder = InternalRawTypeFinder()
        val inputTypes = internalFinder.find(uutPsi)
        val externalFinder = ExternalRawTypeFinder(uutPsi.project)
        val actualTypes = externalFinder.find(inputTypes)
        assertThat(actualTypes).containsExactlyElementsIn(expectedTypes)
    }
}
