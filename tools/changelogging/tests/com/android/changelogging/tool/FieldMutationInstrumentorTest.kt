/*
 * Copyright (C) 2026 The Android Open Source Project
 */

package com.android.changelogging.tool

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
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
                    boolean removed = getNextWindow().mList1.remove(10) | getNextWindow().mList2.remove(11);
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
                        com.android.server.wm.WindowState ${'$'}ChangeLog_scope_9 = getNextWindow(); com.android.server.wm.WindowState ${'$'}ChangeLog_scope_10 = getNextWindow(); ${'$'}ChangeLog_scope_9.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(0); ${'$'}ChangeLog_scope_10.${'$'}ChangeLog_com${'$'}android${'$'}server${'$'}wm${'$'}WindowState_setDirty(1); boolean removed = ${'$'}ChangeLog_scope_9.mList1.remove(10) | ${'$'}ChangeLog_scope_10.mList2.remove(11);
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
    fun assignmentInVariableDeclaration() {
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

                void assignment() {
                    int a = mTrackedField = 5;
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

                    void assignment() {
                        int ${'$'}ChangeLog_oldValue_0 = mTrackedField; int a = mTrackedField = 5; if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentInReturnStatement() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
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

            class MyClass {
                int mTrackedField1;
                int mTrackedField2;
                int mUntrackedField1;
                int mUntrackedField2;

                int singleAssignment(int x) {
                    return mTrackedField1 = x;
                }

                int multipleAssignments() {
                   return mUntrackedField1 = mTrackedField1 = mUntrackedField2 = mTrackedField2 = 10;
                }

                int assignmentWithParenthesis(int x) {
                   return mUntrackedField1 = (mTrackedField1 = mUntrackedField2);
                }

                int assignmentWithMethodCall() {
                   return mTrackedField1 = foo(mTrackedField2 = mUntrackedField1);
                }

                int foo(int x) { return x + 1; }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int mTrackedField1;
                    int mTrackedField2;
                    int mUntrackedField1;
                    int mUntrackedField2;

                    int singleAssignment(int x) {
                        int ${'$'}ChangeLog_oldValue_0 = mTrackedField1; int ${'$'}ChangeLog_returnValue_1 = mTrackedField1 = x; if (${'$'}ChangeLog_oldValue_0 != mTrackedField1) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } return ${'$'}ChangeLog_returnValue_1;
                    }

                    int multipleAssignments() {
                       int ${'$'}ChangeLog_oldValue_2 = mTrackedField1; int ${'$'}ChangeLog_oldValue_3 = mTrackedField2; int ${'$'}ChangeLog_returnValue_4 = mUntrackedField1 = mTrackedField1 = mUntrackedField2 = mTrackedField2 = 10; if (${'$'}ChangeLog_oldValue_2 != mTrackedField1) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } if (${'$'}ChangeLog_oldValue_3 != mTrackedField2) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); } return ${'$'}ChangeLog_returnValue_4;
                    }

                    int assignmentWithParenthesis(int x) {
                       int ${'$'}ChangeLog_oldValue_5 = mTrackedField1; int ${'$'}ChangeLog_returnValue_6 = mUntrackedField1 = (mTrackedField1 = mUntrackedField2); if (${'$'}ChangeLog_oldValue_5 != mTrackedField1) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } return ${'$'}ChangeLog_returnValue_6;
                    }

                    int assignmentWithMethodCall() {
                       int ${'$'}ChangeLog_oldValue_7 = mTrackedField1; int ${'$'}ChangeLog_oldValue_8 = mTrackedField2; int ${'$'}ChangeLog_returnValue_9 = mTrackedField1 = foo(mTrackedField2 = mUntrackedField1); if (${'$'}ChangeLog_oldValue_7 != mTrackedField1) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } if (${'$'}ChangeLog_oldValue_8 != mTrackedField2) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); } return ${'$'}ChangeLog_returnValue_9;
                    }

                    int foo(int x) { return x + 1; }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentInMethodCall() {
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

        val instrumentedCode = instrument(code, types)
        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    int mTrackedField;

                    void foo(int val) {}

                    void test() {
                        int ${'$'}ChangeLog_oldValue_0 = mTrackedField; foo(mTrackedField = 5); if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun assignmentInIfCondition() {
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

        val instrumentedCode = instrument(code, types)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                class MyClass {
                    boolean mTrackedField;

                    void test() {
                        boolean ${'$'}ChangeLog_oldValue_0 = mTrackedField; boolean ${'$'}ChangeLog_condition_1 = mTrackedField = true; if (${'$'}ChangeLog_oldValue_0 != mTrackedField) { ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); } if (${'$'}ChangeLog_condition_1) {
                            // do something
                        }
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
    fun assignmentOfFieldOfNonInstrumentableMutableType() {
        val code =
            """
            package com.example;

            import android.graphics.Rect;

            class MyClass {
                Rect getRect() { return null; }

                void mutateRect(Rect rect) {
                    rect.left = 10;
                    rect.top++;
                    getRect().left = 20;
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, emptyList(), Config.NON_INSTRUMENTABLE_TYPES)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                import android.graphics.Rect;

                class MyClass {
                    Rect getRect() { return null; }

                    void mutateRect(Rect rect) {
                        int ${'$'}ChangeLog_oldValue_0 = rect.left; rect.left = 10; if (${'$'}ChangeLog_oldValue_0 != rect.left) { android.graphics.Rect_ChangeLogCompanion.setDirty(rect); }
                        int ${'$'}ChangeLog_oldValue_1 = rect.top; rect.top++; if (${'$'}ChangeLog_oldValue_1 != rect.top) { android.graphics.Rect_ChangeLogCompanion.setDirty(rect); }
                        android.graphics.Rect ${'$'}ChangeLog_scope_2 = getRect(); int ${'$'}ChangeLog_oldValue_3 = ${'$'}ChangeLog_scope_2.left; ${'$'}ChangeLog_scope_2.left = 20; if (${'$'}ChangeLog_oldValue_3 != ${'$'}ChangeLog_scope_2.left) { android.graphics.Rect_ChangeLogCompanion.setDirty(${'$'}ChangeLog_scope_2); }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun mutationWithinNonInstrumentableClassIsNotInstrumented() {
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

        val instrumentedCode = instrument(code, types, listOf(nonInstrumentableType))

        assertThat(instrumentedCode).isEqualTo(code)
    }

    @Test
    fun assignmentInElseIfConditionIsNotSupported() {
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
                    if (false) {
                        // do something
                    } else if (mTrackedField = true) {
                        // do something
                    }
                }
            }
            """
                .trimIndent()

        checkInvalidMutationContextError(code, types, "mTrackedField")
    }

    @Test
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

        checkInvalidMutationContextError(code, types, "mTrackedField")
    }

    @Test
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

        checkInvalidMutationContextError(code, types, "mTrackedField")
    }

    @Test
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

        checkInvalidMutationContextError(code, types, "mTrackedField")
    }

    private fun instrument(
        originalCode: String,
        types: List<RawType> = emptyList(),
        nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
    ): String {
        try {
            val psiFile = setUpTestEnvironment(originalCode)
            val graph = TrackedGraph(types, nonInstrumentableTypes)
            PolymorphismAnalyzer().analyze(graph)
            ImmutabilityAnalyzer().analyze(graph)
            DirtyBitAssigner().assign(graph)
            val instrumentor = MutationInstrumentor(graph)
            val changes = instrumentor.instrument(psiFile)
            return CodeTransformer().transform(originalCode, changes).trim()
        } finally {
            cleanUpTestEnvironment()
        }
    }

    @Test
    fun mutationWithinLogicalAndIsNotSupported() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTracked", "int", isNested = false)),
                )
            )
        val code =
            """
            package com.example;
            class MyClass {
                int mTracked = 0;
                void testMethod() {
                    boolean result = (mTracked == 0) && ((mTracked = 1) == 1);
                }
            }
            """
                .trimIndent()
        checkInvalidMutationContextError(code, types, "mTracked")
    }

    @Test
    fun mutationWithinLogicalOrIsNotSupported() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTracked", "int", isNested = false)),
                )
            )
        val code =
            """
            package com.example;
            class MyClass {
                int mTracked = 0;
                void testMethod() {
                    boolean result = (mTracked == 1) || ((mTracked = 2) == 2);
                }
            }
            """
                .trimIndent()
        checkInvalidMutationContextError(code, types, "mTracked")
    }

    @Test
    fun mutationWithinTernaryOperatorIsNotSupported() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields = listOf(RawType.Field("mTracked", "int", isNested = false)),
                )
            )
        val code =
            """
            package com.example;
            class MyClass {
                int mTracked = 0;
                void testMethod(boolean condition) {
                    int result = condition ? (mTracked = 1) : 0;
                }
            }
            """
                .trimIndent()
        checkInvalidMutationContextError(code, types, "mTracked")
    }

    private fun checkInvalidMutationContextError(
        code: String,
        types: List<RawType>,
        fieldName: String,
    ) {
        val e = assertThrows(IllegalArgumentException::class.java) { instrument(code, types) }
        assertThat(e)
            .hasMessageThat()
            .contains("Please refactor the mutation of the tracked field \"$fieldName\"")
    }
}
