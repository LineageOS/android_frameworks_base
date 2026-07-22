/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.utils;

import static com.google.common.truth.Truth.assertThat;

import android.util.LongArray;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@RunWith(JUnit4.class)
public final class CursorUtilsTest {

    @Test
    public void testPartition() {
        LongArray array = new LongArray();
        for (int i = 0; i < 2000; i++) {
            array.add(i);
        }
        List<LongArray> parts = CursorUtils.partition(array);
        assertThat(parts.size()).isEqualTo(3);
        assertThat(parts.get(0).size()).isEqualTo(900);
        assertThat(parts.get(1).size()).isEqualTo(900);
        assertThat(parts.get(2).size()).isEqualTo(200);

        assertThat(parts.get(0).get(0)).isEqualTo(0);
        assertThat(parts.get(0).get(899)).isEqualTo(899);
        assertThat(parts.get(1).get(0)).isEqualTo(900);
        assertThat(parts.get(2).get(199)).isEqualTo(1999);
    }

    @Test
    public void testPartition_emptyArray() {
        LongArray array = new LongArray();
        List<LongArray> parts = CursorUtils.partition(array);
        assertThat(parts).isEmpty();
    }

    @Test
    public void testPartition_smallArray() {
        LongArray array = new LongArray();
        array.add(10L);
        array.add(20L);
        array.add(30L);
        List<LongArray> parts = CursorUtils.partition(array);
        assertThat(parts.size()).isEqualTo(1);
        assertThat(parts.get(0).size()).isEqualTo(3);
        assertThat(parts.get(0).get(0)).isEqualTo(10L);
        assertThat(parts.get(0).get(1)).isEqualTo(20L);
        assertThat(parts.get(0).get(2)).isEqualTo(30L);
    }
}
