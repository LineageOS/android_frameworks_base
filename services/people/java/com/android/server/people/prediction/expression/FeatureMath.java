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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleUnaryOperator;
import java.util.function.LongUnaryOperator;

/**
 * Mathematical and logical operations on {@link Feature} objects.
 * Ultra-minimal and highly optimized implementation.
 * TODO(b/503391455): Add remaining operators.
 */
public final class FeatureMath {

    private static final int[] KIND_BOUNDS = {
            Feature.KIND_BOOLEAN,
            Feature.KIND_LONG,
            Feature.KIND_DOUBLE
    };


    private FeatureMath() {}

    /** Applies a unary operator to a feature. */
    @Nullable
    public static Feature applyUnary(@NonNull Operator operator, @Nullable Feature feature) {
        @Operator.Type int opType = operator.getType();
        return switch (opType) {
            case Operator.IDENTITY -> feature;
            case Operator.ABS -> mapElementWise(
                    feature, /* doubleOp= */ Math::abs, /* longOp= */ Math::abs);
            case Operator.SGN -> mapElementWise(
                    feature,
                    /* doubleOp= */ Math::signum,
                    /* longOp= */ x -> x > 0 ? 1L : (x < 0 ? -1L : 0L));
            case Operator.RELU -> mapElementWise(
                    feature,
                    /* doubleOp= */ x -> Math.max(0.0, x),
                    /* longOp= */ x -> Math.max(0L, x));
            case Operator.SIGMOID -> mapElementWise(
                    feature,
                    /* doubleOp= */ x -> 1.0 / (1.0 + Math.exp(-x)),
                    /* longOp= */ null);
            case Operator.LOGIT -> mapElementWise(
                    feature,
                    /* doubleOp= */ x -> Math.log(x / (1.0 - x)),
                    /* longOp= */ null);
            case Operator.NOT -> not(feature);
            case Operator.COUNT -> count(feature);
            case Operator.SORT -> sort(feature);
            case Operator.PRESENT -> present(feature);
            case Operator.ABSENT -> absent(feature);
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    /** Applies a binary operator to two features. */
    @Nullable
    public static Feature applyBinary(
            @NonNull Operator operator, @Nullable Feature lhs, @Nullable Feature rhs) {
        @Operator.Type int opType = operator.getType();
        return switch (opType) {
            case Operator.SUB -> sub(lhs, rhs);
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    /** Applies a list operator to a list of features. */
    @Nullable
    public static Feature applyList(
            @NonNull Operator operator, @NonNull List<Feature> operands) {
        List<Feature> nonNullOperands = new ArrayList<>(operands.size());
        for (Feature f : operands) {
            if (f != null) {
                nonNullOperands.add(f);
            }
        }
        if (nonNullOperands.isEmpty()) {
            return null;
        }
        if (nonNullOperands.size() == 1 && !operator.reduce()) {
            return nonNullOperands.get(0);
        }
        @Operator.Type int opType = operator.getType();
        return switch (opType) {
            case Operator.SUM -> sum(nonNullOperands, operator.reduce());
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    // --- Binary Implementations ---

    @Nullable
    private static Feature sub(@Nullable Feature lhs, @Nullable Feature rhs) {
        if (lhs == null || rhs == null) {
            return null;
        }
        @Feature.Kind int lhsKind = lhs.getKind();
        @Feature.Kind int rhsKind = rhs.getKind();
        int lhsSize = getFeatureSize(lhs);
        int rhsSize = getFeatureSize(rhs);
        if (lhsSize == 0 || rhsSize == 0) {
            throw new IllegalArgumentException("SUB does not support empty features");
        }
        if (lhsSize > 1 && rhsSize > 1) {
            throw new IllegalArgumentException(
                    "SUB does not support both operands being multivalent");
        }
        int size = Math.max(lhsSize, rhsSize);

        @Feature.Kind int promotedKind = promoteType(lhsKind, rhsKind);

        return switch (promotedKind) {
            case Feature.KIND_DOUBLE -> {
                double[] result = new double[size];
                for (int i = 0; i < size; i++) {
                    double l = getDoubleValue(lhs, lhsSize == 1 ? 0 : i);
                    double r = getDoubleValue(rhs, rhsSize == 1 ? 0 : i);
                    result[i] = l - r;
                }
                yield Feature.doubleFeature(result);
            }
            case Feature.KIND_LONG -> {
                long[] result = new long[size];
                for (int i = 0; i < size; i++) {
                    long l = getLongValue(lhs, lhsSize == 1 ? 0 : i);
                    long r = getLongValue(rhs, rhsSize == 1 ? 0 : i);
                    result[i] = l - r;
                }
                yield Feature.longFeature(result);
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported promoted kind for SUB: " + promotedKind);
        };
    }

    // --- List Implementations ---

    @NonNull
    private static Feature sum(@NonNull List<Feature> operands, boolean reduce) {
        // Determine the promoted type across all operands.
        @Feature.Kind int promotedKind = operands.get(0).getKind();
        for (int i = 1; i < operands.size(); i++) {
            promotedKind = promoteType(promotedKind, operands.get(i).getKind());
        }

        if (reduce) {
            return switch (promotedKind) {
                case Feature.KIND_DOUBLE -> {
                    double sum = 0.0;
                    for (Feature f : operands) {
                        int fSize = getFeatureSize(f);
                        for (int i = 0; i < fSize; i++) {
                            sum += getDoubleValue(f, i);
                        }
                    }
                    yield Feature.doubleFeature(sum);
                }
                case Feature.KIND_LONG, Feature.KIND_BOOLEAN -> {
                    long sum = 0L;
                    for (Feature f : operands) {
                        int fSize = getFeatureSize(f);
                        for (int i = 0; i < fSize; i++) {
                            sum += getLongValue(f, i);
                        }
                    }
                    yield Feature.longFeature(sum);
                }
                default -> throw new IllegalArgumentException(
                        "Unsupported promoted kind for SUM: " + promotedKind);
            };
        } else {
            int maxSize = 1;
            int[] sizes = new int[operands.size()];
            for (int i = 0; i < operands.size(); i++) {
                int size = getFeatureSize(operands.get(i));
                if (size == 0) {
                    throw new IllegalArgumentException("SUM does not support empty features");
                }
                sizes[i] = size;
                if (maxSize > 1 && size > 1 && size != maxSize) {
                    throw new IllegalArgumentException(
                            "Mismatched feature sizes: " + size + " vs " + maxSize);
                }
                maxSize = Math.max(maxSize, size);
            }

            return switch (promotedKind) {
                case Feature.KIND_DOUBLE -> {
                    double[] result = new double[maxSize];
                    for (int i = 0; i < maxSize; i++) {
                        double s = 0.0;
                        for (int j = 0; j < operands.size(); j++) {
                            s += getDoubleValue(operands.get(j), sizes[j] == 1 ? 0 : i);
                        }
                        result[i] = s;
                    }
                    yield Feature.doubleFeature(result);
                }
                case Feature.KIND_LONG, Feature.KIND_BOOLEAN -> {
                    long[] result = new long[maxSize];
                    for (int i = 0; i < maxSize; i++) {
                        long s = 0L;
                        for (int j = 0; j < operands.size(); j++) {
                            s += getLongValue(operands.get(j), sizes[j] == 1 ? 0 : i);
                        }
                        result[i] = s;
                    }
                    yield Feature.longFeature(result);
                }
                default -> throw new IllegalArgumentException(
                        "Unsupported promoted kind for SUM: " + promotedKind);
            };
        }
    }

    // --- Helpers ---

    private static void assertNumericFeatureKind(int kind, @NonNull String opName) {
        if (kind != Feature.KIND_DOUBLE
                && kind != Feature.KIND_LONG
                && kind != Feature.KIND_BOOLEAN) {
            throw new IllegalArgumentException(
                    "Unsupported kind for " + opName + ": " + kind);
        }
    }

    private static int getFeatureSize(@NonNull Feature feature) {
        return switch (feature.getKind()) {
            case Feature.KIND_BOOLEAN -> feature.getBooleanValues().size();
            case Feature.KIND_LONG -> feature.getLongValues().size();
            case Feature.KIND_DOUBLE -> feature.getDoubleValues().size();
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
        if (lhsBoundIdx < 0 || rhsBoundIdx < 0) {
            throw new IllegalArgumentException(
                    "Unsupported kinds for promotion: " + lhsKind + " and " + rhsKind);
        }
        return KIND_BOUNDS[Math.max(lhsBoundIdx, rhsBoundIdx)];
    }

    // Use a custom primitive indexOf to avoid autoboxing/unboxing overhead of List/Arrays.asList,
    // keeping the type promotion path entirely garbage-free.
    private static int indexOf(int[] array, int value) {
        for (int i = 0; i < array.length; i++) {
            if (array[i] == value) {
                return i;
            }
        }
        return -1;
    }

    // --- Unary Helper Implementations ---

    @Nullable
    private static Feature mapElementWise(
            @Nullable Feature feature,
            @NonNull DoubleUnaryOperator doubleOp,
            @Nullable LongUnaryOperator longOp) {
        if (feature == null) {
            return null;
        }
        @Feature.Kind int kind = feature.getKind();
        assertNumericFeatureKind(kind, "element-wise mapping");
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
        }

        if (kind == Feature.KIND_LONG || kind == Feature.KIND_BOOLEAN) {
            long[] result = new long[size];
            for (int i = 0; i < size; i++) {
                result[i] = longOp.applyAsLong(getLongValue(feature, i));
            }
            return Feature.longFeature(result);
        }

        throw new IllegalArgumentException(
                "Unsupported kind for element-wise mapping: " + kind);
    }

    @Nullable
    private static Feature not(@Nullable Feature feature) {
        if (feature == null) {
            return null;
        }
        @Feature.Kind int kind = feature.getKind();
        int size = getFeatureSize(feature);
        if (kind != Feature.KIND_BOOLEAN) {
            throw new IllegalArgumentException(
                    "NOT operator only supports BOOLEAN features, got: " + kind);
        }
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
    private static Feature count(@Nullable Feature feature) {
        return Feature.longFeature(feature == null ? 0 : getFeatureSize(feature));
    }

    @Nullable
    private static Feature sort(@Nullable Feature feature) {
        if (feature == null) {
            return null;
        }
        @Feature.Kind int kind = feature.getKind();
        assertNumericFeatureKind(kind, "SORT");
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
                for (int i = 0; i < size; i++) {
                    if (!feature.getBooleanValues().get(i)) {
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

    @NonNull
    private static Feature present(@Nullable Feature feature) {
        return Feature.booleanFeature(feature != null && getFeatureSize(feature) > 0);
    }

    @NonNull
    private static Feature absent(@Nullable Feature feature) {
        return Feature.booleanFeature(feature == null || getFeatureSize(feature) == 0);
    }

}
