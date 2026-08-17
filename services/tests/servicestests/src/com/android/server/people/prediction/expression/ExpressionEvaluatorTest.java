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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.people.EntityId;
import android.app.people.Expression;
import android.app.people.Feature;
import android.app.people.Operand;
import android.app.people.Operator;
import android.platform.test.annotations.Presubmit;
import android.util.SparseArray;

import com.android.server.people.prediction.core.EntityInternal;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;

@RunWith(JUnit4.class)
@Presubmit
public final class ExpressionEvaluatorTest {

    private static final int KEY_X1 = 1;
    private static final int KEY_X2 = 2;
    private static final int KEY_X3 = 3;

    private EntityInternal createEntity(SparseArray<Feature> features) {
        EntityInternal.Builder builder = new EntityInternal.Builder(EntityId.contactId(1));
        for (int i = 0; i < features.size(); i++) {
            builder.addOrMergeFeature(features.keyAt(i), features.valueAt(i));
        }
        return builder.build();
    }

    @Test
    public void testEvaluate_identity() {
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();

        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(123L));

        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNotNull(result);
        assertEquals(Feature.KIND_LONG, result.getKind());
        assertEquals(1, result.getLongValues().size());
        assertEquals(123L, (long) result.getLongValues().get(0));
    }

    @Test
    public void testEvaluate_sub_broadcasting() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(10L, 20L));
        features.put(KEY_X2, Feature.longFeature(2L)); // Size 1, will be broadcasted.

        Expression exprSub =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addBinaryOperation(
                                new Operator.Builder(Operator.SUB).build(), Operand.key(KEY_X2))
                        .build();
        Feature result = ExpressionEvaluator.evaluate(exprSub, createEntity(features));
        assertNotNull(result);
        assertEquals(Arrays.asList(8L, 18L), result.getLongValues());
    }

    @Test
    public void testEvaluate_sum_elementWise() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(1L, 2L));
        features.put(KEY_X2, Feature.longFeature(3L, 4L));
        features.put(KEY_X3, Feature.longFeature(5L)); // Scalar

        // SUM (element-wise, no reduce)
        Expression exprSum =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addListOperation(
                                new Operator.Builder(Operator.SUM).build(),
                                Operand.key(KEY_X2),
                                Operand.key(KEY_X3))
                        .build();
        Feature result = ExpressionEvaluator.evaluate(exprSum, createEntity(features));
        assertNotNull(result);
        assertEquals(Arrays.asList(9L, 11L), result.getLongValues()); // [1+3+5, 2+4+5]
    }

    @Test
    public void testEvaluate_sum_reduce() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(1L, 2L));
        features.put(KEY_X2, Feature.longFeature(3L, 4L));
        features.put(KEY_X3, Feature.longFeature(5L)); // Scalar

        // SUM (reduce)
        Expression exprSumReduce =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addListOperation(
                                new Operator.Builder(Operator.SUM).setReduce(true).build(),
                                Operand.key(KEY_X2),
                                Operand.key(KEY_X3))
                        .build();
        Feature result = ExpressionEvaluator.evaluate(exprSumReduce, createEntity(features));
        assertNotNull(result);
        assertEquals(1, result.getLongValues().size());
        assertEquals(15L, (long) result.getLongValues().get(0)); // 1+2+3+4+5 = 15
    }

    @Test
    public void testEvaluate_nested_expressions() {
        // Expr1: x1 + x2
        Expression expr1 =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addListOperation(
                                new Operator.Builder(Operator.SUM).build(), Operand.key(KEY_X2))
                        .build();

        // Expr2: Expr1 - x3  => (x1 + x2) - x3
        Expression expr2 =
                new Expression.Builder(Operand.expression(expr1))
                        .addBinaryOperation(
                                new Operator.Builder(Operator.SUB).build(), Operand.key(KEY_X3))
                        .build();

        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(2L));
        features.put(KEY_X2, Feature.longFeature(3L));
        features.put(KEY_X3, Feature.longFeature(4L));

        Feature result = ExpressionEvaluator.evaluate(expr2, createEntity(features));
        assertNotNull(result);
        assertEquals(Feature.KIND_LONG, result.getKind());
        assertEquals(1L, (long) result.getLongValues().get(0)); // (2+3)-4 = 1
    }

    @Test
    public void testEvaluate_error_subBothMultivalent() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(1L, 2L));
        features.put(KEY_X2, Feature.longFeature(3L, 4L));

        // Error: SUB with both multivalent
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addBinaryOperation(
                                new Operator.Builder(Operator.SUB).build(), Operand.key(KEY_X2))
                        .build();
        assertNull(ExpressionEvaluator.evaluate(expr, createEntity(features)));
    }

    @Test
    public void testEvaluate_error_subOnString() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(1L, 2L));
        features.put(KEY_X3, Feature.stringFeature("not_numeric"));

        // Error: SUB on String (type mismatch)
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addBinaryOperation(
                                new Operator.Builder(Operator.SUB).build(), Operand.key(KEY_X3))
                        .build();
        assertNull(ExpressionEvaluator.evaluate(expr, createEntity(features)));
    }

    @Test
    public void testEvaluate_tooManyOperands_ignored() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(10L));
        features.put(KEY_X2, Feature.longFeature(2L));
        features.put(KEY_X3, Feature.longFeature(5L)); // Extra

        // SUB (binary) with 3 operands. Extra operand should be ignored.
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addListOperation(
                                new Operator.Builder(Operator.SUB).build(),
                                Operand.key(KEY_X2),
                                Operand.key(KEY_X3))
                        .build();
        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNotNull(result);
        assertEquals(1, result.getLongValues().size());
        assertEquals(8L, (long) result.getLongValues().get(0)); // 10 - 2 = 8
    }

    @Test
    public void testEvaluate_error_insufficientOperands() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(1L, 2L));

        // Error: Insufficient operands (malformed via addListOperation)
        // SUB (binary) but we add 0 additional operands (total 1 operand, expects 2)
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addListOperation(new Operator.Builder(Operator.SUB).build())
                        .build();
        assertNull(ExpressionEvaluator.evaluate(expr, createEntity(features)));
    }

    @Test
    public void testEvaluate_chained_binaryToUnary() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(10L));
        features.put(KEY_X2, Feature.longFeature(3L));

        // Chain 1: IDENTITY(x1 - x2)  [Binary (SUB) -> Unary (IDENTITY)]
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addBinaryOperation(
                                new Operator.Builder(Operator.SUB).build(), Operand.key(KEY_X2))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();
        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNotNull(result);
        assertEquals(7L, (long) result.getLongValues().get(0));
    }

    @Test
    public void testEvaluate_chained_binaryToList() {
        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(10L));
        features.put(KEY_X2, Feature.longFeature(3L));
        features.put(KEY_X3, Feature.longFeature(5L));

        // Chain 2: (x1 - x2) + x3 [Binary (SUB) -> List (SUM)]
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addBinaryOperation(
                                new Operator.Builder(Operator.SUB).build(), Operand.key(KEY_X2))
                        .addListOperation(
                                new Operator.Builder(Operator.SUM).build(), Operand.key(KEY_X3))
                        .build();
        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNotNull(result);
        assertEquals(12L, (long) result.getLongValues().get(0)); // (10 - 3) + 5 = 12
    }

    @Test
    public void testEvaluate_recursionDepthLimitBound() {
        // Create an expression nested exactly 256 levels deep.
        // This is exactly the MAX_DEPTH, so it should succeed.
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();
        for (int i = 0; i < 256; i++) {
            expr =
                    new Expression.Builder(Operand.expression(expr))
                            .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                            .build();
        }

        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(123L));

        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNotNull(result);
        assertEquals(123L, (long) result.getLongValues().get(0));
    }

    @Test
    public void testEvaluate_error_recursionDepthLimitExceeded() {
        // Create an expression nested 257 levels deep.
        // MAX_DEPTH is 256, so this should exceed the limit and return null.
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();
        for (int i = 0; i < 257; i++) {
            expr =
                    new Expression.Builder(Operand.expression(expr))
                            .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                            .build();
        }

        SparseArray<Feature> features = new SparseArray<>();
        features.put(KEY_X1, Feature.longFeature(123L));

        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNull("Deeply nested expression should fail evaluation and return null", result);
    }

    @Test
    public void testEvaluate_missingKey_returnsNull() {
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();
        SparseArray<Feature> features = new SparseArray<>(); // Empty, KEY_X1 is missing
        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNull(result);
    }

    @Test
    public void testEvaluate_missingKey_presentAbsentCount() {
        // PRESENT(KEY_X1) -> false
        Expression exprPresent =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.PRESENT).build())
                        .build();
        // ABSENT(KEY_X1) -> true
        Expression exprAbsent =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.ABSENT).build())
                        .build();
        // COUNT(KEY_X1) -> 0L
        Expression exprCount =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.COUNT).build())
                        .build();

        SparseArray<Feature> features = new SparseArray<>(); // Empty

        Feature resPresent = ExpressionEvaluator.evaluate(exprPresent, createEntity(features));
        assertNotNull(resPresent);
        assertEquals(List.of(false), resPresent.getBooleanValues());

        Feature resAbsent = ExpressionEvaluator.evaluate(exprAbsent, createEntity(features));
        assertNotNull(resAbsent);
        assertEquals(List.of(true), resAbsent.getBooleanValues());

        Feature resCount = ExpressionEvaluator.evaluate(exprCount, createEntity(features));
        assertNotNull(resCount);
        assertEquals(List.of(0L), resCount.getLongValues());
    }

    @Test
    public void testEvaluate_missingKey_propagatesNull() {
        // ABS(KEY_X1) -> null (since X1 is missing)
        Expression expr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.ABS).build())
                        .build();
        SparseArray<Feature> features = new SparseArray<>();
        Feature result = ExpressionEvaluator.evaluate(expr, createEntity(features));
        assertNull(result);
    }

    @Test
    public void testEvaluate_expressionOperandEvaluatesToNull_propagatesNull() {
        // Inner expression evaluates to null because KEY_X1 is missing
        Expression innerExpr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();

        // Outer expression uses the inner expression as an operand
        Expression outerExpr =
                new Expression.Builder(Operand.expression(innerExpr))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();

        SparseArray<Feature> features = new SparseArray<>(); // Empty, KEY_X1 is missing
        Feature result = ExpressionEvaluator.evaluate(outerExpr, createEntity(features));

        // The null result from the inner expression should propagate to the outer expression
        assertNull(result);
    }

    @Test
    public void testEvaluate_expressionOperandEvaluatesToNull_presentAbsentCount() {
        // Inner expression evaluates to null because KEY_X1 is missing
        Expression innerExpr =
                new Expression.Builder(Operand.key(KEY_X1))
                        .addUnaryOperation(new Operator.Builder(Operator.IDENTITY).build())
                        .build();

        // PRESENT(innerExpr) -> false
        Expression exprPresent =
                new Expression.Builder(Operand.expression(innerExpr))
                        .addUnaryOperation(new Operator.Builder(Operator.PRESENT).build())
                        .build();
        // ABSENT(innerExpr) -> true
        Expression exprAbsent =
                new Expression.Builder(Operand.expression(innerExpr))
                        .addUnaryOperation(new Operator.Builder(Operator.ABSENT).build())
                        .build();
        // COUNT(innerExpr) -> 0L
        Expression exprCount =
                new Expression.Builder(Operand.expression(innerExpr))
                        .addUnaryOperation(new Operator.Builder(Operator.COUNT).build())
                        .build();

        SparseArray<Feature> features = new SparseArray<>(); // Empty

        Feature resPresent = ExpressionEvaluator.evaluate(exprPresent, createEntity(features));
        assertNotNull(resPresent);
        assertEquals(List.of(false), resPresent.getBooleanValues());

        Feature resAbsent = ExpressionEvaluator.evaluate(exprAbsent, createEntity(features));
        assertNotNull(resAbsent);
        assertEquals(List.of(true), resAbsent.getBooleanValues());

        Feature resCount = ExpressionEvaluator.evaluate(exprCount, createEntity(features));
        assertNotNull(resCount);
        assertEquals(List.of(0L), resCount.getLongValues());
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
                            "Operator "
                                    + name
                                    + " (id="
                                    + opType
                                    + ") is not mapped to a category. "
                                    + "Did you forget to update "
                                    + "ExpressionEvaluator.getCategory()?",
                            e);
                }
            }
        }
    }
}
