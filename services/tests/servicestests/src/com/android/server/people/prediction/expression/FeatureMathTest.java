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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import android.app.people.Feature;
import android.app.people.Operator;
import android.platform.test.annotations.Presubmit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;
import java.util.List;

@RunWith(JUnit4.class)
@Presubmit
public final class FeatureMathTest {

    private static final Operator OP_IDENTITY = new Operator.Builder(Operator.IDENTITY).build();
    private static final Operator OP_ABS = new Operator.Builder(Operator.ABS).build();
    private static final Operator OP_SGN = new Operator.Builder(Operator.SGN).build();
    private static final Operator OP_RELU = new Operator.Builder(Operator.RELU).build();
    private static final Operator OP_SIGMOID = new Operator.Builder(Operator.SIGMOID).build();
    private static final Operator OP_LOGIT = new Operator.Builder(Operator.LOGIT).build();
    private static final Operator OP_NOT = new Operator.Builder(Operator.NOT).build();
    private static final Operator OP_COUNT = new Operator.Builder(Operator.COUNT).build();
    private static final Operator OP_SORT = new Operator.Builder(Operator.SORT).build();
    private static final Operator OP_PRESENT = new Operator.Builder(Operator.PRESENT).build();
    private static final Operator OP_ABSENT = new Operator.Builder(Operator.ABSENT).build();
    private static final Operator OP_SUB = new Operator.Builder(Operator.SUB).build();
    private static final Operator OP_SUM = new Operator.Builder(Operator.SUM).build();
    private static final Operator OP_SUM_REDUCE =
            new Operator.Builder(Operator.SUM).setReduce(true).build();

    // =============================================================================================
    // IDENTITY
    // =============================================================================================

    @Test
    public void testApplyUnary_identity_valid_pass() {
        Feature f = Feature.longFeature(123L, 456L);
        Feature result = FeatureMath.applyUnary(OP_IDENTITY, f);
        assertEquals(f, result);
    }

    @Test
    public void testApplyUnary_identity_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_IDENTITY, null));
    }

    // =============================================================================================
    // ABS (Absolute Value)
    // =============================================================================================

    @Test
    public void testApplyUnary_abs_valid_pass() {
        Feature fLong = Feature.longFeature(-10L, 20L, 0L);
        Feature resLong = FeatureMath.applyUnary(OP_ABS, fLong);
        assertEquals(List.of(10L, 20L, 0L), resLong.getLongValues());

        Feature fDouble = Feature.doubleFeature(-1.5, 2.5, 0.0);
        Feature resDouble = FeatureMath.applyUnary(OP_ABS, fDouble);
        assertEquals(List.of(1.5, 2.5, 0.0), resDouble.getDoubleValues());
    }

    @Test
    public void testApplyUnary_abs_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_ABS, null));
    }

    @Test
    public void testApplyUnary_abs_invalidKind_fail() {
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(IllegalArgumentException.class, () -> FeatureMath.applyUnary(OP_ABS, fString));
    }

    @Test
    public void testApplyUnary_abs_emptyFeature_pass() {
        // Verifies that element-wise mapping on an empty feature returns the feature itself.
        Feature fEmpty = Feature.longFeature(List.of());
        Feature res = FeatureMath.applyUnary(OP_ABS, fEmpty);
        assertEquals(fEmpty, res);
    }

    // =============================================================================================
    // SGN (Signum)
    // =============================================================================================

    @Test
    public void testApplyUnary_sgn_valid_pass() {
        Feature fLong = Feature.longFeature(-10L, 20L, 0L);
        Feature resLong = FeatureMath.applyUnary(OP_SGN, fLong);
        assertEquals(List.of(-1L, 1L, 0L), resLong.getLongValues());

        Feature fDouble = Feature.doubleFeature(-1.5, 2.5, 0.0);
        Feature resDouble = FeatureMath.applyUnary(OP_SGN, fDouble);
        assertEquals(List.of(-1.0, 1.0, 0.0), resDouble.getDoubleValues());
    }

    @Test
    public void testApplyUnary_sgn_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_SGN, null));
    }

    @Test
    public void testApplyUnary_sgn_invalidKind_fail() {
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(IllegalArgumentException.class, () -> FeatureMath.applyUnary(OP_SGN, fString));
    }

    // =============================================================================================
    // RELU
    // =============================================================================================

    @Test
    public void testApplyUnary_relu_valid_pass() {
        Feature fLong = Feature.longFeature(-10L, 20L, 0L);
        Feature resLong = FeatureMath.applyUnary(OP_RELU, fLong);
        assertEquals(List.of(0L, 20L, 0L), resLong.getLongValues());

        Feature fDouble = Feature.doubleFeature(-1.5, 2.5, 0.0);
        Feature resDouble = FeatureMath.applyUnary(OP_RELU, fDouble);
        assertEquals(List.of(0.0, 2.5, 0.0), resDouble.getDoubleValues());
    }

    @Test
    public void testApplyUnary_relu_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_RELU, null));
    }

    @Test
    public void testApplyUnary_relu_invalidKind_fail() {
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(
                IllegalArgumentException.class, () -> FeatureMath.applyUnary(OP_RELU, fString));
    }

    // =============================================================================================
    // SIGMOID
    // =============================================================================================

    @Test
    public void testApplyUnary_sigmoid_valid_pass() {
        Feature f = Feature.doubleFeature(0.0);
        Feature res = FeatureMath.applyUnary(OP_SIGMOID, f);
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(0.5, res.getDoubleValues().get(0), 0.00001);
    }

    @Test
    public void testApplyUnary_sigmoid_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_SIGMOID, null));
    }

    @Test
    public void testApplyUnary_sigmoid_invalidKind_fail() {
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(
                IllegalArgumentException.class, () -> FeatureMath.applyUnary(OP_SIGMOID, fString));
    }

    // =============================================================================================
    // LOGIT
    // =============================================================================================

    @Test
    public void testApplyUnary_logit_valid_pass() {
        Feature f = Feature.doubleFeature(0.5);
        Feature res = FeatureMath.applyUnary(OP_LOGIT, f);
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(0.0, res.getDoubleValues().get(0), 0.00001);
    }

    @Test
    public void testApplyUnary_logit_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_LOGIT, null));
    }

    @Test
    public void testApplyUnary_logit_invalidKind_fail() {
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(
                IllegalArgumentException.class, () -> FeatureMath.applyUnary(OP_LOGIT, fString));
    }

    // =============================================================================================
    // NOT
    // =============================================================================================

    @Test
    public void testApplyUnary_not_valid_pass() {
        Feature f = Feature.booleanFeature(true, false);
        Feature res = FeatureMath.applyUnary(OP_NOT, f);
        assertEquals(List.of(false, true), res.getBooleanValues());
    }

    @Test
    public void testApplyUnary_not_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_NOT, null));
    }

    @Test
    public void testApplyUnary_not_invalidKind_fail() {
        Feature fLong = Feature.longFeature(10L);
        assertThrows(IllegalArgumentException.class, () -> FeatureMath.applyUnary(OP_NOT, fLong));
    }

    @Test
    public void testApplyUnary_not_emptyFeature_pass() {
        // Verifies that NOT on an empty boolean feature returns the feature itself.
        Feature fEmpty = Feature.booleanFeature(List.of());
        Feature res = FeatureMath.applyUnary(OP_NOT, fEmpty);
        assertEquals(fEmpty, res);
    }

    // =============================================================================================
    // COUNT
    // =============================================================================================

    @Test
    public void testApplyUnary_count_valid_pass() {
        Feature f = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyUnary(OP_COUNT, f);
        assertEquals(List.of(3L), res.getLongValues());
    }

    @Test
    public void testApplyUnary_count_nullInput_pass() {
        Feature res = FeatureMath.applyUnary(OP_COUNT, null);
        assertNotNull(res);
        assertEquals(List.of(0L), res.getLongValues());
    }

    // =============================================================================================
    // SORT
    // =============================================================================================

    @Test
    public void testApplyUnary_sort_valid_pass() {
        Feature fLong = Feature.longFeature(30L, 10L, 20L);
        Feature resLong = FeatureMath.applyUnary(OP_SORT, fLong);
        assertEquals(List.of(10L, 20L, 30L), resLong.getLongValues());

        Feature fDouble = Feature.doubleFeature(3.5, 1.5, 2.5);
        Feature resDouble = FeatureMath.applyUnary(OP_SORT, fDouble);
        assertEquals(List.of(1.5, 2.5, 3.5), resDouble.getDoubleValues());
    }

    @Test
    public void testApplyUnary_sort_nullInput_pass() {
        assertNull(FeatureMath.applyUnary(OP_SORT, null));
    }

    @Test
    public void testApplyUnary_sort_invalidKind_fail() {
        Feature fString = Feature.stringFeature(List.of("b", "a"));
        assertThrows(
                IllegalArgumentException.class, () -> FeatureMath.applyUnary(OP_SORT, fString));
    }

    @Test
    public void testApplyUnary_sort_boolean_pass() {
        // Verifies that SORT correctly orders boolean values (false before true).
        Feature fBool = Feature.booleanFeature(true, false, true, false);
        Feature resBool = FeatureMath.applyUnary(OP_SORT, fBool);
        assertEquals(List.of(false, false, true, true), resBool.getBooleanValues());
    }

    @Test
    public void testApplyUnary_sort_emptyOrSingleFeature_pass() {
        // Verifies that SORT on empty or single-element features returns the feature itself.
        Feature fEmpty = Feature.longFeature(List.of());
        assertEquals(fEmpty, FeatureMath.applyUnary(OP_SORT, fEmpty));

        Feature fSingle = Feature.longFeature(10L);
        assertEquals(fSingle, FeatureMath.applyUnary(OP_SORT, fSingle));
    }

    // =============================================================================================
    // PRESENT
    // =============================================================================================

    @Test
    public void testApplyUnary_present_valid_pass() {
        Feature f1 = Feature.longFeature(10L);
        Feature res1 = FeatureMath.applyUnary(OP_PRESENT, f1);
        assertEquals(List.of(true), res1.getBooleanValues());

        Feature f2 = Feature.longFeature(List.of());
        Feature res2 = FeatureMath.applyUnary(OP_PRESENT, f2);
        assertEquals(List.of(false), res2.getBooleanValues());
    }

    @Test
    public void testApplyUnary_present_nullInput_pass() {
        Feature res = FeatureMath.applyUnary(OP_PRESENT, null);
        assertNotNull(res);
        assertEquals(List.of(false), res.getBooleanValues());
    }

    // =============================================================================================
    // ABSENT
    // =============================================================================================

    @Test
    public void testApplyUnary_absent_valid_pass() {
        Feature f1 = Feature.longFeature(10L);
        Feature res1 = FeatureMath.applyUnary(OP_ABSENT, f1);
        assertEquals(List.of(false), res1.getBooleanValues());

        Feature f2 = Feature.longFeature(List.of());
        Feature res2 = FeatureMath.applyUnary(OP_ABSENT, f2);
        assertEquals(List.of(true), res2.getBooleanValues());
    }

    @Test
    public void testApplyUnary_absent_nullInput_pass() {
        Feature res = FeatureMath.applyUnary(OP_ABSENT, null);
        assertNotNull(res);
        assertEquals(List.of(true), res.getBooleanValues());
    }

    // =============================================================================================
    // SUB (Binary Operator)
    // =============================================================================================

    @Test
    public void testApplyBinary_sub_valid_pass() {
        Feature fLong1 = Feature.longFeature(30L);
        Feature fLong2 = Feature.longFeature(10L, 20L);

        // Scalar - Scalar
        Feature res1 = FeatureMath.applyBinary(OP_SUB, fLong1, Feature.longFeature(10L));
        assertEquals(List.of(20L), res1.getLongValues());

        // Multivalent - Scalar (Broadcasting)
        Feature res2 = FeatureMath.applyBinary(OP_SUB, fLong2, fLong1);
        assertEquals(List.of(-20L, -10L), res2.getLongValues());
    }

    @Test
    public void testApplyBinary_sub_nullInput_pass() {
        Feature f = Feature.longFeature(10L);
        assertNull(FeatureMath.applyBinary(OP_SUB, null, f));
        assertNull(FeatureMath.applyBinary(OP_SUB, f, null));
        assertNull(FeatureMath.applyBinary(OP_SUB, null, null));
    }

    @Test
    public void testApplyBinary_sub_emptyFeature_fail() {
        Feature f = Feature.longFeature(10L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_SUB, Feature.longFeature(List.of()), f));
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_SUB, f, Feature.longFeature(List.of())));
    }

    @Test
    public void testApplyBinary_sub_bothMultivalent_fail() {
        Feature fLong2Val = Feature.longFeature(10L, 20L);
        Feature fLong3Val = Feature.longFeature(10L, 20L, 30L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_SUB, fLong2Val, fLong3Val));
    }

    @Test
    public void testApplyBinary_sub_unpromotableKinds_fail() {
        Feature fLong = Feature.longFeature(10L);
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_SUB, fLong, fString));
    }

    @Test
    public void testApplyBinary_sub_double_pass() {
        // Verifies SUB operation with double features, including broadcasting.
        Feature fDouble1 = Feature.doubleFeature(3.5);
        Feature fDouble2 = Feature.doubleFeature(1.0, 2.0);

        Feature res = FeatureMath.applyBinary(OP_SUB, fDouble2, fDouble1);
        assertEquals(List.of(-2.5, -1.5), res.getDoubleValues());
    }

    // =============================================================================================
    // SUM (List Operator)
    // =============================================================================================

    @Test
    public void testApplyList_sum_valid_pass() {
        Feature fLong1 = Feature.longFeature(10L);
        Feature fLong2 = Feature.longFeature(20L, 30L);

        // Element-Wise SUM (reduce = false)
        Feature res1 = FeatureMath.applyList(OP_SUM, List.of(fLong1, fLong2));
        assertEquals(List.of(30L, 40L), res1.getLongValues());

        // Reduce SUM (reduce = true)
        Feature res2 = FeatureMath.applyList(OP_SUM_REDUCE, List.of(fLong1, fLong2));
        assertEquals(List.of(60L), res2.getLongValues());
    }

    @Test
    public void testApplyList_sum_nullInput_pass() {
        Feature f = Feature.longFeature(10L);

        // SUM(null, f) reduces to SUM(f) -> f
        Feature res1 = FeatureMath.applyList(OP_SUM, Arrays.asList(null, f));
        assertNotNull(res1);
        assertEquals(List.of(10L), res1.getLongValues());

        // SUM(null, null) -> null
        assertNull(FeatureMath.applyList(OP_SUM, Arrays.asList(null, null)));
    }

    @Test
    public void testApplyList_sum_emptyFeature_fail() {
        Feature f = Feature.longFeature(10L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_SUM, List.of(Feature.longFeature(List.of()), f)));
    }

    @Test
    public void testApplyList_sum_mismatchedSizes_fail() {
        Feature fLong2Val = Feature.longFeature(10L, 20L);
        Feature fLong3Val = Feature.longFeature(10L, 20L, 30L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_SUM, List.of(fLong2Val, fLong3Val)));
    }

    @Test
    public void testApplyList_sum_unpromotableKinds_fail() {
        Feature fLong = Feature.longFeature(10L);
        Feature fString = Feature.stringFeature(List.of("a"));

        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_SUM, List.of(fLong, fString)));
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_SUM_REDUCE, List.of(fLong, fString)));
    }

    @Test
    public void testApplyList_sum_double_pass() {
        // Verifies SUM operation with double features.
        Feature fDouble1 = Feature.doubleFeature(1.5);
        Feature fDouble2 = Feature.doubleFeature(2.0, 3.0);

        Feature res1 = FeatureMath.applyList(OP_SUM, List.of(fDouble1, fDouble2));
        assertEquals(List.of(3.5, 4.5), res1.getDoubleValues());

        Feature res2 = FeatureMath.applyList(OP_SUM_REDUCE, List.of(fDouble1, fDouble2));
        assertEquals(List.of(6.5), res2.getDoubleValues());
    }

    @Test
    public void testApplyList_sum_boolean_pass() {
        // Verifies SUM operation with boolean features (promoted to long).
        Feature fBool1 = Feature.booleanFeature(true);
        Feature fBool2 = Feature.booleanFeature(false, true);

        Feature res1 = FeatureMath.applyList(OP_SUM, List.of(fBool1, fBool2));
        assertEquals(List.of(1L, 2L), res1.getLongValues());

        Feature res2 = FeatureMath.applyList(OP_SUM_REDUCE, List.of(fBool1, fBool2));
        assertEquals(List.of(2L), res2.getLongValues());
    }

    @Test
    public void testApplyList_sum_singleElementReduce_pass() {
        // Verifies that a single multivalent feature is correctly reduced when reduce=true.
        Feature fLong = Feature.longFeature(10L, 20L);
        Feature res = FeatureMath.applyList(OP_SUM_REDUCE, List.of(fLong));
        assertEquals(List.of(30L), res.getLongValues());
    }
}
