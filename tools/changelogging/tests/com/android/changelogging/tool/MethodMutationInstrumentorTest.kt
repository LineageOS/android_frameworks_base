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
import org.junit.Test

class MethodMutationInstrumentorTest : TestBase() {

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

                void mutateList(Integer item, List<Integer> otherList) {
                    mList.add(item);
                    mList.add(0, item);
                    mList.addAll(otherList);
                    mList.addAll(0, otherList);
                    mList.addFirst(item);
                    mList.addLast(item);
                    mList.clear();
                    mList.iterator();
                    mList.listIterator();
                    mList.listIterator(0);
                    mList.remove(0);
                    mList.remove(item);
                    mList.removeAll(otherList);
                    mList.removeFirst();
                    mList.removeIf(i -> i == 0);
                    mList.removeLast();
                    mList.replaceAll(i -> i + 1);
                    mList.retainAll(otherList);
                    mList.set(0, item);
                    mList.sort(null);
                }

                void mutateSparseArray(Integer item) {
                    mSparseArray.append(0, item);
                    mSparseArray.clear();
                    mSparseArray.delete(0);
                    mSparseArray.put(0, item);
                    mSparseArray.remove(0);
                    mSparseArray.removeAt(0);
                    mSparseArray.removeAtRange(0, 1);
                    mSparseArray.removeReturnOld(0);
                    mSparseArray.set(0, item);
                    mSparseArray.setValueAt(0, item);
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

                    void mutateList(Integer item, List<Integer> otherList) {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.add(item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.add(0, item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addAll(otherList);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addAll(0, otherList);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addFirst(item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.addLast(item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.clear();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.iterator();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.listIterator();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.listIterator(0);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.remove(0);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.remove(item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeAll(otherList);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeFirst();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeIf(i -> i == 0);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.removeLast();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.replaceAll(i -> i + 1);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.retainAll(otherList);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.set(0, item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); mList.sort(null);
                    }

                    void mutateSparseArray(Integer item) {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.append(0, item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.clear();
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.delete(0);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.put(0, item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.remove(0);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.removeAt(0);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.removeAtRange(0, 1);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.removeReturnOld(0);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.set(0, item);
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(2); mSparseArray.setValueAt(0, item);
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

            import java.util.List;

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
                    boolean removed = mList1.remove(10) | mList2.remove(11);
                }

                void mutationInIfCondition() {
                    if (mList1.remove(1)) {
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

                import java.util.List;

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
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); java.lang.Integer ${'$'}ChangeLog_returnValue_0 = mList1.remove(0); return ${'$'}ChangeLog_returnValue_0;
                    }

                    void multipleMutationsInSameStatement1() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); boolean removed = mList1.remove(mList2.remove(10));
                    }

                    void multipleMutationsInSameStatement2() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(1); boolean removed = mList1.remove(10) | mList2.remove(11);
                    }

                    void mutationInIfCondition() {
                        ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(0); boolean ${'$'}ChangeLog_condition_1 = mList1.remove(1); if (${'$'}ChangeLog_condition_1) {
                            // do something
                        }
                    }
                }
                """
                    .trimIndent()
            )
    }

    @Test
    fun mutationOfNonInstrumentableMutableType() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(RawType.Field("mRect", "android.graphics.Rect", isNested = false)),
                )
            )

        val code =
            """
            package com.example;

            import android.graphics.Rect;

            class MyClass {
                Rect mRect;
                MyClass getOther() { return null; }

                boolean mutateRect(MyClass other) {
                    mRect.notAMutatorMethod();
                    mRect.set(0, 0, 10, 10);
                    mRect.offset(5, 5);
                    other.mRect.set(1, 1, 2, 2);
                    getOther().mRect.set(2, 2, 3, 3);
                    return mRect.setIntersect(null, null);
                }
            }
            """
                .trimIndent()

        val instrumentedCode = instrument(code, types, Config.NON_INSTRUMENTABLE_TYPES)

        assertThat(instrumentedCode)
            .isEqualTo(
                """
                package com.example;

                import android.graphics.Rect;

                class MyClass {
                    Rect mRect;
                    MyClass getOther() { return null; }

                    boolean mutateRect(MyClass other) {
                        mRect.notAMutatorMethod();
                        android.graphics.Rect_ChangeLogCompanion.setDirty(mRect); mRect.set(0, 0, 10, 10);
                        android.graphics.Rect_ChangeLogCompanion.setDirty(mRect); mRect.offset(5, 5);
                        android.graphics.Rect_ChangeLogCompanion.setDirty(other.mRect); other.mRect.set(1, 1, 2, 2);
                        com.example.MyClass ${'$'}ChangeLog_scope_0 = getOther(); android.graphics.Rect_ChangeLogCompanion.setDirty(${'$'}ChangeLog_scope_0.mRect); ${'$'}ChangeLog_scope_0.mRect.set(2, 2, 3, 3);
                        android.graphics.Rect_ChangeLogCompanion.setDirty(mRect); boolean ${'$'}ChangeLog_returnValue_1 = mRect.setIntersect(null, null); return ${'$'}ChangeLog_returnValue_1;
                    }
                }
                """
                    .trimIndent()
            )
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
}
