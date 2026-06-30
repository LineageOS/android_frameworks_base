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

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.ArrayList;
import java.util.List;

@RunWith(JUnit4.class)
public final class CursorUtilsTest {

    @Test
    public void testPartition() {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            list.add(i);
        }
        List<List<Integer>> parts = CursorUtils.partition(list);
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
    public void testPartition_emptyList() {
        List<Integer> list = new ArrayList<>();
        List<List<Integer>> parts = CursorUtils.partition(list);
        assertThat(parts).isEmpty();
    }

    @Test
    public void testPartition_smallList() {
        List<Integer> list = List.of(1, 2, 3);
        List<List<Integer>> parts = CursorUtils.partition(list);
        assertThat(parts.size()).isEqualTo(1);
        assertThat(parts.get(0)).containsExactly(1, 2, 3);
    }
}
