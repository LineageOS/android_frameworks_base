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
import android.app.people.Feature;
import android.app.people.Operator;

import java.util.List;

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

    @NonNull public static final Feature EMPTY_BOOLEAN = Feature.booleanFeature(List.of());
    @NonNull public static final Feature EMPTY_LONG = Feature.longFeature(List.of());
    @NonNull public static final Feature EMPTY_DOUBLE = Feature.doubleFeature(List.of());

    private FeatureMath() {}

    /** Applies a unary operator to a feature. */
    @NonNull
    public static Feature applyUnary(@NonNull Operator operator, @NonNull Feature feature) {
        @Operator.Type int opType = operator.getType();
        return switch (opType) {
            case Operator.IDENTITY -> feature;
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    /** Applies a binary operator to two features. */
    @NonNull
    public static Feature applyBinary(
            @NonNull Operator operator, @NonNull Feature lhs, @NonNull Feature rhs) {
        @Operator.Type int opType = operator.getType();
        return switch (opType) {
            case Operator.SUB -> sub(lhs, rhs);
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    /** Applies a list operator to a first feature and a list of remaining features. */
    @NonNull
    public static Feature applyList(
            @NonNull Operator operator, @NonNull List<Feature> operands) {
        if (operands.isEmpty()) {
            throw new IllegalArgumentException("List operator requires at least one operand");
        }
        if (operands.size() == 1 && !operator.reduce()) {
            return operands.get(0);
        }
        @Operator.Type int opType = operator.getType();
        return switch (opType) {
            case Operator.SUM -> sum(operands, operator.reduce());
            default -> throw new UnsupportedOperationException(
                    "Operator not implemented: " + opType);
        };
    }

    // --- Binary Implementations ---

    @NonNull
    private static Feature sub(@NonNull Feature lhs, @NonNull Feature rhs) {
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

}
