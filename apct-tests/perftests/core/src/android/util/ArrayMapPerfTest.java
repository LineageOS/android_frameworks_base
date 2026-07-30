/*
 * Copyright (C) 2018 The Android Open Source Project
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

package android.util;

import android.perftests.utils.BenchmarkState;
import android.perftests.utils.PerfStatusReporter;

import androidx.test.filters.LargeTest;
import androidx.test.runner.AndroidJUnit4;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;

@RunWith(AndroidJUnit4.class)
@LargeTest
public class ArrayMapPerfTest {
    private static final int NUM_ITERATIONS = 100;
    private static final int SET_SIZE_SMALL = 10;
    private static final int SET_SIZE_LARGE = 50;
    private static final int SET_SIZE_XLARGE = 100;
    private static final int SET_SIZE_XXLARGE = 1000;

    @Rule public PerfStatusReporter mPerfStatusReporter = new PerfStatusReporter();

    @Test
    public void testForEach_Small() {
        BenchmarkState state = mPerfStatusReporter.getBenchmarkState();
        BiConsumer<String, Integer> consumer = (s, i) -> {};
        while (state.keepRunning()) {
            for (int i = 0; i < NUM_ITERATIONS; ++i) {
                ArrayMap<String, Integer> map = new ArrayMap<>();
                for (int j = 0; j < SET_SIZE_SMALL; j++) {
                    map.put(Integer.toString(j), j);
                }
                map.forEach(consumer);
            }
        }
    }

    @Test
    public void testForEach_Large() {
        BenchmarkState state = mPerfStatusReporter.getBenchmarkState();
        BiConsumer<String, Integer> consumer = (s, i) -> {};
        while (state.keepRunning()) {
            for (int i = 0; i < NUM_ITERATIONS; ++i) {
                ArrayMap<String, Integer> map = new ArrayMap<>();
                for (int j = 0; j < SET_SIZE_LARGE; j++) {
                    map.put(Integer.toString(j), j);
                }
                map.forEach(consumer);
            }
        }
    }

    @Test
    public void testReplaceAll_Small() {
        BenchmarkState state = mPerfStatusReporter.getBenchmarkState();
        BiFunction<Integer, Integer, Integer> function = (k, v) -> 2 * v;
        while (state.keepRunning()) {
            for (int i = 0; i < NUM_ITERATIONS; ++i) {
                ArrayMap<Integer, Integer> map = new ArrayMap<>();
                for (int j = 0; j < SET_SIZE_SMALL; j++) {
                    map.put(j, j);
                }
                map.replaceAll(function);
            }
        }
    }

    @Test
    public void testReplaceAll_Large() {
        BenchmarkState state = mPerfStatusReporter.getBenchmarkState();
        BiFunction<Integer, Integer, Integer> function = (k, v) -> 2 * v;
        while (state.keepRunning()) {
            for (int i = 0; i < NUM_ITERATIONS; ++i) {
                ArrayMap<Integer, Integer> map = new ArrayMap<>();
                for (int j = 0; j < SET_SIZE_LARGE; j++) {
                    map.put(j, j);
                }
                map.replaceAll(function);
            }
        }
    }

    @Test
    public void testCompute_small() {
        runComputeTest(NUM_ITERATIONS, SET_SIZE_SMALL);
    }

    @Test
    public void testCompute_large() {
        runComputeTest(NUM_ITERATIONS, SET_SIZE_LARGE);
    }

    @Test
    public void testCompute_xlarge() {
        runComputeTest(NUM_ITERATIONS, SET_SIZE_XLARGE);
    }

    @Test
    public void testCompute_xxlarge() {
        runComputeTest(NUM_ITERATIONS, SET_SIZE_XXLARGE);
    }

    private void runComputeTest(int numIterations, int numElements) {
        List<ArrayMap<Integer, Integer>> maps = new ArrayList<>(numIterations);
        for (int i = 0; i < numIterations; i++) {
            maps.add(new ArrayMap<>(numElements));
        }

        List<Integer> keys = new ArrayList<>(numElements);
        Random rand = new Random(System.currentTimeMillis());
        for (int i = 0; i < numElements; i++) {
            keys.add(rand.nextInt());
        }

        BenchmarkState state = mPerfStatusReporter.getBenchmarkState();
        while (state.keepRunning()) {
            for (ArrayMap<Integer, Integer> map : maps) {
                for (int key : keys) {
                    map.compute(key, (k, v) -> 1);
                }
            }
        }
    }
}
