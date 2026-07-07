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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.Feature;
import android.app.people.Operator;

import com.android.internal.util.Preconditions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;
import java.util.function.LongBinaryOperator;
import java.util.function.LongUnaryOperator;

/**
 * Mathematical and logical operations on {@link Feature} objects.
 */
public final class FeatureMath {

    private static final int MAX_REGEX_LENGTH = 100;

    @NonNull
    private static final int[] KIND_BOUNDS = {
            Feature.KIND_BOOLEAN,
            Feature.KIND_LONG,
            Feature.KIND_DOUBLE
    };

    private static final double EPSILON = 1e-9;

    // Pre-allocated static empty feature singletons to avoid runtime allocations
    @NonNull
    private static final Feature EMPTY_BOOLEAN_FEATURE =
            Feature.booleanFeature(Collections.emptyList());
    @NonNull
    private static final Feature EMPTY_LONG_FEATURE =
            Feature.longFeature(Collections.emptyList());
    @NonNull
    private static final Feature EMPTY_DOUBLE_FEATURE =
            Feature.doubleFeature(Collections.emptyList());
    @NonNull
    private static final Feature EMPTY_STRING_FEATURE =
            Feature.stringFeature(Collections.emptyList());
    @NonNull
    private static final Feature EMPTY_BYTES_FEATURE =
            Feature.bytesFeature(Collections.emptyList());

    private FeatureMath() {}

    // =============================================================================================
    // 1. PUBLIC ENTRY POINTS
    // =============================================================================================

    /** Applies a unary operator to a feature. */
    @Nullable
    public static Feature applyUnary(
            @NonNull Operator operator, @Nullable Feature feature) {
        @Operator.Type int opType = operator.getType();

        // 1. Switch/handle operators that support null inputs or have custom null behaviors
        switch (opType) {
            case Operator.IDENTITY -> {
                return feature;
            }
            case Operator.COUNT -> {
                return (feature == null || getFeatureSize(feature) == 0)
                        ? Feature.ZERO : Feature.longFeature(getFeatureSize(feature));
            }
            case Operator.PRESENT -> {
                return (feature != null && getFeatureSize(feature) > 0)
                        ? Feature.TRUE : Feature.FALSE;
            }
            case Operator.ABSENT -> {
                return (feature == null || getFeatureSize(feature) == 0)
                        ? Feature.TRUE : Feature.FALSE;
            }
        }

        // 2. Perform the simple top-level null check for all other operators
        if (feature == null) {
            return null;
        }

        // 3. Switch/handle operators that require non-null inputs
        return switch (opType) {
            case Operator.ABS -> mapElementWise(feature,
                    /* doubleOp= */ Math::abs, /* longOp= */ Math::abs);
            case Operator.SGN -> mapElementWise(feature,
                    /* doubleOp= */ Math::signum,
                    /* longOp= */ x -> x > 0 ? 1L : (x < 0 ? -1L : 0L));
            case Operator.RELU -> mapElementWise(feature,
                    /* doubleOp= */ x -> Math.max(0.0, x),
                    /* longOp= */ x -> Math.max(0L, x));
            case Operator.SIGMOID -> mapElementWise(feature,
                    /* doubleOp= */ x -> 1.0 / (1.0 + Math.exp(-x)),
                    /* longOp= */ null);
            case Operator.LOGIT -> mapElementWise(feature,
                    /* doubleOp= */ x -> Math.log(x / (1.0 - x)),
                    /* longOp= */ null);
            case Operator.NOT -> not(feature);
            case Operator.SORT -> sort(feature);
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    /** Applies a binary operator to two features. */
    @Nullable
    public static Feature applyBinary(
            @NonNull Operator operator, @Nullable Feature lhs, @Nullable Feature rhs) {
        @Operator.Type int opType = operator.getType();

        // 1. Switch/handle operators that support null inputs directly
        switch (opType) {
            case Operator.EQ -> {
                return equalityElementWise(lhs, rhs, /* expectEqual= */ true);
            }
            case Operator.NE -> {
                return equalityElementWise(lhs, rhs, /* expectEqual= */ false);
            }
            case Operator.ANY_IN -> {
                return checkSetMembership(lhs, rhs, /* expectAll= */ false);
            }
            case Operator.ALL_IN -> {
                return checkSetMembership(lhs, rhs, /* expectAll= */ true);
            }
        }

        // 2. Perform the simple top-level null check for all other operators
        if (lhs == null || rhs == null) {
            return null;
        }

        // 3. Switch/handle operators that require non-null inputs
        return switch (opType) {
            case Operator.SUB -> calculateElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> l - r, /* longOp= */ (l, r) -> l - r);
            case Operator.DIV -> calculateElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> l / r,
                    /* longOp= */ (l, r) -> {
                        Preconditions.checkArgument(r != 0L,
                                "Division by zero in LONG operations");
                        return l / r;
                    });
            case Operator.POW -> calculateElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> Math.abs(l - Math.E) < EPSILON
                            ? Math.exp(r) : Math.pow(l, r),
                    /* longOp= */ null);
            case Operator.LOG -> calculateElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> Math.abs(r - Math.E) < EPSILON
                            ? Math.log(l) : Math.log(l) / Math.log(r),
                    /* longOp= */ null);
            case Operator.LT -> compareElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> l < r ? 1.0 : 0.0,
                    /* longOp= */ (l, r) -> l < r ? 1L : 0L);
            case Operator.LE -> compareElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> l <= r ? 1.0 : 0.0,
                    /* longOp= */ (l, r) -> l <= r ? 1L : 0L);
            case Operator.GT -> compareElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> l > r ? 1.0 : 0.0,
                    /* longOp= */ (l, r) -> l > r ? 1L : 0L);
            case Operator.GE -> compareElementWise(lhs, rhs,
                    /* doubleOp= */ (l, r) -> l >= r ? 1.0 : 0.0,
                    /* longOp= */ (l, r) -> l >= r ? 1L : 0L);
            case Operator.REGEX_MATCH -> regexMatch(lhs, rhs);
            case Operator.FIRST_N -> sliceFeature(lhs, rhs, /* fromStart= */ true);
            case Operator.LAST_N -> sliceFeature(lhs, rhs, /* fromStart= */ false);
            case Operator.TAKE_IF -> takeIf(lhs, rhs);
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    /** Applies a list operator to a list of features. */
    @Nullable
    public static Feature applyList(
            @NonNull Operator operator, @NonNull List<Feature> operands) {
        @Operator.Type int opType = operator.getType();

        int firstKind = -1;
        boolean allSameKind = true;
        boolean hasNonNumeric = false;
        @Feature.Kind int promotedKind = Feature.KIND_BOOLEAN;

        List<Feature> filteredOperands = new ArrayList<>(operands.size());

        for (Feature f : operands) {
            if (f != null) {
                @Feature.Kind int kind = f.getKind();

                if (firstKind == -1) {
                    firstKind = kind;
                } else if (kind != firstKind) {
                    allSameKind = false;
                }

                if (isNumericKind(kind)) {
                    promotedKind = promoteType(promotedKind, kind);
                } else {
                    hasNonNumeric = true;
                }

                if (getFeatureSize(f) > 0) {
                    filteredOperands.add(f);
                }
            }
        }

        if (firstKind == -1) {
            return null;
        }

        // Centralized Type Validation
        switch (opType) {
            case Operator.CONCAT -> Preconditions.checkArgument(allSameKind,
                    "CONCAT requires all operands to be of the exact same kind");
            case Operator.AND, Operator.OR -> {
                Preconditions.checkArgument(firstKind == Feature.KIND_BOOLEAN && allSameKind,
                        "Logical operators only support BOOLEAN features");
            }
            case Operator.SUM, Operator.PRODUCT, Operator.MIN, Operator.MAX,
                 Operator.MEAN, Operator.MEDIAN -> {
                Preconditions.checkArgument(!hasNonNumeric,
                        "Numeric operators do not support non-numeric features");
            }
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        }

        if (filteredOperands.isEmpty()) {
            if (opType == Operator.MEAN || opType == Operator.MEDIAN) {
                return EMPTY_DOUBLE_FEATURE;
            }
            if (opType == Operator.CONCAT) {
                return getEmptyDefault(firstKind);
            }
            return getEmptyDefault(promotedKind);
        }

        // Bypass for single operand
        if (filteredOperands.size() == 1
                && !operator.reduce()
                && opType != Operator.MEAN
                && opType != Operator.MEDIAN) {
            @Feature.Kind int expectedKind = isNumericKind(firstKind) ? promotedKind : firstKind;
            if (expectedKind == filteredOperands.get(0).getKind()) {
                return filteredOperands.get(0);
            }
        }

        // Dispatch to concrete implementations
        return switch (opType) {
            case Operator.SUM -> sum(filteredOperands, promotedKind, operator.reduce());
            case Operator.PRODUCT -> product(filteredOperands, promotedKind, operator.reduce());
            case Operator.MEAN -> mean(filteredOperands);
            case Operator.MEDIAN -> median(filteredOperands);
            case Operator.MIN -> minMax(
                    filteredOperands, promotedKind, operator.reduce(), /* expectMin= */ true);
            case Operator.MAX -> minMax(
                    filteredOperands, promotedKind, operator.reduce(), /* expectMin= */ false);
            case Operator.AND -> logicalAndOr(
                    filteredOperands, operator.reduce(), /* expectAnd= */ true);
            case Operator.OR -> logicalAndOr(
                    filteredOperands, operator.reduce(), /* expectAnd= */ false);
            case Operator.CONCAT -> concat(filteredOperands);
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    // =============================================================================
    // 2. UNARY IMPLEMENTATIONS
    // =============================================================================

    @NonNull
    private static Feature not(@NonNull Feature feature) {
        @Feature.Kind int kind = feature.getKind();
        int size = getFeatureSize(feature);
        Preconditions.checkArgument(kind == Feature.KIND_BOOLEAN,
                "NOT operator only supports BOOLEAN features");
        if (size == 0) {
            return feature;
        }
        boolean[] result = new boolean[size];
        for (int i = 0; i < size; i++) {
            result[i] = !feature.getBooleanValues().get(i);
        }
        return Feature.booleanFeature(result);
    }

    @NonNull
    private static Feature sort(@NonNull Feature feature) {
        @Feature.Kind int kind = feature.getKind();
        validateNumericFeatureKind(kind);
        int size = getFeatureSize(feature);
        if (size <= 1) {
            return feature;
        }
        return switch (kind) {
            case Feature.KIND_DOUBLE -> {
                double[] values = new double[size];
                for (int i = 0; i < size; i++) {
                    values[i] = feature.getDoubleValues().get(i);
                }
                Arrays.sort(values);
                yield Feature.doubleFeature(values);
            }
            case Feature.KIND_LONG -> {
                long[] values = new long[size];
                for (int i = 0; i < size; i++) {
                    values[i] = feature.getLongValues().get(i);
                }
                Arrays.sort(values);
                yield Feature.longFeature(values);
            }
            case Feature.KIND_BOOLEAN -> {
                int falseCount = 0;
                for (boolean val : feature.getBooleanValues()) {
                    if (!val) {
                        falseCount++;
                    }
                }
                boolean[] result = new boolean[size];
                for (int i = falseCount; i < size; i++) {
                    result[i] = true;
                }
                yield Feature.booleanFeature(result);
            }
            default -> throw new IllegalArgumentException("Unsupported kind for SORT: " + kind);
        };
    }

    // =============================================================================================
    // 3. BINARY IMPLEMENTATIONS
    // =============================================================================================

    @NonNull
    private static Feature checkSetMembership(
            @Nullable Feature elements, @Nullable Feature targetSet, boolean expectAll) {
        // Handle null inputs explicitly first
        if (elements == null) {
            return expectAll ? Feature.TRUE : Feature.FALSE;
        }
        if (targetSet == null) {
            return Feature.FALSE;
        }

        int elementsSize = getFeatureSize(elements);
        int targetSetSize = getFeatureSize(targetSet);
        if (elementsSize == 0) {
            return expectAll ? Feature.TRUE : Feature.FALSE;
        }
        if (targetSetSize == 0) {
            return Feature.FALSE;
        }

        // elements and targetSet are guaranteed non-null here due to size > 0
        @Feature.Kind int elementsKind = elements.getKind();
        @Feature.Kind int targetSetKind = targetSet.getKind();
        Preconditions.checkArgument(areCompatibleKinds(elementsKind, targetSetKind),
                "Incompatible kinds for set operation");

        for (int i = 0; i < elementsSize; i++) {
            boolean hasMatch = false;
            if (isNumericKind(elementsKind)) {
                double l = getDoubleValue(elements, i);
                for (int j = 0; j < targetSetSize; j++) {
                    // Numeric set membership uses floating-point epsilon tolerance for doubles
                    double r = getDoubleValue(targetSet, j);
                    if (Math.abs(l - r) < EPSILON) {
                        hasMatch = true;
                        break;
                    }
                }
            } else if (elementsKind == Feature.KIND_STRING) {
                String l = elements.getStringValues().get(i);
                hasMatch = targetSet.getStringValues().contains(l);
            } else if (elementsKind == Feature.KIND_BYTES) {
                byte[] l = elements.getBytesValues().get(i);
                for (byte[] r : targetSet.getBytesValues()) {
                    if (Arrays.equals(l, r)) {
                        hasMatch = true;
                        break;
                    }
                }
            }

            // Dual existential/universal logic gating:
            // For ANY_IN (!expectAll): Return TRUE on first match.
            // For ALL_IN (expectAll): Return FALSE on first non-match.
            if (!expectAll && hasMatch) {
                return Feature.TRUE;
            }
            if (expectAll && !hasMatch) {
                return Feature.FALSE;
            }
        }

        return expectAll ? Feature.TRUE : Feature.FALSE;
    }

    @NonNull
    private static Feature regexMatch(@NonNull Feature lhs, @NonNull Feature rhs) {
        Preconditions.checkArgument(lhs.getKind() == Feature.KIND_STRING
                && rhs.getKind() == Feature.KIND_STRING,
                "REGEX_MATCH only supports STRING features");
        int lhsSize = getFeatureSize(lhs);
        int rhsSize = getFeatureSize(rhs);
        Preconditions.checkArgument(lhsSize != 0,
                "Operator does not support empty features");
        Preconditions.checkArgument(rhsSize == 1,
                "REGEX_MATCH pattern must be a scalar");

        // Compile the pattern once outside the loop and validate complexity/syntax
        String patternStr = rhs.getStringValues().get(0);
        Preconditions.checkArgument(patternStr.length() <= MAX_REGEX_LENGTH,
                "Regular expression pattern exceeds maximum allowed length of 100 characters");

        Pattern pattern;
        try {
            pattern = Pattern.compile(patternStr);
        } catch (PatternSyntaxException e) {
            throw new IllegalArgumentException("Malformed regular expression: " + patternStr, e);
        }

        boolean[] result = new boolean[lhsSize];
        for (int i = 0; i < lhsSize; i++) {
            String l = lhs.getStringValues().get(i);
            result[i] = pattern.matcher(l).matches();
        }
        return Feature.booleanFeature(result);
    }

    @NonNull
    private static Feature takeIf(@NonNull Feature lhs, @NonNull Feature rhs) {
        Preconditions.checkArgument(rhs.getKind() == Feature.KIND_BOOLEAN,
                "TAKE_IF rhs must be BOOLEAN");
        int lhsSize = getFeatureSize(lhs);
        int rhsSize = getFeatureSize(rhs);
        if (lhsSize == 0) {
            return lhs;
        }
        if (rhsSize == 0) {
            return getEmptyDefault(lhs.getKind());
        }
        if (rhsSize == 1) {
            return rhs.getBooleanValues().get(0) ? lhs : getEmptyDefault(lhs.getKind());
        }
        Preconditions.checkArgument(lhsSize == rhsSize,
                "TAKE_IF sizes must match");

        return switch (lhs.getKind()) {
            case Feature.KIND_BOOLEAN -> {
                boolean[] temp = new boolean[lhsSize];
                int index = 0;
                for (int i = 0; i < lhsSize; i++) {
                    if (rhs.getBooleanValues().get(i)) {
                        temp[index++] = lhs.getBooleanValues().get(i);
                    }
                }
                yield index == 0 ? getEmptyDefault(Feature.KIND_BOOLEAN)
                        : (index == lhsSize ? lhs
                        : Feature.booleanFeature(Arrays.copyOf(temp, index)));
            }
            case Feature.KIND_LONG -> {
                long[] temp = new long[lhsSize];
                int index = 0;
                for (int i = 0; i < lhsSize; i++) {
                    if (rhs.getBooleanValues().get(i)) {
                        temp[index++] = lhs.getLongValues().get(i);
                    }
                }
                yield index == 0 ? getEmptyDefault(Feature.KIND_LONG)
                        : (index == lhsSize ? lhs
                        : Feature.longFeature(Arrays.copyOf(temp, index)));
            }
            case Feature.KIND_DOUBLE -> {
                double[] temp = new double[lhsSize];
                int index = 0;
                for (int i = 0; i < lhsSize; i++) {
                    if (rhs.getBooleanValues().get(i)) {
                        temp[index++] = lhs.getDoubleValues().get(i);
                    }
                }
                yield index == 0 ? getEmptyDefault(Feature.KIND_DOUBLE)
                        : (index == lhsSize ? lhs
                        : Feature.doubleFeature(Arrays.copyOf(temp, index)));
            }
            case Feature.KIND_STRING -> {
                List<String> result = new ArrayList<>();
                for (int i = 0; i < lhsSize; i++) {
                    if (rhs.getBooleanValues().get(i)) {
                        result.add(lhs.getStringValues().get(i));
                    }
                }
                yield result.isEmpty() ? getEmptyDefault(Feature.KIND_STRING)
                        : Feature.stringFeature(result);
            }
            case Feature.KIND_BYTES -> {
                List<byte[]> result = new ArrayList<>();
                for (int i = 0; i < lhsSize; i++) {
                    if (rhs.getBooleanValues().get(i)) {
                        result.add(lhs.getBytesValues().get(i));
                    }
                }
                yield result.isEmpty() ? getEmptyDefault(Feature.KIND_BYTES)
                        : Feature.bytesFeature(result);
            }
            default -> throw new IllegalArgumentException("Unsupported kind for TAKE_IF");
        };
    }

    /**
     * Slices the lhs feature based on the slice count and direction.
     *
     * Note: This method is mathematically guaranteed to be bounds-safe because the calling
     * code validates that the slice count `n` satisfies `0 < n < lhsSize`, meaning the
     * calculated indices `start` and `end` will always lie strictly within the valid range
     * `[0, lhsSize]` with `start < end`.
     */
    @NonNull
    private static Feature sliceFeature(
            @NonNull Feature lhs, @NonNull Feature rhs, boolean fromStart) {
        int n = getSliceCount(rhs);
        int lhsSize = getFeatureSize(lhs);
        if (n <= 0 || lhsSize == 0) {
            return getEmptyDefault(lhs.getKind());
        }
        if (n >= lhsSize) {
            return lhs;
        }
        int start = fromStart ? 0 : lhsSize - n;
        int end = fromStart ? n : lhsSize;

        int length = end - start;
        return switch (lhs.getKind()) {
            case Feature.KIND_BOOLEAN -> {
                boolean[] temp = new boolean[length];
                for (int i = 0; i < length; i++) {
                    temp[i] = lhs.getBooleanValues().get(start + i);
                }
                yield Feature.booleanFeature(temp);
            }
            case Feature.KIND_LONG -> {
                long[] temp = new long[length];
                for (int i = 0; i < length; i++) {
                    temp[i] = lhs.getLongValues().get(start + i);
                }
                yield Feature.longFeature(temp);
            }
            case Feature.KIND_DOUBLE -> {
                double[] temp = new double[length];
                for (int i = 0; i < length; i++) {
                    temp[i] = lhs.getDoubleValues().get(start + i);
                }
                yield Feature.doubleFeature(temp);
            }
            case Feature.KIND_STRING -> Feature.stringFeature(
                    new ArrayList<>(lhs.getStringValues().subList(start, end)));
            case Feature.KIND_BYTES -> Feature.bytesFeature(
                    new ArrayList<>(lhs.getBytesValues().subList(start, end)));
            default -> throw new IllegalArgumentException("Unsupported kind for slicing");
        };
    }

    @NonNull
    private static Feature equalityElementWise(
            @Nullable Feature lhs, @Nullable Feature rhs, boolean expectEqual) {
        if (lhs == null && rhs == null) {
            return expectEqual ? Feature.TRUE : Feature.FALSE;
        }
        if (lhs == null) {
            int rhsSize = getFeatureSize(rhs);
            if (rhsSize == 0) {
                return expectEqual ? Feature.TRUE : Feature.FALSE;
            }
            boolean[] result = new boolean[rhsSize];
            Arrays.fill(result, !expectEqual);
            return Feature.booleanFeature(result);
        }
        if (rhs == null) {
            int lhsSize = getFeatureSize(lhs);
            if (lhsSize == 0) {
                return expectEqual ? Feature.TRUE : Feature.FALSE;
            }
            boolean[] result = new boolean[lhsSize];
            Arrays.fill(result, !expectEqual);
            return Feature.booleanFeature(result);
        }

        @Feature.Kind int lhsKind = lhs.getKind();
        @Feature.Kind int rhsKind = rhs.getKind();
        int lhsSize = getFeatureSize(lhs);
        int rhsSize = getFeatureSize(rhs);
        validateOperandSizes(lhsSize, rhsSize, /* allowBothMultivalent= */ true);
        int size = Math.max(lhsSize, rhsSize);

        boolean[] result = new boolean[size];

        boolean lhsNumeric = isNumericKind(lhsKind);
        boolean rhsNumeric = isNumericKind(rhsKind);
        if (lhsNumeric && rhsNumeric) {
            if (lhsKind == Feature.KIND_DOUBLE || rhsKind == Feature.KIND_DOUBLE) {
                for (int i = 0; i < size; i++) {
                    double l = getDoubleValue(lhs, lhsSize == 1 ? 0 : i);
                    double r = getDoubleValue(rhs, rhsSize == 1 ? 0 : i);
                    // Floating-point equality uses epsilon precision tolerance
                    result[i] = (Math.abs(l - r) < EPSILON) == expectEqual;
                }
            } else {
                for (int i = 0; i < size; i++) {
                    long l = getLongValue(lhs, lhsSize == 1 ? 0 : i);
                    long r = getLongValue(rhs, rhsSize == 1 ? 0 : i);
                    result[i] = (l == r) == expectEqual;
                }
            }
            return Feature.booleanFeature(result);
        }

        if (lhsKind == rhsKind) {
            if (lhsKind == Feature.KIND_STRING) {
                for (int i = 0; i < size; i++) {
                    String l = lhs.getStringValues().get(lhsSize == 1 ? 0 : i);
                    String r = rhs.getStringValues().get(rhsSize == 1 ? 0 : i);
                    result[i] = Objects.equals(l, r) == expectEqual;
                }
                return Feature.booleanFeature(result);
            }

            if (lhsKind == Feature.KIND_BYTES) {
                for (int i = 0; i < size; i++) {
                    byte[] l = lhs.getBytesValues().get(lhsSize == 1 ? 0 : i);
                    byte[] r = rhs.getBytesValues().get(rhsSize == 1 ? 0 : i);
                    result[i] = Arrays.equals(l, r) == expectEqual;
                }
                return Feature.booleanFeature(result);
            }
        }

        Arrays.fill(result, !expectEqual);
        return Feature.booleanFeature(result);
    }

    // =============================================================================================
    // 4. LIST IMPLEMENTATIONS
    // =============================================================================================

    @NonNull
    private static Feature sum(
            @NonNull List<Feature> operands, @Feature.Kind int promotedKind, boolean reduce) {
        if (reduce) {
            return reduceList(
                    operands,
                    promotedKind,
                    /* initialDouble= */ 0.0,
                    /* initialLong= */ 0L,
                    /* doubleAccumulator= */ Double::sum,
                    /* longAccumulator= */ Long::sum);
        } else {
            int maxSize = validateSizesAndGetMaxSize(
                    operands,
                    /* opName= */ "SUM");
            return calculateListElementWise(
                    operands,
                    maxSize,
                    promotedKind,
                    /* initialDouble= */ 0.0,
                    /* initialLong= */ 0L,
                    /* doubleAccumulator= */ Double::sum,
                    /* longAccumulator= */ Long::sum);
        }
    }

    @NonNull
    private static Feature product(
            @NonNull List<Feature> operands, @Feature.Kind int promotedKind, boolean reduce) {
        if (reduce) {
            return reduceList(
                    operands,
                    promotedKind,
                    /* initialDouble= */ 1.0,
                    /* initialLong= */ 1L,
                    /* doubleAccumulator= */ (a, b) -> a * b,
                    /* longAccumulator= */ (a, b) -> a * b);
        } else {
            int maxSize = validateSizesAndGetMaxSize(
                    operands,
                    /* opName= */ "PRODUCT");
            return calculateListElementWise(
                    operands,
                    maxSize,
                    promotedKind,
                    /* initialDouble= */ 1.0,
                    /* initialLong= */ 1L,
                    /* doubleAccumulator= */ (a, b) -> a * b,
                    /* longAccumulator= */ (a, b) -> a * b);
        }
    }

    @NonNull
    private static Feature mean(@NonNull List<Feature> operands) {
        double sum = 0.0;
        int count = 0;
        for (Feature f : operands) {
            int size = getFeatureSize(f);
            for (int i = 0; i < size; i++) {
                sum += getDoubleValue(f, i);
            }
            count += size;
        }
        return Feature.doubleFeature(sum / count);
    }

    @NonNull
    private static Feature median(@NonNull List<Feature> operands) {
        int totalSize = 0;
        for (Feature f : operands) {
            totalSize += getFeatureSize(f);
        }

        double[] values = new double[totalSize];
        int index = 0;
        for (Feature f : operands) {
            int size = getFeatureSize(f);
            for (int i = 0; i < size; i++) {
                values[index++] = getDoubleValue(f, i);
            }
        }

        Arrays.sort(values);

        if (totalSize % 2 == 1) {
            return Feature.doubleFeature(values[totalSize / 2]);
        } else {
            return Feature.doubleFeature((values[totalSize / 2 - 1] + values[totalSize / 2]) / 2.0);
        }
    }

    @NonNull
    private static Feature minMax(
            @NonNull List<Feature> operands,
            @Feature.Kind int promotedKind,
            boolean reduce,
            boolean expectMin) {
        double idDouble = expectMin ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
        long idLong = expectMin ? Long.MAX_VALUE : Long.MIN_VALUE;
        DoubleBinaryOperator opDouble = expectMin ? Math::min : Math::max;
        LongBinaryOperator opLong = expectMin ? Math::min : Math::max;

        if (reduce) {
            return reduceList(operands, promotedKind, idDouble, idLong, opDouble, opLong);
        } else {
            int maxSize = validateSizesAndGetMaxSize(
                    operands,
                    /* opName= */ "MIN/MAX");
            return calculateListElementWise(operands, maxSize, promotedKind, idDouble, idLong,
                    opDouble, opLong);
        }
    }

    @NonNull
    private static Feature logicalAndOr(
            @NonNull List<Feature> operands, boolean reduce, boolean expectAnd) {
        if (reduce) {
            boolean result = expectAnd;
            for (Feature f : operands) {
                int size = getFeatureSize(f);
                for (int i = 0; i < size; i++) {
                    boolean val = f.getBooleanValues().get(i);
                    result = expectAnd ? (result && val) : (result || val);
                }
            }
            return result ? Feature.TRUE : Feature.FALSE;
        } else {
            int maxSize = validateSizesAndGetMaxSize(
                    operands,
                    /* opName= */ "Logical operators");

            boolean[] result = new boolean[maxSize];
            Arrays.fill(result, expectAnd);
            for (int i = 0; i < maxSize; i++) {
                for (Feature f : operands) {
                    boolean val = f.getBooleanValues().get(getFeatureSize(f) == 1 ? 0 : i);
                    result[i] = expectAnd ? (result[i] && val) : (result[i] || val);
                }
            }
            return Feature.booleanFeature(result);
        }
    }

    @NonNull
    private static Feature concat(@NonNull List<Feature> operands) {
        @Feature.Kind int firstKind = operands.get(0).getKind();
        int totalSize = 0;
        for (Feature f : operands) {
            totalSize += getFeatureSize(f);
        }

        if (totalSize == 0) {
            return getEmptyDefault(firstKind);
        }

        return switch (firstKind) {
            case Feature.KIND_BOOLEAN -> {
                boolean[] result = new boolean[totalSize];
                int index = 0;
                for (Feature f : operands) {
                    int size = getFeatureSize(f);
                    for (int i = 0; i < size; i++) {
                        result[index++] = f.getBooleanValues().get(i);
                    }
                }
                yield Feature.booleanFeature(result);
            }
            case Feature.KIND_LONG -> {
                long[] result = new long[totalSize];
                int index = 0;
                for (Feature f : operands) {
                    int size = getFeatureSize(f);
                    for (int i = 0; i < size; i++) {
                        result[index++] = f.getLongValues().get(i);
                    }
                }
                yield Feature.longFeature(result);
            }
            case Feature.KIND_DOUBLE -> {
                double[] result = new double[totalSize];
                int index = 0;
                for (Feature f : operands) {
                    int size = getFeatureSize(f);
                    for (int i = 0; i < size; i++) {
                        result[index++] = f.getDoubleValues().get(i);
                    }
                }
                yield Feature.doubleFeature(result);
            }
            case Feature.KIND_STRING -> {
                List<String> result = new ArrayList<>(totalSize);
                for (Feature f : operands) {
                    result.addAll(f.getStringValues());
                }
                yield Feature.stringFeature(result);
            }
            case Feature.KIND_BYTES -> {
                List<byte[]> result = new ArrayList<>(totalSize);
                for (Feature f : operands) {
                    result.addAll(f.getBytesValues());
                }
                yield Feature.bytesFeature(result);
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported kind for CONCAT: " + firstKind);
        };
    }

    // =============================================================================================
    // 5. GENERIC HELPERS
    // =============================================================================================

    private static int getFeatureSize(@NonNull Feature feature) {
        return switch (feature.getKind()) {
            case Feature.KIND_BOOLEAN -> feature.getBooleanValues().size();
            case Feature.KIND_LONG -> feature.getLongValues().size();
            case Feature.KIND_DOUBLE -> feature.getDoubleValues().size();
            case Feature.KIND_STRING -> feature.getStringValues().size();
            case Feature.KIND_BYTES -> feature.getBytesValues().size();
            default -> 0;
        };
    }

    private static double getDoubleValue(@NonNull Feature feature, int index) {
        return switch (feature.getKind()) {
            case Feature.KIND_DOUBLE -> feature.getDoubleValues().get(index);
            case Feature.KIND_LONG -> feature.getLongValues().get(index).doubleValue();
            case Feature.KIND_BOOLEAN -> feature.getBooleanValues().get(index) ? 1.0 : 0.0;
            default -> throw new IllegalArgumentException("Not a numeric/logical feature");
        };
    }

    private static long getLongValue(@NonNull Feature feature, int index) {
        return switch (feature.getKind()) {
            case Feature.KIND_LONG -> feature.getLongValues().get(index);
            case Feature.KIND_BOOLEAN -> feature.getBooleanValues().get(index) ? 1L : 0L;
            default -> throw new IllegalArgumentException("Not a long/logical feature");
        };
    }

    private static @Feature.Kind int promoteType(
            @Feature.Kind int lhsKind, @Feature.Kind int rhsKind) {
        int lhsBoundIdx = indexOf(KIND_BOUNDS, lhsKind);
        int rhsBoundIdx = indexOf(KIND_BOUNDS, rhsKind);
        Preconditions.checkArgument(lhsBoundIdx >= 0 && rhsBoundIdx >= 0,
                "Unsupported kinds for promotion: %d and %d", lhsKind, rhsKind);
        return KIND_BOUNDS[Math.max(lhsBoundIdx, rhsBoundIdx)];
    }

    // Use a custom primitive indexOf to avoid autoboxing/unboxing overhead of List/Arrays.asList,
    // keeping the type promotion path entirely garbage-free.
    private static int indexOf(@NonNull int[] array, int value) {
        for (int i = 0; i < array.length; i++) {
            if (array[i] == value) {
                return i;
            }
        }
        return -1;
    }

    private static boolean areCompatibleKinds(
            @Feature.Kind int lhsKind, @Feature.Kind int rhsKind) {
        if (isNumericKind(lhsKind) && isNumericKind(rhsKind)) {
            return true;
        }
        return lhsKind == rhsKind;
    }

    private static boolean isNumericKind(@Feature.Kind int kind) {
        return indexOf(KIND_BOUNDS, kind) >= 0;
    }

    private static int getSliceCount(@NonNull Feature feature) {
        @Feature.Kind int kind = feature.getKind();
        Preconditions.checkArgument(kind == Feature.KIND_LONG || kind == Feature.KIND_DOUBLE,
                "Slicing limit must be LONG or DOUBLE");
        Preconditions.checkArgument(getFeatureSize(feature) == 1,
                "Slicing limit must be a scalar");
        if (kind == Feature.KIND_DOUBLE) {
            return (int) feature.getDoubleValues().get(0).doubleValue();
        }
        return feature.getLongValues().get(0).intValue();
    }

    @NonNull
    private static Feature getEmptyDefault(@Feature.Kind int kind) {
        return switch (kind) {
            case Feature.KIND_BOOLEAN -> EMPTY_BOOLEAN_FEATURE;
            case Feature.KIND_LONG -> EMPTY_LONG_FEATURE;
            case Feature.KIND_DOUBLE -> EMPTY_DOUBLE_FEATURE;
            case Feature.KIND_STRING -> EMPTY_STRING_FEATURE;
            case Feature.KIND_BYTES -> EMPTY_BYTES_FEATURE;
            default -> throw new IllegalArgumentException("Unsupported kind for empty feature");
        };
    }

    // --- Element-wise & Reduction Helpers ---

    @NonNull
    private static Feature mapElementWise(
            @NonNull Feature feature,
            @NonNull DoubleUnaryOperator doubleOp,
            @Nullable LongUnaryOperator longOp) {
        @Feature.Kind int kind = feature.getKind();
        validateNumericFeatureKind(kind);
        int size = getFeatureSize(feature);
        if (size == 0) {
            return feature;
        }

        if (longOp == null || kind == Feature.KIND_DOUBLE) {
            double[] result = new double[size];
            for (int i = 0; i < size; i++) {
                result[i] = doubleOp.applyAsDouble(getDoubleValue(feature, i));
            }
            return Feature.doubleFeature(result);
        } else {
            long[] result = new long[size];
            for (int i = 0; i < size; i++) {
                result[i] = longOp.applyAsLong(getLongValue(feature, i));
            }
            return Feature.longFeature(result);
        }
    }

    @NonNull
    private static Feature calculateElementWise(
            @NonNull Feature lhs,
            @NonNull Feature rhs,
            @NonNull DoubleBinaryOperator doubleOp,
            @Nullable LongBinaryOperator longOp) {
        @Feature.Kind int lhsKind = lhs.getKind();
        @Feature.Kind int rhsKind = rhs.getKind();
        validateNumericFeatureKind(lhsKind);
        validateNumericFeatureKind(rhsKind);

        int lhsSize = getFeatureSize(lhs);
        int rhsSize = getFeatureSize(rhs);
        validateOperandSizes(lhsSize, rhsSize, /* allowBothMultivalent= */ false);
        int size = Math.max(lhsSize, rhsSize);

        if (longOp == null || lhsKind == Feature.KIND_DOUBLE || rhsKind == Feature.KIND_DOUBLE) {
            double[] result = new double[size];
            for (int i = 0; i < size; i++) {
                double l = getDoubleValue(lhs, lhsSize == 1 ? 0 : i);
                double r = getDoubleValue(rhs, rhsSize == 1 ? 0 : i);
                result[i] = doubleOp.applyAsDouble(l, r);
            }
            return Feature.doubleFeature(result);
        }

        long[] result = new long[size];
        for (int i = 0; i < size; i++) {
            long l = getLongValue(lhs, lhsSize == 1 ? 0 : i);
            long r = getLongValue(rhs, rhsSize == 1 ? 0 : i);
            result[i] = longOp.applyAsLong(l, r);
        }
        return Feature.longFeature(result);
    }

    @NonNull
    private static Feature compareElementWise(
            @NonNull Feature lhs,
            @NonNull Feature rhs,
            @NonNull DoubleBinaryOperator doubleOp,
            @NonNull LongBinaryOperator longOp) {
        @Feature.Kind int lhsKind = lhs.getKind();
        @Feature.Kind int rhsKind = rhs.getKind();
        validateNumericFeatureKind(lhsKind);
        validateNumericFeatureKind(rhsKind);

        int lhsSize = getFeatureSize(lhs);
        int rhsSize = getFeatureSize(rhs);
        validateOperandSizes(lhsSize, rhsSize, /* allowBothMultivalent= */ true);
        int size = Math.max(lhsSize, rhsSize);

        boolean[] result = new boolean[size];
        if (lhsKind == Feature.KIND_DOUBLE || rhsKind == Feature.KIND_DOUBLE) {
            for (int i = 0; i < size; i++) {
                double l = getDoubleValue(lhs, lhsSize == 1 ? 0 : i);
                double r = getDoubleValue(rhs, rhsSize == 1 ? 0 : i);
                // Float precision robust comparison:
                result[i] = doubleOp.applyAsDouble(l, r) > 0.0;
            }
        } else {
            for (int i = 0; i < size; i++) {
                long l = getLongValue(lhs, lhsSize == 1 ? 0 : i);
                long r = getLongValue(rhs, rhsSize == 1 ? 0 : i);
                result[i] = longOp.applyAsLong(l, r) > 0L;
            }
        }
        return Feature.booleanFeature(result);
    }
    @NonNull
    private static Feature reduceList(
            @NonNull List<Feature> operands,
            @Feature.Kind int promotedKind,
            double initialDouble,
            long initialLong,
            @NonNull DoubleBinaryOperator doubleAccumulator,
            @NonNull LongBinaryOperator longAccumulator) {
        return switch (promotedKind) {
            case Feature.KIND_DOUBLE -> {
                double result = initialDouble;
                for (Feature f : operands) {
                    int size = getFeatureSize(f);
                    for (int i = 0; i < size; i++) {
                        result = doubleAccumulator.applyAsDouble(result, getDoubleValue(f, i));
                    }
                }
                yield Feature.doubleFeature(result);
            }
            case Feature.KIND_LONG, Feature.KIND_BOOLEAN -> {
                long result = initialLong;
                for (Feature f : operands) {
                    int size = getFeatureSize(f);
                    for (int i = 0; i < size; i++) {
                        result = longAccumulator.applyAsLong(result, getLongValue(f, i));
                    }
                }
                yield Feature.longFeature(result);
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported promoted kind for reduction: " + promotedKind);
        };
    }

    @NonNull
    private static Feature calculateListElementWise(
            @NonNull List<Feature> operands,
            int maxSize,
            @Feature.Kind int promotedKind,
            double initialDouble,
            long initialLong,
            @NonNull DoubleBinaryOperator doubleAccumulator,
            @NonNull LongBinaryOperator longAccumulator) {
        return switch (promotedKind) {
            case Feature.KIND_DOUBLE -> {
                double[] result = new double[maxSize];
                for (int i = 0; i < maxSize; i++) {
                    double val = initialDouble;
                    for (Feature f : operands) {
                        val = doubleAccumulator.applyAsDouble(val,
                                getDoubleValue(f, getFeatureSize(f) == 1 ? 0 : i));
                    }
                    result[i] = val;
                }
                yield Feature.doubleFeature(result);
            }
            case Feature.KIND_LONG, Feature.KIND_BOOLEAN -> {
                long[] result = new long[maxSize];
                for (int i = 0; i < maxSize; i++) {
                    long val = initialLong;
                    for (Feature f : operands) {
                        val = longAccumulator.applyAsLong(val,
                                getLongValue(f, getFeatureSize(f) == 1 ? 0 : i));
                    }
                    result[i] = val;
                }
                yield Feature.longFeature(result);
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported promoted kind for element-wise: " + promotedKind);
        };
    }

    // --- Assertions & Validations ---

    private static void validateNumericFeatureKind(@Feature.Kind int kind) {
        Preconditions.checkArgument(isNumericKind(kind), "Unsupported kind");
    }

    private static void validateOperandSizes(
            int lhsSize, int rhsSize, boolean allowBothMultivalent) {
        Preconditions.checkArgument(lhsSize != 0 && rhsSize != 0,
                "Operator does not support empty features");
        if (lhsSize > 1 && rhsSize > 1) {
            Preconditions.checkArgument(allowBothMultivalent,
                    "Operands cannot both be multivalent");
            Preconditions.checkArgument(lhsSize == rhsSize,
                    "Mismatched multivalent feature sizes");
        }
    }

    private static int validateSizesAndGetMaxSize(
            @NonNull List<Feature> operands,
            @NonNull String opName) {
        int maxSize = 1;
        for (Feature f : operands) {
            int size = getFeatureSize(f);
            Preconditions.checkArgument(maxSize <= 1 || size <= 1 || size == maxSize,
                    "Mismatched feature sizes: %d vs %d", size, maxSize);
            maxSize = Math.max(maxSize, size);
        }
        return maxSize;
    }
}
