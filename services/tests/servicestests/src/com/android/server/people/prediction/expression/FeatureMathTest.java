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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import android.app.people.Feature;
import android.app.people.Operator;
import android.platform.test.annotations.Presubmit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;
import java.util.Collections;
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
    private static final Operator OP_PRODUCT = new Operator.Builder(Operator.PRODUCT).build();
    private static final Operator OP_PRODUCT_REDUCE =
            new Operator.Builder(Operator.PRODUCT).setReduce(true).build();
    private static final Operator OP_MEAN = new Operator.Builder(Operator.MEAN).build();
    private static final Operator OP_MEDIAN = new Operator.Builder(Operator.MEDIAN).build();
    private static final Operator OP_MIN = new Operator.Builder(Operator.MIN).build();
    private static final Operator OP_MIN_REDUCE =
            new Operator.Builder(Operator.MIN).setReduce(true).build();
    private static final Operator OP_MAX = new Operator.Builder(Operator.MAX).build();
    private static final Operator OP_MAX_REDUCE =
            new Operator.Builder(Operator.MAX).setReduce(true).build();
    private static final Operator OP_AND = new Operator.Builder(Operator.AND).build();
    private static final Operator OP_AND_REDUCE =
            new Operator.Builder(Operator.AND).setReduce(true).build();
    private static final Operator OP_OR = new Operator.Builder(Operator.OR).build();
    private static final Operator OP_OR_REDUCE =
            new Operator.Builder(Operator.OR).setReduce(true).build();
    private static final Operator OP_CONCAT = new Operator.Builder(Operator.CONCAT).build();
    private static final Operator OP_DIV = new Operator.Builder(Operator.DIV).build();
    private static final Operator OP_POW = new Operator.Builder(Operator.POW).build();
    private static final Operator OP_LOG = new Operator.Builder(Operator.LOG).build();
    private static final Operator OP_EQ = new Operator.Builder(Operator.EQ).build();
    private static final Operator OP_NE = new Operator.Builder(Operator.NE).build();
    private static final Operator OP_LT = new Operator.Builder(Operator.LT).build();
    private static final Operator OP_LE = new Operator.Builder(Operator.LE).build();
    private static final Operator OP_GT = new Operator.Builder(Operator.GT).build();
    private static final Operator OP_GE = new Operator.Builder(Operator.GE).build();
    private static final Operator OP_ANY_IN = new Operator.Builder(Operator.ANY_IN).build();
    private static final Operator OP_ALL_IN = new Operator.Builder(Operator.ALL_IN).build();
    private static final Operator OP_REGEX_MATCH =
            new Operator.Builder(Operator.REGEX_MATCH).build();
    private static final Operator OP_FIRST_N = new Operator.Builder(Operator.FIRST_N).build();
    private static final Operator OP_LAST_N = new Operator.Builder(Operator.LAST_N).build();
    private static final Operator OP_TAKE_IF = new Operator.Builder(Operator.TAKE_IF).build();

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
    public void testApplyUnary_abs_long_pass() {
        Feature fLong = Feature.longFeature(-10L, 20L, 0L);
        Feature resLong = FeatureMath.applyUnary(OP_ABS, fLong);
        assertEquals(List.of(10L, 20L, 0L), resLong.getLongValues());
    }

    @Test
    public void testApplyUnary_abs_double_pass() {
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
    public void testApplyUnary_sgn_long_pass() {
        Feature fLong = Feature.longFeature(-10L, 20L, 0L);
        Feature resLong = FeatureMath.applyUnary(OP_SGN, fLong);
        assertEquals(List.of(-1L, 1L, 0L), resLong.getLongValues());
    }

    @Test
    public void testApplyUnary_sgn_double_pass() {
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
    public void testApplyUnary_relu_long_pass() {
        Feature fLong = Feature.longFeature(-10L, 20L, 0L);
        Feature resLong = FeatureMath.applyUnary(OP_RELU, fLong);
        assertEquals(List.of(0L, 20L, 0L), resLong.getLongValues());
    }

    @Test
    public void testApplyUnary_relu_double_pass() {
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
    public void testApplyUnary_sort_long_pass() {
        Feature fLong = Feature.longFeature(30L, 10L, 20L);
        Feature resLong = FeatureMath.applyUnary(OP_SORT, fLong);
        assertEquals(List.of(10L, 20L, 30L), resLong.getLongValues());
    }

    @Test
    public void testApplyUnary_sort_double_pass() {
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
    public void testApplyUnary_present_nonEmpty_pass() {
        Feature f = Feature.longFeature(10L);
        Feature res = FeatureMath.applyUnary(OP_PRESENT, f);
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyUnary_present_empty_pass() {
        Feature f = Feature.longFeature(List.of());
        Feature res = FeatureMath.applyUnary(OP_PRESENT, f);
        assertEquals(List.of(false), res.getBooleanValues());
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
    public void testApplyUnary_absent_nonEmpty_pass() {
        Feature f = Feature.longFeature(10L);
        Feature res = FeatureMath.applyUnary(OP_ABSENT, f);
        assertEquals(List.of(false), res.getBooleanValues());
    }

    @Test
    public void testApplyUnary_absent_empty_pass() {
        Feature f = Feature.longFeature(List.of());
        Feature res = FeatureMath.applyUnary(OP_ABSENT, f);
        assertEquals(List.of(true), res.getBooleanValues());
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
    public void testApplyBinary_sub_scalarScalar_pass() {
        Feature f1 = Feature.longFeature(30L);
        Feature f2 = Feature.longFeature(10L);
        Feature res = FeatureMath.applyBinary(OP_SUB, f1, f2);
        assertEquals(List.of(20L), res.getLongValues());
    }

    @Test
    public void testApplyBinary_sub_multivalentScalar_pass() {
        Feature fMultivalent = Feature.longFeature(10L, 20L);
        Feature fScalar = Feature.longFeature(30L);
        Feature res = FeatureMath.applyBinary(OP_SUB, fMultivalent, fScalar);
        assertEquals(List.of(-20L, -10L), res.getLongValues());
    }

    @Test
    public void testApplyBinary_sub_nullLhs_pass() {
        Feature f = Feature.longFeature(10L);
        assertNull(FeatureMath.applyBinary(OP_SUB, null, f));
    }

    @Test
    public void testApplyBinary_sub_nullRhs_pass() {
        Feature f = Feature.longFeature(10L);
        assertNull(FeatureMath.applyBinary(OP_SUB, f, null));
    }

    @Test
    public void testApplyBinary_sub_nullBoth_pass() {
        assertNull(FeatureMath.applyBinary(OP_SUB, null, null));
    }

    @Test
    public void testApplyBinary_sub_emptyLhs_fail() {
        Feature f = Feature.longFeature(10L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_SUB, Feature.longFeature(List.of()), f));
    }

    @Test
    public void testApplyBinary_sub_emptyRhs_fail() {
        Feature f = Feature.longFeature(10L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_SUB, f, Feature.longFeature(List.of())));
    }

    @Test
    public void testApplyBinary_sub_bothMultivalent_fail() {
        Feature f1 = Feature.longFeature(10L, 20L);
        Feature f2 = Feature.longFeature(10L, 20L, 30L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_SUB, f1, f2));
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
    // DIV (Division)
    // =============================================================================================

    @Test
    public void testApplyBinary_div_scalarScalar_pass() {
        Feature f1 = Feature.longFeature(30L);
        Feature f2 = Feature.longFeature(10L);
        Feature res = FeatureMath.applyBinary(OP_DIV, f1, f2);
        assertEquals(List.of(3L), res.getLongValues());
    }

    @Test
    public void testApplyBinary_div_multivalentScalar_pass() {
        Feature fMultivalent = Feature.longFeature(10L, 20L);
        Feature fScalar = Feature.doubleFeature(4.0);
        Feature res = FeatureMath.applyBinary(OP_DIV, fMultivalent, fScalar);
        assertEquals(List.of(2.5, 5.0), res.getDoubleValues());
    }

    @Test
    public void testApplyBinary_div_nullLhs_pass() {
        Feature f = Feature.longFeature(10L);
        assertNull(FeatureMath.applyBinary(OP_DIV, null, f));
    }

    @Test
    public void testApplyBinary_div_nullRhs_pass() {
        Feature f = Feature.longFeature(10L);
        assertNull(FeatureMath.applyBinary(OP_DIV, f, null));
    }

    @Test
    public void testApplyBinary_div_bothMultivalent_fail() {
        Feature f1 = Feature.longFeature(10L, 20L);
        Feature f2 = Feature.longFeature(2L, 4L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_DIV, f1, f2));
    }

    @Test
    public void testApplyBinary_div_divisionByZero_fail() {
        Feature f1 = Feature.longFeature(10L);
        Feature f2 = Feature.longFeature(0L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_DIV, f1, f2));
    }

    // =============================================================================================
    // POW (Power)
    // =============================================================================================

    @Test
    public void testApplyBinary_pow_multivalentScalar_pass() {
        Feature fLong = Feature.longFeature(2L, 3L);
        Feature fScalar = Feature.longFeature(2L);
        Feature res = FeatureMath.applyBinary(OP_POW, fLong, fScalar);
        assertEquals(List.of(4.0, 9.0), res.getDoubleValues());
    }

    @Test
    public void testApplyBinary_pow_nullInput_pass() {
        Feature f = Feature.longFeature(10L);
        assertNull(FeatureMath.applyBinary(OP_POW, null, f));
    }

    // =============================================================================================
    // LOG (Logarithm)
    // =============================================================================================

    @Test
    public void testApplyBinary_log_multivalentScalar_pass() {
        Feature fLong = Feature.longFeature(100L, 1000L);
        Feature fScalar = Feature.longFeature(10L);
        Feature res = FeatureMath.applyBinary(OP_LOG, fLong, fScalar);
        assertEquals(2, res.getDoubleValues().size());
        assertEquals(2.0, res.getDoubleValues().get(0), 0.00001);
        assertEquals(3.0, res.getDoubleValues().get(1), 0.00001);
    }

    @Test
    public void testApplyBinary_log_nullInput_pass() {
        Feature f = Feature.longFeature(10L);
        assertNull(FeatureMath.applyBinary(OP_LOG, null, f));
    }

    // =============================================================================================
    // EQ (Equality)
    // =============================================================================================

    @Test
    public void testApplyBinary_eq_numericScalar_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_EQ, Feature.longFeature(10L), Feature.longFeature(10L));
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_numericMultivalent_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_EQ, Feature.doubleFeature(10.0, 20.0), Feature.doubleFeature(20.0));
        assertEquals(List.of(false, true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_numericBoth_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_EQ, Feature.longFeature(10L, 20L), Feature.longFeature(10L, 30L));
        assertEquals(List.of(true, false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_stringBoth_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_EQ, Feature.stringFeature("a", "b"), Feature.stringFeature("a", "c"));
        assertEquals(List.of(true, false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_bytes_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_EQ,
                Feature.bytesFeature(new byte[]{1}, new byte[]{2}),
                Feature.bytesFeature(new byte[]{1}, new byte[]{3}));
        assertEquals(List.of(true, false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_mismatchedKinds_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_EQ, Feature.stringFeature("10"), Feature.longFeature(10L));
        assertEquals(List.of(false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_nullInput_pass() {
        Feature f = Feature.longFeature(10L, 20L);
        // Null LHS compared with vector of size 2 broadcasts null to [false, false]
        Feature res = FeatureMath.applyBinary(OP_EQ, null, f);
        assertEquals(List.of(false, false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_bothNull_pass() {
        Feature res = FeatureMath.applyBinary(OP_EQ, null, null);
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_doublePrecisionWithinEpsilon_pass() {
        // 10.0 and 10.0000000001 are within 1e-9 epsilon tolerance, so they should be equal
        Feature res = FeatureMath.applyBinary(
                OP_EQ, Feature.doubleFeature(10.0), Feature.doubleFeature(10.0000000001));
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_doublePrecisionOutsideEpsilon_pass() {
        // 10.0 and 10.0000001 are outside epsilon tolerance, so they should be unequal
        Feature resDiff = FeatureMath.applyBinary(
                OP_EQ, Feature.doubleFeature(10.0), Feature.doubleFeature(10.0000001));
        assertEquals(List.of(false), resDiff.getBooleanValues());
    }

    @Test
    public void testApplyBinary_eq_mismatchedSizes_fail() {
        Feature f1 = Feature.longFeature(10L, 20L);
        Feature f2 = Feature.longFeature(10L, 20L, 30L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_EQ, f1, f2));
    }

    // =============================================================================================
    // NE (Inequality)
    // =============================================================================================

    @Test
    public void testApplyBinary_ne_numericBoth_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_NE, Feature.longFeature(10L, 20L), Feature.longFeature(10L, 30L));
        assertEquals(List.of(false, true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_ne_stringBoth_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_NE, Feature.stringFeature("a", "b"), Feature.stringFeature("a", "c"));
        assertEquals(List.of(false, true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_ne_mismatchedKinds_pass() {
        Feature res = FeatureMath.applyBinary(
                OP_NE, Feature.stringFeature("10"), Feature.longFeature(10L));
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_ne_nullInput_pass() {
        Feature f = Feature.longFeature(10L, 20L);
        Feature res = FeatureMath.applyBinary(OP_NE, null, f);
        assertEquals(List.of(true, true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_ne_bothNull_pass() {
        Feature res = FeatureMath.applyBinary(OP_NE, null, null);
        assertEquals(List.of(false), res.getBooleanValues());
    }

    // =============================================================================================
    // LT (Less Than)
    // =============================================================================================

    @Test
    public void testApplyBinary_lt_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.longFeature(20L);
        Feature res = FeatureMath.applyBinary(OP_LT, f1, f2);
        assertEquals(List.of(true, false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_lt_invalidKind_fail() {
        Feature fString = Feature.stringFeature("a");
        Feature fLong = Feature.longFeature(10L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_LT, fString, fLong));
    }

    // =============================================================================================
    // LE (Less Than or Equal)
    // =============================================================================================

    @Test
    public void testApplyBinary_le_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.longFeature(30L);
        Feature res = FeatureMath.applyBinary(OP_LE, f1, f2);
        assertEquals(List.of(true, true), res.getBooleanValues());
    }

    // =============================================================================================
    // GT (Greater Than)
    // =============================================================================================

    @Test
    public void testApplyBinary_gt_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.longFeature(20L);
        Feature res = FeatureMath.applyBinary(OP_GT, f1, f2);
        assertEquals(List.of(false, true), res.getBooleanValues());
    }

    // =============================================================================================
    // GE (Greater Than or Equal)
    // =============================================================================================

    @Test
    public void testApplyBinary_ge_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.longFeature(10L);
        Feature res = FeatureMath.applyBinary(OP_GE, f1, f2);
        assertEquals(List.of(true, true), res.getBooleanValues());
    }

    // =============================================================================================
    // ANY_IN (Set Membership - Existential)
    // =============================================================================================

    @Test
    public void testApplyBinary_anyIn_numericMatch_pass() {
        Feature lhs = Feature.longFeature(10L, 20L);
        Feature rhs = Feature.longFeature(20L, 30L, 40L);
        Feature res = FeatureMath.applyBinary(OP_ANY_IN, lhs, rhs);
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_anyIn_numericNoMatch_pass() {
        Feature lhs = Feature.longFeature(10L, 20L);
        Feature rhs = Feature.longFeature(30L, 40L);
        Feature res = FeatureMath.applyBinary(OP_ANY_IN, lhs, rhs);
        assertEquals(List.of(false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_anyIn_stringMatch_pass() {
        Feature lhs = Feature.stringFeature("a", "b");
        Feature rhs = Feature.stringFeature("b", "c");
        Feature res = FeatureMath.applyBinary(OP_ANY_IN, lhs, rhs);
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_anyIn_nullLhs_pass() {
        Feature f = Feature.longFeature(10L, 20L);
        Feature resNullLhs = FeatureMath.applyBinary(OP_ANY_IN, null, f);
        assertEquals(List.of(false), resNullLhs.getBooleanValues());
    }

    @Test
    public void testApplyBinary_anyIn_nullRhs_pass() {
        Feature f = Feature.longFeature(10L, 20L);
        Feature resNullRhs = FeatureMath.applyBinary(OP_ANY_IN, f, null);
        assertEquals(List.of(false), resNullRhs.getBooleanValues());
    }

    @Test
    public void testApplyBinary_anyIn_bothNull_pass() {
        Feature resNullBoth = FeatureMath.applyBinary(OP_ANY_IN, null, null);
        assertEquals(List.of(false), resNullBoth.getBooleanValues());
    }

    // =============================================================================================
    // ALL_IN (Set Membership - Universal)
    // =============================================================================================

    @Test
    public void testApplyBinary_allIn_numericMatch_pass() {
        Feature lhs = Feature.longFeature(10L, 20L);
        Feature rhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_ALL_IN, lhs, rhs);
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_allIn_numericNoMatch_pass() {
        Feature lhs = Feature.longFeature(10L, 20L);
        Feature rhs = Feature.longFeature(10L, 30L);
        Feature res = FeatureMath.applyBinary(OP_ALL_IN, lhs, rhs);
        assertEquals(List.of(false), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_allIn_nullLhs_pass() {
        Feature f = Feature.longFeature(10L, 20L);
        Feature resNullLhs = FeatureMath.applyBinary(OP_ALL_IN, null, f);
        assertEquals(List.of(true), resNullLhs.getBooleanValues());
    }

    @Test
    public void testApplyBinary_allIn_nullRhs_pass() {
        Feature f = Feature.longFeature(10L, 20L);
        Feature resNullRhs = FeatureMath.applyBinary(OP_ALL_IN, f, null);
        assertEquals(List.of(false), resNullRhs.getBooleanValues());
    }

    @Test
    public void testApplyBinary_allIn_bothNull_pass() {
        Feature resNullBoth = FeatureMath.applyBinary(OP_ALL_IN, null, null);
        assertEquals(List.of(true), resNullBoth.getBooleanValues());
    }

    // =============================================================================================
    // REGEX_MATCH
    // =============================================================================================

    @Test
    public void testApplyBinary_regexMatch_valid_pass() {
        Feature lhs = Feature.stringFeature("apple", "banana", "apricot");
        Feature rhs = Feature.stringFeature("ap.*");
        Feature res = FeatureMath.applyBinary(OP_REGEX_MATCH, lhs, rhs);
        assertEquals(List.of(true, false, true), res.getBooleanValues());
    }

    @Test
    public void testApplyBinary_regexMatch_nullInput_pass() {
        Feature f = Feature.stringFeature("pattern");
        assertNull(FeatureMath.applyBinary(OP_REGEX_MATCH, null, f));
    }

    @Test
    public void testApplyBinary_regexMatch_invalidKind_fail() {
        Feature fLong = Feature.longFeature(10L);
        Feature fString = Feature.stringFeature("pattern");
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_REGEX_MATCH, fLong, fString));
    }

    @Test
    public void testApplyBinary_regexMatch_malformedRegex_fail() {
        Feature lhs = Feature.stringFeature("apple");
        Feature malformedRhs = Feature.stringFeature("[apple");
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_REGEX_MATCH, lhs, malformedRhs));
    }

    @Test
    public void testApplyBinary_regexMatch_regexTooLong_fail() {
        Feature lhs = Feature.stringFeature("apple");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 101; i++) {
            sb.append('a');
        }
        Feature tooLongRhs = Feature.stringFeature(sb.toString());
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_REGEX_MATCH, lhs, tooLongRhs));
    }

    // =============================================================================================
    // FIRST_N (Slicing - Start)
    // =============================================================================================

    @Test
    public void testApplyBinary_firstN_valid_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.longFeature(2L));
        assertEquals(List.of(10L, 20L), res.getLongValues());
    }

    @Test
    public void testApplyBinary_firstN_zero_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.longFeature(0L));
        assertEquals(List.of(), res.getLongValues());
    }

    @Test
    public void testApplyBinary_firstN_doubleLimitFloored_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.doubleFeature(2.7));
        assertEquals(List.of(10L, 20L), res.getLongValues());
    }

    @Test
    public void testApplyBinary_firstN_stringLimit_fail() {
        Feature lhs = Feature.longFeature(10L, 20L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.stringFeature("2")));
    }

    @Test
    public void testApplyBinary_firstN_booleanLimit_fail() {
        Feature lhs = Feature.longFeature(10L, 20L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.booleanFeature(true)));
    }

    @Test
    public void testApplyBinary_firstN_limitLargerThanSize_returnsOriginal_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.longFeature(5L));
        assertSame(lhs, res);
    }

    @Test
    public void testApplyBinary_firstN_negativeLimit_returnsEmpty_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.longFeature(-2L));
        assertEquals(List.of(), res.getLongValues());
    }

    @Test
    public void testApplyBinary_firstN_emptyLhs_returnsEmpty_pass() {
        Feature lhs = Feature.longFeature(List.of());
        Feature res = FeatureMath.applyBinary(OP_FIRST_N, lhs, Feature.longFeature(2L));
        assertEquals(List.of(), res.getLongValues());
    }

    // =============================================================================================
    // LAST_N (Slicing - End)
    // =============================================================================================

    @Test
    public void testApplyBinary_lastN_valid_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_LAST_N, lhs, Feature.longFeature(2L));
        assertEquals(List.of(20L, 30L), res.getLongValues());
    }

    @Test
    public void testApplyBinary_lastN_limitLargerThanSize_returnsOriginal_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_LAST_N, lhs, Feature.longFeature(5L));
        assertSame(lhs, res);
    }

    @Test
    public void testApplyBinary_lastN_negativeLimit_returnsEmpty_pass() {
        Feature lhs = Feature.longFeature(10L, 20L, 30L);
        Feature res = FeatureMath.applyBinary(OP_LAST_N, lhs, Feature.longFeature(-2L));
        assertEquals(List.of(), res.getLongValues());
    }

    // =============================================================================================
    // TAKE_IF (Filtering)
    // =============================================================================================

    @Test
    public void testApplyBinary_takeIf_scalarTrueMask_pass() {
        Feature lhs = Feature.doubleFeature(10.0, 20.0, 30.0);
        Feature res = FeatureMath.applyBinary(OP_TAKE_IF, lhs, Feature.booleanFeature(true));
        assertEquals(List.of(10.0, 20.0, 30.0), res.getDoubleValues());
    }

    @Test
    public void testApplyBinary_takeIf_scalarFalseMask_pass() {
        Feature lhs = Feature.doubleFeature(10.0, 20.0, 30.0);
        Feature res = FeatureMath.applyBinary(OP_TAKE_IF, lhs, Feature.booleanFeature(false));
        assertEquals(List.of(), res.getDoubleValues());
    }

    @Test
    public void testApplyBinary_takeIf_vectorMask_pass() {
        Feature lhs = Feature.doubleFeature(10.0, 20.0, 30.0);
        Feature mask = Feature.booleanFeature(true, false, true);
        Feature res = FeatureMath.applyBinary(OP_TAKE_IF, lhs, mask);
        assertEquals(List.of(10.0, 30.0), res.getDoubleValues());
    }

    @Test
    public void testApplyBinary_takeIf_mismatchedSizes_fail() {
        Feature lhs = Feature.longFeature(10L, 20L);
        Feature mismatchedMask = Feature.booleanFeature(true, false, true);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyBinary(OP_TAKE_IF, lhs, mismatchedMask));
    }

    // =============================================================================================
    // SUM (List Operator)
    // =============================================================================================

    @Test
    public void testApplyList_sum_elementWise_pass() {
        Feature f1 = Feature.longFeature(10L);
        Feature f2 = Feature.longFeature(20L, 30L);
        Feature res = FeatureMath.applyList(OP_SUM, List.of(f1, f2));
        assertEquals(List.of(30L, 40L), res.getLongValues());
    }

    @Test
    public void testApplyList_sum_reduce_pass() {
        Feature f1 = Feature.longFeature(10L);
        Feature f2 = Feature.longFeature(20L, 30L);
        Feature res = FeatureMath.applyList(OP_SUM_REDUCE, List.of(f1, f2));
        assertEquals(List.of(60L), res.getLongValues());
    }

    @Test
    public void testApplyList_sum_nullAndValid_pass() {
        Feature f = Feature.longFeature(10L);
        Feature res = FeatureMath.applyList(OP_SUM, Arrays.asList(null, f));
        assertNotNull(res);
        assertEquals(List.of(10L), res.getLongValues());
    }

    @Test
    public void testApplyList_sum_allNull_pass() {
        assertNull(FeatureMath.applyList(OP_SUM, Arrays.asList(null, null)));
    }

    @Test
    public void testApplyList_sum_emptyFeature_ignored_pass() {
        Feature f = Feature.longFeature(10L);
        Feature res = FeatureMath.applyList(
                OP_SUM, List.of(Feature.longFeature(Collections.emptyList()), f));
        assertEquals(f.getLongValues(), res.getLongValues());
    }

    @Test
    public void testApplyList_sum_mismatchedSizes_fail() {
        Feature f1 = Feature.longFeature(10L, 20L);
        Feature f2 = Feature.longFeature(10L, 20L, 30L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_SUM, List.of(f1, f2)));
    }

    @Test
    public void testApplyList_sum_unpromotableKinds_fail() {
        Feature fLong = Feature.longFeature(10L);
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_SUM, List.of(fLong, fString)));
    }

    @Test
    public void testApplyList_sum_typePromotion_pass() {
        Feature f1 = Feature.longFeature(10L, 20L);
        Feature f2 = Feature.doubleFeature(30.0, 40.0);
        Feature f3 = Feature.booleanFeature(true, false);
        Feature res = FeatureMath.applyList(OP_SUM, List.of(f1, f2, f3));
        assertEquals(List.of(41.0, 60.0), res.getDoubleValues());
    }

    @Test
    public void testApplyList_sum_emptyDouble_validLong_promotesToDouble() {
        Feature fEmptyDouble = Feature.doubleFeature(Collections.emptyList());
        Feature fValidLong = Feature.longFeature(10L, 20L);
        Feature res = FeatureMath.applyList(OP_SUM, List.of(fEmptyDouble, fValidLong));
        assertEquals(Feature.KIND_DOUBLE, res.getKind());
        assertEquals(List.of(10.0, 20.0), res.getDoubleValues());
    }

    // =============================================================================================
    // PRODUCT (List Operator)
    // =============================================================================================

    @Test
    public void testApplyList_product_elementWise_pass() {
        Feature f1 = Feature.longFeature(2L);
        Feature f2 = Feature.longFeature(3L, 4L);
        Feature res = FeatureMath.applyList(OP_PRODUCT, List.of(f1, f2));
        assertEquals(List.of(6L, 8L), res.getLongValues());
    }

    @Test
    public void testApplyList_product_reduce_pass() {
        Feature f1 = Feature.longFeature(2L);
        Feature f2 = Feature.longFeature(3L, 4L);
        Feature res = FeatureMath.applyList(OP_PRODUCT_REDUCE, List.of(f1, f2));
        assertEquals(List.of(24L), res.getLongValues());
    }

    @Test
    public void testApplyList_product_emptyFeature_ignored_pass() {
        Feature f = Feature.longFeature(10L);
        Feature res = FeatureMath.applyList(
                OP_PRODUCT, List.of(Feature.longFeature(Collections.emptyList()), f));
        assertEquals(f.getLongValues(), res.getLongValues());
    }

    @Test
    public void testApplyList_product_mismatchedSizes_fail() {
        Feature f1 = Feature.longFeature(10L, 20L);
        Feature f2 = Feature.longFeature(10L, 20L, 30L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_PRODUCT, List.of(f1, f2)));
    }

    @Test
    public void testApplyList_product_typePromotion_pass() {
        Feature f1 = Feature.longFeature(2L, 3L);
        Feature f2 = Feature.doubleFeature(4.0, 5.0);
        Feature f3 = Feature.booleanFeature(true, false);
        Feature res = FeatureMath.applyList(OP_PRODUCT, List.of(f1, f2, f3));
        assertEquals(List.of(8.0, 0.0), res.getDoubleValues());
    }

    @Test
    public void testApplyList_product_unpromotableKinds_fail() {
        Feature fLong = Feature.longFeature(10L);
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_PRODUCT, List.of(fLong, fString)));
    }

    // =============================================================================================
    // MEAN (List Operator)
    // =============================================================================================

    @Test
    public void testApplyList_mean_valid_pass() {
        Feature f1 = Feature.longFeature(10L, 20L);
        Feature f2 = Feature.doubleFeature(30.0);
        Feature res = FeatureMath.applyList(OP_MEAN, List.of(f1, f2));
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(20.0, res.getDoubleValues().get(0), 0.00001);
    }

    @Test
    public void testApplyList_mean_emptyFeature_ignored_pass() {
        Feature f1 = Feature.longFeature(Collections.emptyList());
        Feature f2 = Feature.longFeature(10L, 20L);
        Feature res = FeatureMath.applyList(OP_MEAN, List.of(f1, f2));
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(15.0, res.getDoubleValues().get(0), 0.00001);
    }

    @Test
    public void testApplyList_mean_allEmptyFeatures_emptyResult_pass() {
        Feature f1 = Feature.longFeature(Collections.emptyList());
        Feature f2 = Feature.doubleFeature(Collections.emptyList());
        Feature res = FeatureMath.applyList(OP_MEAN, List.of(f1, f2));
        assertEquals(0, res.getDoubleValues().size());
    }

    @Test
    public void testApplyList_mean_nonNumeric_fail() {
        Feature f1 = Feature.longFeature(10L);
        Feature f2 = Feature.stringFeature("a");
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_MEAN, List.of(f1, f2)));
    }

    @Test
    public void testApplyList_mean_singleOperand_pass() {
        Feature f = Feature.longFeature(10L, 20L);
        Feature res = FeatureMath.applyList(OP_MEAN, List.of(f));
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(15.0, res.getDoubleValues().get(0), 0.00001);
    }

    // =============================================================================================
    // MEDIAN (List Operator)
    // =============================================================================================

    @Test
    public void testApplyList_median_odd_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.doubleFeature(20.0);
        Feature res = FeatureMath.applyList(OP_MEDIAN, List.of(f1, f2));
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(20.0, res.getDoubleValues().get(0), 0.00001);
    }

    @Test
    public void testApplyList_median_even_pass() {
        Feature f1 = Feature.longFeature(10L, 40L);
        Feature f2 = Feature.doubleFeature(20.0, 30.0);
        Feature res = FeatureMath.applyList(OP_MEDIAN, List.of(f1, f2));
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(25.0, res.getDoubleValues().get(0), 0.00001);
    }

    @Test
    public void testApplyList_median_emptyFeature_ignored_pass() {
        Feature f1 = Feature.longFeature(Collections.emptyList());
        Feature f2 = Feature.longFeature(10L, 30L, 20L);
        Feature res = FeatureMath.applyList(OP_MEDIAN, List.of(f1, f2));
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(20.0, res.getDoubleValues().get(0), 0.00001);
    }

    @Test
    public void testApplyList_median_allEmptyFeatures_emptyResult_pass() {
        Feature f1 = Feature.longFeature(Collections.emptyList());
        Feature f2 = Feature.doubleFeature(Collections.emptyList());
        Feature res = FeatureMath.applyList(OP_MEDIAN, List.of(f1, f2));
        assertEquals(0, res.getDoubleValues().size());
    }

    @Test
    public void testApplyList_median_singleOperand_pass() {
        Feature f = Feature.longFeature(10L, 30L, 20L);
        Feature res = FeatureMath.applyList(OP_MEDIAN, List.of(f));
        assertEquals(1, res.getDoubleValues().size());
        assertEquals(20.0, res.getDoubleValues().get(0), 0.00001);
    }

    // =============================================================================================
    // MIN / MAX (List Operators)
    // =============================================================================================

    @Test
    public void testApplyList_min_elementWise_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.doubleFeature(20.0, 15.0);
        Feature res = FeatureMath.applyList(OP_MIN, List.of(f1, f2));
        assertEquals(List.of(10.0, 15.0), res.getDoubleValues());
    }

    @Test
    public void testApplyList_min_reduce_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.doubleFeature(20.0, 5.0);
        Feature res = FeatureMath.applyList(OP_MIN_REDUCE, List.of(f1, f2));
        assertEquals(List.of(5.0), res.getDoubleValues());
    }

    @Test
    public void testApplyList_max_elementWise_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.doubleFeature(20.0, 15.0);
        Feature res = FeatureMath.applyList(OP_MAX, List.of(f1, f2));
        assertEquals(List.of(20.0, 30.0), res.getDoubleValues());
    }

    @Test
    public void testApplyList_max_reduce_pass() {
        Feature f1 = Feature.longFeature(10L, 30L);
        Feature f2 = Feature.doubleFeature(20.0, 50.0);
        Feature res = FeatureMath.applyList(OP_MAX_REDUCE, List.of(f1, f2));
        assertEquals(List.of(50.0), res.getDoubleValues());
    }

    @Test
    public void testApplyList_minMax_unpromotableKinds_fail() {
        Feature fLong = Feature.longFeature(10L);
        Feature fString = Feature.stringFeature(List.of("a"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_MIN, List.of(fLong, fString)));
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_MAX, List.of(fLong, fString)));
    }

    // =============================================================================================
    // AND / OR (List Operators)
    // =============================================================================================

    @Test
    public void testApplyList_and_elementWise_pass() {
        Feature f1 = Feature.booleanFeature(true, true);
        Feature f2 = Feature.booleanFeature(true, false);
        Feature res = FeatureMath.applyList(OP_AND, List.of(f1, f2));
        assertEquals(List.of(true, false), res.getBooleanValues());
    }

    @Test
    public void testApplyList_and_reduce_pass() {
        Feature f1 = Feature.booleanFeature(true, true);
        Feature f2 = Feature.booleanFeature(true, false);
        Feature res = FeatureMath.applyList(OP_AND_REDUCE, List.of(f1, f2));
        assertEquals(List.of(false), res.getBooleanValues());
    }

    @Test
    public void testApplyList_or_elementWise_pass() {
        Feature f1 = Feature.booleanFeature(false, false);
        Feature f2 = Feature.booleanFeature(true, false);
        Feature res = FeatureMath.applyList(OP_OR, List.of(f1, f2));
        assertEquals(List.of(true, false), res.getBooleanValues());
    }

    @Test
    public void testApplyList_or_reduce_pass() {
        Feature f1 = Feature.booleanFeature(false, false);
        Feature f2 = Feature.booleanFeature(true, false);
        Feature res = FeatureMath.applyList(OP_OR_REDUCE, List.of(f1, f2));
        assertEquals(List.of(true), res.getBooleanValues());
    }

    @Test
    public void testApplyList_and_nonBoolean_fail() {
        Feature f1 = Feature.booleanFeature(true);
        Feature f2 = Feature.longFeature(10L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_AND, List.of(f1, f2)));
    }

    // =============================================================================================
    // CONCAT (List Operator)
    // =============================================================================================

    @Test
    public void testApplyList_concat_long_pass() {
        Feature f1 = Feature.longFeature(10L);
        Feature f2 = Feature.longFeature(20L, 30L);
        Feature res = FeatureMath.applyList(OP_CONCAT, List.of(f1, f2));
        assertEquals(List.of(10L, 20L, 30L), res.getLongValues());
    }

    @Test
    public void testApplyList_concat_string_pass() {
        Feature f1 = Feature.stringFeature("a");
        Feature f2 = Feature.stringFeature("b", "c");
        Feature res = FeatureMath.applyList(OP_CONCAT, List.of(f1, f2));
        assertEquals(List.of("a", "b", "c"), res.getStringValues());
    }

    @Test
    public void testApplyList_concat_bytes_pass() {
        Feature f1 = Feature.bytesFeature(new byte[]{1});
        Feature f2 = Feature.bytesFeature(new byte[]{2}, new byte[]{3});
        Feature res = FeatureMath.applyList(OP_CONCAT, List.of(f1, f2));
        assertEquals(3, res.getBytesValues().size());
        assertEquals(1, res.getBytesValues().get(0)[0]);
        assertEquals(2, res.getBytesValues().get(1)[0]);
        assertEquals(3, res.getBytesValues().get(2)[0]);
    }

    @Test
    public void testApplyList_concat_incompatible_fail() {
        Feature f1 = Feature.stringFeature("a");
        Feature f2 = Feature.longFeature(10L);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_CONCAT, List.of(f1, f2)));
    }

    @Test
    public void testApplyList_concat_mixedNumeric_fail() {
        Feature f1 = Feature.longFeature(10L);
        Feature f2 = Feature.doubleFeature(20.0);
        assertThrows(
                IllegalArgumentException.class,
                () -> FeatureMath.applyList(OP_CONCAT, List.of(f1, f2)));
    }

    @Test
    public void testApplyList_concat_emptyFeatures_pass() {
        Feature f1 = Feature.stringFeature(Collections.emptyList());
        Feature f2 = Feature.stringFeature("a");
        Feature res = FeatureMath.applyList(OP_CONCAT, List.of(f1, f2));
        assertEquals(List.of("a"), res.getStringValues());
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
