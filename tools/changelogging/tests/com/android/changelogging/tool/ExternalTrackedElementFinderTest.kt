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

class ExternalTrackedElementFinderTest : TestBase() {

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
            listOf(TrackedType("com.external.ExternalA"), TrackedType("com.external.ExternalB"))

        val expectedFields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.external.ExternalA",
                    fieldName = "mFieldB",
                    fieldTypeFqn = "com.external.ExternalB",
                    isNested = true,
                    nullable = true,
                    proto = listOf("0L"),
                ),
                TrackedField(
                    containingClassFqn = "com.external.ExternalB",
                    fieldName = "mFieldInt",
                    fieldTypeFqn = "int",
                    proto = listOf("1L"),
                ),
            )

        check(internalCode, listOf(externalA, externalB), expectedTypes, expectedFields)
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

        val expectedType = TrackedType("com.external.ExternalParent")
        val expectedField =
            TrackedField(
                containingClassFqn = "com.external.ExternalParent",
                fieldName = "mParentField",
                fieldTypeFqn = "int",
                proto = listOf("0L"),
            )

        check(internalCode, externalCode, listOf(expectedType), listOf(expectedField))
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
            listOf(TrackedType("com.external.ExternalA"), TrackedType("com.external.ExternalB"))

        val expectedFields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.external.ExternalA",
                    "mFieldB",
                    fieldTypeFqn = "com.external.ExternalB",
                    isNested = true,
                    nullable = true,
                    proto = listOf("0L"),
                ),
                TrackedField(
                    containingClassFqn = "com.external.ExternalB",
                    "mFieldA",
                    fieldTypeFqn = "com.external.ExternalA",
                    isNested = true,
                    nullable = true,
                    proto = listOf("1L"),
                ),
            )

        check(internalCode, listOf(externalA, externalB), expectedTypes, expectedFields)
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

        val expectedTypes = emptyList<TrackedType>()
        val expectedFields = emptyList<TrackedField>()

        check(internalCode, externalCode, expectedTypes, expectedFields)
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
                TrackedType("android.graphics.Insets"),
                TrackedType("android.graphics.Point"),
                TrackedType("android.graphics.Rect"),
            )

        val expectedPointFields =
            listOf(
                TrackedField(
                    containingClassFqn = "android.graphics.Point",
                    fieldTypeFqn = "int",
                    fieldName = "x",
                    proto = listOf("android.internal.perfetto.protos.Point.PointProto.X"),
                ),
                TrackedField(
                    containingClassFqn = "android.graphics.Point",
                    fieldTypeFqn = "int",
                    fieldName = "y",
                    proto = listOf("android.internal.perfetto.protos.Point.PointProto.Y"),
                ),
            )

        val expectedRectFields =
            listOf(
                TrackedField(
                    containingClassFqn = "android.graphics.Rect",
                    fieldTypeFqn = "int",
                    fieldName = "left",
                    proto = listOf("android.internal.perfetto.protos.Rect.RectProto.LEFT"),
                ),
                TrackedField(
                    containingClassFqn = "android.graphics.Rect",
                    fieldTypeFqn = "int",
                    fieldName = "top",
                    proto = listOf("android.internal.perfetto.protos.Rect.RectProto.TOP"),
                ),
                TrackedField(
                    containingClassFqn = "android.graphics.Rect",
                    fieldTypeFqn = "int",
                    fieldName = "right",
                    proto = listOf("android.internal.perfetto.protos.Rect.RectProto.RIGHT"),
                ),
                TrackedField(
                    containingClassFqn = "android.graphics.Rect",
                    fieldTypeFqn = "int",
                    fieldName = "bottom",
                    proto = listOf("android.internal.perfetto.protos.Rect.RectProto.BOTTOM"),
                ),
            )

        check(
            internalCode,
            listOf(externalInsets, externalPoint, externalRect),
            expectedTypes,
            expectedPointFields + expectedRectFields,
        )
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

        val expectedTypes = listOf(TrackedType("android.graphics.Insets"))

        // The hard-coded fallback for android.graphics.Insets doesn't provide fields, hence if the
        // tracked field is present it means that we didn't fall back to hardcoded Insets type.
        val expectedFields =
            listOf(
                TrackedField(
                    containingClassFqn = "android.graphics.Insets",
                    fieldTypeFqn = "int",
                    fieldName = "left",
                    proto = listOf("0L"),
                )
            )

        check(internalCode, externalCode, expectedTypes, expectedFields)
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

        val expectedTypes = listOf(TrackedType("com.external.ExternalWithTransform"))
        val expectedFields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.external.ExternalWithTransform",
                    fieldTypeFqn = "java.lang.Object",
                    fieldName = "mField",
                    transform = TransformType.IDENTITY_HASH_CODE,
                    isNested = false,
                    nullable = true,
                    proto = listOf("0L"),
                )
            )

        check(internalCode, externalCode, expectedTypes, expectedFields)
    }

    private fun check(
        internalCode: String,
        externalCode: List<String> = emptyList(),
        expectedTypes: List<TrackedType>,
        expectedFields: List<TrackedField>,
    ) {
        val uutPsi = setUpTestEnvironment(internalCode, externalCode)
        val annotationFinder = InternalTrackedElementFinder()
        val (inputFields, inputTypes) = annotationFinder.find(uutPsi)
        val finder = ExternalTrackedElementFinder(uutPsi.project)
        val (actualTypes, actualFields) = finder.find(inputTypes, inputFields)
        assertThat(actualTypes).containsExactlyElementsIn(expectedTypes)
        assertThat(actualFields).containsExactlyElementsIn(expectedFields)
    }
}
