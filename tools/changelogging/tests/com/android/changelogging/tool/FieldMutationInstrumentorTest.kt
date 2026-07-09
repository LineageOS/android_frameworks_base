/*
 * Copyright (C) 2026 The Android Open Source Project
 */

package com.android.changelogging.tool

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FieldMutationInstrumentorTest : TestBase() {
    @Test
    fun untrackedField() {
        val code =
            """
            class MyClass {
                int mUntracked;

                void assign() {
                    mUntracked = 10;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, emptyList())

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                class MyClass {
                    int mUntracked;

                    void assign() {
                        mUntracked = 10;
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun simpleAssignment() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field("mTrackedField1", "int", isNested = false),
                            RawType.Field("mTrackedField3", "String", isNested = false),
                        ),
                )
            )

        val code =
            """
            import com.android.server.wm.WindowState;

            class MyClass {
                void assign(WindowState windowState, String newString) {
                    windowState.mTrackedField1 = 10;
                    windowState.mTrackedField3 = "new string";
                    windowState.mTrackedField3 = newString;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                import com.android.server.wm.WindowState;

                class MyClass {
                    void assign(WindowState windowState, String newString) {
                        int ${'$'}ChangeLog_oldValue_0 = windowState.mTrackedField1; windowState.mTrackedField1 = 10; if (${'$'}ChangeLog_oldValue_0 != windowState.mTrackedField1) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); }
                        windowState.mTrackedField3 = "new string"; windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1);
                        windowState.mTrackedField3 = newString; windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1);
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentInConstructor() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field("mTrackedField", "int", isNested = false),
                            RawType.Field(
                                "mList",
                                "Integer",
                                isNested = false,
                                collectionType = CollectionType.LIST,
                            ),
                        ),
                ),
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields = listOf(RawType.Field("mTrackedField1", "int", isNested = false)),
                ),
            )

        val code =
            """
            package com.example;

            import com.android.server.wm.WindowState;
            import java.util.List;

            class MyClass {
                int mTrackedField;
                List<Integer> mList;

                public MyClass(MyClass other, WindowState windowState) {
                    mTrackedField = 10;
                    mList.add(1);
                    other.mTrackedField = 10;
                    other.mList.add(1);
                    windowState.mTrackedField1 = 10;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                import com.android.server.wm.WindowState;
                import java.util.List;

                class MyClass {
                    int mTrackedField;
                    List<Integer> mList;

                    public MyClass(MyClass other, WindowState windowState) {
                        mTrackedField = 10;
                        mList.add(1);
                        int ${'$'}ChangeLog_oldValue_0 = other.mTrackedField; other.mTrackedField = 10; if (${'$'}ChangeLog_oldValue_0 != other.mTrackedField) { other.${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); }
                        other.${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); other.mList.add(1);
                        int ${'$'}ChangeLog_oldValue_1 = windowState.mTrackedField1; windowState.mTrackedField1 = 10; if (${'$'}ChangeLog_oldValue_1 != windowState.mTrackedField1) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun multipleAssignmentsOnTheSameLine() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field("mTrackedField1", "int", isNested = false),
                            RawType.Field("mTrackedField2", "int", isNested = false),
                        ),
                )
            )

        val code =
            """
            package com.example;

            import com.android.server.wm.WindowState;

            class MyClass {
                void multipleAssignment(WindowState windowState) {
                    windowState.mTrackedField1 = 10; windowState.mTrackedField2 = 20;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                import com.android.server.wm.WindowState;

                class MyClass {
                    void multipleAssignment(WindowState windowState) {
                        int ${'$'}ChangeLog_oldValue_0 = windowState.mTrackedField1; windowState.mTrackedField1 = 10; if (${'$'}ChangeLog_oldValue_0 != windowState.mTrackedField1) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); } int ${'$'}ChangeLog_oldValue_1 = windowState.mTrackedField2; windowState.mTrackedField2 = 20; if (${'$'}ChangeLog_oldValue_1 != windowState.mTrackedField2) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun chainedAssignments() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                ),
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field("mTrackedField1", "int", isNested = false),
                            RawType.Field("mTrackedField2", "int", isNested = false),
                        ),
                ),
            )

        val code =
            """
            package com.example;

            import com.android.server.wm.WindowState;

            class MyClass {
                int mTrackedField;
                int mUntrackedField1;
                int mUntrackedField2;
                int mUntrackedField3;

                WindowState getNextWindow() {
                    return new WindowState();
                }

                void chainedAssignment(WindowState windowState) {
                    mUntrackedField1 = mTrackedField = windowState.mTrackedField1 = windowState.mTrackedField2 = windowState.mUntrackedField = 10;
                }

                void chainedAssignmentOnlyUntracked() {
                    mUntrackedField1 = mUntrackedField2 = mUntrackedField3 = 10;
                }

                void chainedAssignmentWithScopeExtraction() {
                    getNextWindow().mTrackedField1 = getNextWindow().mTrackedField2 = 10;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                import com.android.server.wm.WindowState;

                class MyClass {
                    int mTrackedField;
                    int mUntrackedField1;
                    int mUntrackedField2;
                    int mUntrackedField3;

                    WindowState getNextWindow() {
                        return new WindowState();
                    }

                    void chainedAssignment(WindowState windowState) {
                        int ${'$'}ChangeLog_oldValue_0 = mTrackedField; int ${'$'}ChangeLog_oldValue_1 = windowState.mTrackedField1; int ${'$'}ChangeLog_oldValue_2 = windowState.mTrackedField2; mUntrackedField1 = mTrackedField = windowState.mTrackedField1 = windowState.mTrackedField2 = windowState.mUntrackedField = 10; if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } if (${'$'}ChangeLog_oldValue_1 != windowState.mTrackedField1) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); } if (${'$'}ChangeLog_oldValue_2 != windowState.mTrackedField2) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1); }
                    }

                    void chainedAssignmentOnlyUntracked() {
                        mUntrackedField1 = mUntrackedField2 = mUntrackedField3 = 10;
                    }

                    void chainedAssignmentWithScopeExtraction() {
                        com.android.server.wm.WindowState ${'$'}ChangeLog_scope_3 = getNextWindow(); com.android.server.wm.WindowState ${'$'}ChangeLog_scope_5 = getNextWindow(); int ${'$'}ChangeLog_oldValue_4 = ${'$'}ChangeLog_scope_3.mTrackedField1; int ${'$'}ChangeLog_oldValue_6 = ${'$'}ChangeLog_scope_5.mTrackedField2; ${'$'}ChangeLog_scope_3.mTrackedField1 = ${'$'}ChangeLog_scope_5.mTrackedField2 = 10; if (${'$'}ChangeLog_oldValue_4 != ${'$'}ChangeLog_scope_3.mTrackedField1) { ${'$'}ChangeLog_scope_3.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); } if (${'$'}ChangeLog_oldValue_6 != ${'$'}ChangeLog_scope_5.mTrackedField2) { ${'$'}ChangeLog_scope_5.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentsInDifferentClassHierarchyScopes() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowContainer",
                    fields =
                        listOf(
                            RawType.Field("mTrackedField0", "int", isNested = false),
                            RawType.Field("mTrackedField1", "int", isNested = false),
                        ),
                ),
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields = listOf(RawType.Field("mTrackedField1", "int", isNested = false)),
                ),
            )

        val code =
            """
            import com.android.server.wm.WindowContainer;
            import com.android.server.wm.WindowState;

            class MyClass {
                void assign(WindowState windowState) {
                    windowState.mTrackedField0 = 10;
                    windowState.mTrackedField1 = 10;
                    ((WindowContainer) windowState).mTrackedField1 = 10;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                import com.android.server.wm.WindowContainer;
                import com.android.server.wm.WindowState;

                class MyClass {
                    void assign(WindowState windowState) {
                        int ${'$'}ChangeLog_oldValue_0 = windowState.mTrackedField0; windowState.mTrackedField0 = 10; if (${'$'}ChangeLog_oldValue_0 != windowState.mTrackedField0) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowContainer_setDirty(0); }
                        int ${'$'}ChangeLog_oldValue_1 = windowState.mTrackedField1; windowState.mTrackedField1 = 10; if (${'$'}ChangeLog_oldValue_1 != windowState.mTrackedField1) { windowState.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); }
                        com.android.server.wm.WindowContainer ${'$'}ChangeLog_scope_2 = ((WindowContainer) windowState); int ${'$'}ChangeLog_oldValue_3 = ${'$'}ChangeLog_scope_2.mTrackedField1; ${'$'}ChangeLog_scope_2.mTrackedField1 = 10; if (${'$'}ChangeLog_oldValue_3 != ${'$'}ChangeLog_scope_2.mTrackedField1) { ${'$'}ChangeLog_scope_2.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowContainer_setDirty(1); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentsWithUnimportedCast() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowContainer",
                    fields = listOf(RawType.Field("mTrackedField1", "int", isNested = false)),
                )
            )

        val code =
            """
            import com.android.server.wm.WindowState;

            class MyClass {
                void assign(WindowState windowState) {
                    ((com.android.server.wm.WindowContainer) windowState).mTrackedField1 = 10;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                import com.android.server.wm.WindowState;

                class MyClass {
                    void assign(WindowState windowState) {
                        com.android.server.wm.WindowContainer ${'$'}ChangeLog_scope_0 = ((com.android.server.wm.WindowContainer) windowState); int ${'$'}ChangeLog_oldValue_1 = ${'$'}ChangeLog_scope_0.mTrackedField1; ${'$'}ChangeLog_scope_0.mTrackedField1 = 10; if (${'$'}ChangeLog_oldValue_1 != ${'$'}ChangeLog_scope_0.mTrackedField1) { ${'$'}ChangeLog_scope_0.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowContainer_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentUsingThis() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("value", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int value;

                void assign(int value) {
                    this.value = value;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int value;

                    void assign(int value) {
                        int ${'$'}ChangeLog_oldValue_0 = this.value; this.value = value; if (${'$'}ChangeLog_oldValue_0 != this.value) { this.${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentWithExpression() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("bitset", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                static final int MASK = 0xdeadbeef;
                int bitset;

                void assignArithmeticExpression(int value) {
                    bitset = bitset + value - 1;
                }

                void assignBooleanExpression(int value) {
                    bitset = bitset & MASK | value;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    static final int MASK = 0xdeadbeef;
                    int bitset;

                    void assignArithmeticExpression(int value) {
                        int ${'$'}ChangeLog_oldValue_0 = bitset; bitset = bitset + value - 1; if (${'$'}ChangeLog_oldValue_0 != bitset) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }

                    void assignBooleanExpression(int value) {
                        int ${'$'}ChangeLog_oldValue_1 = bitset; bitset = bitset & MASK | value; if (${'$'}ChangeLog_oldValue_1 != bitset) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentWithRhsSideEffects() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int mTrackedField;

                int generateId() {
                    return hashCode();
                }

                void assign() {
                    mTrackedField = generateId();
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int mTrackedField;

                    int generateId() {
                        return hashCode();
                    }

                    void assign() {
                        int ${'$'}ChangeLog_oldValue_0 = mTrackedField; mTrackedField = generateId(); if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun mutationsRequiringScopeExtraction() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field("mTrackedField1", "int", isNested = false),
                            RawType.Field("mTrackedField2", "int", isNested = false),
                            RawType.Field(
                                "mList1",
                                "Integer",
                                isNested = false,
                                collectionType = CollectionType.LIST,
                            ),
                            RawType.Field(
                                "mList2",
                                "Integer",
                                isNested = false,
                                collectionType = CollectionType.LIST,
                            ),
                        ),
                )
            )

        val code =
            """
            import com.android.server.wm.WindowState;

            class MyClass {
                WindowState getNextWindow() {
                    return new WindowState();
                }

                void simpleFieldAssignment() {
                    getNextWindow().mTrackedField1 = 10;
                }

                void chainedFieldAssignment() {
                    getNextWindow().mTrackedField1 = getNextWindow().mTrackedField2 = 10;
                }

                void simpleCollectionMutation() {
                    getNextWindow().mList1.remove(10);
                }

                void multipleCollectionMutationsInSameStatement1() {
                    getNextWindow().mList1.remove(getNextWindow().mList2.remove(10));
                }

                void multipleCollectionMutationsInSameStatement2() {
                    boolean removed = getNextWindow().mList1.remove(10) || getNextWindow().mList2.remove(11);
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                import com.android.server.wm.WindowState;

                class MyClass {
                    WindowState getNextWindow() {
                        return new WindowState();
                    }

                    void simpleFieldAssignment() {
                        com.android.server.wm.WindowState ${'$'}ChangeLog_scope_0 = getNextWindow(); int ${'$'}ChangeLog_oldValue_1 = ${'$'}ChangeLog_scope_0.mTrackedField1; ${'$'}ChangeLog_scope_0.mTrackedField1 = 10; if (${'$'}ChangeLog_oldValue_1 != ${'$'}ChangeLog_scope_0.mTrackedField1) { ${'$'}ChangeLog_scope_0.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(2); }
                    }

                    void chainedFieldAssignment() {
                        com.android.server.wm.WindowState ${'$'}ChangeLog_scope_2 = getNextWindow(); com.android.server.wm.WindowState ${'$'}ChangeLog_scope_4 = getNextWindow(); int ${'$'}ChangeLog_oldValue_3 = ${'$'}ChangeLog_scope_2.mTrackedField1; int ${'$'}ChangeLog_oldValue_5 = ${'$'}ChangeLog_scope_4.mTrackedField2; ${'$'}ChangeLog_scope_2.mTrackedField1 = ${'$'}ChangeLog_scope_4.mTrackedField2 = 10; if (${'$'}ChangeLog_oldValue_3 != ${'$'}ChangeLog_scope_2.mTrackedField1) { ${'$'}ChangeLog_scope_2.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(2); } if (${'$'}ChangeLog_oldValue_5 != ${'$'}ChangeLog_scope_4.mTrackedField2) { ${'$'}ChangeLog_scope_4.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(3); }
                    }

                    void simpleCollectionMutation() {
                        com.android.server.wm.WindowState ${'$'}ChangeLog_scope_6 = getNextWindow(); ${'$'}ChangeLog_scope_6.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); ${'$'}ChangeLog_scope_6.mList1.remove(10);
                    }

                    void multipleCollectionMutationsInSameStatement1() {
                        com.android.server.wm.WindowState ${'$'}ChangeLog_scope_7 = getNextWindow(); com.android.server.wm.WindowState ${'$'}ChangeLog_scope_8 = getNextWindow(); ${'$'}ChangeLog_scope_7.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); ${'$'}ChangeLog_scope_8.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1); ${'$'}ChangeLog_scope_7.mList1.remove(${'$'}ChangeLog_scope_8.mList2.remove(10));
                    }

                    void multipleCollectionMutationsInSameStatement2() {
                        com.android.server.wm.WindowState ${'$'}ChangeLog_scope_9 = getNextWindow(); com.android.server.wm.WindowState ${'$'}ChangeLog_scope_10 = getNextWindow(); ${'$'}ChangeLog_scope_9.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); ${'$'}ChangeLog_scope_10.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1); boolean removed = ${'$'}ChangeLog_scope_9.mList1.remove(10) || ${'$'}ChangeLog_scope_10.mList2.remove(11);
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun compoundAssignment() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int mTrackedField;

                void assign() {
                    mTrackedField += 5;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int mTrackedField;

                    void assign() {
                        int ${'$'}ChangeLog_oldValue_0 = mTrackedField; mTrackedField += 5; if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentInUnaryOperator() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int mTrackedField;

                void assign() {
                    mTrackedField++;
                    ++mTrackedField;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int mTrackedField;

                    void assign() {
                        int ${'$'}ChangeLog_oldValue_0 = mTrackedField; mTrackedField++; if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                        int ${'$'}ChangeLog_oldValue_1 = mTrackedField; ++mTrackedField; if (${'$'}ChangeLog_oldValue_1 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentInBlockWithoutParenthesis() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int mTrackedField;

                void assign(int val) {
                    if (true) mTrackedField = val;

                    for (int i = 0; i < 10; ++i) mTrackedField = val;

                    while (val-- > 0) mTrackedField = val;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int mTrackedField;

                    void assign(int val) {
                        if (true) { int ${'$'}ChangeLog_oldValue_0 = mTrackedField; mTrackedField = val; if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } }

                        for (int i = 0; i < 10; ++i) { int ${'$'}ChangeLog_oldValue_1 = mTrackedField; mTrackedField = val; if (${'$'}ChangeLog_oldValue_1 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } }

                        while (val-- > 0) { int ${'$'}ChangeLog_oldValue_2 = mTrackedField; mTrackedField = val; if (${'$'}ChangeLog_oldValue_2 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentSpanningMultipleLines() {
        val types =
            listOf(
                RawType(
                    classFqn = "android.content.res.Configuration",
                    fields = listOf(RawType.Field("screenLayout", "int", isNested = false)),
                )
            )

        val code =
            """
            package android.content.res;

            class TestClass {
                void assign(Configuration config, Configuration delta) {
                    config.screenLayout = (config.screenLayout & ~Configuration.SCREENLAYOUT_SIZE_MASK)
                            | (delta.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK);
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package android.content.res;

                class TestClass {
                    void assign(Configuration config, Configuration delta) {
                        int ${'$'}ChangeLog_oldValue_0 = config.screenLayout; config.screenLayout = (config.screenLayout & ~Configuration.SCREENLAYOUT_SIZE_MASK) | (delta.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK); if (${'$'}ChangeLog_oldValue_0 != config.screenLayout) { config.${'$'}ChangeLog_android${'$'}content${'$'}res${'$'}Configuration_setDirty(0); }

                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentWithComment() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field("value0", "int", isNested = false),
                            RawType.Field("value1", "int", isNested = false),
                            RawType.Field("value2", "int", isNested = false),
                        ),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int value0;
                int value1;
                int value2;

                void assign() {
                    value0 = 10; // comment
                    value1 = 10; /* comment */
                    value2 = 10; /* multiline
                        comment */
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int value0;
                    int value1;
                    int value2;

                    void assign() {
                        int ${'$'}ChangeLog_oldValue_0 = value0; value0 = 10; if (${'$'}ChangeLog_oldValue_0 != value0) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                        int ${'$'}ChangeLog_oldValue_1 = value1; value1 = 10; if (${'$'}ChangeLog_oldValue_1 != value1) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); }
                        int ${'$'}ChangeLog_oldValue_2 = value2; value2 = 10; if (${'$'}ChangeLog_oldValue_2 != value2) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); }

                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun mutationOfDifferentCollectionTypes() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mArray",
                                "int",
                                isNested = false,
                                collectionType = CollectionType.ARRAY,
                            ),
                            RawType.Field(
                                "mList",
                                "Integer",
                                isNested = false,
                                collectionType = CollectionType.LIST,
                            ),
                            RawType.Field(
                                "mSparseArray",
                                "Integer",
                                isNested = false,
                                collectionType = CollectionType.SPARSE_ARRAY,
                            ),
                        ),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int[] mArray;
                List<Integer> mList;
                SparseArray<Integer> mSparseArray;

                void mutateArray() {
                    mArray[0] = 1;
                    mArray[0]++;
                    ++mArray[0];
                }

                void mutateList() {
                    mList.add();
                    mList.addAll();
                    mList.addFirst();
                    mList.addLast();
                    mList.addAll();
                    mList.clear();
                    mList.iterator();
                    mList.listIterator();
                    mList.remove();
                    mList.removeFirst();
                    mList.removeIf();
                    mList.removeLast();
                    mList.removeAll();
                    mList.replaceAll();
                    mList.retainAll();
                    mList.set();
                    mList.sort();
                }

                void mutateSparseArray() {
                    mSparseArray.append();
                    mSparseArray.clear();
                    mSparseArray.delete();
                    mSparseArray.put();
                    mSparseArray.remove();
                    mSparseArray.removeAt();
                    mSparseArray.removeAtRange();
                    mSparseArray.removeReturnOld();
                    mSparseArray.set();
                    mSparseArray.setValueAt();
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int[] mArray;
                    List<Integer> mList;
                    SparseArray<Integer> mSparseArray;

                    void mutateArray() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); mArray[0] = 1;
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); mArray[0]++;
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); ++mArray[0];
                    }

                    void mutateList() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.add();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addAll();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addFirst();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addLast();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addAll();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.clear();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.iterator();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.listIterator();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.remove();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeFirst();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeIf();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeLast();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeAll();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.replaceAll();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.retainAll();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.set();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.sort();
                    }

                    void mutateSparseArray() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.append();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.clear();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.delete();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.put();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.remove();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.removeAt();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.removeAtRange();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.removeReturnOld();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.set();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.setValueAt();
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun mutationOfCollectionSpecialCases() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mList1",
                                "Integer",
                                isNested = false,
                                collectionType = CollectionType.LIST,
                            ),
                            RawType.Field(
                                "mList2",
                                "Integer",
                                isNested = false,
                                collectionType = CollectionType.LIST,
                            ),
                        ),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                List<Integer> mList1;
                List<Integer> mList2;

                boolean mutateAndUseReturnValue() {
                    boolean removed = mList1.remove(0);
                    if (removed) {
                        // do something
                    }
                }

                boolean mutateAndReturnResult() {
                    return mList1.remove(0);
                }

                void multipleMutationsInSameStatement1() {
                    boolean removed = mList1.remove(mList2.remove(10));
                }

                void multipleMutationsInSameStatement2() {
                    boolean removed = mList1.remove(10) || mList2.remove(11);
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    List<Integer> mList1;
                    List<Integer> mList2;

                    boolean mutateAndUseReturnValue() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); boolean removed = mList1.remove(0);
                        if (removed) {
                            // do something
                        }
                    }

                    boolean mutateAndReturnResult() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); return mList1.remove(0);
                    }

                    void multipleMutationsInSameStatement1() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); boolean removed = mList1.remove(mList2.remove(10));
                    }

                    void multipleMutationsInSameStatement2() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); boolean removed = mList1.remove(10) || mList2.remove(11);
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test(expected = IllegalArgumentException::class)
    fun assignmentInReturnIsNotSupported() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields = listOf(RawType.Field("mTrackedField3", "String", isNested = false)),
                )
            )

        val code =
            """
            import com.android.server.wm.WindowState;

            class MyClass {
                String updateState(WindowState windowState, String newVal) {
                    return windowState.mTrackedField3 = newVal;
                }
            }
            """
                .trimIndent()

        instrument(code, types)
    }

    @Test(expected = IllegalArgumentException::class)
    fun assignmentInMethodCallIsNotSupported() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int mTrackedField;

                void foo(int val) {}

                void test() {
                    foo(mTrackedField = 5);
                }
            }
            """
                .trimIndent()

        instrument(code, types)
    }

    @Test(expected = IllegalArgumentException::class)
    fun assignmentInIfConditionIsNotSupported() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "boolean", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                boolean mTrackedField;

                void test() {
                    if (mTrackedField = true) {
                        // do something
                    }
                }
            }
            """
                .trimIndent()

        instrument(code, types)
    }

    @Test(expected = IllegalArgumentException::class)
    fun assignmentInWhileConditionIsNotSupported() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "boolean", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                boolean mTrackedField;

                boolean check() { return false; }

                void test() {
                    while (mTrackedField = check()) {
                        // do something
                    }
                }
            }
            """
                .trimIndent()

        instrument(code, types)
    }

    @Test(expected = IllegalArgumentException::class)
    fun assignmentInForControlBlockIsNotSupported1() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                boolean mTrackedField;

                void test() {
                    for (mTrackedField = 0; mTrackedField < 10; ) {
                        // do something
                    }
                }
            }
            """
                .trimIndent()

        instrument(code, types)
    }

    @Test(expected = IllegalArgumentException::class)
    fun assignmentInForControlBlockIsNotSupported2() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                boolean mTrackedField;

                void test() {
                    for (; mTrackedField < 10; ++mTrackedField) {
                        // do something
                    }
                }
            }
            """
                .trimIndent()

        instrument(code, types)
    }

    @Test(expected = IllegalArgumentException::class)
    fun mutationWithinNonInstrumentableClassIsNotSupported() {
        val nonInstrumentableType =
            NonInstrumentableType("com.example.MyClass", ChangeTracking.DirtySet())
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTrackedField", "int", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            class MyClass {
                int mTrackedField;

                void assign() {
                    mTrackedField = 10;
                }
            }
            """
                .trimIndent()

        instrument(code, types, listOf(nonInstrumentableType))
    }

    private fun instrument(
        originalCode: String,
        types: List<RawType> = emptyList(),
        nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
    ): String {
        try {
            val psiFile = setUpTestEnvironment(originalCode)
            val graph = TrackedGraph(types, nonInstrumentableTypes)
            ImmutabilityAnalyzer().analyze(graph)
            DirtyBitAssigner().assign(graph)
            val instrumentor = FieldMutationInstrumentor(graph)
            val changes = instrumentor.instrument(psiFile)
            return CodeTransformer().transform(originalCode, changes).trim()
        } finally {
            cleanUpTestEnvironment()
        }
    }
}
