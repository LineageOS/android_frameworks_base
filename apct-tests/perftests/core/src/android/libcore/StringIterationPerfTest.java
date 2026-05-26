/*
 * Copyright (C) 2022 The Android Open Source Project.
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
import androidx.benchmark.BlackHole;
import androidx.benchmark.junit4.BenchmarkRule;

import androidx.test.filters.LargeTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** How do the various schemes for iterating through a string compare? */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class StringIterationPerfTest {
    @Rule
    public BenchmarkRule mBenchmarkRule = new BenchmarkRule();

    @Test
    public void timeStringIteration0() {
        String s = "hello, world!";
        final BenchmarkState state = mBenchmarkRule.getState();
        int sum = 0;
        while (state.keepRunning()) {
            for (int i = 0; i < s.length(); ++i) {
                sum += s.charAt(i);
            }
        }
        BlackHole.consume(sum);
    }

    @Test
    public void timeStringIteration1() {
        String s = "hello, world!";
        final BenchmarkState state = mBenchmarkRule.getState();
        int sum = 0;
        while (state.keepRunning()) {
            for (int i = 0, length = s.length(); i < length; ++i) {
                sum += s.charAt(i);
            }
        }
        BlackHole.consume(sum);
    }

    @Test
    public void timeStringIteration2() {
        String s = "hello, world!";
        final BenchmarkState state = mBenchmarkRule.getState();
        int sum = 0;
        while (state.keepRunning()) {
            char[] chars = s.toCharArray();
            for (int i = 0, length = chars.length; i < length; ++i) {
                sum += chars[i];
            }
        }
        BlackHole.consume(sum);
    }

    @Test
    public void timeStringToCharArray() {
        String s = "hello, world!";
        final BenchmarkState state = mBenchmarkRule.getState();
        char[] chars = null;
        while (state.keepRunning()) {
            chars = s.toCharArray();
        }
        BlackHole.consume(chars);
    }
}
