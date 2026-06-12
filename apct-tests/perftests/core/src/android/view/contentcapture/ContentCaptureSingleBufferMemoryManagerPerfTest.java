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

import androidx.benchmark.BenchmarkState;
import androidx.benchmark.junit4.BenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;

@RunWith(AndroidJUnit4.class)
@LargeTest
public class ContentCaptureSingleBufferMemoryManagerPerfTest {

    @Rule
    public BenchmarkRule mBenchmarkRule = new BenchmarkRule();

    private static final int BUFFER_SIZE = 2 * 1024 * 1024; // 2MB
    private static final int NODE_SIZE = 128;
    private static final int STRING_SIZE_16 = 16;
    private static final int STRING_SIZE_256 = 256;

    @Test
    public void testAllocate500Nodes() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            buffer.clear();
            ContentCaptureSingleBufferMemoryManager manager =
                    new ContentCaptureSingleBufferMemoryManager(buffer, 0, NODE_SIZE);
            state.resumeTiming();

            for (int i = 0; i < 500; i++) {
                manager.allocateNode();
            }
        }
    }

    @Test
    public void testAllocate500Strings16Char() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            buffer.clear();
            ContentCaptureSingleBufferMemoryManager manager =
                    new ContentCaptureSingleBufferMemoryManager(buffer, 0, NODE_SIZE);
            state.resumeTiming();

            for (int i = 0; i < 500; i++) {
                manager.allocateString(STRING_SIZE_16);
            }
        }
    }

    @Test
    public void testAllocate500Strings256Char() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            buffer.clear();
            ContentCaptureSingleBufferMemoryManager manager =
                    new ContentCaptureSingleBufferMemoryManager(buffer, 0, NODE_SIZE);
            state.resumeTiming();

            for (int i = 0; i < 500; i++) {
                manager.allocateString(STRING_SIZE_256);
            }
        }
    }

    @Test
    public void testFree500Nodes() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);
        int[] offsets = new int[500];

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            buffer.clear();
            ContentCaptureSingleBufferMemoryManager manager =
                    new ContentCaptureSingleBufferMemoryManager(buffer, 0, NODE_SIZE);
            for (int i = 0; i < 500; i++) {
                offsets[i] = manager.allocateNode();
            }
            state.resumeTiming();

            for (int i = 0; i < 500; i++) {
                manager.free(offsets[i]);
            }
        }
    }

    @Test
    public void testFree500Strings16Char() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);
        int[] offsets = new int[500];

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            buffer.clear();
            ContentCaptureSingleBufferMemoryManager manager =
                    new ContentCaptureSingleBufferMemoryManager(buffer, 0, NODE_SIZE);
            for (int i = 0; i < 500; i++) {
                offsets[i] = manager.allocateString(STRING_SIZE_16);
            }
            state.resumeTiming();

            for (int i = 0; i < 500; i++) {
                manager.free(offsets[i]);
            }
        }
    }

    @Test
    public void testMixedWorkload() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);
        int[] nodeOffsets = new int[20];
        int[] stringOffsets = new int[5];

        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            state.pauseTiming();
            buffer.clear();
            ContentCaptureSingleBufferMemoryManager manager =
                    new ContentCaptureSingleBufferMemoryManager(buffer, 0, NODE_SIZE);
            state.resumeTiming();

            for (int r = 0; r < 100; r++) {
                for (int i = 0; i < 20; i++) {
                    nodeOffsets[i] = manager.allocateNode();
                }
                for (int i = 0; i < 5; i++) {
                    stringOffsets[i] = manager.allocateString(STRING_SIZE_16);
                }
                // Free all
                for (int i = 0; i < 20; i++) {
                    manager.free(nodeOffsets[i]);
                }
                for (int i = 0; i < 5; i++) {
                    manager.free(stringOffsets[i]);
                }
            }
        }
    }
}
