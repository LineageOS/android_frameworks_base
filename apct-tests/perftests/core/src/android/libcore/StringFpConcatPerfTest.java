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

package android.libcore;

import androidx.benchmark.BenchmarkState;
import androidx.benchmark.junit4.BenchmarkRule;

import androidx.test.filters.LargeTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@LargeTest
public final class StringFpConcatPerfTest {
    @Rule
    public BenchmarkRule mBenchmarkRule = new BenchmarkRule();

    // String representation is 23 chars.
    private double firstDouble = Double.MIN_NORMAL;
    private double secondDouble = Double.MAX_VALUE;

    private float firstFloat = Float.MIN_NORMAL;
    private float secondFloat = Float.MAX_VALUE;

    private String start = "";
    private volatile Object sink;

    @Test
    public void concatOneDouble() {
        final BenchmarkState state = mBenchmarkRule.getState();
        String result = "";
        while (state.keepRunning()) {
            result = start + firstDouble;
        }
        sink = result;
    }

    @Test
    public void concatTwoDoubles() {
        final BenchmarkState state = mBenchmarkRule.getState();
        String result = "";
        while (state.keepRunning()) {
            result = start + firstDouble + secondDouble;
        }
        sink = result;
    }
    @Test
    public void concatOneFloat() {
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            String result = start + firstFloat;
            sink = result;
        }
    }

    @Test
    public void concatTwoFloats() {
        final BenchmarkState state = mBenchmarkRule.getState();
        String result = "";
        while (state.keepRunning()) {
            result = start + firstFloat + secondFloat;
        }
        sink = result;
    }

    @Test
    public void concatTwoFloatsTwoDoubles() {
        final BenchmarkState state = mBenchmarkRule.getState();
        String result = "";
        while (state.keepRunning()) {
            result = start + firstFloat + firstDouble + secondFloat + secondDouble;
        }
        sink = result;
    }
}

