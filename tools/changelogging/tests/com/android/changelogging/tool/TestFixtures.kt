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

data class TestFixtures(val filenameToContent: Map<String, String> = UNIT_FIXTURES) {
    companion object {
        val COMMON_FIXTURES =
            mapOf(
                "android/tracing/changelogging/TrackedField.java" to
                    """
                    package android.tracing.changelogging;

                    import java.lang.annotation.Retention;
                    import java.lang.annotation.Target;
                    import static java.lang.annotation.ElementType.FIELD;
                    import static java.lang.annotation.RetentionPolicy.CLASS;

                    @Retention(CLASS)
                    @Target({FIELD})
                    public @interface TrackedField {
                        enum Transform {
                            NONE,
                            IDENTITY_HASH,
                        }
                        long[] proto() default {};
                        Transform transform() default Transform.NONE;
                        boolean isProtoInlined() default false;
                    }
                    """
                        .trimIndent()
            )

        val UNIT_FIXTURES =
            COMMON_FIXTURES +
                mapOf(
                    "android/graphics/Rect.java" to
                        """
                        package android.graphics;

                        public class Rect {
                            public int left;
                            public int top;
                            public int right;
                            public int bottom;

                            public void set(int left, int top, int right, int bottom) {}
                            public void offset(int dx, int dy) {}
                            public boolean setIntersect(Rect a, Rect b) {}
                            public boolean notAMutatorMethod() { return false; }
                        }
                        """
                            .trimIndent(),
                    "android/util/SparseArray.java" to
                        """
                        package android.util;

                        public class SparseArray<E> {}
                        """
                            .trimIndent(),
                    "android/util/SparseBooleanArray.java" to
                        """
                        package android.util;

                        public class SparseBooleanArray {}
                        """
                            .trimIndent(),
                    "com/android/server/wm/WindowContainer.java" to
                        """
                        package com.android.server.wm;

                        public class WindowContainer {
                            public int mTrackedField0;
                            public int mTrackedField1;
                            public int mUntrackedField;
                        }
                        """
                            .trimIndent(),
                    "com/android/server/wm/WindowState.java" to
                        """
                        package com.android.server.wm;
                        import java.util.List;

                        public class WindowState extends WindowContainer {
                            public int mTrackedField1;
                            public int mTrackedField2;
                            public String mTrackedField3;
                            public List<Integer> mList1;
                            public List<Integer> mList2;
                        }
                        """
                            .trimIndent(),
                    "android/content/res/Configuration.java" to
                        """
                        package android.content.res;

                        public class Configuration {
                            public int screenLayout;
                            public static final int SCREENLAYOUT_SIZE_MASK = 0x0F;
                        }
                        """
                            .trimIndent(),
                    "com/android/server/wm/TestStubsWM.java" to
                        """
                        package com.android.server.wm;

                        class NestedType {}

                        class OtherOuterClass {
                            public static class OtherInnerClass {}
                        }

                        class OuterClass {
                            public static class InnerClass {}
                        }
                        """
                            .trimIndent(),
                    "android/protos.java" to
                        """
                        package android;

                        public final class protos {
                            public static final long ENTRY_POINT = 0L;

                            public static final class WindowStateProto {
                                public static final long SIMPLE_FIELD_0 = 0L;
                                public static final long SIMPLE_FIELD_1 = 1L;
                                public static final long NESTED_FIELD = 2L;
                                public static final long ANIMATION_SPEC = 3L;
                                public static final long FIELD_ID = 4L;
                                public static final long ENTRY_WRAP = 5L;
                                public static final long ANOTHER_WRAP = 6L;
                                public static final long PARENT_WRAP = 7L;
                                public static final long PARENT_FIELD = 8L;
                                public static final long WRAP = 9L;
                                public static final long SIMPLE_FIELD = 10L;
                                public static final long WINDOW_CONTAINER = 11L;
                                public static final long SIMPLE_PROTO_FIELD_0 = 12L;
                                public static final long IDENTIFIER = 13L;
                                public static final long HASH_CODE = 14L;
                            }

                            public static final class OuterClassProto {
                                public static final long FIELD = 0L;
                            }

                            public static final class InnerClassProto {
                                public static final long FIELD1 = 0L;
                                public static final long FIELD2 = 1L;
                            }
                        }
                        """
                            .trimIndent(),
                    "android/proto.java" to
                        """
                        package android;

                        public final class proto {
                            public static final class WindowStateProto {
                                public static final long SCOPED_FIELD = 0L;
                                public static final long LIST_OBJECT = 1L;
                                public static final long ARRAYLIST_OBJECT = 2L;
                                public static final long ARRAY_INT = 3L;
                                public static final long ARRAY_OBJECT = 4L;
                                public static final long SPARSE_ARRAY_OBJECT = 5L;
                            }
                        }
                        """
                            .trimIndent(),
                    "android/tracing/changelogging/TrackedType.java" to
                        """
                        package android.tracing.changelogging;

                        import java.lang.annotation.Retention;
                        import java.lang.annotation.Target;
                        import static java.lang.annotation.ElementType.TYPE;
                        import static java.lang.annotation.RetentionPolicy.CLASS;

                        @Retention(CLASS)
                        @Target({TYPE})
                        public @interface TrackedType {
                            long[] entryPointProto() default {};
                            long[] parentProto() default {};
                            long[] identityHashProto() default {};
                            boolean isParentProtoInlined() default false;
                            boolean isPolymorphic() default false;
                        }
                        """
                            .trimIndent(),
                    "android/annotation/NonNull.java" to
                        """
                        package android.annotation;

                        import java.lang.annotation.Retention;
                        import java.lang.annotation.Target;
                        import static java.lang.annotation.ElementType.*;
                        import static java.lang.annotation.RetentionPolicy.CLASS;

                        @Retention(CLASS)
                        @Target({METHOD, PARAMETER, FIELD, LOCAL_VARIABLE, ANNOTATION_TYPE, PACKAGE, TYPE_PARAMETER, TYPE_USE})
                        public @interface NonNull {}
                        """
                            .trimIndent(),
                )

        val E2E_FIXTURES =
            COMMON_FIXTURES +
                mapOf(
                    "com/android/changelogging/tool/E2eTestProtos.java" to
                        """
                        package com.android.changelogging.tool;

                        public class E2eTestProtos {
                            public static final long MY_FIELD = 42L;
                        }
                        """
                            .trimIndent()
                )
    }
}
