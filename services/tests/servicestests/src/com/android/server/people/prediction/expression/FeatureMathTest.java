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

package com.android.server.people.prediction.expression;

import static org.junit.Assert.assertEquals;

import android.app.people.Feature;
import android.app.people.Operator;
import android.platform.test.annotations.Presubmit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;

@RunWith(JUnit4.class)
@Presubmit
public final class FeatureMathTest {

    private static final Operator OP_IDENTITY = new Operator.Builder(Operator.IDENTITY).build();
    private static final Operator OP_SUB = new Operator.Builder(Operator.SUB).build();
    private static final Operator OP_SUM = new Operator.Builder(Operator.SUM).build();
    private static final Operator OP_SUM_REDUCE =
            new Operator.Builder(Operator.SUM).setReduce(true).build();

    @Test
    public void testApplyUnary_identity() {
        Feature f = Feature.longFeature(123L, 456L);
        Feature result = FeatureMath.applyUnary(OP_IDENTITY, f);
        assertEquals(f, result);
    }

    @Test
    public void testApplyBinary_sub_broadcasting() {
        Feature lhs = Feature.longFeature(10L, 20L);
        Feature rhs = Feature.longFeature(2L); // Size 1, will be broadcasted.

        assertEquals(Arrays.asList(8L, 18L),
                FeatureMath.applyBinary(OP_SUB, lhs, rhs).getLongValues());
    }


    @Test
    public void testApplyList_sum_elementWise() {
        Feature f1 = Feature.longFeature(1L, 2L);
        Feature f2 = Feature.doubleFeature(3.0, 4.0); // Promotion
        Feature f3 = Feature.longFeature(5L); // Broadcasting

        // SUM (element-wise: [1+3+5, 2+4+5])
        Feature sumEl = FeatureMath.applyList(OP_SUM, Arrays.asList(f1, f2, f3));
        assertEquals(Arrays.asList(9.0, 11.0), sumEl.getDoubleValues());
    }

    @Test
    public void testApplyList_sum_reduce() {
        Feature f1 = Feature.longFeature(1L, 2L);
        Feature f2 = Feature.doubleFeature(3.0, 4.0); // Promotion
        Feature f3 = Feature.longFeature(5L); // Broadcasting

        // SUM (reduce: 1+2+3+4+5 = 15)
        Feature sumRed = FeatureMath.applyList(OP_SUM_REDUCE, Arrays.asList(f1, f2, f3));
        assertEquals(15.0, sumRed.getDoubleValues().get(0), 0.001);
    }

    @Test
    public void testAllOperatorsHaveCategory() throws Exception {
        for (Field field : Operator.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isPublic(modifiers)
                    && Modifier.isStatic(modifiers)
                    && Modifier.isFinal(modifiers)
                    && field.getType() == int.class) {
                String name = field.getName();
                int opType = field.getInt(null);
                Operator op = new Operator.Builder(opType).build();
                try {
                    ExpressionEvaluator.getCategory(op);
                } catch (IllegalArgumentException e) {
                    throw new AssertionError(
                            "Operator " + name + " (id=" + opType
                                    + ") is not mapped to a category. "
                                    + "Did you forget to update "
                                    + "ExpressionEvaluator.getCategory()?",
                            e);
                }
            }
        }
    }
}
