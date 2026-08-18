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

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.Expression;
import android.app.people.Feature;
import android.app.people.Operand;
import android.app.people.Operator;
import android.util.Log;

import com.android.server.people.prediction.core.EntityInternal;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Evaluates an {@link Expression} against a set of input {@link Feature}s. Evaluates expressions
 * sequentially using a fold-left model.
 */
public final class ExpressionEvaluator {
    private static final String TAG = ExpressionEvaluator.class.getSimpleName();

    private static final int MAX_DEPTH = 256;

    @IntDef({Category.UNARY, Category.BINARY, Category.LIST})
    @Retention(RetentionPolicy.SOURCE)
    @interface Category {
        int UNARY = 0;
        int BINARY = 1;
        int LIST = 2;
    }

    private ExpressionEvaluator() {}

    /**
     * Evaluates the given expression.
     *
     * @param expression The expression to evaluate.
     * @param entity The entity to evaluate against.
     * @return The evaluated {@link Feature}, or {@code null} if evaluation fails.
     */
    @Nullable
    public static Feature evaluate(@NonNull Expression expression, @NonNull EntityInternal entity) {
        try {
            return evaluateInternal(expression, entity, /* depth= */ 0);
        } catch (Exception e) {
            // Catch all exceptions to prevent System Server crashes from malformed
            // expressions or evaluation errors.
            Log.e(TAG, "Failed to evaluate expression.", e);
            return null;
        }
    }

    @Nullable
    private static Feature evaluateInternal(
            @NonNull Expression expression, @NonNull EntityInternal entity, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException(
                    "Expression recursion depth limit exceeded: " + depth);
        }

        List<Operator> operators = expression.getOperators();
        List<Operand> operands = expression.getOperands();

        if (operands.isEmpty()) {
            throw new IllegalArgumentException("Expression must have at least one operand");
        }

        int operandIndex = 0;
        // Initialize the accumulator with the first operand.
        Feature currentValue = resolve(operands.get(operandIndex++), entity, depth);

        for (Operator operator : operators) {
            @Category int category = getCategory(operator);

            currentValue =
                    switch (category) {
                        case Category.UNARY -> FeatureMath.applyUnary(operator, currentValue);
                        case Category.BINARY -> {
                            if (operandIndex >= operands.size()) {
                                throw new IllegalArgumentException(
                                        "Insufficient operands for binary operator: "
                                                + operator.getType());
                            }
                            Feature rhs = resolve(operands.get(operandIndex++), entity, depth);
                            yield FeatureMath.applyBinary(operator, currentValue, rhs);
                        }
                        case Category.LIST -> {
                            List<Feature> resolvedOperands =
                                    new ArrayList<>(1 + operands.size() - operandIndex);
                            resolvedOperands.add(currentValue);
                            while (operandIndex < operands.size()) {
                                resolvedOperands.add(
                                        resolve(operands.get(operandIndex++), entity, depth));
                            }
                            yield FeatureMath.applyList(operator, resolvedOperands);
                        }
                        default ->
                                throw new IllegalArgumentException(
                                        "Unknown operator category for: " + operator);
                    };
        }

        if (operandIndex < operands.size()) {
            Log.w(
                    TAG,
                    "Unused operands remaining after evaluation: "
                            + (operands.size() - operandIndex));
        }

        return currentValue;
    }

    @Nullable
    private static Feature resolve(
            @NonNull Operand operand, @NonNull EntityInternal entity, int depth) {
        return switch (operand.getType()) {
            case Operand.TYPE_CONSTANT -> Objects.requireNonNull(operand.getConstant());
            // TODO(b/503383569): Support other key sources like global constants (e.g. e)
            // or keys of FeatureSpec.
            case Operand.TYPE_KEY -> entity.getFeature(operand.getKey());
            case Operand.TYPE_EXPRESSION ->
                    evaluateInternal(
                            Objects.requireNonNull(operand.getExpression()), entity, depth + 1);
            default ->
                    throw new IllegalArgumentException(
                            "Unknown operand type: " + operand.getType());
        };
    }

    @Category
    static int getCategory(@NonNull Operator operator) {
        return switch (operator.getType()) {
            case Operator.IDENTITY,
                    Operator.PRESENT,
                    Operator.ABSENT,
                    Operator.NOT,
                    Operator.ABS,
                    Operator.SGN,
                    Operator.RELU,
                    Operator.SIGMOID,
                    Operator.LOGIT,
                    Operator.COUNT,
                    Operator.SORT ->
                    Category.UNARY;
            case Operator.ANY_IN,
                    Operator.ALL_IN,
                    Operator.EQ,
                    Operator.NE,
                    Operator.LT,
                    Operator.LE,
                    Operator.GT,
                    Operator.GE,
                    Operator.SUB,
                    Operator.DIV,
                    Operator.POW,
                    Operator.LOG,
                    Operator.REGEX_MATCH,
                    Operator.FIRST_N,
                    Operator.LAST_N,
                    Operator.TAKE_IF ->
                    Category.BINARY;
            case Operator.SUM,
                    Operator.PRODUCT,
                    Operator.MEAN,
                    Operator.MEDIAN,
                    Operator.MIN,
                    Operator.MAX,
                    Operator.AND,
                    Operator.OR,
                    Operator.CONCAT ->
                    Category.LIST;
            default ->
                    throw new IllegalArgumentException(
                            "Unknown operator type: " + operator.getType());
        };
    }
}
