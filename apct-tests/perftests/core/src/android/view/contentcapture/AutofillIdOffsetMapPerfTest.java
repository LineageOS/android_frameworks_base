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

package android.view.contentcapture;

import android.view.autofill.AutofillId;

import androidx.benchmark.BenchmarkState;
import androidx.benchmark.junit4.BenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@LargeTest
public class AutofillIdOffsetMapPerfTest {

    @Rule
    public BenchmarkRule mBenchmarkRule = new BenchmarkRule();

    private static final int MAP_SIZE = 100;

    @Test
    public void testPut() {
        AutofillId[] ids = new AutofillId[MAP_SIZE];
        for (int i = 0; i < MAP_SIZE; i++) {
            ids[i] = new AutofillId(i * 4);
        }

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            // Expected capacity to avoid resize during test (load factor 50%)
            AutofillIdOffsetMap map = new AutofillIdOffsetMap(MAP_SIZE);
            state.resumeTiming();

            for (int i = 0; i < MAP_SIZE; i++) {
                map.put(ids[i], i);
            }
        }
    }

    @Test
    public void testRemove() {
        AutofillId[] ids = new AutofillId[MAP_SIZE];
        for (int i = 0; i < MAP_SIZE; i++) {
            ids[i] = new AutofillId(i * 4);
        }

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            AutofillIdOffsetMap map = new AutofillIdOffsetMap(MAP_SIZE);
            for (int i = 0; i < MAP_SIZE; i++) {
                map.put(ids[i], i);
            }
            state.resumeTiming();

            for (int i = 0; i < MAP_SIZE; i++) {
                map.remove(ids[i]);
            }
        }
    }

    @Test
    public void testResize() {
        AutofillId[] ids = new AutofillId[MAP_SIZE];
        for (int i = 0; i < MAP_SIZE; i++) {
            ids[i] = new AutofillId(i * 4);
        }

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            // Force frequent resizes by starting with a tiny expected capacity
            AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
            state.resumeTiming();

            for (int i = 0; i < MAP_SIZE; i++) {
                map.put(ids[i], i); // Triggers multiple resizes up to capacity 256
            }
        }
    }
}
