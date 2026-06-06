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

package android.libcore.regression;

import androidx.benchmark.BenchmarkState;
import androidx.benchmark.junit4.BenchmarkRule;

import androidx.test.filters.LargeTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@LargeTest
public class DoubleToStringPerfTest {
    @Rule public BenchmarkRule mBenchmarkRule = new BenchmarkRule();

    // Sizes are in terms of the length of their string representation.
    private static final double SMALL = -123.45d;
    private static final double MEDIUM = 2.22507385850721d;
    private static final double LARGE = Double.MIN_NORMAL;

    private volatile Object sink;

    @Test
    public void timeDouble_toString_NaN() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(Double.NaN);
        }
        sink = result;
    }

    @Test
    public void timeDouble_toString_NEGATIVE_INFINITY() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(Double.NEGATIVE_INFINITY);
        }
        sink = result;
    }

    @Test
    public void timeDouble_toString_POSITIVE_INFINITY() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(Double.POSITIVE_INFINITY);
        }
        sink = result;
    }

    @Test
    public void timeDouble_toString_zero() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(0.0d);
        }
        sink = result;
    }

    @Test
    public void timeDouble_toString_minusZero() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(-0.0d);
        }
        sink = result;
    }

    @Test
    public void timeDouble_toString_small() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(SMALL);
        }
        sink = result;
    }

    @Test
    public void timeDouble_toString_medium() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(MEDIUM);
        }
        sink = result;
    }

    @Test
    public void timeDouble_toString_large() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = Double.toString(LARGE);
        }
        sink = result;
    }

    @Test
    public void timeStringBuilder_small() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = new StringBuilder().append(SMALL).toString();
        }
        sink = result;
    }

    @Test
    public void timeStringBuilder_medium() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = new StringBuilder().append(MEDIUM).toString();
        }
        sink = result;
    }

    @Test
    public void timeStringBuilder_large() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = new StringBuilder().append(LARGE).toString();
        }
        sink = result;
    }

    @Test
    public void timeFormatter_small() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = String.format("%f", SMALL);
        }
        sink = result;
    }

    @Test
    public void timeFormatter_medium() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = String.format("%f", MEDIUM);
        }
        sink = result;
    }

    @Test
    public void timeFormatter_large() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = String.format("%f", LARGE);
        }
        sink = result;
    }

    @Test
    public void timeFormatter_dot2f_small() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = String.format("%.2f", SMALL);
        }
        sink = result;
    }

    @Test
    public void timeFormatter_dot2f_medium() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = String.format("%.2f", MEDIUM);
        }
        sink = result;
    }

    @Test
    public void timeFormatter_dot2f_large() {
        final BenchmarkState state = mBenchmarkRule.getState();
        Object result = null;
        while (state.keepRunning()) {
            result = String.format("%.2f", LARGE);
        }
        sink = result;
    }
}

